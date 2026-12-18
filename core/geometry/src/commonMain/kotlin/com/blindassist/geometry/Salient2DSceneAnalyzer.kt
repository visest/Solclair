package com.blindassist.geometry

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.VisualSignCategory
import kotlin.math.roundToInt

/** Local RGBA heuristics. Each invocation owns its scratch space, including concurrent crop scans. */
object Salient2DSceneAnalyzer {
    private const val RED = 1
    private const val GREEN = 2
    private const val AMBER = 3
    private const val BLUE = 4

    private class FrameLumaStats(
        val pPeak: Int,
        val pFloor: Int,
        val meanLuma: Int,
    )

    private class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width = right - left
        val height = bottom - top
        val area = width * height

        fun roi(frame: CapturedImageFrame) = Roi(
            left.toFloat() / frame.width, top.toFloat() / frame.height,
            right.toFloat() / frame.width, bottom.toFloat() / frame.height,
        )
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 255

    private fun luma(r: Int, g: Int, b: Int) = (299 * r + 587 * g + 114 * b) / 1000

    private fun color(r: Int, g: Int, b: Int): Int = when {
        g >= 135 && (r >= 175 && b <= 75 || r >= 185 && b <= 85 && r - b >= 110) -> AMBER
        r >= 152 && g >= 118 && b <= 58 && r >= g && r - b >= 100 && g - b >= 68 -> AMBER
        r >= 145 && r - g >= 65 && r - b >= 65 && (g < 85 || g - b < 45) -> RED
        r >= 118 && g <= 38 && b <= 42 && r - g >= 85 -> RED
        g >= 72 && g - r >= 22 && g - b >= 14 -> GREEN
        g >= 165 && g - r >= 48 && b <= g + 25 && (g - b >= 15 || b >= 110) -> GREEN
        b >= 130 && b - r >= 45 && b - g >= 18 -> BLUE
        else -> 0
    }

    private fun overexposedLampColor(r: Int, g: Int, b: Int): Int = when {
        r >= 205 && g >= 165 && b <= 145 && r - b >= 85 && g - b >= 60 -> AMBER
        r >= 210 && r - g >= 58 && r - b >= 65 -> RED
        g >= 205 && g - r >= 34 && b <= g + 25 && (g - b >= 12 || b >= 110) -> GREEN
        else -> 0
    }

    private fun sampleLumaStats(frame: CapturedImageFrame): FrameLumaStats {
        val w = frame.width
        val h = frame.height
        val pixels = frame.rgbaBytes
        val step = when {
            w < 96 && h < 96 -> 1
            w * h <= 250_000 -> 2
            else -> 3
        }
        val peakHist = IntArray(256)
        val floorHist = IntArray(256)
        var lumaSum = 0L
        var sampled = 0
        var y = 0
        while (y < h) {
            var x = 0
            val rowBase = y * w
            while (x < w) {
                val i = (rowBase + x) * 4
                val r = pixels.u(i)
                val g = pixels.u(i + 1)
                val b = pixels.u(i + 2)
                peakHist[maxOf(r, g, b)]++
                floorHist[minOf(r, g, b)]++
                lumaSum += luma(r, g, b)
                sampled++
                x += step
            }
            y += step
        }
        val safeSampled = sampled.coerceAtLeast(1)
        val topTarget = maxOf(8, safeSampled / 2400).coerceAtMost(safeSampled)
        var acc = 0
        var pPeak = 0
        for (v in 255 downTo 0) {
            acc += peakHist[v]
            if (acc >= topTarget) {
                pPeak = v
                break
            }
        }
        val floorTarget = maxOf(4, safeSampled / 200).coerceAtMost(safeSampled)
        acc = 0
        var pFloor = 255
        for (v in 0..255) {
            acc += floorHist[v]
            if (acc >= floorTarget) {
                pFloor = v
                break
            }
        }
        return FrameLumaStats(pPeak, pFloor, (lumaSum / safeSampled).toInt())
    }

    private fun buildNormalizationLut(stats: FrameLumaStats): IntArray? {
        if (stats.pPeak >= 195 && stats.pFloor <= 52) return null
        if (stats.pFloor >= 55 && stats.meanLuma >= 125 && stats.pPeak - stats.pFloor >= 45) {
            val blackLift = ((stats.pFloor - 18) * 0.85f).toInt().coerceIn(0, 130)
            val denom = (255 - blackLift).coerceAtLeast(1)
            return IntArray(256) { v ->
                ((v - blackLift).coerceAtLeast(0) * 255 / denom).coerceIn(0, 255)
            }
        }
        if (stats.pPeak in 28..194) {
            val gain = (236f / stats.pPeak).coerceIn(1.0f, 3.35f)
            return IntArray(256) { v -> (v * gain).roundToInt().coerceIn(0, 255) }
        }
        return null
    }

    private fun applyLut(frame: CapturedImageFrame, lut: IntArray): CapturedImageFrame {
        val src = frame.rgbaBytes
        val dst = ByteArray(src.size)
        var i = 0
        while (i < src.size) {
            dst[i] = lut[src.u(i)].toByte()
            dst[i + 1] = lut[src.u(i + 1)].toByte()
            dst[i + 2] = lut[src.u(i + 2)].toByte()
            dst[i + 3] = src[i + 3]
            i += 4
        }
        return frame.copy(rgbaBytes = dst)
    }

    fun detectAll(frame: CapturedImageFrame): List<Salient2DDetection> {
        val w = frame.width
        val h = frame.height
        if (w < 3 || h < 3) return emptyList()
        val stats = sampleLumaStats(frame)
        val lut = buildNormalizationLut(stats)
        val workFrame = if (lut != null) applyLut(frame, lut) else frame
        val pixels = workFrame.rgbaBytes
        // A one-pixel empty margin keeps the flood fill from wrapping into adjacent rows.
        val stride = w + 2
        val mask = ByteArray(stride * (h + 2))
        var colored = 0
        var i = 0
        for (y in 1..h) {
            var p = y * stride + 1
            repeat(w) {
                val kind = color(pixels.u(i), pixels.u(i + 1), pixels.u(i + 2))
                if (kind != 0) {
                    mask[p] = kind.toByte()
                    colored++
                }
                i += 4
                p++
            }
        }

        val detections = mutableListOf<Salient2DDetection>()
        if (colored >= 6) {
            val queue = IntArray(colored)
            val offsets = intArrayOf(-1, 1, -stride, stride)
            for (seed in mask.indices) {
                val kind = mask[seed]
                if (kind.toInt() == 0) continue
                queue[0] = seed
                mask[seed] = 0
                var head = 0
                var count = 1
                var left = w
                var right = 0
                var top = h
                var bottom = 0
                while (head < count) {
                    val p = queue[head++]
                    val x = p % stride - 1
                    val y = p / stride - 1
                    left = minOf(left, x)
                    right = maxOf(right, x + 1)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y + 1)
                    for (offset in offsets) {
                        val next = p + offset
                        if (mask[next] == kind) {
                            mask[next] = 0
                            queue[count++] = next
                        }
                    }
                    // A full-width bar can split a plaque into disconnected bands.
                    if (head == count && right - left >= 6 && right - left > (bottom - top) * 1.45f &&
                        (kind.toInt() == RED || kind.toInt() == AMBER)
                    ) {
                        val next = lowerBand(workFrame, mask, kind, Bounds(left, top, right, bottom))
                        if (next != null) {
                            mask[next] = 0
                            queue[count++] = next
                        }
                    }
                }
                if (right - left < 3 || bottom - top < 3 || count < 6) continue
                val box = Bounds(left, top, right, bottom)
                if (count < box.area * 0.20f) continue
                classify(workFrame, box, kind.toInt(), count)?.let { detections += it }
            }
        }
        (crossing(workFrame) ?: crossingLadder(workFrame))?.let { detections += it }
        if (stats.meanLuma >= 135 && detections.none {
                it.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
                    it.category == VisualSignCategory.TRAFFIC_LIGHT_GREEN ||
                    it.category == VisualSignCategory.TRAFFIC_LIGHT_YELLOW
            }
        ) {
            detections += detectOverexposedTrafficSignals(workFrame)
        }
        val filtered = rejectTwinVehicleTaillights(detections)
        return deduplicateNested(filtered.sortedByDescending { it.confidence })
    }

    private fun detectOverexposedTrafficSignals(frame: CapturedImageFrame): List<Salient2DDetection> {
        val w = frame.width
        val h = frame.height
        val pixels = frame.rgbaBytes
        val stride = w + 2
        val mask = ByteArray(stride * (h + 2))
        val scanH = if (h <= 64) h else minOf(h, (h * 0.56f).toInt())
        var colored = 0
        var i = 0
        for (y in 1..scanH) {
            var p = y * stride + 1
            repeat(w) {
                val r = pixels.u(i)
                val g = pixels.u(i + 1)
                val b = pixels.u(i + 2)
                val kind = overexposedLampColor(r, g, b).let { if (it != 0) it else color(r, g, b) }
                if (kind != 0 && kind != BLUE) {
                    mask[p] = kind.toByte()
                    colored++
                }
                i += 4
                p++
            }
        }
        if (colored < 6) return emptyList()
        val found = mutableListOf<Salient2DDetection>()
        val queue = IntArray(colored)
        val offsets = intArrayOf(-1, 1, -stride, stride)
        val minLampDim = maxOf(6, minOf(w, h) / 48)
        val maxLampCenterY = if (h <= 64) 0.53f else 0.46f
        for (seed in mask.indices) {
            val kindByte = mask[seed]
            val kind = kindByte.toInt()
            if (kind == 0) continue
            queue[0] = seed
            mask[seed] = 0
            var head = 0
            var count = 1
            var left = w
            var right = 0
            var top = h
            var bottom = 0
            while (head < count) {
                val p = queue[head++]
                val x = p % stride - 1
                val y = p / stride - 1
                left = minOf(left, x)
                right = maxOf(right, x + 1)
                top = minOf(top, y)
                bottom = maxOf(bottom, y + 1)
                for (offset in offsets) {
                    val next = p + offset
                    if (mask[next] == kindByte) {
                        mask[next] = 0
                        queue[count++] = next
                    }
                }
            }
            val box = Bounds(left, top, right, bottom)
            if (box.width < minLampDim || box.height < minLampDim) continue
            val ratio = box.width.toFloat() / box.height
            val centerY = (box.top + box.bottom) * 0.5f / h
            if (ratio !in 0.72f..1.42f || centerY !in 0.02f..maxLampCenterY) continue
            if (count < box.area * 0.18f) continue

            var hot = 0
            var white = 0
            var outerWhite = 0
            val rimX = maxOf(1, box.width / 5)
            val rimY = maxOf(1, box.height / 5)
            for (y in box.top until box.bottom) {
                var idx = (y * w + box.left) * 4
                val inOuterY = y < box.top + rimY || y >= box.bottom - rimY
                for (x in box.left until box.right) {
                    val r = pixels.u(idx)
                    val g = pixels.u(idx + 1)
                    val b = pixels.u(idx + 2)
                    idx += 4
                    if (r >= 175 && g >= 175 && b >= 175 ||
                        r >= 150 && g >= 156 && b >= 142 && maxOf(r, g, b) - minOf(r, g, b) <= 54
                    ) {
                        white++
                        if (inOuterY || x < box.left + rimX || x >= box.right - rimX) outerWhite++
                    }
                    val pxKind = overexposedLampColor(r, g, b).let { if (it != 0) it else color(r, g, b) }
                    if (pxKind == kind) {
                        when (kind) {
                            RED -> if (r >= 220 && r - g >= 62 && r - b >= 68) hot++
                            GREEN -> if (g >= 215 && g - r >= 36 && b <= g + 25 && (g - b >= 12 || b >= 110)) hot++
                            AMBER -> if (r >= 215 && g >= 175 && b <= 145 && r - b >= 90 && g - b >= 65) hot++
                        }
                    }
                }
            }
            if (count + white < box.area * 0.44f || hot < count * 0.35f || outerWhite >= box.area * 0.24f) continue
            if (isHollowCross(frame, box, kind, allowWhite = true)) continue
            val surround = darkSurround(frame, box, darkLumaThreshold = 112)
            if (!hasSignalHousingSignature(frame, box, kind, surround, darkLumaThreshold = 112)) continue
            if (kind == AMBER && hasOuterAmberPlate(frame, box, relaxed = true)) continue
            val signal = when (kind) {
                RED -> VisualSignCategory.TRAFFIC_LIGHT_RED
                GREEN -> VisualSignCategory.TRAFFIC_LIGHT_GREEN
                else -> VisualSignCategory.TRAFFIC_LIGHT_YELLOW
            }
            found += Salient2DDetection(signal, box.roi(frame), 0.78f + 0.14f * surround, frame.stamp)
        }
        return found
    }

    /**
     * Suppresses horizontally paired symmetric red brake lights or amber turn/hazard lamps on the rear of a
     * vehicle near/below the horizon (`centerY >= 0.36f`), while keeping elevated single or mast-mounted
     * intersection traffic signals intact.
     */
    private fun rejectTwinVehicleTaillights(raw: List<Salient2DDetection>): List<Salient2DDetection> {
        if (raw.size <= 1) return raw
        return raw.filterIndexed { idx, cand ->
            val isRedOrAmberLamp = cand.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
                cand.category == VisualSignCategory.TRAFFIC_LIGHT_YELLOW
            if (!isRedOrAmberLamp) return@filterIndexed true
            val w1 = cand.roi.right - cand.roi.left
            val h1 = cand.roi.bottom - cand.roi.top
            val cx1 = (cand.roi.left + cand.roi.right) * 0.5f
            val cy1 = (cand.roi.top + cand.roi.bottom) * 0.5f
            if (cy1 < 0.36f) return@filterIndexed true
            val hasVehicleTwin = raw.withIndex().any { (otherIdx, other) ->
                if (otherIdx == idx || other.category != cand.category) return@any false
                val w2 = other.roi.right - other.roi.left
                val h2 = other.roi.bottom - other.roi.top
                val cx2 = (other.roi.left + other.roi.right) * 0.5f
                val cy2 = (other.roi.top + other.roi.bottom) * 0.5f
                val maxW = maxOf(w1, w2)
                val maxH = maxOf(h1, h2)
                val area1 = w1 * h1
                val area2 = w2 * h2
                cy2 >= 0.36f &&
                    minOf(area1, area2) >= maxOf(area1, area2) * 0.38f &&
                    kotlin.math.abs(cy1 - cy2) <= maxH * 0.75f &&
                    kotlin.math.abs(cx1 - cx2) in (maxW * 1.3f)..(maxW * 6.8f)
            }
            !hasVehicleTwin
        }
    }

    private fun deduplicateNested(sorted: List<Salient2DDetection>): List<Salient2DDetection> {
        if (sorted.size <= 1) return sorted
        val kept = ArrayList<Salient2DDetection>(sorted.size)
        for (cand in sorted) {
            val candArea = (cand.roi.right - cand.roi.left) * (cand.roi.bottom - cand.roi.top)
            val isContainedInCaution = cand.category == VisualSignCategory.TRAFFIC_LIGHT_YELLOW &&
                sorted.any { outer ->
                    outer !== cand && outer.category == VisualSignCategory.SIGN_CAUTION_HAZARD &&
                        overlapFraction(outer.roi, cand.roi, candArea) >= 0.55f
                }
            if (isContainedInCaution) continue
            val isSameCategoryDuplicate = kept.any { outer ->
                outer.category == cand.category && overlapFraction(outer.roi, cand.roi, candArea) >= 0.65f
            }
            if (!isSameCategoryDuplicate) kept += cand
        }
        return kept
    }

    private fun overlapFraction(outer: Roi, inner: Roi, innerArea: Float): Float {
        if (innerArea <= 0f) return 0f
        val ix = maxOf(0f, minOf(outer.right, inner.right) - maxOf(outer.left, inner.left))
        val iy = maxOf(0f, minOf(outer.bottom, inner.bottom) - maxOf(outer.top, inner.top))
        return (ix * iy) / innerArea
    }

    private fun lowerBand(frame: CapturedImageFrame, mask: ByteArray, kind: Byte, box: Bounds): Int? {
        val x = box.left + box.width / 2
        val pixels = frame.rgbaBytes
        val end = minOf(frame.height, box.bottom + box.width / 2 + 1)
        for (y in box.bottom until end) {
            val p = (y + 1) * (frame.width + 2) + x + 1
            if (mask[p] == kind) return p
            val i = (y * frame.width + x) * 4
            val r = pixels.u(i)
            val g = pixels.u(i + 1)
            val b = pixels.u(i + 2)
            val stripe = if (kind.toInt() == RED) minOf(r, g, b) >= 175 else luma(r, g, b) <= 58
            if (!stripe) break
        }
        return null
    }

    private fun classify(
        frame: CapturedImageFrame,
        box: Bounds,
        kind: Int,
        count: Int,
    ): Salient2DDetection? {
        val ratio = box.width.toFloat() / box.height
        val areaFraction = box.area.toFloat() / (frame.width * frame.height)
        val centerY = (box.top + box.bottom) * 0.5f / frame.height
        val minLampDim = maxOf(6, minOf(frame.width, frame.height) / 48)
        val maxLampCenterY = if (frame.height <= 64) 0.53f else 0.46f
        val lampShape = kind != BLUE &&
            box.width >= minLampDim && box.height >= minLampDim &&
            count >= maxOf(24, (minLampDim * minLampDim) / 2) &&
            ratio in 0.72f..1.42f && centerY in 0.02f..maxLampCenterY &&
            count >= box.area * 0.44f
        val plaqueShape = when (kind) {
            GREEN -> areaFraction >= 0.0018f && ratio in 1.35f..5.5f
            BLUE -> areaFraction >= 0.004f && ratio in 0.68f..1.55f
            RED -> areaFraction >= 0.004f && ratio in 0.70f..1.42f
            else -> areaFraction >= 0.005f && ratio in 0.62f..2.2f
        }
        if (!lampShape && !plaqueShape) return null

        val pixels = frame.rgbaBytes
        var hot = 0
        var white = 0
        var glyph = 0
        var outerWhite = 0
        var dark = 0
        var plaqueColor = 0
        val middleTop = box.top + box.height / 3
        val middleBottom = box.bottom - box.height / 3
        val innerLeft = box.left + box.width / 3
        val innerRight = box.right - box.width / 3
        val rimX = maxOf(1, box.width / 5)
        val rimY = maxOf(1, box.height / 5)
        for (y in box.top until box.bottom) {
            var i = (y * frame.width + box.left) * 4
            val middle = y in middleTop until middleBottom
            val inOuterY = y < box.top + rimY || y >= box.bottom - rimY
            for (x in box.left until box.right) {
                val r = pixels.u(i)
                val g = pixels.u(i + 1)
                val b = pixels.u(i + 2)
                i += 4
                if (r >= 175 && g >= 175 && b >= 175 ||
                    r >= 150 && g >= 156 && b >= 142 && maxOf(r, g, b) - minOf(r, g, b) <= 54
                ) {
                    white++
                    if (middle || x in innerLeft until innerRight) glyph++
                    if (inOuterY || x < box.left + rimX || x >= box.right - rimX) outerWhite++
                } else if (kind == AMBER) {
                    if (luma(r, g, b) <= 82 && maxOf(r, g, b) - minOf(r, g, b) <= 45) dark++
                } else if (luma(r, g, b) <= 58) {
                    dark++
                }
                if (color(r, g, b) != kind) continue
                when (kind) {
                    RED -> if (r >= 180 && r - g >= 92 && r - b >= 90) hot++
                    GREEN -> {
                        if (g >= 165 && g - r >= 48 && b <= g + 25 && (g - b >= 15 || b >= 110)) hot++
                        if (g - r >= 22 && g - b >= 14) plaqueColor++
                    }
                    BLUE -> if (r <= 125 && b - r >= 65 && b - g >= 28) plaqueColor++
                    AMBER -> {
                        if (r >= 185 && r - b >= 110) hot++
                        if (b <= 75) plaqueColor++
                    }
                }
            }
        }

        val surround = darkSurround(frame, box)
        val whiteRatio = white.toFloat() / box.area
        val darkRatio = dark.toFloat() / box.area
        val fill = count.toFloat() / box.area
        fun found(category: VisualSignCategory, confidence: Float) =
            Salient2DDetection(category, box.roi(frame), confidence, frame.stamp)

        if (plaqueShape) {
            when (kind) {
                GREEN -> if ((surround < 0.35f || ratio >= 1.75f && whiteRatio >= 0.08f) &&
                    plaqueColor >= box.area * 0.35f &&
                    darkRatio <= 0.14f && (plaqueColor + white) >= box.area * 0.68f &&
                    whiteRatio in 0.05f..0.55f && glyph >= box.area * 0.03f &&
                    hasColoredMargins(frame, box, GREEN)
                ) return found(VisualSignCategory.SIGN_EMERGENCY_EXIT, 0.77f + 0.14f * fill)
                BLUE -> if (fill >= 0.35f && plaqueColor >= box.area * 0.35f &&
                    whiteRatio in 0.042f..0.50f && glyph >= box.area * 0.025f &&
                    hasColoredMargins(frame, box, BLUE)
                ) {
                    return found(VisualSignCategory.SIGN_ACCESSIBLE, 0.76f + 0.14f * fill)
                }
                RED -> if (surround < 0.45f && hasWhiteBar(frame, box)) {
                    return found(VisualSignCategory.SIGN_NO_ENTRY, 0.85f + 0.10f * fill)
                }
                AMBER -> if (fill >= 0.36f && plaqueColor >= box.area * 0.20f && darkRatio in 0.08f..0.48f &&
                    (surround < 0.45f || areaFraction >= 0.02f) &&
                    hasCleanCautionVerticalMargins(frame, box) &&
                    hasInteriorInk(frame, box)
                ) return found(VisualSignCategory.SIGN_CAUTION_HAZARD, 0.78f + 0.12f * fill)
            }
        }

        if (!lampShape || hot < count * 0.42f || outerWhite >= box.area * 0.18f) return null
        if (isHollowCross(frame, box, kind, allowWhite = false)) return null
        if (!hasSignalHousingSignature(frame, box, kind, surround)) return null
        if (kind == AMBER && hasOuterAmberPlate(frame, box)) return null
        val signal = when (kind) {
            RED -> VisualSignCategory.TRAFFIC_LIGHT_RED
            GREEN -> VisualSignCategory.TRAFFIC_LIGHT_GREEN
            else -> VisualSignCategory.TRAFFIC_LIGHT_YELLOW
        }
        return found(signal, 0.82f + 0.15f * surround)
    }

    private fun isHollowCross(
        frame: CapturedImageFrame,
        box: Bounds,
        kind: Int,
        allowWhite: Boolean,
    ): Boolean {
        val cw = box.width / 3
        val ch = box.height / 3
        if (cw < 2 || ch < 2) return false
        val pixels = frame.rgbaBytes
        val w = frame.width
        fun cornerFilled(x0: Int, y0: Int, x1: Int, y1: Int): Int {
            var filled = 0
            for (y in y0 until y1) {
                var i = (y * w + x0) * 4
                repeat(x1 - x0) {
                    val r = pixels.u(i)
                    val g = pixels.u(i + 1)
                    val b = pixels.u(i + 2)
                    i += 4
                    val matches = color(r, g, b) == kind ||
                        (allowWhite && r >= 175 && g >= 175 && b >= 175) ||
                        (allowWhite && overexposedLampColor(r, g, b) == kind)
                    if (matches) filled++
                }
            }
            return filled
        }
        val total = 4 * cw * ch
        val sum = cornerFilled(box.left, box.top, box.left + cw, box.top + ch) +
            cornerFilled(box.right - cw, box.top, box.right, box.top + ch) +
            cornerFilled(box.left, box.bottom - ch, box.left + cw, box.bottom) +
            cornerFilled(box.right - cw, box.bottom - ch, box.right, box.bottom)
        return sum < total * 0.14f
    }

    /**
     * Distinguishes a real narrow vertical traffic-signal housing (dark body extending below a RED lamp or
     * above a GREEN lamp, isolated from wide background street/sky) from glowing bulbs, lanterns, or stickers
     * sitting inside a wide dark storefront doorway or dark shop window.
     */
    private fun hasSignalHousingSignature(
        frame: CapturedImageFrame,
        box: Bounds,
        kind: Int,
        surround: Float,
        darkLumaThreshold: Int = 80,
    ): Boolean {
        val pixels = frame.rgbaBytes
        val w = frame.width
        val h = frame.height

        fun rectDarkRatio(x0: Int, y0: Int, x1: Int, y1: Int): Float {
            val cx0 = x0.coerceIn(0, w)
            val cx1 = x1.coerceIn(cx0, w)
            val cy0 = y0.coerceIn(0, h)
            val cy1 = y1.coerceIn(cy0, h)
            val total = (cx1 - cx0) * (cy1 - cy0)
            if (total <= 0) return 0f
            var dark = 0
            for (y in cy0 until cy1) {
                var i = (y * w + cx0) * 4
                repeat(cx1 - cx0) {
                    if (luma(pixels.u(i), pixels.u(i + 1), pixels.u(i + 2)) < darkLumaThreshold) dark++
                    i += 4
                }
            }
            return dark.toFloat() / total
        }

        val belowDark = rectDarkRatio(box.left, box.bottom, box.right, box.bottom + maxOf(4, (box.height * 1.6f).toInt()))
        val aboveDark = rectDarkRatio(box.left, box.top - maxOf(4, (box.height * 1.6f).toInt()), box.right, box.top)
        val verticalHousingDark = when (kind) {
            RED -> maxOf(belowDark, (aboveDark + belowDark) * 0.5f)
            GREEN -> maxOf(aboveDark, (aboveDark + belowDark) * 0.5f)
            else -> maxOf(aboveDark, belowDark)
        }

        // Sample 0.6x..1.2x lamp-width outside left & right to detect wide dark shop doorways/windows
        val innerPad = maxOf(2, (box.width * 0.60f).toInt())
        val outerPad = maxOf(innerPad + 2, (box.width * 1.20f).toInt())
        val leftOuter = rectDarkRatio(box.left - outerPad, box.top, box.left - innerPad, box.bottom)
        val rightOuter = rectDarkRatio(box.right + innerPad, box.top, box.right + outerPad, box.bottom)
        val wideLateralDark = (leftOuter + rightOuter) * 0.5f

        // Reject glowing shop-doorway lanterns/bulbs inside wide dark interiors
        if (w > 64 && (wideLateralDark >= 0.52f || wideLateralDark >= 0.34f && verticalHousingDark < 0.62f)) {
            return false
        }
        val minSurround = if (kind == AMBER) 0.40f else 0.42f
        if (surround >= minSurround && verticalHousingDark >= 0.45f) {
            return true
        }
        // Allow top-mounted outdoor hooded signals framed against bright sky when vertical signal body is clear
        return surround >= 0.26f && verticalHousingDark >= 0.72f && wideLateralDark <= 0.32f
    }

    /** Count only the bezel outside the candidate, with extra height for a signal head. */
    private fun darkSurround(frame: CapturedImageFrame, box: Bounds, darkLumaThreshold: Int = 80): Float {
        val padX = maxOf(1, box.width / 5)
        val padY = maxOf(2, box.height / 3)
        val left = maxOf(0, box.left - padX)
        val right = minOf(frame.width, box.right + padX)
        val top = maxOf(0, box.top - padY)
        val bottom = minOf(frame.height, box.bottom + padY)
        val pixels = frame.rgbaBytes
        var dark = 0
        for (y in top until bottom) {
            var x = left
            while (x < right) {
                if (x == box.left && y in box.top until box.bottom) {
                    x = box.right
                    continue
                }
                val i = (y * frame.width + x) * 4
                if (luma(pixels.u(i), pixels.u(i + 1), pixels.u(i + 2)) < darkLumaThreshold) dark++
                x++
            }
        }
        val area = (right - left) * (bottom - top) - box.area
        return dark.toFloat() / maxOf(area, 1)
    }

    private fun hasOuterAmberPlate(frame: CapturedImageFrame, box: Bounds, relaxed: Boolean = false): Boolean {
        val padX = maxOf(6, box.width)
        val padY = maxOf(6, box.height)
        val left = maxOf(0, box.left - padX)
        val right = minOf(frame.width, box.right + padX)
        val top = maxOf(0, box.top - padY)
        val bottom = minOf(frame.height, box.bottom + padY)
        val pixels = frame.rgbaBytes
        var amber = 0
        for (y in top until bottom) {
            var x = left
            while (x < right) {
                if (x == box.left && y in box.top until box.bottom) {
                    x = box.right
                    continue
                }
                val i = (y * frame.width + x) * 4
                val r = pixels.u(i)
                val g = pixels.u(i + 1)
                val b = pixels.u(i + 2)
                if (color(r, g, b) == AMBER || (relaxed && overexposedLampColor(r, g, b) == AMBER)) amber++
                x++
            }
        }
        val ringArea = maxOf(1, (right - left) * (bottom - top) - box.area)
        return amber >= ringArea * 0.08f
    }

    private fun hasColoredMargins(frame: CapturedImageFrame, box: Bounds, kind: Int): Boolean {
        val pixels = frame.rgbaBytes
        val bandH = maxOf(2, box.height / 5)
        val bandW = maxOf(2, box.width / 5)

        fun ratioInRect(x0: Int, y0: Int, x1: Int, y1: Int): Float {
            val total = maxOf(1, (x1 - x0) * (y1 - y0))
            var matching = 0
            for (y in y0 until y1) {
                var i = (y * frame.width + x0) * 4
                repeat(x1 - x0) {
                    if (color(pixels.u(i), pixels.u(i + 1), pixels.u(i + 2)) == kind) matching++
                    i += 4
                }
            }
            return matching.toFloat() / total
        }

        return ratioInRect(box.left, box.top, box.right, minOf(box.bottom, box.top + bandH)) >= 0.25f &&
            ratioInRect(box.left, maxOf(box.top, box.bottom - bandH), box.right, box.bottom) >= 0.25f &&
            ratioInRect(box.left, box.top, minOf(box.right, box.left + bandW), box.bottom) >= 0.25f &&
            ratioInRect(maxOf(box.left, box.right - bandW), box.top, box.right, box.bottom) >= 0.25f
    }

    private fun hasWhiteBar(frame: CapturedImageFrame, box: Bounds): Boolean {
        val pixels = frame.rgbaBytes
        val third = box.height / 3
        for (band in 0..2) {
            val top = when (band) {
                0 -> box.top
                1 -> box.top + third
                else -> box.bottom - third
            }
            val bottom = if (band == 1) box.bottom - third else top + third
            // Ignore the background at the rounded corners of a circular sign.
            val inset = if (band == 1) 0 else box.width / 8
            val area = (bottom - top) * (box.width - 2 * inset)
            var white = 0
            var red = 0
            var longest = 0
            for (y in top until bottom) {
                var run = 0
                for (x in box.left + inset until box.right - inset) {
                    val i = (y * frame.width + x) * 4
                    val r = pixels.u(i)
                    val g = pixels.u(i + 1)
                    val b = pixels.u(i + 2)
                    if (r >= 175 && g >= 175 && b >= 175) {
                        white++
                        longest = maxOf(longest, ++run)
                    } else {
                        run = 0
                        if (color(r, g, b) == RED) red++
                    }
                }
            }
            if (band == 1) {
                if (white < 0.22f * area || longest < 0.40f * box.width) return false
            } else if (white >= 0.25f * area || red < 0.35f * area) return false
        }
        return true
    }

    /**
     * Real caution boards, diamonds, and triangles enclose their dark symbol inside yellow top & bottom margins,
     * whereas a pedestrian wearing a yellow jacket with black backpack straps / dark shirt / sleeve gaps has
     * dark vertical bands piercing directly through the top shoulder edge or bottom waist edge.
     */
    private fun hasCleanCautionVerticalMargins(frame: CapturedImageFrame, box: Bounds): Boolean {
        val pixels = frame.rgbaBytes
        val topH = maxOf(2, box.height / 10)
        val botH = maxOf(2, box.height / 14)

        fun darkFraction(y0: Int, y1: Int): Float {
            val total = maxOf(1, (y1 - y0) * box.width)
            var dark = 0
            for (y in y0 until y1) {
                var i = (y * frame.width + box.left) * 4
                repeat(box.width) {
                    if (luma(pixels.u(i), pixels.u(i + 1), pixels.u(i + 2)) <= 82) dark++
                    i += 4
                }
            }
            return dark.toFloat() / total
        }

        return darkFraction(box.top, minOf(box.bottom, box.top + topH)) <= 0.12f &&
            darkFraction(maxOf(box.top, box.bottom - botH), box.bottom) <= 0.14f
    }

    // Only count dark marks between yellow pixels, excluding corners around a round lamp.
    private fun hasInteriorInk(frame: CapturedImageFrame, box: Bounds): Boolean {
        val pixels = frame.rgbaBytes
        fun scan(lines: Int, length: Int, lineStride: Int, step: Int): Boolean {
            var ink = 0
            for (line in 0 until lines) {
                var i = (box.top * frame.width + box.left + line * lineStride) * 4
                var yellowSeen = false
                var pending = 0
                repeat(length) {
                    val r = pixels.u(i)
                    val g = pixels.u(i + 1)
                    val b = pixels.u(i + 2)
                    if (color(r, g, b) == AMBER) {
                        ink += pending
                        pending = 0
                        yellowSeen = true
                    } else if (yellowSeen && luma(r, g, b) <= 82 && maxOf(r, g, b) - minOf(r, g, b) <= 45) pending++
                    i += step * 4
                }
                if (ink >= box.area * 0.035f) return true
            }
            return false
        }
        return scan(box.height, box.width, frame.width, 1) || scan(box.width, box.height, 1, frame.width)
    }

    private fun crossing(frame: CapturedImageFrame): Salient2DDetection? {
        val start = frame.height * 52 / 100
        val end = frame.height * 96 / 100
        val samples = minOf(10, end - start)
        if (samples < 3) return null
        var band: Bounds? = null
        var hits = 0
        for (s in 0 until samples) {
            val y = start + (end - start - 1) * s / (samples - 1)
            val row = stripeRow(frame, y) ?: continue
            val prev = band
            if (prev == null || row.right <= prev.left || row.left >= prev.right) {
                if (hits >= 3) break
                hits = 1
                band = row
            } else {
                hits++
                band = Bounds(minOf(prev.left, row.left), prev.top, maxOf(prev.right, row.right), row.bottom)
            }
        }
        val found = band ?: return null
        if (hits < 3) return null
        // Refine both edges between sampled rows to keep the ground ROI tight.
        var top = found.top
        var bottom = found.bottom
        while (top > start && stripeRow(frame, top - 1) != null) top--
        while (bottom < end && stripeRow(frame, bottom) != null) bottom++
        val roi = Bounds(found.left, top, found.right, bottom).roi(frame)
        return Salient2DDetection(VisualSignCategory.ZEBRA_CROSSING, roi, 0.70f + hits * 0.015f, frame.stamp)
    }

    /**
     * Detects pedestrian-facing longitudinal "ladder" crosswalks where horizontal white bars
     * alternate vertically with sunlit or shaded gray asphalt along the Y axis.
     */
    private fun crossingLadder(frame: CapturedImageFrame): Salient2DDetection? {
        val yStart = frame.height * 48 / 100
        val yEnd = frame.height * 94 / 100
        if (yEnd - yStart < 20) return null
        val xStart = frame.width * 10 / 100
        val xEnd = frame.width * 90 / 100
        val colSamples = 20
        var band: Bounds? = null
        var hits = 0
        for (s in 0 until colSamples) {
            val x = xStart + (xEnd - xStart - 1) * s / (colSamples - 1)
            val col = stripeColumn(frame, x, yStart, yEnd) ?: continue
            val prev = band
            if (prev == null || x - prev.right > frame.width / 8) {
                if (hits >= 4 && prev != null && prev.width >= frame.width * 0.20f) break
                hits = 1
                band = col
            } else {
                hits++
                band = Bounds(minOf(prev.left, col.left), minOf(prev.top, col.top), maxOf(prev.right, col.right), maxOf(prev.bottom, col.bottom))
            }
        }
        val found = band ?: return null
        if (hits < 4 || found.width < frame.width * 0.20f) return null
        return Salient2DDetection(
            VisualSignCategory.ZEBRA_CROSSING,
            found.roi(frame),
            (0.72f + hits * 0.015f).coerceAtMost(0.92f),
            frame.stamp,
        )
    }

    private fun stripeColumn(frame: CapturedImageFrame, x: Int, yStart: Int, yEnd: Int): Bounds? {
        val pixels = frame.rgbaBytes
        val w = frame.width
        val minRun = maxOf(2, frame.height / 140)
        val maxGap = maxOf(4, frame.height / 45)
        var last = 0
        var transitions = 0
        var top = yEnd
        var bottom = yStart
        var whitePixels = 0
        var whiteLumaSum = 0L
        var darkPixels = 0
        var darkLumaSum = 0L

        fun isLadderCol(): Boolean {
            val span = bottom - top
            if (transitions < 6 || span < frame.height * 0.16f || whitePixels < 4 || darkPixels < 4) return false
            val whiteMean = whiteLumaSum / whitePixels
            val darkMean = darkLumaSum / darkPixels
            return whiteMean - darkMean >= 52 &&
                whitePixels >= span * 0.16f && whitePixels <= span * 0.80f
        }

        var run = 0
        var previousPixel = 0
        var lastEnd = yStart
        for (y in yStart until yEnd) {
            val i = (y * w + x) * 4
            val r = pixels.u(i)
            val g = pixels.u(i + 1)
            val b = pixels.u(i + 2)
            // Neutral achromatic road/paint check (rejects warm brown wooden planks where R - B > 28)
            val chroma = maxOf(r, g, b) - minOf(r, g, b)
            val value = luma(r, g, b)
            val paint = when {
                chroma > 26 -> 0
                value >= 190 -> 1
                value in 30..162 -> -1
                else -> 0
            }
            run = if (paint == previousPixel) run + 1 else 1
            previousPixel = paint
            if (paint == 0 || run < minRun) continue
            if (run == minRun) {
                if (y + 1 - run - lastEnd > maxGap) {
                    if (isLadderCol()) break
                    last = 0
                    transitions = 0
                    top = yEnd
                    bottom = yStart
                    whitePixels = 0
                    whiteLumaSum = 0L
                    darkPixels = 0
                    darkLumaSum = 0L
                }
                if (last != 0 && last != paint) transitions++
                if (paint == 1) top = minOf(top, y + 1 - run)
                last = paint
            }
            lastEnd = y + 1
            if (paint == 1) {
                bottom = lastEnd
                val added = if (run == minRun) run else 1
                whitePixels += added
                whiteLumaSum += value.toLong() * added
            } else {
                val added = if (run == minRun) run else 1
                darkPixels += added
                darkLumaSum += value.toLong() * added
            }
        }
        return if (isLadderCol()) Bounds(x, top, minOf(w, x + maxOf(4, w / 24)), bottom) else null
    }

    private fun stripeRow(frame: CapturedImageFrame, y: Int): Bounds? {
        val pixels = frame.rgbaBytes
        val w = frame.width
        val minRun = maxOf(2, w / 120)
        val maxGap = maxOf(2, w / 55)
        var last = 0
        var transitions = 0
        var left = w
        var right = 0
        var whitePixels = 0
        var whiteLumaSum = 0L
        var darkPixels = 0
        var darkLumaSum = 0L
        // A few thin furniture legs against a pale floor can produce many transitions.
        fun isBand(): Boolean {
            val span = right - left
            if (transitions < 4 || span < w * 0.25f || whitePixels < 4 || darkPixels < 4) return false
            val whiteMean = whiteLumaSum / whitePixels
            val darkMean = darkLumaSum / darkPixels
            return whiteMean - darkMean >= 48 &&
                whitePixels >= span * 0.15f && whitePixels <= span * 0.85f
        }
        var run = 0
        var previousPixel = 0
        var lastEnd = 0
        for (x in 0 until w) {
            val i = (y * w + x) * 4
            val r = pixels.u(i)
            val g = pixels.u(i + 1)
            val b = pixels.u(i + 2)
            val value = luma(r, g, b)
            val chroma = maxOf(r, g, b) - minOf(r, g, b)
            val paint = when {
                // Allow mild red/green traffic-light reflection tint on wet white road paint
                value >= 176 && chroma <= 62 -> 1
                value in 22..156 && chroma <= 48 -> -1
                else -> 0
            }
            run = if (paint == previousPixel) run + 1 else 1
            previousPixel = paint
            if (paint == 0 || run < minRun) continue
            if (run == minRun) {
                if (x + 1 - run - lastEnd > maxGap) {
                    if (isBand()) break
                    last = 0
                    transitions = 0
                    left = w
                    right = 0
                    whitePixels = 0
                    whiteLumaSum = 0L
                    darkPixels = 0
                    darkLumaSum = 0L
                }
                if (last != 0 && last != paint) transitions++
                if (paint == 1) left = minOf(left, x + 1 - run)
                last = paint
            }
            lastEnd = x + 1
            if (paint == 1) {
                right = lastEnd
                val added = if (run == minRun) run else 1
                whitePixels += added
                whiteLumaSum += value.toLong() * added
            } else {
                val added = if (run == minRun) run else 1
                darkPixels += added
                darkLumaSum += value.toLong() * added
            }
        }
        return if (isBand()) Bounds(left, y, right, y + 1) else null
    }
}
