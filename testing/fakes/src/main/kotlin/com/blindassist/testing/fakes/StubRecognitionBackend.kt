package com.blindassist.testing.fakes

import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask

/**
 * Deterministic placeholder recognition backend while real AI/OCR/VLM integration is deferred.
 * Implements [RecognitionBackend] cleanly so future offline LiteRT/OCR or cloud VLM adapters
 * can drop in with higher priority without modifying any business module.
 */
class StubRecognitionBackend : RecognitionBackend {
    override val backendId: String = "stub-placeholder-v0"
    override val supportedTasks: Set<RecognitionTask> = setOf(
        RecognitionTask.OBJECT_IDENTIFY,
        RecognitionTask.TEXT_OCR,
    )
    override val requiredPrivacy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY
    override val priority: Int = 10

    override suspend fun recognize(request: InferenceRequest): RecognitionResult {
        val text = when (request.task) {
            RecognitionTask.TEXT_OCR -> when (request.targetIdHint) {
                "sim_sign_exit" -> "朗读文字：安全出口，向右转十米到达电梯间"
                else -> "朗读文字（占位引擎）：${request.targetLabelHint ?: "未检测到清晰文字，请靠近重试"}"
            }
            RecognitionTask.OBJECT_IDENTIFY -> {
                val label = request.targetLabelHint ?: "未知物体"
                "识别结果（占位引擎）：前方指向的是$label"
            }
            RecognitionTask.OBSTACLE_DETECT -> "障碍检测占位"
        }

        return RecognitionResult(
            requestId = request.requestId,
            stamp = request.stamp,
            task = request.task,
            summaryText = text,
            confidence = 0.90f,
            backendId = backendId,
            isError = false,
        )
    }
}
