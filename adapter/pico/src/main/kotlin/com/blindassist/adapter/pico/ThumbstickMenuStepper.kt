package com.blindassist.adapter.pico

import kotlin.math.abs

/**
 * Single-detent horizontal thumbstick stepper for eyes-free control dock browsing.
 * Must observe neutral (`|x| < RELEASE_THRESHOLD`) before arming so opening the menu while
 * holding a stick never jumps focus unexpectedly.
 */
internal class ThumbstickMenuStepper {
    companion object {
        private const val TRIGGER_THRESHOLD = 0.60f
        private const val RELEASE_THRESHOLD = 0.28f
        private const val MAX_VERTICAL_DRIFT = 0.58f
    }

    private var armed = false

    fun reset() {
        armed = false
    }

    fun update(leftX: Float, leftY: Float, rightX: Float, rightY: Float): Int? {
        if (!leftX.isFinite() || !leftY.isFinite() || !rightX.isFinite() || !rightY.isFinite()) return null
        if (abs(leftX) < RELEASE_THRESHOLD && abs(rightX) < RELEASE_THRESHOLD) {
            armed = true
            return null
        }
        if (!armed) return null
        val leftDir = when {
            leftX >= TRIGGER_THRESHOLD && abs(leftY) <= MAX_VERTICAL_DRIFT -> 1
            leftX <= -TRIGGER_THRESHOLD && abs(leftY) <= MAX_VERTICAL_DRIFT -> -1
            else -> 0
        }
        val rightDir = when {
            rightX >= TRIGGER_THRESHOLD && abs(rightY) <= MAX_VERTICAL_DRIFT -> 1
            rightX <= -TRIGGER_THRESHOLD && abs(rightY) <= MAX_VERTICAL_DRIFT -> -1
            else -> 0
        }
        if (leftDir != 0 && rightDir != 0 && leftDir != rightDir) {
            armed = false
            return null
        }
        val step = if (rightDir != 0) rightDir else leftDir
        if (step != 0) {
            armed = false
            return step
        }
        return null
    }
}
