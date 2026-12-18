package com.blindassist.orchestrator

import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.geometry.ImageSpace
import kotlin.math.abs

/** Preserve distinct signs in one view. Only an observation at the same location can replace a lamp. */
internal class SignMemory {
    private val visible = mutableListOf<Salient2DDetection>()

    private var previousExits = emptyList<Salient2DDetection>()

    fun clear() {
        visible.clear()
        previousExits = emptyList()
    }

    fun current(nowNs: Long, registered: Boolean): List<Salient2DDetection> {
        // Hold a live sign across at least two missed ~350 ms scans so one slow detection cannot blink it out.
        val ttl = if (registered) REGISTERED_TTL_NS else 1_850_000_000L
        visible.removeAll { nowNs - it.stamp.timeNs !in 0L..ttl }
        return visible.sortedByDescending { it.confidence }
    }

    internal companion object {
        const val REGISTERED_TTL_NS = 1_150_000_000L
    }

    fun accept(
        seen: List<Salient2DDetection>,
        nowNs: Long,
        registered: Boolean,
    ): List<Salient2DDetection> {
        val previous = current(nowNs, registered).toMutableList()
        visible.clear()
        val exits = if (registered) seen.filter { it.category == VisualSignCategory.SIGN_EMERGENCY_EXIT }
            .take(16) else emptyList()
        for (d in seen.sortedByDescending { it.confidence }.take(16)) {
            val p = ImageSpace.center(d.roi)
            val lamp = d.category.isTrafficSignal
            fun separation(old: Salient2DDetection): Float {
                val o = ImageSpace.center(old.roi)
                val dx = abs(p.u - o.u)
                val dy = abs(p.v - o.v)
                if (dx > .065f || dy > (if (lamp) .19f else .08f)) return Float.MAX_VALUE
                return dx + dy * .65f
            }
            // Green panels and signs on shop fronts can resemble an exit for one exposure.
            if (registered && d.category == VisualSignCategory.SIGN_EMERGENCY_EXIT &&
                previousExits.none {
                    it.stamp.worldEpoch == d.stamp.worldEpoch &&
                        d.stamp.timeNs - it.stamp.timeNs in 1L..950_000_000L && separation(it) <= .055f
                }
            ) continue
            val match = previous.filter {
                it.stamp.worldEpoch == d.stamp.worldEpoch &&
                    (it.category == d.category || lamp && it.category.isTrafficSignal) &&
                    separation(it) != Float.MAX_VALUE
            }.minByOrNull(::separation)
            if (match != null) previous.remove(match)
            val old = match?.takeIf { it.category == d.category && separation(it) < .055f }
            if (old == null) {
                visible += d
                continue
            }
            val a = old.roi
            val b = d.roi
            fun smooth(x: Float, y: Float) = x * .28f + y * .72f
            val x = old.estimatedDistanceM
            val y = d.estimatedDistanceM
            visible += d.copy(
                roi = Roi(smooth(a.left, b.left), smooth(a.top, b.top), smooth(a.right, b.right), smooth(a.bottom, b.bottom)),
                estimatedDistanceM = if (x != null && y != null && abs(x - y) < .6f) smooth(x, y) else y,
            )
        }
        previousExits = exits
        visible += previous.take((16 - visible.size).coerceAtLeast(0))
        return current(nowNs, registered)
    }
}
