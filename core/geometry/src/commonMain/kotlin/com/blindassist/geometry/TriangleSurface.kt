package com.blindassist.geometry

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Vec3
import kotlin.math.abs

/** Built once per mesh update. Vertices and coarse bounds share Stage coordinates. */
class TriangleSurface private constructor(
    val bounds: MeshBoxSummary,
    private val xyz: FloatArray,
    private val indices: IntArray,
) {
    companion object {
        fun create(
            summary: MeshBoxSummary,
            pose: Pose,
            vertices: List<Vec3>,
            triangles: List<Int>,
        ): TriangleSurface? {
            if (vertices.size < 3 || triangles.size < 3 || triangles.size % 3 != 0 ||
                triangles.any { it !in vertices.indices }
            ) return null
            val xyz = FloatArray(vertices.size * 3)
            var xmin = Float.POSITIVE_INFINITY
            var ymin = xmin
            var zmin = xmin
            var xmax = Float.NEGATIVE_INFINITY
            var ymax = xmax
            var zmax = xmax
            vertices.forEachIndexed { i, v ->
                val p = SpatialMath.add(pose.position, SpatialMath.rotate(pose.rotation, v))
                if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) return null
                xyz[i * 3] = p.x
                xyz[i * 3 + 1] = p.y
                xyz[i * 3 + 2] = p.z
                xmin = minOf(xmin, p.x)
                ymin = minOf(ymin, p.y)
                zmin = minOf(zmin, p.z)
                xmax = maxOf(xmax, p.x)
                ymax = maxOf(ymax, p.y)
                zmax = maxOf(zmax, p.z)
            }
            val bounds = summary.copy(
                center = Vec3((xmin + xmax) * .5f, (ymin + ymax) * .5f, (zmin + zmax) * .5f),
                size = Vec3(
                    (xmax - xmin).coerceAtLeast(.01f),
                    (ymax - ymin).coerceAtLeast(.01f),
                    (zmax - zmin).coerceAtLeast(.01f),
                ),
            )
            return TriangleSurface(bounds, xyz, triangles.toIntArray())
        }
    }

    /** Two-sided Möller–Trumbore test. No per-triangle allocations in the pointing loop. */
    fun nearestDistance(ray: Ray, maxDistance: Float): Float? {
        SpatialMath.rayAabbIntersect(ray, bounds, maxDistance) ?: return null
        val o = ray.origin
        val d = SpatialMath.normalize(ray.direction)
        var nearest = maxDistance
        var found = false
        var i = 0
        while (i < indices.size) {
            val a = indices[i++] * 3
            val b = indices[i++] * 3
            val c = indices[i++] * 3
            val ux = xyz[b] - xyz[a]
            val uy = xyz[b + 1] - xyz[a + 1]
            val uz = xyz[b + 2] - xyz[a + 2]
            val vx = xyz[c] - xyz[a]
            val vy = xyz[c + 1] - xyz[a + 1]
            val vz = xyz[c + 2] - xyz[a + 2]
            val px = d.y * vz - d.z * vy
            val py = d.z * vx - d.x * vz
            val pz = d.x * vy - d.y * vx
            val det = ux * px + uy * py + uz * pz
            if (abs(det) < 1e-8f) continue
            val tx = o.x - xyz[a]
            val ty = o.y - xyz[a + 1]
            val tz = o.z - xyz[a + 2]
            val u = (tx * px + ty * py + tz * pz) / det
            if (u !in 0f..1f) continue
            val qx = ty * uz - tz * uy
            val qy = tz * ux - tx * uz
            val qz = tx * uy - ty * ux
            val v = (d.x * qx + d.y * qy + d.z * qz) / det
            if (v < 0f || u + v > 1f) continue
            val distance = (vx * qx + vy * qy + vz * qz) / det
            if (distance >= .05f && distance <= nearest) {
                found = true
                nearest = distance
            }
        }
        return nearest.takeIf { found }
    }
}
