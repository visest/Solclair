package com.blindassist.geometry

import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Vec3
import kotlin.math.abs

/** Finds the nearest unobstructed window within the visible panel. All dimensions are normalized. */
object ReadingPlacement {
    data class Panel(val position: Vec3, val scale: Float)

    /** Keep the same angular size and bearing. Place close labels just in front of the
     * print and distant labels just in front of the dimming plane. */
    fun panel(view: ImageProjection, surface: Vec3, frame: Roi, referenceDepth: Float): Panel? {
        val z = -ImageSpace.local(view.pose, surface).z
        if (z !in .50f..6f || !referenceDepth.isFinite() || referenceDepth < .1f) return null
        val depth = minOf(z, referenceDepth) - .025f
        val p = ImageSpace.pointOnPlane(view, ImageSpace.center(frame), depth)
        return Panel(p, depth / referenceDepth)
    }

    fun place(
        source: Roi,
        width: Float,
        height: Float,
        safe: Roi,
        reserved: List<Roi>,
        peripheral: Boolean = false,
    ): Roi? {
        if (width <= 0f || height <= 0f || width >= safe.right - safe.left || height >= safe.bottom - safe.top ||
            !overlap(safe, source)
        ) return null
        val center = ImageSpace.center(source)
        val cx = center.u - width / 2
        val cy = center.v - height / 2
        val xs = mutableListOf(cx, source.left - width - .012f, source.right + .012f)
        if (peripheral) {
            xs += .36f - width / 2
            xs += .64f - width / 2
        }
        val ys = mutableListOf(cy, source.top - height - .020f, source.bottom + .020f)
        for (r in reserved) {
            xs += r.left - width - .010f
            xs += r.right + .010f
            ys += r.top - height - .017f
            ys += r.bottom + .017f
        }
        val obstacles = reserved.map { ImageSpace.padded(it, .006f, .011f) }
        var best: Roi? = null
        var bestScore = Float.POSITIVE_INFINITY
        for (x in xs) for (y in ys) {
            val left = x.coerceIn(safe.left, safe.right - width)
            val top = y.coerceIn(safe.top, safe.bottom - height)
            val rect = Roi(left, top, left + width, top + height)
            val dx = abs(left - cx)
            val dy = abs(top - cy)
            if (dx > .28f || dy > .34f) continue
            if (peripheral && abs(left + width / 2 - .5f) < .135f) continue
            val score = dx * dx + dy * dy * .38f + if (top > cy + .025f) .002f else 0f
            if (score >= bestScore || obstacles.any { overlap(rect, it) }) continue
            best = rect
            bestScore = score
        }
        return best
    }

    private fun overlap(a: Roi, b: Roi) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
}
