package com.blindassist.geometry

import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Quat
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Vec3
import kotlin.math.abs

/** Stage is right handed (+Y up, -Z forward). Image coordinates start at top left. */
object ImageSpace {
    /** A wall-wide fill can cover a sign. Use a single range cue for these surfaces. */
    fun isBroadSurface(hazard: Hazard, view: ImageProjection? = null): Boolean {
        if (hazard.risk == RiskLevel.CRITICAL || hazard.semantic == SemanticClass.HUMAN ||
            hazard.semantic == SemanticClass.STAIRWAY || hazard.size.x < 1.25f
        ) return false
        val roi = if (view == null) hazard.imageRoi
            else projectBox(view, MeshBoxSummary(hazard.id, hazard.worldPosition, hazard.size))
        return roi != null && roi.right - roi.left >= .68f && roi.bottom - roi.top >= .52f
    }

    fun local(pose: Pose, world: Vec3): Vec3 {
        val q = pose.rotation
        return SpatialMath.rotate(Quat(-q.x, -q.y, -q.z, q.w), SpatialMath.subtract(world, pose.position))
    }

    fun project(projection: ImageProjection, point: Vec3): NormalizedPoint? {
        val p = local(projection.pose, point)
        if (p.z >= -0.03f) return null
        val u = projection.cx - p.x * projection.fx / p.z
        val v = projection.cy + p.y * projection.fy / p.z
        if (!u.isFinite() || !v.isFinite()) return null
        return NormalizedPoint(u, v)
    }

    fun ray(projection: ImageProjection, pixel: NormalizedPoint): Ray {
        val local = Vec3(
            (pixel.u - projection.cx) / projection.fx,
            (projection.cy - pixel.v) / projection.fy,
            -1f,
        )
        return Ray(projection.pose.position, SpatialMath.normalize(SpatialMath.rotate(projection.pose.rotation, local)))
    }

    /** The intersection with a viewing plane is useful for parallax, never as measured range. */
    fun pointOnPlane(projection: ImageProjection, pixel: NormalizedPoint, depth: Float): Vec3 {
        val p = Vec3(
            (pixel.u - projection.cx) * depth / projection.fx,
            (projection.cy - pixel.v) * depth / projection.fy,
            -depth,
        )
        return SpatialMath.add(projection.pose.position, SpatialMath.rotate(projection.pose.rotation, p))
    }

    /** Homogeneous pixel coordinates. The shader divides by z after interpolation,
     * so off-axis panels and head rotation do not stretch a cropped camera frame. */
    data class PlaneMap(val corner: Vec3, val across: Vec3, val down: Vec3)

    fun planeToImage(view: ImageProjection, camera: ImageProjection, depth: Float): PlaneMap? {
        if (depth !in .2f..8f || !near(view.pose, camera.pose, .10f, .9992f)) return null
        fun pixel(u: Float, v: Float): Vec3 {
            val p = local(camera.pose, pointOnPlane(view, NormalizedPoint(u, v), depth))
            return Vec3(camera.fx * p.x - camera.cx * p.z, -camera.fy * p.y - camera.cy * p.z, -p.z)
        }
        val corner = pixel(0f, 0f)
        val right = pixel(1f, 0f)
        val bottom = pixel(0f, 1f)
        if (listOf(corner, right, bottom, pixel(1f, 1f)).any {
                !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() || it.z < .03f
            }
        ) return null
        return PlaneMap(corner, SpatialMath.subtract(right, corner), SpatialMath.subtract(bottom, corner))
    }

    /** A camera-facing child panel is centered at [center] in its parent viewport. */
    fun panelView(view: ImageProjection, center: NormalizedPoint, width: Float, height: Float): ImageProjection {
        require(width > 0 && height > 0)
        return view.copy(
            fx = view.fx / width, fy = view.fy / height,
            cx = (view.cx - center.u) / width + .5f, cy = (view.cy - center.v) / height + .5f,
        )
    }

    /** Depth replay uses its declared field of view, and clips off-screen pins. */
    fun depthView(depth: DepthFrame, pose: Pose): ImageProjection? {
        if (depth.hfovDeg !in 1f..178f || depth.vfovDeg !in 1f..178f) return null
        fun focal(degrees: Float) = .5f / kotlin.math.tan(degrees * kotlin.math.PI / 360.0).toFloat()
        return ImageProjection(pose, focal(depth.hfovDeg), focal(depth.vfovDeg), .5f, .5f)
    }

    fun visiblePin(view: ImageProjection, point: Vec3, imageAspect: Float, panelAspect: Float): NormalizedPoint? =
        panelPoint(view, point, imageAspect, panelAspect)?.takeIf(::visible)

    /** Same center-crop mapping as [visiblePin] without clipping, for shapes that may cross the panel edge. */
    fun panelPoint(view: ImageProjection, point: Vec3, imageAspect: Float, panelAspect: Float): NormalizedPoint? {
        val uv = project(view, point) ?: return null
        if (imageAspect <= 0f || panelAspect <= 0f) return null
        val u = .5f + (uv.u - .5f) * maxOf(1f, imageAspect / panelAspect)
        val v = .5f + (uv.v - .5f) * maxOf(1f, panelAspect / imageAspect)
        return NormalizedPoint(u, v)
    }

    fun projectBox(camera: ImageProjection, box: MeshBoxSummary): Roi? {
        var l = 1f
        var r = 0f
        var t = 1f
        var b = 0f
        for (i in 0..7) {
            val p = project(camera, Vec3(
                box.center.x + if (i and 1 == 0) -box.size.x / 2 else box.size.x / 2,
                box.center.y + if (i and 2 == 0) -box.size.y / 2 else box.size.y / 2,
                box.center.z + if (i and 4 == 0) -box.size.z / 2 else box.size.z / 2,
            )) ?: return null
            l = minOf(l, p.u)
            r = maxOf(r, p.u)
            t = minOf(t, p.v)
            b = maxOf(b, p.v)
        }
        return clipped(l, t, r, b)
    }

    fun clipped(l: Float, t: Float, r: Float, b: Float): Roi? {
        val left = maxOf(0f, l)
        val top = maxOf(0f, t)
        val right = minOf(1f, r)
        val bottom = minOf(1f, b)
        return if (left < right && top < bottom) Roi(left, top, right, bottom) else null
    }

    fun mapBearing(r: Roi, from: ImageProjection, to: ImageProjection): Roi? {
        fun corner(u: Float, v: Float) = project(to, SpatialMath.add(
            to.pose.position, ray(from, NormalizedPoint(u, v)).direction,
        ))
        val a = corner(r.left, r.top) ?: return null
        val b = corner(r.right, r.bottom) ?: return null
        return clipped(minOf(a.u, b.u), minOf(a.v, b.v), maxOf(a.u, b.u), maxOf(a.v, b.v))
    }

    fun visible(p: NormalizedPoint) = p.u in 0f..1f && p.v in 0f..1f

    fun center(r: Roi) = NormalizedPoint((r.left + r.right) / 2f, (r.top + r.bottom) / 2f)

    fun contains(r: Roi, p: NormalizedPoint) = p.u in r.left..r.right && p.v in r.top..r.bottom

    fun padded(r: Roi, x: Float, y: Float) =
        clipped(r.left - x, r.top - y, r.right + x, r.bottom + y) ?: r

    fun fromCrop(crop: Roi, inner: Roi): Roi {
        fun x(v: Float) = (crop.left + (crop.right - crop.left) * v).coerceIn(0f, 1f)
        fun y(v: Float) = (crop.top + (crop.bottom - crop.top) * v).coerceIn(0f, 1f)
        return Roi(x(inner.left), y(inner.top), x(inner.right), y(inner.bottom))
    }

    /** Reject movement including roll. Quaternions q and -q encode the same rotation. */
    fun near(a: Pose, b: Pose, positionM: Float = 0.08f, minCosHalfAngle: Float = 0.9994f): Boolean {
        val q = a.rotation
        val r = b.rotation
        return SpatialMath.distance(a.position, b.position) <= positionM &&
            abs(q.x * r.x + q.y * r.y + q.z * r.z + q.w * r.w) >= minCosHalfAngle
    }
}
