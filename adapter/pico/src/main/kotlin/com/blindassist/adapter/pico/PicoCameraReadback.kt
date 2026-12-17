package com.blindassist.adapter.pico

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.Stamp
import kotlin.math.abs

internal data class Exposure(val pixels: CapturedImageFrame, val projection: ImageProjection?)

/** Optional, outward-facing and permission-bound. The VST compositor itself never grants pixel access. */
internal class PicoCameraReadback(
    private val context: Context,
    private val poses: PoseHistory,
    private val epoch: () -> Long,
) {
    private var thread: HandlerThread? = null
    private var reader: ImageReader? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var retryAtNs = 0L
    private var openedAtNs = 0L
    private var generation = 0L
    @Volatile private var exposure: Exposure? = null

    @Synchronized fun poll(permitted: Boolean, now: Long): Exposure? {
        if (!permitted) {
            if (thread != null || exposure != null) stop()
            return null
        }
        val sample = exposure
        if (thread != null && now - (sample?.pixels?.stamp?.timeNs ?: openedAtNs) > 4_000_000_000L) {
            fail(generation)
        }
        if (thread == null && now >= retryAtNs) {
            val id = ++generation
            openedAtNs = now
            val worker = HandlerThread("SolclairCamera").apply { start() }
            thread = worker
            val handler = Handler(worker.looper)
            handler.post {
                runCatching { open(id, handler) }.onFailure {
                    Log.w("SolclairCamera", "Camera2 unavailable: ${it.javaClass.simpleName}")
                    fail(id)
                }
            }
        }
        return sample?.takeIf {
            it.pixels.stamp.worldEpoch == epoch() && now - it.pixels.stamp.timeNs in 0L..500_000_000L
        }
    }

    @Synchronized fun stop() {
        generation++
        exposure = null
        retryAtNs = 0L
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        thread?.quitSafely()
        session = null
        device = null
        reader = null
        thread = null
    }

    @Synchronized private fun fail(id: Long) {
        if (id != generation) return
        stop()
        retryAtNs = SystemClock.elapsedRealtimeNanos() + 12_000_000_000L
    }

    private fun intrinsics(c: CameraCharacteristics): CameraRegistration? {
        val active = c[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE] ?: return null
        val w = active.width().toFloat()
        val h = active.height().toFloat()
        val calibrated = c[CameraCharacteristics.LENS_INTRINSIC_CALIBRATION]
        if (calibrated != null && calibrated.size >= 4 && calibrated[0] > 0 && calibrated[1] > 0) {
            val raw = c[CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE] ?: active
            return CameraRegistration(w, h, calibrated[0], calibrated[1],
                calibrated[2] + raw.left - active.left, calibrated[3] + raw.top - active.top)
        }
        val length = c[CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull() ?: return null
        val size = c[CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE] ?: return null
        val sensor = c[CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE] ?: return null
        return CameraRegistration(w, h, length * sensor.width / size.width, length * sensor.height / size.height, w / 2, h / 2)
    }

    @SuppressLint("MissingPermission")
    private fun open(id: Long, handler: Handler) {
        val manager = context.getSystemService(CameraManager::class.java) ?: return fail(id)
        val candidate = manager.cameraIdList.firstNotNullOfOrNull { cameraId ->
            val c = manager.getCameraCharacteristics(cameraId)
            if (c[CameraCharacteristics.LENS_FACING] != CameraCharacteristics.LENS_FACING_BACK) return@firstNotNullOfOrNull null
            val size = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]?.getOutputSizes(ImageFormat.YUV_420_888)
                ?.filter { it.width in 320..1440 && it.height in 240..1080 }
                ?.minByOrNull { abs(it.width - 960) + abs(it.height - 720) } ?: return@firstNotNullOfOrNull null
            Triple(cameraId, c, size)
        } ?: return fail(id)
        val (cameraId, c, size) = candidate
        val calibration = intrinsics(c)
        val rotation = c[CameraCharacteristics.SENSOR_ORIENTATION] ?: return fail(id)
        if (rotation !in setOf(0, 90, 180, 270)) return fail(id)
        val realtime = c[CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE] ==
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
        val sink = synchronized(this) {
            if (id != generation) return
            ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3).also { reader = it }
        }
        var last = 0L
        var frame = 0L
        sink.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.elapsedRealtimeNanos()
                val capturedAt = if (realtime) image.timestamp else now
                if (capturedAt - last < 200_000_000L || now - capturedAt !in 0L..400_000_000L) return@setOnImageAvailableListener
                last = capturedAt
                val currentEpoch = epoch()
                val pose = poses.at(capturedAt) ?: return@setOnImageAvailableListener
                val registration = calibration?.projection(pose, image.width, image.height, rotation)
                val pixels = convert(image, Stamp(++frame, capturedAt, currentEpoch), rotation)
                synchronized(this) {
                    if (id == generation && currentEpoch == epoch()) exposure = Exposure(pixels, registration)
                }
            } catch (_: RuntimeException) {
                // An image can be invalidated by a concurrent camera disconnect or permission change.
            } finally {
                image.close()
            }
        }, handler)
        manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                synchronized(this@PicoCameraReadback) {
                    if (id != generation) return camera.close()
                    device = camera
                }
                runCatching {
                    val surface = sink.surface
                    @Suppress("DEPRECATION")
                    camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(active: CameraCaptureSession) {
                            synchronized(this@PicoCameraReadback) {
                                if (id != generation) return active.close()
                                session = active
                            }
                            runCatching {
                                val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(surface)
                                    set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                                    if (c[CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES]
                                            ?.contains(CaptureRequest.SCALER_ROTATE_AND_CROP_NONE) == true
                                    ) set(CaptureRequest.SCALER_ROTATE_AND_CROP, CaptureRequest.SCALER_ROTATE_AND_CROP_NONE)
                                }.build()
                                active.setRepeatingRequest(req, null, handler)
                            }.onFailure { fail(id) }
                        }

                        override fun onConfigureFailed(active: CameraCaptureSession) {
                            active.close()
                            fail(id)
                        }
                    }, handler)
                }.onFailure { fail(id) }
            }

            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                fail(id)
            }

            override fun onError(camera: CameraDevice, error: Int) = onDisconnected(camera)
        }, handler)
    }

    private fun convert(image: Image, stamp: Stamp, rotation: Int): CapturedImageFrame {
        val w = image.width
        val h = image.height
        val outW = if (rotation == 90 || rotation == 270) h else w
        val outH = w * h / outW
        val (yp, up, vp) = image.planes
        val y = yp.buffer
        val u = up.buffer
        val v = vp.buffer
        val sy = yp.pixelStride
        val su = up.pixelStride
        val sv = vp.pixelStride
        val rgba = ByteArray(w * h * 4)
        for (row in 0 until h) {
            val yi = y.position() + row * yp.rowStride
            val ui = u.position() + (row / 2) * up.rowStride
            val vi = v.position() + (row / 2) * vp.rowStride
            for (col in 0 until w) {
                val luminance = 1192 * ((y.get(yi + col * sy).toInt() and 255) - 16).coerceAtLeast(0)
                val blue = (u.get(ui + col / 2 * su).toInt() and 255) - 128
                val red = (v.get(vi + col / 2 * sv).toInt() and 255) - 128
                val offset = 4 * when (rotation) {
                    90 -> col * h + (h - 1 - row)
                    180 -> (h - 1 - row) * w + w - 1 - col
                    270 -> (w - 1 - col) * h + row
                    else -> row * w + col
                }
                rgba[offset] = ((luminance + 1634 * red) shr 10).coerceIn(0, 255).toByte()
                rgba[offset + 1] = ((luminance - 833 * red - 400 * blue) shr 10).coerceIn(0, 255).toByte()
                rgba[offset + 2] = ((luminance + 2066 * blue) shr 10).coerceIn(0, 255).toByte()
                rgba[offset + 3] = -1
            }
        }
        return CapturedImageFrame(stamp, outW, outH, rgba)
    }
}
