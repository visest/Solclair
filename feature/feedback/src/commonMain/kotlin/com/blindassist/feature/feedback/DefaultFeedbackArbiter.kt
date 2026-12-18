package com.blindassist.feature.feedback

import com.blindassist.contracts.FeedbackArbiter
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.SpeechRate

/**
 * Feedback priority arbiter with:
 * - Immediate preemption: CRITICAL obstacle alerts interrupt ongoing OCR/object speech.
 * - Cooldown & deduplication for steady hazards to prevent voice spam.
 * - Request cancellation when user moves finger away.
 */
class DefaultFeedbackArbiter(
    private val output: FeedbackOutputPort,
    private val criticalBeepCooldownNs: Long = 450_000_000L,
    private val warnBeepCooldownNs: Long = 1_200_000_000L,
    private val voiceCooldownNs: Long = 2_800_000_000L,
    private val criticalHapticCooldownNs: Long = 420_000_000L,
    private val warnHapticCooldownNs: Long = 950_000_000L,
) : FeedbackArbiter {

    private val lastPulseByKey = mutableMapOf<String, Long>()

    private val lastBeepById = mutableMapOf<String, Long>()
    private val lastVoiceByKey = mutableMapOf<String, Long>()
    private var activeSpeechRequestId: Long? = null
    private var activeSpeechPriority: FeedbackPriority = FeedbackPriority.LOW
    private var activeSpeechUntilNs: Long = 0L

    private var ratePercent = SpeechRate.NORMAL

    override val speechAvailable: Boolean
        get() = output.speechAvailable

    override fun setSpeechRatePercent(percent: Int) {
        ratePercent = SpeechRate.bounded(percent)
    }

    override fun submit(event: FeedbackEvent) {
        val nowNs = event.stamp.timeNs
        when (event) {
            is FeedbackEvent.HapticPulse -> submitHaptic(event)
            is FeedbackEvent.SpatialBeep -> handleBeep(event, nowNs)
            is FeedbackEvent.VoiceAnnouncement -> {
                handleVoice(event, nowNs)
            }
        }
    }

    override fun submitVoice(event: FeedbackEvent.VoiceAnnouncement): Boolean =
        handleVoice(event, event.stamp.timeNs)

    override fun submitHaptic(event: FeedbackEvent.HapticPulse, distanceM: Float?): Boolean {
        val key = event.cooldownKey ?: event.id
        val now = event.stamp.timeNs
        val critical = event.priority == FeedbackPriority.CRITICAL
        val base = if (critical) criticalHapticCooldownNs else warnHapticCooldownNs
        // Shorten by at most 25% near contact, leaving a quiet interval between pulses.
        val nearRange = if (critical) 0.45f else 1.2f
        val proximity = if (distanceM != null && distanceM.isFinite()) {
            (1f - distanceM / nearRange).coerceIn(0f, 1f)
        } else 0f
        val cooldown = base - (base * 0.25 * proximity).toLong()
        val last = lastPulseByKey[key]
        if (last != null && now - last in 0 until cooldown) return false
        pruneCooldownMap(lastPulseByKey, now)
        lastPulseByKey[key] = now
        output.triggerHaptic(event)
        return true
    }

    override fun cancelRequest(requestId: Long) {
        if (activeSpeechRequestId == requestId) {
            output.stopSpeech()
            activeSpeechRequestId = null
            activeSpeechPriority = FeedbackPriority.LOW
            activeSpeechUntilNs = 0L
        }
    }

    override fun reset() {
        lastPulseByKey.clear()
        resetAudio()
    }

    override fun resetAudio() {
        lastBeepById.clear()
        lastVoiceByKey.clear()
        activeSpeechRequestId = null
        activeSpeechPriority = FeedbackPriority.LOW
        activeSpeechUntilNs = 0L
        output.stopSpeech()
    }

    private fun handleBeep(event: FeedbackEvent.SpatialBeep, nowNs: Long) {
        if (nowNs < activeSpeechUntilNs && event.priority.level < FeedbackPriority.CRITICAL.level) return
        val cooldown = if (event.priority == FeedbackPriority.CRITICAL) {
            criticalBeepCooldownNs
        } else {
            warnBeepCooldownNs
        }
        val key = "${event.priority}_${event.id}"
        val prev = lastBeepById[key]
        if (prev != null && nowNs - prev < cooldown) return

        val criticalSpeechActive = nowNs < activeSpeechUntilNs &&
            activeSpeechPriority.level >= FeedbackPriority.CRITICAL.level
        if (event.priority == FeedbackPriority.CRITICAL &&
            nowNs < activeSpeechUntilNs &&
            activeSpeechPriority.level < FeedbackPriority.CRITICAL.level
        ) {
            output.stopSpeech()
            activeSpeechRequestId = null
            activeSpeechUntilNs = 0L
        }

        val effectiveEvent = if (criticalSpeechActive) {
            event.copy(gain = (event.gain * 0.35f).coerceIn(0.15f, 1.0f))
        } else {
            event
        }

        pruneCooldownMap(lastBeepById, nowNs)
        lastBeepById[key] = nowNs
        output.playSpatialBeep(effectiveEvent)
    }

    private fun handleVoice(event: FeedbackEvent.VoiceAnnouncement, nowNs: Long): Boolean {
        val dedupKey = event.cooldownKey ?: event.text
        val prev = lastVoiceByKey[dedupKey]
        if (prev != null && nowNs - prev < voiceCooldownNs) return false

        val speechBusy = nowNs < activeSpeechUntilNs
        if (speechBusy && event.priority.level < activeSpeechPriority.level) {
            return false
        }

        val shouldInterrupt = speechBusy && event.priority.level >= activeSpeechPriority.level
        output.speak(event.copy(speechRatePercent = ratePercent), interruptCurrent = shouldInterrupt)

        pruneCooldownMap(lastVoiceByKey, nowNs)
        lastVoiceByKey[dedupKey] = nowNs
        activeSpeechRequestId = event.requestId
        activeSpeechPriority = event.priority
        // Scale speech occupancy only. CRITICAL events still preempt a long, slow reading.
        val estimatedDurationNs = (event.text.length.coerceAtLeast(8) * 140_000_000L)
        activeSpeechUntilNs = nowNs + estimatedDurationNs * SpeechRate.NORMAL / ratePercent
        return true
    }

    private fun pruneCooldownMap(
        map: MutableMap<String, Long>,
        nowNs: Long,
        maxAgeNs: Long = 30_000_000_000L,
        maxEntries: Int = 128,
    ) {
        if (map.size < maxEntries) return
        val iter = map.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (nowNs - entry.value > maxAgeNs) {
                iter.remove()
            }
        }
        while (map.size >= maxEntries) {
            val oldestKey = map.minByOrNull { it.value }?.key ?: break
            map.remove(oldestKey)
        }
    }
}
