package com.blindassist.feature.recognition

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.VisualSignCategory
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultRecognitionRouterTest {
    private val attempts = mutableListOf<String>()
    private val hybridRequest = InferenceRequest(
        42, Stamp(42, 0), RecognitionTask.TEXT_OCR, null, null,
        deadlineMs = 150L, privacy = PrivacyPolicy.CLOUD_ALLOWED,
    )

    private fun fakeBackend(
        id: String,
        privacy: PrivacyPolicy,
        priority: Int,
        fails: Boolean = false,
        tasks: Set<RecognitionTask> = setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.TEXT_OCR),
        onRecognize: suspend () -> Unit = {},
    ) = object : RecognitionBackend {
        override val backendId = id
        override val supportedTasks = tasks
        override val requiredPrivacy = privacy
        override val priority = priority
        override suspend fun recognize(request: InferenceRequest): RecognitionResult {
            attempts += id
            onRecognize()
            return RecognitionResult(
                request.requestId, request.stamp, request.task, if (fails) "error:$id" else "ok:$id",
                if (fails) 0f else 0.9f, id, isError = fails,
            )
        }
    }

    private fun redSignal(stamp: Stamp): CapturedImageFrame {
        val data = ByteArray(32 * 32 * 4)
        for (i in 0 until 32 * 32) {
            val x = i % 32 - 16
            val y = i / 32 - 16
            val inLamp = x * x + y * y <= 81
            val wall = x !in -12..12
            data[i * 4] = (if (wall) 197 else if (inLamp) 255 else 30).toByte()
            data[i * 4 + 1] = (if (wall) 197 else 35).toByte()
            data[i * 4 + 2] = (if (wall) 197 else 40).toByte()
            data[i * 4 + 3] = -1
        }
        return CapturedImageFrame(stamp, 32, 32, data)
    }

    @Test
    fun builtInSignDetectorPrecedesOfflineObjectRecognitionAndFallsBackOnMiss() = runTest {
        val router = DefaultRecognitionRouter(listOf(fakeBackend("objects", PrivacyPolicy.LOCAL_READBACK_ONLY, 55)))
        val backend = Visual2DSignRecognitionBackend()
        assertEquals(58, backend.priority)
        assertEquals(PrivacyPolicy.LOCAL_READBACK_ONLY, backend.requiredPrivacy)
        val stamp = Stamp(12, 300)
        val image = redSignal(stamp)
        val request = InferenceRequest(42, stamp, RecognitionTask.OBJECT_IDENTIFY, null, null, croppedImage = image)
        for (task in listOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.OBSTACLE_DETECT)) {
            val result = router.infer(request.copy(task = task))
            assertEquals("visual-2d-sign-detector", result.backendId)
            assertFalse(result.isError)
            assertTrue(result.confidence >= 0.65f)
            assertTrue(result.summaryText.contains(VisualSignCategory.TRAFFIC_LIGHT_RED.defaultAnnouncementZh))
            assertEquals(stamp, result.stamp)
            assertEquals(42L, result.requestId)
            assertEquals(task, result.task)
        }
        assertTrue(attempts.isEmpty())
        val gray = image.copy(rgbaBytes = ByteArray(image.rgbaBytes.size) { i -> if (i / 4 % 2 == 0) 55 else 125 })
        assertTrue(backend.recognize(request.copy(croppedImage = null)).isError)
        assertTrue(backend.recognize(request.copy(croppedImage = gray)).isError)
        assertEquals("objects", router.infer(request.copy(croppedImage = gray)).backendId)
        assertEquals(listOf("objects"), attempts)
        assertTrue(router.infer(request.copy(privacy = PrivacyPolicy.LOCAL_SECURE_ONLY)).isError)
        assertEquals("objects", router.infer(request.copy(task = RecognitionTask.TEXT_OCR)).backendId)
    }

    @Test
    fun explicitSignPriorityOverridesTheBuiltInRegistration() = runTest {
        val sign = Visual2DSignRecognitionBackend(priority = 1)
        val router = DefaultRecognitionRouter(listOf(sign, fakeBackend("objects", PrivacyPolicy.LOCAL_READBACK_ONLY, 55)))
        val result = router.infer(
            hybridRequest.copy(task = RecognitionTask.OBJECT_IDENTIFY, croppedImage = redSignal(hybridRequest.stamp)),
        )
        assertEquals("objects", result.backendId)
        assertEquals(listOf("objects"), attempts)
    }

    @Test
    fun hybridCloudFallsBackToOfflineOcrAndStopsAtFirstSuccess() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("local-ocr", PrivacyPolicy.LOCAL_READBACK_ONLY, priority = 50),
                fakeBackend("cloud-vlm", PrivacyPolicy.CLOUD_ALLOWED, priority = 100, fails = true),
                fakeBackend("stub", PrivacyPolicy.LOCAL_SECURE_ONLY, priority = 10),
            ),
        )
        val result = router.infer(hybridRequest)
        assertEquals(listOf("cloud-vlm", "local-ocr"), attempts)
        assertFalse(result.isError)
        assertEquals("local-ocr", result.backendId)
    }

    @Test
    fun routerAndBackendTimeoutsBothAllowFallback() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("slow", PrivacyPolicy.CLOUD_ALLOWED, 100) { delay(2_000L) },
                fakeBackend("short-timeout", PrivacyPolicy.CLOUD_ALLOWED, 90) { withTimeout(20L) { delay(50L) } },
                fakeBackend("local", PrivacyPolicy.LOCAL_READBACK_ONLY, 50),
            ),
        )
        assertEquals("local", router.infer(hybridRequest).backendId)
        assertEquals(listOf("slow", "short-timeout", "local"), attempts)
    }

    @Test
    fun finalTimeoutReplacesAnEarlierError() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("cloud", PrivacyPolicy.CLOUD_ALLOWED, 100, fails = true),
                fakeBackend("local", PrivacyPolicy.LOCAL_READBACK_ONLY, 50) { delay(2_000L) },
            ),
        )
        val result = router.infer(hybridRequest)
        assertEquals(listOf("cloud", "local"), attempts)
        assertTrue(result.isError)
        assertEquals("local", result.backendId)
        assertTrue(result.summaryText.contains("超时"))
    }

    @Test
    fun callerTimeoutCancelsRecognitionWithoutStartingFallback() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("cloud", PrivacyPolicy.CLOUD_ALLOWED, 100) { delay(2_000L) },
                fakeBackend("local", PrivacyPolicy.LOCAL_READBACK_ONLY, 50),
            ),
        )
        assertNull(withTimeoutOrNull(10L) { router.infer(hybridRequest) })
        assertEquals(listOf("cloud"), attempts)
    }

    @Test
    fun returnsLastEligibleErrorAndSkipsForbiddenAndUnsupportedFallbacks() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("first", PrivacyPolicy.LOCAL_READBACK_ONLY, 100, fails = true),
                fakeBackend("cloud", PrivacyPolicy.CLOUD_ALLOWED, 90),
                fakeBackend("object", PrivacyPolicy.LOCAL_SECURE_ONLY, 80, tasks = setOf(RecognitionTask.OBJECT_IDENTIFY)),
                fakeBackend("last", PrivacyPolicy.LOCAL_SECURE_ONLY, 50, fails = true),
            ),
        )
        val result = router.infer(hybridRequest.copy(privacy = PrivacyPolicy.LOCAL_READBACK_ONLY))
        assertEquals(listOf("first", "last"), attempts)
        assertTrue(result.isError)
        assertEquals("error:last", result.summaryText)
    }

    @Test
    fun darkBlurredAndOverexposedCropsAreRejectedBeforeBackendSelection() = runTest {
        val stamp = Stamp(42, 0)
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("cloud", PrivacyPolicy.CLOUD_ALLOWED, 100),
                fakeBackend("local", PrivacyPolicy.LOCAL_READBACK_ONLY, 50),
            ),
        )
        for (value in listOf(0, 127, 255)) {
            val image = CapturedImageFrame(stamp, 4, 4, ByteArray(64) { value.toByte() })
            val request = InferenceRequest(
                42, stamp, RecognitionTask.TEXT_OCR, null, null,
                privacy = PrivacyPolicy.CLOUD_ALLOWED, croppedImage = image,
            )
            val result = router.infer(request)
            assertEquals("quality-gate", result.backendId)
            assertTrue(result.isError)
            assertTrue(result.summaryText.isNotBlank() && result.summaryText.length <= 6, result.summaryText)
            assertEquals(0f, result.confidence)
            assertEquals(stamp, result.stamp)
        }
        assertTrue(attempts.isEmpty())
    }

    @Test
    fun respectsPrivacyBoundaryAndPriority() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(
                fakeBackend("cloud-vlm", PrivacyPolicy.CLOUD_ALLOWED, priority = 100),
                fakeBackend("local-ocr", PrivacyPolicy.LOCAL_READBACK_ONLY, priority = 50),
            ),
        )

        val localOnly = router.infer(
            InferenceRequest(
                requestId = 1L,
                stamp = Stamp(1L, 1_000L),
                task = RecognitionTask.TEXT_OCR,
                frameRef = null,
                roi = null,
                privacy = PrivacyPolicy.LOCAL_READBACK_ONLY,
            ),
        )
        assertEquals("local-ocr", localOnly.backendId)

        val cloudAllowed = router.infer(
            InferenceRequest(
                requestId = 2L,
                stamp = Stamp(2L, 2_000L),
                task = RecognitionTask.OBJECT_IDENTIFY,
                frameRef = null,
                roi = null,
                privacy = PrivacyPolicy.CLOUD_ALLOWED,
            ),
        )
        assertEquals("cloud-vlm", cloudAllowed.backendId)
    }

    @Test
    fun enforcesDeadlineTimeout() = runTest {
        val router = DefaultRecognitionRouter(
            listOf(fakeBackend("slow", PrivacyPolicy.LOCAL_READBACK_ONLY, priority = 10) { delay(2_000L) }),
        )
        val res = router.infer(
            InferenceRequest(
                requestId = 3L,
                stamp = Stamp(3L, 3_000L),
                task = RecognitionTask.OBJECT_IDENTIFY,
                frameRef = null,
                roi = null,
                deadlineMs = 150L,
            ),
        )
        assertTrue(res.isError)
        assertEquals("slow", res.backendId)
        assertTrue(res.summaryText.contains("超时"))
    }
}
