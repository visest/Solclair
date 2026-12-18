package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FeedbackArbiter
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.formatTerseDistanceZh
import com.blindassist.geometry.SpatialMath

/**
 * Coordinates concise telegraph-style hazard voice prompts (3–6 chars) and 4-tier distance-quantized
 * mid-band spatial radar tones (440 / 587 / 784 / 1046 Hz with hysteresis and stationary silence).
 */
internal class HazardAudioPolicy(private val arbiter: FeedbackArbiter) {
    internal data class RadarToneTier(
        val tier: Int,
        val pitchHz: Int,
        val cadenceNs: Long,
        val durationMs: Int,
        val doublePulse: Boolean,
    )

    private data class HazardAudioRecord(
        val risk: RiskLevel,
        val spokenDistanceM: Float,
        val beepDistanceM: Float,
        val pitchTier: Int,
        val lastVoiceNs: Long,
        val lastBeepNs: Long,
        var lastSeenNs: Long = maxOf(lastVoiceNs, lastBeepNs),
        var missing: Boolean = false,
    )

    companion object {
        private val TIER_1_FAR = RadarToneTier(1, pitchHz = 440, cadenceNs = 1_100_000_000L, durationMs = 95, doublePulse = false)
        private val TIER_2_MID = RadarToneTier(2, pitchHz = 587, cadenceNs = 750_000_000L, durationMs = 100, doublePulse = false)
        private val TIER_3_NEAR = RadarToneTier(3, pitchHz = 784, cadenceNs = 420_000_000L, durationMs = 110, doublePulse = false)
        private val TIER_4_CONTACT = RadarToneTier(4, pitchHz = 1046, cadenceNs = 220_000_000L, durationMs = 150, doublePulse = true)

        private fun tierByIndex(index: Int): RadarToneTier = when (index.coerceIn(1, 4)) {
            4 -> TIER_4_CONTACT
            3 -> TIER_3_NEAR
            2 -> TIER_2_MID
            else -> TIER_1_FAR
        }

        /**
         * Maps clearance distance to a 4-step musical pitch tier (A4 -> D5 -> G5 -> C6) with a 0.12 m
         * retreat deadband so ToF/stereo depth noise never causes siren-like pitch wobble when standing still.
         */
        internal fun resolveToneTier(distanceM: Float, risk: RiskLevel, previousTier: Int?): RadarToneTier {
            val minTier = if (risk == RiskLevel.CRITICAL) 3 else 1
            val raw = when {
                distanceM < 0.80f -> 4
                distanceM < 1.40f -> 3
                distanceM < 2.20f -> 2
                else -> 1
            }.coerceAtLeast(minTier)

            if (previousTier == null || raw >= previousTier) {
                return tierByIndex(raw)
            }
            val held = when {
                previousTier >= 4 && distanceM <= 0.92f -> 4
                previousTier >= 3 && distanceM <= 1.52f -> 3
                previousTier >= 2 && distanceM <= 2.32f -> 2
                else -> raw
            }.coerceAtLeast(minTier)
            return tierByIndex(held)
        }

        internal fun terseHazardNounZh(hazard: Hazard): String {
            val raw = hazard.label?.trim().orEmpty()
            return when {
                raw.contains("迎面") -> "来人"
                raw.contains("行人") -> "行人"
                raw.contains("电瓶") || raw.contains("电动") -> "电瓶车"
                raw.contains("警示") || raw.contains("围挡") || raw.contains("施工") -> "围挡"
                raw.contains("防撞") || raw.contains("路桩") -> "路桩"
                raw.contains("障碍") -> "障碍物"
                raw.contains("楼梯") || hazard.semantic == SemanticClass.STAIRWAY -> "台阶"
                raw.isNotEmpty() && raw.length <= 4 -> raw
                raw.isNotEmpty() -> raw.take(3)
                hazard.semantic == SemanticClass.HUMAN -> "行人"
                hazard.semantic == SemanticClass.OBSTACLE_GENERIC || hazard.semantic == SemanticClass.UNKNOWN -> "障碍"
                else -> hazard.semantic.displayNameZh.take(3)
            }
        }
    }

    private val hazardAudioRecords = mutableMapOf<String, HazardAudioRecord>()
    private var lastCrowdWarnVoiceNs: Long = Long.MIN_VALUE
    private var lastCriticalId: String? = null
    private var unavailable: TrackingHealth? = null
    private var lastAnyCriticalVoiceNs: Long = Long.MIN_VALUE
    var lastEmittedBeepNs: Long = 0L
        private set
    var lastEmittedPitchHz: Int = 440
        private set

    fun reset() {
        hazardAudioRecords.clear()
        unavailable = null
        lastCrowdWarnVoiceNs = Long.MIN_VALUE
        lastCriticalId = null
        lastAnyCriticalVoiceNs = Long.MIN_VALUE
        lastEmittedBeepNs = 0L
        lastEmittedPitchHz = 440
    }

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

    fun update(
        frame: SensorFrame,
        hazards: List<Hazard>,
        profile: AcousticProfile,
        speechAvailable: Boolean = true,
    ): String? {
        val now = frame.stamp.timeNs
        trackPresence(hazards, now)
        if (hazards.firstOrNull()?.risk != RiskLevel.UNKNOWN) unavailable = null
        val hazard = hazards.firstOrNull() ?: return null
        if (hazard.risk == RiskLevel.LOW) return null
        if (hazard.risk == RiskLevel.UNKNOWN) {
            val text = if (frame.health == TrackingHealth.LOST) "定位丢失" else "未扫描"
            if (unavailable == frame.health) return null
            val lost = frame.health == TrackingHealth.LOST
            val accepted = arbiter.submitVoice(FeedbackEvent.VoiceAnnouncement(
                "voice_unknown", if (lost) FeedbackPriority.CRITICAL else FeedbackPriority.HIGH,
                frame.stamp, text, cooldownKey = if (lost) "tracking_unknown" else "unscanned",
            ))
            if (accepted) unavailable = frame.health
            return text.takeIf { accepted }
        }

        val previous = hazardAudioRecords[hazard.id]
        val toneTier = resolveToneTier(hazard.distanceM, hazard.risk, previous?.pitchTier)
        // Leave one micrometre of tolerance for subtraction at the threshold in Float metres.
        val voiceCloser = (previous?.spokenDistanceM ?: hazard.distanceM) - hazard.distanceM + 0.000001f
        val beepCloser = (previous?.beepDistanceM ?: hazard.distanceM) - hazard.distanceM + 0.000001f
        val critical = hazard.risk == RiskLevel.CRITICAL
        val quiet = profile == AcousticProfile.QUIET_EDGE_ONLY
        val nearbyHumans = hazards.filter { it.semantic == SemanticClass.HUMAN && it.distanceM <= 3.6f }
        val isMultiHumanCrowdWarn = !critical &&
            hazard.semantic == SemanticClass.HUMAN &&
            nearbyHumans.size >= 2

        val beep: Boolean
        val speak: Boolean
        if (critical) {
            val urgent = previous == null || voiceCloser >= 0.18f
            val stationary = voiceCloser < 0.12f && (hazard.ttcSec ?: Float.POSITIVE_INFINITY) > 2.5f
            val beepInterval = if (quiet && stationary) 1_800_000_000L else toneTier.cadenceNs
            val voiceInterval = if (quiet && stationary) 6_500_000_000L else 2_800_000_000L
            // Keep brief utterance completion guard (~1.15 s for terse 5-6 char callouts) while spatial beeps accelerate.
            val sameHumanStillSpeaking = hazard.semantic == SemanticClass.HUMAN &&
                previous != null &&
                previous.lastVoiceNs > 0L &&
                now - previous.lastVoiceNs in 0 until 1_150_000_000L
            val switchedCriticalPeer = lastCriticalId != null &&
                lastCriticalId != hazard.id &&
                lastAnyCriticalVoiceNs != Long.MIN_VALUE &&
                now - lastAnyCriticalVoiceNs in 0 until 1_000_000_000L &&
                hazard.distanceM >= 0.55f
            beep = urgent || now - previous.lastBeepNs >= beepInterval
            speak = !sameHumanStillSpeaking && !switchedCriticalPeer &&
                (urgent || now - previous.lastVoiceNs >= voiceInterval)
        } else if (isMultiHumanCrowdWarn) {
            val crowdCooldownNs = if (quiet) 8_500_000_000L else 5_000_000_000L
            speak = lastCrowdWarnVoiceNs == Long.MIN_VALUE || now - lastCrowdWarnVoiceNs >= crowdCooldownNs
            // Without a voice the crowd notice would be silent; keep one earcon per notice instead.
            beep = !speechAvailable && speak
        } else {
            val interval = if (quiet) 18_000_000_000L else 8_000_000_000L
            val warnApproaching = previous != null &&
                (beepCloser >= 0.14f || (hazard.ttcSec ?: Float.POSITIVE_INFINITY) <= 2.4f) &&
                now - previous.lastBeepNs >= toneTier.cadenceNs
            // Controllers normally carry WARN by vibration. Without a voice, the earcon must carry it too.
            beep = (frame.controllerMode == ControllerMode.NONE || !speechAvailable) &&
                (previous == null || warnApproaching)
            speak = previous == null || voiceCloser >= 0.35f || now - previous.lastVoiceNs >= interval
        }
        if (!beep && !speak) return null

        val key = "${hazard.risk}_${hazard.id}_$now"
        val priority = if (critical) FeedbackPriority.CRITICAL else FeedbackPriority.HIGH
        if (beep) {
            lastEmittedBeepNs = now
            lastEmittedPitchHz = toneTier.pitchHz
            arbiter.submit(
                FeedbackEvent.SpatialBeep(
                    id = "beep_$key",
                    priority = priority,
                    stamp = frame.stamp,
                    worldPosition = hazard.worldPosition,
                    distanceM = hazard.distanceM,
                    risk = hazard.risk,
                    pitchHz = toneTier.pitchHz,
                    durationMs = toneTier.durationMs,
                    doublePulse = toneTier.doublePulse,
                ),
            )
        }
        if (!speak) {
            val deferredVoiceNs = previous?.lastVoiceNs
                ?: if (critical && lastAnyCriticalVoiceNs != Long.MIN_VALUE) lastAnyCriticalVoiceNs else 0L
            val heldSpokenDist = if (critical) hazard.distanceM else (previous?.spokenDistanceM ?: hazard.distanceM)
            hazardAudioRecords[hazard.id] = HazardAudioRecord(
                risk = hazard.risk,
                spokenDistanceM = heldSpokenDist,
                beepDistanceM = if (beep) hazard.distanceM else (previous?.beepDistanceM ?: hazard.distanceM),
                pitchTier = toneTier.tier,
                lastVoiceNs = deferredVoiceNs,
                lastBeepNs = if (beep) now else previous?.lastBeepNs ?: 0L,
                lastSeenNs = now,
            )
            return null
        }
        val text = if (isMultiHumanCrowdWarn) {
            lastCrowdWarnVoiceNs = now
            buildCrowdCorridorPromptZh(nearbyHumans)
        } else {
            val dir = SpatialMath.describeTerseDirectionZh(hazard.azimuthDeg)
            val distance = formatTerseDistanceZh(hazard.distanceM)
            val noun = terseHazardNounZh(hazard)
            "$dir$distance，$noun"
        }
        arbiter.submit(
            FeedbackEvent.VoiceAnnouncement("voice_${hazard.id}", priority, frame.stamp, text, cooldownKey = key),
        )
        if (critical) {
            lastCriticalId = hazard.id
            lastAnyCriticalVoiceNs = now
        }
        hazardAudioRecords[hazard.id] = HazardAudioRecord(
            risk = hazard.risk,
            spokenDistanceM = hazard.distanceM,
            beepDistanceM = if (beep) hazard.distanceM else (previous?.beepDistanceM ?: hazard.distanceM),
            pitchTier = toneTier.tier,
            lastVoiceNs = now,
            lastBeepNs = if (beep) now else previous?.lastBeepNs ?: 0L,
            lastSeenNs = now,
        )
        return text
    }

    private fun buildCrowdCorridorPromptZh(humans: List<Hazard>): String {
        val leftMin = humans.filter { it.azimuthDeg < -8f }.minOfOrNull { it.distanceM } ?: 4.5f
        val rightMin = humans.filter { it.azimuthDeg > 8f }.minOfOrNull { it.distanceM } ?: 4.5f
        return when {
            rightMin >= leftMin + 0.45f -> "人多，靠右"
            leftMin >= rightMin + 0.45f -> "人多，靠左"
            else -> "人多，慢行"
        }
    }
}
