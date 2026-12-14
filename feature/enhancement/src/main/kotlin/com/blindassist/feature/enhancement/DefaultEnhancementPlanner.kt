package com.blindassist.feature.enhancement

import com.blindassist.contracts.ContrastPreset
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.EnhancementConfig
import com.blindassist.contracts.EnhancementPlanner
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackingHealth

/**
 * Low-vision MR visual enhancement planner (L1 3D semantic contour overlay).
 * Safety rule: immediately emits an empty draw list when tracking is LOST so misaligned
 * virtual overlays never confuse a low-vision user.
 */
class DefaultEnhancementPlanner : EnhancementPlanner {

    override fun plan(
        frame: SensorFrame,
        hazards: List<Hazard>,
        pointingTarget: PointingTarget?,
        config: EnhancementConfig,
    ): List<DrawCommand> {
        if (!config.enabled || frame.health == TrackingHealth.LOST) {
            return emptyList()
        }

        val commands = mutableListOf<DrawCommand>()

        for (hazard in hazards) {
            if (hazard.risk == RiskLevel.UNKNOWN) continue
            if (hazard.distanceM > config.maxRangeM) continue
            if (hazard.risk == RiskLevel.LOW && !config.showLowRiskContours) continue

            commands += DrawCommand.HighlightBox(
                id = "hazard_${hazard.id}",
                center = hazard.worldPosition,
                size = hazard.size,
                color = colorFor(hazard.risk, config.preset),
                wireframe = true,
                risk = hazard.risk,
                label = hazard.label,
            )
        }

        if (pointingTarget?.worldHitPoint != null) {
            commands += DrawCommand.PointingReticle(
                position = pointingTarget.worldHitPoint!!,
                radiusM = if (pointingTarget.isLocked) 0.055f else 0.035f,
                color = if (pointingTarget.isLocked) {
                    RgbaColor(0.15f, 1.0f, 0.35f, 1f)
                } else {
                    RgbaColor(1.0f, 0.92f, 0.1f, 0.95f)
                },
                isLocked = pointingTarget.isLocked,
            )
        }

        return commands
    }

    private fun colorFor(risk: RiskLevel, preset: ContrastPreset): RgbaColor = when (preset) {
        ContrastPreset.HIGH_CONTRAST_YELLOW -> when (risk) {
            RiskLevel.CRITICAL -> RgbaColor(1.0f, 0.12f, 0.12f, 1.0f)
            RiskLevel.WARN -> RgbaColor(1.0f, 0.92f, 0.0f, 1.0f)
            else -> RgbaColor(0.25f, 0.95f, 1.0f, 0.85f)
        }
        ContrastPreset.DANGER_RED_CYAN -> when (risk) {
            RiskLevel.CRITICAL -> RgbaColor(1.0f, 0.05f, 0.30f, 1.0f)
            RiskLevel.WARN -> RgbaColor(1.0f, 0.55f, 0.0f, 1.0f)
            else -> RgbaColor(0.0f, 1.0f, 0.95f, 0.85f)
        }
        ContrastPreset.MONOCHROME_WHITE -> when (risk) {
            RiskLevel.CRITICAL -> RgbaColor(1.0f, 1.0f, 1.0f, 1.0f)
            RiskLevel.WARN -> RgbaColor(0.90f, 0.90f, 0.90f, 0.95f)
            else -> RgbaColor(0.70f, 0.70f, 0.70f, 0.80f)
        }
    }
}
