package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.VisualSignCategory
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * Deterministic conversion between platform-agnostic RGBA [CapturedImageFrame] and Android [Bitmap],
 * including ultra-fast `< 0.15 ms` optical Gaussian backdrop blur for Apple-style Liquid Glass
 * refraction and clean corner-bracket selection frames for the live inspector preview.
 */
object ImageFrameBitmapConverter {

    private data class SelectionPalette(
        val glowStroke: Int,
        val faintBoxStroke: Int,
        val bracketCore: Int,
        val pillAccent: Int,
    )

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
     * Produces a high-clarity Apple iOS 26 optical frost backdrop (`240×136` 2-pass 5-tap Gaussian frost
     * upscaled bilinearly to `480×270`, equivalent to ~18px optical blur sigma on 2560×1440) with +28%
     * vibrancy saturation so background colors, light patches, and architectural contours remain alive
     * and crystalline behind Liquid Glass rather than collapsing into flat grey mud.
     */
    fun toBlurredBackdropBitmap(
        frame: CapturedImageFrame,
        targetW: Int = 240,
        targetH: Int = 136,
    ): Bitmap {
        val srcW = frame.width.coerceAtLeast(1)
        val srcH = frame.height.coerceAtLeast(1)
        val w = targetW.coerceIn(64, 320)
        val h = targetH.coerceIn(36, 180)
        val count = w * h
        val rBuf = IntArray(count)
        val gBuf = IntArray(count)
        val bBuf = IntArray(count)
        val bytes = frame.rgbaBytes

        for (y in 0 until h) {
            val sy = ((y + 0.5f) * srcH / h).toInt().coerceIn(0, srcH - 1)
            val rowOff = y * w
            for (x in 0 until w) {
                val sx = ((x + 0.5f) * srcW / w).toInt().coerceIn(0, srcW - 1)
                val bi = (sy * srcW + sx) * 4
                rBuf[rowOff + x] = bytes[bi].toInt() and 0xFF
                gBuf[rowOff + x] = bytes[bi + 1].toInt() and 0xFF
                bBuf[rowOff + x] = bytes[bi + 2].toInt() and 0xFF
            }
        }

        val tmpR = IntArray(count)
        val tmpG = IntArray(count)
        val tmpB = IntArray(count)

        // Two separable [1, 2, 3, 2, 1]/9 tent passes -> smooth medium-light optical frost (never muddy soup)
        repeat(2) {
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    val i0 = row + (x - 2).coerceAtLeast(0)
                    val i1 = row + (x - 1).coerceAtLeast(0)
                    val i2 = row + x
                    val i3 = row + (x + 1).coerceAtMost(w - 1)
                    val i4 = row + (x + 2).coerceAtMost(w - 1)
                    tmpR[i2] = (rBuf[i0] + (rBuf[i1] shl 1) + rBuf[i2] * 3 + (rBuf[i3] shl 1) + rBuf[i4]) / 9
                    tmpG[i2] = (gBuf[i0] + (gBuf[i1] shl 1) + gBuf[i2] * 3 + (gBuf[i3] shl 1) + gBuf[i4]) / 9
                    tmpB[i2] = (bBuf[i0] + (bBuf[i1] shl 1) + bBuf[i2] * 3 + (bBuf[i3] shl 1) + bBuf[i4]) / 9
                }
            }
            for (y in 0 until h) {
                val y0 = (y - 2).coerceAtLeast(0) * w
                val y1 = (y - 1).coerceAtLeast(0) * w
                val y2 = y * w
                val y3 = (y + 1).coerceAtMost(h - 1) * w
                val y4 = (y + 2).coerceAtMost(h - 1) * w
                for (x in 0 until w) {
                    val out = y2 + x
                    rBuf[out] = (tmpR[y0 + x] + (tmpR[y1 + x] shl 1) + tmpR[y2 + x] * 3 + (tmpR[y3 + x] shl 1) + tmpR[y4 + x]) / 9
                    gBuf[out] = (tmpG[y0 + x] + (tmpG[y1 + x] shl 1) + tmpG[y2 + x] * 3 + (tmpG[y3 + x] shl 1) + tmpG[y4 + x]) / 9
                    bBuf[out] = (tmpB[y0 + x] + (tmpB[y1 + x] shl 1) + tmpB[y2 + x] * 3 + (tmpB[y3 + x] shl 1) + tmpB[y4 + x]) / 9
                }
            }
        }

        val outArgb = IntArray(count)
        for (i in 0 until count) {
            val r0 = rBuf[i]
            val g0 = gBuf[i]
            val b0 = bBuf[i]
            val lum = (r0 * 77 + g0 * 150 + b0 * 29) shr 8
            val r = (lum + (((r0 - lum) * 126) / 100) + 6).coerceIn(0, 255)
            val g = (lum + (((g0 - lum) * 126) / 100) + 7).coerceIn(0, 255)
            val b = (lum + (((b0 - lum) * 126) / 100) + 9).coerceIn(0, 255)
            outArgb[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val smallBmp = Bitmap.createBitmap(outArgb, w, h, Bitmap.Config.ARGB_8888)
        val smoothBmp = Bitmap.createScaledBitmap(smallBmp, 480, 270, true)
        if (smoothBmp !== smallBmp) {
            smallBmp.recycle()
        }
        return smoothBmp
    }

    // Only the small refraction texture goes to the UI. Never upload a full VST
    // frame to the compositor to illuminate a narrow reading window.
    fun toGlassDetail(frame: CapturedImageFrame): Bitmap {
        val scale = minOf(1f, 384f / maxOf(frame.width, frame.height))
        val w = (frame.width * scale).roundToInt().coerceAtLeast(1)
        val h = (frame.height * scale).roundToInt().coerceAtLeast(1)
        val data = frame.rgbaBytes
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val row = ((y + .5f) * frame.height / h).toInt().coerceAtMost(frame.height - 1) * frame.width
            for (x in 0 until w) {
                val col = ((x + .5f) * frame.width / w).toInt().coerceAtMost(frame.width - 1)
                val offset = 4 * (row + col)
                pixels[y * w + x] = 0xff000000.toInt() or
                    ((data[offset].toInt() and 255) shl 16) or
                    ((data[offset + 1].toInt() and 255) shl 8) or (data[offset + 2].toInt() and 255)
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Renders a true-color RGB verification frame overlaid with clean rounded L-corner bracket
     * selection frames around detected 3D obstacles/pedestrians, 2D traffic signals/signs, and pointing ROIs.
     */
    fun toAnnotatedBitmap(
        frame: CapturedImageFrame,
        detections: List<Salient2DDetection>,
        pointingRoi: Roi?,
        hazards: List<Hazard> = emptyList(),
    ): Bitmap {
        val bitmap = toBitmap(frame, mutable = true)
        val canvas = Canvas(bitmap)
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val scale = (w / 360f).coerceAtLeast(0.80f)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (11.0f * scale).coerceAtLeast(10f)
            isFakeBoldText = true
        }

        // 1. 3D Hazards / Pedestrians with clean L-corner bracket selection frames
        for (hz in hazards.filter { it.risk == RiskLevel.CRITICAL || it.risk == RiskLevel.WARN }.take(4)) {
            val roi = resolveHazardRoi(hz) ?: continue
            val pal = riskPalette(hz.risk)
            drawCornerBracketFrame(canvas, roi, w, h, scale, pal, strokePaint)
            val distStr = "${(hz.distanceM * 10f).roundToInt() / 10f}m"
            val tag = "${hz.label ?: hz.semantic.displayNameZh} · $distStr"
            val tagX = (roi.left * w).coerceIn(4f, (w - 132f * scale).coerceAtLeast(4f))
            val tagY = if (roi.top * h >= 22f * scale) {
                roi.top * h - 5f * scale
            } else {
                (roi.bottom * h + 16f * scale).coerceAtMost(h - 4f)
            }
            drawGlassTag(canvas, tag, tagX, tagY, pal.pillAccent, fillPaint, strokePaint, textPaint, scale)
        }

        // 2. Pointing target selection frame
        if (pointingRoi != null) {
            val pal = skyMintPalette()
            drawCornerBracketFrame(canvas, pointingRoi, w, h, scale, pal, strokePaint)
            drawGlassTag(
                canvas = canvas,
                text = "指向识读区",
                x = (pointingRoi.left * w).coerceIn(4f, (w - 110f * scale).coerceAtLeast(4f)),
                baselineY = (pointingRoi.top * h - 5f * scale).coerceAtLeast(16f * scale),
                accentColor = pal.pillAccent,
                fillPaint = fillPaint,
                strokePaint = strokePaint,
                textPaint = textPaint,
                scale = scale,
            )
        }

        // 3. 2D Traffic Signals & Public Safety Signs
        for (det in detections) {
            val pal = categoryPalette(det.category)
            drawCornerBracketFrame(canvas, det.roi, w, h, scale, pal, strokePaint)
            val distSuffix = det.estimatedDistanceM?.takeIf { it.isFinite() && it > 0.3f }?.let {
                " · ${(it * 10f).roundToInt() / 10f}m"
            }.orEmpty()
            val label = "${det.category.displayNameZh}$distSuffix"
            val tagY = if (det.roi.top * h >= 22f * scale) {
                det.roi.top * h - 5f * scale
            } else {
                (det.roi.bottom * h + 16f * scale).coerceAtMost(h - 4f)
            }
            val tagX = (det.roi.left * w).coerceIn(4f, (w - 140f * scale).coerceAtLeast(4f))
            drawGlassTag(canvas, label, tagX, tagY, pal.pillAccent, fillPaint, strokePaint, textPaint, scale)
        }
        return bitmap
    }

    private fun resolveHazardRoi(hz: Hazard): Roi? {
        if (hz.contourPolygon.size >= 3) {
            val minU = (hz.contourPolygon.minOf { it.u } - 0.012f).coerceIn(0.01f, 0.96f)
            val maxU = (hz.contourPolygon.maxOf { it.u } + 0.012f).coerceIn(minU + 0.03f, 0.99f)
            val minV = (hz.contourPolygon.minOf { it.v } - 0.012f).coerceIn(0.01f, 0.96f)
            val maxV = (hz.contourPolygon.maxOf { it.v } + 0.012f).coerceIn(minV + 0.03f, 0.99f)
            return Roi(minU, minV, maxU, maxV)
        }
        return hz.imageRoi
    }

    private fun drawCornerBracketFrame(
        canvas: Canvas,
        roi: Roi,
        w: Float,
        h: Float,
        scale: Float,
        palette: SelectionPalette,
        strokePaint: Paint,
    ) {
        val left = (roi.left * w).coerceIn(2f, w - 6f)
        val top = (roi.top * h).coerceIn(2f, h - 6f)
        val right = (roi.right * w).coerceIn(left + 8f, w - 2f)
        val bottom = (roi.bottom * h).coerceIn(top + 8f, h - 2f)
        val box = RectF(left, top, right, bottom)
        val r = (minOf(box.width(), box.height()) * 0.16f).coerceIn(4f * scale, 12f * scale)
        val arm = (minOf(box.width(), box.height()) * 0.28f).coerceIn(8f * scale, 22f * scale)

        // Faint full glass guide box
        strokePaint.color = palette.faintBoxStroke
        strokePaint.strokeWidth = 1.0f * scale
        canvas.drawRoundRect(box, r, r, strokePaint)

        val corners = Path().apply {
            // Top-left
            moveTo(left, top + arm)
            lineTo(left, top + r)
            quadTo(left, top, left + r, top)
            lineTo(left + arm, top)
            // Top-right
            moveTo(right - arm, top)
            lineTo(right - r, top)
            quadTo(right, top, right, top + r)
            lineTo(right, top + arm)
            // Bottom-right
            moveTo(right, bottom - arm)
            lineTo(right, bottom - r)
            quadTo(right, bottom, right - r, bottom)
            lineTo(right - arm, bottom)
            // Bottom-left
            moveTo(left + arm, bottom)
            lineTo(left + r, bottom)
            quadTo(left, bottom, left, bottom - r)
            lineTo(left, bottom - arm)
        }

        strokePaint.color = palette.glowStroke
        strokePaint.strokeWidth = 4.6f * scale
        canvas.drawPath(corners, strokePaint)

        strokePaint.color = palette.bracketCore
        strokePaint.strokeWidth = 2.2f * scale
        canvas.drawPath(corners, strokePaint)
    }

    private fun drawGlassTag(
        canvas: Canvas,
        text: String,
        x: Float,
        baselineY: Float,
        accentColor: Int,
        fillPaint: Paint,
        strokePaint: Paint,
        textPaint: Paint,
        scale: Float,
    ) {
        val padX = 6.5f * scale
        val padY = 3.5f * scale
        val tw = textPaint.measureText(text)
        val th = textPaint.textSize
        val box = RectF(x, baselineY - th - padY, x + tw + padX * 2f, baselineY + padY)
        val radius = (box.height() * 0.5f).coerceAtLeast(6f * scale)
        fillPaint.color = Color.argb(148, 22, 30, 44)
        canvas.drawRoundRect(box, radius, radius, fillPaint)
        strokePaint.color = Color.argb(215, 255, 255, 255)
        strokePaint.strokeWidth = (1.1f * scale).coerceAtLeast(1f)
        canvas.drawRoundRect(box, radius, radius, strokePaint)
        textPaint.color = accentColor
        canvas.drawText(text, x + padX, baselineY - 1.2f * scale, textPaint)
        textPaint.color = Color.WHITE
    }

    private fun riskPalette(risk: RiskLevel): SelectionPalette = when (risk) {
        RiskLevel.CRITICAL -> dawnCoralPalette()
        else -> sunlitChampagnePalette()
    }

    private fun categoryPalette(cat: VisualSignCategory): SelectionPalette = when (cat) {
        VisualSignCategory.TRAFFIC_LIGHT_RED,
        VisualSignCategory.SIGN_NO_ENTRY -> dawnCoralPalette()
        VisualSignCategory.TRAFFIC_LIGHT_YELLOW,
        VisualSignCategory.SIGN_CAUTION_HAZARD -> sunlitChampagnePalette()
        VisualSignCategory.TRAFFIC_LIGHT_GREEN,
        VisualSignCategory.SIGN_EMERGENCY_EXIT,
        VisualSignCategory.SIGN_ACCESSIBLE,
        VisualSignCategory.ZEBRA_CROSSING -> skyMintPalette()
    }

    private fun dawnCoralPalette() = SelectionPalette(
        glowStroke = Color.argb(92, 255, 132, 152),
        faintBoxStroke = Color.argb(72, 255, 198, 208),
        bracketCore = Color.argb(250, 255, 240, 244),
        pillAccent = Color.rgb(255, 204, 212),
    )

    private fun sunlitChampagnePalette() = SelectionPalette(
        glowStroke = Color.argb(88, 255, 214, 128),
        faintBoxStroke = Color.argb(72, 255, 242, 204),
        bracketCore = Color.argb(250, 255, 252, 240),
        pillAccent = Color.rgb(255, 238, 184),
    )

    private fun skyMintPalette() = SelectionPalette(
        glowStroke = Color.argb(88, 84, 240, 204),
        faintBoxStroke = Color.argb(72, 180, 255, 236),
        bracketCore = Color.argb(250, 240, 255, 250),
        pillAccent = Color.rgb(164, 255, 228),
    )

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
