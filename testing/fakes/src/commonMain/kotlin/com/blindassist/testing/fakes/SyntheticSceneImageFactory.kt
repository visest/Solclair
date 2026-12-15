package com.blindassist.testing.fakes

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Stamp

object SyntheticSceneImageFactory {
    private const val WIDTH = 160
    private const val HEIGHT = 120
    val chairRoi = Roi(0.10f, 0.375f, 0.35f, 0.90f)
    val signRoi = Roi(0.35f, 0.10f, 0.65f, 0.30f)
    val labelRoi = Roi(0.70f, 0.45f, 0.90f, 0.60f)

    private val scene by lazy {
        val pixels = ByteArray(WIDTH * HEIGHT * 4)
        fun rect(x: Int, y: Int, width: Int, height: Int, rgb: Int) {
            for (row in y until y + height) {
                for (col in x until x + width) {
                    val i = (row * WIDTH + col) * 4
                    pixels[i] = (rgb shr 16).toByte()
                    pixels[i + 1] = (rgb shr 8).toByte()
                    pixels[i + 2] = rgb.toByte()
                    pixels[i + 3] = -1
                }
            }
        }
        rect(0, 0, WIDTH, HEIGHT, 0xD2CEBD)
        rect(0, 83, WIDTH, 37, 0x807568)
        rect(52, 7, 56, 89, 0x302922)
        rect(56, 10, 48, 84, 0xAA8264)
        rect(95, 56, 6, 4, 0x231D17)

        // Exit sign, short glyph strokes and a right arrow.
        rect(56, 12, 48, 24, 0xFFFFFF)
        rect(58, 14, 44, 20, 0x008044)
        for (x in 61..81 step 6) {
            rect(x, 19, 2, 10, 0xFFFFFF)
            rect(x, 19, 5, 2, 0xFFFFFF)
            rect(x, 24, 4, 2, 0xFFFFFF)
        }
        rect(88, 23, 10, 2, 0xFFFFFF)
        for (i in 0..4) {
            rect(94 + i, 19 + i, 2, 2, 0xFFFFFF)
            rect(94 + i, 27 - i, 2, 2, 0xFFFFFF)
        }

        // Chair with slats, seat and legs.
        rect(19, 48, 32, 5, 0x422714)
        for (x in 19..47 step 7) rect(x, 53, 4, 24, 0x58351B)
        rect(17, 77, 38, 7, 0x38241A)
        for (x in listOf(20, 48)) rect(x, 84, 4, 22, 0x302318)

        // Table and printed medicine label.
        rect(99, 76, 61, 6, 0x463224)
        rect(106, 82, 5, 30, 0x463224)
        rect(149, 82, 5, 30, 0x463224)
        rect(110, 50, 36, 26, 0x164564)
        rect(112, 54, 32, 18, 0xF5F5EE)
        for (y in 56..69 step 4) rect(115, y, if (y == 68) 14 else 26, 2, 0x122431)
        pixels
    }

    fun createFrame(stamp: Stamp = Stamp(0, 0)) =
        CapturedImageFrame(stamp, WIDTH, HEIGHT, scene.copyOf())

    fun createGlareFrame(stamp: Stamp = Stamp(0, 0)) =
        CapturedImageFrame(stamp, WIDTH, HEIGHT, ByteArray(WIDTH * HEIGHT * 4) { -1 })

    fun createBlurryFrame(stamp: Stamp = Stamp(0, 0)) =
        CapturedImageFrame(stamp, WIDTH, HEIGHT, ByteArray(WIDTH * HEIGHT * 4) { i ->
            if (i % 4 == 3) -1 else (96 + i / 4 % WIDTH / 4).toByte()
        })
}
