package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Base64
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.VisualSignCategory
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * Deterministic conversion between platform-agnostic RGBA [CapturedImageFrame] and Android [Bitmap].
 */
object ImageFrameBitmapConverter {

    fun toBitmap(frame: CapturedImageFrame, mutable: Boolean = false): Bitmap {
        val pixelCount = frame.width * frame.height
        val argb = IntArray(pixelCount)
        val bytes = frame.rgbaBytes
        var byteIndex = 0
        for (i in 0 until pixelCount) {
            val r = bytes[byteIndex].toInt() and 0xFF
            val g = bytes[byteIndex + 1].toInt() and 0xFF
            val b = bytes[byteIndex + 2].toInt() and 0xFF
            val a = bytes[byteIndex + 3].toInt() and 0xFF
            argb[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            byteIndex += 4
        }
        if (!mutable) {
            return Bitmap.createBitmap(argb, frame.width, frame.height, Bitmap.Config.ARGB_8888)
        }
        return Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(argb, 0, frame.width, 0, 0, frame.width, frame.height)
        }
    }

    /**
     * Renders a sighted-tester verification bitmap showing the true color RGB frame overlaid with
     * 2D traffic-light / safety-sign bounding boxes and the active pointing ROI rectangle.
     */
    fun toAnnotatedBitmap(
        frame: CapturedImageFrame,
        detections: List<Salient2DDetection>,
        pointingRoi: Roi?,
    ): Bitmap {
        val bitmap = toBitmap(frame, mutable = true)
        val canvas = Canvas(bitmap)
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val scale = (w / 360f).coerceAtLeast(0.75f)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (2.6f * scale).coerceAtLeast(2f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (11.5f * scale).coerceAtLeast(10f)
            isFakeBoldText = true
        }

        if (pointingRoi != null) {
            strokePaint.color = Color.rgb(0, 235, 255)
            val rect = RectF(
                pointingRoi.left * w,
                pointingRoi.top * h,
                pointingRoi.right * w,
                pointingRoi.bottom * h,
            )
            canvas.drawRoundRect(rect, 4f * scale, 4f * scale, strokePaint)
            drawTag(canvas, "指向ROI", rect.left, (rect.top - 3f * scale).coerceAtLeast(14f * scale), Color.argb(210, 0, 120, 150), fillPaint, textPaint, scale)
        }

        for (det in detections) {
            val accent = categoryColor(det.category)
            strokePaint.color = accent
            val rect = RectF(
                det.roi.left * w,
                det.roi.top * h,
                det.roi.right * w,
                det.roi.bottom * h,
            )
            canvas.drawRoundRect(rect, 4f * scale, 4f * scale, strokePaint)
            val pct = (det.confidence * 100f).roundToInt()
            val distSuffix = det.estimatedDistanceM?.takeIf { it.isFinite() && it > 0.3f }?.let {
                " ${(it * 10f).roundToInt() / 10f}m"
            }.orEmpty()
            val label = "${det.category.displayNameZh}$distSuffix $pct%"
            val tagY = if (rect.top >= 18f * scale) rect.top - 3f * scale else (rect.bottom + 14f * scale).coerceAtMost(h - 4f)
            drawTag(canvas, label, rect.left.coerceIn(2f, (w - 135f * scale).coerceAtLeast(2f)), tagY, Color.argb(225, 16, 18, 24), fillPaint, textPaint, scale, accent)
        }
        return bitmap
    }

    private fun drawTag(
        canvas: Canvas,
        text: String,
        x: Float,
        baselineY: Float,
        bgColor: Int,
        fillPaint: Paint,
        textPaint: Paint,
        scale: Float,
        borderColor: Int? = null,
    ) {
        val padX = 5f * scale
        val padY = 3f * scale
        val tw = textPaint.measureText(text)
        val th = textPaint.textSize
        val box = RectF(x, baselineY - th - padY, x + tw + padX * 2f, baselineY + padY)
        fillPaint.color = bgColor
        canvas.drawRoundRect(box, 4f * scale, 4f * scale, fillPaint)
        if (borderColor != null) {
            textPaint.color = borderColor
        } else {
            textPaint.color = Color.WHITE
        }
        canvas.drawText(text, x + padX, baselineY - 1f * scale, textPaint)
        textPaint.color = Color.WHITE
    }

    private fun categoryColor(cat: VisualSignCategory): Int = when (cat) {
        VisualSignCategory.TRAFFIC_LIGHT_RED,
        VisualSignCategory.SIGN_NO_ENTRY -> Color.rgb(255, 69, 58)
        VisualSignCategory.TRAFFIC_LIGHT_YELLOW,
        VisualSignCategory.SIGN_CAUTION_HAZARD -> Color.rgb(255, 214, 10)
        VisualSignCategory.TRAFFIC_LIGHT_GREEN,
        VisualSignCategory.SIGN_EMERGENCY_EXIT -> Color.rgb(48, 209, 88)
        VisualSignCategory.SIGN_ACCESSIBLE -> Color.rgb(64, 156, 255)
        VisualSignCategory.ZEBRA_CROSSING -> Color.rgb(100, 210, 255)
    }

    fun fromBitmap(bitmap: Bitmap, stamp: Stamp): CapturedImageFrame {
        val width = bitmap.width
        val height = bitmap.height
        val pixelCount = width * height
        val argb = IntArray(pixelCount)
        bitmap.getPixels(argb, 0, width, 0, 0, width, height)
        val rgba = ByteArray(pixelCount * 4)
        var byteIndex = 0
        for (i in 0 until pixelCount) {
            val px = argb[i]
            rgba[byteIndex] = ((px shr 16) and 0xFF).toByte()
            rgba[byteIndex + 1] = ((px shr 8) and 0xFF).toByte()
            rgba[byteIndex + 2] = (px and 0xFF).toByte()
            rgba[byteIndex + 3] = ((px ushr 24) and 0xFF).toByte()
            byteIndex += 4
        }
        return CapturedImageFrame(
            stamp = stamp,
            width = width,
            height = height,
            rgbaBytes = rgba,
        )
    }

    fun toPngBase64(frame: CapturedImageFrame): String {
        val bitmap = toBitmap(frame)
        return try {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }
}
