package com.blindassist.adapter.pico

import com.blindassist.contracts.Vec3
import com.blindassist.geometry.SpatialMath
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class OpticalVolumeTest {
    @Test fun closedVolumeHasOutwardFacesUnitNormalsAndMatchingSeams() {
        for (size in listOf(Vec3(.54f, 1.83f, .36f), Vec3(.18f, .18f, .08f), Vec3(2.12f, .43f, 1.61f))) {
            val mesh = OpticalVolume.shell(size)
            val edges = mutableMapOf<Pair<String, String>, Int>()
            fun key(p: Vec3) = listOf(p.x, p.y, p.z).joinToString { (it * 100000f).roundToInt().toString() }
            for (v in mesh.vertices) {
                assertTrue(v.u in 0f..1f && v.v in 0f..1f)
                assertEquals(1f, SpatialMath.length(v.normal), .0001f)
                assertTrue(abs(v.point.x) <= size.x * .5f + .00001f)
                assertTrue(abs(v.point.y) <= size.y * .5f + .00001f)
                assertTrue(abs(v.point.z) <= size.z * .5f + .00001f)
            }
            for (triangle in mesh.triangles.chunked(3)) {
                val (a, b, c) = triangle.map { mesh.vertices[it] }
                val u = SpatialMath.subtract(b.point, a.point)
                val v = SpatialMath.subtract(c.point, a.point)
                val cross = Vec3(u.y * v.z - u.z * v.y, u.z * v.x - u.x * v.z, u.x * v.y - u.y * v.x)
                assertTrue(SpatialMath.dot(cross, a.normal) > 0f)
                val corners = listOf(a, b, c).map { key(it.point) }
                for (i in 0..2) {
                    val p = corners[i]
                    val q = corners[(i + 1) % 3]
                    val edge = minOf(p, q) to maxOf(p, q)
                    edges[edge] = (edges[edge] ?: 0) + 1
                }
            }
            assertTrue(edges.values.all { it == 2 })
        }
    }

    @Test fun stableGrainKeepsCoreClearAndRimVisible() {
        val pixels = OpticalVolume.crystalPixels()
        assertArrayEquals(pixels, OpticalVolume.crystalPixels())
        val n = OpticalVolume.SIDE
        fun alpha(x: Int, y: Int) = pixels[y * n + x] ushr 24
        assertTrue(alpha(n / 2, n / 2) < 16)
        assertTrue((0 until n).all { alpha(0, it) > 135 })
        assertTrue((0 until n).all { alpha(n - 1, it) > 135 })
    }
}
