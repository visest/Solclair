package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.FrameAccessDomain
import com.blindassist.contracts.FrameRef
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

/**
 * Decorates a simulated [SensorInputPort] on Android with a high-detail Canvas-rendered indoor scene
 * containing genuine Chinese signage ("安全出口 / 右转10米") and medicine box typography ("阿莫西林 / 每日三次")
 * aligned to the exact normalized ROIs (`signRoi`, `labelRoi`, `chairRoi`).
 *
 * This enables end-to-end validation of REAL neural ML Kit Chinese OCR and Sobel electronic magnifier
 * inside the PICO Emulator without relying on text stubs.
 */
class AndroidRenderedSimSensorInput(
    private val delegate: SensorInputPort,
    private val isNormalImageQuality: () -> Boolean = { true },
) : SensorInputPort {

    companion object {
        private const val SCENE_WIDTH = 480
        private const val SCENE_HEIGHT = 360
    }

    override val capabilities: StateFlow<PlatformCapabilities> = delegate.capabilities

    private val renderedRgbaBytes: ByteArray by lazy {
        buildIndoorRoomRgba()
    }

    override val frames: Flow<SensorFrame> = delegate.frames.map { frame ->
        if (!isNormalImageQuality() || frame.capturedImage == null) {
            frame
        } else {
            val highResFrame = CapturedImageFrame(
                stamp = frame.stamp,
                width = SCENE_WIDTH,
                height = SCENE_HEIGHT,
                rgbaBytes = renderedRgbaBytes,
            )
            frame.copy(
                imageRef = FrameRef(
                    id = "android_canvas_${frame.stamp.frameId}",
                    stamp = frame.stamp,
                    width = SCENE_WIDTH,
                    height = SCENE_HEIGHT,
                    accessDomain = FrameAccessDomain.READBACK_ALLOWED,
                ),
                capturedImage = highResFrame,
            )
        }
    }

    private fun buildIndoorRoomRgba(): ByteArray {
        val bitmap = Bitmap.createBitmap(SCENE_WIDTH, SCENE_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Wall & floor backdrop
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(214, 210, 196)
        canvas.drawRect(0f, 0f, SCENE_WIDTH.toFloat(), SCENE_HEIGHT * 0.68f, paint)
        paint.color = Color.rgb(126, 114, 100)
        canvas.drawRect(0f, SCENE_HEIGHT * 0.68f, SCENE_WIDTH.toFloat(), SCENE_HEIGHT.toFloat(), paint)

        // Doorway frame in center
        paint.color = Color.rgb(58, 48, 40)
        canvas.drawRect(156f, 22f, 324f, 278f, paint)
        paint.color = Color.rgb(168, 130, 98)
        canvas.drawRect(168f, 30f, 312f, 278f, paint)

        // 1. Safety Exit Sign aligned with signRoi = [0.35..0.65, 0.10..0.30] -> [168..312, 36..108]
        val signRect = RectF(170f, 38f, 310f, 106f)
        paint.color = Color.WHITE
        canvas.drawRoundRect(signRect, 6f, 6f, paint)
        paint.color = Color.rgb(0, 118, 68)
        canvas.drawRoundRect(RectF(174f, 42f, 306f, 102f), 4f, 4f, paint)

        val signTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 24f
        }
        canvas.drawText("安全出口", 240f, 70f, signTextPaint)
        signTextPaint.textSize = 18f
        canvas.drawText("右转10米", 240f, 94f, signTextPaint)

        // 2. Wooden Dining Chair aligned with chairRoi = [0.10..0.35, 0.375..0.90] -> [48..168, 135..324]
        paint.color = Color.rgb(92, 54, 28)
        canvas.drawRect(58f, 142f, 156f, 158f, paint)
        for (x in 62..146 step 20) {
            canvas.drawRect(x.toFloat(), 158f, x + 11f, 232f, paint)
        }
        paint.color = Color.rgb(72, 42, 22)
        canvas.drawRect(52f, 232f, 164f, 252f, paint)
        canvas.drawRect(60f, 252f, 74f, 320f, paint)
        canvas.drawRect(142f, 252f, 156f, 320f, paint)

        // 3. Desk + Medicine Box Label aligned with labelRoi = [0.70..0.90, 0.45..0.60] -> [336..432, 162..216]
        paint.color = Color.rgb(76, 54, 38)
        canvas.drawRect(310f, 224f, 470f, 242f, paint)
        canvas.drawRect(326f, 242f, 342f, 330f, paint)
        canvas.drawRect(444f, 242f, 460f, 330f, paint)

        // Medicine box with high-contrast printed Chinese label
        paint.color = Color.rgb(24, 78, 132)
        canvas.drawRoundRect(RectF(336f, 160f, 434f, 220f), 5f, 5f, paint)
        paint.color = Color.WHITE
        canvas.drawRect(340f, 166f, 430f, 214f, paint)

        val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 25, 38)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 18f
        }
        canvas.drawText("阿莫西林", 385f, 187f, labelTextPaint)
        labelTextPaint.textSize = 15f
        canvas.drawText("每日三次", 385f, 208f, labelTextPaint)

        val frame = ImageFrameBitmapConverter.fromBitmap(bitmap, Stamp(0L, 0L, 1L))
        bitmap.recycle()
        return frame.rgbaBytes
    }
}
