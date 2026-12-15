package com.blindassist.feature.recognition

import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import com.blindassist.geometry.VisualFrameProcessor
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tries eligible backends in priority order, applying [InferenceRequest.deadlineMs] to each attempt.
 */
class DefaultRecognitionRouter(
    backends: List<RecognitionBackend>,
) : RecognitionRouter {

    private val sortedBackends: List<RecognitionBackend> = buildList {
        addAll(backends)
        if (backends.none { it is Visual2DSignRecognitionBackend }) add(Visual2DSignRecognitionBackend())
    }.sortedByDescending { it.priority }

    override suspend fun infer(request: InferenceRequest): RecognitionResult {
        request.croppedImage?.let { image ->
            val quality = VisualFrameProcessor.assessQuality(image)
            if (!quality.isUsable) {
                return RecognitionResult(
                    request.requestId, request.stamp, request.task,
                    summaryText = quality.issueMessageZh ?: "画面不清晰，请靠近重试",
                    confidence = 0f,
                    backendId = "quality-gate",
                    isError = true,
                )
            }
        }
        var lastFailure: RecognitionResult? = null
        for (backend in sortedBackends) {
            if (request.task !in backend.supportedTasks) continue
            if (!isPrivacyAllowed(request.privacy, backend.requiredPrivacy)) continue

            val result = try {
                withTimeoutOrNull(request.deadlineMs.coerceAtLeast(100L)) {
                    backend.recognize(request)
                }
            } catch (_: TimeoutCancellationException) {
                // A backend can have its own shorter timeout. Propagate cancellation by the caller.
                currentCoroutineContext().ensureActive()
                null
            }
            if (result != null && !result.isError) return result
            lastFailure = result ?: RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "识别超时，请保持稳定重试",
                confidence = 0f,
                backendId = backend.backendId,
                isError = true,
            )
        }

        return lastFailure ?: RecognitionResult(
            requestId = request.requestId,
            stamp = request.stamp,
            task = request.task,
            summaryText = "当前未启用可用的识别引擎",
            confidence = 0f,
            backendId = "none",
            isError = true,
        )
    }

    private fun isPrivacyAllowed(
        requested: PrivacyPolicy,
        requiredByBackend: PrivacyPolicy,
    ): Boolean = when (requested) {
        PrivacyPolicy.LOCAL_SECURE_ONLY -> requiredByBackend == PrivacyPolicy.LOCAL_SECURE_ONLY
        PrivacyPolicy.LOCAL_READBACK_ONLY -> requiredByBackend != PrivacyPolicy.CLOUD_ALLOWED
        PrivacyPolicy.CLOUD_ALLOWED -> true
    }
}
