package com.blindassist.geometry

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.Quat
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object SpatialMath {

    fun subtract(a: Vec3, b: Vec3): Vec3 = Vec3(a.x - b.x, a.y - b.y, a.z - b.z)

    fun add(a: Vec3, b: Vec3): Vec3 = Vec3(a.x + b.x, a.y + b.y, a.z + b.z)

    fun scale(v: Vec3, s: Float): Vec3 = Vec3(v.x * s, v.y * s, v.z * s)

    fun dot(a: Vec3, b: Vec3): Float = a.x * b.x + a.y * b.y + a.z * b.z

    fun length(v: Vec3): Float = sqrt(dot(v, v))

    fun distance(a: Vec3, b: Vec3): Float = length(subtract(a, b))

    fun normalize(v: Vec3): Vec3 {
        val len = length(v)
        return if (len > 1e-6f) Vec3(v.x / len, v.y / len, v.z / len) else Vec3.ZERO
    }

    /**
     * Rotates a vector by a unit quaternion.
     */
    fun rotate(q: Quat, v: Vec3): Vec3 {
        val ux = q.x
        val uy = q.y
        val uz = q.z
        val s = q.w
        val uDotV = ux * v.x + uy * v.y + uz * v.z
        val uDotU = ux * ux + uy * uy + uz * uz
        val cx = uy * v.z - uz * v.y
        val cy = uz * v.x - ux * v.z
        val cz = ux * v.y - uy * v.x
        return Vec3(
            x = 2f * uDotV * ux + (s * s - uDotU) * v.x + 2f * s * cx,
            y = 2f * uDotV * uy + (s * s - uDotU) * v.y + 2f * s * cy,
            z = 2f * uDotV * uz + (s * s - uDotU) * v.z + 2f * s * cz,
        )
    }

    /**
     * Horizontal forward direction (-Z rotated by head quaternion, flattened onto XZ plane).
     */
    fun forwardHorizontal(rotation: Quat): Vec3 {
        val raw = rotate(rotation, Vec3.FORWARD)
        val flat = Vec3(raw.x, 0f, raw.z)
        val norm = normalize(flat)
        return if (length(norm) > 1e-5f) norm else Vec3.FORWARD
    }

    /**
     * Signed horizontal azimuth in degrees from [forwardDir] to target vector on the XZ plane.
     * 0 deg = straight ahead, +deg = to the right, -deg = to the left.
     */
    fun horizontalAzimuthDeg(forwardDir: Vec3, fromPos: Vec3, targetPos: Vec3): Float {
        val fwd = normalize(Vec3(forwardDir.x, 0f, forwardDir.z))
        val toTarget = normalize(Vec3(targetPos.x - fromPos.x, 0f, targetPos.z - fromPos.z))
        if (length(fwd) < 1e-5f || length(toTarget) < 1e-5f) return 0f
        // Right vector in right-handed Y-up coordinate system: fwd x UP = (-fwd.z, 0, fwd.x)
        val rightX = -fwd.z
        val rightZ = fwd.x
        val forwardDot = fwd.x * toTarget.x + fwd.z * toTarget.z
        val rightDot = rightX * toTarget.x + rightZ * toTarget.z
        return (atan2(rightDot.toDouble(), forwardDot.toDouble()) * 180.0 / PI).toFloat()
    }

    /**
     * Closest distance from a 3D point to an axis-aligned bounding box (0 if inside).
     */
    fun pointToAabbDistance(point: Vec3, box: MeshBoxSummary): Float {
        val halfX = box.size.x * 0.5f
        val halfY = box.size.y * 0.5f
        val halfZ = box.size.z * 0.5f
        val dx = max(0f, abs(point.x - box.center.x) - halfX)
        val dy = max(0f, abs(point.y - box.center.y) - halfY)
        val dz = max(0f, abs(point.z - box.center.z) - halfZ)
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * Swept-body horizontal clearance distance between a user cylinder centered at [headPos]
     * (covering foot-to-head vertical span) and a 3D obstacle box.
     */
    fun bodyClearanceDistanceM(
        headPos: Vec3,
        box: MeshBoxSummary,
        bodyRadiusM: Float = 0.30f,
        bodyHeightBelowHeadM: Float = 1.65f,
        headClearanceAboveM: Float = 0.20f,
    ): Float {
        val userMinY = headPos.y - bodyHeightBelowHeadM
        val userMaxY = headPos.y + headClearanceAboveM
        val boxMinY = box.center.y - box.size.y * 0.5f
        val boxMaxY = box.center.y + box.size.y * 0.5f
        val dy = when {
            boxMaxY < userMinY -> userMinY - boxMaxY
            boxMinY > userMaxY -> boxMinY - userMaxY
            else -> 0f
        }
        val dx = max(0f, abs(headPos.x - box.center.x) - box.size.x * 0.5f)
        val dz = max(0f, abs(headPos.z - box.center.z) - box.size.z * 0.5f)
        val horizontalDist = max(0f, sqrt(dx * dx + dz * dz) - bodyRadiusM)
        return sqrt(horizontalDist * horizontalDist + dy * dy)
    }

    data class DynamicApproachMetrics(
        val closingSpeedMps: Float,
        val cpaClearanceM: Float,
        val timeToCpaSec: Float?,
        val effectiveTtcSec: Float?,
    )

    /**
     * Estimates Time-To-Collision (seconds) given closing speed along vector from user to obstacle.
     */
    fun estimateTtcSec(
        userPos: Vec3,
        velocity: Vec3?,
        obstaclePos: Vec3,
        clearanceDistanceM: Float,
    ): Float? {
        if (velocity == null) return null
        val toObs = normalize(Vec3(obstaclePos.x - userPos.x, 0f, obstaclePos.z - userPos.z))
        val closingSpeed = velocity.x * toObs.x + velocity.z * toObs.z
        if (closingSpeed <= 0.10f) return null
        return max(0f, clearanceDistanceM) / closingSpeed
    }

    /**
     * Evaluates 2D horizontal relative kinematics (Closest Point of Approach & corridor-gated TTC)
     * between the walking user and a potentially moving obstacle/pedestrian.
     */
    fun evaluateDynamicApproach(
        userPos: Vec3,
        userVelocity: Vec3?,
        obstaclePos: Vec3,
        obstacleVelocity: Vec3?,
        clearanceDistanceM: Float,
        combinedRadiusM: Float = 0.62f,
    ): DynamicApproachMetrics {
        val uVx = userVelocity?.x ?: 0f
        val uVz = userVelocity?.z ?: 0f
        val oVx = obstacleVelocity?.x ?: 0f
        val oVz = obstacleVelocity?.z ?: 0f

        // Relative position r = p_obs - p_user; relative closing vector v_rel = v_user - v_obs
        val rx = obstaclePos.x - userPos.x
        val rz = obstaclePos.z - userPos.z
        val rLen = sqrt(rx * rx + rz * rz)
        val relVx = uVx - oVx
        val relVz = uVz - oVz
        val relSpeedSq = relVx * relVx + relVz * relVz

        if (rLen < 1e-4f) {
            return DynamicApproachMetrics(0f, 0f, 0f, 0f)
        }
        val closingSpeed = (rx * relVx + rz * relVz) / rLen
        if (relSpeedSq < 0.01f || closingSpeed <= 0.10f) {
            return DynamicApproachMetrics(
                closingSpeedMps = closingSpeed,
                cpaClearanceM = clearanceDistanceM,
                timeToCpaSec = null,
                effectiveTtcSec = null,
            )
        }

        val tCpa = (rx * relVx + rz * relVz) / relSpeedSq
        if (tCpa <= 0f) {
            return DynamicApproachMetrics(
                closingSpeedMps = closingSpeed,
                cpaClearanceM = clearanceDistanceM,
                timeToCpaSec = null,
                effectiveTtcSec = null,
            )
        }

        val missX = rx - relVx * tCpa
        val missZ = rz - relVz * tCpa
        val cpaCenterDist = sqrt(missX * missX + missZ * missZ)
        val cpaClearance = max(0f, cpaCenterDist - combinedRadiusM)

        // Only report an actionable collision TTC if the trajectory enters the personal safety corridor
        val radialTtc = max(0f, clearanceDistanceM) / closingSpeed
        val effectiveTtc = if (cpaClearance <= 0.55f) min(tCpa, radialTtc) else null
        return DynamicApproachMetrics(
            closingSpeedMps = closingSpeed,
            cpaClearanceM = cpaClearance,
            timeToCpaSec = tCpa,
            effectiveTtcSec = effectiveTtc,
        )
    }

    /**
     * Slab method ray-AABB intersection. Returns hit distance along ray (> 0) or null if missed.
     */
    fun rayAabbIntersect(ray: Ray, box: MeshBoxSummary, maxDistanceM: Float = 8.0f): Float? {
        val dir = normalize(ray.direction)
        if (length(dir) < 1e-5f) return null

        val minX = box.center.x - box.size.x * 0.5f
        val maxX = box.center.x + box.size.x * 0.5f
        val minY = box.center.y - box.size.y * 0.5f
        val maxY = box.center.y + box.size.y * 0.5f
        val minZ = box.center.z - box.size.z * 0.5f
        val maxZ = box.center.z + box.size.z * 0.5f

        var tMin = 0.05f
        var tMax = maxDistanceM

        fun updateAxis(origin: Float, d: Float, minB: Float, maxB: Float): Boolean {
            if (abs(d) < 1e-6f) {
                return origin in minB..maxB
            }
            var t1 = (minB - origin) / d
            var t2 = (maxB - origin) / d
            if (t1 > t2) {
                val tmp = t1
                t1 = t2
                t2 = tmp
            }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            return tMin <= tMax
        }

        if (!updateAxis(ray.origin.x, dir.x, minX, maxX)) return null
        if (!updateAxis(ray.origin.y, dir.y, minY, maxY)) return null
        if (!updateAxis(ray.origin.z, dir.z, minZ, maxZ)) return null

        return tMin
    }

    /**
     * Human-friendly Chinese clock/sector phrasing for blind guidance UI cards.
     */
    fun describeDirectionZh(azimuthDeg: Float): String = when {
        abs(azimuthDeg) <= 18f -> "正前方"
        azimuthDeg > 18f && azimuthDeg <= 60f -> "右前方"
        azimuthDeg < -18f && azimuthDeg >= -60f -> "左前方"
        azimuthDeg > 60f -> "右侧"
        else -> "左侧"
    }

    /**
     * Ultra-terse 1-2 syllable sector prefix for walking TTS callouts (< 0.8 s total utterance).
     */
    fun describeTerseDirectionZh(azimuthDeg: Float): String = when {
        abs(azimuthDeg) <= 18f -> "前"
        azimuthDeg > 18f && azimuthDeg <= 60f -> "右前"
        azimuthDeg < -18f && azimuthDeg >= -60f -> "左前"
        azimuthDeg > 60f -> "右"
        else -> "左"
    }
}
