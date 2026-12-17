package com.blindassist.feature.pointing

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.Ray
import com.blindassist.geometry.ImageSpace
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
    private var anchorPixel: NormalizedPoint? = null
    private var locked = false
    private var lastUpdateNs = 0L
    private var requestCounter: Long = 0L
    private var currentRequestId: Long = 0L

    override fun update(frame: SensorFrame): PointingTarget? {
        val ray = frame.pointingRay
        if (frame.health == TrackingHealth.LOST || frame.pointingSource == PointingSource.NONE ||
            ray == null || SpatialMath.length(ray.direction) < 1e-5f
        ) return clear()

        if (activeWorldEpoch != frame.stamp.worldEpoch || frame.stamp.timeNs < lastUpdateNs ||
            frame.stamp.timeNs - lastUpdateNs > 650_000_000L
        ) reset()
        lastUpdateNs = frame.stamp.timeNs
        val boxes = frame.meshSnapshot?.takeIf { it.stamp.worldEpoch == frame.stamp.worldEpoch }?.boxes.orEmpty()
        val registration = frame.registration
        val hit = if (registration?.raycastPerformed == true) {
            registration.surfaceHit?.let { surface ->
                val box = boxes.firstOrNull { it.id == surface.anchorId } ?: return@let null
                val distance = SpatialMath.distance(ray.origin, surface.point)
                if (distance in .05f..maxRayDistanceM) box to surface.point else null
            }
        } else {
            findClosestHit(ray, boxes)?.let { (box, distance) ->
                box to SpatialMath.add(ray.origin, SpatialMath.scale(SpatialMath.normalize(ray.direction), distance))
            }
        }
        val box = hit?.first
        val hitPoint = hit?.second
        val camera = registration?.camera
        val pixel = when {
            camera != null && hitPoint != null -> ImageSpace.project(camera, hitPoint)?.takeIf(ImageSpace::visible)
            camera != null -> {
                // An unmeshed sign can still be read. Reject ambiguous near/far parallax and
                // leave worldHitPoint null so that the focus is never presented as a range.
                val dir = SpatialMath.normalize(ray.direction)
                fun at(d: Float) = ImageSpace.project(camera, SpatialMath.add(ray.origin, SpatialMath.scale(dir, d)))
                val near = at(1f) ?: return clear()
                val far = at(4f) ?: return clear()
                if (kotlin.math.abs(near.u - far.u) > .20f || kotlin.math.abs(near.v - far.v) > .22f) return clear()
                at(1.8f)?.takeIf(ImageSpace::visible)
            }
            registration == null && box?.imageRoi != null -> box.imageRoi?.let(ImageSpace::center)
            else -> null
        }
        if (hitPoint == null && pixel == null) return clear()
        val roi = if (camera != null && pixel != null) {
            val x = if (camera.approximate || hitPoint == null) .16f else .12f
            val y = (x * camera.fy / camera.fx).coerceIn(.10f, .24f)
            ImageSpace.clipped(pixel.u - x, pixel.v - y, pixel.u + x, pixel.v + y)
        } else if (registration == null) box?.imageRoi else null
        val triggered = frame.primaryTriggerActive || frame.secondaryTriggerActive ||
            (registration != null && frame.pinchActive && frame.pointingSource == PointingSource.BARE_HAND)
        val targetId = box?.id ?: "image-ray"
        val pixelStable = anchorPixel?.let { prev ->
            pixel == null || (kotlin.math.abs(prev.u - pixel.u) < .055f && kotlin.math.abs(prev.v - pixel.v) < .055f)
        } ?: true
        val positionStable = if (hitPoint == null) pixelStable else
            anchorHitPoint?.let { SpatialMath.distance(it, hitPoint) <= stabilityRadiusM } == true
        val sameTarget = activeTargetId == targetId && activeSource == frame.pointingSource &&
            positionStable && pixelStable

        if (!sameTarget || (triggered && !triggerHeld)) {
            activeSource = frame.pointingSource
            activeTargetId = targetId
            locked = false
            anchorPixel = pixel
            activeWorldEpoch = frame.stamp.worldEpoch
            dwellStartTimeNs = frame.stamp.timeNs
            anchorHitPoint = hitPoint
            requestCounter += 1L
            currentRequestId = requestCounter
        }

        val dwellMs = ((frame.stamp.timeNs - dwellStartTimeNs) / 1_000_000L).coerceAtLeast(0L)
        triggerHeld = triggered
        locked = locked || triggered || dwellMs >= dwellThresholdMs
        val requestOcr = frame.pinchActive || frame.secondaryTriggerActive

        return PointingTarget(
            requestId = currentRequestId,
            stamp = frame.stamp,
            targetId = targetId,
            targetLabelHint = box?.label ?: box?.semantic?.displayNameZh,
            worldHitPoint = hitPoint,
            roi = roi ?: Roi.FULL,
            imagePoint = pixel,
            hasImageProjection = roi != null,
            dwellMs = dwellMs,
            isLocked = locked,
            hasReadableTextHint = box?.hasReadableText == true,
            requestTextOcr = requestOcr,
            source = frame.pointingSource,
            confidence = if (locked) (if (hitPoint == null) .68f else .92f) else (0.4f + 0.5f * (dwellMs.toFloat() / dwellThresholdMs.coerceAtLeast(1L))).coerceAtMost(0.9f),
        )
    }

    override fun reset() {
        activeSource = PointingSource.NONE
        triggerHeld = false
        activeTargetId = null
        activeWorldEpoch = null
        dwellStartTimeNs = 0L
        anchorHitPoint = null
        anchorPixel = null
        lastUpdateNs = 0L
        locked = false
    }

    private fun clear(): PointingTarget? {
        reset()
        return null
    }

    private fun findClosestHit(
        ray: Ray,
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
}
