package com.blindassist.testing.fakes

import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.Stamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatedRoomAndStubTest {

    @Test
    fun emitsRoomSceneAndRecognizesPlaceholderTargets() = runTest {
        val input = SimulatedRoomSensorInput(frameIntervalMs = 10L)
        input.setPointingMode(SimulatedPointingMode.POINT_TEXT_OCR)
        val frame = input.frames.first()
        assertTrue(frame.meshSnapshot!!.boxes.size >= 4)
        assertTrue(frame.pinchActive)

        val stub = StubRecognitionBackend()
        val res = stub.recognize(
            InferenceRequest(
                requestId = 1L,
                stamp = Stamp(1L, 1_000L),
                task = RecognitionTask.TEXT_OCR,
                frameRef = frame.imageRef,
                roi = null,
                targetIdHint = "sim_sign_exit",
            ),
        )
        assertTrue(res.summaryText.contains("安全出口"))
    }
}
