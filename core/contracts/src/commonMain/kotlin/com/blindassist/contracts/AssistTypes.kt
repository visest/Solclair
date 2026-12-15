package com.blindassist.contracts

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
