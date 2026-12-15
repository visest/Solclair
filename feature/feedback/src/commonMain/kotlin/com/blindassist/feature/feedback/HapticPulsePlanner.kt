package com.blindassist.feature.feedback

import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import kotlin.math.roundToInt

class HapticPulsePlanner {
    private data class Pattern(val level: Int, val hz: Int, val ms: Int, val label: String)

    fun plan(hazard: Hazard?, controllerMode: ControllerMode): FeedbackEvent.HapticPulse? {
        if (hazard == null || controllerMode == ControllerMode.NONE) return null
        val critical = hazard.risk == RiskLevel.CRITICAL
        if (!critical && hazard.risk != RiskLevel.WARN) return null

        val direction = when {
            hazard.azimuthDeg < -18f -> HapticTarget.LEFT
            hazard.azimuthDeg > 18f -> HapticTarget.RIGHT
            else -> HapticTarget.BOTH
        }
        val target = when (controllerMode) {
            ControllerMode.DUAL -> direction
            ControllerMode.SINGLE_LEFT -> HapticTarget.LEFT
            ControllerMode.SINGLE_RIGHT -> HapticTarget.RIGHT
            ControllerMode.NONE -> return null
        }
        val pattern = if (controllerMode == ControllerMode.DUAL) {
            val boost = (30 * (1f - hazard.distanceM / 2f).coerceIn(0f, 1f)).roundToInt()
            if (critical) Pattern(220 + boost, 300, 90, "紧急避障")
            else Pattern(130 + boost, 160, 60, "障碍预警")
        } else when (direction) {
            HapticTarget.BOTH -> Pattern(240, 340, 80, "正前高频急促")
            target -> Pattern(180, 210, 90, "同侧中频提示")
            else -> Pattern(170, 80, 150, "异侧低频长震")
        }
        return FeedbackEvent.HapticPulse(
            id = "haptic_${hazard.id}",
            priority = if (critical) FeedbackPriority.CRITICAL else FeedbackPriority.HIGH,
            stamp = hazard.stamp,
            target = target,
            level = pattern.level,
            frequencyHz = pattern.hz,
            durationMs = pattern.ms,
            patternLabel = pattern.label,
            // Changing mesh IDs must not turn a steady obstacle into a continuous vibration.
            cooldownKey = "${controllerMode}_${direction}_${hazard.risk}",
        )
    }
}
