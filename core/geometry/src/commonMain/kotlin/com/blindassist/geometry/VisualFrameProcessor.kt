package com.blindassist.geometry

import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.ImageQualityReport
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.Roi
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object VisualFrameProcessor {
    private fun bounds(start: Float, end: Float, length: Int): IntRange {
        val low = (start * length).toInt()
        val high = ceil(end * length).toInt()
        val span = (high - low).coerceAtLeast(4).coerceAtMost(length)
        val first = ((low + high - span) / 2).coerceIn(0, length - span)
        return first until first + span
    }

    /** Includes integer rounding and the minimum sample size used by cropRoi. */
    fun sampledRoi(frame: CapturedImageFrame, roi: Roi): Roi {
        val xs = bounds(roi.left, roi.right, frame.width)
        val ys = bounds(roi.top, roi.bottom, frame.height)
        return Roi(
            xs.first.toFloat() / frame.width, ys.first.toFloat() / frame.height,
            (xs.last + 1f) / frame.width, (ys.last + 1f) / frame.height,
        )
    }

    fun cropRoi(frame: CapturedImageFrame, roi: Roi): CapturedImageFrame {
        val xs = bounds(roi.left, roi.right, frame.width)
        val ys = bounds(roi.top, roi.bottom, frame.height)
        val w = xs.count().coerceAtLeast(4)
        val h = ys.count().coerceAtLeast(4)
        val pixels = ByteArray(w * h * 4)
        for (y in 0 until h) {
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
        val useTiles = w >= 24 && h >= 24
        val tileGradX = if (useTiles) DoubleArray(48) else null
        val tileGradY = if (useTiles) DoubleArray(48) else null
        val tileCrispX = if (useTiles) IntArray(48) else null
        val tileCrispY = if (useTiles) IntArray(48) else null
        val tilePixels = if (useTiles) IntArray(48) else null
        var sum = 0.0
        var glare = 0
        var crispPairsX = 0
        var crispPairsY = 0
        var gradientsX = 0.0
        var gradientsY = 0.0
        for (y in 0 until h) {
            val ty = if (useTiles) (y * 6) / h else 0
            for (x in 0 until w) {
                val luma = frame.rgbaBytes.luminance((y * w + x) * 4)
                sum += luma
                if (luma > 245f) glare++
                val tileIdx = if (useTiles) {
                    val idx = ty * 8 + (x * 8) / w
                    tilePixels!![idx]++
                    idx
                } else {
                    0
                }
                if (x > 0) {
                    val dx = abs(luma - previousRow[x - 1])
                    gradientsX += dx
                    if (dx >= 18f) crispPairsX++
                    if (useTiles) {
                        tileGradX!![tileIdx] += dx
                        if (dx >= 18f) tileCrispX!![tileIdx]++
                    }
                }
                if (y > 0) {
                    val dy = abs(luma - previousRow[x])
                    gradientsY += dy
                    if (dy >= 18f) crispPairsY++
                    if (useTiles) {
                        tileGradY!![tileIdx] += dy
                        if (dy >= 18f) tileCrispY!![tileIdx]++
                    }
                }
                previousRow[x] = luma
            }
        }
        val mean = (sum / (w * h)).toFloat()
        val ratio = glare.toFloat() / (w * h)
        val pairs = (w - 1) * h + (h - 1) * w
        val gradients = gradientsX + gradientsY
        val crispPairs = crispPairsX + crispPairsY
        val sharpness = (gradients / pairs.coerceAtLeast(1)).toFloat()
        val crispRatio = crispPairs.toFloat() / pairs.coerceAtLeast(1)

        var hasSharpLocalTile = false
        if (useTiles) {
            for (t in 0 until 48) {
                val px = tilePixels!![t]
                if (px <= 0) continue
                val gx = tileGradX!![t]
                val gy = tileGradY!![t]
                val cx = tileCrispX!![t]
                val cy = tileCrispY!![t]
                val tileMeanDx = (gx / px).toFloat()
                val tileMeanDy = (gy / px).toFloat()
                val tileMean = ((gx + gy) / (2.0 * px)).toFloat()
                val tileCrispRatio = (cx + cy) / (2f * px)
                val minCrispPerAxis = max(2, px / 180)
                if (tileMean >= 3.4f &&
                    tileCrispRatio >= 0.022f &&
                    min(tileMeanDx, tileMeanDy) >= 1.15f &&
                    min(cx, cy) >= minCrispPerAxis
                ) {
                    hasSharpLocalTile = true
                    break
                }
            }
        }

        val isDirectionalMotionBlur = if (w >= 64 && h >= 48 && !hasSharpLocalTile) {
            val pairsX = ((w - 1) * h).coerceAtLeast(1)
            val pairsY = (w * (h - 1)).coerceAtLeast(1)
            val meanDx = (gradientsX / pairsX).toFloat()
            val meanDy = (gradientsY / pairsY).toFloat()
            val crispRx = crispPairsX.toFloat() / pairsX
            val crispRy = crispPairsY.toFloat() / pairsY
            val maxMean = max(meanDx, meanDy)
            val minMean = min(meanDx, meanDy)
            val maxCrisp = max(crispRx, crispRy)
            val minCrisp = min(crispRx, crispRy)
            maxMean >= 2.2f && minCrisp < 0.0035f && (
                minMean < 1.05f ||
                    minMean < maxMean * 0.22f ||
                    (maxCrisp >= 0.012f && minCrisp <= maxCrisp * 0.08f)
                )
        } else {
            false
        }

        val isBlurry = isDirectionalMotionBlur ||
            (!hasSharpLocalTile && sharpness < 4.5f && (sharpness < 1.6f || crispRatio < 0.008f))
        val issue = when {
            ratio > 0.40f -> "反光，偏转"
            mean < 22f -> "过暗，补光"
            isBlurry -> "模糊，靠近"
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

    /**
     * Clinical Bioptic Telescope localized magnifier (`2x`–`6x` zoom around [focusRoi]) while the global
     * MR viewport stays strictly 1:1 unmagnified (preventing VOR vestibular motion sickness).
     */
    fun renderBiopticMagnifier(
        sourceFrame: CapturedImageFrame,
        focusRoi: Roi,
        zoomFactor: Int = 4,
        filterMode: BiopticFilterMode = BiopticFilterMode.ADAPTIVE_BINARIZED,
        profile: ClinicalColorProfile = ClinicalColorProfile.YELLOW_ON_BLACK,
        outWidth: Int = 180,
        outHeight: Int = 128,
    ): CapturedImageFrame {
        val effZoom = zoomFactor.coerceIn(2, 8).toFloat()
        val cx = ((focusRoi.left + focusRoi.right) * 0.5f).coerceIn(0.08f, 0.92f)
        val cy = ((focusRoi.top + focusRoi.bottom) * 0.5f).coerceIn(0.08f, 0.92f)
        val baseSpanW = max(focusRoi.right - focusRoi.left, 1f / effZoom)
        val baseSpanH = max(focusRoi.bottom - focusRoi.top, 1f / effZoom)
        val zoomedHalfW = (min(baseSpanW, 1f / (effZoom * 0.65f)) * 0.5f).coerceIn(0.045f, 0.45f)
        val zoomedHalfH = (min(baseSpanH, 1f / (effZoom * 0.65f)) * 0.5f).coerceIn(0.045f, 0.45f)

        val u0 = (cx - zoomedHalfW).coerceIn(0f, 0.92f)
        val u1 = (cx + zoomedHalfW).coerceIn(u0 + 0.05f, 1f)
        val v0 = (cy - zoomedHalfH).coerceIn(0f, 0.92f)
        val v1 = (cy + zoomedHalfH).coerceIn(v0 + 0.05f, 1f)

        val ow = outWidth.coerceIn(32, 360)
        val oh = outHeight.coerceIn(24, 260)
        val zoomedRgb = bilinearResampleSubRect(sourceFrame, Roi(u0, v0, u1, v1), ow, oh)

        return when (filterMode) {
            BiopticFilterMode.SOBEL_EDGE -> renderEdgeEnhancedMagnifier(
                frame = zoomedRgb,
                highlightRoi = null,
                edgeColor = profile.biopticTextFgRgba,
                threshold = 58,
            )
            BiopticFilterMode.HIGH_CONTRAST_COLOR -> stretchLocalContrast(zoomedRgb)
            BiopticFilterMode.ADAPTIVE_BINARIZED -> adaptiveBinarizeDocument(
                frame = zoomedRgb,
                fgColor = profile.biopticTextFgRgba,
                bgColor = profile.biopticTextBgRgba,
            )
        }
    }

    private fun bilinearResampleSubRect(
        src: CapturedImageFrame,
        roi: Roi,
        outW: Int,
        outH: Int,
    ): CapturedImageFrame {
        val sw = src.width
        val sh = src.height
        val sBytes = src.rgbaBytes
        val out = ByteArray(outW * outH * 4)

        val startX = roi.left * (sw - 1).coerceAtLeast(1)
        val spanX = (roi.right - roi.left) * (sw - 1).coerceAtLeast(1)
        val startY = roi.top * (sh - 1).coerceAtLeast(1)
        val spanY = (roi.bottom - roi.top) * (sh - 1).coerceAtLeast(1)

        var outIdx = 0
        for (oy in 0 until outH) {
            val fy = (startY + ((oy + 0.5f) / outH) * spanY).coerceIn(0f, (sh - 1).toFloat())
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = min(sh - 1, y0 + 1)
            val wy = fy - y0

            for (ox in 0 until outW) {
                val fx = (startX + ((ox + 0.5f) / outW) * spanX).coerceIn(0f, (sw - 1).toFloat())
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = min(sw - 1, x0 + 1)
                val wx = fx - x0

                val i00 = (y0 * sw + x0) * 4
                val i10 = (y0 * sw + x1) * 4
                val i01 = (y1 * sw + x0) * 4
                val i11 = (y1 * sw + x1) * 4

                val w00 = (1f - wx) * (1f - wy)
                val w10 = wx * (1f - wy)
                val w01 = (1f - wx) * wy
                val w11 = wx * wy

                for (c in 0..2) {
                    val v = sBytes.channel(i00 + c) * w00 +
                        sBytes.channel(i10 + c) * w10 +
                        sBytes.channel(i01 + c) * w01 +
                        sBytes.channel(i11 + c) * w11
                    out[outIdx + c] = v.roundToInt().coerceIn(0, 255).toByte()
                }
                out[outIdx + 3] = 0xFF.toByte()
                outIdx += 4
            }
        }
        return CapturedImageFrame(src.stamp, outW, outH, out)
    }

    private fun adaptiveBinarizeDocument(
        frame: CapturedImageFrame,
        fgColor: RgbaColor,
        bgColor: RgbaColor,
    ): CapturedImageFrame {
        val w = frame.width
        val h = frame.height
        val src = frame.rgbaBytes
        val luma = FloatArray(w * h)
        val stride = w + 1
        val integral = DoubleArray(stride * (h + 1))

        for (y in 0 until h) {
            var rowSum = 0.0
            val lOff = y * w
            val iCurr = (y + 1) * stride
            val iPrev = y * stride
            for (x in 0 until w) {
                val lum = src.luminance((lOff + x) * 4)
                luma[lOff + x] = lum
                rowSum += lum.toDouble()
                integral[iCurr + x + 1] = integral[iPrev + x + 1] + rowSum
            }
        }

        val globalMean = (integral[h * stride + w] / (w * h).coerceAtLeast(1)).toFloat()
        val darkInkOnLightPaper = globalMean >= 118f
        // Wide neighborhood + global anchor prevents hollowing inside 4x-6x magnified bold CJK strokes
        val radius = max(12, min(w, h) / 3)
        val contrastDelta = 8.0f

        fun toByteCh(v: Float) = (v.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
        val fg = byteArrayOf(toByteCh(fgColor.r), toByteCh(fgColor.g), toByteCh(fgColor.b), 0xFF.toByte())
        val bg = byteArrayOf(toByteCh(bgColor.r), toByteCh(bgColor.g), toByteCh(bgColor.b), 0xFF.toByte())
        val mask = BooleanArray(w * h)
        var trueCount = 0

        for (y in 0 until h) {
            val y0 = max(0, y - radius)
            val y1 = min(h - 1, y + radius) + 1
            for (x in 0 until w) {
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius) + 1
                val area = ((x1 - x0) * (y1 - y0)).coerceAtLeast(1)
                val sum = integral[y1 * stride + x1] -
                    integral[y0 * stride + x1] -
                    integral[y1 * stride + x0] +
                    integral[y0 * stride + x0]
                val localMean = (sum / area).toFloat()
                val hybridRef = localMean * 0.72f + globalMean * 0.28f
                val pxLuma = luma[y * w + x]
                val candidate = if (darkInkOnLightPaper) {
                    pxLuma < hybridRef - contrastDelta
                } else {
                    pxLuma > hybridRef + contrastDelta
                }
                mask[y * w + x] = candidate
                if (candidate) trueCount++
            }
        }

        // Typography minority-area invariant: character strokes always occupy < 50% of the reading window,
        // ensuring white-on-colored plaques and dark-on-light labels both normalize to fgColor text on bgColor!
        val invertMask = trueCount * 2 > (w * h)
        val out = ByteArray(w * h * 4)
        for (idx in mask.indices) {
            val isStroke = if (invertMask) !mask[idx] else mask[idx]
            val chosen = if (isStroke) fg else bg
            chosen.copyInto(out, idx * 4)
        }
        return CapturedImageFrame(frame.stamp, w, h, out)
    }

    /** Keep the aspect ratio, punctuation and stroke topology of the camera sample. */
    fun readableCrop(frame: CapturedImageFrame, roi: Roi): CapturedImageFrame =
        stretchLocalContrast(cropRoi(frame, roi))

    private fun stretchLocalContrast(frame: CapturedImageFrame): CapturedImageFrame {
        val src = frame.rgbaBytes
        val out = ByteArray(src.size)
        for (i in src.indices step 4) {
            for (c in 0..2) {
                val v = src.channel(i + c)
                val stretched = (128f + (v - 128f) * 1.48f).roundToInt().coerceIn(0, 255)
                out[i + c] = stretched.toByte()
            }
            out[i + 3] = 0xFF.toByte()
        }
        return frame.copy(rgbaBytes = out)
    }
}
