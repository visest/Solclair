package com.blindassist.feature.recognition

import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Pluggable AI recognition router.
 * Selects the highest-priority [RecognitionBackend] that supports [InferenceRequest.task]
 * and satisfies [InferenceRequest.privacy]. Enforces [InferenceRequest.deadlineMs].
 *
 * Ready for future local LiteRT / offline OCR / cloud VLM backends without modifying callers.
 */
class DefaultRecognitionRouter(
    backends: List<RecognitionBackend>,
) : RecognitionRouter {

    private val sortedBackends: List<RecognitionBackend> =
        backends.sortedByDescending { it.priority }

    override suspend fun infer(request: InferenceRequest): RecognitionResult {
        val candidate = sortedBackends.firstOrNull { backend ->
            request.task in backend.supportedTasks && isPrivacyAllowed(
                requested = request.privacy,
                requiredByBackend = backend.requiredPrivacy,
            )
        } ?: return RecognitionResult(
            requestId = request.requestId,
            stamp = request.stamp,
            task = request.task,
            summaryText = "当前未启用可用的识别引擎",
            confidence = 0f,
            backendId = "none",
            isError = true,
        )

        val result = withTimeoutOrNull(request.deadlineMs.coerceAtLeast(100L)) {
            candidate.recognize(request)
        }

        return result ?: RecognitionResult(
            requestId = request.requestId,
            stamp = request.stamp,
            task = request.task,
            summaryText = "识别超时，请保持稳定重试",
            confidence = 0f,
            backendId = candidate.backendId,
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
