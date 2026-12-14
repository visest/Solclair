package com.blindassist.feature.feedback

import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultFeedbackArbiterTest {

    private class RecordingOutput : FeedbackOutputPort {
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
                text = "正前方零点七米，椅子",
                cooldownKey = "chair_1",
            ),
        )
        assertTrue(out.speeches.last().first.priority == FeedbackPriority.CRITICAL)
    }
}
