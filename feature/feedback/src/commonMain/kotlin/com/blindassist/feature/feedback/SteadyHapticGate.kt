package com.blindassist.feature.feedback

import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.Hazard

/**
 * Habituation guard for directional haptics while the wearer and the obstacle both stay put.
 *
 * - The first [fullRateNs] of an episode keep the arbiter's normal cadence.
 * - A steady WARN then pulses at most every [sparseIntervalNs] and stops after [warnStopNs].
 * - A steady CRITICAL never stops; it keeps one pulse every [criticalIntervalNs].
 * - Closing in by [closeInM], a risk escalation or a change of side starts a new full-rate episode.
 */
class SteadyHapticGate(
    private val fullRateNs: Long = 3_000_000_000L,
    private val sparseIntervalNs: Long = 2_500_000_000L,
    private val warnStopNs: Long = 10_000_000_000L,
    private val criticalIntervalNs: Long = 3_000_000_000L,
    private val closeInM: Float = 0.15f,
) {
    private var key: String? = null
    private var startNs = 0L
    private var nearestM = Float.POSITIVE_INFINITY
    private var lastPulseNs = Long.MIN_VALUE

    fun reset() {
        key = null
        startNs = 0L
        nearestM = Float.POSITIVE_INFINITY
        lastPulseNs = Long.MIN_VALUE
    }

    /** True when [pulse] may be offered to the arbiter. Call [record] only after it was accepted. */
    fun permits(pulse: FeedbackEvent.HapticPulse, hazard: Hazard, nowNs: Long): Boolean {
        val episode = pulse.cooldownKey ?: pulse.id
        val distance = hazard.distanceM.takeIf { it.isFinite() } ?: 0f
        if (episode != key || nowNs < startNs) {
            key = episode
            startNs = nowNs
            nearestM = distance
            lastPulseNs = Long.MIN_VALUE
        } else if (distance < nearestM - closeInM) {
            startNs = nowNs
            nearestM = distance
        } else if (distance < nearestM) {
            nearestM = distance
        }
        val elapsed = nowNs - startNs
        if (elapsed < fullRateNs) return true
        val sinceLast = if (lastPulseNs == Long.MIN_VALUE) Long.MAX_VALUE else nowNs - lastPulseNs
        return if (pulse.priority == FeedbackPriority.CRITICAL) {
            sinceLast >= criticalIntervalNs
        } else {
            elapsed < warnStopNs && sinceLast >= sparseIntervalNs
        }
    }

    fun record(nowNs: Long) {
        lastPulseNs = nowNs
    }
}
