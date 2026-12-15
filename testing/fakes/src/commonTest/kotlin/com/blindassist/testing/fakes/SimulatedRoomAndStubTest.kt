package com.blindassist.testing.fakes

import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.Stamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.Test

class SimulatedRoomAndStubTest {

    @Test
    fun controllerCycleAndImageFaultsAreReflectedInFrames() = runTest {
        val input = SimulatedRoomSensorInput()
        input.setPointingMode(SimulatedPointingMode.TRIGGER_INSTANT_OCR)
        for (mode in listOf(ControllerMode.NONE, ControllerMode.DUAL, ControllerMode.SINGLE_RIGHT)) {
            val frame = input.frames.first()
            assertEquals(mode, frame.controllerMode)
            assertTrue(frame.secondaryTriggerActive)
            assertEquals(if (mode == ControllerMode.NONE) PointingSource.TOUCH_RAY else PointingSource.CONTROLLER, frame.pointingSource)
            val image = assertNotNull(frame.capturedImage)
            assertEquals(frame.stamp, image.stamp)
            assertEquals(160, image.width)
            assertEquals(120, image.height)
            input.cycleControllerMode()
        }
        assertEquals(ControllerMode.NONE, input.getControllerMode())
        input.setImageQuality(SimulatedImageQuality.GLARE)
        assertTrue(input.frames.first().capturedImage!!.rgbaBytes.all { it.toInt() == -1 })
        input.setImageQuality(SimulatedImageQuality.BLURRY)
        assertEquals(96, input.frames.first().capturedImage!!.rgbaBytes[0].toInt())
    }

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
