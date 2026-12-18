package com.blindassist.contracts

data class SensorFrame(
    val stamp: Stamp,
    val headPose: Pose,
    val velocityHint: Vec3? = null,
    val meshSnapshot: MeshSnapshot? = null,
    val depthFrame: DepthFrame? = null,
    val pointingRay: Ray? = null,
    val pinchActive: Boolean = false,
    val imageRef: FrameRef? = null,
    val health: TrackingHealth = TrackingHealth.TRACKING,
    val pointingSource: PointingSource = PointingSource.BARE_HAND,
    val controllerMode: ControllerMode = ControllerMode.NONE,
    val primaryTriggerActive: Boolean = false,
    val secondaryTriggerActive: Boolean = false,
    val voicePttButtonActive: Boolean = false,
    val capturedImage: CapturedImageFrame? = null,
    val registration: FrameRegistration? = null,
    val assistantHands: AssistantHands? = null,
)

/**
 * An untracked hand is unknown, never a release. Independent of the active pointing ray.
 * [leftLocalPos] and [rightLocalPos] are pinch positions in head-local meters (+X right, +Y up, -Z forward).
 */
data class AssistantHands(
    val left: Float? = null,
    val right: Float? = null,
    val leftLocalPos: Vec3? = null,
    val rightLocalPos: Vec3? = null,
) {
    constructor(left: Float?, right: Float?) : this(left, right, null, null)
}

data class TrackedObject(
    val trackId: String,
    val stamp: Stamp,
    val worldPosition: Vec3,
    val semantic: SemanticClass,
    val label: String,
    val confidence: Float,
)

data class Hazard(
    val id: String,
    val stamp: Stamp,
    val worldPosition: Vec3,
    val size: Vec3,
    val distanceM: Float,
    val azimuthDeg: Float,
    val ttcSec: Float?,
    val semantic: SemanticClass,
    val label: String?,
    val confidence: Float,
    val risk: RiskLevel,
    val imageRoi: Roi? = null,
    val contourPolygon: List<NormalizedPoint> = emptyList(),
    /** Smoothed horizontal world velocity of a tracked moving agent, m/s. Null when static or unknown. */
    val velocity: Vec3? = null,
    /** Speed at which the gap to the wearer is shrinking, m/s (>= 0). Null when unknown. */
    val closingSpeedMps: Float? = null,
)

data class PointingTarget(
    val requestId: Long,
    val stamp: Stamp,
    val targetId: String,
    val targetLabelHint: String?,
    val worldHitPoint: Vec3?,
    val roi: Roi,
    val dwellMs: Long,
    val isLocked: Boolean,
    val hasReadableTextHint: Boolean,
    val requestTextOcr: Boolean,
    val confidence: Float,
    val source: PointingSource = PointingSource.BARE_HAND,
    val imagePoint: NormalizedPoint? = null,
    val hasImageProjection: Boolean = true,
)

data class InferenceRequest(
    val requestId: Long,
    val stamp: Stamp,
    val task: RecognitionTask,
    val frameRef: FrameRef?,
    val roi: Roi?,
    val targetIdHint: String? = null,
    val targetLabelHint: String? = null,
    val deadlineMs: Long = 1500L,
    val privacy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
    val croppedImage: CapturedImageFrame? = null,
)

data class RecognitionResult(
    val requestId: Long,
    val stamp: Stamp,
    val task: RecognitionTask,
    val summaryText: String,
    val confidence: Float,
    val backendId: String,
    val isError: Boolean = false,
)

enum class ContrastPreset(val displayNameZh: String) {
    HIGH_CONTRAST_YELLOW("高对比黄"),
    DANGER_RED_CYAN("危险红/青"),
    MONOCHROME_WHITE("高亮纯白"),
}

data class EnhancementConfig(
    val enabled: Boolean = true,
    val maxRangeM: Float = 4.5f,
    val preset: ContrastPreset = ContrastPreset.HIGH_CONTRAST_YELLOW,
    val clinicalProfile: ClinicalColorProfile = ClinicalColorProfile.YELLOW_ON_BLACK,
    val lowVisionSubType: LowVisionSubType = LowVisionSubType.CONTRAST_GLARE,
    val biopticFilterMode: BiopticFilterMode = BiopticFilterMode.ADAPTIVE_BINARIZED,
    val biopticZoomFactor: Int = 4,
    val enableDepthStepEdges: Boolean = true,
    val showLowRiskContours: Boolean = true,
    val enableRealMeshWireframe: Boolean = true,
    val enablePlanarHighlights: Boolean = true,
    val enableMagnifierViewport: Boolean = true,
    val edgeThreshold: Int = 65,
    val enableLightPerceptionBlocks: Boolean = false,
    val viewerMode: DisplayViewerMode = DisplayViewerMode.TESTER_TRANSLUCENT,
    val backgroundDimAlpha: Float = 0.88f,
    val dimmingPreset: DimmingGlarePreset? = null,
    val antiGlareSoftDisplay: Boolean = false,
)

data class RgbaColor(
    val r: Float,
    val g: Float,
    val b: Float,
    val a: Float = 1f,
)

sealed interface DrawCommand {
    val id: String

    data class BackgroundDimmerDome(
        override val id: String = "background_dimmer_dome",
        val enabled: Boolean,
        val dimAlpha: Float,
    ) : DrawCommand

    data class MeshSurfacePolicy(
        override val id: String = "mesh_surface_policy",
        val enabled: Boolean,
        val filterFloorAndCeiling: Boolean = true,
        val maxRangeM: Float,
        val wireframeColor: RgbaColor,
    ) : DrawCommand

    data class PlanarTargetHighlight(
        override val id: String,
        val center: Vec3,
        val size: Vec3,
        val roi: Roi?,
        val color: RgbaColor,
        val label: String?,
    ) : DrawCommand

    data class HighlightBox(
        override val id: String,
        val center: Vec3,
        val size: Vec3,
        val color: RgbaColor,
        val wireframe: Boolean = true,
        val risk: RiskLevel = RiskLevel.LOW,
        val label: String? = null,
    ) : DrawCommand

    data class PointingReticle(
        override val id: String = "pointing_reticle",
        val position: Vec3,
        val radiusM: Float,
        val color: RgbaColor,
        val isLocked: Boolean,
    ) : DrawCommand

    /**
     * Floor footprint under an obstacle that needs attention (WARN/CRITICAL latch).
     * [emphasis] 0..1 follows closing speed; [wake] is the floor displacement of one second of travel.
     */
    data class GroundFootprint(
        override val id: String,
        val center: Vec3,
        val radiusM: Float,
        val emphasis: Float,
        val color: RgbaColor,
        val critical: Boolean,
        val wake: Vec3? = null,
    ) : DrawCommand
}

enum class FeedbackPriority(val level: Int) {
    LOW(1),
    NORMAL(2),
    HIGH(3),
    CRITICAL(4),
}

sealed interface FeedbackEvent {
    val id: String
    val priority: FeedbackPriority
    val stamp: Stamp

    data class HapticPulse(
        override val id: String,
        override val priority: FeedbackPriority,
        override val stamp: Stamp,
        val target: HapticTarget,
        val level: Int,
        val frequencyHz: Int,
        val durationMs: Int,
        val patternLabel: String,
        val cooldownKey: String? = null,
    ) : FeedbackEvent {
        init {
            require(level in 0..255)
            require(frequencyHz in 40..500)
            require(durationMs in 0..1000)
        }
    }

    data class SpatialBeep(
        override val id: String,
        override val priority: FeedbackPriority,
        override val stamp: Stamp,
        val worldPosition: Vec3,
        val distanceM: Float,
        val risk: RiskLevel,
        val pitchHz: Int = defaultPitchForDistance(distanceM, risk),
        val durationMs: Int = if (distanceM < 0.80f) 150 else 105,
        val doublePulse: Boolean = distanceM < 0.80f,
        val gain: Float = 1.0f,
    ) : FeedbackEvent {
        init {
            require(pitchHz in 220..1200) { "pitchHz out of safe 220..1200 Hz band: $pitchHz" }
            require(durationMs in 30..600) { "durationMs out of 30..600 ms: $durationMs" }
            require(gain in 0f..1f) { "gain out of 0..1: $gain" }
        }

        companion object {
            fun defaultPitchForDistance(distanceM: Float, risk: RiskLevel): Int = when {
                distanceM < 0.80f -> 1046 // C6
                distanceM < 1.40f || risk == RiskLevel.CRITICAL -> 784 // G5
                distanceM < 2.20f -> 587 // D5
                else -> 440 // A4
            }

            fun pitchTierLabelZh(pitchHz: Int): String = when {
                pitchHz >= 980 -> "急促高音"
                pitchHz >= 720 -> "高音档"
                pitchHz >= 530 -> "中音档"
                else -> "低音档"
            }
        }
    }

    data class VoiceAnnouncement(
        override val id: String,
        override val priority: FeedbackPriority,
        override val stamp: Stamp,
        val text: String,
        val requestId: Long? = null,
        val cooldownKey: String? = null,
        val speechRatePercent: Int = SpeechRate.NORMAL,
    ) : FeedbackEvent
}

enum class ManeuverType(val arrowSymbol: String, val labelZh: String) {
    STRAIGHT("↑", "直行"),
    SLIGHT_LEFT("↖", "左前方行驶"),
    TURN_LEFT("←", "左转"),
    SLIGHT_RIGHT("↗", "右前方行驶"),
    TURN_RIGHT("→", "右转"),
    U_TURN("↶", "掉头"),
    CROSSWALK("≡", "人行横道"),
    ARRIVED("✓", "到达终点"),
}

enum class NavigationConnectionState(val labelZh: String) {
    DISCONNECTED("未连接手机导航"),
    COMPANION_READY("手机伴侣已连接"),
    AMAP_ROUTING("高德步行导航中"),
    SIMULATED_ROUTING("模拟步行路线中"),
    GPS_WEAK_PAUSED("信号弱，暂停"),
}

data class NavigationTelemetry(
    val state: NavigationConnectionState = NavigationConnectionState.DISCONNECTED,
    val destinationName: String? = null,
    val roadName: String? = null,
    val maneuver: ManeuverType = ManeuverType.STRAIGHT,
    val distanceToManeuverM: Int = 0,
    val remainingTotalM: Int = 0,
    val gpsAccuracyM: Float? = null,
    val companionUrl: String? = null,
    val instructionText: String? = null,
)

data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
)

data class LocationFix(
    val point: GeoPoint,
    val accuracyM: Float,
    val bearingDeg: Float?,
    val timestampMs: Long,
)

data class RouteInstruction(
    val id: String,
    val text: String,
    val distanceToManeuverM: Float,
    val isReliable: Boolean,
)
