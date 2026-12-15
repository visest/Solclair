package com.blindassist.geometry

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ImageQualityReport
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.Roi
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

object VisualFrameProcessor {
    private fun bounds(start: Float, end: Float, length: Int): IntRange {
        val low = (start * length).toInt()
        val high = ceil(end * length).toInt()
        val span = (high - low).coerceAtLeast(4).coerceAtMost(length)
        val first = ((low + high - span) / 2).coerceIn(0, length - span)
        return first until first + span
    }

    fun cropRoi(frame: CapturedImageFrame, roi: Roi): CapturedImageFrame {
        val xs = bounds(roi.left, roi.right, frame.width)
        val ys = bounds(roi.top, roi.bottom, frame.height)
        val w = xs.count().coerceAtLeast(4)
        val h = ys.count().coerceAtLeast(4)
        val pixels = ByteArray(w * h * 4)
        for (y in 0 until h) {
            // Extend the last row/column only when the source itself is smaller than 4 px.
            val start = ((ys.first + y).coerceAtMost(ys.last) * frame.width + xs.first) * 4
            val end = start + xs.count() * 4
            frame.rgbaBytes.copyInto(pixels, y * w * 4, start, end)
            for (x in xs.count() until w) {
                frame.rgbaBytes.copyInto(pixels, (y * w + x) * 4, end - 4, end)
            }
        }
        return CapturedImageFrame(frame.stamp, w, h, pixels)
    }

    private fun ByteArray.channel(i: Int) = this[i].toInt() and 255

    private fun ByteArray.luminance(i: Int): Float =
        (299 * channel(i) + 587 * channel(i + 1) + 114 * channel(i + 2)) / 1000f

    fun assessQuality(frame: CapturedImageFrame): ImageQualityReport {
        val w = frame.width
        val h = frame.height
        val previousRow = FloatArray(w)
        var sum = 0.0
        var glare = 0
        var crispPairs = 0
        var gradients = 0.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val luma = frame.rgbaBytes.luminance((y * w + x) * 4)
                sum += luma
                if (luma > 245f) glare++
                if (x > 0) {
                    val dx = abs(luma - previousRow[x - 1])
                    gradients += dx
                    if (dx >= 18f) crispPairs++
                }
                if (y > 0) {
                    val dy = abs(luma - previousRow[x])
                    gradients += dy
                    if (dy >= 18f) crispPairs++
                }
                previousRow[x] = luma
            }
        }
        val mean = (sum / (w * h)).toFloat()
        val ratio = glare.toFloat() / (w * h)
        val pairs = (w - 1) * h + (h - 1) * w
        val sharpness = (gradients / pairs.coerceAtLeast(1)).toFloat()
        val crispRatio = crispPairs.toFloat() / pairs.coerceAtLeast(1)
        val isBlurry = sharpness < 4.5f && (sharpness < 1.6f || crispRatio < 0.008f)
        val issue = when {
            ratio > 0.40f -> "画面反光严重，请调整角度"
            mean < 22f -> "画面过暗，请增加照明后重试"
            isBlurry -> "画面模糊，请靠近并保持稳定后重试"
            else -> null
        }
        return ImageQualityReport(mean, ratio, sharpness, issue == null, issue)
    }

    /** Produces a separate local viewport image. Recognition always uses the original pixels. */
    fun renderEdgeEnhancedMagnifier(
        frame: CapturedImageFrame,
        highlightRoi: Roi?,
        edgeColor: RgbaColor,
        threshold: Int = 65,
    ): CapturedImageFrame {
        val w = frame.width
        val h = frame.height
        val src = frame.rgbaBytes
        val dst = ByteArray(src.size)
        fun channel(value: Float) = (value.coerceIn(0f, 1f) * 255).roundToInt().toByte()
        val color = byteArrayOf(channel(edgeColor.r), channel(edgeColor.g), channel(edgeColor.b), channel(edgeColor.a))
        val limit = threshold.coerceAtLeast(0).toFloat()
        val rows = Array(3) { FloatArray(w) }
        for (y in 0 until h) {
            val bottom = rows[y % 3]
            for (x in 0 until w) {
                val i = (y * w + x) * 4
                bottom[x] = src.luminance(i)
                for (c in i..i + 2) dst[c] = (src.channel(c) * 45 / 100).toByte()
                dst[i + 3] = src[i + 3]
            }
            if (y < 2) continue
            val top = rows[(y - 2) % 3]
            val mid = rows[(y - 1) % 3]
            for (x in 1 until w - 1) {
                val gx = top[x + 1] - top[x - 1] + 2 * (mid[x + 1] - mid[x - 1]) +
                    bottom[x + 1] - bottom[x - 1]
                val gy = bottom[x - 1] + 2 * bottom[x] + bottom[x + 1] -
                    top[x - 1] - 2 * top[x] - top[x + 1]
                if (gx * gx + gy * gy > limit * limit) {
                    color.copyInto(dst, ((y - 1) * w + x) * 4)
                }
            }
        }
        if (highlightRoi != null) {
            val xs = bounds(highlightRoi.left, highlightRoi.right, w)
            val ys = bounds(highlightRoi.top, highlightRoi.bottom, h)
            for (y in ys) {
                for (x in xs) {
                    if (x - xs.first < 2 || xs.last - x < 2 || y - ys.first < 2 || ys.last - y < 2) {
                        color.copyInto(dst, (y * w + x) * 4)
                    }
                }
            }
        }
        return frame.copy(rgbaBytes = dst)
    }
}
