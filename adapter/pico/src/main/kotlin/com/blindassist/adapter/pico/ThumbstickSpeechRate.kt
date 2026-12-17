package com.blindassist.adapter.pico

import kotlin.math.abs

/** Only a click counts. Scrolling, holding and diagonals never repeat a rate change. */
internal class ThumbstickSpeechRate {
    private var armed = false

    fun reset() { armed = false }

    fun update(
        leftPressed: Boolean, leftX: Float, leftY: Float,
        rightPressed: Boolean, rightX: Float, rightY: Float,
        occupied: Boolean,
    ): Int? {
        if (!leftPressed && !rightPressed) {
            armed = !occupied
            return null
        }
        val accept = armed && !occupied && leftPressed != rightPressed
        armed = false
        if (!accept) return null
        val x = if (leftPressed) leftX else rightX
        val y = if (leftPressed) leftY else rightY
        if (!x.isFinite() || !y.isFinite() || abs(x) > .45f) return null
        return when {
            y >= .65f -> 1
            y <= -.65f -> -1
            abs(y) <= .24f && abs(x) <= .24f -> 0
            else -> null
        }
    }
}
