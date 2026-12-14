package com.blindassist.feature.recognition

import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.Stamp
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultRecognitionRouterTest {

    private fun fakeBackend(
        id: String,
        privacy: PrivacyPolicy,
        priority: Int,
        delayMs: Long = 0L,
    ) = object : RecognitionBackend {
        override val backendId = id
        override val supportedTasks = setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.TEXT_OCR)
        override val requiredPrivacy = privacy
        override val priority = priority
        override suspend fun recognize(request: InferenceRequest): RecognitionResult {
            if (delayMs > 0) delay(delayMs)
            return RecognitionResult(request.requestId, request.stamp, request.task, "ok:$id", 0.9f, id)
        }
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
            listOf(fakeBackend("slow", PrivacyPolicy.LOCAL_READBACK_ONLY, priority = 10, delayMs = 2_000L)),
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
    }
}
