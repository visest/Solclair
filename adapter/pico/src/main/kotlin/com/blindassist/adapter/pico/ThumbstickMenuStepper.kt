package com.blindassist.adapter.pico

import kotlin.math.abs

/**
 * Single-detent 2D cardinal thumbstick stepper for eyes-free control menu browsing (Horizontal)
 * and discrete level adjustment (Vertical).
 * Must observe neutral (`|x| < RELEASE_THRESHOLD && |y| < RELEASE_THRESHOLD`) before arming so
 * opening the menu while holding a stick never jumps focus unexpectedly.
 */
internal class ThumbstickMenuStepper {
    enum class Axis { HORIZONTAL, VERTICAL }

    data class Step(val axis: Axis, val delta: Int)

    companion object {
        private const val TRIGGER_THRESHOLD = 0.60f
        private const val RELEASE_THRESHOLD = 0.28f
        private const val MAX_CROSS_AXIS_DRIFT = 0.52f
    }

    private var armed = false

    fun reset() {
        armed = false
    }

    fun update(leftX: Float, leftY: Float, rightX: Float, rightY: Float): Int? =
        update2D(leftX, leftY, rightX, rightY)?.takeIf { it.axis == Axis.HORIZONTAL }?.delta

    fun update2D(leftX: Float, leftY: Float, rightX: Float, rightY: Float): Step? {
        if (!leftX.isFinite() || !leftY.isFinite() || !rightX.isFinite() || !rightY.isFinite()) return null
        if (abs(leftX) < RELEASE_THRESHOLD && abs(leftY) < RELEASE_THRESHOLD &&
            abs(rightX) < RELEASE_THRESHOLD && abs(rightY) < RELEASE_THRESHOLD
        ) {
            armed = true
            return null
        }
        if (!armed) return null

        val leftStep = cardinalStep(leftX, leftY)
        val rightStep = cardinalStep(rightX, rightY)
        if (leftStep != null && rightStep != null && leftStep != rightStep) {
            armed = false
            return null
        }
        val chosen = rightStep ?: leftStep
        if (chosen != null) {
            armed = false
            return chosen
        }
        return null
    }

    private fun cardinalStep(x: Float, y: Float): Step? = when {
        x >= TRIGGER_THRESHOLD && abs(y) <= MAX_CROSS_AXIS_DRIFT -> Step(Axis.HORIZONTAL, 1)
        x <= -TRIGGER_THRESHOLD && abs(y) <= MAX_CROSS_AXIS_DRIFT -> Step(Axis.HORIZONTAL, -1)
        y >= TRIGGER_THRESHOLD && abs(x) <= MAX_CROSS_AXIS_DRIFT -> Step(Axis.VERTICAL, 1)
        y <= -TRIGGER_THRESHOLD && abs(x) <= MAX_CROSS_AXIS_DRIFT -> Step(Axis.VERTICAL, -1)
        else -> null
    }
}
