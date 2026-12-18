package com.blindassist.geometry

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Stamp
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisualFrameProcessorTest {
    private val stamp = Stamp(10, 20)
    private val yellow = RgbaColor(1f, 1f, 0f)
    private fun gray(w: Int, h: Int, intensity: (Int, Int) -> Int) = CapturedImageFrame(
        stamp, w, h, ByteArray(w * h * 4) { i ->
            if (i % 4 == 3) -1 else intensity(i / 4 % w, i / 4 / w).toByte()
        },
    )

    private fun CapturedImageFrame.pixel(x: Int, y: Int) = (0..3).map {
        rgbaBytes[(y * width + x) * 4 + it].toInt() and 255
    }

    @Test
    fun cropPreservesCoordinatesAtImageEdgesAndExpandsTinyAreas() {
        val image = gray(10, 8) { x, y -> y * 10 + x }
        val crop = VisualFrameProcessor.cropRoi(image, Roi(1f, 1f, 1f, 1f))
        assertEquals(stamp, crop.stamp)
        assertEquals(4, crop.width)
        assertEquals(4, crop.height)
        assertEquals(image.pixel(6, 4), crop.pixel(0, 0))
        assertEquals(image.pixel(9, 7), crop.pixel(3, 3))
        assertContentEquals(image.rgbaBytes, VisualFrameProcessor.cropRoi(image, Roi.FULL).rgbaBytes)
        val tiny = VisualFrameProcessor.cropRoi(gray(1, 2) { _, y -> y }, Roi.FULL)
        assertEquals(64, tiny.rgbaBytes.size)
        assertEquals(1, tiny.pixel(3, 3).first())
    }

    @Test
    fun measuresUnsignedLuminanceGradientsAndGlare() {
        val red = CapturedImageFrame(stamp, 1, 1, byteArrayOf(-1, 0, 0, -1))
        assertEquals(76.245f, VisualFrameProcessor.assessQuality(red).meanLuminance, 0.001f)
        val sharp = VisualFrameProcessor.assessQuality(gray(10, 1) { x, _ -> if (x < 4) 255 else 100 })
        assertEquals(0.40f, sharp.glareRatio)
        assertEquals(155f / 9, sharp.sharpnessScore, 0.001f)
        assertTrue(sharp.isUsable)
        for ((value, issue) in listOf(0 to "过暗", 245 to "模糊", 246 to "反光")) {
            val report = VisualFrameProcessor.assessQuality(gray(6, 5) { _, _ -> value })
            assertFalse(report.isUsable)
            assertTrue(report.issueMessageZh.orEmpty().contains(issue))
        }
    }

    @Test
    fun sobelHighlightsHorizontalAndVerticalStepsAndLeavesInputIntact() {
        val image = gray(12, 12) { x, y -> if (x >= 6 && y >= 6) 200 else 100 }
        val original = image.rgbaBytes.copyOf()
        val enhanced = VisualFrameProcessor.renderEdgeEnhancedMagnifier(image, null, yellow)
        val edge = listOf(255, 255, 0, 255)
        assertEquals(edge, enhanced.pixel(5, 9))
        assertEquals(edge, enhanced.pixel(9, 6))
        assertEquals(listOf(45, 45, 45, 255), enhanced.pixel(3, 3))
        assertContentEquals(original, image.rgbaBytes)
        val boxed = VisualFrameProcessor.renderEdgeEnhancedMagnifier(image, Roi(0.25f, 0.25f, 0.75f, 0.75f), yellow, 1000)
        assertEquals(edge, boxed.pixel(3, 5))
        assertEquals(edge, boxed.pixel(4, 5))
        assertEquals(listOf(45, 45, 45, 255), boxed.pixel(5, 5))
        assertEquals(listOf(90, 90, 90, 255), boxed.pixel(6, 6))
    }

    @Test
    fun biopticMagnifierAdaptiveBinarizesBothLightPaperAndDarkSignIntoClinicalColors() {
        // 1. Light medicine label paper (210) with dark printed character bar (55) -> pure #FFFF00 on #000000
        val lightLabel = gray(40, 30) { x, y -> if (x in 18..21 && y in 10..20) 55 else 210 }
        val binYellow = VisualFrameProcessor.renderBiopticMagnifier(
            sourceFrame = lightLabel,
            focusRoi = Roi(0.35f, 0.25f, 0.65f, 0.75f),
            zoomFactor = 4,
            filterMode = com.blindassist.contracts.BiopticFilterMode.ADAPTIVE_BINARIZED,
            profile = com.blindassist.contracts.ClinicalColorProfile.YELLOW_ON_BLACK,
            outWidth = 64,
            outHeight = 48,
        )
        assertEquals(64, binYellow.width)
        assertEquals(48, binYellow.height)
        // Center stroke must be pure high-luminance yellow (255, 255, 0), margin must be pure black (0, 0, 0)
        assertEquals(listOf(255, 255, 0, 255), binYellow.pixel(32, 24))
        assertEquals(listOf(0, 0, 0, 255), binYellow.pixel(2, 2))

        // 2. Dark signboard (35) with bright white lettering (225) -> ALSO normalized to #FFFF00 letters on #000000!
        val darkSign = gray(40, 30) { x, y -> if (x in 18..21 && y in 10..20) 225 else 35 }
        val binDarkSign = VisualFrameProcessor.renderBiopticMagnifier(
            sourceFrame = darkSign,
            focusRoi = Roi(0.35f, 0.25f, 0.65f, 0.75f),
            zoomFactor = 4,
            filterMode = com.blindassist.contracts.BiopticFilterMode.ADAPTIVE_BINARIZED,
            profile = com.blindassist.contracts.ClinicalColorProfile.YELLOW_ON_BLACK,
            outWidth = 64,
            outHeight = 48,
        )
        assertEquals(listOf(255, 255, 0, 255), binDarkSign.pixel(32, 24))
        assertEquals(listOf(0, 0, 0, 255), binDarkSign.pixel(2, 2))
    }

    private fun boxBlur1D(frame: CapturedImageFrame, radiusX: Int, radiusY: Int): CapturedImageFrame {
        val w = frame.width
        val h = frame.height
        val src = frame.rgbaBytes
        val temp = ByteArray(src.size)
        if (radiusX > 0) {
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val x0 = maxOf(0, x - radiusX)
                    val x1 = minOf(w - 1, x + radiusX)
                    val count = x1 - x0 + 1
                    for (c in 0..2) {
                        var acc = 0
                        for (sx in x0..x1) acc += src[(y * w + sx) * 4 + c].toInt() and 255
                        temp[(y * w + x) * 4 + c] = (acc / count).toByte()
                    }
                    temp[(y * w + x) * 4 + 3] = -1
                }
            }
        } else {
            src.copyInto(temp)
        }
        if (radiusY <= 0) return frame.copy(rgbaBytes = temp)
        val out = ByteArray(src.size)
        for (y in 0 until h) {
            val y0 = maxOf(0, y - radiusY)
            val y1 = minOf(h - 1, y + radiusY)
            val count = y1 - y0 + 1
            for (x in 0 until w) {
                for (c in 0..2) {
                    var acc = 0
                    for (sy in y0..y1) acc += temp[(sy * w + x) * 4 + c].toInt() and 255
                    out[(y * w + x) * 4 + c] = (acc / count).toByte()
                }
                out[(y * w + x) * 4 + 3] = -1
            }
        }
        return frame.copy(rgbaBytes = out)
    }

    @Test
    fun rescuesSharpDoorplateOnCleanFlatWallWhileRejecting2DBlur() {
        fun wallWithSharpSign(w: Int, h: Int): CapturedImageFrame {
            // Sign occupies ~7% of frame on a smooth uniform painted wall
            val signW = (w * 0.28f).toInt()
            val signH = (h * 0.25f).toInt()
            val sx0 = (w - signW) / 2
            val sy0 = (h - signH) / 2
            return gray(w, h) { x, y ->
                if (x !in sx0 until sx0 + signW || y !in sy0 until sy0 + signH) {
                    196
                } else {
                    val lx = x - sx0
                    val ly = y - sy0
                    val border = lx < 2 || lx >= signW - 2 || ly < 2 || ly >= signH - 2
                    val stroke = (lx in 6 until signW - 6 && ly in 6 until signH - 6) &&
                        ((lx % 10 < 3) && (ly % 12 < 5))
                    if (border || stroke) 225 else 52
                }
            }
        }

        for ((w, h) in listOf(160 to 120, 320 to 240)) {
            val sharpWallSign = wallWithSharpSign(w, h)
            val report = VisualFrameProcessor.assessQuality(sharpWallSign)
            assertTrue(report.sharpnessScore < 1.6f, "Expected low global sharpness < 1.6, was ${report.sharpnessScore}")
            assertTrue(report.isUsable, "Sharp local sign on clean wall should be rescued: $report")
            assertEquals(null, report.issueMessageZh)

            val blurredWallSign = boxBlur1D(sharpWallSign, radiusX = 6, radiusY = 6)
            val blurredReport = VisualFrameProcessor.assessQuality(blurredWallSign)
            assertFalse(blurredReport.isUsable, "2D blurred sign on clean wall must still be rejected")
            assertEquals("模糊，靠近", blurredReport.issueMessageZh)
        }
    }

    @Test
    fun rejects1DHorizontalAndVerticalMotionBlurWhileAcceptingSharpTexturedScene() {
        val w = 240
        val h = 180
        // Textured urban sign & street scene with rich horizontal and vertical edges
        val sharpStreet = gray(w, h) { x, y ->
            when {
                // High-contrast crosswalk & curb bands in lower region
                y in 120..165 && (x / 16) % 2 == 0 -> 225
                y in 120..165 -> 48
                // Multi-line sharp signboard text block
                x in 45..195 && y in 30..95 -> {
                    val cell = ((x - 45) % 10 < 3) && ((y - 30) % 12 < 5)
                    val border = x < 48 || x > 192 || y < 33 || y > 92
                    if (border || cell) 235 else 35
                }
                // Building window grid
                (x % 24 < 2) || (y % 24 < 2) -> 70
                else -> 168
            }
        }

        val sharpReport = VisualFrameProcessor.assessQuality(sharpStreet)
        assertTrue(sharpReport.isUsable, "Sharp textured street scene must pass: $sharpReport")
        assertEquals(null, sharpReport.issueMessageZh)

        for (radius in listOf(12, 18)) {
            val horizMotionBlur = boxBlur1D(sharpStreet, radiusX = radius, radiusY = 0)
            val hReport = VisualFrameProcessor.assessQuality(horizMotionBlur)
            assertFalse(hReport.isUsable, "Horizontal r=$radius motion blur leaked: $hReport")
            assertEquals("模糊，靠近", hReport.issueMessageZh)

            val vertMotionBlur = boxBlur1D(sharpStreet, radiusX = 0, radiusY = radius)
            val vReport = VisualFrameProcessor.assessQuality(vertMotionBlur)
            assertFalse(vReport.isUsable, "Vertical r=$radius motion blur leaked: $vReport")
            assertEquals("模糊，靠近", vReport.issueMessageZh)
        }

        // 2D Gaussian/box blur & low-contrast fog remain rejected
        val blurred2D = VisualFrameProcessor.assessQuality(boxBlur1D(sharpStreet, radiusX = 6, radiusY = 6))
        assertFalse(blurred2D.isUsable)
        assertEquals("模糊，靠近", blurred2D.issueMessageZh)

        val fog = VisualFrameProcessor.assessQuality(gray(120, 90) { x, y -> 150 + ((x + y) % 3) })
        assertFalse(fog.isUsable)
        assertEquals("模糊，靠近", fog.issueMessageZh)
    }
}
