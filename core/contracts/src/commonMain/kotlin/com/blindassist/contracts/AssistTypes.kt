package com.blindassist.contracts

import kotlin.math.roundToInt

fun formatTerseDistanceZh(distanceM: Float): String = when {
    !distanceM.isFinite() || distanceM < 0.75f -> "半米"
    distanceM < 1.50f -> "1米"
    else -> "${distanceM.roundToInt()}米"
}

enum class DisplayViewerMode(val displayNameZh: String) {
    TESTER_TRANSLUCENT("健全实景液态玻璃"),
    LOW_VISION_CONTOUR("弱视高明度云廓"),
    SEVERE_DARK_ISOLATION("重度防眩高光隔离"),
}

/**
 * Four primary user-experience modes on the Scheme 1 Apple Liquid Glass dock:
 * - [SIGHTED]: Clean corner-bracket selection frames + translucent walkable safe zone + curb elevation markers.
 * - [LOW_VISION]: ~75% darkened surroundings + regular rounded geometric blocks filled with luminous cloud-foam texture.
 * - [SEVERE_DARK]: 88%–95% maximum dark isolation dome + high-luminance cloud-foam blocks & optional 3 Hz peripheral wings.
 * - [TOTALLY_BLIND]: Eyes-free 440–1046 Hz harmonic spatial sonar + dual-controller haptics + full voice control.
 */
enum class AssistUserTier(
    val labelZh: String,
    val subtitleZh: String,
) {
    SIGHTED("健全视界", "精准选框 · 安全走廊"),
    LOW_VISION("弱视泡沫", "压暗衬底 · 云雾几何体"),
    SEVERE_DARK("重度压黑", "88%极暗隔离 · 泡沫高光"),
    TOTALLY_BLIND("全盲听触", "音阶声呐 · 全语音盲操"),
}

enum class AcousticProfile(val displayNameZh: String) {
    QUIET_EDGE_ONLY("安静防扰(仅变化与高危)"),
    STANDARD("标准引导"),
    HAPTIC_ONLY("静音仅震动"),
}

enum class VisualSignCategory(
    val displayNameZh: String,
    val defaultAnnouncementZh: String,
    val isTrafficSignal: Boolean = false,
) {
    TRAFFIC_LIGHT_RED("红灯信号", "红灯停", isTrafficSignal = true),
    TRAFFIC_LIGHT_GREEN("绿灯信号", "绿灯", isTrafficSignal = true),
    TRAFFIC_LIGHT_YELLOW("黄灯信号", "黄灯等", isTrafficSignal = true),
    ZEBRA_CROSSING("斑马线人行横道", "斑马线"),
    SIGN_EMERGENCY_EXIT("安全出口标识", "安全出口"),
    SIGN_ACCESSIBLE("无障碍通道标识", "无障碍通道"),
    SIGN_NO_ENTRY("禁止通行标识", "禁行"),
    SIGN_CAUTION_HAZARD("施工或注意安全警示", "小心施工"),
}

data class Salient2DDetection(
    val category: VisualSignCategory,
    val roi: Roi,
    val confidence: Float,
    val stamp: Stamp,
    /** Optional metric distance in meters measured from [DepthFrame] or calibrated ground-plane geometry. */
    val estimatedDistanceM: Float? = null,
) {
    fun formatAnnouncementZh(): String {
        val d = estimatedDistanceM?.takeIf { it.isFinite() && it in 0.4f..18.0f }
            ?: return category.defaultAnnouncementZh
        val distText = formatTerseDistanceZh(d)
        return when (category) {
            VisualSignCategory.TRAFFIC_LIGHT_RED -> "红灯停，$distText"
            VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "绿灯，$distText"
            VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "黄灯，$distText"
            VisualSignCategory.ZEBRA_CROSSING -> "斑马线，$distText"
            VisualSignCategory.SIGN_EMERGENCY_EXIT -> "安全出口，$distText"
            VisualSignCategory.SIGN_ACCESSIBLE -> "无障碍，$distText"
            VisualSignCategory.SIGN_NO_ENTRY -> "禁行，$distText"
            VisualSignCategory.SIGN_CAUTION_HAZARD -> "施工，$distText"
        }
    }
}

enum class PointingSource(val displayNameZh: String) {
    NONE("无"), BARE_HAND("裸手追踪"), CONTROLLER("手柄射线"), TOUCH_RAY("屏幕点选"),
}

enum class ControllerMode(val displayNameZh: String) {
    NONE("无手柄"), SINGLE_LEFT("左手单柄(右持杖)"), SINGLE_RIGHT("右手单柄(左持杖)"), DUAL("双手柄"),
}

enum class HapticTarget { LEFT, RIGHT, BOTH }

data class HapticTelemetry(
    val leftLevel: Int = 0,
    val rightLevel: Int = 0,
    val frequencyHz: Int = 0,
    val durationMs: Int = 0,
    val patternLabel: String = "静止",
)

data class LightPerceptionCell(
    val col: Int,
    val row: Int,
    val luminance: Float,
    val pulseSlow3Hz: Boolean,
    val risk: RiskLevel,
) {
    init {
        require(col in 0..4) { "col out of 0..4: $col" }
        require(row in 0..2) { "row out of 0..2: $row" }
        require(luminance in 0f..1f) { "luminance out of 0..1: $luminance" }
    }
}

/**
 * Five columns from far left to far right (nominally -75° to +75°) and three rows
 * (0 = overhead, 1 = torso/walkway, 2 = ground/drop-off), in row-major order.
 * Shared by on-screen blocks and external BLE/serial LED array glasses.
 * CRITICAL cells request slow 2–4 Hz pulsing (`pulseSlow3Hz = true`). Never strobe at 10–25 Hz.
 */
data class LightPerceptionGrid(
    val cols: Int = 5,
    val rows: Int = 3,
    val stamp: Stamp,
    val cells: List<LightPerceptionCell>,
) {
    fun cellAt(col: Int, row: Int): LightPerceptionCell? =
        cells.firstOrNull { it.col == col && it.row == row }
}

enum class RecognitionMode(val displayNameZh: String) {
    OFFLINE_ONLY("仅离线识别"), HYBRID_CLOUD("离线+在线增强"),
}

/** Tightly packed RGBA, top row first. Producers must leave the buffer unchanged after publication. */
data class CapturedImageFrame(
    val stamp: Stamp,
    val width: Int,
    val height: Int,
    val rgbaBytes: ByteArray,
) {
    // A frame can appear in diagnostic logs through SensorFrame or InferenceRequest.
    override fun toString() = "CapturedImageFrame(stamp=$stamp, width=$width, height=$height)"

    init {
        require(width > 0 && height > 0 && width.toLong() * height * 4L == rgbaBytes.size.toLong()) {
            "Expected a positive image size and four bytes per pixel"
        }
    }
}

data class ImageQualityReport(
    val meanLuminance: Float,
    val glareRatio: Float,
    val sharpnessScore: Float,
    val isUsable: Boolean,
    val issueMessageZh: String? = null,
)

/**
 * Real-time laser rangefinder & optional two-point horizontal passage-width ruler
 * for the Sighted Tester mode (`DisplayViewerMode.TESTER_TRANSLUCENT`).
 */
data class RangefinderReading(
    val enabled: Boolean = true,
    val aimU: Float = 0.5f,
    val aimV: Float = 0.5f,
    val slantDistanceM: Float? = null,
    val horizontalClearanceM: Float? = null,
    val hitPointWorld: Vec3? = null,
    val targetLabel: String? = null,
    val anchorA: Vec3? = null,
    val anchorB: Vec3? = null,
    val measuredSpanM: Float? = null,
    val isSpanPassable: Boolean? = null,
) {
    val hasValidEcho: Boolean
        get() = slantDistanceM != null && slantDistanceM.isFinite()
}

/**
 * Perspective ground-plane safe walkable corridor polygon in normalized `[0, 1]` viewport coordinates.
 */
data class WalkableGroundOverlay(
    val polygon: List<NormalizedPoint> = emptyList(),
    val safeClearanceM: Float = 0f,
    val isStopBeforeRedOrDrop: Boolean = false,
) {
    val isVisible: Boolean
        get() = polygon.size >= 4 && safeClearanceM >= 0.55f
}

/**
 * Ground elevation-difference warning band (curb drop-off, step, or stairway edge) in normalized `[0, 1]` viewport coordinates.
 */
data class ElevationHazardMarker(
    val id: String,
    val leftPoint: NormalizedPoint,
    val rightPoint: NormalizedPoint,
    val distanceM: Float,
    val heightDeltaCm: Int,
    val isDropOff: Boolean = true,
    val labelZh: String,
)

enum class VoiceListeningState(val labelZh: String) {
    WAKE_ARMED("系统语音就绪"),
    COMMAND_WINDOW("请直接说指令..."),
    PTT_ACTIVE("正在聆听..."),
    EXECUTED("语音指令已执行"),
    UNAVAILABLE("语音待授权"),
}

/**
 * Three discrete obstacle alert range presets for eyes-free sensitivity adjustment:
 * - [INDOOR_COMPACT]: Tight indoor rooms/corridors (1.30 m warn / 0.70 m critical).
 * - [STANDARD]: Balanced everyday walking range (2.00 m warn / 0.90 m critical, ~2–3 steps).
 * - [OUTDOOR_EARLY]: Open walkways or brisk pace (2.80 m warn / 1.15 m critical).
 */
enum class ObstacleSensitivityTier(
    val labelZh: String,
    val shortTagZh: String,
    val warnDistanceM: Float,
    val criticalDistanceM: Float,
    val maxDetectionRangeM: Float,
) {
    INDOOR_COMPACT("室内紧凑 1.3米", "紧凑1.3m", warnDistanceM = 1.30f, criticalDistanceM = 0.70f, maxDetectionRangeM = 3.60f),
    STANDARD("标准距离 2.0米", "标准2.0m", warnDistanceM = 2.00f, criticalDistanceM = 0.90f, maxDetectionRangeM = 4.50f),
    OUTDOOR_EARLY("开阔早报 2.8米", "早报2.8m", warnDistanceM = 2.80f, criticalDistanceM = 1.15f, maxDetectionRangeM = 5.40f),
}

/**
 * Five clinical background-dimming & photophobia glare-control presets (`0.70..0.95` + soft display).
 */
enum class DimmingGlarePreset(
    val labelZh: String,
    val shortTagZh: String,
    val dimAlpha: Float,
    val antiGlareSoftDisplay: Boolean = false,
) {
    LIGHT_70("轻压暗 70%", "70%压暗", dimAlpha = 0.70f),
    STANDARD_78("标准压暗 78%", "78%压暗", dimAlpha = 0.78f),
    DEEP_88("深压暗 88%", "88%压暗", dimAlpha = 0.88f),
    EXTREME_95("极暗隔离 95%", "95%极暗", dimAlpha = 0.95f),
    ANTI_GLARE_SOFT("防眩柔光", "防眩柔光", dimAlpha = 0.80f, antiGlareSoftDisplay = true),
}

enum class HandMenuActionKind {
    TOGGLE,
    STEP_ITEM,
    STEP_VALUE,
    CONFIRM,
}

data class HandMenuAction(
    val kind: HandMenuActionKind,
    val delta: Int = 0,
)

enum class VoiceTriggerSource {
    WAKE_WORD,
    CONTROLLER_PTT,
    SCREEN_PTT,
    HAND_PINCH,
}

/** Percent of the installed speech engine's normal voice. Sonar and haptics have their own clocks. */
object SpeechRate {
    const val NORMAL = 100
    const val STEP = 10
    const val MIN = 50
    const val MAX = 200
    fun bounded(percent: Int): Int = percent.coerceIn(MIN, MAX)
}

data class VoiceUtteranceEvent(
    val transcript: String,
    val source: VoiceTriggerSource,
    val isFinal: Boolean = true,
    val timestampMs: Long = 0L,
)

data class VoiceControlTelemetry(
    val enabled: Boolean = true,
    val state: VoiceListeningState = VoiceListeningState.WAKE_ARMED,
    val wakeWordHintZh: String = "系统语音",
    val lastTranscript: String? = null,
    val lastActionSummaryZh: String? = null,
)

/**
 * Five clinically validated High-Contrast Color Profiles for Low-Vision & Photophobia users.
 *
 * Strictly enforces Köllner's Rule & psychophysical redundancy:
 * - Encodes ONLY 2 risk tiers (steady `WARN` physical structure vs 3 Hz double-bordered `CRITICAL` danger),
 *   never multi-color object category legends.
 * - Forbids low-luminance dark blue/purple foreground lines on dark backgrounds.
 */
enum class ClinicalColorProfile(
    val labelZh: String,
    val shortTagZh: String,
    val isLightBackdrop: Boolean = false,
) {
    /** Clinical default: L+M cone peak luminance (#FFFF00), zero short-wave blue cataract scatter. */
    YELLOW_ON_BLACK("黑底纯黄", "黑底黄"),

    /** Pure luminance contrast for achromatopsia, severe rod-only vision, or combined R-G + B-Y CVD. */
    WHITE_ON_BLACK("黑底纯白", "黑底白"),

    /** 555 nm scotopic/mesopic sensitivity peak (#39FF14), paired with pure yellow/white CRITICAL. */
    NEON_GREEN_ON_BLACK("黑底荧光绿", "黑底绿"),

    /** Inverted light backdrop (#F4F4EE) + pure black (#050505) for dark-background pupil-dilation glare users. */
    BLACK_ON_WHITE("白底纯黑", "白底黑", isLightBackdrop = true),

    /** Deep navy backdrop (#06142E) + pure yellow (#FFFF00) foreground (never dark-blue foreground!). */
    YELLOW_ON_NAVY("深蓝底纯黄", "蓝底黄"),
    ;

    val backdropRgba: RgbaColor
        get() = when (this) {
            YELLOW_ON_BLACK, WHITE_ON_BLACK, NEON_GREEN_ON_BLACK -> RgbaColor(0.02f, 0.03f, 0.05f, 1f)
            BLACK_ON_WHITE -> RgbaColor(0.95f, 0.95f, 0.92f, 1f)
            YELLOW_ON_NAVY -> RgbaColor(0.024f, 0.078f, 0.18f, 1f)
        }

    val warnRgba: RgbaColor
        get() = when (this) {
            YELLOW_ON_BLACK, YELLOW_ON_NAVY -> RgbaColor(1.0f, 1.0f, 0.0f, 1f) // #FFFF00
            WHITE_ON_BLACK -> RgbaColor(0.92f, 0.94f, 0.96f, 1f)
            NEON_GREEN_ON_BLACK -> RgbaColor(0.22f, 1.0f, 0.08f, 1f) // #39FF14
            BLACK_ON_WHITE -> RgbaColor(0.03f, 0.03f, 0.04f, 1f) // #08080A
        }

    val criticalPrimaryRgba: RgbaColor
        get() = when (this) {
            YELLOW_ON_BLACK, YELLOW_ON_NAVY -> RgbaColor(1.0f, 0.23f, 0.10f, 1f) // #FF3B1A high-sat orange-red
            WHITE_ON_BLACK -> RgbaColor(1.0f, 1.0f, 1.0f, 1f) // max luminance white + double border + 3Hz
            NEON_GREEN_ON_BLACK -> RgbaColor(1.0f, 1.0f, 0.0f, 1f) // #FFFF00 avoids R-G equiluminant confusion
            BLACK_ON_WHITE -> RgbaColor(0.76f, 0.0f, 0.0f, 1f) // deep high-contrast crimson on white
        }

    val criticalSecondaryRimRgba: RgbaColor
        get() = when (this) {
            BLACK_ON_WHITE -> RgbaColor(0.02f, 0.02f, 0.02f, 1f)
            else -> RgbaColor(1.0f, 1.0f, 1.0f, 1f)
        }

    val biopticTextFgRgba: RgbaColor
        get() = when (this) {
            YELLOW_ON_BLACK, YELLOW_ON_NAVY -> RgbaColor(1.0f, 1.0f, 0.0f, 1f)
            WHITE_ON_BLACK -> RgbaColor(1.0f, 1.0f, 1.0f, 1f)
            NEON_GREEN_ON_BLACK -> RgbaColor(0.22f, 1.0f, 0.08f, 1f)
            BLACK_ON_WHITE -> RgbaColor(0.02f, 0.02f, 0.02f, 1f)
        }

    val biopticTextBgRgba: RgbaColor
        get() = when (this) {
            YELLOW_ON_BLACK, WHITE_ON_BLACK, NEON_GREEN_ON_BLACK -> RgbaColor(0.0f, 0.0f, 0.0f, 1f)
            BLACK_ON_WHITE -> RgbaColor(0.97f, 0.97f, 0.95f, 1f)
            YELLOW_ON_NAVY -> RgbaColor(0.02f, 0.07f, 0.17f, 1f)
        }
}

/**
 * Three distinct clinical low-vision pathology sub-types requiring fundamentally different spatial mappings:
 * - [CONTRAST_GLARE]: Cataract / DR — anti-glare dimming, depth-discontinuity 3D outlines, binarized Bioptic reader.
 * - [CENTRAL_SCOTOMA_AMD]: Age-related Macular Degeneration — shifts Bioptic magnifier & primary callout off-center
 *   (PRL eccentric locus) onto healthy para-central retina.
 * - [TUNNEL_VISION_MINIFY]: Glaucoma / Retinitis Pigmentosa — disables zoom and compresses wide-angle 90° scene +
 *   peripheral -60°..+60° hazard cues into a 0.42x central keyhole HUD inside surviving central vision.
 */
enum class LowVisionSubType(
    val labelZh: String,
    val shortTagZh: String,
) {
    CONTRAST_GLARE("对比下降/白内障", "强轮廓去眩"),
    CENTRAL_SCOTOMA_AMD("黄斑中心缺损(AMD)", "偏心注视PRL"),
    TUNNEL_VISION_MINIFY("管状视野(青光眼)", "中心广角微缩"),
}

enum class BiopticFilterMode(val labelZh: String) {
    ADAPTIVE_BINARIZED("二值化反色字"),
    SOBEL_EDGE("Sobel边缘"),
    HIGH_CONTRAST_COLOR("高对比原色"),
}

/**
 * On-device semantic target search filter ("找出口 / 找楼梯 / 找红绿灯 / 找斑马线 / 找行人"):
 * suppresses unrelated scene clutter and highlights only matching targets with azimuth + distance guidance.
 */
enum class TargetSearchCategory(
    val labelZh: String,
) {
    EXIT_OR_DOOR("出口或门"),
    STAIRS_OR_STEP("楼梯与台阶"),
    TRAFFIC_SIGNAL("红绿灯"),
    CROSSWALK("斑马线"),
    PEDESTRIAN("行人"),
    CAUTION_OBSTACLE("路障与施工"),
    SEAT_OR_TABLE("桌椅设施"),
    ;

    fun matchesHazard(semantic: SemanticClass, label: String?): Boolean {
        val lbl = label.orEmpty()
        return when (this) {
            EXIT_OR_DOOR -> semantic == SemanticClass.DOOR || lbl.contains("门") || lbl.contains("出口")
            STAIRS_OR_STEP -> semantic == SemanticClass.STAIRWAY || lbl.contains("台阶") || lbl.contains("楼梯")
            TRAFFIC_SIGNAL -> lbl.contains("灯")
            CROSSWALK -> lbl.contains("斑马线")
            PEDESTRIAN -> semantic == SemanticClass.HUMAN || lbl.contains("人")
            CAUTION_OBSTACLE -> semantic == SemanticClass.OBSTACLE_GENERIC || semantic == SemanticClass.COLUMN ||
                lbl.contains("路障") || lbl.contains("施工") || lbl.contains("障碍")
            SEAT_OR_TABLE -> semantic == SemanticClass.CHAIR || semantic == SemanticClass.SOFA ||
                semantic == SemanticClass.TABLE || lbl.contains("椅") || lbl.contains("桌")
        }
    }

    fun matchesSign(category: VisualSignCategory): Boolean = when (this) {
        EXIT_OR_DOOR -> category == VisualSignCategory.SIGN_EMERGENCY_EXIT
        STAIRS_OR_STEP -> false
        TRAFFIC_SIGNAL -> category.isTrafficSignal
        CROSSWALK -> category == VisualSignCategory.ZEBRA_CROSSING
        PEDESTRIAN -> false
        CAUTION_OBSTACLE -> category == VisualSignCategory.SIGN_CAUTION_HAZARD || category == VisualSignCategory.SIGN_NO_ENTRY
        SEAT_OR_TABLE -> false
    }

    fun matchesElevationMarker(): Boolean = this == STAIRS_OR_STEP
}

/**
 * Sighted-Developer Clinical Vision-Impairment Simulation Layer (OFF by default).
 * Allows sighted engineers and reviewers inside the headset/iPad to experience macular scotoma,
 * tunnel vision, cataract haze + blue-light loss, and total achromatopsia while testing enhancements.
 */
enum class VisionImpairmentSimMode(
    val labelZh: String,
    val shortTagZh: String,
) {
    OFF("正常裸眼", "仿真:关"),
    MACULAR_SCOTOMA_AMD("仿真:黄斑变性中心盲斑", "仿真:黄斑盲"),
    TUNNEL_GLAUCOMA("仿真:青光眼管状视野", "仿真:管状视"),
    CATARACT_HAZE_BLUE_LOSS("仿真:白内障雾化吸蓝", "仿真:白内障"),
    ACHROMATOPSIA_GRAY("仿真:全色盲纯灰阶畏光", "仿真:全色盲"),
}

/**
 * 3D depth-discontinuity physical structure edge segment in normalized `[0, 1]` viewport coordinates.
 * Computed purely from depth-jump & second-order disparity kinks so flat floor patterns/shadows produce zero noise.
 */
data class DepthEdgeSegment(
    val start: NormalizedPoint,
    val end: NormalizedPoint,
    val distanceM: Float,
    val risk: RiskLevel,
    val isOverheadOrDrop: Boolean = false,
)
