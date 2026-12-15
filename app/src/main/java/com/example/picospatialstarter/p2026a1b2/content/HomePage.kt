package com.example.picospatialstarter.p2026a1b2.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.blindassist.adapter.ai.AmapCompanionNavigationGateway
import com.blindassist.adapter.ai.AndroidRenderedSimSensorInput
import com.blindassist.adapter.ai.CloudVlmConfig
import com.blindassist.adapter.ai.ImageFrameBitmapConverter
import com.blindassist.adapter.ai.MlKitOffline2DObjectBackend
import com.blindassist.adapter.ai.MlKitOfflineChineseOcrBackend
import com.blindassist.adapter.ai.OfflineSceneObjectBackend
import com.blindassist.adapter.ai.OpenAiCompatibleCloudVlmBackend
import com.blindassist.adapter.ai.RenderedVideoScene
import com.blindassist.adapter.ai.RenderedVideoSceneSensorInput
import com.blindassist.adapter.pico.AndroidAudioFeedbackAdapter
import com.blindassist.adapter.pico.PeripheralLedArrayTelemetryAdapter
import com.blindassist.adapter.pico.PicoEnhancementRenderer
import com.blindassist.adapter.pico.PicoSensingAdapter
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RangefinderReading
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.obstacle.DefaultObstaclePerceptionEngine
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.feature.recognition.DefaultRecognitionRouter
import com.blindassist.feature.recognition.Visual2DSignRecognitionBackend
import com.blindassist.geometry.SpatialMath
import com.blindassist.orchestrator.AssistUiState
import com.blindassist.orchestrator.BlindAssistOrchestrator
import com.blindassist.testing.fakes.SimulatedImageQuality
import com.blindassist.testing.fakes.SimulatedPointingMode
import com.blindassist.testing.fakes.SimulatedRoomSensorInput
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private enum class PicoInputSourceMode(val labelZh: String) {
    SIMULATED_ROOM("虚拟室内"),
    VIDEO_3D_SCENE("3D渲染视频"),
    PICO_HARDWARE("PICO实机"),
}

private enum class TesterDrawerTab(val labelZh: String) {
    VISION("画面核对"),
    AMAP("高德导航"),
    DEBUG("场景与调试"),
}

/**
 * Full Space Mixed-Reality Stage entry for the Blind & Multi-Tier Low-Vision Assist System.
 *
 * Implements the approved Scheme 2 Translucent Passthrough-First 3-State Spatial UI:
 * 1. [DisplayViewerMode.TESTER_TRANSLUCENT]: Semi-transparent bottom AR-HUD strip + detachable right
 *    translucent testing sub-panel (true-color RGB + 2D sign/ROI overlay vs Sobel edge magnifier,
 *    Scheme A AMap LAN companion pairing & route replay, 3D rendered `.mp4` video scene switcher).
 * 2. [DisplayViewerMode.LOW_VISION_CONTOUR]: Automatically collapses all side testing panels, leaving
 *    an unobstructed 90%+ field where 3D obstacle contours and floating target callout cards dominate.
 * 3. [DisplayViewerMode.SEVERE_DARK_ISOLATION]: Collapses all side panels and activates the 88%
 *    [PicoEnhancementRenderer] dark-isolation dome so background glare is suppressed while foreground
 *    solid self-luminous obstacle volumes and high-contrast target badges shine cleanly.
 */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val handControllerHaptic = LocalHandControllerHaptic.current
    val launchPreset = remember(context) {
        context.findActivity()?.intent?.getStringExtra("blind_assist_preset").orEmpty()
    }

    val initialSourceMode = when (launchPreset) {
        "sim_room", "ocr_led" -> PicoInputSourceMode.SIMULATED_ROOM
        "pico_hw" -> PicoInputSourceMode.PICO_HARDWARE
        else -> PicoInputSourceMode.VIDEO_3D_SCENE
    }
    val initialVideoScene = when (launchPreset) {
        "video_signal" -> RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL
        "video_workzone" -> RenderedVideoScene.SCENE2_WORKZONE_NO_ENTRY
        "video_signs_ocr", "low_vision" -> RenderedVideoScene.SCENE3_INDOOR_SIGNS
        "video_2d_objects" -> RenderedVideoScene.SCENE4_REAL_2D_OBJECTS
        "video_distractors" -> RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS
        "video_crowd", "video_crowd_dark" -> RenderedVideoScene.SCENE6_DYNAMIC_CROWD
        "blender_crowd", "blender_crowd_dark", "ultra_light_wings" -> RenderedVideoScene.SCENE8_BLENDER_CROWD
        else -> RenderedVideoScene.SCENE7_BLENDER_STREET
    }
    val initialViewerMode = when (launchPreset) {
        "low_vision", "low_vision_minimal" -> DisplayViewerMode.LOW_VISION_CONTOUR
        "dark_isolation", "video_crowd_dark", "blender_crowd_dark", "ultra_light_wings" -> DisplayViewerMode.SEVERE_DARK_ISOLATION
        else -> DisplayViewerMode.TESTER_TRANSLUCENT
    }

    var sourceMode by remember { mutableStateOf(initialSourceMode) }
    var activeVideoScene by remember { mutableStateOf(initialVideoScene) }
    var videoAutoPoint by remember {
        mutableStateOf(
            launchPreset == "video_signs_ocr" ||
                launchPreset == "video_2d_objects" ||
                launchPreset == "low_vision",
        )
    }
    // Right debugging sub-panel is 100% collapsed by default (0% right-side blind spot occlusion)
    var drawerExpanded by remember {
        mutableStateOf(launchPreset == "tester_amap" || launchPreset == "tester_drawer_open")
    }
    var activeTab by remember {
        mutableStateOf(
            if (launchPreset == "tester_amap") TesterDrawerTab.AMAP else TesterDrawerTab.VISION,
        )
    }
    var showColorAnnotatedPreview by remember { mutableStateOf(true) }

    var simPointingMode by remember {
        mutableStateOf(
            if (launchPreset == "ocr_led" || launchPreset == "low_vision") {
                SimulatedPointingMode.POINT_TEXT_OCR
            } else {
                SimulatedPointingMode.OFF
            },
        )
    }
    var simControllerMode by remember { mutableStateOf(ControllerMode.DUAL) }
    var simApproachActive by remember { mutableStateOf(false) }
    var simImageQuality by remember { mutableStateOf(SimulatedImageQuality.NORMAL) }

    val simulatedInput = remember {
        SimulatedRoomSensorInput().apply {
            setControllerMode(ControllerMode.DUAL)
            setPointingMode(simPointingMode)
            setCriticalApproach(simApproachActive)
        }
    }
    val renderedSimInput = remember {
        AndroidRenderedSimSensorInput(simulatedInput) {
            simImageQuality == SimulatedImageQuality.NORMAL
        }
    }
    val videoSceneInput = remember {
        RenderedVideoSceneSensorInput(
            context = context.applicationContext,
            initialScene = initialVideoScene,
        ).apply {
            setControllerMode(ControllerMode.DUAL)
            setAutoPointAtSign(videoAutoPoint)
        }
    }

    val renderer = remember { PicoEnhancementRenderer() }
    val picoSensing = remember {
        PicoSensingAdapter(context.applicationContext).apply {
            meshAnchorListener = renderer
        }
    }
    val audioOutput = remember { AndroidAudioFeedbackAdapter(context.applicationContext) }
    val ledArrayOutput = remember { PeripheralLedArrayTelemetryAdapter() }
    val navGateway = remember {
        AmapCompanionNavigationGateway(context.applicationContext).apply {
            startServer()
            if (launchPreset == "tester_amap") {
                startSimulatedWalkingRoute("中关村地铁站A口")
            }
        }
    }

    val signBackend = remember { Visual2DSignRecognitionBackend() }
    val mlKit2DObjectBackend = remember { MlKitOffline2DObjectBackend() }
    val mlKitOcrBackend = remember { MlKitOfflineChineseOcrBackend() }
    val offlineObjectBackend = remember { OfflineSceneObjectBackend() }
    val cloudVlmBackend = remember {
        OpenAiCompatibleCloudVlmBackend(CloudVlmConfig.loadOptional(context.applicationContext))
    }

    val orchestrator = remember {
        BlindAssistOrchestrator(
            inputNormalizer = DefaultSensorInputNormalizer(),
            obstacleEngine = DefaultObstaclePerceptionEngine(),
            enhancementPlanner = DefaultEnhancementPlanner(),
            pointingEngine = DefaultPointingLocatorEngine(dwellThresholdMs = 400L),
            recognitionRouter = DefaultRecognitionRouter(
                listOf(cloudVlmBackend, signBackend, mlKit2DObjectBackend, mlKitOcrBackend, offlineObjectBackend),
            ),
            feedbackArbiter = DefaultFeedbackArbiter(audioOutput),
            sceneRenderer = renderer,
            privacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
            peripheralLightArray = ledArrayOutput,
            navigationPort = navGateway,
        ).also { orch ->
            orch.setViewerMode(initialViewerMode)
            // Hide non-threatening LOW-risk background boxes by default for 95%+ clear field of view
            orch.updateEnhancementConfig { cfg ->
                cfg.copy(
                    showLowRiskContours = false,
                    enableLightPerceptionBlocks = launchPreset == "ocr_led" ||
                        launchPreset == "dark_isolation" ||
                        launchPreset == "ultra_light_wings",
                )
            }
        }
    }

    val uiStatePre by orchestrator.uiState.collectAsState()
    LaunchedEffect(launchPreset, uiStatePre.rangefinder.hasValidEcho) {
        if (launchPreset == "rangefinder_span" &&
            uiStatePre.rangefinder.hasValidEcho &&
            uiStatePre.rangefinder.anchorA == null
        ) {
            orchestrator.markRangefinderWidthPoint()
        }
    }

    DisposableEffect(handControllerHaptic, audioOutput) {
        audioOutput.hapticHandler = { pulse ->
            val hapticType = HandControllerHapticType(
                level = pulse.level,
                frequency = pulse.frequencyHz,
                duration = pulse.durationMs,
            )
            when (pulse.target) {
                HapticTarget.LEFT -> handControllerHaptic.feedback(
                    type = hapticType,
                    handController = HandController.Left,
                )
                HapticTarget.RIGHT -> handControllerHaptic.feedback(
                    type = hapticType,
                    handController = HandController.Right,
                )
                HapticTarget.BOTH -> {
                    handControllerHaptic.feedback(
                        type = hapticType,
                        handController = HandController.Left,
                    )
                    handControllerHaptic.feedback(
                        type = hapticType,
                        handController = HandController.Right,
                    )
                }
            }
        }
        onDispose {
            audioOutput.hapticHandler = null
        }
    }

    val uiState by orchestrator.uiState.collectAsState()

    var slowPulseBrightPhase by remember { mutableStateOf(true) }
    LaunchedEffect(uiState.enhancementConfig.enableLightPerceptionBlocks) {
        if (!uiState.enhancementConfig.enableLightPerceptionBlocks) {
            slowPulseBrightPhase = true
            return@LaunchedEffect
        }
        while (true) {
            delay(166L)
            slowPulseBrightPhase = !slowPulseBrightPhase
        }
    }

    LaunchedEffect(sourceMode) {
        when (sourceMode) {
            PicoInputSourceMode.PICO_HARDWARE -> {
                requestSpatialPermissionsIfNeeded(context)
                picoSensing.startSensors()
                orchestrator.start(this, picoSensing)
            }
            PicoInputSourceMode.VIDEO_3D_SCENE -> {
                picoSensing.stopSensors()
                orchestrator.start(this, videoSceneInput)
            }
            PicoInputSourceMode.SIMULATED_ROOM -> {
                picoSensing.stopSensors()
                orchestrator.start(this, renderedSimInput)
            }
        }
    }

    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val sceneBackdropEntity = remember { Entity() }
    val bottomHudEntity = remember { Entity() }
    val rightDrawerEntity = remember { Entity() }
    val spatialCalloutEntity = remember { Entity() }
    val rangefinderEntity = remember { Entity() }
    val leftGlowWingEntity = remember { Entity() }
    val rightGlowWingEntity = remember { Entity() }

    DisposableEffect(Unit) {
        onDispose {
            orchestrator.stop()
            navGateway.release()
            picoSensing.release()
            renderer.release()
            audioOutput.release()
            mlKit2DObjectBackend.close()
            mlKitOcrBackend.close()
            runCatching { sceneBackdropEntity.destroy() }
            runCatching { bottomHudEntity.destroy() }
            runCatching { rightDrawerEntity.destroy() }
            runCatching { spatialCalloutEntity.destroy() }
            runCatching { rangefinderEntity.destroy() }
            runCatching { leftGlowWingEntity.destroy() }
            runCatching { rightGlowWingEntity.destroy() }
            runCatching { cameraAnchor.destroy() }
        }
    }

    val rawCameraBitmap: ImageBitmap? = remember(uiState.latestCameraFrame) {
        uiState.latestCameraFrame?.let { frame ->
            ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap()
        }
    }

    val annotatedCameraBitmap: ImageBitmap? = remember(
        uiState.latestCameraFrame,
        uiState.salient2DDetections,
        uiState.pointingTarget?.roi,
    ) {
        uiState.latestCameraFrame?.let { frame ->
            ImageFrameBitmapConverter.toAnnotatedBitmap(
                frame = frame,
                detections = uiState.salient2DDetections,
                pointingRoi = uiState.pointingTarget?.roi,
            ).asImageBitmap()
        }
    }

    val magnifierBitmap: ImageBitmap? = remember(uiState.magnifierFrame) {
        uiState.magnifierFrame?.let { frame ->
            ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap()
        }
    }

    val showSceneBackdrop = sourceMode != PicoInputSourceMode.PICO_HARDWARE
    // Automatic side-panel collapse in Low-Vision & Severe Dark-Isolation modes
    val showTesterDrawer = uiState.viewerMode == DisplayViewerMode.TESTER_TRANSLUCENT && drawerExpanded
    val showRangefinderHud = uiState.viewerMode == DisplayViewerMode.TESTER_TRANSLUCENT &&
        uiState.rangefinder.enabled

    // Borderless peripheral light-perception wings for Ultra-Low-Vision mode (0 center grid clutter)
    val showPeripheralLightWings = uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION &&
        uiState.enhancementConfig.enableLightPerceptionBlocks

    // On-demand floating 3D target callout with 1.80 s anti-flicker hold latch & 3D spatial anchor smoothing
    val topSign = uiState.salient2DDetections.firstOrNull()
    val rawTriggerActive = uiState.trackingHealth != TrackingHealth.LOST && (
        uiState.pointingTarget != null ||
            uiState.primaryHazard?.risk == RiskLevel.CRITICAL ||
            topSign?.category?.isTrafficSignal == true
        )
    var calloutHoldUntilMs by remember { mutableStateOf(0L) }
    var latchedCalloutState by remember { mutableStateOf<AssistUiState?>(null) }
    var smoothedCalloutPos by remember { mutableStateOf(Vec3(0f, 1.82f, -1.36f)) }

    if (uiState.trackingHealth == TrackingHealth.LOST || showPeripheralLightWings) {
        calloutHoldUntilMs = 0L
        latchedCalloutState = null
    } else if (rawTriggerActive) {
        calloutHoldUntilMs = SystemClock.elapsedRealtime() + 1800L
        latchedCalloutState = uiState
    }
    val nowElapsedMs = SystemClock.elapsedRealtime()
    val showSpatialCallout = !showPeripheralLightWings &&
        uiState.trackingHealth != TrackingHealth.LOST &&
        (rawTriggerActive || (latchedCalloutState != null && nowElapsedMs < calloutHoldUntilMs))
    val effectiveCalloutState = if (rawTriggerActive) uiState else (latchedCalloutState ?: uiState)

    val sceneBackdropComponent = attachmentPanelComponent(size = panelSize(2360.dp, 1328.dp)) {
        PicoTheme {
            if (showSceneBackdrop && rawCameraBitmap != null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        bitmap = rawCameraBitmap,
                        contentDescription = "3D空间场景透视画面",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    PicoTheme.colorScheme.labelPrimary.copy(
                                        alpha = uiState.enhancementConfig.backgroundDimAlpha.coerceIn(0.70f, 0.96f),
                                    ),
                                ),
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp).height(1.dp))
            }
        }
    }

    val rangefinderComponent = attachmentPanelComponent(size = panelSize(440.dp, 82.dp)) {
        PicoTheme {
            if (showRangefinderHud) {
                LaserRangefinderReticlePill(reading = uiState.rangefinder)
            } else {
                Spacer(modifier = Modifier.width(1.dp).height(1.dp))
            }
        }
    }

    val leftGlowWingComponent = attachmentPanelComponent(size = panelSize(128.dp, 460.dp)) {
        PicoTheme {
            if (showPeripheralLightWings) {
                PeripheralLightGlowWing(
                    grid = uiState.lightPerceptionGrid,
                    isLeft = true,
                    brightPhase = slowPulseBrightPhase,
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp).height(1.dp))
            }
        }
    }

    val rightGlowWingComponent = attachmentPanelComponent(size = panelSize(128.dp, 460.dp)) {
        PicoTheme {
            if (showPeripheralLightWings) {
                PeripheralLightGlowWing(
                    grid = uiState.lightPerceptionGrid,
                    isLeft = false,
                    brightPhase = slowPulseBrightPhase,
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp).height(1.dp))
            }
        }
    }

    val bottomHudComponent = attachmentPanelComponent(size = panelSize(900.dp, 76.dp)) {
        PicoTheme {
            TranslucentBottomArHud(
                state = uiState,
                drawerExpanded = showTesterDrawer,
                onCycleViewerMode = {
                    orchestrator.cycleViewerMode()
                    drawerExpanded = false
                },
                onToggleDrawerOrReturnTester = {
                    if (uiState.viewerMode != DisplayViewerMode.TESTER_TRANSLUCENT) {
                        orchestrator.setViewerMode(DisplayViewerMode.TESTER_TRANSLUCENT)
                        drawerExpanded = false
                    } else {
                        drawerExpanded = !drawerExpanded
                    }
                },
                onToggleRangefinder = { orchestrator.toggleRangefinder() },
                onMarkRangeWidth = { orchestrator.markRangefinderWidthPoint() },
                onCycleDarkness = {
                    val cur = uiState.enhancementConfig.backgroundDimAlpha
                    val next = when {
                        cur < 0.83f -> 0.88f
                        cur < 0.93f -> 0.95f
                        else -> 0.78f
                    }
                    orchestrator.setBackgroundDimAlpha(next)
                },
            )
        }
    }

    val rightDrawerComponent = attachmentPanelComponent(size = panelSize(430.dp, 510.dp)) {
        PicoTheme {
            if (showTesterDrawer) {
                TranslucentTesterDrawer(
                    state = uiState,
                    activeTab = activeTab,
                    sourceMode = sourceMode,
                    activeVideoScene = activeVideoScene,
                    videoAutoPoint = videoAutoPoint,
                    showColorAnnotatedPreview = showColorAnnotatedPreview,
                    annotatedCameraBitmap = annotatedCameraBitmap,
                    magnifierBitmap = magnifierBitmap,
                    slowPulseBrightPhase = slowPulseBrightPhase,
                    simPointingMode = simPointingMode,
                    simControllerMode = simControllerMode,
                    simApproachActive = simApproachActive,
                    simImageQuality = simImageQuality,
                    cloudConfigured = cloudVlmBackend.config.isConfigured,
                    onSelectTab = { activeTab = it },
                    onTogglePreviewKind = { showColorAnnotatedPreview = !showColorAnnotatedPreview },
                    onSelectSourceMode = { sourceMode = it },
                    onCycleVideoScene = {
                        activeVideoScene = videoSceneInput.cycleScene()
                    },
                    onToggleVideoAutoPoint = {
                        videoAutoPoint = !videoAutoPoint
                        videoSceneInput.setAutoPointAtSign(videoAutoPoint)
                    },
                    onSelectViewerMode = { mode ->
                        orchestrator.setViewerMode(mode)
                        if (mode != DisplayViewerMode.TESTER_TRANSLUCENT) {
                            drawerExpanded = false
                        }
                    },
                    onCycleAcousticProfile = { orchestrator.cycleAcousticProfile() },
                    onToggleMute = { orchestrator.setVoiceMuted(!uiState.voiceMuted) },
                    onToggleLightBlocks = { orchestrator.toggleLightPerceptionMode() },
                    onCycleContrast = { orchestrator.cycleContrastPreset() },
                    onToggleRecognitionMode = {
                        val next = if (uiState.recognitionMode == RecognitionMode.OFFLINE_ONLY) {
                            RecognitionMode.HYBRID_CLOUD
                        } else {
                            RecognitionMode.OFFLINE_ONLY
                        }
                        orchestrator.setRecognitionMode(next)
                    },
                    onToggleSimAmap = { navGateway.toggleSimulatedWalkingRoute() },
                    onCycleSimPointing = {
                        val entries = SimulatedPointingMode.entries
                        val next = entries[(entries.indexOf(simPointingMode) + 1) % entries.size]
                        simPointingMode = next
                        simulatedInput.setPointingMode(next)
                    },
                    onCycleSimController = {
                        simulatedInput.cycleControllerMode()
                        simControllerMode = simulatedInput.getControllerMode()
                    },
                    onToggleSimApproach = {
                        simApproachActive = !simApproachActive
                        simulatedInput.setCriticalApproach(simApproachActive)
                    },
                    onCycleSimQuality = {
                        val entries = SimulatedImageQuality.entries
                        val next = entries[(entries.indexOf(simImageQuality) + 1) % entries.size]
                        simImageQuality = next
                        simulatedInput.setImageQuality(next)
                    },
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp).height(1.dp))
            }
        }
    }

    val spatialCalloutComponent = attachmentPanelComponent(size = panelSize(470.dp, 162.dp)) {
        PicoTheme {
            if (showSpatialCallout) {
                SpatialTargetCalloutCard(
                    state = effectiveCalloutState,
                    magnifierBitmap = magnifierBitmap,
                    slowPulseBrightPhase = slowPulseBrightPhase,
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp).height(1.dp))
            }
        }
    }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        update = { _, _ ->
            val t = cameraAnchor.components[TransformComponent::class.java]
            if (t != null) {
                val p = t.position
                val q = t.quaternion
                val headVec = Vec3(p.x, p.y, p.z)
                picoSensing.updateHeadPose(
                    Pose(
                        position = headVec,
                        rotation = Quat(q.x, q.y, q.z, q.w),
                    ),
                )
                renderer.updateHeadCenter(headVec)
            }

            sceneBackdropEntity.components[TransformComponent::class.java]?.apply {
                if (showSceneBackdrop) {
                    setPosition(Vector3(0f, 1.60f, -2.55f))
                    scaleVector = Vector3(5.65f, 5.65f, 1f)
                } else {
                    setPosition(Vector3(0f, -40f, 8f))
                }
            }

            // Hide right testing sub-panel completely when collapsed or in Low-Vision / Severe Dark-Isolation mode
            rightDrawerEntity.components[TransformComponent::class.java]?.apply {
                if (showTesterDrawer) {
                    setPosition(Vector3(0.64f, 1.64f, -1.22f))
                    setQuaternion(com.pico.spatial.core.math.Quat(0f, -0.10f, 0f, 0.995f))
                    scaleVector = Vector3(1.56f, 1.56f, 1f)
                } else {
                    setPosition(Vector3(0f, -40f, 8f))
                }
            }

            // Center sightline Laser Rangefinder pill (Sighted Tester mode only)
            rangefinderEntity.components[TransformComponent::class.java]?.apply {
                if (showRangefinderHud) {
                    val offsetX = ((uiState.rangefinder.aimU - 0.5f) * 0.75f).coerceIn(-0.32f, 0.32f)
                    val offsetY = (1.46f - (uiState.rangefinder.aimV - 0.62f) * 0.45f).coerceIn(1.26f, 1.68f)
                    setPosition(Vector3(offsetX, offsetY, -1.30f))
                    scaleVector = Vector3(1.68f, 1.68f, 1f)
                } else {
                    setPosition(Vector3(0f, -40f, 8f))
                }
            }

            // Borderless peripheral light-perception wings for Ultra-Low-Vision tier
            leftGlowWingEntity.components[TransformComponent::class.java]?.apply {
                if (showPeripheralLightWings) {
                    setPosition(Vector3(-1.08f, 1.60f, -1.18f))
                    setQuaternion(com.pico.spatial.core.math.Quat(0f, 0.12f, 0f, 0.9928f))
                    scaleVector = Vector3(2.45f, 2.45f, 1f)
                } else {
                    setPosition(Vector3(0f, -40f, 8f))
                }
            }
            rightGlowWingEntity.components[TransformComponent::class.java]?.apply {
                if (showPeripheralLightWings) {
                    setPosition(Vector3(1.08f, 1.60f, -1.18f))
                    setQuaternion(com.pico.spatial.core.math.Quat(0f, -0.12f, 0f, 0.9928f))
                    scaleVector = Vector3(2.45f, 2.45f, 1f)
                } else {
                    setPosition(Vector3(0f, -40f, 8f))
                }
            }

            // Position floating 3D callout card near the detected sign / locked target / primary hazard with smooth 3D damping
            spatialCalloutEntity.components[TransformComponent::class.java]?.apply {
                if (showSpatialCallout) {
                    val anchorPos = effectiveCalloutState.pointingTarget?.worldHitPoint
                        ?: effectiveCalloutState.primaryHazard?.worldPosition
                        ?: Vec3(0f, 1.76f, -1.36f)
                    val targetX = anchorPos.x.coerceIn(-0.38f, 0.28f)
                    val targetY = (anchorPos.y + 0.26f).coerceIn(1.78f, 1.96f)
                    val targetZ = anchorPos.z.coerceIn(-1.50f, -1.26f)
                    val nextSmooth = Vec3(
                        x = smoothedCalloutPos.x * 0.78f + targetX * 0.22f,
                        y = smoothedCalloutPos.y * 0.78f + targetY * 0.22f,
                        z = smoothedCalloutPos.z * 0.78f + targetZ * 0.22f,
                    )
                    smoothedCalloutPos = nextSmooth
                    setPosition(Vector3(nextSmooth.x, nextSmooth.y, nextSmooth.z))
                    scaleVector = Vector3(1.65f, 1.65f, 1f)
                } else {
                    setPosition(Vector3(0f, -40f, 8f))
                }
            }
        },
    ) { content, _ ->
        content.addEntity(cameraAnchor)
        content.addEntity(renderer.rootEntity)
        content.addEntity(audioOutput.audioBeaconEntity)
        audioOutput.attachSpatialAudioBeacon()

        sceneBackdropEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 1.60f, -2.55f))
            scaleVector = Vector3(5.65f, 5.65f, 1f)
        }
        sceneBackdropEntity.components.set(sceneBackdropComponent)
        content.addEntity(sceneBackdropEntity)

        bottomHudEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 1.00f, -1.25f))
            scaleVector = Vector3(1.68f, 1.68f, 1f)
        }
        bottomHudEntity.components.set(bottomHudComponent)
        content.addEntity(bottomHudEntity)

        rangefinderEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 1.46f, -1.30f))
            scaleVector = Vector3(1.68f, 1.68f, 1f)
        }
        rangefinderEntity.components.set(rangefinderComponent)
        content.addEntity(rangefinderEntity)

        leftGlowWingEntity.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, -40f, 8f),
        )
        leftGlowWingEntity.components.set(leftGlowWingComponent)
        content.addEntity(leftGlowWingEntity)

        rightGlowWingEntity.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, -40f, 8f),
        )
        rightGlowWingEntity.components.set(rightGlowWingComponent)
        content.addEntity(rightGlowWingEntity)

        rightDrawerEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, -40f, 8f))
            setQuaternion(com.pico.spatial.core.math.Quat(0f, -0.1219f, 0f, 0.9925f))
        }
        rightDrawerEntity.components.set(rightDrawerComponent)
        content.addEntity(rightDrawerEntity)

        spatialCalloutEntity.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, -40f, 8f),
        )
        spatialCalloutEntity.components.set(spatialCalloutComponent)
        content.addEntity(spatialCalloutEntity)
    }
}

@Composable
private fun LaserRangefinderReticlePill(reading: RangefinderReading) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    val slant = reading.slantDistanceM
    val clearance = reading.horizontalClearanceM
    val accent = when {
        slant == null -> colors.labelPrimaryLight.copy(alpha = 0.65f)
        slant < 1.25f -> colors.error
        slant < 2.30f -> colors.alert
        else -> colors.passable
    }

    val mainLine = if (slant != null && clearance != null) {
        val sStr = "${(slant * 100f).roundToInt() / 100f} m"
        val cStr = "${(clearance * 10f).roundToInt() / 10f} m"
        val tag = reading.targetLabel?.let { " · $it" }.orEmpty()
        "◎ 测距 $sStr  |  水平净空 $cStr$tag"
    } else {
        "◎ 无深度回波 (镜面/天空/超量程)"
    }

    val spanM = reading.measuredSpanM
    val subLine = when {
        spanM != null -> {
            val wStr = "${(spanM * 100f).roundToInt() / 100f} m"
            if (reading.isSpanPassable == true) {
                "通道净宽 $wStr · 可通行 (>=0.75m)"
            } else {
                "通道净宽 $wStr · 窄道禁行 (<0.75m)"
            }
        }
        reading.anchorA != null -> "已钉 A 点 -> 移至右侧边界再按 [测宽]"
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.labelPrimary.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
            .border(1.dp, accent, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = mainLine,
            style = typo.titleSmall,
            color = accent,
        )
        if (subLine != null) {
            Text(
                text = subLine,
                style = typo.labelSmall,
                color = if (reading.isSpanPassable == false) colors.error else colors.labelPrimaryLight,
            )
        }
    }
}

@Composable
private fun PeripheralLightGlowWing(
    grid: LightPerceptionGrid?,
    isLeft: Boolean,
    brightPhase: Boolean,
) {
    val colors = PicoTheme.colorScheme
    val colsToCheck = if (isLeft) listOf(0, 1, 2) else listOf(2, 3, 4)
    var maxRisk = RiskLevel.LOW
    var maxLum = 0f
    var shouldPulse = false
    for (r in 0..2) {
        for (c in colsToCheck) {
            val cell = grid?.cellAt(c, r) ?: continue
            val weight = if (c == 2) 0.65f else 1.0f
            val effLum = cell.luminance * weight
            if (effLum > maxLum) maxLum = effLum
            if (cell.risk.severity > maxRisk.severity) maxRisk = cell.risk
            if (cell.pulseSlow3Hz) shouldPulse = true
        }
    }
    if (maxLum <= 0.02f) {
        // Pure dark zero-glare transparency when sector is safe
        Spacer(modifier = Modifier.fillMaxSize())
        return
    }
    val alpha = if (shouldPulse) {
        if (brightPhase) 0.92f else 0.24f
    } else {
        maxLum.coerceIn(0.45f, 0.85f)
    }
    val glowColor = when (maxRisk) {
        RiskLevel.CRITICAL -> colors.labelPrimaryLight.copy(alpha = alpha)
        else -> colors.alert.copy(alpha = alpha)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(glowColor, RoundedCornerShape(56.dp)),
    )
}

@Composable
private fun TranslucentBottomArHud(
    state: AssistUiState,
    drawerExpanded: Boolean,
    onCycleViewerMode: () -> Unit,
    onToggleDrawerOrReturnTester: () -> Unit,
    onToggleRangefinder: () -> Unit,
    onMarkRangeWidth: () -> Unit,
    onCycleDarkness: () -> Unit,
) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    // In Low-Vision & Severe Dark-Isolation modes: ZERO persistent full-width bottom bar!
    // Only a tiny unobtrusive bottom-right mode switcher pill so 97%+ of the field stays completely clear.
    if (state.viewerMode != DisplayViewerMode.TESTER_TRANSLUCENT) {
        val isSevere = state.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION
        val dimPct = (state.enhancementConfig.backgroundDimAlpha * 100f).roundToInt()
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Row(
                modifier = Modifier
                    .background(colors.labelPrimary.copy(alpha = 0.44f), RoundedCornerShape(18.dp))
                    .border(1.dp, colors.dividerLine, RoundedCornerShape(18.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = onCycleViewerMode) {
                    Text(
                        text = if (isSevere) "态3:重度压暗" else "态2:弱视增强",
                        style = typo.labelSmall,
                    )
                }
                if (isSevere) {
                    Button(onClick = onCycleDarkness) {
                        Text(text = "$dimPct%", style = typo.labelSmall)
                    }
                }
                Button(onClick = onToggleDrawerOrReturnTester) {
                    Text(text = "回测试", style = typo.labelSmall)
                }
            }
        }
        return
    }

    // Mode 1 (Sighted Tester): Ultra-slim single-row 95%-unobstructed micro-capsule bar
    val topSign = state.salient2DDetections.firstOrNull()
    val primary = state.primaryHazard
    val riskBorderColor = when {
        primary?.risk == RiskLevel.CRITICAL -> colors.error
        topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
            topSign?.category == VisualSignCategory.SIGN_NO_ENTRY -> colors.error
        primary?.risk == RiskLevel.WARN ||
            topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> colors.alert
        else -> colors.passable
    }

    val nav = state.navigationTelemetry
    val navActive = nav.state == NavigationConnectionState.AMAP_ROUTING ||
        nav.state == NavigationConnectionState.SIMULATED_ROUTING
    val pitchTag = primary?.let {
        "${FeedbackEvent.SpatialBeep.defaultPitchForDistance(it.distanceM, it.risk)}Hz"
    } ?: "静音待机"

    val compactStatus = buildString {
        if (navActive) {
            append("${nav.maneuver.arrowSymbol}${nav.distanceToManeuverM}m${nav.maneuver.labelZh} · ")
        }
        append("播报:\"${state.lastAnnouncement}\"")
        append(" · 声呐:$pitchTag")
        val l = state.hapticTelemetry.leftLevel
        val r = state.hapticTelemetry.rightLevel
        if (l > 0 || r > 0) {
            append(" · 震动L$l/R$r")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.labelPrimary.copy(alpha = 0.44f), RoundedCornerShape(20.dp))
            .border(1.dp, riskBorderColor, RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = compactStatus,
                style = typo.labelLarge,
                color = colors.labelPrimaryLight,
                modifier = Modifier.weight(1f),
            )

            Button(onClick = onToggleRangefinder) {
                Text(
                    text = if (state.rangefinder.enabled) "测距:开" else "测距:关",
                    style = typo.labelSmall,
                )
            }

            if (state.rangefinder.enabled) {
                Button(onClick = onMarkRangeWidth) {
                    val widthBtn = when {
                        state.rangefinder.measuredSpanM != null -> "重测宽"
                        state.rangefinder.anchorA != null -> "钉B点"
                        else -> "测宽"
                    }
                    Text(text = widthBtn, style = typo.labelSmall)
                }
            }

            Button(onClick = onCycleViewerMode) {
                Text(text = "切弱视态", style = typo.labelSmall)
            }

            Button(onClick = onToggleDrawerOrReturnTester) {
                Text(
                    text = if (drawerExpanded) "收起 ×" else "调试 >",
                    style = typo.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun SpatialTargetCalloutCard(
    state: AssistUiState,
    magnifierBitmap: ImageBitmap?,
    slowPulseBrightPhase: Boolean,
) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    val isSevereDark = state.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION
    val topSign = state.salient2DDetections.firstOrNull()
    val primary = state.primaryHazard

    val borderCol = when {
        primary?.risk == RiskLevel.CRITICAL -> colors.error
        topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
            topSign?.category == VisualSignCategory.SIGN_NO_ENTRY -> colors.error
        primary?.risk == RiskLevel.WARN -> colors.alert
        topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_GREEN ||
            topSign?.category == VisualSignCategory.SIGN_EMERGENCY_EXIT -> colors.passable
        else -> colors.alert
    }

    val titleText = when {
        primary?.risk == RiskLevel.CRITICAL -> {
            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
            val dist = "${(primary.distanceM * 10f).roundToInt() / 10f}m"
            "紧急避障：$dir $dist · ${primary.label ?: primary.semantic.displayNameZh}"
        }
        topSign != null -> topSign.category.displayNameZh
        state.lastRecognition != null && !state.lastRecognition!!.isError -> "指向锁定已识别"
        primary != null -> {
            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
            val dist = "${(primary.distanceM * 10f).roundToInt() / 10f}m"
            "$dir $dist · ${primary.label ?: primary.semantic.displayNameZh}"
        }
        else -> if (isSevereDark) "重度弱视 88% 背景压暗隔离态" else "弱视无干扰实景增强态"
    }

    val detailText = when {
        primary?.risk == RiskLevel.CRITICAL -> state.lastAnnouncement
        topSign != null -> topSign.category.defaultAnnouncementZh
        state.lastRecognition != null && !state.lastRecognition!!.isError -> state.lastRecognition!!.summaryText
        else -> state.lastAnnouncement
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                colors.labelPrimary.copy(alpha = if (isSevereDark) 0.94f else 0.68f),
                RoundedCornerShape(20.dp),
            )
            .border(3.dp, borderCol, RoundedCornerShape(20.dp))
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = titleText,
                    style = typo.titleMedium,
                    color = if (isSevereDark) colors.alert else colors.labelPrimaryLight,
                )
                Text(
                    text = detailText,
                    style = typo.bodyMedium,
                    color = colors.labelPrimaryLight,
                )
                if (isSevereDark && state.enhancementConfig.enableLightPerceptionBlocks) {
                    CompactFiveSectorBar(
                        grid = state.lightPerceptionGrid,
                        brightPhase = slowPulseBrightPhase,
                    )
                }
            }

            if (magnifierBitmap != null && state.pointingTarget != null && state.enhancementConfig.enableMagnifierViewport) {
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .border(2.dp, colors.alert, RoundedCornerShape(12.dp)),
                ) {
                    Image(
                        bitmap = magnifierBitmap,
                        contentDescription = "原位局部增强放大",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactFiveSectorBar(
    grid: LightPerceptionGrid?,
    brightPhase: Boolean,
) {
    val colors = PicoTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(20.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (col in 0 until 5) {
            val cell = grid?.cellAt(col, 1)
            val lum = cell?.luminance ?: 0f
            val pulse = cell?.pulseSlow3Hz == true
            val alpha = when {
                lum <= 0.01f -> 0.10f
                pulse -> if (brightPhase) 1.0f else 0.28f
                else -> lum.coerceIn(0.55f, 0.96f)
            }
            val bg = when (cell?.risk) {
                RiskLevel.CRITICAL -> colors.labelPrimaryLight.copy(alpha = alpha)
                RiskLevel.WARN -> colors.alert.copy(alpha = alpha)
                else -> colors.fillSecondary.copy(alpha = 0.16f)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(bg, RoundedCornerShape(4.dp))
                    .border(1.dp, colors.dividerLine, RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun TranslucentTesterDrawer(
    state: AssistUiState,
    activeTab: TesterDrawerTab,
    sourceMode: PicoInputSourceMode,
    activeVideoScene: RenderedVideoScene,
    videoAutoPoint: Boolean,
    showColorAnnotatedPreview: Boolean,
    annotatedCameraBitmap: ImageBitmap?,
    magnifierBitmap: ImageBitmap?,
    slowPulseBrightPhase: Boolean,
    simPointingMode: SimulatedPointingMode,
    simControllerMode: ControllerMode,
    simApproachActive: Boolean,
    simImageQuality: SimulatedImageQuality,
    cloudConfigured: Boolean,
    onSelectTab: (TesterDrawerTab) -> Unit,
    onTogglePreviewKind: () -> Unit,
    onSelectSourceMode: (PicoInputSourceMode) -> Unit,
    onCycleVideoScene: () -> Unit,
    onToggleVideoAutoPoint: () -> Unit,
    onSelectViewerMode: (DisplayViewerMode) -> Unit,
    onCycleAcousticProfile: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleLightBlocks: () -> Unit,
    onCycleContrast: () -> Unit,
    onToggleRecognitionMode: () -> Unit,
    onToggleSimAmap: () -> Unit,
    onCycleSimPointing: () -> Unit,
    onCycleSimController: () -> Unit,
    onToggleSimApproach: () -> Unit,
    onCycleSimQuality: () -> Unit,
) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.labelPrimary.copy(alpha = 0.56f), RoundedCornerShape(22.dp))
            .border(2.dp, colors.dividerLine, RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Drawer Header + Source Tag
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "测试核对副屏 (弱视态自动收起)",
                    style = typo.titleSmall,
                    color = colors.labelPrimaryLight,
                )
                Text(
                    text = "输入：${state.sourceName}",
                    style = typo.bodySmall,
                    color = colors.labelPrimaryLight.copy(alpha = 0.78f),
                )
            }
            Text(
                text = when (state.trackingHealth) {
                    TrackingHealth.TRACKING -> "追踪正常"
                    TrackingHealth.LIMITED -> "感知受限"
                    TrackingHealth.LOST -> "安全静默"
                },
                style = typo.labelMedium,
                color = if (state.trackingHealth == TrackingHealth.TRACKING) colors.passable else colors.alert,
            )
        }

        // 3-Tab Switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (tab in TesterDrawerTab.entries) {
                val selected = tab == activeTab
                Button(
                    onClick = { onSelectTab(tab) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = if (selected) "● ${tab.labelZh}" else tab.labelZh,
                        style = typo.labelMedium,
                    )
                }
            }
        }

        when (activeTab) {
            TesterDrawerTab.VISION -> {
                // Sighted-Tester True-Color RGB + 2D Sign/ROI Overlay vs Sobel Edge Magnifier
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showColorAnnotatedPreview) {
                            "实景彩色原图 + 2D红绿灯/标识检测框"
                        } else {
                            "3×3 Sobel 局部高对比边缘电子放大窗"
                        },
                        style = typo.labelMedium,
                        color = colors.labelPrimaryLight,
                    )
                    Button(onClick = onTogglePreviewKind) {
                        Text(
                            text = if (showColorAnnotatedPreview) "切Sobel窗" else "切彩色原图",
                            style = typo.labelSmall,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.60f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.labelPrimary.copy(alpha = 0.90f))
                        .border(1.dp, colors.dividerLine, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = if (showColorAnnotatedPreview) annotatedCameraBitmap else magnifierBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "测试核对画面",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = "正在解码场景画面流...",
                            style = typo.bodySmall,
                            color = colors.labelPrimaryLight.copy(alpha = 0.72f),
                        )
                    }
                }

                // 2D Sign Detection List OR 5x3 Light-Perception LED Matrix
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.40f)
                        .background(colors.fillSecondary.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                        .border(1.dp, colors.dividerLine, RoundedCornerShape(12.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (state.enhancementConfig.enableLightPerceptionBlocks) {
                                "5×3 微光色块 / 17字节外接LED协议帧"
                            } else {
                                "2D 标识/红绿灯检测 & 3D 视频快捷核验"
                            },
                            style = typo.labelMedium,
                            color = colors.labelPrimaryLight,
                        )
                        Button(onClick = {
                            if (sourceMode != PicoInputSourceMode.VIDEO_3D_SCENE) {
                                onSelectSourceMode(PicoInputSourceMode.VIDEO_3D_SCENE)
                            } else {
                                onCycleVideoScene()
                            }
                        }) {
                            Text(
                                text = if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) "换下一段3D视频" else "播3D场景视频",
                                style = typo.labelSmall,
                            )
                        }
                    }

                    if (state.enhancementConfig.enableLightPerceptionBlocks) {
                        LightPerceptionMatrixView(
                            grid = state.lightPerceptionGrid,
                            enabled = true,
                            brightPhase = slowPulseBrightPhase,
                        )
                    } else {
                        val detText = if (state.salient2DDetections.isEmpty()) {
                            "当前画面无 2D 交通灯/标识牌（点击右上“播3D场景视频”测试红绿灯、斑马线、施工牌与安全出口识别）"
                        } else {
                            state.salient2DDetections.joinToString(" | ") { d ->
                                val distTag = d.estimatedDistanceM?.takeIf { it > 0.3f }?.let {
                                    " ${(it * 10f).roundToInt() / 10f}m"
                                }.orEmpty()
                                "${d.category.displayNameZh}$distTag(${(d.confidence * 100f).roundToInt()}%)"
                            }
                        }
                        Text(
                            text = "实时检出：$detText",
                            style = typo.bodySmall,
                            color = if (state.salient2DDetections.isEmpty()) {
                                colors.labelPrimaryLight.copy(alpha = 0.78f)
                            } else {
                                colors.passable
                            },
                        )
                        Text(
                            text = "最新播报：${state.lastAnnouncement}",
                            style = typo.bodySmall,
                            color = colors.alert,
                        )
                    }
                }
            }

            TesterDrawerTab.AMAP -> {
                val nav = state.navigationTelemetry
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(colors.fillSecondary.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .border(1.dp, colors.dividerLine, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "方案 A：手机高德步行导航局域网伴侣",
                        style = typo.titleSmall,
                        color = colors.labelPrimaryLight,
                    )
                    Text(
                        text = "连接状态：${nav.state.labelZh}",
                        style = typo.labelLarge,
                        color = if (nav.state == NavigationConnectionState.DISCONNECTED) colors.alert else colors.passable,
                    )
                    Text(
                        text = "配对直连地址(含鉴权令牌)：${nav.companionUrl ?: "正在绑定 :8765..."}",
                        style = typo.bodyMedium,
                        color = colors.alert,
                    )
                    Text(
                        text = "配对步骤：手机与头显连同一 Wi-Fi -> 浏览器打开上方含 ?token= 地址 -> 输入起点与目的地算路（高德密钥仅存头显本地，无密钥自动回退开源步行路由）。",
                        style = typo.bodySmall,
                        color = colors.labelPrimaryLight.copy(alpha = 0.82f),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.labelPrimary.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "目的地：${nav.destinationName ?: "未启动（默认演示：中关村地铁站A口）"}",
                            style = typo.bodyMedium,
                            color = colors.labelPrimaryLight,
                        )
                        Text(
                            text = "当前动作：${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM}m ${nav.maneuver.labelZh} · 剩余总长 ${nav.remainingTotalM}m",
                            style = typo.bodySmall,
                            color = colors.passable,
                        )
                        Text(
                            text = "安全边界：宏观导航仅在 30m/10m/转向节点以普通优先级播报，绝不抢占眼前 3D 高危障碍告警；GPS > 22m 自动挂起。",
                            style = typo.bodySmall,
                            color = colors.labelPrimaryLight.copy(alpha = 0.72f),
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Button(onClick = onToggleSimAmap, modifier = Modifier.fillMaxWidth()) {
                        val active = nav.state == NavigationConnectionState.SIMULATED_ROUTING ||
                            nav.state == NavigationConnectionState.AMAP_ROUTING
                        Text(
                            text = if (active) "停止当前高德步行导航" else "启动室内模拟高德步行路线 (中关村地铁站A口)",
                            style = typo.labelMedium,
                        )
                    }
                }
            }

            TesterDrawerTab.DEBUG -> {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 1. 3-State Viewer Mode Quick Switcher
                    Text(
                        text = "三态人群显示模式（切弱视态自动收起本副屏）：",
                        style = typo.labelMedium,
                        color = colors.labelPrimaryLight,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = { onSelectViewerMode(DisplayViewerMode.TESTER_TRANSLUCENT) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = "测试半透明", style = typo.labelSmall)
                        }
                        Button(
                            onClick = { onSelectViewerMode(DisplayViewerMode.LOW_VISION_CONTOUR) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = "中度弱视轮廓", style = typo.labelSmall)
                        }
                        Button(
                            onClick = { onSelectViewerMode(DisplayViewerMode.SEVERE_DARK_ISOLATION) },
                            modifier = Modifier.weight(1.1f),
                        ) {
                            Text(text = "重度88%压暗", style = typo.labelSmall)
                        }
                    }

                    // 2. Data Source Switcher (Room Sim / 3D Rendered Video / PICO Hardware)
                    Text(
                        text = "输入源与 3D 建模场景视频切换：",
                        style = typo.labelMedium,
                        color = colors.labelPrimaryLight,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (mode in PicoInputSourceMode.entries) {
                            val selected = mode == sourceMode
                            Button(
                                onClick = { onSelectSourceMode(mode) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = if (selected) "●${mode.labelZh}" else mode.labelZh,
                                    style = typo.labelSmall,
                                )
                            }
                        }
                    }

                    if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Button(onClick = onCycleVideoScene, modifier = Modifier.weight(1.4f)) {
                                Text(text = activeVideoScene.titleZh, style = typo.labelSmall)
                            }
                            Button(onClick = onToggleVideoAutoPoint, modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (videoAutoPoint) "视频指向OCR:开" else "视频指向OCR:关",
                                    style = typo.labelSmall,
                                )
                            }
                        }
                    } else if (sourceMode == PicoInputSourceMode.SIMULATED_ROOM) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Button(onClick = onCycleSimPointing, modifier = Modifier.weight(1.2f)) {
                                Text(text = simPointingMode.labelZh, style = typo.labelSmall)
                            }
                            Button(onClick = onCycleSimController, modifier = Modifier.weight(0.95f)) {
                                val shortCtrl = when (simControllerMode) {
                                    ControllerMode.NONE -> "裸手"
                                    ControllerMode.DUAL -> "双手柄"
                                    else -> "单手柄"
                                }
                                Text(text = "交互:$shortCtrl", style = typo.labelSmall)
                            }
                            Button(onClick = onToggleSimApproach, modifier = Modifier.weight(0.95f)) {
                                Text(
                                    text = if (simApproachActive) "停逼近" else "高危逼近",
                                    style = typo.labelSmall,
                                )
                            }
                            Button(onClick = onCycleSimQuality, modifier = Modifier.weight(0.9f)) {
                                val q = when (simImageQuality) {
                                    SimulatedImageQuality.NORMAL -> "画质正常"
                                    SimulatedImageQuality.GLARE -> "强反光"
                                    SimulatedImageQuality.BLURRY -> "模糊"
                                }
                                Text(text = q, style = typo.labelSmall)
                            }
                        }
                    }

                    // 3. Acoustic Anti-Clutter Profile & Auxiliary Switches
                    Text(
                        text = "提示音防噪策略与辅助增强：",
                        style = typo.labelMedium,
                        color = colors.labelPrimaryLight,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(onClick = onCycleAcousticProfile, modifier = Modifier.weight(1.4f)) {
                            Text(
                                text = "声学:${state.acousticProfile.displayNameZh}",
                                style = typo.labelSmall,
                            )
                        }
                        Button(onClick = onToggleMute, modifier = Modifier.weight(0.8f)) {
                            Text(
                                text = if (state.voiceMuted) "已静音" else "声音开",
                                style = typo.labelSmall,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(onClick = onToggleLightBlocks, modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.enhancementConfig.enableLightPerceptionBlocks) "微光LED:开" else "微光LED:关",
                                style = typo.labelSmall,
                            )
                        }
                        Button(onClick = onCycleContrast, modifier = Modifier.weight(1f)) {
                            Text(
                                text = "配色:${state.enhancementConfig.preset.displayNameZh}",
                                style = typo.labelSmall,
                            )
                        }
                        Button(onClick = onToggleRecognitionMode, modifier = Modifier.weight(1.15f)) {
                            val tag = if (cloudConfigured) "云已配" else "本地回退"
                            val label = if (state.recognitionMode == RecognitionMode.OFFLINE_ONLY) {
                                "AI:离线引擎"
                            } else {
                                "AI:云($tag)"
                            }
                            Text(text = label, style = typo.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LightPerceptionMatrixView(
    grid: LightPerceptionGrid?,
    enabled: Boolean,
    brightPhase: Boolean,
) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    if (!enabled) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.labelPrimary.copy(alpha = 0.92f), RoundedCornerShape(10.dp))
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "未开启 5×3 微光色块矩阵",
                style = typo.bodySmall,
                color = colors.labelPrimaryLight.copy(alpha = 0.74f),
            )
        }
        return
    }

    val rowLabels = listOf("上", "中", "地")
    val colLabels = listOf("左远", "左前", "正前", "右前", "右远")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.labelPrimary.copy(alpha = 0.96f), RoundedCornerShape(10.dp))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (row in 0 until 3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = rowLabels[row],
                    style = typo.labelSmall,
                    color = colors.labelPrimaryLight.copy(alpha = 0.70f),
                    modifier = Modifier.width(18.dp),
                )
                for (col in 0 until 5) {
                    val cell = grid?.cellAt(col, row)
                    val lum = cell?.luminance ?: 0f
                    val pulsing = cell?.pulseSlow3Hz == true
                    val effectiveAlpha = when {
                        lum <= 0.01f -> 0.08f
                        pulsing -> if (brightPhase) 1.0f else 0.28f
                        else -> lum.coerceIn(0.48f, 0.94f)
                    }
                    val blockColor = when (cell?.risk) {
                        RiskLevel.CRITICAL -> colors.labelPrimaryLight.copy(alpha = effectiveAlpha)
                        RiskLevel.WARN -> colors.alert.copy(alpha = effectiveAlpha)
                        else -> colors.fillSecondary.copy(alpha = 0.14f)
                    }
                    val borderColor = when (cell?.risk) {
                        RiskLevel.CRITICAL -> colors.error
                        RiskLevel.WARN -> colors.alert
                        else -> colors.dividerLine.copy(alpha = 0.35f)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(blockColor, RoundedCornerShape(5.dp))
                            .border(1.dp, borderColor, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (row == 1 || lum > 0.01f) {
                            Text(
                                text = colLabels[col],
                                style = typo.labelSmall,
                                color = if (lum > 0.5f && (!pulsing || brightPhase)) {
                                    colors.labelPrimary
                                } else {
                                    colors.labelPrimaryLight.copy(alpha = 0.55f)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun requestSpatialPermissionsIfNeeded(context: Context) {
    val activity = context.findActivity() ?: return
    val needed = listOf(
        PicoSensingAdapter.PERMISSION_SPATIAL_DATA,
        PicoSensingAdapter.PERMISSION_HAND_TRACKING,
        PicoSensingAdapter.PERMISSION_CAMERA,
    ).filter {
        ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
    }
    if (needed.isNotEmpty()) {
        ActivityCompat.requestPermissions(activity, needed.toTypedArray(), 2026)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
