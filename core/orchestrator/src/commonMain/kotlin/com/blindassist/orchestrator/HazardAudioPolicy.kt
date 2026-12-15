package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FeedbackArbiter
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SensorFrame
import com.blindassist.geometry.SpatialMath
import kotlin.math.roundToInt

/** Track the distance at the last spoken warning so small steps accumulate toward an approach. */
internal class HazardAudioPolicy(private val arbiter: FeedbackArbiter) {
    private data class HazardAudioRecord(
        val risk: RiskLevel,
        val distanceM: Float,
        val lastVoiceNs: Long,
        val lastBeepNs: Long,
        var lastSeenNs: Long = lastVoiceNs,
        var missing: Boolean = false,
    )

    private val hazardAudioRecords = mutableMapOf<String, HazardAudioRecord>()

    fun reset() = hazardAudioRecords.clear()

    private fun trackPresence(hazards: List<Hazard>, now: Long) {
        if (hazardAudioRecords.isEmpty()) return
        for (hazard in hazards) {
            val record = hazardAudioRecords[hazard.id] ?: continue
            if (record.risk != hazard.risk || record.missing && now - record.lastSeenNs > 3_000_000_000L) {
                hazardAudioRecords.remove(hazard.id)
            } else {
                record.lastSeenNs = now
                record.missing = false
            }
        }
        val records = hazardAudioRecords.values.iterator()
        while (records.hasNext()) {
            val record = records.next()
            if (record.lastSeenNs == now) continue
            record.missing = true
            if (now - record.lastSeenNs > 3_000_000_000L) records.remove()
        }
    }

    fun update(frame: SensorFrame, hazards: List<Hazard>, profile: AcousticProfile): String? {
        val now = frame.stamp.timeNs
        trackPresence(hazards, now)
        val hazard = hazards.firstOrNull() ?: return null
        if (hazard.risk == RiskLevel.LOW) return null
        if (hazard.risk == RiskLevel.UNKNOWN) {
            val text = hazard.label ?: "空间定位受限，请谨慎行进"
            arbiter.submit(
                FeedbackEvent.VoiceAnnouncement(
                    "voice_unknown", FeedbackPriority.HIGH, frame.stamp, text, cooldownKey = "tracking_unknown",
                ),
            )
            return text
        }

        val previous = hazardAudioRecords[hazard.id]
        // Leave one micrometre of tolerance for subtraction at the threshold in Float metres.
        val closer = (previous?.distanceM ?: hazard.distanceM) - hazard.distanceM + 0.000001f
        val critical = hazard.risk == RiskLevel.CRITICAL
        val quiet = profile == AcousticProfile.QUIET_EDGE_ONLY
        val beep: Boolean
        val speak: Boolean
        if (critical) {
            val urgent = previous == null || closer >= 0.18f
            val stationary = closer < 0.12f && (hazard.ttcSec ?: Float.POSITIVE_INFINITY) > 2.5f
            val beepInterval = if (quiet && stationary) 1_800_000_000L else 450_000_000L
            val voiceInterval = if (quiet && stationary) 6_500_000_000L else 2_800_000_000L
            beep = urgent || now - previous.lastBeepNs >= beepInterval
            speak = urgent || now - previous.lastVoiceNs >= voiceInterval
        } else {
            val interval = if (quiet) 18_000_000_000L else 8_000_000_000L
            beep = previous == null && frame.controllerMode == ControllerMode.NONE
            speak = previous == null || closer >= 0.35f || now - previous.lastVoiceNs >= interval
        }
        if (!beep && !speak) return null

        // Each admitted approach or escalation must survive the arbiter's per-event deduplication.
        val key = "${hazard.risk}_${hazard.id}_$now"
        val priority = if (critical) FeedbackPriority.CRITICAL else FeedbackPriority.HIGH
        if (beep) {
            arbiter.submit(
                FeedbackEvent.SpatialBeep(
                    "beep_$key", priority, frame.stamp, hazard.worldPosition, hazard.distanceM, hazard.risk,
                ),
            )
        }
        if (!speak) {
            hazardAudioRecords[hazard.id] = requireNotNull(previous).copy(lastBeepNs = now)
            return null
        }
        val dir = SpatialMath.describeDirectionZh(hazard.azimuthDeg)
        val distance = "${(hazard.distanceM * 10f).roundToInt() / 10f}米"
        val name = hazard.label ?: hazard.semantic.displayNameZh
        val text = if (critical) "注意，$dir$distance，$name" else "$dir$distance，$name"
        arbiter.submit(
            FeedbackEvent.VoiceAnnouncement("voice_${hazard.id}", priority, frame.stamp, text, cooldownKey = key),
        )
        hazardAudioRecords[hazard.id] = HazardAudioRecord(
            hazard.risk, hazard.distanceM, now, if (beep) now else previous?.lastBeepNs ?: 0L,
        )
        return text
    }
}
