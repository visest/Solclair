package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.util.Base64
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Stamp
import java.io.ByteArrayOutputStream

/**
 * Deterministic conversion between platform-agnostic RGBA [CapturedImageFrame] and Android [Bitmap].
 */
object ImageFrameBitmapConverter {

    fun toBitmap(frame: CapturedImageFrame): Bitmap {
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
        return Bitmap.createBitmap(argb, frame.width, frame.height, Bitmap.Config.ARGB_8888)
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
