package com.blindassist.geometry

import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.Roi
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CloudContourGeometryTest {

    @Test
    fun cloudEnvelopeCompletelyEnclosesHumanSilhouetteAndFormsClosedSmoothLoop() {
        // Concave human-like silhouette (narrow head, wider shoulders/arms, narrower legs)
        val humanSilhouette = listOf(
            NormalizedPoint(0.50f, 0.22f), // head top
            NormalizedPoint(0.54f, 0.28f), // head right
            NormalizedPoint(0.60f, 0.38f), // right shoulder
            NormalizedPoint(0.62f, 0.54f), // right hand/bag
            NormalizedPoint(0.57f, 0.72f), // right knee
            NormalizedPoint(0.56f, 0.88f), // right foot
            NormalizedPoint(0.50f, 0.89f), // base center
            NormalizedPoint(0.44f, 0.88f), // left foot
            NormalizedPoint(0.43f, 0.72f), // left knee
            NormalizedPoint(0.38f, 0.54f), // left arm
            NormalizedPoint(0.40f, 0.38f), // left shoulder
            NormalizedPoint(0.46f, 0.28f), // head left
        )

        val env = assertNotNull(
            CloudContourGeometry.buildCloudEnvelope(
                contourPolygon = humanSilhouette,
                fallbackRoi = null,
                stableId = "depth_trk_1",
                viewportAspect = 16f / 9f,
                extraMarginNorm = 0.015f,
            ),
        )

        assertTrue(env.segments.size in 10..22, "Expected organic cloud lobe count, got ${env.segments.size}")

        // Verify loop closure
        val first = env.segments.first()
        val last = env.segments.last()
        assertTrue(kotlin.math.abs(first.startU - last.endU) < 1e-4f)
        assertTrue(kotlin.math.abs(first.startV - last.endV) < 1e-4f)

        // Sample dense boundary of the cloud curve and verify 100% of original silhouette points lie strictly inside
        val sampledCloud = ArrayList<NormalizedPoint>(env.segments.size * 8)
        for (seg in env.segments) {
            for (k in 0 until 8) {
                val t = k / 8f
                val omt = 1f - t
                val u = omt * omt * omt * seg.startU +
                    3f * omt * omt * t * seg.ctrl1U +
                    3f * omt * t * t * seg.ctrl2U +
                    t * t * t * seg.endU
                val v = omt * omt * omt * seg.startV +
                    3f * omt * omt * t * seg.ctrl1V +
                    3f * omt * t * t * seg.ctrl2V +
                    t * t * t * seg.endV
                sampledCloud += NormalizedPoint(u, v)
            }
        }

        for (pt in humanSilhouette) {
            assertTrue(
                pointInPolygon(pt, sampledCloud),
                "Silhouette point $pt must be completely enclosed inside the Cloud-Contour Envelope",
            )
        }
    }

    @Test
    fun roiFallbackEnclosesAllFourCornersOfTrafficSign() {
        val signRoi = Roi(0.62f, 0.18f, 0.80f, 0.36f)
        val env = assertNotNull(
            CloudContourGeometry.buildCloudEnvelope(
                contourPolygon = emptyList(),
                fallbackRoi = signRoi,
                stableId = "sign_TRAFFIC_LIGHT_RED",
                viewportAspect = 16f / 9f,
            ),
        )
        val sampledCloud = env.segments.map { NormalizedPoint(it.startU, it.startV) }
        val corners = listOf(
            NormalizedPoint(signRoi.left, signRoi.top),
            NormalizedPoint(signRoi.right, signRoi.top),
            NormalizedPoint(signRoi.right, signRoi.bottom),
            NormalizedPoint(signRoi.left, signRoi.bottom),
        )
        for (c in corners) {
            assertTrue(pointInPolygon(c, sampledCloud), "Sign corner $c must sit strictly inside cloud anchors")
        }
    }

    private fun pointInPolygon(pt: NormalizedPoint, poly: List<NormalizedPoint>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val pi = poly[i]
            val pj = poly[j]
            val intersects = ((pi.v > pt.v) != (pj.v > pt.v)) &&
                (pt.u < (pj.u - pi.u) * (pt.v - pi.v) / (pj.v - pi.v + 1e-7f) + pi.u)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }
}
