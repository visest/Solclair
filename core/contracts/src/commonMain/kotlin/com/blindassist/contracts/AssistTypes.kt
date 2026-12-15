package com.blindassist.contracts

enum class DisplayViewerMode(val displayNameZh: String) {
    TESTER_TRANSLUCENT("测试者半透明副屏"),
    LOW_VISION_CONTOUR("弱视无干扰轮廓态"),
    SEVERE_DARK_ISOLATION("重度弱视压暗高亮态"),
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
    TRAFFIC_LIGHT_RED("红灯信号", "前方红灯，请停步等待", isTrafficSignal = true),
    TRAFFIC_LIGHT_GREEN("绿灯信号", "绿灯亮，确认左右安全后通行", isTrafficSignal = true),
    TRAFFIC_LIGHT_YELLOW("黄灯信号", "黄灯闪烁，请勿抢行", isTrafficSignal = true),
    ZEBRA_CROSSING("斑马线人行横道", "前方斑马线人行横道"),
    SIGN_EMERGENCY_EXIT("安全出口标识", "前方安全出口标识"),
    SIGN_ACCESSIBLE("无障碍通道标识", "无障碍设施通道"),
    SIGN_NO_ENTRY("禁止通行标识", "前方禁止通行标识"),
    SIGN_CAUTION_HAZARD("施工或注意安全警示", "前方施工注意安全警示"),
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
        val distText = "${((d * 10f).toInt()) / 10f}米"
        return when (category) {
            VisualSignCategory.TRAFFIC_LIGHT_RED -> "前方${distText}红灯，请停步等待"
            VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "前方${distText}绿灯亮，确认左右安全后通行"
            VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "前方${distText}黄灯闪烁，请勿抢行"
            VisualSignCategory.ZEBRA_CROSSING -> "前方${distText}斑马线人行横道"
            VisualSignCategory.SIGN_EMERGENCY_EXIT -> "前方${distText}安全出口标识"
            VisualSignCategory.SIGN_ACCESSIBLE -> "前方${distText}无障碍设施通道"
            VisualSignCategory.SIGN_NO_ENTRY -> "前方${distText}禁止通行标识"
            VisualSignCategory.SIGN_CAUTION_HAZARD -> "前方${distText}施工注意安全警示"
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
