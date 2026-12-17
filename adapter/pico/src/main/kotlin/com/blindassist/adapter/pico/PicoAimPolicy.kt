package com.blindassist.adapter.pico

import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.SpatialMath

/** A single input owns both the ray and its buttons. No cross-hand pinch/trigger aggregation. */
internal data class AimInput(
    val ray: Ray,
    val right: Boolean,
    val source: PointingSource,
    val pinch: Boolean = false,
    val primary: Boolean = false,
    val secondary: Boolean = false,
) {
    val explicit get() = primary || secondary || pinch
}

internal data class FingerPose(
    val wrist: Vec3,
    val base: Vec3,
    val knuckle: Vec3,
    val tip: Vec3,
    val middleTip: Vec3,
    val ringTip: Vec3,
) {
    fun extendedIndex(): Ray? {
        val index = SpatialMath.subtract(tip, base)
        val length = SpatialMath.length(index)
        val arc = SpatialMath.distance(base, knuckle) + SpatialMath.distance(knuckle, tip)
        if (length !in .035f..0.14f || length < arc * .91f) return null
        val reach = SpatialMath.distance(wrist, tip)
        if (reach < SpatialMath.distance(wrist, middleTip) + .018f ||
            reach < SpatialMath.distance(wrist, ringTip) + .015f
        ) return null
        return Ray(tip, SpatialMath.normalize(index))
    }
}

internal class PicoAimPolicy {
    private data class Held(val input: AimInput, val timeNs: Long)
    private val lastHands = arrayOfNulls<Held>(2)
    private var previous: Held? = null

    fun reset() {
        lastHands.fill(null)
        previous = null
    }

    fun hand(right: Boolean, joints: FingerPose?, aim: Ray?, strength: Float, now: Long): AimInput? {
        val index = if (right) 1 else 0
        val held = lastHands[index]?.takeIf { now - it.timeNs in 0L..280_000_000L }
        val pinch = strength >= if (held?.input?.pinch == true) .53f else .78f
        val finger = joints?.extendedIndex()
        // A pinch bends the index finger. Preserve the last intentional ray on that same hand.
        val chosen = if (pinch) held?.input?.ray ?: aim ?: finger else finger
        if (chosen == null) return null
        val input = AimInput(chosen, right, PointingSource.BARE_HAND, pinch)
        lastHands[index] = Held(input, now)
        return input
    }

    fun choose(head: Pose, now: Long, candidates: List<AimInput>): AimInput? {
        val last = previous?.takeIf { now - it.timeNs in 0L..180_000_000L }?.input
        val forward = SpatialMath.rotate(head.rotation, Vec3.FORWARD)
        val chosen = candidates.filter {
            val dir = SpatialMath.normalize(it.ray.direction)
            val origin = ImageSpace.local(head, it.ray.origin)
            val facing = SpatialMath.dot(forward, dir)
            val raised = origin.z < -.09f && origin.y in -.62f..0.45f && facing > .47f
            facing.isFinite() && SpatialMath.length(origin) in .06f..1.4f &&
                (if (it.primary || it.secondary) facing > .08f else raised)
        }.maxByOrNull {
            val same = it.right == last?.right && it.source == last.source
            when {
                it.primary || it.secondary -> 40
                it.pinch -> 30
                it.source == PointingSource.BARE_HAND -> 20
                else -> 10
            } + if (same) 2 else 0
        } ?: return null
        val same = chosen.right == last?.right && chosen.source == last.source
        val result = if (same && !chosen.explicit &&
            SpatialMath.dot(last.ray.direction, chosen.ray.direction) > .98f
        ) {
            val smoothed = SpatialMath.normalize(SpatialMath.add(
                SpatialMath.scale(last.ray.direction, .52f), SpatialMath.scale(chosen.ray.direction, .48f),
            ))
            chosen.copy(ray = Ray(chosen.ray.origin, smoothed))
        } else chosen
        previous = Held(result, now)
        return result
    }
}
