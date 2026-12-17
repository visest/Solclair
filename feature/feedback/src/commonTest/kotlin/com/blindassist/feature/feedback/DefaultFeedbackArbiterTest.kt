package com.blindassist.feature.feedback

import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class DefaultFeedbackArbiterTest {

    private class RecordingOutput : FeedbackOutputPort {
        val pulses = mutableListOf<FeedbackEvent.HapticPulse>()
        override fun triggerHaptic(event: FeedbackEvent.HapticPulse) { pulses += event }

        val beeps = mutableListOf<FeedbackEvent.SpatialBeep>()
        val speeches = mutableListOf<Pair<FeedbackEvent.VoiceAnnouncement, Boolean>>()
        var stopCount = 0

        override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) {
            beeps += event
        }

        override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
            speeches += event to interruptCurrent
        }

        override fun stopSpeech() {
            stopCount += 1
        }
    }

    @Test fun slowReadingExtendsDuckingWithoutDelayingCriticalSpeech() {
        for (rate in listOf(50, 200)) {
            val out = RecordingOutput()
            val arbiter = DefaultFeedbackArbiter(out)
            arbiter.setSpeechRatePercent(rate)
            val reading = FeedbackEvent.VoiceAnnouncement("text", FeedbackPriority.HIGH, Stamp(1, 0), "B207")
            assertTrue(arbiter.submitVoice(reading))
            assertEquals(rate, out.speeches.first().first.speechRatePercent)
            assertEquals(rate == 200, arbiter.submitVoice(reading.copy(id = "quiet", priority = FeedbackPriority.LOW,
                stamp = Stamp(2, 1_400_000_000L), text = "前方有门")))
            assertTrue(arbiter.submitVoice(reading.copy(id = "urgent", priority = FeedbackPriority.CRITICAL,
                stamp = Stamp(3, 1_500_000_000L), text = "台阶")))
            assertTrue(out.speeches.last().second)
        }
    }

    private val planner = HapticPulsePlanner()
    private val hazard = Hazard(
        "chair", Stamp(1, 0), Vec3.FORWARD, Vec3.ZERO, 1.5f, 0f, null, SemanticClass.CHAIR, null, 1f, RiskLevel.WARN,
    )

    @Test
    fun dualControllersEncodeDirectionAndRiskOnlyForActionableHazards() {
        assertNull(planner.plan(hazard, ControllerMode.NONE))
        assertNull(planner.plan(null, ControllerMode.DUAL))
        for (risk in listOf(RiskLevel.LOW, RiskLevel.UNKNOWN)) {
            assertNull(planner.plan(hazard.copy(risk = risk), ControllerMode.SINGLE_LEFT))
        }
        for ((angle, target) in listOf(
            -19f to HapticTarget.LEFT, -18f to HapticTarget.BOTH, 18f to HapticTarget.BOTH, 19f to HapticTarget.RIGHT,
        )) {
            val warn = planner.plan(hazard.copy(azimuthDeg = angle), ControllerMode.DUAL)!!
            assertEquals(target, warn.target)
            assertTrue(warn.level in 130..160)
            assertEquals(160, warn.frequencyHz)
            assertEquals(60, warn.durationMs)
            val critical = planner.plan(hazard.copy(azimuthDeg = angle, risk = RiskLevel.CRITICAL), ControllerMode.DUAL)!!
            assertEquals(target, critical.target)
            assertTrue(critical.level in 220..250)
            assertEquals(300, critical.frequencyHz)
            assertEquals(90, critical.durationMs)
        }
    }

    @Test
    fun singleControllerMirrorsPatternsForCaneSide() {
        for ((mode, sign) in listOf(ControllerMode.SINGLE_LEFT to -1f, ControllerMode.SINGLE_RIGHT to 1f)) {
            fun verify(angle: Float, level: Int, frequency: Int, duration: Int, label: String) {
                val pulse = planner.plan(hazard.copy(azimuthDeg = angle * sign), mode)!!
                assertEquals(if (sign < 0) HapticTarget.LEFT else HapticTarget.RIGHT, pulse.target)
                assertEquals(level, pulse.level)
                assertEquals(frequency, pulse.frequencyHz)
                assertEquals(duration, pulse.durationMs)
                assertEquals(label, pulse.patternLabel)
            }
            verify(18f, 240, 340, 80, "正前高频急促")
            verify(35f, 180, 210, 90, "同侧中频提示")
            verify(-35f, 170, 80, 150, "异侧低频长震")
        }
    }

    @Test
    fun nearContactShortensTheIntervalWithoutContinuousVibration() {
        val arbiter = DefaultFeedbackArbiter(RecordingOutput())
        val pulse = planner.plan(hazard.copy(risk = RiskLevel.CRITICAL), ControllerMode.DUAL)!!
        assertTrue(arbiter.submitHaptic(pulse, 0.8f))
        assertFalse(arbiter.submitHaptic(pulse.copy(stamp = Stamp(2, 300_000_000)), 0f))
        assertTrue(arbiter.submitHaptic(pulse.copy(stamp = Stamp(3, 350_000_000)), 0f))
    }

    @Test
    fun pulseCooldownIncludesBoundaryAndAllowsImmediateEscalation() {
        val out = RecordingOutput()
        val arbiter = DefaultFeedbackArbiter(out)
        fun send(ms: Long, risk: RiskLevel) {
            val obstacle = hazard.copy(stamp = Stamp(ms, ms * 1_000_000), risk = risk)
            arbiter.submit(planner.plan(obstacle, ControllerMode.DUAL)!!)
        }
        send(0, RiskLevel.WARN)
        arbiter.resetAudio()
        send(949, RiskLevel.WARN)
        send(950, RiskLevel.WARN)
        send(951, RiskLevel.CRITICAL)
        send(1370, RiskLevel.CRITICAL)
        send(1371, RiskLevel.CRITICAL)
        assertEquals(listOf(0L, 950L, 951L, 1371L), out.pulses.map { it.stamp.frameId })
    }

    @Test
    fun warnBeepsDuckDuringOcrAndNavigationButCriticalPreemptsImmediately() {
        for (requestId in listOf(42L, null)) {
            val out = RecordingOutput()
            val arbiter = DefaultFeedbackArbiter(out)
            val speech = FeedbackEvent.VoiceAnnouncement(
                if (requestId == null) "navigation" else "ocr",
                if (requestId == null) FeedbackPriority.NORMAL else FeedbackPriority.HIGH,
                Stamp(1, 0), "前方路口请向左转", requestId,
            )
            arbiter.submit(speech)
            val warn = FeedbackEvent.SpatialBeep(
                "chair", FeedbackPriority.HIGH, Stamp(2, 100_000_000), Vec3.FORWARD, 1.5f, RiskLevel.WARN,
            )
            arbiter.submit(warn)
            assertTrue(out.beeps.isEmpty())
            assertEquals(0, out.stopCount)
            val critical = warn.copy(priority = FeedbackPriority.CRITICAL, risk = RiskLevel.CRITICAL)
            arbiter.submit(critical)
            assertEquals(listOf(critical), out.beeps)
            assertEquals(1, out.stopCount)
        }
    }

    @Test
    fun escalationOfTheSameBeepIdPreemptsSpeechInsideWarnCooldown() {
        val out = RecordingOutput()
        val arbiter = DefaultFeedbackArbiter(out)
        val warn = FeedbackEvent.SpatialBeep(
            "chair", FeedbackPriority.HIGH, Stamp(1, 0), Vec3.FORWARD, 1.5f, RiskLevel.WARN,
        )
        arbiter.submit(warn)
        arbiter.submit(FeedbackEvent.VoiceAnnouncement("ocr", FeedbackPriority.HIGH, Stamp(2, 50_000_000), "朗读中"))
        arbiter.submit(
            warn.copy(priority = FeedbackPriority.CRITICAL, risk = RiskLevel.CRITICAL, stamp = Stamp(3, 100_000_000)),
        )
        assertEquals(listOf(RiskLevel.WARN, RiskLevel.CRITICAL), out.beeps.map { it.risk })
        assertEquals(1, out.stopCount)
    }

    @Test
    fun suppressedBeepDoesNotStartCooldownAfterSpeechEnds() {
        val out = RecordingOutput()
        val arbiter = DefaultFeedbackArbiter(out)
        arbiter.submit(FeedbackEvent.VoiceAnnouncement("nav", FeedbackPriority.NORMAL, Stamp(1, 0), "直行"))
        val warn = FeedbackEvent.SpatialBeep(
            "chair", FeedbackPriority.HIGH, Stamp(2, 1_000_000_000), Vec3.FORWARD, 1.5f, RiskLevel.WARN,
        )
        arbiter.submit(warn)
        arbiter.submit(warn.copy(stamp = Stamp(3, 1_200_000_000)))
        assertEquals(3L, out.beeps.single().stamp.frameId)
    }

    @Test
    fun criticalHazardPreemptsNormalOcrReadoutAndDeduplicates() {
        val out = RecordingOutput()
        val arbiter = DefaultFeedbackArbiter(out)

        arbiter.submit(
            FeedbackEvent.VoiceAnnouncement(
                id = "ocr_1",
                priority = FeedbackPriority.NORMAL,
                stamp = Stamp(1L, 1_000_000_000L),
                text = "这是一段较长的包装说明文字内容",
                requestId = 42L,
            ),
        )
        assertEquals(1, out.speeches.size)

        // Critical beep interrupts ongoing normal speech
        arbiter.submit(
            FeedbackEvent.SpatialBeep(
                id = "chair_1",
                priority = FeedbackPriority.CRITICAL,
                stamp = Stamp(2L, 1_100_000_000L),
                worldPosition = Vec3(0f, 1f, -0.7f),
                distanceM = 0.7f,
                risk = RiskLevel.CRITICAL,
            ),
        )
        assertEquals(1, out.beeps.size)
        assertEquals(1, out.stopCount)

        // Repeated critical beep within cooldown is suppressed
        arbiter.submit(
            FeedbackEvent.SpatialBeep(
                id = "chair_1",
                priority = FeedbackPriority.CRITICAL,
                stamp = Stamp(3L, 1_200_000_000L),
                worldPosition = Vec3(0f, 1f, -0.7f),
                distanceM = 0.7f,
                risk = RiskLevel.CRITICAL,
            ),
        )
        assertEquals(1, out.beeps.size)

        // Critical voice overrides cleanly
        arbiter.submit(
            FeedbackEvent.VoiceAnnouncement(
                id = "hazard_voice",
                priority = FeedbackPriority.CRITICAL,
                stamp = Stamp(4L, 1_250_000_000L),
                text = "前半米，椅子",
                cooldownKey = "chair_1",
            ),
        )
        assertTrue(out.speeches.last().first.priority == FeedbackPriority.CRITICAL)

        // Follow-up CRITICAL beep during active CRITICAL speech ducks gain to 0.35 without stopping CRITICAL speech
        arbiter.submit(
            FeedbackEvent.SpatialBeep(
                id = "chair_close_2",
                priority = FeedbackPriority.CRITICAL,
                stamp = Stamp(5L, 1_550_000_000L),
                worldPosition = Vec3(0f, 1f, -0.5f),
                distanceM = 0.5f,
                risk = RiskLevel.CRITICAL,
            ),
        )
        assertEquals(2, out.beeps.size)
        assertEquals(0.35f, out.beeps.last().gain, 0.01f)
        assertEquals(1, out.stopCount)
    }
}
