package com.blindassist.geometry

import com.blindassist.contracts.*
import kotlin.math.abs

/** A precise surface hit cannot come from a bounding volume or a hole in a mesh. */
class SceneSurfaces(surfaces: List<TriangleSurface>) : SurfaceQuery {
    private val targets = surfaces.filter { it.bounds.semantic != SemanticClass.FLOOR && it.bounds.semantic != SemanticClass.CEILING }

    override fun nearest(ray: Ray): SurfaceHit? {
        var limit = 6f
        var id: String? = null
        for (surface in targets) {
            val t = surface.nearestDistance(ray, limit) ?: continue
            if (t >= .05f && t <= limit) {
                limit = t
                id = surface.bounds.id
            }
        }
        val anchor = id ?: return null
        val position = SpatialMath.add(ray.origin, SpatialMath.scale(SpatialMath.normalize(ray.direction), limit))
        return SurfaceHit(anchor, position)
    }

    companion object {
        /** Verify that both sides of the printed line land at the same depth as its center. */
        fun locateLine(surface: SurfaceQuery, camera: ImageProjection, line: Roi): SurfaceHit? {
            val p = ImageSpace.center(line)
            val middle = surface.nearest(ImageSpace.ray(camera, p)) ?: return null
            val z = -ImageSpace.local(camera.pose, middle.point).z
            if (z !in .22f..6f) return null
            val span = (line.right - line.left) * .30f
            for (u in listOf(p.u - span, p.u + span)) {
                val edge = surface.nearest(ImageSpace.ray(camera, NormalizedPoint(u, p.v))) ?: return null
                val depth = -ImageSpace.local(camera.pose, edge.point).z
                if (!depth.isFinite() || abs(z - depth) > (.05f * z).coerceIn(.025f, .14f)) return null
            }
            return middle
        }
    }
}
