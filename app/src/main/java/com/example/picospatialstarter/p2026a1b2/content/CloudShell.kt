package com.example.picospatialstarter.p2026a1b2.content

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Vec3
import com.blindassist.feature.enhancement.GroundFootprint
import com.blindassist.geometry.ImageSpace
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Option B cloud shell: the measured silhouette padded by about 7 cm, gaps between legs and arms
 * filled, outline smoothed. All shapes are plain 2D paths over the measured bands.
 */
internal object CloudShell {
    const val PAD_M = 0.07f

    /** Closed, smoothed outline around eight silhouette bands, in pixels. */
    fun path(silhouette: TargetSilhouette, roi: com.blindassist.contracts.Roi, w: Float, h: Float, padPx: Float): Path {
        val n = silhouette.left.size
        // Close the gaps: each band takes the widest of its neighbours, then a 1-2-1 blur rounds the steps.
        val l = FloatArray(n) { i -> (max(0, i - 1)..min(n - 1, i + 1)).minOf { silhouette.left[it] } }
        val r = FloatArray(n) { i -> (max(0, i - 1)..min(n - 1, i + 1)).maxOf { silhouette.right[it] } }
        fun blur(a: FloatArray) = FloatArray(n) { i -> (a[max(0, i - 1)] + 2 * a[i] + a[min(n - 1, i + 1)]) / 4f }
        val left = blur(l)
        val right = blur(r)
        val top = roi.top * h - padPx
        val bottom = roi.bottom * h + padPx * 0.55f
        fun row(i: Int) = (roi.top + (roi.bottom - roi.top) * (i + 0.5f) / n) * h
        val cx = (left[0] + right[0]) * 0.5f * w
        val pts = ArrayList<Offset>(2 * n + 6)
        pts += Offset(cx, top)
        pts += Offset(right[0] * w + padPx * 0.55f, top + padPx * 0.35f)
        for (i in 0 until n) pts += Offset(right[i] * w + padPx, row(i))
        pts += Offset(right[n - 1] * w + padPx * 0.8f, bottom - padPx * 0.2f)
        pts += Offset((left[n - 1] + right[n - 1]) * 0.5f * w, bottom)
        pts += Offset(left[n - 1] * w - padPx * 0.8f, bottom - padPx * 0.2f)
        for (i in n - 1 downTo 0) pts += Offset(left[i] * w - padPx, row(i))
        pts += Offset(left[0] * w - padPx * 0.55f, top + padPx * 0.35f)
        return catmullRom(pts)
    }

    /**
     * Shell from the depth samples themselves, one row per depth row. Each row spans the leftmost to
     * rightmost sample at the target's depth, so gaps between legs and arms are filled. Rows are then
     * grown by [padPx] in every direction and smoothed. Null when too few rows match.
     */
    /** Depth-traced shell plus the measured target depth in metres. */
    data class ShellTrace(val path: Path, val depthM: Float)

    fun depthPath(
        depth: DepthFrame,
        imageRoi: Roi,
        srcAspect: Float,
        dstAspect: Float,
        w: Float,
        h: Float,
        padPx: Float,
        feetExtra: Float = 0f,
    ): ShellTrace? {
        val mm = depth.depthMillimeters ?: return null
        val dw = depth.width
        val dh = depth.height
        if (dw < 8 || dh < 8 || mm.size != dw * dh) return null
        val rw = imageRoi.right - imageRoi.left
        val c0 = ((imageRoi.left - 0.25f * rw) * dw).toInt().coerceIn(0, dw - 1)
        val c1 = ((imageRoi.right + 0.25f * rw) * dw).toInt().coerceIn(c0 + 1, dw)
        val r0 = ((imageRoi.top - 0.03f) * dh).toInt().coerceIn(0, dh - 1)
        val r1 = ((imageRoi.bottom + feetExtra) * dh).toInt().coerceIn(r0 + 1, dh)
        // Target depth: median of the central part of the measured box.
        val core = ArrayList<Int>()
        val cc0 = (imageRoi.left + 0.3f * rw) * dw
        val cc1 = (imageRoi.right - 0.3f * rw) * dw
        val rr0 = (imageRoi.top + 0.25f * (imageRoi.bottom - imageRoi.top)) * dh
        val rr1 = (imageRoi.top + 0.7f * (imageRoi.bottom - imageRoi.top)) * dh
        for (r in rr0.toInt().coerceIn(0, dh - 1)..rr1.toInt().coerceIn(0, dh - 1)) {
            for (c in cc0.toInt().coerceIn(0, dw - 1)..cc1.toInt().coerceIn(0, dw - 1)) {
                val z = mm[r * dw + c].toInt() and 0xffff
                if (z > 100) core += z
            }
        }
        if (core.size < 4) return null
        core.sort()
        val target = core[core.size / 2]
        val tol = max(320, (target * 0.16f).toInt())
        // Keep only samples connected to the measured core, so a neighbour at a similar depth
        // is never merged into this shell. Neighbouring samples must also agree with each other.
        val gw = c1 - c0
        val gh = r1 - r0
        val keep = BooleanArray(gw * gh)
        fun z(r: Int, c: Int) = mm[r * dw + c].toInt() and 0xffff
        fun ok(r: Int, c: Int) = z(r, c).let { it > 100 && abs(it - target) <= tol }
        val queue = ArrayDeque<Int>()
        val seedRow = ((rr0 + rr1) / 2f).toInt().coerceIn(r0, r1 - 1)
        for (c in cc0.toInt().coerceIn(c0, c1 - 1)..cc1.toInt().coerceIn(c0, c1 - 1)) {
            for (r in rr0.toInt().coerceIn(r0, r1 - 1)..rr1.toInt().coerceIn(r0, r1 - 1)) {
                if (abs(r - seedRow) > 1 && c != ((cc0 + cc1) / 2f).toInt()) continue
                val i = (r - r0) * gw + (c - c0)
                if (!keep[i] && ok(r, c)) { keep[i] = true; queue.addLast(i) }
            }
        }
        val stepTol = max(140, (target * 0.07f).toInt())
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val r = r0 + i / gw
            val c = c0 + i % gw
            val zc = z(r, c)
            for (d in 0 until 4) {
                val nr = r + if (d == 0) -1 else if (d == 1) 1 else 0
                val nc = c + if (d == 2) -1 else if (d == 3) 1 else 0
                if (nr !in r0 until r1 || nc !in c0 until c1) continue
                val j = (nr - r0) * gw + (nc - c0)
                if (keep[j] || !ok(nr, nc) || abs(z(nr, nc) - zc) > stepTol) continue
                keep[j] = true
                queue.addLast(j)
            }
        }
        val rows = ArrayList<FloatArray>()
        for (r in r0 until r1) {
            var lo = -1
            var hi = -1
            for (c in c0 until c1) {
                if (keep[(r - r0) * gw + (c - c0)]) {
                    if (lo < 0) lo = c
                    hi = c + 1
                }
            }
            if (lo >= 0) rows += floatArrayOf((r + 0.5f) / dh, lo.toFloat() / dw, hi.toFloat() / dw)
        }
        if (rows.size < 3) return null
        // The floor around the feet reads the same depth. Keep the lowest rows within the stance above.
        val n = rows.size
        val stance = rows.subList((n * 0.6f).toInt(), max((n * 0.85f).toInt(), (n * 0.6f).toInt() + 1))
        val sl = stance.minOf { it[1] }
        val sr = stance.maxOf { it[2] }
        for (i in (n * 0.85f).toInt() until n) {
            rows[i][1] = max(rows[i][1], sl - 0.01f)
            rows[i][2] = min(rows[i][2], sr + 0.01f)
        }
        // Panel pixels.
        val pv = FloatArray(n)
        var pl = FloatArray(n)
        var pr = FloatArray(n)
        for (i in 0 until n) {
            val a = mapUvForCenterCrop(rows[i][1], rows[i][0], srcAspect, dstAspect)
            val b = mapUvForCenterCrop(rows[i][2], rows[i][0], srcAspect, dstAspect)
            pv[i] = a.v * h
            pl[i] = a.u * w
            pr[i] = b.u * w
        }
        // Vertical growth: each row takes the widest row within the pad distance.
        val rowStep = if (n > 1) (pv[n - 1] - pv[0]) / (n - 1) else 1f
        val k = (padPx / rowStep.coerceAtLeast(1f)).toInt().coerceIn(0, 4)
        pl = FloatArray(n) { i -> (max(0, i - k)..min(n - 1, i + k)).minOf { pl[it] } - padPx }
        pr = FloatArray(n) { i -> (max(0, i - k)..min(n - 1, i + k)).maxOf { pr[it] } + padPx }
        repeat(2) {
            val l2 = FloatArray(n) { i -> (pl[max(0, i - 1)] + 2 * pl[i] + pl[min(n - 1, i + 1)]) / 4f }
            val r2 = FloatArray(n) { i -> (pr[max(0, i - 1)] + 2 * pr[i] + pr[min(n - 1, i + 1)]) / 4f }
            pl = l2
            pr = r2
        }
        val top = pv[0] - rowStep * 0.5f - padPx
        val bottom = pv[n - 1] + rowStep * 0.5f + padPx * 0.55f
        val pts = ArrayList<Offset>(2 * n + 4)
        pts += Offset((pl[0] + pr[0]) / 2f, top)
        val stride = max(1, n / 24)
        for (i in 0 until n step stride) pts += Offset(pr[i], pv[i])
        pts += Offset(pr[n - 1] - padPx * 0.2f, bottom - padPx * 0.15f)
        pts += Offset((pl[n - 1] + pr[n - 1]) / 2f, bottom)
        pts += Offset(pl[n - 1] + padPx * 0.2f, bottom - padPx * 0.15f)
        for (i in ((n - 1) / stride * stride) downTo 0 step stride) pts += Offset(pl[i], pv[i])
        return ShellTrace(catmullRom(pts), target / 1000f)
    }

    private fun catmullRom(pts: List<Offset>): Path = Path().apply {
        val n = pts.size
        moveTo(pts[0].x, pts[0].y)
        for (i in 0 until n) {
            val p0 = pts[(i - 1 + n) % n]
            val p1 = pts[i]
            val p2 = pts[(i + 1) % n]
            val p3 = pts[(i + 2) % n]
            cubicTo(
                p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f,
                p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f,
                p2.x, p2.y,
            )
        }
        close()
    }

    private fun Path.shifted(d: Offset) = Path().also { it.addPath(this, d) }

    /**
     * Side thickness toward the upper right, frost fill, top lip, glow and crisp rim.
     * [emphasis] widens rim and glow with closing speed; [dimPhase] is the 3 Hz critical breath.
     */
    fun DrawScope.drawShell(
        pipeline: CachedAgslGlassPipeline,
        backdrop: OpticalGlassBackdropState,
        viewOriginInRoot: Offset,
        shell: Path,
        box: Projected3DCuboid,
        depthM: Float?,
        bright: Color,
        mid: Color,
        shadow: Color,
        rim: Color,
        critical: Boolean,
        dimPhase: Boolean,
        emphasis: Float,
    ) {
        val bounds = shell.getBounds()
        if (bounds.isEmpty) return
        val e = (bounds.height * 0.045f).coerceIn(6.dp.toPx(), 16.dp.toPx())
        val step = Offset(e, -0.57f * e)
        var side = Path().also { it.addPath(shell) }
        for (k in 1..6) side = Path.combine(PathOperation.Union, side, shell.shifted(step * (k / 6f)))
        side = Path.combine(PathOperation.Difference, side, shell)
        drawPath(
            side,
            Brush.linearGradient(listOf(mid.darken(0.82f), shadow), bounds.topLeft, bounds.bottomRight),
            alpha = 0.9f,
        )

        val filled = drawCloudShellFill(
            pipeline, backdrop, viewOriginInRoot, shell, bounds, box, depthM, bright, mid, shadow,
            boost = if (critical) 0.10f else 0f,
        )
        if (!filled) {
            drawPath(shell, Brush.verticalGradient(listOf(bright, mid), bounds.top, bounds.bottom), alpha = 0.9f)
        }

        val lip = Path.combine(PathOperation.Difference, shell, shell.shifted(Offset(0f, 7.dp.toPx())))
        drawPath(lip, Color.White, alpha = 0.35f)

        val k = emphasis.coerceIn(0f, 1f)
        val breath = if (critical && dimPhase) 0.62f else 1f
        val grow = 1f + 0.6f * k
        drawPath(shell, rim, alpha = 0.10f * breath, style = Stroke(16.dp.toPx() * grow))
        drawPath(shell, rim, alpha = 0.18f * breath, style = Stroke(8.dp.toPx() * grow))
        drawPath(shell, rim, alpha = 0.30f * breath, style = Stroke(4.dp.toPx() * grow))
        drawPath(shell, rim, alpha = 0.94f, style = Stroke((2.2f + 1.2f * k).dp.toPx(), join = StrokeJoin.Round))
    }

    private fun Color.darken(f: Float) = Color(red * f, green * f, blue * f, alpha)

    /** Footprint placement in panel pixels. */
    data class FootprintGeometry(val center: Offset, val radii: Size, val wake: Offset?)

    /**
     * Projects the floor footprint through the depth view. Falls back to the bottom of the silhouette
     * when the view is missing or disagrees with the drawn target. Null when the feet are off-screen.
     */
    fun footprintGeometry(
        footprint: GroundFootprint,
        silhouette: TargetSilhouette,
        roi: com.blindassist.contracts.Roi,
        view: ImageProjection?,
        imageAspect: Float,
        panelAspect: Float,
        w: Float,
        h: Float,
        minRadiusPx: Float,
    ): FootprintGeometry? {
        if (roi.bottom >= 0.985f) return null
        val last = silhouette.left.lastIndex
        val feetL = silhouette.left[last] * w
        val feetR = silhouette.right[last] * w
        if (view != null) {
            fun p(v: Vec3) = ImageSpace.panelPoint(view, v, imageAspect, panelAspect)?.let { Offset(it.u * w, it.v * h) }
            val c = footprint.center
            val rr = footprint.radiusM
            val ring = listOf(
                Vec3(c.x + rr, c.y, c.z), Vec3(c.x - rr, c.y, c.z), Vec3(c.x, c.y, c.z + rr), Vec3(c.x, c.y, c.z - rr),
            ).map { p(it) }
            val center = p(c)
            val inside = center != null && center.x in (roi.left * w - 0.08f * w)..(roi.right * w + 0.08f * w) &&
                center.y in (roi.top * h)..(roi.bottom * h + 0.12f * h)
            if (center != null && inside && ring.all { it != null } && center.y < h) {
                val pts = ring.filterNotNull()
                val rx = max((pts.maxOf { it.x } - pts.minOf { it.x }) / 2f, minRadiusPx)
                val ry = max((pts.maxOf { it.y } - pts.minOf { it.y }) / 2f, rx * 0.18f)
                val wake = footprint.wake?.let { wv -> p(Vec3(c.x + wv.x, c.y, c.z + wv.z))?.minus(center) }
                return FootprintGeometry(center, Size(rx, ry), wake)
            }
        }
        val rx = max((feetR - feetL) * 0.95f / 2f + minRadiusPx * 0.5f, minRadiusPx)
        val ry = rx * 0.26f
        val center = Offset((feetL + feetR) / 2f, roi.bottom * h + ry * 0.15f)
        val wake = footprint.wake?.let { wv ->
            val len = hypot(wv.x, wv.z)
            if (len < 1e-3f) null else Offset(wv.x / len * rx * 1.6f * min(1f, len / 1.2f), wv.z / len * ry)
        }
        return FootprintGeometry(center, Size(rx, ry), wake)
    }

    /**
     * Footprint, optional wake and chevrons. Emphasis changes brightness and size, never the timing.
     * The back pass lies under the shell; the front pass redraws the near half of the ring and the
     * chevrons over it, because that part of the floor is closer to the wearer than the body.
     */
    fun DrawScope.drawFootprint(geo: FootprintGeometry, emphasis: Float, color: Color, front: Boolean = false) {
        val k = emphasis.coerceIn(0f, 1f)
        val rx = geo.radii.width * (1f + 0.18f * k)
        val ry = geo.radii.height * (1f + 0.18f * k)
        fun glowOval(c: Offset, sx: Float, sy: Float, alpha: Float) {
            if (sx < 1f || sy < 1f) return
            scale(1f, sy / sx, pivot = c) {
                drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), c, sx),
                    radius = sx,
                    center = c,
                )
            }
        }
        val wake = geo.wake
        val oval = Rect(geo.center.x - rx, geo.center.y - ry, geo.center.x + rx, geo.center.y + ry)
        val glowStroke = Stroke((4f + 8f * k).dp.toPx() * 0.5f)
        val crispStroke = Stroke((1.8f + 1.4f * k).dp.toPx(), cap = StrokeCap.Round)
        if (!front) {
            if (wake != null) {
                for (i in 10 downTo 1) {
                    val t = i / 10f
                    val c = geo.center + wake * t
                    glowOval(c, rx * (1f - 0.5f * t), ry * (1f - 0.4f * t), 0.55f * (1f - t) * (0.45f + 0.35f * k))
                }
            }
            glowOval(geo.center, rx, ry, 0.8f * (0.55f + 0.35f * k))
            drawOval(color, oval.topLeft, oval.size, alpha = 0.25f + 0.45f * k, style = glowStroke)
            drawOval(color, oval.topLeft, oval.size, alpha = 0.7f + 0.3f * k, style = crispStroke)
            return
        }
        drawArc(color, 0f, 180f, false, oval.topLeft, oval.size, alpha = 0.25f + 0.45f * k, style = glowStroke)
        drawArc(color, 0f, 180f, false, oval.topLeft, oval.size, alpha = 0.7f + 0.3f * k, style = crispStroke)

        if (wake != null) {
            val len = wake.getDistance()
            if (len < 1f) return
            val d = wake / len
            val nrm = Offset(-d.y, d.x)
            val count = when {
                k < 0.35f -> 1
                k < 0.7f -> 2
                else -> 3
            }
            for (j in 0 until count) {
                val t = 0.30f + j * 0.22f
                val tip = geo.center + wake * t
                val s = max(ry, rx * 0.4f) * (0.5f + 0.2f * k) * (1f - 0.3f * t)
                val back = d * (s * 1.1f)
                val wing = nrm * s
                val path = Path().apply {
                    moveTo((tip - back + wing).x, (tip - back + wing).y)
                    lineTo(tip.x, tip.y)
                    lineTo((tip - back - wing).x, (tip - back - wing).y)
                }
                drawPath(
                    path, color, alpha = 0.95f * (1f - 0.2f * j),
                    style = Stroke((2f + 1.5f * k).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
