package com.blindassist.feature.input

import com.blindassist.contracts.Pose
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputNormalizer
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.SpatialMath

/**
 * Normalizes raw sensor frames:
 * - Estimates walking velocity from consecutive head poses within the same [Stamp.worldEpoch].
 * - Rejects implausible jumps (relocalization spikes) cleanly.
 * - Marks frames with stale mesh snapshots as [TrackingHealth.LIMITED].
 */
class DefaultSensorInputNormalizer(
    private val maxPlausibleSpeedMps: Float = 5.0f,
    private val maxMeshAgeNs: Long = 3_000_000_000L,
) : SensorInputNormalizer {

    private var lastStamp: Stamp? = null
    private var lastHeadPose: Pose? = null
    private var smoothedVelocity: Vec3 = Vec3.ZERO

    override fun normalize(raw: SensorFrame): SensorFrame {
        val prevStamp = lastStamp
        val prevPose = lastHeadPose

        val velocity = when {
            raw.velocityHint != null -> raw.velocityHint
            raw.health == TrackingHealth.LOST -> Vec3.ZERO
            prevStamp != null &&
                prevPose != null &&
                prevStamp.worldEpoch == raw.stamp.worldEpoch &&
                raw.stamp.timeNs > prevStamp.timeNs -> {
                val dtSec = (raw.stamp.timeNs - prevStamp.timeNs) / 1_000_000_000f
                if (dtSec in 0.005f..1.5f) {
                    val delta = SpatialMath.subtract(raw.headPose.position, prevPose.position)
                    val instant = Vec3(delta.x / dtSec, 0f, delta.z / dtSec)
                    val speed = SpatialMath.length(instant)
                    if (speed <= maxPlausibleSpeedMps) {
                        // Exponential smoothing to suppress head bob jitter
                        val alpha = 0.35f
                        smoothedVelocity = Vec3(
                            x = smoothedVelocity.x * (1f - alpha) + instant.x * alpha,
                            y = 0f,
                            z = smoothedVelocity.z * (1f - alpha) + instant.z * alpha,
                        )
                        smoothedVelocity
                    } else {
                        smoothedVelocity = Vec3.ZERO
                        Vec3.ZERO
                    }
                } else {
                    smoothedVelocity = Vec3.ZERO
                    Vec3.ZERO
                }
            }
            else -> {
                smoothedVelocity = Vec3.ZERO
                Vec3.ZERO
            }
        }

        val effectiveHealth = when {
            raw.health == TrackingHealth.LOST -> TrackingHealth.LOST
            raw.meshSnapshot != null &&
                raw.stamp.timeNs - raw.meshSnapshot!!.stamp.timeNs > maxMeshAgeNs -> TrackingHealth.LIMITED
            else -> raw.health
        }

        lastStamp = raw.stamp
        lastHeadPose = raw.headPose

        return raw.copy(
            velocityHint = velocity,
            health = effectiveHealth,
        )
    }

    override fun reset() {
        lastStamp = null
        lastHeadPose = null
        smoothedVelocity = Vec3.ZERO
    }
}
