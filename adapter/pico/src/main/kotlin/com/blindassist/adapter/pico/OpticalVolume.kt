package com.blindassist.adapter.pico

import com.blindassist.contracts.Vec3
import com.blindassist.geometry.SpatialMath
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Six continuous rounded faces. UV bands follow a physical bevel, even on tall thin targets. */
internal object OpticalVolume {
    data class Vertex(val point: Vec3, val normal: Vec3, val u: Float, val v: Float)
    data class Geometry(val vertices: List<Vertex>, val triangles: List<Int>)
    private val distances = floatArrayOf(0f, .24f, .50f, .77f, 1f, 1.52f, 2.35f)
    private val bands = floatArrayOf(0f, .015f, .032f, .051f, .069f, .105f, .175f)

    fun shell(size: Vec3): Geometry {
        val x = size.x * .5f
        val y = size.y * .5f
        val z = size.z * .5f
        val radius = minOf(.078f, minOf(x, y, z) * .36f)
        require(radius > 0f)
        val n = distances.size * 2
        val vertices = ArrayList<Vertex>(6 * n * n)
        val triangles = ArrayList<Int>(36 * (n - 1) * (n - 1))
        fun value(i: Int, half: Float): Float {
            val d = distances[min(i, n - i - 1)] * radius
            return if (i < distances.size) -half + d else half - d
        }
        fun uv(i: Int) = if (i < bands.size) bands[i] else 1f - bands[n - i - 1]
        fun face(w: Float, h: Float, locate: (Float, Float) -> Vec3) {
            val start = vertices.size
            for (j in 0 until n) for (i in 0 until n) {
                val point = locate(value(i, w), value(j, h))
                val center = Vec3(
                    point.x.coerceIn(-x + radius, x - radius),
                    point.y.coerceIn(-y + radius, y - radius),
                    point.z.coerceIn(-z + radius, z - radius),
                )
                val normal = SpatialMath.normalize(SpatialMath.subtract(point, center))
                vertices += Vertex(SpatialMath.add(center, SpatialMath.scale(normal, radius)), normal, uv(i), uv(j))
                if (i == 0 || j == 0) continue
                val a = start + (j - 1) * n + i - 1
                triangles.add(a)
                triangles.add(a + 1)
                triangles.add(a + n + 1)
                triangles.add(a)
                triangles.add(a + n + 1)
                triangles.add(a + n)
            }
        }
        face(x, y) { u, v -> Vec3(u, v, z) }
        face(x, y) { u, v -> Vec3(-u, v, -z) }
        face(z, y) { u, v -> Vec3(x, v, -u) }
        face(z, y) { u, v -> Vec3(-x, v, u) }
        face(x, z) { u, v -> Vec3(u, y, -v) }
        face(x, z) { u, v -> Vec3(u, -y, v) }
        return Geometry(vertices, triangles)
    }

    /** Static micro-grain and a feathered meniscus. No animation or readback of passthrough. */
    const val SIDE = 256
    fun crystalPixels(): IntArray {
        fun smooth(value: Float): Float {
            val t = value.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        var seed = 0xC45B1
        return IntArray(SIDE * SIDE) { index ->
            val u = (index % SIDE + .5f) / SIDE
            val v = (index / SIDE + .5f) / SIDE
            val d = min(min(u, 1f - u), min(v, 1f - v))
            val rim = 1f - smooth(d / .158f)
            val glint = 1f - smooth(abs(d - .026f) / .023f)
            seed = seed * 1664525 + 1013904223
            val grain = (seed ushr 16) / 65535f
            val frost = rim * (.54f + .32f * grain)
            val a = (.034f + frost + .16f * glint).coerceIn(0f, .97f)
            val cool = (u * .32f + v * .68f) * (1f - glint)
            val red = (255 - 28 * cool).roundToInt()
            val green = (253 - 12 * cool).roundToInt()
            val blue = (241 + 14 * cool).roundToInt()
            ((a * 255f).roundToInt() shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
}
