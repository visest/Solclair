package com.blindassist.feature.obstacle

import com.blindassist.contracts.Hazard
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackedObject
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.SpatialMath
import kotlin.math.abs

/**
 * Pure-Kotlin real-time obstacle & dynamic crowd perception engine.
 * - Uses swept-body clearance + horizontal travel direction (velocity fallback to gaze).
 * - Tracks per-object 3D velocity across frames to compute true relative-velocity Closest-Point-of-Approach
 *   (CPA) and Time-to-Collision (TTC) for moving crowds:
 *   - Promotes oncoming / cross-cutting collision-course pedestrians early (`TTC <= 1.2s`, `CPA <= 0.45m`).
 *   - Downgrades receding same-direction walkers and safe lateral passersby (`CPA > 0.65m`) in the WARN
 *     zone to `LOW` so normal sidewalk crowd flow does not trigger false alarms.
 * - Enforces Fail-Closed behavior (`RiskLevel.UNKNOWN`) when tracking is lost or spatial mesh is missing.
 */
class DefaultObstaclePerceptionEngine(
    private val criticalDistanceM: Float = 0.90f,
    private val warnDistanceM: Float = 2.00f,
    private val maxDetectionRangeM: Float = 4.50f,
    private val criticalTtcSec: Float = 1.2f,
    private val warnTtcSec: Float = 2.6f,
    private val forwardHalfFovDeg: Float = 80f,
) : ObstaclePerceptionEngine {

    private data class TrackedMotion(
        val lastCenter: Vec3,
        val velocity: Vec3,
        val lastTimeNs: Long,
        val sampleCount: Int,
    )

    private var trackedEpoch: Long = Long.MIN_VALUE
    private val motionByBoxId = LinkedHashMap<String, TrackedMotion>()

    override fun evaluate(
        frame: SensorFrame,
        semanticCache: List<TrackedObject>,
    ): List<Hazard> {
        val mesh = frame.meshSnapshot
        if (frame.health == TrackingHealth.LOST || mesh == null) {
            motionByBoxId.clear()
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

        if (frame.stamp.worldEpoch != trackedEpoch) {
            motionByBoxId.clear()
            trackedEpoch = frame.stamp.worldEpoch
        }
        pruneStaleTracks(frame.stamp.timeNs)

        val travelDir = resolveTravelDirection(frame)
        val validSemantic = semanticCache.filter { it.stamp.worldEpoch == frame.stamp.worldEpoch }

        return mesh.boxes
            .asSequence()
            .filterNot { it.isPlanarSurfaceTarget }
            .filter { it.semantic != SemanticClass.FLOOR && it.semantic != SemanticClass.CEILING }
            .mapNotNull { box ->
                val motion = updateBoxMotion(box, frame.stamp.timeNs)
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

                val matchedSemantic = validSemantic.minByOrNull {
                    SpatialMath.distance(it.worldPosition, box.center)
                }?.takeIf { SpatialMath.distance(it.worldPosition, box.center) < 0.75f }

                val effectiveSemantic = matchedSemantic?.semantic ?: box.semantic
                val obsSpeed = SpatialMath.length(Vec3(motion.velocity.x, 0f, motion.velocity.z))
                val isMovingAgent = motion.sampleCount >= 2 &&
                    (box.isDynamic || effectiveSemantic == SemanticClass.HUMAN) &&
                    obsSpeed >= 0.22f

                val approach = SpatialMath.evaluateDynamicApproach(
                    userPos = frame.headPose.position,
                    userVelocity = frame.velocityHint,
                    obstaclePos = box.center,
                    obstacleVelocity = if (isMovingAgent) motion.velocity else null,
                    clearanceDistanceM = clearanceM,
                    combinedRadiusM = 0.30f + maxOf(box.size.x, box.size.z) * 0.5f,
                )
                val ttc = if (isMovingAgent) {
                    approach.effectiveTtcSec
                } else {
                    SpatialMath.estimateTtcSec(
                        userPos = frame.headPose.position,
                        velocity = frame.velocityHint,
                        obstaclePos = box.center,
                        clearanceDistanceM = clearanceM,
                    )
                }

                // Suppress false WARN alarms on pedestrians walking ahead/away or passing safely outside personal corridor
                val safePassingPedestrian = isMovingAgent &&
                    clearanceM > criticalDistanceM &&
                    (approach.closingSpeedMps <= 0.08f || approach.cpaClearanceM > 0.65f)

                val isStairHazard = effectiveSemantic == SemanticClass.STAIRWAY && clearanceM <= warnDistanceM
                val risk = when {
                    clearanceM <= criticalDistanceM -> RiskLevel.CRITICAL
                    ttc != null && ttc <= criticalTtcSec && (!isMovingAgent || approach.cpaClearanceM <= 0.45f) -> RiskLevel.CRITICAL
                    isStairHazard -> RiskLevel.CRITICAL
                    safePassingPedestrian -> RiskLevel.LOW
                    clearanceM <= warnDistanceM -> RiskLevel.WARN
                    ttc != null && ttc <= warnTtcSec -> RiskLevel.WARN
                    else -> RiskLevel.LOW
                }

                val baseLabel = matchedSemantic?.label ?: box.label ?: effectiveSemantic.displayNameZh
                val effectiveLabel = if (isMovingAgent && effectiveSemantic == SemanticClass.HUMAN &&
                    (box.label == null || box.label == SemanticClass.HUMAN.displayNameZh)
                ) {
                    classifyPedestrianMotionLabel(travelDir, motion.velocity, safePassingPedestrian)
                } else {
                    baseLabel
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

    private fun updateBoxMotion(box: MeshBoxSummary, nowNs: Long): TrackedMotion {
        val prev = motionByBoxId[box.id]
        if (prev == null) {
            val init = TrackedMotion(box.center, Vec3.ZERO, nowNs, 1)
            if (motionByBoxId.size >= 64) {
                motionByBoxId.keys.firstOrNull()?.let { motionByBoxId.remove(it) }
            }
            motionByBoxId[box.id] = init
            return init
        }
        val dtSec = (nowNs - prev.lastTimeNs) / 1_000_000_000f
        if (dtSec !in 0.015f..0.85f) {
            val reset = TrackedMotion(box.center, Vec3.ZERO, nowNs, 1)
            motionByBoxId[box.id] = reset
            return reset
        }
        val rawVel = Vec3(
            x = (box.center.x - prev.lastCenter.x) / dtSec,
            y = (box.center.y - prev.lastCenter.y) / dtSec,
            z = (box.center.z - prev.lastCenter.z) / dtSec,
        )
        // Reject impossible teleport jumps (> 8 m/s for indoor/sidewalk pedestrian tracking)
        if (SpatialMath.length(rawVel) > 8.0f) {
            val reset = TrackedMotion(box.center, Vec3.ZERO, nowNs, 1)
            motionByBoxId[box.id] = reset
            return reset
        }
        val smoothed = if (prev.sampleCount == 1) {
            rawVel
        } else {
            Vec3(
                x = prev.velocity.x * 0.45f + rawVel.x * 0.55f,
                y = prev.velocity.y * 0.45f + rawVel.y * 0.55f,
                z = prev.velocity.z * 0.45f + rawVel.z * 0.55f,
            )
        }
        val next = TrackedMotion(box.center, smoothed, nowNs, (prev.sampleCount + 1).coerceAtMost(32))
        motionByBoxId[box.id] = next
        return next
    }

    private fun pruneStaleTracks(nowNs: Long) {
        if (motionByBoxId.isEmpty()) return
        val iter = motionByBoxId.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (nowNs - entry.value.lastTimeNs > 1_500_000_000L) {
                iter.remove()
            }
        }
    }

    private fun classifyPedestrianMotionLabel(
        travelDir: Vec3,
        obsVel: Vec3,
        safePassing: Boolean,
    ): String {
        if (safePassing) return "同向或侧方行人"
        val obsDir = SpatialMath.normalize(Vec3(obsVel.x, 0f, obsVel.z))
        val align = SpatialMath.dot(travelDir, obsDir)
        return when {
            align < -0.55f -> "迎面行人"
            abs(align) <= 0.55f -> "横向穿行行人"
            else -> "前方行人"
        }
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
