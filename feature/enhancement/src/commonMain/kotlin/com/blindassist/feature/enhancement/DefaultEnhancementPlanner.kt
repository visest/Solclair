package com.blindassist.feature.enhancement

import com.blindassist.contracts.ContrastPreset
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.EnhancementConfig
import com.blindassist.contracts.EnhancementPlanner
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.LightPerceptionCell
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackingHealth
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.SpatialMath

private const val GRID_COLS = 5
private const val GRID_ROWS = 3
private const val MAX_FOOTPRINTS = 3

/**
 * Plans contours and light blocks independently. Tracking loss clears both outputs.
 */
class DefaultEnhancementPlanner : EnhancementPlanner {

    override fun planLightGrid(
        frame: SensorFrame,
        hazards: List<Hazard>,
        config: EnhancementConfig,
    ): LightPerceptionGrid? {
        if (!config.enableLightPerceptionBlocks || frame.health == TrackingHealth.LOST) return null

        val risks = Array(GRID_ROWS * GRID_COLS) { RiskLevel.LOW }
        val headY = frame.headPose.position.y
        for (hazard in hazards) {
            if (hazard.risk != RiskLevel.WARN && hazard.risk != RiskLevel.CRITICAL) continue
            if (hazard.distanceM !in 0f..config.maxRangeM) continue

            val azimuth = hazard.azimuthDeg
            val col = when {
                azimuth !in -85f..85f -> continue
                azimuth < -45f -> 0
                azimuth < -15f -> 1
                azimuth <= 15f -> 2
                azimuth <= 45f -> 3
                else -> 4
            }
            val topY = hazard.worldPosition.y + hazard.size.y * 0.5f
            val row = when {
                hazard.semantic == SemanticClass.STAIRWAY || topY - headY < -0.65f -> 2
                hazard.worldPosition.y - headY > 0.20f -> 0
                else -> 1
            }
            val index = row * GRID_COLS + col
            if (hazard.risk.severity > risks[index].severity) risks[index] = hazard.risk
        }

        val cells = risks.mapIndexed { index, risk ->
            LightPerceptionCell(
                col = index % GRID_COLS,
                row = index / GRID_COLS,
                luminance = when (risk) {
                    RiskLevel.CRITICAL -> 1f
                    RiskLevel.WARN -> 0.65f
                    else -> 0f
                },
                pulseSlow3Hz = risk == RiskLevel.CRITICAL,
                risk = risk,
            )
        }
        return LightPerceptionGrid(stamp = frame.stamp, cells = cells)
    }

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

        val isolation = config.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION
        val liveLowVision = frame.registration != null && config.viewerMode == DisplayViewerMode.LOW_VISION_CONTOUR
        if (isolation) {
            commands += DrawCommand.BackgroundDimmerDome(
                enabled = true,
                dimAlpha = config.backgroundDimAlpha.coerceIn(0.70f, 0.96f),
            )
        } else if (config.enableRealMeshWireframe && !liveLowVision) {
            commands += DrawCommand.MeshSurfacePolicy(
                enabled = true,
                maxRangeM = config.maxRangeM,
                wireframeColor = colorFor(RiskLevel.LOW, config.preset),
            )
        }

        val planarIds = mutableSetOf<String>()
        for (box in frame.meshSnapshot?.boxes.orEmpty()) {
            if (!box.isPlanarSurfaceTarget && box.semantic != SemanticClass.SCREEN && !box.hasReadableText) continue
            planarIds += box.id
            if (!config.enablePlanarHighlights) continue
            if (SpatialMath.pointToAabbDistance(frame.headPose.position, box) > config.maxRangeM) continue
            commands += DrawCommand.PlanarTargetHighlight(
                id = "planar_${box.id}",
                center = box.center,
                size = box.size,
                roi = pointingTarget?.takeIf { it.targetId == box.id }?.roi ?: box.imageRoi,
                color = colorFor(RiskLevel.WARN, config.preset),
                label = box.label,
            )
        }

        val footprints = mutableListOf<Pair<Hazard, GroundFootprint>>()
        for (hazard in hazards) {
            if (hazard.id in planarIds) continue
            if (hazard.risk == RiskLevel.UNKNOWN) continue
            if (hazard.distanceM > config.maxRangeM) continue
            val nearbyPerson = (liveLowVision || isolation && frame.registration != null) &&
                hazard.semantic == SemanticClass.HUMAN && hazard.distanceM <= 4.5f
            if (hazard.risk == RiskLevel.LOW && !config.showLowRiskContours && !nearbyPerson) continue
            // Broad surfaces such as a wall receive an unobtrusive range cue in the display.
            val view = frame.registration?.viewport
            if ((isolation || liveLowVision) && view != null && ImageSpace.isBroadSurface(hazard, view)) continue

            commands += DrawCommand.HighlightBox(
                id = "hazard_${hazard.id}",
                center = hazard.worldPosition,
                size = hazard.size,
                color = colorFor(hazard.risk, config.preset),
                wireframe = !isolation && !liveLowVision,
                risk = hazard.risk,
                label = hazard.label,
            )
            AttentionFootprint.plan(hazard)?.let { footprints += hazard to it }
        }
        // Only the nearest few: a footprint under every obstacle would mark nothing.
        for ((hazard, footprint) in footprints.sortedBy { it.first.distanceM }.take(MAX_FOOTPRINTS)) {
            commands += DrawCommand.GroundFootprint(
                id = "footprint_${hazard.id}",
                center = footprint.center,
                radiusM = footprint.radiusM,
                emphasis = footprint.emphasis,
                color = footprintColor(footprint.critical, config.preset),
                critical = footprint.critical,
                wake = footprint.wake,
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

    /** Footprints follow the shell rim: ivory, or coral when critical. Teal stays reserved for the corridor. */
    private fun footprintColor(critical: Boolean, preset: ContrastPreset): RgbaColor = when {
        preset == ContrastPreset.MONOCHROME_WHITE -> RgbaColor(1.0f, 0.99f, 0.97f, 0.9f)
        critical -> colorFor(RiskLevel.CRITICAL, preset)
        else -> RgbaColor(1.0f, 0.97f, 0.90f, 0.9f)
    }

    private fun colorFor(risk: RiskLevel, preset: ContrastPreset): RgbaColor = when (preset) {
        ContrastPreset.HIGH_CONTRAST_YELLOW -> when (risk) {
            // High-luminance Solclair Dawn palette: Rose-Coral, Sunlit Champagne-Gold, Celestial Sky-Mint
            RiskLevel.CRITICAL -> RgbaColor(1.0f, 0.62f, 0.66f, 0.96f)
            RiskLevel.WARN -> RgbaColor(1.0f, 0.89f, 0.60f, 0.94f)
            else -> RgbaColor(0.64f, 0.97f, 0.94f, 0.88f)
        }
        ContrastPreset.DANGER_RED_CYAN -> when (risk) {
            RiskLevel.CRITICAL -> RgbaColor(1.0f, 0.52f, 0.60f, 0.96f)
            RiskLevel.WARN -> RgbaColor(1.0f, 0.78f, 0.48f, 0.94f)
            else -> RgbaColor(0.56f, 0.95f, 1.0f, 0.88f)
        }
        ContrastPreset.MONOCHROME_WHITE -> when (risk) {
            RiskLevel.CRITICAL -> RgbaColor(1.0f, 0.99f, 0.97f, 0.98f)
            RiskLevel.WARN -> RgbaColor(0.96f, 0.96f, 0.94f, 0.94f)
            else -> RgbaColor(0.86f, 0.90f, 0.94f, 0.85f)
        }
    }
}
