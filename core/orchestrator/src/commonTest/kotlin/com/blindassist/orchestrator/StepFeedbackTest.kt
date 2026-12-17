package com.blindassist.orchestrator

import com.blindassist.contracts.*
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import kotlin.test.*

class StepFeedbackTest : FeedbackOutputPort {
    private val speech = mutableListOf<FeedbackEvent.VoiceAnnouncement>()
    private val taps = mutableListOf<FeedbackEvent.HapticPulse>()
    private val feedback = DefaultFeedbackArbiter(this)
    private val steps = StepFeedback(feedback)

    override fun triggerHaptic(event: FeedbackEvent.HapticPulse) { taps += event }
    override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) { speech += event }
    override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
    override fun stopSpeech() = Unit

    private fun frame(ms: Long) = SensorFrame(Stamp(ms, ms * 1_000_000L), Pose.IDENTITY,
        controllerMode = ControllerMode.SINGLE_LEFT)
    private fun drop(d: Float) = listOf(ElevationHazardMarker("a", NormalizedPoint(.2f, .88f),
        NormalizedPoint(.8f, .88f), d, 12, true, "下行落差约12厘米"))

    @Test fun oneWarningAndOneEscalationForTheSameDrop() {
        assertNull(steps.update(frame(0), drop(1.8f), true, false))
        assertNotNull(steps.update(frame(180), drop(1.7f), true, false))
        assertNull(steps.update(frame(400), drop(1.5f), true, false))
        assertNotNull(steps.update(frame(630), drop(1.05f), true, false))
        assertNull(steps.update(frame(830), drop(.86f), true, false))
        assertEquals(listOf(FeedbackPriority.HIGH, FeedbackPriority.CRITICAL), speech.map { it.priority })
        assertTrue(speech.all { it.text.contains("落差") })
        assertEquals(listOf(HapticTarget.LEFT, HapticTarget.LEFT), taps.map { it.target })
    }

    @Test fun higherPriorityAndTrackingLossSuppressAndMutedUsersGetOneTap() {
        steps.update(frame(0), drop(.8f), true, true)
        steps.update(frame(50).copy(health = TrackingHealth.LOST), drop(.75f), true, false)
        assertTrue(taps.isEmpty())
        steps.update(frame(150), drop(.8f), false, false)
        steps.update(frame(200), drop(.75f), false, false)
        assertTrue(speech.isEmpty())
        assertEquals(FeedbackPriority.CRITICAL, taps.single().priority)
    }

    @Test fun unscannedAlertDoesNotRepeatEveryTimeTheCooldownExpires() {
        val policy = HazardAudioPolicy(feedback)
        val unknown = Hazard("missing", Stamp(1, 2), Vec3.ZERO, Vec3.ZERO, 0f, 0f, null,
            SemanticClass.UNKNOWN, null, 0f, RiskLevel.UNKNOWN)
        for (i in 0..10) policy.update(frame(i * 3000L), listOf(unknown), AcousticProfile.STANDARD)
        assertEquals(listOf("未扫描"), speech.map { it.text })
        policy.update(frame(34_000).copy(health = TrackingHealth.LOST), listOf(unknown), AcousticProfile.STANDARD)
        assertEquals("定位丢失", speech.last().text)
    }
}
