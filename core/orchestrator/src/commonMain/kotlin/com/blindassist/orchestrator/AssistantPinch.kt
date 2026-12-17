package com.blindassist.orchestrator

import com.blindassist.contracts.AssistantHands

/**
 * One open -> pinch -> release cycle has one owner. Only an observed release can
 * start in-app speech. Missing or stale samples never complete a pinch.
 */
internal class AssistantPinch {
    enum class Event { BEGIN, CANCEL, SPEAK, HAND_OFF }

    private var leftReady = false
    private var rightReady = false
    private var leftOwner: Boolean? = null
    private var startNs = 0L
    private var lastNs: Long? = null
    private var firedAtNs: Long? = null
    val pending get() = leftOwner != null

    fun reset() {
        leftReady = false
        rightReady = false
        leftOwner = null
        lastNs = null
        firedAtNs = null
    }

    fun sample(hands: AssistantHands?, now: Long): Event? {
        val interrupted = hands == null || lastNs?.let { now - it !in 0L..260_000_000L } == true
        val cancelled = pending && interrupted
        if (interrupted) reset()
        lastNs = now

        val left = hands?.left?.takeIf { it in 0f..1f }
        val right = hands?.right?.takeIf { it in 0f..1f }
        val owner = leftOwner
        if (owner == null) {
            if (firedAtNs?.let { now - it < 550_000_000L } == true) return null
            leftReady = left != null && (leftReady || left <= .45f)
            rightReady = right != null && (rightReady || right <= .45f)
            val closeLeft = leftReady && left != null && left >= .78f
            val closeRight = rightReady && right != null && right >= .78f
            if (closeLeft || closeRight) {
                leftOwner = closeLeft
                startNs = now
                return Event.BEGIN
            }
            return if (cancelled) Event.CANCEL else null
        }

        val value = if (owner) left else right
        val duration = now - startNs
        val event = when {
            value == null -> Event.CANCEL
            value < .53f -> if (duration >= 75_000_000L) Event.SPEAK else Event.CANCEL
            duration >= 900_000_000L -> Event.HAND_OFF
            else -> return null
        }
        leftOwner = null
        leftReady = false
        rightReady = false
        if (event != Event.CANCEL) firedAtNs = now
        return event
    }
}
