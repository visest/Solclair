package com.blindassist.geometry

import com.blindassist.contracts.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.tan
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Live mesh observations. Never infer a curb, a safe distance or a step height from a sign. */
object RegisteredGround {
    /** Sample only a contiguous patch of classified floor. Absence of triangles is unknown. */
    fun sample(head: Pose, surfaces: List<TriangleSurface>): List<GroundSlice> {
        val floors = surfaces.filter {
            it.bounds.semantic == SemanticClass.FLOOR || it.bounds.semantic == SemanticClass.STAIRWAY
        }
        if (floors.isEmpty()) return emptyList()
        val forward = SpatialMath.forwardHorizontal(head.rotation)
        val lateral = Vec3(-forward.z * .32f, 0f, forward.x * .32f)
        fun down(point: Vec3): Vec3? {
            val ray = Ray(point, Vec3(0f, -1f, 0f))
            val d = floors.mapNotNull { it.nearestDistance(ray, 2.8f) }.minOrNull() ?: return null
            if (d < .6f) return null
            return Vec3(point.x, point.y - d, point.z)
        }
        val rows = mutableListOf<GroundSlice>()
        for (step in 0..15) {
            val p = SpatialMath.add(head.position, SpatialMath.scale(forward, .35f + step * .22f))
            val middle = down(p) ?: break
            val left = down(SpatialMath.subtract(p, lateral)) ?: break
            val right = down(SpatialMath.add(p, lateral)) ?: break
            rows += GroundSlice(left, middle, right)
            if (rows.size > 1 && abs(middle.y - rows[rows.lastIndex - 1].center.y) >= .085f) break
        }
        return rows
    }

    /** Depth rows are accepted only when all three lanes return nearby, floor-height samples. */
    fun fromDepth(depth: DepthFrame, head: Pose): FrameRegistration {
        val fx = .5f / tan(depth.hfovDeg * PI / 360).toFloat()
        val fy = .5f / tan(depth.vfovDeg * PI / 360).toFloat()
        val pixels = depth.depthMillimeters
        if (depth.width < 12 || depth.height < 12 || pixels == null || fx !in .05f..10f || fy !in .05f..10f) {
            return FrameRegistration(null)
        }
        val view = ImageProjection(head, fx, fy, .5f, .5f)
        val forward = SpatialMath.forwardHorizontal(head.rotation)
        val rows = mutableListOf<GroundSlice>()
        val w = depth.width
        val h = depth.height
        var previous = 0f
        var riserSkipCount = 0
        var riserBoundaryD = 0f
        var pendingStepRowIndex: Int? = null
        val maxRiserRows = maxOf(5, h / 8)
        val maxFloorRange = minOf(depth.maxRangeM, 5.8f)
        val shiftCols = (w * 0.06f).roundToInt().coerceAtLeast(2)

        fun sampleAt(rowY: Int, colX: Int): Vec3? {
            if (rowY !in 0 until h || colX !in 1 until w - 1) return null
            val i = rowY * w + colX
            val a = pixels[i - 1].toInt() and 65535
            val b = pixels[i].toInt() and 65535
            val c = pixels[i + 1].toInt() and 65535
            if (minOf(a, b, c) == 0 || maxOf(a, b, c) - minOf(a, b, c) > 180) return null
            val z = (a + b + c - maxOf(a, b, c) - minOf(a, b, c)) * .001f
            if (z !in depth.minRangeM..maxFloorRange) return null
            val pt = ImageSpace.pointOnPlane(view, NormalizedPoint((colX + .5f) / w, (rowY + .5f) / h), z)
            return pt.takeIf { it.y in -.62f..0.62f }
        }

        for (y in h - 1 downTo h / 3) {
            fun sample(x: Int): Vec3? = sampleAt(y, x)
            fun tryLane(centerCol: Int, halfSpanM: Float): Pair<GroundSlice, Float>? {
                val middle = sample(centerCol) ?: return null
                val d = SpatialMath.dot(SpatialMath.subtract(middle, head.position), forward)
                if (d < .35f) return null
                val refD = if (riserSkipCount > 0) maxOf(previous, riserBoundaryD) else previous
                val minForwardAdvance = if (riserSkipCount > 0) 0.004f else 0.012f
                if (refD > 0f && d - refD !in minForwardAdvance..0.60f) return null
                val offset = (halfSpanM * w * fx / d).roundToInt().coerceAtLeast(2)
                val left = sample(centerCol - offset) ?: return null
                val right = sample(centerCol + offset) ?: return null
                if (SpatialMath.distance(left, middle) > .62f || SpatialMath.distance(right, middle) > .62f) return null
                return GroundSlice(left, middle, right) to d
            }
            var accepted = tryLane(w / 2, .34f)
            var acceptedCol = w / 2
            if (accepted == null) {
                // Allow a slight lateral shift when a bystander or bench clips one edge of the sidewalk.
                accepted = tryLane(w / 2 + shiftCols, .29f)
                if (accepted != null) {
                    acceptedCol = w / 2 + shiftCols
                } else {
                    accepted = tryLane(w / 2 - shiftCols, .29f)
                    if (accepted != null) acceptedCol = w / 2 - shiftCols
                }
            }
            if (accepted != null && rows.isNotEmpty()) {
                val lastY = rows.last().center.y
                val dy = accepted.first.center.y - lastY
                // Peek one row up if a slice jumps up (>= 0.8 cm) so vertical step-riser toe pixels are skipped
                // instead of truncating a 9 cm step height or absorbing part of the riser into the lower floor.
                if (dy >= 0.008f && y - 1 >= h / 3) {
                    val nextPt = sampleAt(y - 1, acceptedCol) ?: sampleAt(y - 1, w / 2)
                    if (nextPt != null) {
                        val dNext = SpatialMath.dot(SpatialMath.subtract(nextPt, head.position), forward)
                        val dCurr = accepted.second
                        if (dNext in (dCurr - 0.04f)..(dCurr + 0.05f) && nextPt.y >= accepted.first.center.y + 0.012f) {
                            accepted = null
                        }
                    }
                }
            }
            if (accepted == null) {
                if (rows.isNotEmpty()) {
                    val lastY = rows.last().center.y
                    val riserPt = sample(w / 2) ?: sample(w / 2 + shiftCols) ?: sample(w / 2 - shiftCols)
                    if (riserPt != null) {
                        val dRiser = SpatialMath.dot(SpatialMath.subtract(riserPt, head.position), forward)
                        val maxRiserY = minOf(0.62f, lastY + 0.62f)
                        if (dRiser in (previous - 0.06f)..(previous + 0.16f) &&
                            riserPt.y in (lastY - 0.03f)..maxRiserY &&
                            riserSkipCount < maxRiserRows
                        ) {
                            riserSkipCount += 1
                            riserBoundaryD = maxOf(riserBoundaryD, dRiser)
                            continue
                        }
                    }
                    if (pendingStepRowIndex != null && pendingStepRowIndex == rows.lastIndex) {
                        rows.removeAt(rows.lastIndex)
                    }
                    break
                }
                continue
            }
            val dy = if (rows.isNotEmpty()) accepted.first.center.y - rows.last().center.y else 0f
            if (pendingStepRowIndex != null) {
                if (abs(dy) <= 0.06f) {
                    pendingStepRowIndex = null
                } else {
                    pendingStepRowIndex = rows.size
                }
            } else if (riserSkipCount > 0 && dy >= 0.075f) {
                pendingStepRowIndex = rows.size
            }
            rows += accepted.first
            previous = accepted.second
            riserSkipCount = 0
            riserBoundaryD = 0f
        }
        return FrameRegistration(view, viewport = view, ground = rows)
    }

    fun project(
        registration: FrameRegistration,
        hazards: List<Hazard>,
        signs: List<Salient2DDetection>,
    ): Pair<WalkableGroundOverlay, List<ElevationHazardMarker>> {
        val empty = WalkableGroundOverlay()
        val view = registration.viewport ?: return empty to emptyList()
        val origin = view.pose.position
        val forward = SpatialMath.forwardHorizontal(view.pose.rotation)
        val rightAxis = Vec3(-forward.z, 0f, forward.x)
        fun distance(p: Vec3) = SpatialMath.dot(forward, SpatialMath.subtract(p, origin))
        val limit = hazards.filter { h ->
            val rel = SpatialMath.subtract(h.worldPosition, origin)
            val lateralGap = abs(SpatialMath.dot(rightAxis, rel)) - h.size.x * .5f
            lateralGap < .34f || abs(h.azimuthDeg) <= 9f || (h.risk == RiskLevel.CRITICAL && h.distanceM <= 1.25f)
        }.minOfOrNull { it.distanceM - .20f } ?: Float.MAX_VALUE
        val crosswalkStopV = signs.firstOrNull { it.category == VisualSignCategory.ZEBRA_CROSSING }
            ?.roi?.bottom?.takeIf { it in .35f..0.92f }
        val steps = mutableListOf<ElevationHazardMarker>()
        val left = mutableListOf<NormalizedPoint>()
        val right = mutableListOf<NormalizedPoint>()
        var extent = 0f
        var last: GroundSlice? = null
        for (row in registration.ground) {
            val d = distance(row.center)
            if (d <= 0f || d <= extent || d > limit) break
            if (abs(row.left.y - row.center.y) > .055f || abs(row.right.y - row.center.y) > .055f) break
            val previous = last
            if (previous != null) {
                val dy = row.center.y - previous.center.y
                if (abs(dy) >= .085f) {
                    val edge = if (dy < 0f) previous else row
                    val a = ImageSpace.project(view, edge.left)
                    val b = ImageSpace.project(view, edge.right)
                    val drop = dy < 0f
                    val cm = (abs(dy) * 100).roundToInt()
                    if (a != null && b != null && cm in 9..60) steps += ElevationHazardMarker(
                        "mesh-edge", a, b, distance(edge.center), cm, drop,
                        (if (drop) "下行落差" else "上行台阶") + "约${cm}厘米",
                    )
                    break
                }
            }
            val a = ImageSpace.project(view, row.left) ?: continue
            val b = ImageSpace.project(view, row.right) ?: continue
            if (a.v > 1.5f || b.v > 1.5f) continue
            if (crosswalkStopV != null && minOf(a.v, b.v) < crosswalkStopV - .01f && left.size >= 2) break
            last = row
            extent = d
            left += a
            right += b
        }
        if (left.size < 2) return empty to steps
        val hasRedSignal = signs.any { it.category == VisualSignCategory.TRAFFIC_LIGHT_RED }
        return WalkableGroundOverlay(left + right.asReversed(), extent, steps.isNotEmpty() || hasRedSignal) to steps
    }

    fun range(frame: SensorFrame, enabled: Boolean, a: Vec3?, b: Vec3?): RangefinderReading {
        val reading = DepthSpaceProjector.measureLaserRange(
            enabled = false, headPose = frame.headPose, depthFrame = null, meshSnapshot = null,
            pointingRay = null, detections = emptyList(), anchorA = a, anchorB = b,
        ).copy(enabled = enabled)
        if (!enabled) return reading
        val hit = frame.registration?.rangeHit ?: return reading
        val direction = SpatialMath.subtract(hit.point, frame.headPose.position)
        val aim = frame.registration?.viewport?.let { ImageSpace.project(it, hit.point) }
        return reading.copy(
            aimU = aim?.u?.coerceIn(0f, 1f) ?: .5f, aimV = aim?.v?.coerceIn(0f, 1f) ?: .5f,
            slantDistanceM = SpatialMath.length(direction),
            horizontalClearanceM = (sqrt(direction.x * direction.x + direction.z * direction.z) - .3f).coerceAtLeast(0f),
            hitPointWorld = hit.point,
            targetLabel = frame.meshSnapshot?.boxes?.firstOrNull { it.id == hit.anchorId }?.label,
        )
    }
}
