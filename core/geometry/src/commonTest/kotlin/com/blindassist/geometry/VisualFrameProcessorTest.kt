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
}
