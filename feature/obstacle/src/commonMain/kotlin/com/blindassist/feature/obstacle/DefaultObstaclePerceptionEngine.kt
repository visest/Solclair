package com.blindassist.feature.obstacle

import com.blindassist.contracts.Hazard
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackedObject
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.TrackingHealth
import com.blindassist.geometry.SpatialMath
import kotlin.math.abs

/**
 * Pure-Kotlin real-time obstacle perception engine.
 * - Uses swept-body clearance + horizontal travel direction (velocity fallback to gaze).
 * - Enforces Fail-Closed behavior: returns a single [RiskLevel.UNKNOWN] sentinel hazard when
 *   tracking is lost or spatial mesh is missing instead of reporting "clear".
 * - Fuses optional slow-loop [TrackedObject] labels when timestamps & worldEpoch match.
 */
class DefaultObstaclePerceptionEngine(
    private val criticalDistanceM: Float = 0.90f,
    private val warnDistanceM: Float = 2.00f,
    private val maxDetectionRangeM: Float = 4.50f,
    private val criticalTtcSec: Float = 1.2f,
    private val warnTtcSec: Float = 2.6f,
    private val forwardHalfFovDeg: Float = 80f,
) : ObstaclePerceptionEngine {

    override fun evaluate(
        frame: SensorFrame,
        semanticCache: List<TrackedObject>,
    ): List<Hazard> {
        val mesh = frame.meshSnapshot
        if (frame.health == TrackingHealth.LOST || mesh == null) {
            return listOf(
                Hazard(
                    id = "tracking_unknown",
                    stamp = frame.stamp,
                    worldPosition = SpatialMath.add(
                        frame.headPose.position,
                        SpatialMath.forwardHorizontal(frame.headPose.rotation),
                    ),
                    size = Vec3(0.5f, 0.5f, 0.5f),
                    distanceM = 0f,
                    azimuthDeg = 0f,
                    ttcSec = null,
                    semantic = SemanticClass.UNKNOWN,
                    label = if (frame.health == TrackingHealth.LOST) "追踪丢失，请谨慎行进" else "环境未扫描",
                    confidence = 1f,
                    risk = RiskLevel.UNKNOWN,
                ),
            )
        }

        val travelDir = resolveTravelDirection(frame)
        val validSemantic = semanticCache.filter { it.stamp.worldEpoch == frame.stamp.worldEpoch }

        return mesh.boxes
            .asSequence()
            .filterNot { it.isPlanarSurfaceTarget }
            .filter { it.semantic != SemanticClass.FLOOR && it.semantic != SemanticClass.CEILING }
            .mapNotNull { box ->
                val clearanceM = SpatialMath.bodyClearanceDistanceM(frame.headPose.position, box)
                if (clearanceM > maxDetectionRangeM) return@mapNotNull null

                val azimuth = SpatialMath.horizontalAzimuthDeg(
                    forwardDir = travelDir,
                    fromPos = frame.headPose.position,
                    targetPos = box.center,
                )
                if (abs(azimuth) > forwardHalfFovDeg && clearanceM > criticalDistanceM) {
                    return@mapNotNull null
                }

                val ttc = SpatialMath.estimateTtcSec(
                    userPos = frame.headPose.position,
                    velocity = frame.velocityHint,
                    obstaclePos = box.center,
                    clearanceDistanceM = clearanceM,
                )

                val matchedSemantic = validSemantic.minByOrNull {
                    SpatialMath.distance(it.worldPosition, box.center)
                }?.takeIf { SpatialMath.distance(it.worldPosition, box.center) < 0.75f }

                val effectiveSemantic = matchedSemantic?.semantic ?: box.semantic
                val effectiveLabel = matchedSemantic?.label ?: box.label ?: effectiveSemantic.displayNameZh

                val isStairHazard = effectiveSemantic == SemanticClass.STAIRWAY && clearanceM <= warnDistanceM
                val risk = when {
                    clearanceM <= criticalDistanceM -> RiskLevel.CRITICAL
                    ttc != null && ttc <= criticalTtcSec -> RiskLevel.CRITICAL
                    isStairHazard -> RiskLevel.CRITICAL
                    clearanceM <= warnDistanceM -> RiskLevel.WARN
                    ttc != null && ttc <= warnTtcSec -> RiskLevel.WARN
                    else -> RiskLevel.LOW
                }

                Hazard(
                    id = box.id,
                    stamp = frame.stamp,
                    worldPosition = box.center,
                    size = box.size,
                    distanceM = clearanceM,
                    azimuthDeg = azimuth,
                    ttcSec = ttc,
                    semantic = effectiveSemantic,
                    label = effectiveLabel,
                    confidence = matchedSemantic?.confidence ?: if (box.semantic != SemanticClass.UNKNOWN) 0.85f else 0.70f,
                    risk = risk,
                )
            }
            .sortedWith(compareByDescending<Hazard> { it.risk.severity }.thenBy { it.distanceM })
            .toList()
    }

    private fun resolveTravelDirection(frame: SensorFrame): Vec3 {
        val vel = frame.velocityHint
        if (vel != null) {
            val horiz = Vec3(vel.x, 0f, vel.z)
            if (SpatialMath.length(horiz) > 0.25f) {
                return SpatialMath.normalize(horiz)
            }
        }
        return SpatialMath.forwardHorizontal(frame.headPose.rotation)
    }
}
