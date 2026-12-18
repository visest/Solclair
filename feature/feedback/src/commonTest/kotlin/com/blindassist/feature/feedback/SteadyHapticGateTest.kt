package com.blindassist.feature.feedback

import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SteadyHapticGateTest {
    private class Pulses : FeedbackOutputPort {
        val at = mutableListOf<Long>()
        var now = 0L
        override fun triggerHaptic(event: FeedbackEvent.HapticPulse) { at += now }
        override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
        override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) = Unit
        override fun stopSpeech() = Unit
    }

    private fun hazard(ms: Long, distance: Float, risk: RiskLevel, azimuth: Float = 0f) = Hazard(
        "person", Stamp(ms, ms * 1_000_000L), Vec3.FORWARD, Vec3.ZERO, distance, azimuth, null,
        SemanticClass.HUMAN, null, 1f, risk,
    )

    /** Mirrors the orchestrator: plan, gate, then let the arbiter apply its own cadence. */
    private fun run(frames: Sequence<Hazard>): List<Long> {
        val out = Pulses()
        val arbiter = DefaultFeedbackArbiter(out)
        val planner = HapticPulsePlanner()
        val gate = SteadyHapticGate()
        for (h in frames) {
            val now = h.stamp.timeNs
            out.now = now
            val pulse = planner.plan(h, ControllerMode.DUAL) ?: continue
            if (gate.permits(pulse, h, now) && arbiter.submitHaptic(pulse, h.distanceM)) gate.record(now)
        }
        return out.at
    }

    private fun frames(untilMs: Long, step: Long = 100, make: (Long) -> Hazard) =
        generateSequence(0L) { it + step }.takeWhile { it <= untilMs }.map(make)

    @Test fun aSteadyWarningThinsOutAndThenStops() {
        val pulses = run(frames(16_000) { hazard(it, 1.3f, RiskLevel.WARN) })
        val first = pulses.count { it < 3_000_000_000L }
        val sparse = pulses.filter { it in 3_000_000_000L until 10_000_000_000L }
        assertTrue(first >= 3, "full cadence at first: $pulses")
        assertTrue(sparse.size in 1..3, "sparse middle phase: $sparse")
        assertTrue(sparse.zipWithNext().all { (a, b) -> b - a >= 2_500_000_000L })
        assertTrue(pulses.none { it >= 10_000_000_000L }, "silent after 10 s: $pulses")
    }

    @Test fun aSteadyCriticalNeverStopsButSlowsToEveryThreeSeconds() {
        val pulses = run(frames(20_000) { hazard(it, 0.7f, RiskLevel.CRITICAL) })
        val late = pulses.filter { it >= 6_000_000_000L }
        assertTrue(late.size >= 4, "still reminding: $pulses")
        assertTrue(late.zipWithNext().all { (a, b) -> b - a >= 3_000_000_000L })
        assertTrue(pulses.any { it >= 17_000_000_000L })
    }

    @Test fun closingInOrChangingSideRestoresFullCadence() {
        val approach = run(frames(14_000) { ms ->
            hazard(ms, if (ms < 12_000) 1.6f else 1.3f, RiskLevel.WARN)
        })
        assertTrue(approach.count { it >= 12_000_000_000L } >= 2, "resumed after closing in: $approach")

        val side = run(frames(14_000) { ms ->
            hazard(ms, 1.6f, RiskLevel.WARN, if (ms < 12_000) 0f else 35f)
        })
        assertTrue(side.count { it >= 12_000_000_000L } >= 2, "resumed after side change: $side")
    }

    @Test fun escalationToCriticalIsNeverHeldBack() {
        val pulses = run(frames(12_000) { ms ->
            hazard(ms, if (ms < 11_000) 1.6f else 0.8f, if (ms < 11_000) RiskLevel.WARN else RiskLevel.CRITICAL)
        })
        assertEquals(11_000_000_000L, pulses.first { it >= 11_000_000_000L })
    }
}
