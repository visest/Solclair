package com.blindassist.feature.pointing

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.PointingLocatorEngine
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.Roi
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.SpatialMath

/**
 * Raycasts hand, controller and touch rays against the current mesh.
 * Stable dwell locks after [dwellThresholdMs]. Explicit triggers lock immediately.
 * A pinch or secondary trigger requests text recognition.
 * - Resets immediately on ray loss, tracking loss, or worldEpoch change.
 */
class DefaultPointingLocatorEngine(
    private val dwellThresholdMs: Long = 400L,
    private val stabilityRadiusM: Float = 0.25f,
    private val maxRayDistanceM: Float = 6.0f,
) : PointingLocatorEngine {

    private var activeSource = PointingSource.NONE
    private var triggerHeld = false
    private var activeTargetId: String? = null
    private var activeWorldEpoch: Long? = null
    private var dwellStartTimeNs: Long = 0L
    private var anchorHitPoint: Vec3? = null
    private var requestCounter: Long = 0L
    private var currentRequestId: Long = 0L

    override fun update(frame: SensorFrame): PointingTarget? {
        val ray = frame.pointingRay
        val mesh = frame.meshSnapshot
        if (frame.health == TrackingHealth.LOST || frame.pointingSource == PointingSource.NONE || ray == null || mesh == null) {
            reset()
            return null
        }

        if (activeWorldEpoch != null && activeWorldEpoch != frame.stamp.worldEpoch) {
            reset()
        }

        val hit = findClosestHit(ray, mesh.boxes) ?: run {
            reset()
            return null
        }

        val (box, hitDist) = hit
        val dir = SpatialMath.normalize(ray.direction)
        val hitPoint = SpatialMath.add(ray.origin, SpatialMath.scale(dir, hitDist))

        val triggered = frame.primaryTriggerActive || frame.secondaryTriggerActive
        val sameTarget = activeTargetId == box.id && activeSource == frame.pointingSource &&
            anchorHitPoint != null &&
            SpatialMath.distance(anchorHitPoint!!, hitPoint) <= stabilityRadiusM

        if (!sameTarget || (triggered && !triggerHeld)) {
            activeSource = frame.pointingSource
            activeTargetId = box.id
            activeWorldEpoch = frame.stamp.worldEpoch
            dwellStartTimeNs = frame.stamp.timeNs
            anchorHitPoint = hitPoint
            requestCounter += 1L
            currentRequestId = requestCounter
        }

        val dwellMs = ((frame.stamp.timeNs - dwellStartTimeNs) / 1_000_000L).coerceAtLeast(0L)
        triggerHeld = triggered
        val isLocked = triggered || dwellMs >= dwellThresholdMs
        val requestOcr = frame.pinchActive || frame.secondaryTriggerActive

        return PointingTarget(
            requestId = currentRequestId,
            stamp = frame.stamp,
            targetId = box.id,
            targetLabelHint = box.label ?: box.semantic.displayNameZh,
            worldHitPoint = hitPoint,
            roi = box.imageRoi ?: estimateCenteredRoi(hitDist),
            dwellMs = dwellMs,
            isLocked = isLocked,
            hasReadableTextHint = box.hasReadableText,
            requestTextOcr = requestOcr,
            source = frame.pointingSource,
            confidence = if (isLocked) 0.92f else (0.4f + 0.5f * (dwellMs.toFloat() / dwellThresholdMs.coerceAtLeast(1L))).coerceAtMost(0.9f),
        )
    }

    override fun reset() {
        activeSource = PointingSource.NONE
        triggerHeld = false
        activeTargetId = null
        activeWorldEpoch = null
        dwellStartTimeNs = 0L
        anchorHitPoint = null
    }

    private fun findClosestHit(
        ray: com.blindassist.contracts.Ray,
        boxes: List<MeshBoxSummary>,
    ): Pair<MeshBoxSummary, Float>? {
        var bestBox: MeshBoxSummary? = null
        var bestDist = Float.MAX_VALUE
        for (box in boxes) {
            if (!box.isPlanarSurfaceTarget && (box.semantic == SemanticClass.FLOOR || box.semantic == SemanticClass.CEILING)) continue
            val t = SpatialMath.rayAabbIntersect(ray, box, maxRayDistanceM) ?: continue
            if (t < bestDist) {
                bestDist = t
                bestBox = box
            }
        }
        return bestBox?.let { it to bestDist }
    }

    private fun estimateCenteredRoi(hitDistM: Float): Roi {
        val halfSpan = (0.28f / hitDistM.coerceIn(0.6f, 3.0f)).coerceIn(0.10f, 0.35f)
        return Roi(
            left = (0.5f - halfSpan).coerceIn(0f, 1f),
            top = (0.5f - halfSpan).coerceIn(0f, 1f),
            right = (0.5f + halfSpan).coerceIn(0f, 1f),
            bottom = (0.5f + halfSpan).coerceIn(0f, 1f),
        )
    }
}
