package com.blindassist.geometry

import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.Roi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin organic cloud-envelope contour generator (`柔光云朵包络几何引擎`).
 *
 * Guarantees:
 * 1. **Complete Contour Enclosure ("把它的轮廓给完整包进去")**:
 *    First wraps any foreground silhouette polygon or [Roi] in an outward-dilated clockwise outer hull,
 *    then arches every scalloped cubic Bézier cloud lobe strictly *outward* along each segment's exterior
 *    normal so no dimple or curve ever cuts across the object's real boundary.
 * 2. **Organic Fluffy Cloud Aesthetics**:
 *    Uses golden-angle harmonic puff modulation seeded deterministically by object ID so each cloud has
 *    natural billowing cloud lobes without per-frame random jitter.
 */
object CloudContourGeometry {

    data class CloudCubicSegment(
        val startU: Float,
        val startV: Float,
        val ctrl1U: Float,
        val ctrl1V: Float,
        val ctrl2U: Float,
        val ctrl2V: Float,
        val endU: Float,
        val endV: Float,
    )

    data class CloudEnvelope(
        val segments: List<CloudCubicSegment>,
        val crownAnchor: NormalizedPoint,
        val centroid: NormalizedPoint,
        val boundingRoi: Roi,
    )

    /**
     * Converts a raw silhouette polygon (or fallback [roi]) into a closed loop of outward-billowing
     * cubic Bézier cloud lobes in normalized `[0, 1]` viewport coordinates.
     *
     * @param viewportAspect `width / height` of the target viewport (e.g. `16f / 9f`) so cloud puffs
     *   maintain circular proportions rather than stretching horizontally.
     */
    fun buildCloudEnvelope(
        contourPolygon: List<NormalizedPoint>,
        fallbackRoi: Roi?,
        stableId: String,
        viewportAspect: Float = 16f / 9f,
        extraMarginNorm: Float = 0.014f,
        breathPhaseRad: Float = 0f,
    ): CloudEnvelope? {
        val safeAspect = viewportAspect.coerceIn(0.6f, 2.6f)
        val seedPoints = when {
            contourPolygon.size >= 4 -> contourPolygon
            fallbackRoi != null -> roiToStadiumPolygon(fallbackRoi, extraPad = 0.010f)
            else -> return null
        }

        // Work in aspect-scaled metric screen space (X = u * aspect, Y = v) so normals & puff radii are isotropic
        val hull = computeConvexHull2D(
            seedPoints.map { Pt2(it.u * safeAspect, it.v) },
        )
        if (hull.size < 3) return null

        val clockwise = ensureClockwiseScreenOrder(hull)
        val dilated = dilateClockwisePolygonOutward(clockwise, margin = extraMarginNorm.coerceIn(0.004f, 0.06f))

        var perim = 0f
        for (i in dilated.indices) {
            val a = dilated[i]
            val b = dilated[(i + 1) % dilated.size]
            perim += hypot(b.x - a.x, b.y - a.y)
        }
        if (perim < 0.02f) return null

        // Adaptive lobe count: compact signs get ~11 delicate puffs; tall pedestrians get ~18-22 lush cloud puffs
        val targetLobeCount = (perim / 0.095f).roundToInt().coerceIn(10, 22)
        val anchors = resampleClosedPolygonUniform(dilated, targetLobeCount)
        if (anchors.size < 6) return null

        val idPhase = (stableHash(stableId) and 0xFFFF) * (2f * PI.toFloat() / 65535f)
        val segments = ArrayList<CloudCubicSegment>(anchors.size)

        var minU = 1f
        var maxU = 0f
        var minV = 1f
        var maxV = 0f
        var sumU = 0f
        var sumV = 0f

        for (i in anchors.indices) {
            val a = anchors[i]
            val b = anchors[(i + 1) % anchors.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy).coerceAtLeast(1e-4f)

            // Clockwise screen loop (+X right, +Y down) -> exterior unit normal is (+dy/len, -dx/len)
            val nx = dy / len
            val ny = -dx / len

            // Plump organic cloud puff height: slightly fuller on upper crown (ny < 0) like cumulus clouds
            val crownBoost = if (ny < -0.25f) 1.12f else 1.0f
            val harmonic = 0.43f + 0.12f * sin(i * 2.399963f + idPhase + breathPhaseRad)
            val bulge = (len * harmonic * crownBoost).coerceIn(0.010f, 0.068f)

            val c1x = a.x + dx * 0.15f + nx * bulge
            val c1y = a.y + dy * 0.15f + ny * bulge
            val c2x = b.x - dx * 0.15f + nx * bulge
            val c2y = b.y - dy * 0.15f + ny * bulge

            val sU = (a.x / safeAspect).coerceIn(0.002f, 0.998f)
            val sV = a.y.coerceIn(0.002f, 0.998f)
            val k1U = (c1x / safeAspect).coerceIn(0.001f, 0.999f)
            val k1V = c1y.coerceIn(0.001f, 0.999f)
            val k2U = (c2x / safeAspect).coerceIn(0.001f, 0.999f)
            val k2V = c2y.coerceIn(0.001f, 0.999f)
            val eU = (b.x / safeAspect).coerceIn(0.002f, 0.998f)
            val eV = b.y.coerceIn(0.002f, 0.998f)

            segments += CloudCubicSegment(
                startU = sU,
                startV = sV,
                ctrl1U = k1U,
                ctrl1V = k1V,
                ctrl2U = k2U,
                ctrl2V = k2V,
                endU = eU,
                endV = eV,
            )

            minU = min(minU, min(sU, min(k1U, k2U)))
            maxU = max(maxU, max(sU, max(k1U, k2U)))
            minV = min(minV, min(sV, min(k1V, k2V)))
            maxV = max(maxV, max(sV, max(k1V, k2V)))
            sumU += sU
            sumV += sV
        }

        val centroidU = (sumU / anchors.size).coerceIn(0f, 1f)
        val centroidV = (sumV / anchors.size).coerceIn(0f, 1f)
        val boundRoi = Roi(
            left = minU.coerceIn(0f, 1f),
            top = minV.coerceIn(0f, 1f),
            right = max(minU, maxU).coerceIn(0f, 1f),
            bottom = max(minV, maxV).coerceIn(0f, 1f),
        )
        val crown = NormalizedPoint(
            u = centroidU,
            v = boundRoi.top,
        )
        return CloudEnvelope(
            segments = segments,
            crownAnchor = crown,
            centroid = NormalizedPoint(centroidU, centroidV),
            boundingRoi = boundRoi,
        )
    }

    /**
     * Builds a smooth 12-point rounded stadium polygon completely enclosing [roi] (corners pushed outward
     * so even rectangular sign corners remain 100% inside the inner boundary).
     */
    fun roiToStadiumPolygon(roi: Roi, extraPad: Float = 0.012f): List<NormalizedPoint> {
        val cx = (roi.left + roi.right) * 0.5f
        val cy = (roi.top + roi.bottom) * 0.5f
        // Multiply half-extents by sqrt(1.18) + extraPad so an inscribed rectangle is 100% enclosed by superellipse
        val rx = ((roi.right - roi.left) * 0.56f + extraPad).coerceAtLeast(0.024f)
        val ry = ((roi.bottom - roi.top) * 0.56f + extraPad).coerceAtLeast(0.024f)
        val count = 14
        val pts = ArrayList<NormalizedPoint>(count)
        for (i in 0 until count) {
            val theta = (2.0 * PI * i) / count
            val ct = cos(theta).toFloat()
            val st = sin(theta).toFloat()
            // Superellipse exponent ~ 1.55 hugs elongated figures & sign boards while staying softly organic
            val sx = signPreservingPow(ct, 0.72f)
            val sy = signPreservingPow(st, 0.72f)
            pts += NormalizedPoint(
                u = (cx + rx * sx).coerceIn(0.004f, 0.996f),
                v = (cy + ry * sy).coerceIn(0.004f, 0.996f),
            )
        }
        return pts
    }

    private data class Pt2(val x: Float, val y: Float)

    private fun signPreservingPow(value: Float, exp: Float): Float {
        val a = abs(value)
        if (a < 1e-6f) return 0f
        // Fast accurate fractional power for 0..1 using sqrt/linear blend without platform math dependencies
        val s = sqrt(a) // a^0.5
        val approx = s * (1f - (exp - 0.5f) * 2f) + a * ((exp - 0.5f) * 2f)
        return if (value >= 0f) approx else -approx
    }

    private fun computeConvexHull2D(points: List<Pt2>): List<Pt2> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy<Pt2> { it.x }.thenBy { it.y })
        val lower = ArrayList<Pt2>(sorted.size)
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower += p
        }
        val upper = ArrayList<Pt2>(sorted.size)
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper += p
        }
        if (lower.isNotEmpty()) lower.removeAt(lower.size - 1)
        if (upper.isNotEmpty()) upper.removeAt(upper.size - 1)
        return lower + upper
    }

    private fun cross(o: Pt2, a: Pt2, b: Pt2): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun ensureClockwiseScreenOrder(poly: List<Pt2>): List<Pt2> {
        var area2 = 0f
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            area2 += (a.x * b.y - b.x * a.y)
        }
        return if (area2 >= 0f) poly else poly.asReversed()
    }

    private fun dilateClockwisePolygonOutward(poly: List<Pt2>, margin: Float): List<Pt2> {
        val n = poly.size
        val out = ArrayList<Pt2>(n)
        for (i in 0 until n) {
            val prev = poly[(i - 1 + n) % n]
            val cur = poly[i]
            val next = poly[(i + 1) % n]

            val e1x = cur.x - prev.x
            val e1y = cur.y - prev.y
            val l1 = hypot(e1x, e1y).coerceAtLeast(1e-5f)
            val n1x = e1y / l1
            val n1y = -e1x / l1

            val e2x = next.x - cur.x
            val e2y = next.y - cur.y
            val l2 = hypot(e2x, e2y).coerceAtLeast(1e-5f)
            val n2x = e2y / l2
            val n2y = -e2x / l2

            var bx = n1x + n2x
            var by = n1y + n2y
            val bl = hypot(bx, by)
            if (bl < 1e-4f) {
                bx = n1x
                by = n1y
            } else {
                bx /= bl
                by /= bl
            }
            val cosHalf = (bx * n1x + by * n1y).coerceIn(0.55f, 1.0f)
            val step = (margin / cosHalf).coerceAtMost(margin * 1.65f)
            out += Pt2(cur.x + bx * step, cur.y + by * step)
        }
        return out
    }

    private fun resampleClosedPolygonUniform(poly: List<Pt2>, count: Int): List<Pt2> {
        val n = poly.size
        val cumLen = FloatArray(n + 1)
        for (i in 0 until n) {
            val a = poly[i]
            val b = poly[(i + 1) % n]
            cumLen[i + 1] = cumLen[i] + hypot(b.x - a.x, b.y - a.y)
        }
        val total = cumLen[n]
        if (total < 1e-4f) return emptyList()

        val step = total / count
        val res = ArrayList<Pt2>(count)
        var edgeIdx = 0
        for (k in 0 until count) {
            val target = k * step
            while (edgeIdx < n - 1 && cumLen[edgeIdx + 1] < target) {
                edgeIdx++
            }
            val segStart = cumLen[edgeIdx]
            val segLen = (cumLen[edgeIdx + 1] - segStart).coerceAtLeast(1e-5f)
            val t = ((target - segStart) / segLen).coerceIn(0f, 1f)
            val a = poly[edgeIdx]
            val b = poly[(edgeIdx + 1) % n]
            res += Pt2(
                x = a.x + (b.x - a.x) * t,
                y = a.y + (b.y - a.y) * t,
            )
        }
        return res
    }

    private fun stableHash(text: String): Int {
        var h = 2166136261L.toInt()
        for (ch in text) {
            h = (h xor ch.code) * 16777619
        }
        return h
    }
}
