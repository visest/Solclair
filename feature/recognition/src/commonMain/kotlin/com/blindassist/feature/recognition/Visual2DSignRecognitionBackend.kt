package com.blindassist.feature.recognition

import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.blindassist.geometry.Salient2DSceneAnalyzer

class Visual2DSignRecognitionBackend(override val priority: Int = 58) : RecognitionBackend {
    override val backendId = "visual-2d-sign-detector"
    override val supportedTasks = setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.OBSTACLE_DETECT)
    override val requiredPrivacy = PrivacyPolicy.LOCAL_READBACK_ONLY

    override suspend fun recognize(request: InferenceRequest): RecognitionResult {
        val image = request.croppedImage
        val top = if (image != null && request.task in supportedTasks && request.privacy != PrivacyPolicy.LOCAL_SECURE_ONLY) {
            Salient2DSceneAnalyzer.detectAll(image).firstOrNull { it.confidence >= 0.65f }
        } else null
        return RecognitionResult(
            requestId = request.requestId,
            stamp = request.stamp,
            task = request.task,
            summaryText = if (top != null) {
                "识别标识：${top.category.displayNameZh}，${top.category.defaultAnnouncementZh}。"
            } else "未识别到明确标识",
            confidence = top?.confidence ?: 0f,
            backendId = backendId,
            isError = top == null,
        )
    }
}
