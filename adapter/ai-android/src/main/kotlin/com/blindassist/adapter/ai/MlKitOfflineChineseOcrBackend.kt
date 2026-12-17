package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Log
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.TextLineObservation
import com.blindassist.contracts.TextLocatorPort
import com.blindassist.geometry.ImageSpace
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
import kotlinx.coroutines.sync.Mutex
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * Bundled 100% offline Chinese + Latin OCR backend powered by Google ML Kit
 * (`com.google.mlkit:text-recognition-chinese`).
 * Requires zero network connectivity and runs on both PICO headsets and Android/PICO emulators.
 */
class MlKitOfflineChineseOcrBackend : RecognitionBackend, TextLocatorPort {

    companion object {
        private const val TAG = "BlindAssistOcr"
        private const val MIN_OCR_SHORT_EDGE_PX = 180
        private const val BORDER_PAD_PX = 20
    }

    override val backendId: String = "mlkit-chinese-ocr-offline"
    override val supportedTasks: Set<RecognitionTask> = setOf(RecognitionTask.TEXT_OCR)
    override val requiredPrivacy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY
    override val priority: Int = 60

    private val inFlight = Mutex()
    private val client = lazy {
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

        return try {
            val recognizedText = locate(cropped).joinToString("，") { it.text }
            val cleaned = normalizeRecognizedText(recognizedText)
            if (cleaned.isEmpty()) {
                Log.i(TAG, "[OCR empty] req=${request.requestId}")
                RecognitionResult(
                    requestId = request.requestId,
                    stamp = request.stamp,
                    task = request.task,
                    summaryText = "无文字，靠近",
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
                    summaryText = cleaned,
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
                summaryText = "读字异常",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )
        }
    }

    fun close() {
        if (client.isInitialized()) runCatching { client.value.close() }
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

    override suspend fun locate(frame: CapturedImageFrame): List<TextLineObservation> {
        // Keep ownership until the native Task completes even if a gesture interrupts an ambient scan.
        inFlight.lock()
        val bitmap = try {
            val raw = ImageFrameBitmapConverter.toBitmap(frame)
            try { prepareForOcr(raw) } finally { raw.recycle() }
        } catch (t: Throwable) {
            inFlight.unlock()
            throw t
        }
        return suspendCancellableCoroutine { continuation ->
            val task = try {
                client.value.process(InputImage.fromBitmap(bitmap, 0))
            } catch (t: Throwable) {
                bitmap.recycle()
                inFlight.unlock()
                if (continuation.isActive) continuation.resume(emptyList())
                return@suspendCancellableCoroutine
            }
            task.addOnCompleteListener { done ->
                try {
                    if (!continuation.isActive) return@addOnCompleteListener
                    val result = if (done.isSuccessful) {
                        runCatching { lines(done.result, bitmap.width, bitmap.height) }.getOrDefault(emptyList())
                    } else emptyList()
                    continuation.resume(result)
                } finally {
                    bitmap.recycle()
                    inFlight.unlock()
                }
            }
        }
    }

    private fun lines(text: Text, width: Int, height: Int): List<TextLineObservation> {
        val w = (width - 2 * BORDER_PAD_PX).toFloat()
        val h = (height - 2 * BORDER_PAD_PX).toFloat()
        return text.textBlocks.sortedWith(compareBy({ it.boundingBox?.top }, { it.boundingBox?.left }))
            .flatMap { it.lines.sortedBy { line -> line.boundingBox?.top } }
            .mapNotNull { line ->
                val rect = line.boundingBox ?: return@mapNotNull null
                val content = line.text.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                // Subtract the OCR-only white border before normalizing. Uniform scaling cancels out.
                val roi = ImageSpace.clipped(
                    (rect.left - BORDER_PAD_PX) / w, (rect.top - BORDER_PAD_PX) / h,
                    (rect.right - BORDER_PAD_PX) / w, (rect.bottom - BORDER_PAD_PX) / h,
                ) ?: return@mapNotNull null
                TextLineObservation(content, roi, line.confidence.takeIf { it > 0f && it <= 1f })
            }
    }

    private fun normalizeRecognizedText(raw: String): String =
        raw.replace(Regex("[\\r\\n\\t]+"), "，")
            .replace(Regex("\\s{2,}"), " ")
            .replace(Regex("，{2,}"), "，")
            .trim(' ', '，', ',')
}
