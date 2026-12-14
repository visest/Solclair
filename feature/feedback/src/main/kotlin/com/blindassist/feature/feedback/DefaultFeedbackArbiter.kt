package com.blindassist.feature.feedback

import com.blindassist.contracts.FeedbackArbiter
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.FeedbackPriority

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
) : FeedbackArbiter {

    private val lastBeepById = mutableMapOf<String, Long>()
    private val lastVoiceByKey = mutableMapOf<String, Long>()
    private var activeSpeechRequestId: Long? = null
    private var activeSpeechPriority: FeedbackPriority = FeedbackPriority.LOW
    private var activeSpeechUntilNs: Long = 0L

    override fun submit(event: FeedbackEvent) {
        val nowNs = event.stamp.timeNs
        when (event) {
            is FeedbackEvent.SpatialBeep -> handleBeep(event, nowNs)
            is FeedbackEvent.VoiceAnnouncement -> handleVoice(event, nowNs)
        }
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
        lastBeepById.clear()
        lastVoiceByKey.clear()
        activeSpeechRequestId = null
        activeSpeechPriority = FeedbackPriority.LOW
        activeSpeechUntilNs = 0L
        output.stopSpeech()
    }

    private fun handleBeep(event: FeedbackEvent.SpatialBeep, nowNs: Long) {
        val cooldown = if (event.priority == FeedbackPriority.CRITICAL) {
            criticalBeepCooldownNs
        } else {
            warnBeepCooldownNs
        }
        val prev = lastBeepById[event.id]
        if (prev != null && nowNs - prev < cooldown) return

        if (event.priority == FeedbackPriority.CRITICAL &&
            nowNs < activeSpeechUntilNs &&
            activeSpeechPriority.level < FeedbackPriority.CRITICAL.level
        ) {
            output.stopSpeech()
            activeSpeechRequestId = null
            activeSpeechUntilNs = 0L
        }

        lastBeepById[event.id] = nowNs
        output.playSpatialBeep(event)
    }

    private fun handleVoice(event: FeedbackEvent.VoiceAnnouncement, nowNs: Long) {
        val dedupKey = event.cooldownKey ?: event.text
        val prev = lastVoiceByKey[dedupKey]
        if (prev != null && nowNs - prev < voiceCooldownNs) return

        val speechBusy = nowNs < activeSpeechUntilNs
        if (speechBusy && event.priority.level < activeSpeechPriority.level) {
            return
        }

        val shouldInterrupt = speechBusy && event.priority.level >= activeSpeechPriority.level
        output.speak(event, interruptCurrent = shouldInterrupt)

        lastVoiceByKey[dedupKey] = nowNs
        activeSpeechRequestId = event.requestId
        activeSpeechPriority = event.priority
        // Estimate speech duration (~140 ms per character, min 1.2 s)
        val estimatedDurationNs = (event.text.length.coerceAtLeast(8) * 140_000_000L)
        activeSpeechUntilNs = nowNs + estimatedDurationNs
    }
}
