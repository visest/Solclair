package com.blindassist.adapter.pico

import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.Pose
import com.blindassist.geometry.ImageSpace
import kotlin.math.abs

/** Monotonic, session-bound pose history. Both camera callbacks and scene updates use elapsedRealtimeNanos. */
internal class PoseHistory {
    private data class Entry(val timeNs: Long, val pose: Pose)
    private val history = ArrayDeque<Entry>()

    @Synchronized fun clear() = history.clear()

    @Synchronized fun add(ns: Long, pose: Pose): Boolean {
        val previous = history.lastOrNull()
        if (previous != null && ns <= previous.timeNs) return false
        val jump = previous != null && (ns - previous.timeNs > 300_000_000L ||
            !ImageSpace.near(previous.pose, pose, .65f, .8f))
        if (jump) history.clear()
        history.addLast(Entry(ns, pose))
        while (history.size > 96 || ns - history.first().timeNs > 1_200_000_000L) history.removeFirst()
        return jump
    }

    @Synchronized fun at(ns: Long, tolerance: Long = 100_000_000L): Pose? =
        history.minByOrNull { abs(it.timeNs - ns) }?.takeIf { abs(it.timeNs - ns) <= tolerance }?.pose

    @Synchronized fun stationaryDuring(first: Long, reference: Long, last: Long): Pose? =
        poseDuring(first, reference, last, 35_000_000L, 60_000_000L, 45_000_000L, .035f, .99990f)

    @Synchronized fun walkingDuring(first: Long, reference: Long, last: Long): Pose? =
        poseDuring(first, reference, last, 45_000_000L, 75_000_000L, 55_000_000L, .38f, .9920f)

    private fun poseDuring(
        first: Long,
        reference: Long,
        last: Long,
        anchorToleranceNs: Long,
        maxSampleGapNs: Long,
        maxTailGapNs: Long,
        maxPositionM: Float,
        minCosHalfAngle: Float,
    ): Pose? {
        val anchor = at(reference, anchorToleranceNs) ?: return null
        var previous = first
        for (sample in history) {
            if (sample.timeNs < first - 35_000_000L || sample.timeNs > last) continue
            if (sample.timeNs - previous > maxSampleGapNs ||
                !ImageSpace.near(anchor, sample.pose, maxPositionM, minCosHalfAngle)
            ) return null
            previous = sample.timeNs
        }
        return anchor.takeIf { last - previous <= maxTailGapNs }
    }
}

/** Sensor coordinates use pixels before stream center-cropping or orientation correction. */
internal data class CameraRegistration(
    val sensorWidth: Float,
    val sensorHeight: Float,
    val fx: Float,
    val fy: Float,
    val cx: Float,
    val cy: Float,
) {
    fun projection(head: Pose, width: Int, height: Int, clockwise: Int): ImageProjection? {
        if (sensorWidth <= 0f || sensorHeight <= 0f || width <= 0 || height <= 0) return null
        val scale = maxOf(width / sensorWidth, height / sensorHeight)
        val x = (cx - sensorWidth * .5f) * scale / width + .5f
        val y = (cy - sensorHeight * .5f) * scale / height + .5f
        val f = fx * scale / width
        val g = fy * scale / height
        if (f !in .08f..8f || g !in .08f..8f || x !in .1f..0.9f || y !in .1f..0.9f) return null
        // Camera2's pose reference need not be the PICO Stage. A forward camera aligned
        // with the head is an approximate bearing until a calibrated exposure is supplied.
        return when (clockwise) {
            0 -> ImageProjection(head, f, g, x, y, approximate = true)
            90 -> ImageProjection(head, g, f, 1f - y, x, approximate = true)
            180 -> ImageProjection(head, f, g, 1f - x, 1f - y, approximate = true)
            270 -> ImageProjection(head, g, f, y, 1f - x, approximate = true)
            else -> null
        }
    }
}
