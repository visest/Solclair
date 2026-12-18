package com.blindassist.adapter.pico

import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.Pose
import kotlin.math.abs

/** The four-channel timestamp is an opaque identity on firmware without a documented
 * mapping to Android's elapsed clock. Never use the render tick as a new exposure. */
internal class VstExposureGate {
    private val recent = ArrayDeque<Pair<Long, Long>>()

    fun accept(first: Long, second: Long): Boolean {
        if (first == 0L && second == 0L) return false
        val key = first to second
        if (key in recent) return false
        recent.addLast(key)
        if (recent.size > 16) recent.removeFirst()
        return true
    }

    companion object {
        /** A readback can be projected only when the entire capture interval has a
         * stable pose. Missing or moving samples invalidate the spatial bearing. */
        fun stablePose(poses: PoseHistory, submitted: Long, completed: Long): Pose? {
            if (completed - submitted !in 0L..220_000_000L) return null
            return poses.stationaryDuring(submitted - 90_000_000L, submitted, completed)
        }

        /** A walking readback preserves full-frame 2D sign/signal detection without
         * emitting an uncalibrated 3D spatial projection. */
        fun walkingSignPose(poses: PoseHistory, submitted: Long, completed: Long): Pose? {
            if (completed - submitted !in 0L..220_000_000L) return null
            return poses.walkingDuring(submitted - 90_000_000L, submitted, completed)
        }

        /** Intrinsics belong to the rectified eye image, in pixels. VST does not grant
         * a calibrated eye-to-Stage transform through these four results. */
        fun projection(head: Pose, size: Int, k: FloatArray): ImageProjection? {
            if (size <= 0 || k.size != 9 || k.any { !it.isFinite() } ||
                abs(k[8] - 1f) > .001f || abs(k[6]) > .001f || abs(k[7]) > .001f ||
                abs(k[3]) > .01f || abs(k[1]) > .01f
            ) return null
            val edge = size.toFloat()
            return CameraRegistration(edge, edge, k[0], k[4], k[2], k[5]).projection(head, size, size, 0)
        }

        fun hasImage(bytes: ByteArray, edge: Int): Boolean {
            if (edge !in 64..2048 || bytes.size != edge * edge * 4) return false
            for (pixel in 0 until edge * edge step 151) {
                val i = pixel * 4
                if (bytes[i] != 0.toByte() || bytes[i + 1] != 0.toByte() || bytes[i + 2] != 0.toByte()) return true
            }
            return false
        }
    }
}
