package com.blindassist.orchestrator

import com.blindassist.contracts.*
import kotlin.math.abs

internal fun ElevationHazardMarker.isImmediateStep() = distanceM in .01f..1.10f

/** One warning on approach, with one priority escalation near the edge. No periodic narration. */
internal class StepFeedback(private val feedback: FeedbackArbiter) {
    private var last: ElevationHazardMarker? = null
    private var lastSeenNs = 0L
    private var firstSeenNs = 0L
    private var announced = 0
    private var pulsed = 0

    fun reset() {
        last = null
        lastSeenNs = 0L
        firstSeenNs = 0L
        announced = 0
        pulsed = 0
    }

    fun update(
        frame: SensorFrame,
        steps: List<ElevationHazardMarker>,
        audio: Boolean,
        higherRisk: Boolean,
    ): String? {
        if (frame.health == TrackingHealth.LOST) {
            reset()
            return null
        }
        val now = frame.stamp.timeNs
        val current = steps.filter { it.distanceM in .01f..2.8f }.minByOrNull { it.distanceM }
        if (current == null) {
            if (now - lastSeenNs > 1_200_000_000L) reset()
            return null
        }
        val previous = last
        if (previous == null || now - lastSeenNs !in 0L..1_200_000_000L ||
            previous.isDropOff != current.isDropOff || abs(previous.distanceM - current.distanceM) > .85f ||
            abs(previous.heightDeltaCm - current.heightDeltaCm) > 6
        ) {
            announced = 0
            pulsed = 0
            firstSeenNs = now
        }
        last = current
        lastSeenNs = now
        val near = current.isImmediateStep()
        val level = if (near) 2 else 1
        if (higherRisk || level <= announced || !near && now - firstSeenNs < 160_000_000L) return null
        val priority = if (near) FeedbackPriority.CRITICAL else FeedbackPriority.HIGH
        val name = if (current.isDropOff) "下行落差" else "上行台阶"
        val prompt = if (near) "前方$name" else "前方${formatTerseDistanceZh(current.distanceM)}$name"
        val key = "step_${current.isDropOff}_$level"
        val accepted = audio && feedback.submitVoice(FeedbackEvent.VoiceAnnouncement(
            id = key, priority = priority, stamp = frame.stamp, text = prompt, cooldownKey = key,
        ))
        val controller = when (frame.controllerMode) {
            ControllerMode.DUAL -> HapticTarget.BOTH
            ControllerMode.SINGLE_LEFT -> HapticTarget.LEFT
            ControllerMode.SINGLE_RIGHT -> HapticTarget.RIGHT
            ControllerMode.NONE -> null
        }
        if (controller != null && level > pulsed) {
            pulsed = level
            feedback.submitHaptic(FeedbackEvent.HapticPulse(
                id = key, priority = priority, stamp = frame.stamp, target = controller,
                level = if (near) 218 else 145, frequencyHz = 158, durationMs = if (near) 180 else 100,
                patternLabel = name, cooldownKey = key,
            ))
        }
        if (accepted || !audio) announced = level
        return if (accepted) prompt else null
    }
}
