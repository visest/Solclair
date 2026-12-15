package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Log
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * Bundled 100% offline Chinese + Latin OCR backend powered by Google ML Kit
 * (`com.google.mlkit:text-recognition-chinese`).
 * Requires zero network connectivity and runs on both PICO headsets and Android/PICO emulators.
 */
class MlKitOfflineChineseOcrBackend : RecognitionBackend {

    companion object {
        private const val TAG = "BlindAssistOcr"
        private const val MIN_OCR_SHORT_EDGE_PX = 180
        private const val BORDER_PAD_PX = 20
    }

    override val backendId: String = "mlkit-chinese-ocr-offline"
    override val supportedTasks: Set<RecognitionTask> = setOf(RecognitionTask.TEXT_OCR)
    override val requiredPrivacy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY
    override val priority: Int = 60

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(request: InferenceRequest): RecognitionResult {
        val cropped = request.croppedImage
            ?: return RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "未获取到画面区域，无法执行离线文字识别",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )

        val rawBitmap = ImageFrameBitmapConverter.toBitmap(cropped)
        val preparedBitmap = prepareForOcr(rawBitmap)
        if (preparedBitmap !== rawBitmap) {
            rawBitmap.recycle()
        }

        return try {
            // Ownership of preparedBitmap is transferred to runMlKitOcr, which recycles it only
            // inside ML Kit's addOnCompleteListener so async cancellation never touches freed pixels.
            val recognizedText = runMlKitOcr(preparedBitmap)
            val cleaned = normalizeRecognizedText(recognizedText)
            if (cleaned.isEmpty()) {
                Log.i(TAG, "[OCR empty] req=${request.requestId}")
                RecognitionResult(
                    requestId = request.requestId,
                    stamp = request.stamp,
                    task = request.task,
                    summaryText = "未检测到清晰文字，请对准文字区域重试",
                    confidence = 0f,
                    backendId = backendId,
                    isError = true,
                )
            } else {
                Log.i(TAG, "[OCR ok] req=${request.requestId} chars=${cleaned.length}")
                RecognitionResult(
                    requestId = request.requestId,
                    stamp = request.stamp,
                    task = request.task,
                    summaryText = "朗读文字：$cleaned",
                    confidence = 0.93f,
                    backendId = backendId,
                    isError = false,
                )
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.w(TAG, "Offline ML Kit OCR error: ${t.javaClass.simpleName}")
            RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "离线文字识别异常，请稍后重试",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )
        }
    }

    fun close() {
        runCatching { recognizer.close() }
    }

    private fun prepareForOcr(src: Bitmap): Bitmap {
        val shortEdge = minOf(src.width, src.height).coerceAtLeast(1)
        val scale = if (shortEdge < MIN_OCR_SHORT_EDGE_PX) {
            max(2, (MIN_OCR_SHORT_EDGE_PX + shortEdge - 1) / shortEdge).coerceAtMost(4)
        } else {
            1
        }
        val scaled = if (scale > 1) {
            Bitmap.createScaledBitmap(src, src.width * scale, src.height * scale, true)
        } else {
            src
        }
        val padded = Bitmap.createBitmap(
            scaled.width + BORDER_PAD_PX * 2,
            scaled.height + BORDER_PAD_PX * 2,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(padded)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(scaled, BORDER_PAD_PX.toFloat(), BORDER_PAD_PX.toFloat(), null)
        if (scaled !== src) {
            scaled.recycle()
        }
        return padded
    }

    private suspend fun runMlKitOcr(ownedBitmap: Bitmap): String =
        suspendCancellableCoroutine { continuation ->
            val inputImage = try {
                InputImage.fromBitmap(ownedBitmap, 0)
            } catch (t: Throwable) {
                ownedBitmap.recycle()
                if (continuation.isActive) continuation.resume("")
                return@suspendCancellableCoroutine
            }

            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    if (!continuation.isActive) return@addOnSuccessListener
                    val orderedLines = visionText.textBlocks
                        .sortedWith(
                            compareBy<Text.TextBlock>(
                                { it.boundingBox?.top ?: 0 },
                                { it.boundingBox?.left ?: 0 },
                            ),
                        )
                        .flatMap { block ->
                            block.lines.sortedBy { it.boundingBox?.top ?: 0 }.map { it.text.trim() }
                        }
                        .filter { it.isNotEmpty() }
                    continuation.resume(orderedLines.joinToString(separator = "，"))
                }
                .addOnFailureListener { e ->
                    if (!continuation.isActive) return@addOnFailureListener
                    Log.w(TAG, "ML Kit recognizer failed: ${e.javaClass.simpleName}")
                    continuation.resume("")
                }
                .addOnCompleteListener {
                    runCatching { ownedBitmap.recycle() }
                }
        }

    private fun normalizeRecognizedText(raw: String): String =
        raw.replace(Regex("[\\r\\n\\t]+"), "，")
            .replace(Regex("\\s{2,}"), " ")
            .replace(Regex("，{2,}"), "，")
            .trim(' ', '，', ',', '.')
}
