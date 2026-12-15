package com.blindassist.geometry

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.VisualSignCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Salient2DSceneAnalyzerTest {
    private class Scene(val scale: Int = 1, background: Int = 0xd2cebd) {
        private val width = 160 * scale
        private val height = 120 * scale
        private val data = ByteArray(width * height * 4)
        val frame = CapturedImageFrame(Stamp(7, 800, 2), width, height, data)

        init { rect(0, 0, 160, 120, background) }

        fun rect(x: Int, y: Int, w: Int, h: Int, rgb: Int) {
            for (row in y * scale until (y + h) * scale) {
                var i = (row * width + x * scale) * 4
                repeat(w * scale) {
                    data[i++] = (rgb shr 16).toByte()
                    data[i++] = (rgb shr 8).toByte()
                    data[i++] = rgb.toByte()
                    data[i++] = -1
                }
            }
        }

        fun disk(cx: Int, cy: Int, radius: Int, rgb: Int) {
            for (y in -radius..radius) for (x in -radius..radius) {
                if (x * x + y * y <= radius * radius) rect(cx + x, cy + y, 1, 1, rgb)
            }
        }

        fun lamp(rgb: Int, y: Int = 30) {
            rect(20, y - 16, 20, 35, 0x17191b)
            disk(30, y, 6, rgb)
            disk(30, y, 2, 0xffffff)
        }

        fun exit() {
            rect(65, 12, 52, 24, 0xffffff)
            rect(67, 14, 48, 20, 0x00c956)
            for (x in 72..100 step 8) {
                rect(x, 18, 3, 12, 0xffffff)
                rect(x, 18, 6, 3, 0xffffff)
            }
        }

        fun zebra(y: Int = 75, height: Int = 25, count: Int = 6, step: Int = 18) {
            rect(0, y - 5, 160, height + 10, 0x424346)
            repeat(count) { rect(20 + it * step, y, step / 2, height, 0xe0e3e5) }
        }

        fun detect() = Salient2DSceneAnalyzer.detectAll(frame)

        fun checkOnly(category: VisualSignCategory, roi: Roi? = null) {
            val result = detect()
            assertEquals(listOf(category), result.map { it.category }, result.toString())
            val top = result.single()
            assertEquals(frame.stamp, top.stamp)
            assertTrue(top.confidence in 0.70f..1f)
            if (roi != null) assertEquals(roi, top.roi)
        }
    }

    @Test
    fun detectsAllThreeHousedLampsIncludingTealAndWhiteHotspots() {
        for (scale in 1..3) {
            for ((color, category) in listOf(
                0xf52922 to VisualSignCategory.TRAFFIC_LIGHT_RED,
                0x09ea45 to VisualSignCategory.TRAFFIC_LIGHT_GREEN,
                0x26c5ce to VisualSignCategory.TRAFFIC_LIGHT_GREEN,
                0xffa513 to VisualSignCategory.TRAFFIC_LIGHT_YELLOW,
            )) {
                Scene(scale).apply {
                    lamp(color)
                    checkOnly(category, Roi(24 / 160f, 24 / 120f, 37 / 160f, 37 / 120f))
                }
            }
        }
    }

    @Test
    fun exitGlyphsAndTealSignalRemainDistinctInTheSameImage() {
        val scene = Scene().apply { exit() }
        scene.checkOnly(VisualSignCategory.SIGN_EMERGENCY_EXIT, Roi(67 / 160f, 14 / 120f, 115 / 160f, 34 / 120f))
        scene.lamp(0x10eeae)
        scene.zebra()
        val results = scene.detect()
        assertEquals(
            listOf(VisualSignCategory.TRAFFIC_LIGHT_GREEN, VisualSignCategory.SIGN_EMERGENCY_EXIT,
                VisualSignCategory.ZEBRA_CROSSING),
            results.map { it.category },
        )
        assertEquals(results, results.sortedByDescending { it.confidence })
    }

    @Test
    fun detectsBlueAccessibilityPictogram() {
        Scene().apply {
            rect(50, 36, 28, 28, 0x1253c6)
            disk(62, 41, 3, 0xffffff)
            rect(60, 45, 4, 9, 0xffffff)
            rect(60, 52, 12, 3, 0xffffff)
            rect(69, 55, 4, 5, 0xffffff)
            checkOnly(VisualSignCategory.SIGN_ACCESSIBLE)
        }
    }

    @Test
    fun noEntryRequiresHorizontalBarAndRedOuterBands() {
        for (background in listOf(0xffffff, 0x999999)) {
            Scene(background = background).apply {
                disk(50, 36, 15, 0xe51d19)
                rect(39, 33, 23, 7, 0xffffff)
                checkOnly(VisualSignCategory.SIGN_NO_ENTRY)
            }
        }
        Scene().apply {
            disk(50, 36, 15, 0xe51d19)
            rect(47, 25, 7, 23, 0xffffff)
            assertTrue(detect().isEmpty())
        }
    }

    @Test
    fun fullWidthBarsCanSplitPlaquesIntoTwoComponents() {
        Scene().apply {
            disk(40, 32, 15, 0xe51d19)
            rect(25, 29, 31, 7, 0xffffff)
            checkOnly(VisualSignCategory.SIGN_NO_ENTRY)
        }
        Scene().apply {
            rect(42, 28, 28, 24, 0xffc511)
            rect(42, 37, 28, 6, 0x141414)
            checkOnly(VisualSignCategory.SIGN_CAUTION_HAZARD)
        }
    }

    @Test
    fun differentiatesCautionTriangleAndYellowLamp() {
        Scene().apply {
            for (row in 0..30) rect(80 - row / 2, 15 + row, 1 + 2 * (row / 2), 1, 0xffc414)
            rect(77, 24, 6, 13, 0x181818)
            rect(78, 39, 4, 4, 0x181818)
            checkOnly(VisualSignCategory.SIGN_CAUTION_HAZARD)
            lamp(0xffbc16)
            assertEquals(
                listOf(VisualSignCategory.TRAFFIC_LIGHT_YELLOW, VisualSignCategory.SIGN_CAUTION_HAZARD),
                detect().map { it.category },
            )
        }
    }

    @Test
    fun crosswalkIsBoundedByPaintAndRequiresRepeatedWideStripesOnGround() {
        for (scale in 1..3) {
            Scene(scale).apply {
                zebra()
                checkOnly(VisualSignCategory.ZEBRA_CROSSING, Roi(20 / 160f, 75 / 120f, 119 / 160f, 100 / 120f))
            }
        }
        assertTrue(Scene().apply { zebra(y = 15) }.detect().isEmpty())
        assertTrue(Scene().apply { zebra(height = 6) }.detect().isEmpty())
        assertTrue(Scene().apply { zebra(count = 2) }.detect().isEmpty())
        assertTrue(Scene().apply { zebra(step = 6) }.detect().isEmpty())
    }

    @Test
    fun rejectsUnhousedEmittersPlainPlaquesAndLowFieldLights() {
        Scene().apply {
            disk(20, 24, 8, 0xeb1c29)
            disk(44, 24, 8, 0x15f560)
            disk(68, 24, 8, 0xffba00)
            rect(85, 12, 20, 20, 0x1654e6)
            rect(110, 12, 44, 20, 0x10c042)
            rect(60, 48, 30, 25, 0xf1c113)
            lamp(0x00fa38, y = 100)
            assertTrue(detect().isEmpty())
        }
    }

    @Test
    fun widelySpacedFurnitureLegsOnPaleTileAreNotRoadPaint() {
        Scene(background = 0xe4dece).apply {
            rect(12, 66, 50, 7, 0x71411f)
            rect(76, 61, 80, 7, 0x704522)
            for (x in listOf(14, 54, 80, 145)) rect(x, 68, 5, 40, 0x302318)
            assertTrue(detect().isEmpty())
        }
    }

    @Test
    fun rejectsGlareGrayWallsTinyNoiseAndWoodenFurniture() {
        for (value in listOf(0xffffff, 0x999999, 0x000000)) {
            assertTrue(Scene(background = value).detect().isEmpty())
        }
        Scene(3).apply {
            rect(0, 85, 160, 35, 0x77716b)
            rect(18, 44, 38, 7, 0x58351b)
            repeat(5) { rect(18 + 8 * it, 51, 5, 28, 0x674325) }
            rect(16, 79, 40, 8, 0x422412)
            for (x in listOf(19, 49, 80, 136)) rect(x, 87, 5, 22, 0x422815)
            rect(72, 75, 78, 12, 0xb18a51)
            rect(86, 20, 1, 1, 0xee0000)
            assertTrue(detect().isEmpty())
        }
        assertTrue(Salient2DSceneAnalyzer.detectAll(CapturedImageFrame(Stamp(1, 1), 1, 1, ByteArray(4))).isEmpty())
    }

    @Test
    fun rejectsBrightSkyHorizonAndDeduplicatesCautionBoardWithClosedBlackTriangle() {
        // Pale bright sky gradient over buildings must not trigger SIGN_ACCESSIBLE
        Scene(scale = 2, background = 0xa8a296).apply {
            for (y in 0 until 55) {
                val r = 142 + (y * 52) / 55
                val g = 172 + (y * 46) / 55
                val b = 214 + (y * 26) / 55
                rect(32, y, 96, 1, (r shl 16) or (g shl 8) or b)
            }
            assertTrue(detect().isEmpty())
        }
        // Yellow workzone caution board containing a closed black triangle outline + exclamation mark
        // must emit a single SIGN_CAUTION_HAZARD with zero spurious TRAFFIC_LIGHT_YELLOW
        Scene(scale = 2, background = 0xb4afa4).apply {
            rect(30, 26, 42, 48, 0xf8ca12)
            // Closed dark inner box/triangle border + inner exclamation mark
            rect(38, 32, 26, 24, 0x121212)
            rect(41, 35, 20, 18, 0xf8ca12)
            rect(49, 38, 4, 8, 0x121212)
            rect(49, 48, 4, 3, 0x121212)
            checkOnly(VisualSignCategory.SIGN_CAUTION_HAZARD)
        }
        // Tiny 3x3 and 5x5 bright green/red specks surrounded by black must NOT trigger traffic signals
        Scene(scale = 1, background = 0x121212).apply {
            rect(20, 20, 3, 3, 0x00ff33)
            rect(60, 22, 5, 5, 0x00ff33)
            rect(100, 22, 4, 4, 0xff1111)
            assertTrue(detect().isEmpty())
        }
    }
}
