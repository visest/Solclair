package com.blindassist.testing.fakes

import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.FrameAccessDomain
import com.blindassist.contracts.FrameRef
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Ray
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlin.concurrent.Volatile
import kotlin.math.sin

enum class SimulatedPointingMode(val labelZh: String) {
    OFF("关闭指向"),
    POINT_OBJECT("模拟指物：餐椅"),
    POINT_TEXT_OCR("模拟读字：标识牌"),
    TRIGGER_INSTANT_OCR("立即读字：药盒"),
}

enum class SimulatedImageQuality { NORMAL, GLARE, BLURRY }

/**
 * Deterministic simulated indoor room sensor source for Emulator & PC TDD development
 * when no physical PICO headset is available.
 *
 * Scene layout (Stage right-handed meters, user at origin facing -Z):
 * - Left-front Chair (-0.85, 0.45, -1.75)
 * - Right-front Table (+0.95, 0.40, -2.05) with a readable medicine label
 * - Front-left Safety Exit Signboard (-0.45, 1.45, -2.30) [readable text]
 * - Far-right Stairway Drop warning (+1.85, 0.50, -3.10)
 * - Optional approaching moving obstacle for testing CRITICAL preemption
 */
class SimulatedRoomSensorInput(
    private val frameIntervalMs: Long = 100L,
) : SensorInputPort {

    init {
        require(frameIntervalMs > 0) { "Frame interval must be positive" }
    }

    private val _capabilities = MutableStateFlow(
        PlatformCapabilities(
            platformName = "模拟器虚拟场景 (SimulatedRoom)",
            hasSpatialMesh = true,
            hasRawDepth = false,
            hasHandTracking = true,
            hasCameraReadback = true,
            hasSpatialAudio = true,
        ),
    )
    override val capabilities: StateFlow<PlatformCapabilities> = _capabilities.asStateFlow()

    @Volatile
    private var pointingMode: SimulatedPointingMode = SimulatedPointingMode.OFF

    @Volatile
    private var criticalApproachActive: Boolean = false

    @Volatile
    private var simulatedTrackingLost: Boolean = false

    @Volatile
    private var controllerMode = ControllerMode.NONE

    @Volatile
    private var imageQuality = SimulatedImageQuality.NORMAL

    fun getControllerMode() = controllerMode

    fun setControllerMode(mode: ControllerMode) {
        controllerMode = mode
    }

    fun cycleControllerMode() {
        controllerMode = when (controllerMode) {
            ControllerMode.NONE -> ControllerMode.DUAL
            ControllerMode.DUAL -> ControllerMode.SINGLE_RIGHT
            else -> ControllerMode.NONE
        }
    }

    fun setImageQuality(quality: SimulatedImageQuality) {
        imageQuality = quality
    }

    fun setPointingMode(mode: SimulatedPointingMode) {
        pointingMode = mode
    }

    fun getPointingMode(): SimulatedPointingMode = pointingMode

    fun setCriticalApproach(active: Boolean) {
        criticalApproachActive = active
    }

    fun isCriticalApproachActive(): Boolean = criticalApproachActive

    fun setTrackingLost(lost: Boolean) {
        simulatedTrackingLost = lost
    }

    override val frames: Flow<SensorFrame> = flow {
        var frameId = 0L
        var simTimeNs = 1_000_000_000L
        var approachZ = -2.6f

        while (true) {
            frameId += 1L
            simTimeNs += frameIntervalMs * 1_000_000L
            val stamp = Stamp(frameId = frameId, timeNs = simTimeNs, worldEpoch = 1L)

            if (criticalApproachActive) {
                approachZ = (approachZ + 0.09f).coerceAtMost(-0.78f)
            } else {
                approachZ = -2.6f
            }

            val swayX = (sin(frameId * 0.08) * 0.12).toFloat()

            val boxes = mutableListOf(
                MeshBoxSummary(
                    id = "sim_chair",
                    center = Vec3(-0.85f, 0.48f, -1.75f),
                    size = Vec3(0.55f, 0.90f, 0.55f),
                    semantic = SemanticClass.CHAIR,
                    label = "木质餐椅",
                    imageRoi = SyntheticSceneImageFactory.chairRoi,
                ),
                MeshBoxSummary(
                    id = "sim_table",
                    center = Vec3(0.95f, 0.42f, -2.05f),
                    size = Vec3(0.90f, 0.80f, 0.70f),
                    semantic = SemanticClass.TABLE,
                    label = "书桌",
                ),
                MeshBoxSummary(
                    id = "sim_sign_exit",
                    center = Vec3(-0.35f, 1.45f, -2.20f),
                    size = Vec3(0.58f, 0.34f, 0.08f),
                    semantic = SemanticClass.SCREEN,
                    label = "走廊标识牌",
                    hasReadableText = true,
                    isPlanarSurfaceTarget = true,
                    imageRoi = SyntheticSceneImageFactory.signRoi,
                ),
                MeshBoxSummary(
                    id = "sim_medicine_label",
                    center = Vec3(0.85f, 1.0f, -1.70f),
                    size = Vec3(0.30f, 0.20f, 0.01f),
                    semantic = SemanticClass.UNKNOWN,
                    label = "药盒标签",
                    hasReadableText = true,
                    isPlanarSurfaceTarget = true,
                    imageRoi = SyntheticSceneImageFactory.labelRoi,
                ),
                MeshBoxSummary(
                    id = "sim_stairs",
                    center = Vec3(1.65f, 0.45f, -3.10f),
                    size = Vec3(0.95f, 0.90f, 0.80f),
                    semantic = SemanticClass.STAIRWAY,
                    label = "向下楼梯口",
                ),
            )

            if (criticalApproachActive) {
                boxes += MeshBoxSummary(
                    id = "sim_moving_person",
                    center = Vec3(swayX, 0.95f, approachZ),
                    size = Vec3(0.48f, 1.70f, 0.38f),
                    semantic = SemanticClass.HUMAN,
                    label = "迎面行人",
                    isDynamic = true,
                )
            }

            val mode = pointingMode
            val controller = controllerMode
            val instant = mode == SimulatedPointingMode.TRIGGER_INSTANT_OCR
            val rayAndPinch: Pair<Ray?, Boolean> = when (mode) {
                SimulatedPointingMode.TRIGGER_INSTANT_OCR -> Ray(
                    origin = Vec3(0.15f, 1.25f, -0.25f),
                    direction = Vec3(0.70f, -0.25f, -1.45f),
                ) to false
                SimulatedPointingMode.OFF -> null to false
                SimulatedPointingMode.POINT_OBJECT -> Ray(
                    origin = Vec3(0.15f, 1.25f, -0.25f),
                    direction = Vec3(-1.0f, -0.77f, -1.50f),
                ) to false
                SimulatedPointingMode.POINT_TEXT_OCR -> Ray(
                    origin = Vec3(0.15f, 1.25f, -0.25f),
                    direction = Vec3(-0.50f, 0.20f, -1.95f),
                ) to true
            }

            val image = when (imageQuality) {
                SimulatedImageQuality.NORMAL -> SyntheticSceneImageFactory.createFrame(stamp)
                SimulatedImageQuality.GLARE -> SyntheticSceneImageFactory.createGlareFrame(stamp)
                SimulatedImageQuality.BLURRY -> SyntheticSceneImageFactory.createBlurryFrame(stamp)
            }
            val health = if (simulatedTrackingLost) TrackingHealth.LOST else TrackingHealth.TRACKING

            emit(
                SensorFrame(
                    stamp = stamp,
                    headPose = Pose(Vec3(0f, 1.60f, 0f)),
                    velocityHint = if (criticalApproachActive) Vec3(0f, 0f, -0.9f) else Vec3.ZERO,
                    meshSnapshot = MeshSnapshot(stamp = stamp, boxes = boxes),
                    pointingRay = rayAndPinch.first,
                    pinchActive = rayAndPinch.second,
                    imageRef = FrameRef(
                        id = "sim_frame_$frameId",
                        stamp = stamp,
                        width = image.width,
                        height = image.height,
                        accessDomain = FrameAccessDomain.READBACK_ALLOWED,
                    ),
                    health = health,
                    controllerMode = controller,
                    pointingSource = when {
                        mode == SimulatedPointingMode.OFF -> PointingSource.NONE
                        controller != ControllerMode.NONE -> PointingSource.CONTROLLER
                        instant -> PointingSource.TOUCH_RAY
                        else -> PointingSource.BARE_HAND
                    },
                    secondaryTriggerActive = instant,
                    capturedImage = image,
                ),
            )
            delay(frameIntervalMs)
        }
    }
}
