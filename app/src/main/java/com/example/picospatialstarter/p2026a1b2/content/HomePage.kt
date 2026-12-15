package com.example.picospatialstarter.p2026a1b2.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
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
import com.blindassist.adapter.pico.AndroidSpeechVoiceControlAdapter
import com.blindassist.adapter.pico.PeripheralLedArrayTelemetryAdapter
import com.blindassist.adapter.pico.PicoEnhancementRenderer
import com.blindassist.adapter.pico.PicoSensingAdapter
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.contracts.VoiceTriggerSource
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
import com.example.picospatialstarter.p2026a1b2.platform.VoiceHardwareBridge
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.roundToInt

private enum class PicoInputSourceMode(val labelZh: String) {
    SIMULATED_ROOM("虚拟室内"),
    VIDEO_3D_SCENE("实景深度流"),
    PICO_HARDWARE("PICO实机"),
}

private enum class TesterDrawerTab(val labelZh: String) {
    VISION("画面检视"),
    AMAP("高德导航"),
    DEBUG("语音与调优"),
}

/**
 * Full Space Mixed-Reality Stage entry for 见晴 Solclair (`com.visest.solclair`).
 *
 * Implements:
 * 1. **Default Low-Vision Mode (`弱视泡沫`, Visibility-First System UI + True 3D Volumetric Cloud-Foam Cuboids)**:
 *    74% anti-glare darkened backdrop, 3-plane shaded 3D cotton-foam cuboids, world-anchored 3D depth-step
 *    edges, 5 clinical CVD-safe high-contrast profiles, 3 low-vision subtype adaptations (Contrast/Cataract,
 *    AMD PRL eccentric shift, Glaucoma/RP 0.42x wide-angle minification keyhole), floating Bioptic 2x/4x/6x
 *    binarized reader with VOR walking vertigo suppression, and semantic target-only denoising.
 * 2. **1:1 Restored Sighted Mode (`健全视界`, Apple Optical Liquid Glass + True 3D Stereoscopic Bounding Cuboids)**:
 *    Single ultra-clear backdrop-refracted top inline capsule (`见晴 Solclair | 测距 ... | ● 红灯 ...`),
 *    single bottom frosted dock with borderless tabs + warm-champagne active water droplet + circular vector-icon
 *    droplets, 8-vertex 3D stereoscopic corner-bracket cuboids with 3D ground footprints, full-perspective
 *    emerald safe corridor, 3D diagonal-chevron curb ramp, and developer clinical impairment simulation.
 * 3. **Immediate Hands-Free Full-App Voice Control**: Always-on `"见晴"` wake word (`"你好见晴" / "见晴" / "小晴" / "Solclair"`)
 *    + PICO Controller `X / Y / A / B` Push-To-Talk button + UI voice droplet.
 */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val handControllerHaptic = LocalHandControllerHaptic.current
    val launchPreset = remember(context) {
        context.findActivity()?.intent?.getStringExtra("blind_assist_preset").orEmpty()
    }
    val initialVoiceCommand = remember(context) {
        context.findActivity()?.intent?.getStringExtra("blind_assist_voice").orEmpty()
    }

    val initialSourceMode = when (launchPreset) {
        "sim_room", "ocr_led" -> PicoInputSourceMode.SIMULATED_ROOM
        "pico_hw" -> PicoInputSourceMode.PICO_HARDWARE
        else -> PicoInputSourceMode.VIDEO_3D_SCENE
    }
    val initialVideoScene = when (launchPreset) {
        "video_signal" -> RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL
        "video_workzone" -> RenderedVideoScene.SCENE2_WORKZONE_NO_ENTRY
        "video_signs_ocr", "low_vision", "detail_4_clinical_bioptic" -> RenderedVideoScene.SCENE3_INDOOR_SIGNS
        "video_2d_objects", "detail_3_lowvision_ocr" -> RenderedVideoScene.SCENE4_REAL_2D_OBJECTS
        "video_distractors" -> RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS
        "video_crowd", "video_crowd_dark" -> RenderedVideoScene.SCENE6_DYNAMIC_CROWD
        "blender_crowd",
        "blender_crowd_dark",
        "ultra_light_wings",
        "detail_2_crowd",
        "detail_2_sighted_crowd",
        "detail_5_blind_sonar",
        "detail_5_voice_sonar",
        -> RenderedVideoScene.SCENE8_BLENDER_CROWD
        else -> RenderedVideoScene.SCENE7_BLENDER_STREET
    }
    // Default startup mode is AssistUserTier.LOW_VISION ("弱视泡沫") per clinical & user priority!
    val initialUserTier = when (launchPreset) {
        "sighted_default",
        "detail_1_sighted_street",
        "detail_2_crowd",
        "detail_2_sighted_crowd",
        "tester_amap",
        "tester_drawer_open",
        "detail_4_range_amap",
        "rangefinder_span",
        -> AssistUserTier.SIGHTED
        "dark_isolation", "video_crowd_dark", "blender_crowd_dark", "ultra_light_wings" ->
            AssistUserTier.SEVERE_DARK
        "blind_mode", "detail_5_blind_sonar", "detail_5_voice_sonar" ->
            AssistUserTier.TOTALLY_BLIND
        else -> AssistUserTier.LOW_VISION
    }

    var sourceMode by remember { mutableStateOf(initialSourceMode) }
    var activeVideoScene by remember { mutableStateOf(initialVideoScene) }
    var videoAutoPoint by remember {
        mutableStateOf(
            launchPreset == "video_signs_ocr" ||
                launchPreset == "video_2d_objects" ||
                launchPreset == "low_vision" ||
                launchPreset == "detail_3_lowvision_ocr" ||
                launchPreset == "detail_4_clinical_bioptic",
        )
    }
    var biopticLensOpen by remember {
        mutableStateOf(launchPreset == "detail_4_clinical_bioptic")
    }

    var drawerExpanded by remember {
        mutableStateOf(
            launchPreset == "tester_amap" ||
                launchPreset == "tester_drawer_open" ||
                launchPreset == "detail_4_range_amap",
        )
    }
    var activeTab by remember {
        mutableStateOf(
            if (launchPreset == "tester_amap" || launchPreset == "detail_4_range_amap") {
                TesterDrawerTab.AMAP
            } else {
                TesterDrawerTab.VISION
            },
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
    val voiceControl = remember { AndroidSpeechVoiceControlAdapter(context.applicationContext) }
    val ledArrayOutput = remember { PeripheralLedArrayTelemetryAdapter() }
    val navGateway = remember {
        AmapCompanionNavigationGateway(context.applicationContext).apply {
            startServer()
            if (launchPreset == "tester_amap" || launchPreset == "detail_4_range_amap") {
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
            voiceControlPort = voiceControl,
        ).also { orch ->
            orch.setUserTier(initialUserTier)
            orch.updateEnhancementConfig { cfg ->
                cfg.copy(
                    showLowRiskContours = false,
                    enableLightPerceptionBlocks = launchPreset == "ocr_led" ||
                        launchPreset == "dark_isolation" ||
                        launchPreset == "ultra_light_wings",
                    biopticZoomFactor = if (launchPreset == "detail_4_clinical_bioptic") 4 else cfg.biopticZoomFactor,
                )
            }
        }
    }

    val uiState by orchestrator.uiState.collectAsState()

    // Connect PICO controller X/Y/A/B PTT & hardware voice keys immediately on app entry
    DisposableEffect(picoSensing, orchestrator) {
        picoSensing.startControllerButtonWatch()
        picoSensing.onControllerVoicePttPressed = {
            orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.CONTROLLER_PTT)
        }
        onDispose {
            picoSensing.onControllerVoicePttPressed = null
        }
    }

    LaunchedEffect(orchestrator) {
        VoiceHardwareBridge.pttEvents.collect {
            orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.CONTROLLER_PTT)
        }
    }

    // Request RECORD_AUDIO on interactive user sessions and activate wake-word listener automatically
    LaunchedEffect(launchPreset) {
        if (hasMicrophonePermission(context)) {
            voiceControl.notifyPermissionChanged()
        } else if (launchPreset.isEmpty()) {
            requestMicrophonePermissionIfNeeded(context)
            for (attempt in 0 until 15) {
                delay(1000L)
                if (hasMicrophonePermission(context)) {
                    voiceControl.notifyPermissionChanged()
                    break
                }
            }
        }
    }

    // Optional launch voice command execution (also powers detail_5_voice_sonar & detail_4_range_amap presets)
    LaunchedEffect(initialVoiceCommand, launchPreset) {
        val voiceToRun = when {
            initialVoiceCommand.isNotBlank() -> initialVoiceCommand
            launchPreset == "detail_5_voice_sonar" -> "见晴播报前方路况"
            launchPreset == "detail_4_range_amap" -> "见晴导航去中关村地铁站"
            else -> ""
        }
        if (voiceToRun.isNotEmpty()) {
            delay(550L)
            orchestrator.submitVoiceTranscript(voiceToRun, VoiceTriggerSource.WAKE_WORD)
        }
    }

    // Open Bioptic floating lens automatically if user changed zoom or filter via voice command
    var observedBiopticZoom by remember { mutableStateOf(uiState.enhancementConfig.biopticZoomFactor) }
    var observedBiopticFilter by remember { mutableStateOf(uiState.enhancementConfig.biopticFilterMode) }
    LaunchedEffect(uiState.enhancementConfig.biopticZoomFactor, uiState.enhancementConfig.biopticFilterMode) {
        val z = uiState.enhancementConfig.biopticZoomFactor
        val f = uiState.enhancementConfig.biopticFilterMode
        if (z != observedBiopticZoom || f != observedBiopticFilter) {
            observedBiopticZoom = z
            observedBiopticFilter = f
            biopticLensOpen = true
        }
    }

    // Apply voice-driven UI drawer & scene switching transitions
    LaunchedEffect(uiState.voiceRequestedDrawerOpen) {
        val requested = uiState.voiceRequestedDrawerOpen
        if (requested != null) {
            drawerExpanded = requested
        }
    }

    var observedSceneCycle by remember { mutableLongStateOf(0L) }
    LaunchedEffect(uiState.voiceSceneCycleCounter) {
        val count = uiState.voiceSceneCycleCounter
        if (count > observedSceneCycle) {
            observedSceneCycle = count
            if (sourceMode != PicoInputSourceMode.VIDEO_3D_SCENE) {
                sourceMode = PicoInputSourceMode.VIDEO_3D_SCENE
            } else {
                activeVideoScene = videoSceneInput.cycleScene()
            }
        }
    }

    // Optional two-point width ruler auto-demo preset for deterministic testing
    var spanAutoAnchored by remember { mutableStateOf(false) }
    LaunchedEffect(launchPreset, uiState.rangefinder.hasValidEcho) {
        if ((launchPreset == "rangefinder_span" || launchPreset == "detail_4_range_amap") &&
            uiState.rangefinder.hasValidEcho &&
            !spanAutoAnchored
        ) {
            spanAutoAnchored = true
            orchestrator.pinRangefinderWidthSpan(
                pointA = Vec3(-0.74f, 0.35f, -3.10f),
                pointB = Vec3(0.72f, 0.35f, -3.10f),
            )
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

    var slowPulseBrightPhase by remember { mutableStateOf(true) }
    var cloudBreathRad by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var step = 0
        while (true) {
            delay(167L) // Safe 3.0 Hz half-period (strictly inside 2–4 Hz photosensitive-safe clinical band)
            step = (step + 1) % 36
            cloudBreathRad = (step / 36f) * (2f * PI.toFloat())
            val needsSafe3HzPulse = uiState.userTier == AssistUserTier.LOW_VISION ||
                uiState.userTier == AssistUserTier.SEVERE_DARK ||
                uiState.enhancementConfig.enableLightPerceptionBlocks
            slowPulseBrightPhase = if (needsSafe3HzPulse) !slowPulseBrightPhase else true
        }
    }

    LaunchedEffect(sourceMode) {
        renderer.setVideoBackdropProjectionActive(sourceMode != PicoInputSourceMode.PICO_HARDWARE)
        when (sourceMode) {
            PicoInputSourceMode.PICO_HARDWARE -> {
                requestSpatialPermissionsIfNeeded(context)
                picoSensing.startSensors()
                orchestrator.start(this, picoSensing)
            }
            PicoInputSourceMode.VIDEO_3D_SCENE -> {
                picoSensing.stopSensors(keepControllerButtonWatch = true)
                orchestrator.start(this, videoSceneInput)
            }
            PicoInputSourceMode.SIMULATED_ROOM -> {
                picoSensing.stopSensors(keepControllerButtonWatch = true)
                orchestrator.start(this, renderedSimInput)
            }
        }
    }

    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val sceneBackdropEntity = remember { Entity() }
    val leftGlowWingEntity = remember { Entity() }
    val rightGlowWingEntity = remember { Entity() }

    DisposableEffect(Unit) {
        onDispose {
            orchestrator.stop()
            voiceControl.release()
            navGateway.release()
            picoSensing.release()
            renderer.release()
            audioOutput.release()
            mlKit2DObjectBackend.close()
            mlKitOcrBackend.close()
            runCatching { sceneBackdropEntity.destroy() }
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

    val blurredCameraBitmap: ImageBitmap? = remember(uiState.latestCameraFrame) {
        uiState.latestCameraFrame?.let { frame ->
            ImageFrameBitmapConverter.toBlurredBackdropBitmap(frame).asImageBitmap()
        }
    }

    val annotatedCameraBitmap: ImageBitmap? = remember(
        uiState.latestCameraFrame,
        uiState.salient2DDetections,
        uiState.pointingTarget?.roi,
        uiState.hazards,
    ) {
        uiState.latestCameraFrame?.let { frame ->
            ImageFrameBitmapConverter.toAnnotatedBitmap(
                frame = frame,
                detections = uiState.salient2DDetections,
                pointingRoi = uiState.pointingTarget?.roi,
                hazards = uiState.hazards,
            ).asImageBitmap()
        }
    }

    val magnifierBitmap: ImageBitmap? = remember(uiState.magnifierFrame) {
        uiState.magnifierFrame?.let { frame ->
            ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap()
        }
    }

    val biopticBitmap: ImageBitmap? = remember(uiState.biopticFrame) {
        uiState.biopticFrame?.let { frame ->
            ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap()
        }
    }

    val srcFrameAspect = remember(uiState.latestCameraFrame?.width, uiState.latestCameraFrame?.height) {
        val f = uiState.latestCameraFrame
        if (f != null && f.height > 0) f.width.toFloat() / f.height.toFloat() else 4f / 3f
    }

    val isFoamDarkTier = uiState.userTier == AssistUserTier.LOW_VISION ||
        uiState.userTier == AssistUserTier.SEVERE_DARK
    val showTesterDrawer = !isFoamDarkTier && drawerExpanded
    val showPeripheralLightWings = uiState.enhancementConfig.enableLightPerceptionBlocks &&
        (uiState.userTier == AssistUserTier.SEVERE_DARK ||
            uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION)

    // Compact Semantic / Sobel Magnifier Callout ONLY during active pointing or fresh OCR/object recognition
    val rawPointingCallout = uiState.trackingHealth != TrackingHealth.LOST && (
        uiState.pointingTarget != null ||
            (uiState.lastRecognition != null && !uiState.lastRecognition!!.isError && videoAutoPoint)
        )
    var calloutHoldUntilMs by remember { mutableLongStateOf(0L) }
    var latchedCalloutState by remember { mutableStateOf<AssistUiState?>(null) }

    if (uiState.trackingHealth == TrackingHealth.LOST || showPeripheralLightWings) {
        calloutHoldUntilMs = 0L
        latchedCalloutState = null
    } else if (rawPointingCallout) {
        calloutHoldUntilMs = SystemClock.elapsedRealtime() + 2000L
        latchedCalloutState = uiState
    }
    val nowElapsedMs = SystemClock.elapsedRealtime()
    val showBiopticWindow = isFoamDarkTier &&
        uiState.enhancementConfig.lowVisionSubType != LowVisionSubType.TUNNEL_VISION_MINIFY &&
        (biopticLensOpen || uiState.pointingTarget != null)
    val showSemanticCallout = !showPeripheralLightWings &&
        !showBiopticWindow &&
        uiState.trackingHealth != TrackingHealth.LOST &&
        (rawPointingCallout || (latchedCalloutState != null && nowElapsedMs < calloutHoldUntilMs))
    val effectiveCalloutState = if (rawPointingCallout) uiState else (latchedCalloutState ?: uiState)

    // Scheme 1 Unified Full-Bleed Viewport (1120x630 dp, 16:9, 0% window clipping) with real backdrop blur refraction
    val sceneBackdropComponent = attachmentPanelComponent(size = panelSize(1120.dp, 630.dp)) {
        PicoTheme {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val rootWpx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val rootHpx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val clinicalProfile = uiState.enhancementConfig.clinicalProfile
                val subType = uiState.enhancementConfig.lowVisionSubType

                // Low-Vision darkens surroundings by 74% so 3D luminous cloud-foam cuboids pop immediately;
                // Severe Dark darkens by 90%; Semantic Target Search also dims non-targets by 78%.
                val dimOverlayAlpha = when {
                    uiState.userTier == AssistUserTier.SEVERE_DARK ||
                        uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION ->
                        uiState.enhancementConfig.backgroundDimAlpha.coerceIn(0.86f, 0.92f)
                    uiState.userTier == AssistUserTier.LOW_VISION ->
                        if (clinicalProfile.isLightBackdrop) 0.84f else 0.74f
                    uiState.targetSearchCategory != null -> 0.78f
                    else -> 0f
                }
                val backdropVeilColor = when {
                    isFoamDarkTier && clinicalProfile == ClinicalColorProfile.BLACK_ON_WHITE ->
                        Color(0xFFF3F5F8).copy(alpha = dimOverlayAlpha)
                    isFoamDarkTier && clinicalProfile == ClinicalColorProfile.YELLOW_ON_NAVY ->
                        Color(0xFF040E24).copy(alpha = dimOverlayAlpha)
                    else ->
                        Color(0xFF060A13).copy(alpha = dimOverlayAlpha)
                }

                val backdropState = remember(
                    blurredCameraBitmap,
                    rootWpx,
                    rootHpx,
                    srcFrameAspect,
                    dimOverlayAlpha,
                ) {
                    OpticalGlassBackdropState(
                        blurredFrame = if (sourceMode != PicoInputSourceMode.PICO_HARDWARE) blurredCameraBitmap else null,
                        rootWidthPx = rootWpx,
                        rootHeightPx = rootHpx,
                        sourceAspect = srcFrameAspect,
                        ambientDarkenAlpha = dimOverlayAlpha,
                    )
                }

                CompositionLocalProvider(LocalOpticalGlassBackdrop provides backdropState) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // 1. Live MR camera / 3D depth street background
                        if (sourceMode != PicoInputSourceMode.PICO_HARDWARE && rawCameraBitmap != null) {
                            Image(
                                bitmap = rawCameraBitmap,
                                contentDescription = "MR空间实景画面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        // 2. Non-essential background darkening / clinical backdrop isolation
                        if (dimOverlayAlpha > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(backdropVeilColor),
                            )
                        }

                        // 3. Spatial Overlay: Safe Walkable Corridor + Curb Chevron Ramp + True 3D Cuboids + Depth Edges
                        if (uiState.trackingHealth != TrackingHealth.LOST) {
                            SolclairSpatialSceneOverlay(
                                userTier = uiState.userTier,
                                clinicalProfile = clinicalProfile,
                                lowVisionSubType = subType,
                                targetSearchCategory = uiState.targetSearchCategory,
                                hazards = uiState.hazards,
                                detections = uiState.salient2DDetections,
                                pointingTarget = uiState.pointingTarget,
                                walkableOverlay = uiState.walkableOverlay,
                                elevationMarkers = uiState.elevationMarkers,
                                depthEdgeSegments = uiState.depthEdgeSegments,
                                rangefinder = uiState.rangefinder,
                                rawCameraBitmap = rawCameraBitmap,
                                slowPulseBrightPhase = slowPulseBrightPhase,
                                sourceFrameAspect = srcFrameAspect,
                                breathPhaseRad = cloudBreathRad,
                            )
                        }

                        // 3B. Sighted-Developer Clinical Vision-Impairment Simulation Layer (OFF by default)
                        if (uiState.visionImpairmentSim != VisionImpairmentSimMode.OFF) {
                            ClinicalImpairmentSimulationOverlay(simMode = uiState.visionImpairmentSim)
                        }

                        // 4. Floating Bioptic 2x/4x/6x Adaptive Binarized Reader Window (shifted to PRL in AMD mode)
                        if (showBiopticWindow) {
                            val prlOffsetX = if (subType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) 195.dp else 0.dp
                            BiopticTelescopeFloatingWindow(
                                biopticBitmap = biopticBitmap,
                                zoomFactor = uiState.enhancementConfig.biopticZoomFactor,
                                vorMotionSuppressed = uiState.vorMotionSuppressed,
                                clinicalProfile = clinicalProfile,
                                lowVisionSubType = subType,
                                summaryText = uiState.lastRecognition?.takeIf { !it.isError }?.summaryText
                                    ?: uiState.salient2DDetections.firstOrNull()?.category?.displayNameZh,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 84.dp)
                                    .offset(x = prlOffsetX),
                            )
                        }

                        // 5. Mode-Dedicated Top Header: 1:1 Optical Liquid Glass (Sighted) vs Visibility-First High-Contrast (Low-Vision/Blind)
                        if (uiState.userTier == AssistUserTier.SIGHTED) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 34.dp, start = 92.dp, end = 92.dp),
                            ) {
                                SightedRestoredTopCapsule(
                                    state = uiState,
                                    activeVideoScene = activeVideoScene,
                                    sourceMode = sourceMode,
                                    onVoiceClick = {
                                        if (!hasMicrophonePermission(context)) {
                                            requestMicrophonePermissionIfNeeded(context)
                                        }
                                        orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                    },
                                )
                            }
                        } else {
                            VisibilityFirstTopBar(
                                state = uiState,
                                onVoiceClick = {
                                    if (!hasMicrophonePermission(context)) {
                                        requestMicrophonePermissionIfNeeded(context)
                                    }
                                    orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                },
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .padding(top = 34.dp, start = 148.dp, end = 148.dp),
                            )
                        }

                        // 6. Compact Left Optical Liquid Glass OCR / Sobel Magnifier Callout (when pointing in Sighted/Blind)
                        if (showSemanticCallout) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 146.dp, bottom = 36.dp)
                                    .width(364.dp)
                                    .height(140.dp),
                            ) {
                                LiquidGlassSemanticCalloutCard(
                                    state = effectiveCalloutState,
                                    magnifierBitmap = magnifierBitmap,
                                    slowPulseBrightPhase = slowPulseBrightPhase,
                                )
                            }
                        }

                        // 7. Collapsible Right Optical Liquid Glass Inspector Drawer (folded by default, Sighted/Blind only)
                        if (showTesterDrawer) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 146.dp, top = 92.dp, bottom = 96.dp)
                                    .width(316.dp)
                                    .fillMaxHeight(),
                            ) {
                                LiquidGlassInspectorDrawer(
                                    state = uiState,
                                    activeTab = activeTab,
                                    sourceMode = sourceMode,
                                    activeVideoScene = activeVideoScene,
                                    videoAutoPoint = videoAutoPoint,
                                    showColorAnnotatedPreview = showColorAnnotatedPreview,
                                    annotatedCameraBitmap = annotatedCameraBitmap,
                                    magnifierBitmap = magnifierBitmap,
                                    cloudConfigured = cloudVlmBackend.config.isConfigured,
                                    simPointingMode = simPointingMode,
                                    simControllerMode = simControllerMode,
                                    simApproachActive = simApproachActive,
                                    simImageQuality = simImageQuality,
                                    onSelectTab = { activeTab = it },
                                    onTogglePreviewKind = { showColorAnnotatedPreview = !showColorAnnotatedPreview },
                                    onSelectSourceMode = { sourceMode = it },
                                    onCycleVideoScene = { activeVideoScene = videoSceneInput.cycleScene() },
                                    onToggleVideoAutoPoint = {
                                        videoAutoPoint = !videoAutoPoint
                                        videoSceneInput.setAutoPointAtSign(videoAutoPoint)
                                    },
                                    onSimulateVoiceCommand = { cmd ->
                                        orchestrator.submitVoiceTranscript(cmd, VoiceTriggerSource.WAKE_WORD)
                                    },
                                    onTriggerVoicePtt = {
                                        if (!hasMicrophonePermission(context)) {
                                            requestMicrophonePermissionIfNeeded(context)
                                        }
                                        orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                    },
                                    onCycleAcousticProfile = { orchestrator.cycleAcousticProfile() },
                                    onToggleMute = { orchestrator.setVoiceMuted(!uiState.voiceMuted) },
                                    onToggleLightBlocks = { orchestrator.toggleLightPerceptionMode() },
                                    onCycleContrast = { orchestrator.cycleClinicalColorProfile() },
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
                            }
                        }

                        // 8. Mode-Dedicated Bottom Dock: 1:1 Optical Liquid Glass (Sighted) vs Visibility-First High-Contrast (Low-Vision/Blind)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 32.dp, start = 88.dp, end = 88.dp),
                        ) {
                            if (uiState.userTier == AssistUserTier.SIGHTED) {
                                SightedRestoredBottomDock(
                                    state = uiState,
                                    drawerExpanded = showTesterDrawer,
                                    onSelectTier = { tier ->
                                        orchestrator.setUserTier(tier)
                                        if (tier == AssistUserTier.LOW_VISION || tier == AssistUserTier.SEVERE_DARK) {
                                            drawerExpanded = false
                                        }
                                    },
                                    onRangeAction = {
                                        if (!uiState.rangefinder.enabled) {
                                            orchestrator.setRangefinderEnabled(true)
                                        } else if (uiState.rangefinder.hitPointWorld != null && uiState.rangefinder.measuredSpanM == null) {
                                            orchestrator.markRangefinderWidthPoint()
                                        } else {
                                            orchestrator.toggleRangefinder()
                                        }
                                    },
                                    onToggleAmapQuick = {
                                        navGateway.toggleSimulatedWalkingRoute()
                                        if (!drawerExpanded) {
                                            activeTab = TesterDrawerTab.AMAP
                                        }
                                    },
                                    onTriggerVoicePtt = {
                                        if (!hasMicrophonePermission(context)) {
                                            requestMicrophonePermissionIfNeeded(context)
                                        }
                                        orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                    },
                                    onCycleImpairmentSim = { orchestrator.cycleVisionImpairmentSim() },
                                    onToggleDrawer = { drawerExpanded = !drawerExpanded },
                                )
                            } else {
                                VisibilityFirstBottomDock(
                                    state = uiState,
                                    biopticOpen = showBiopticWindow,
                                    videoAutoPoint = videoAutoPoint,
                                    onSelectTier = { tier ->
                                        orchestrator.setUserTier(tier)
                                        if (tier == AssistUserTier.SIGHTED) {
                                            biopticLensOpen = false
                                        }
                                    },
                                    onToggleOrCycleBioptic = {
                                        if (!biopticLensOpen) {
                                            biopticLensOpen = true
                                            videoAutoPoint = true
                                            videoSceneInput.setAutoPointAtSign(true)
                                        } else {
                                            val curZ = uiState.enhancementConfig.biopticZoomFactor
                                            if (curZ < 6) {
                                                orchestrator.cycleBiopticZoomFactor()
                                            } else {
                                                orchestrator.setBiopticZoomFactor(2)
                                                biopticLensOpen = false
                                                videoAutoPoint = false
                                                videoSceneInput.setAutoPointAtSign(false)
                                            }
                                        }
                                    },
                                    onCycleClinicalColor = { orchestrator.cycleClinicalColorProfile() },
                                    onCycleSubType = { orchestrator.cycleLowVisionSubType() },
                                    onCycleTargetSearch = { orchestrator.cycleTargetSearchCategory() },
                                    onToggleLightWings = { orchestrator.toggleLightPerceptionMode() },
                                    onSpeakBrief = { orchestrator.speakImmediateSceneBrief() },
                                    onTogglePointingOcr = {
                                        if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                                            videoAutoPoint = !videoAutoPoint
                                            videoSceneInput.setAutoPointAtSign(videoAutoPoint)
                                        } else {
                                            val next = if (simPointingMode == SimulatedPointingMode.OFF) {
                                                SimulatedPointingMode.POINT_TEXT_OCR
                                            } else {
                                                SimulatedPointingMode.OFF
                                            }
                                            simPointingMode = next
                                            simulatedInput.setPointingMode(next)
                                        }
                                    },
                                    onToggleAmapQuick = {
                                        navGateway.toggleSimulatedWalkingRoute()
                                        orchestrator.speakImmediateSceneBrief(prefix = "步行导航")
                                    },
                                    onTriggerVoicePtt = {
                                        if (!hasMicrophonePermission(context)) {
                                            requestMicrophonePermissionIfNeeded(context)
                                        }
                                        orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                    },
                                )
                            }
                        }
                    }
                }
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

            // Full-bleed 1:1 frustum-matched Optical Liquid Glass & MR viewport (0% letterbox in 2560x1440)
            sceneBackdropEntity.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, 1.63f, -2.55f))
                scaleVector = Vector3(8.68f, 8.68f, 1f)
            }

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
        },
    ) { content, _ ->
        content.addEntity(cameraAnchor)
        content.addEntity(renderer.rootEntity)
        content.addEntity(audioOutput.audioBeaconEntity)
        audioOutput.attachSpatialAudioBeacon()

        sceneBackdropEntity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 1.63f, -2.55f))
            scaleVector = Vector3(8.68f, 8.68f, 1f)
        }
        sceneBackdropEntity.components.set(sceneBackdropComponent)
        content.addEntity(sceneBackdropEntity)

        leftGlowWingEntity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -40f, 8f))
        leftGlowWingEntity.components.set(leftGlowWingComponent)
        content.addEntity(leftGlowWingEntity)

        rightGlowWingEntity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -40f, 8f))
        rightGlowWingEntity.components.set(rightGlowWingComponent)
        content.addEntity(rightGlowWingEntity)
    }
}

/**
 * Sighted Mode (`健全视界`) 1:1 Restored Top Capsule (`solclair_scheme1a_liquid_glass_sighted_v3`):
 * ONE ultra-clear frosted glass capsule with plain inline typography separated by thin vertical hairlines
 * (`见晴 Solclair  |  测距 2.84 m · 净空 2.5 m  |  ● 红灯 5.6m`) — ZERO nested bordered sub-pills!
 */
@Composable
private fun SightedRestoredTopCapsule(
    state: AssistUiState,
    activeVideoScene: RenderedVideoScene,
    sourceMode: PicoInputSourceMode,
    onVoiceClick: () -> Unit,
) {
    val typo = PicoTheme.typography
    val topSign = state.salient2DDetections.firstOrNull()
    val nav = state.navigationTelemetry
    val navActive = nav.state == NavigationConnectionState.AMAP_ROUTING ||
        nav.state == NavigationConnectionState.SIMULATED_ROUTING
    val voice = state.voiceTelemetry
    val voiceListening = voice.state == VoiceListeningState.PTT_ACTIVE ||
        voice.state == VoiceListeningState.COMMAND_WINDOW

    val rf = state.rangefinder
    val centerText = buildString {
        if (rf.enabled && rf.slantDistanceM != null && rf.horizontalClearanceM != null) {
            val sStr = "${(rf.slantDistanceM!! * 100f).roundToInt() / 100f} m"
            val cStr = "${(rf.horizontalClearanceM!! * 10f).roundToInt() / 10f} m"
            append("测距 $sStr · 净空 $cStr")
            rf.measuredSpanM?.let { sp ->
                val wStr = "${(sp * 100f).roundToInt() / 100f} m"
                append(if (rf.isSpanPassable == true) " · 净宽 $wStr" else " · 窄道 $wStr")
            } ?: if (rf.anchorA != null) {
                append(" · 已钉A点")
            } else Unit
        } else if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
            append(activeVideoScene.titleZh.substringAfter(": ").trim())
        } else {
            append(state.sourceName)
        }
        if (state.visionImpairmentSim != VisionImpairmentSimMode.OFF) {
            append(" · 仿真:${state.visionImpairmentSim.labelZh}")
        }
        state.targetSearchCategory?.let { cat ->
            append(" · 寻:${cat.labelZh}")
        }
    }

    val (rightDotColor, rightStatusText) = when {
        voiceListening -> SolclairPalette.coralBadgeDot to "聆听指令中..."
        !voice.lastActionSummaryZh.isNullOrBlank() && navActive ->
            SolclairPalette.mintBadgeDot to "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM}m ${nav.maneuver.labelZh}"
        navActive ->
            SolclairPalette.mintBadgeDot to "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM}m ${nav.maneuver.labelZh}"
        topSign != null -> {
            val d = topSign.estimatedDistanceM?.let { " ${(it * 10f).roundToInt() / 10f}m" }.orEmpty()
            val dot = when (topSign.category) {
                VisualSignCategory.TRAFFIC_LIGHT_RED,
                VisualSignCategory.SIGN_NO_ENTRY,
                -> SolclairPalette.coralBadgeDot
                VisualSignCategory.TRAFFIC_LIGHT_GREEN,
                VisualSignCategory.SIGN_EMERGENCY_EXIT,
                -> SolclairPalette.mintBadgeDot
                else -> SolclairPalette.goldBadgeDot
            }
            dot to "${shortSightedSignName(topSign.category)}$d"
        }
        !voice.lastActionSummaryZh.isNullOrBlank() ->
            SolclairPalette.mintBadgeDot to "“见晴” ${voice.lastActionSummaryZh}"
        state.elevationMarkers.isNotEmpty() ->
            SolclairPalette.goldBadgeDot to "高差 ${state.elevationMarkers.first().heightDeltaCm}cm"
        else -> SolclairPalette.mintBadgeDot to "“见晴”语音待命"
    }

    val interactionSource = remember { MutableInteractionSource() }
    LiquidGlassSurface(
        cornerRadius = 23.dp,
        tone = LiquidGlassTone.NEUTRAL_FROST,
        borderWidth = 1.35.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "见晴 Solclair",
                style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(Color(0x4DFFFFFF)),
            )

            Text(
                text = centerText,
                style = typo.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
            )

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(Color(0x4DFFFFFF)),
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    onClick = onVoiceClick,
                ),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(rightDotColor),
                )
                Text(
                    text = rightStatusText,
                    style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
        }
    }
}

private fun shortSightedSignName(cat: VisualSignCategory): String = when (cat) {
    VisualSignCategory.TRAFFIC_LIGHT_RED -> "红灯"
    VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "绿灯"
    VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "黄灯"
    VisualSignCategory.ZEBRA_CROSSING -> "斑马线"
    VisualSignCategory.SIGN_EMERGENCY_EXIT -> "安全出口"
    VisualSignCategory.SIGN_ACCESSIBLE -> "无障碍"
    VisualSignCategory.SIGN_NO_ENTRY -> "禁止通行"
    VisualSignCategory.SIGN_CAUTION_HAZARD -> "注意警示"
}

/**
 * Sighted Mode (`健全视界`) 1:1 Restored Bottom Dock (`solclair_scheme1a_liquid_glass_sighted_v3`):
 * ONE ultra-clear frosted glass capsule where the 4 mode tabs are plain borderless text (ONLY the 1 active
 * tab sits inside the sliding warm-champagne frosted water droplet), separated by a thin hairline `|`
 * from circular frosted glass vector-icon droplets (`测距`, `导航`, `语音`, `仿真`, `检视`).
 */
@Composable
private fun SightedRestoredBottomDock(
    state: AssistUiState,
    drawerExpanded: Boolean,
    onSelectTier: (AssistUserTier) -> Unit,
    onRangeAction: () -> Unit,
    onToggleAmapQuick: () -> Unit,
    onTriggerVoicePtt: () -> Unit,
    onCycleImpairmentSim: () -> Unit,
    onToggleDrawer: () -> Unit,
) {
    val typo = PicoTheme.typography
    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
    val pttActive = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW
    val rf = state.rangefinder
    val rangeCaption = when {
        !rf.enabled -> "测距"
        rf.anchorA != null && rf.measuredSpanM == null -> "钉B点"
        rf.measuredSpanM != null -> "已测宽"
        else -> "测距"
    }

    LiquidGlassSurface(
        cornerRadius = 32.dp,
        tone = LiquidGlassTone.NEUTRAL_FROST,
        borderWidth = 1.45.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: 4 Mode Tabs — plain borderless text except the single warm-champagne active droplet!
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tier in AssistUserTier.entries) {
                    val isSelected = tier == state.userTier
                    val tabInteraction = remember(tier) { MutableInteractionSource() }
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .liquidGlass(
                                    cornerRadius = 21.dp,
                                    tone = LiquidGlassTone.DAWN_GOLD_ACTIVE,
                                    borderWidth = 1.45.dp,
                                )
                                .clickable(
                                    interactionSource = tabInteraction,
                                    indication = LocalIndication.current,
                                    onClick = { onSelectTier(tier) },
                                )
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tier.labelZh,
                                style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable(
                                    interactionSource = tabInteraction,
                                    indication = LocalIndication.current,
                                    onClick = { onSelectTier(tier) },
                                )
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tier.labelZh,
                                style = typo.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = Color(0xE6F4F7FF),
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(28.dp)
                    .background(Color(0x48FFFFFF)),
            )

            // Right: Circular Frosted Glass Vector-Icon Droplets with 2-char captions underneath
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularGlassIconDroplet(
                    icon = DockVectorIcon.RANGE_RULER,
                    captionZh = rangeCaption,
                    selected = rf.enabled,
                    onClick = onRangeAction,
                )
                CircularGlassIconDroplet(
                    icon = DockVectorIcon.NAV_ARROW,
                    captionZh = "导航",
                    selected = navActive,
                    onClick = onToggleAmapQuick,
                )
                CircularGlassIconDroplet(
                    icon = DockVectorIcon.VOICE_MIC,
                    captionZh = if (pttActive) "请说" else "语音",
                    selected = pttActive,
                    tone = if (pttActive) LiquidGlassTone.CORAL_ALERT else LiquidGlassTone.NEUTRAL_FROST,
                    onClick = onTriggerVoicePtt,
                )
                CircularGlassIconDroplet(
                    icon = DockVectorIcon.SIM_LENS,
                    captionZh = if (state.visionImpairmentSim == VisionImpairmentSimMode.OFF) "仿真" else "视障开",
                    selected = state.visionImpairmentSim != VisionImpairmentSimMode.OFF,
                    tone = if (state.visionImpairmentSim != VisionImpairmentSimMode.OFF) {
                        LiquidGlassTone.DAWN_GOLD_ACTIVE
                    } else {
                        LiquidGlassTone.NEUTRAL_FROST
                    },
                    onClick = onCycleImpairmentSim,
                )
                CircularGlassIconDroplet(
                    icon = DockVectorIcon.INSPECT_EYE,
                    captionZh = if (drawerExpanded) "收起" else "检视",
                    selected = drawerExpanded,
                    onClick = onToggleDrawer,
                )
            }
        }
    }
}

/**
 * Low-Vision (`弱视泡沫` / `重度压黑`) & Blind (`全盲听触`) Visibility-First High-Contrast Top Bar:
 * Prioritizes clinical legibility (`> 14:1` contrast, high-opacity anti-glare backing, bold typography)
 * while matching the separate top-left brand badge + centered primary hazard & elevation layout of `solclair_scheme_1b`.
 */
@Composable
private fun VisibilityFirstTopBar(
    state: AssistUiState,
    onVoiceClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val typo = PicoTheme.typography
    val profile = state.enhancementConfig.clinicalProfile
    val subType = state.enhancementConfig.lowVisionSubType
    val isLightUi = (state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK) &&
        profile.isLightBackdrop

    val barBg = if (isLightUi) Color(0xF6FFFFFF) else Color(0xEE080C14)
    val accentCol = if (isLightUi) Color(0xFF0A0A0A) else profile.warnRgba.toComposeColor()
    val critCol = profile.criticalPrimaryRgba.toComposeColor()
    val primaryTextCol = if (isLightUi) Color(0xFF080808) else Color.White

    val primary = state.primaryHazard
    val topSign = state.salient2DDetections.firstOrNull()
    val elev = state.elevationMarkers.firstOrNull()
    val voice = state.voiceTelemetry
    val voiceListening = voice.state == VoiceListeningState.PTT_ACTIVE ||
        voice.state == VoiceListeningState.COMMAND_WINDOW

    val isCrit = primary?.risk == RiskLevel.CRITICAL ||
        (primary != null && primary.distanceM <= 1.95f) ||
        topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED

    val leftAlert = when {
        state.userTier == AssistUserTier.TOTALLY_BLIND -> {
            val pitchHz = primary?.let {
                FeedbackEvent.SpatialBeep.defaultPitchForDistance(it.distanceM, it.risk)
            } ?: 440
            val lLv = state.hapticTelemetry.leftLevel
            val rLv = state.hapticTelemetry.rightLevel
            "声呐 ${pitchHz}Hz · 震动 L$lLv/R$rLv"
        }
        state.targetSearchCategory != null -> {
            val cat = state.targetSearchCategory!!
            val hitHz = state.hazards.firstOrNull { cat.matchesHazard(it.semantic, it.label) }
            val hitSign = state.salient2DDetections.firstOrNull { cat.matchesSign(it.category) }
            when {
                hitHz != null -> "寻:${cat.labelZh} · ${SpatialMath.describeDirectionZh(hitHz.azimuthDeg)} ${(hitHz.distanceM * 10f).roundToInt() / 10f}m"
                hitSign != null -> "寻:${cat.labelZh} · ${hitSign.estimatedDistanceM?.let { "${(it * 10f).roundToInt() / 10f}m" } ?: "已锁定"}"
                else -> "寻物降噪：${cat.labelZh} (扫描中)"
            }
        }
        primary != null -> {
            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
            val dStr = "${(primary.distanceM * 10f).roundToInt() / 10f}m"
            val name = when {
                primary.semantic == com.blindassist.contracts.SemanticClass.HUMAN ||
                    primary.label?.contains("行人") == true -> "行人"
                primary.label?.contains("车辆") == true || primary.label?.contains("路障") == true -> "路侧障碍"
                else -> (primary.label ?: primary.semantic.displayNameZh).take(5)
            }
            "$dir $dStr $name"
        }
        topSign != null -> {
            val dStr = topSign.estimatedDistanceM?.let { " ${(it * 10f).roundToInt() / 10f}m" }.orEmpty()
            "${shortSightedSignName(topSign.category)}$dStr"
        }
        else -> "安全步道 ${(state.walkableOverlay.safeClearanceM * 10f).roundToInt() / 10f}m"
    }

    val rightAlert = when {
        voiceListening -> "“见晴”聆听指令中..."
        state.userTier == AssistUserTier.TOTALLY_BLIND -> "“${state.lastAnnouncement}”"
        elev != null -> "↑↓ 前方 ${(elev.distanceM * 10f).roundToInt() / 10f}m ${elev.labelZh}"
        topSign != null && primary != null -> {
            val dStr = topSign.estimatedDistanceM?.let { " ${(it * 10f).roundToInt() / 10f}m" }.orEmpty()
            "${shortSightedSignName(topSign.category)}$dStr"
        }
        !voice.lastActionSummaryZh.isNullOrBlank() -> "语音：${voice.lastActionSummaryZh}"
        else -> "“见晴”全语音待命"
    }

    val prlShiftX = if (subType == LowVisionSubType.CENTRAL_SCOTOMA_AMD && state.userTier != AssistUserTier.TOTALLY_BLIND) {
        110.dp
    } else {
        0.dp
    }
    val voiceInteraction = remember { MutableInteractionSource() }

    Box(modifier = modifier) {
        // Top-Left High-Visibility Brand Badge (matching solclair_scheme_1b)
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(22.dp))
                .background(barBg)
                .border(1.6.dp, accentCol.copy(alpha = 0.82f), RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            val subTag = if (subType != LowVisionSubType.CONTRAST_GLARE && state.userTier != AssistUserTier.TOTALLY_BLIND) {
                " · ${subType.shortTagZh}"
            } else {
                ""
            }
            Text(
                text = "见晴 Solclair$subTag",
                style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (isLightUi) Color(0xFF0A0A0A) else accentCol,
            )
        }

        // Top-Center High-Contrast Primary Hazard & Curb Elevation Capsule
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = prlShiftX)
                .clip(RoundedCornerShape(24.dp))
                .background(barBg)
                .border(1.8.dp, if (isCrit) critCol else accentCol.copy(alpha = 0.88f), RoundedCornerShape(24.dp))
                .clickable(
                    interactionSource = voiceInteraction,
                    indication = LocalIndication.current,
                    onClick = onVoiceClick,
                )
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(if (isCrit) critCol else accentCol),
                )
                Text(
                    text = leftAlert,
                    style = typo.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = primaryTextCol,
                )
            }

            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .height(18.dp)
                    .background(if (isLightUi) Color(0x55000000) else Color(0x66FFFFFF)),
            )

            Text(
                text = rightAlert,
                style = typo.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (voiceListening) critCol else accentCol,
            )
        }
    }
}

/**
 * Low-Vision (`弱视泡沫` / `重度压黑`) & Blind (`全盲听触`) Visibility-First High-Contrast Bottom Dock:
 * High-opacity anti-glare capsule, solid high-luminance active mode pill with jet-black text (`> 16:1` contrast,
 * matching `solclair_scheme_1b`), bold pure-white inactive mode labels, and oversized circular clinical icon droplets.
 */
@Composable
private fun VisibilityFirstBottomDock(
    state: AssistUiState,
    biopticOpen: Boolean,
    videoAutoPoint: Boolean,
    onSelectTier: (AssistUserTier) -> Unit,
    onToggleOrCycleBioptic: () -> Unit,
    onCycleClinicalColor: () -> Unit,
    onCycleSubType: () -> Unit,
    onCycleTargetSearch: () -> Unit,
    onToggleLightWings: () -> Unit,
    onSpeakBrief: () -> Unit,
    onTogglePointingOcr: () -> Unit,
    onToggleAmapQuick: () -> Unit,
    onTriggerVoicePtt: () -> Unit,
) {
    val typo = PicoTheme.typography
    val profile = state.enhancementConfig.clinicalProfile
    val subType = state.enhancementConfig.lowVisionSubType
    val isLightUi = (state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK) &&
        profile.isLightBackdrop

    val dockBg = if (isLightUi) Color(0xF6FFFFFF) else Color(0xEE090D16)
    val accentCol = when {
        isLightUi -> Color(0xFF0A0A0A)
        profile == ClinicalColorProfile.YELLOW_ON_BLACK && state.userTier == AssistUserTier.LOW_VISION ->
            Color(0xFFFFEDC0)
        else -> profile.warnRgba.toComposeColor()
    }
    val activeTextCol = if (isLightUi) Color.White else Color(0xFF0A0C10)
    val inactiveTextCol = if (isLightUi) Color(0xFF111111) else Color.White

    val pttActive = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW
    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(32.dp))
            .background(dockBg)
            .border(1.8.dp, accentCol.copy(alpha = 0.85f), RoundedCornerShape(32.dp))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: 4 High-Visibility Mode Tabs
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (tier in AssistUserTier.entries) {
                val isSelected = tier == state.userTier
                val tabInteraction = remember(tier) { MutableInteractionSource() }
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(accentCol)
                            .border(1.5.dp, if (isLightUi) Color.Black else Color.White, RoundedCornerShape(22.dp))
                            .clickable(
                                interactionSource = tabInteraction,
                                indication = LocalIndication.current,
                                onClick = { onSelectTier(tier) },
                            )
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tier.labelZh,
                            style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = activeTextCol,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(
                                interactionSource = tabInteraction,
                                indication = LocalIndication.current,
                                onClick = { onSelectTier(tier) },
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tier.labelZh,
                            style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = inactiveTextCol,
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .width(1.5.dp)
                .height(28.dp)
                .background(if (isLightUi) Color(0x55000000) else Color(0x55FFFFFF)),
        )

        // Right: Oversized High-Contrast Circular Action Buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val btnAccent = if (isLightUi) Color(0xFFD97706) else profile.warnRgba.toComposeColor()
            when (state.userTier) {
                AssistUserTier.LOW_VISION,
                AssistUserTier.SEVERE_DARK,
                -> {
                    val magCaption = if (biopticOpen) "${state.enhancementConfig.biopticZoomFactor}x镜" else "放大镜"
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.MAGNIFIER,
                        captionZh = magCaption,
                        selected = biopticOpen,
                        highContrastMode = true,
                        highContrastAccent = btnAccent,
                        onClick = onToggleOrCycleBioptic,
                    )
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.PALETTE,
                        captionZh = profile.shortTagZh,
                        selected = profile != ClinicalColorProfile.YELLOW_ON_BLACK,
                        highContrastMode = true,
                        highContrastAccent = btnAccent,
                        onClick = onCycleClinicalColor,
                    )
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.SUBTYPE_TARGET,
                        captionZh = when (subType) {
                            LowVisionSubType.CONTRAST_GLARE -> "强轮廓"
                            LowVisionSubType.CENTRAL_SCOTOMA_AMD -> "AMD偏心"
                            LowVisionSubType.TUNNEL_VISION_MINIFY -> "管状窗"
                        },
                        selected = subType != LowVisionSubType.CONTRAST_GLARE,
                        highContrastMode = true,
                        highContrastAccent = btnAccent,
                        onClick = onCycleSubType,
                    )
                    if (state.userTier == AssistUserTier.SEVERE_DARK) {
                        CircularGlassIconDroplet(
                            icon = DockVectorIcon.SIM_LENS,
                            captionZh = if (state.enhancementConfig.enableLightPerceptionBlocks) "微光开" else "微光翼",
                            selected = state.enhancementConfig.enableLightPerceptionBlocks,
                            highContrastMode = true,
                            highContrastAccent = btnAccent,
                            onClick = onToggleLightWings,
                        )
                    } else {
                        CircularGlassIconDroplet(
                            icon = DockVectorIcon.INSPECT_EYE,
                            captionZh = state.targetSearchCategory?.let { "寻${it.labelZh.take(2)}" } ?: "寻物",
                            selected = state.targetSearchCategory != null,
                            highContrastMode = true,
                            highContrastAccent = btnAccent,
                            onClick = onCycleTargetSearch,
                        )
                    }
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.VOICE_MIC,
                        captionZh = if (pttActive) "请说" else "语音",
                        selected = pttActive,
                        highContrastMode = true,
                        highContrastAccent = if (pttActive) profile.criticalPrimaryRgba.toComposeColor() else btnAccent,
                        onClick = onTriggerVoicePtt,
                    )
                }

                AssistUserTier.TOTALLY_BLIND,
                AssistUserTier.SIGHTED,
                -> {
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.SPEAKER,
                        captionZh = "播报",
                        selected = true,
                        highContrastMode = true,
                        highContrastAccent = Color(0xFF36E5B2),
                        onClick = onSpeakBrief,
                    )
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.MAGNIFIER,
                        captionZh = if (videoAutoPoint) "读字开" else "读字",
                        selected = videoAutoPoint,
                        highContrastMode = true,
                        highContrastAccent = Color(0xFFFFD166),
                        onClick = onTogglePointingOcr,
                    )
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.NAV_ARROW,
                        captionZh = if (navActive) "路线中" else "导航",
                        selected = navActive,
                        highContrastMode = true,
                        highContrastAccent = Color(0xFF36E5B2),
                        onClick = onToggleAmapQuick,
                    )
                    CircularGlassIconDroplet(
                        icon = DockVectorIcon.VOICE_MIC,
                        captionZh = if (pttActive) "请说" else "语音",
                        selected = pttActive,
                        highContrastMode = true,
                        highContrastAccent = Color(0xFFFF5268),
                        onClick = onTriggerVoicePtt,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassSemanticCalloutCard(
    state: AssistUiState,
    magnifierBitmap: ImageBitmap?,
    slowPulseBrightPhase: Boolean,
) {
    val typo = PicoTheme.typography
    val topSign = state.salient2DDetections.firstOrNull()
    val primary = state.primaryHazard

    val cardTone = when {
        state.pointingTarget != null -> LiquidGlassTone.SKY_MINT_ACTIVE
        primary?.risk == RiskLevel.CRITICAL -> LiquidGlassTone.CORAL_ALERT
        else -> LiquidGlassTone.DAWN_GOLD_ACTIVE
    }

    val titleText = when {
        state.pointingTarget != null -> "✦ 指向识读与边缘增强"
        topSign != null -> "✦ ${topSign.category.displayNameZh}"
        else -> "✦ 语义识别回执"
    }

    val detailText = when {
        state.lastRecognition != null && !state.lastRecognition!!.isError -> state.lastRecognition!!.summaryText
        topSign != null -> topSign.formatAnnouncementZh()
        else -> state.lastAnnouncement
    }

    LiquidGlassSurface(
        modifier = Modifier.fillMaxSize(),
        cornerRadius = 22.dp,
        tone = cardTone,
        borderWidth = 1.5.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = titleText,
                    style = typo.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = SolclairPalette.textChampagne,
                )
                Text(
                    text = detailText,
                    style = typo.bodyMedium,
                    color = SolclairPalette.textPearl,
                )
                if (state.enhancementConfig.enableLightPerceptionBlocks) {
                    CompactFiveSectorBar(
                        grid = state.lightPerceptionGrid,
                        brightPhase = slowPulseBrightPhase,
                    )
                }
            }

            if (magnifierBitmap != null && state.enhancementConfig.enableMagnifierViewport) {
                Box(
                    modifier = Modifier
                        .width(114.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.5.dp, SolclairPalette.rimPearlBright, RoundedCornerShape(14.dp)),
                ) {
                    Image(
                        bitmap = magnifierBitmap,
                        contentDescription = "3×3 Sobel 高对比局部电子放大镜",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PeripheralLightGlowWing(
    grid: LightPerceptionGrid?,
    isLeft: Boolean,
    brightPhase: Boolean,
) {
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
        Spacer(modifier = Modifier.fillMaxSize())
        return
    }
    val alpha = if (shouldPulse) {
        if (brightPhase) 0.88f else 0.24f
    } else {
        maxLum.coerceIn(0.45f, 0.82f)
    }
    val glowColor = when (maxRisk) {
        RiskLevel.CRITICAL -> SolclairPalette.coralPearlRim.copy(alpha = alpha)
        else -> SolclairPalette.goldBadgeDot.copy(alpha = alpha)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(glowColor, RoundedCornerShape(56.dp)),
    )
}

@Composable
private fun CompactFiveSectorBar(
    grid: LightPerceptionGrid?,
    brightPhase: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (col in 0 until 5) {
            val cell = grid?.cellAt(col, 1)
            val lum = cell?.luminance ?: 0f
            val pulse = cell?.pulseSlow3Hz == true
            val alpha = when {
                lum <= 0.01f -> 0.14f
                pulse -> if (brightPhase) 0.96f else 0.28f
                else -> lum.coerceIn(0.55f, 0.92f)
            }
            val bg = when (cell?.risk) {
                RiskLevel.CRITICAL -> SolclairPalette.coralBadgeDot.copy(alpha = alpha)
                RiskLevel.WARN -> SolclairPalette.goldBadgeDot.copy(alpha = alpha)
                else -> Color(0x33FFFFFF)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(bg, RoundedCornerShape(5.dp)),
            )
        }
    }
}

@Composable
private fun LiquidGlassInspectorDrawer(
    state: AssistUiState,
    activeTab: TesterDrawerTab,
    sourceMode: PicoInputSourceMode,
    activeVideoScene: RenderedVideoScene,
    videoAutoPoint: Boolean,
    showColorAnnotatedPreview: Boolean,
    annotatedCameraBitmap: ImageBitmap?,
    magnifierBitmap: ImageBitmap?,
    cloudConfigured: Boolean,
    simPointingMode: SimulatedPointingMode,
    simControllerMode: ControllerMode,
    simApproachActive: Boolean,
    simImageQuality: SimulatedImageQuality,
    onSelectTab: (TesterDrawerTab) -> Unit,
    onTogglePreviewKind: () -> Unit,
    onSelectSourceMode: (PicoInputSourceMode) -> Unit,
    onCycleVideoScene: () -> Unit,
    onToggleVideoAutoPoint: () -> Unit,
    onSimulateVoiceCommand: (String) -> Unit,
    onTriggerVoicePtt: () -> Unit,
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
    val typo = PicoTheme.typography

    LiquidGlassSurface(
        modifier = Modifier.fillMaxSize(),
        cornerRadius = 26.dp,
        tone = LiquidGlassTone.NEUTRAL_FROST,
        borderWidth = 1.55.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "见晴 Solclair · 空间感知检视窗",
                        style = typo.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = SolclairPalette.textChampagne,
                    )
                    Text(
                        text = "数据源：${state.sourceName}",
                        style = typo.bodySmall,
                        color = SolclairPalette.textSoftMist,
                    )
                }
                val ok = state.trackingHealth == TrackingHealth.TRACKING
                Text(
                    text = if (ok) "● 追踪正常" else "● 感知受限",
                    style = typo.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (ok) SolclairPalette.mintBadgeDot else SolclairPalette.goldBadgeDot,
                )
            }

            // 3-Tab Segmented Water-Droplet Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (tab in TesterDrawerTab.entries) {
                    val selected = tab == activeTab
                    LiquidGlassPillButton(
                        label = tab.labelZh,
                        selected = selected,
                        modifier = Modifier.weight(1f),
                        verticalPadding = 6.dp,
                        horizontalPadding = 8.dp,
                        onClick = { onSelectTab(tab) },
                    )
                }
            }

            when (activeTab) {
                TesterDrawerTab.VISION -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (showColorAnnotatedPreview) {
                                "框选检出与测距验证"
                            } else {
                                "3×3 Sobel 高对比放大镜"
                            },
                            style = typo.labelMedium,
                            color = SolclairPalette.textPearl,
                        )
                        LiquidGlassPillButton(
                            label = if (showColorAnnotatedPreview) "切Sobel镜" else "切框选图",
                            verticalPadding = 5.dp,
                            horizontalPadding = 10.dp,
                            onClick = onTogglePreviewKind,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.58f)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Color(0x550D1422))
                            .border(1.2.dp, SolclairPalette.rimPearlBright, RoundedCornerShape(15.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = if (showColorAnnotatedPreview) annotatedCameraBitmap else magnifierBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "空间检出画面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = "指向目标触发局部放大镜预览",
                                style = typo.bodySmall,
                                color = SolclairPalette.textSoftMist,
                            )
                        }
                    }

                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth().weight(0.42f),
                        cornerRadius = 16.dp,
                        borderWidth = 1.1.dp,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "安全区 · 高差 · 电报语音",
                                    style = typo.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = SolclairPalette.textChampagne,
                                )
                                LiquidGlassPillButton(
                                    label = "下一场景",
                                    verticalPadding = 4.dp,
                                    horizontalPadding = 9.dp,
                                    onClick = {
                                        if (sourceMode != PicoInputSourceMode.VIDEO_3D_SCENE) {
                                            onSelectSourceMode(PicoInputSourceMode.VIDEO_3D_SCENE)
                                        } else {
                                            onCycleVideoScene()
                                        }
                                    },
                                )
                            }

                            val safeSummary = if (state.walkableOverlay.isVisible) {
                                val d = "${(state.walkableOverlay.safeClearanceM * 10f).roundToInt() / 10f}m"
                                val elev = state.elevationMarkers.firstOrNull()?.labelZh ?: "路面平整"
                                "可通行区 $d · $elev"
                            } else {
                                "正在扫描地面安全走廊"
                            }

                            Text(
                                text = safeSummary,
                                style = typo.bodySmall,
                                color = SolclairPalette.mintBadgeDot,
                            )
                            Text(
                                text = "电报语音：“${state.lastAnnouncement}”",
                                style = typo.bodySmall,
                                color = SolclairPalette.textPearl,
                            )
                        }
                    }
                }

                TesterDrawerTab.AMAP -> {
                    val nav = state.navigationTelemetry
                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        cornerRadius = 18.dp,
                        tone = LiquidGlassTone.SKY_MINT_ACTIVE,
                        borderWidth = 1.25.dp,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "手机高德步行导航伴侣 (支持语音直达)",
                                style = typo.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = SolclairPalette.textChampagne,
                            )
                            Text(
                                text = "状态：${nav.state.labelZh}",
                                style = typo.labelMedium,
                                color = SolclairPalette.mintBadgeDot,
                            )
                            val safeUrlDisplay = nav.companionUrl?.substringBefore("?")?.let { "$it (局域网配对就绪)" } ?: "监听 :8765..."
                            Text(
                                text = "伴侣地址：$safeUrlDisplay",
                                style = typo.bodySmall,
                                color = SolclairPalette.textPearl,
                            )

                            LiquidGlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 14.dp,
                                tone = LiquidGlassTone.NEUTRAL_FROST,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = "目的地：${nav.destinationName ?: "中关村地铁站A口"}",
                                        style = typo.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = SolclairPalette.textPearl,
                                    )
                                    Text(
                                        text = "转向：${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM} 米 ${nav.maneuver.labelZh} · 剩余 ${nav.remainingTotalM} 米",
                                        style = typo.labelLarge,
                                        color = SolclairPalette.mintBadgeDot,
                                    )
                                    Text(
                                        text = "支持直接说：“见晴 导航去地铁站” 或 “停止导航”",
                                        style = typo.bodySmall,
                                        color = SolclairPalette.textSoftMist,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            val active = nav.state == NavigationConnectionState.SIMULATED_ROUTING ||
                                nav.state == NavigationConnectionState.AMAP_ROUTING
                            LiquidGlassPillButton(
                                label = if (active) "停止高德步行导航" else "启动高德步行路线 (中关村地铁站A口)",
                                selected = active,
                                tone = if (active) LiquidGlassTone.DAWN_GOLD_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = onToggleSimAmap,
                            )
                        }
                    }
                }

                TesterDrawerTab.DEBUG -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = "全语音操控（唤醒词“见晴” + 手柄 X/Y/A/B 直说）：",
                            style = typo.labelMedium,
                            color = SolclairPalette.textChampagne,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LiquidGlassPillButton(
                                label = "按键直说",
                                selected = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE,
                                tone = LiquidGlassTone.CORAL_ALERT,
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = onTriggerVoicePtt,
                            )
                            LiquidGlassPillButton(
                                label = "“见晴 弱视泡沫”",
                                modifier = Modifier.weight(1.15f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("见晴切换到弱视泡沫") },
                            )
                            LiquidGlassPillButton(
                                label = "“见晴 路况”",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("见晴前方什么情况") },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LiquidGlassPillButton(
                                label = "“见晴 找楼梯”",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("见晴找楼梯") },
                            )
                            LiquidGlassPillButton(
                                label = "“见晴 放大四倍”",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("见晴放大四倍") },
                            )
                        }

                        Text(
                            text = "数据源与场景：",
                            style = typo.labelMedium,
                            color = SolclairPalette.textChampagne,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            for (mode in PicoInputSourceMode.entries) {
                                LiquidGlassPillButton(
                                    label = mode.labelZh,
                                    selected = mode == sourceMode,
                                    modifier = Modifier.weight(1f),
                                    verticalPadding = 6.dp,
                                    horizontalPadding = 6.dp,
                                    onClick = { onSelectSourceMode(mode) },
                                )
                            }
                        }

                        if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                LiquidGlassPillButton(
                                    label = activeVideoScene.titleZh,
                                    modifier = Modifier.weight(1.4f),
                                    verticalPadding = 6.dp,
                                    onClick = onCycleVideoScene,
                                )
                                LiquidGlassPillButton(
                                    label = if (videoAutoPoint) "指向OCR:开" else "指向OCR:关",
                                    selected = videoAutoPoint,
                                    modifier = Modifier.weight(0.9f),
                                    verticalPadding = 6.dp,
                                    onClick = onToggleVideoAutoPoint,
                                )
                            }
                        } else if (sourceMode == PicoInputSourceMode.SIMULATED_ROOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                LiquidGlassPillButton(
                                    label = simPointingMode.labelZh,
                                    modifier = Modifier.weight(1.1f),
                                    verticalPadding = 6.dp,
                                    onClick = onCycleSimPointing,
                                )
                                LiquidGlassPillButton(
                                    label = if (simApproachActive) "停逼近" else "高危逼近",
                                    selected = simApproachActive,
                                    modifier = Modifier.weight(0.9f),
                                    verticalPadding = 6.dp,
                                    onClick = onToggleSimApproach,
                                )
                                LiquidGlassPillButton(
                                    label = "手柄:${simControllerMode.name}",
                                    modifier = Modifier.weight(0.95f),
                                    verticalPadding = 6.dp,
                                    onClick = onCycleSimController,
                                )
                                LiquidGlassPillButton(
                                    label = "画质:${simImageQuality.name}",
                                    modifier = Modifier.weight(0.9f),
                                    verticalPadding = 6.dp,
                                    onClick = onCycleSimQuality,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LiquidGlassPillButton(
                                label = "声学:${state.acousticProfile.displayNameZh}",
                                modifier = Modifier.weight(1.25f),
                                verticalPadding = 6.dp,
                                onClick = onCycleAcousticProfile,
                            )
                            LiquidGlassPillButton(
                                label = if (state.voiceMuted) "静音" else "声音开",
                                selected = !state.voiceMuted,
                                modifier = Modifier.weight(0.75f),
                                verticalPadding = 6.dp,
                                onClick = onToggleMute,
                            )
                            LiquidGlassPillButton(
                                label = if (state.enhancementConfig.enableLightPerceptionBlocks) "微光翼:开" else "微光翼",
                                selected = state.enhancementConfig.enableLightPerceptionBlocks,
                                modifier = Modifier.weight(0.9f),
                                verticalPadding = 6.dp,
                                onClick = onToggleLightBlocks,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LiquidGlassPillButton(
                                label = "临床色:${state.enhancementConfig.clinicalProfile.shortTagZh}",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = onCycleContrast,
                            )
                            val tag = if (cloudConfigured) "云已配" else "离线优先"
                            LiquidGlassPillButton(
                                label = if (state.recognitionMode == RecognitionMode.OFFLINE_ONLY) "AI:离线" else "AI:$tag",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = onToggleRecognitionMode,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hasMicrophonePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, PicoSensingAdapter.PERMISSION_RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

private fun requestMicrophonePermissionIfNeeded(context: Context) {
    val activity = context.findActivity() ?: return
    if (!hasMicrophonePermission(activity)) {
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(PicoSensingAdapter.PERMISSION_RECORD_AUDIO),
            2027,
        )
    }
}

private fun requestSpatialPermissionsIfNeeded(context: Context) {
    val activity = context.findActivity() ?: return
    val needed = listOf(
        PicoSensingAdapter.PERMISSION_SPATIAL_DATA,
        PicoSensingAdapter.PERMISSION_HAND_TRACKING,
        PicoSensingAdapter.PERMISSION_CAMERA,
        PicoSensingAdapter.PERMISSION_RECORD_AUDIO,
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
