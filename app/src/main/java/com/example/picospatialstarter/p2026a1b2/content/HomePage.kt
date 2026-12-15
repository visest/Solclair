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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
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
 * Full Space Mixed-Reality Stage entry for Solclair (`com.visest.solclair`).
 *
 * Implements Approved Scheme 1 (`水滴灵动液态玻璃 · Optical Water-Droplet Liquid Glass`):
 * 1. **Real Backdrop-Refracted Optical Liquid Glass**: Downscaled Gaussian-blurred live camera refraction
 *    with clear crystal frost, curved water-droplet top meniscus, and sliding warm-champagne active droplets.
 * 2. **4-Mode Assist Architecture**:
 *    - `健全视界` (`SIGHTED`): Clean L-corner bracket selection frames, zero center circle, walkable safe
 *      corridor carpet, amber curb elevation warnings, and live rangefinder telemetry in the top capsule.
 *    - `弱视泡沫` (`LOW_VISION`): 74% darkened surroundings + strictly regular rounded-rectangle geometric
 *      blocks filled inside with high-luminance volumetric cloud-mist & foam texture.
 *    - `重度压黑` (`SEVERE_DARK`): 88% dark-isolation dome + regular luminous foam blocks + optional 3 Hz
 *      photosensitive-safe peripheral light-perception wings.
 *    - `全盲听触` (`TOTALLY_BLIND`): 4-tier 440–1046 Hz 3D HRTF spatial sonar + dual-controller directional
 *      haptic pulses + ultra-terse telegraph TTS.
 * 3. **Immediate Hands-Free Full-App Voice Control**: Always-on `"澄明"` wake word upon app entry + PICO
 *    Controller `X / Y / A / B` Push-To-Talk button + UI voice droplet.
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
        "video_signs_ocr", "low_vision" -> RenderedVideoScene.SCENE3_INDOOR_SIGNS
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
    val initialUserTier = when (launchPreset) {
        "dark_isolation", "video_crowd_dark", "blender_crowd_dark", "ultra_light_wings" ->
            AssistUserTier.SEVERE_DARK
        "low_vision", "low_vision_minimal", "detail_3_lowvision_ocr", "detail_3_lowvision_foam" ->
            AssistUserTier.LOW_VISION
        "blind_mode", "detail_5_blind_sonar", "detail_5_voice_sonar" ->
            AssistUserTier.TOTALLY_BLIND
        else -> AssistUserTier.SIGHTED
    }

    var sourceMode by remember { mutableStateOf(initialSourceMode) }
    var activeVideoScene by remember { mutableStateOf(initialVideoScene) }
    var videoAutoPoint by remember {
        mutableStateOf(
            launchPreset == "video_signs_ocr" ||
                launchPreset == "video_2d_objects" ||
                launchPreset == "low_vision" ||
                launchPreset == "detail_3_lowvision_ocr",
        )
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

    // Optional launch voice command execution (also powers detail_5_voice_sonar preset)
    LaunchedEffect(initialVoiceCommand, launchPreset) {
        val voiceToRun = when {
            initialVoiceCommand.isNotBlank() -> initialVoiceCommand
            launchPreset == "detail_5_voice_sonar" -> "澄明播报前方路况"
            else -> ""
        }
        if (voiceToRun.isNotEmpty()) {
            delay(550L)
            orchestrator.submitVoiceTranscript(voiceToRun, VoiceTriggerSource.WAKE_WORD)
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
            delay(180L)
            step = (step + 1) % 36
            cloudBreathRad = (step / 36f) * (2f * PI.toFloat())
            if (uiState.enhancementConfig.enableLightPerceptionBlocks) {
                slowPulseBrightPhase = !slowPulseBrightPhase
            } else {
                slowPulseBrightPhase = true
            }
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
    val showSemanticCallout = !showPeripheralLightWings &&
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

                // Low-Vision darkens surroundings by 74% so luminous cloud-foam blocks pop immediately;
                // Severe Dark darkens by 90% (preserving 88%+ dark isolation).
                val dimOverlayAlpha = when {
                    uiState.userTier == AssistUserTier.SEVERE_DARK ||
                        uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION ->
                        uiState.enhancementConfig.backgroundDimAlpha.coerceIn(0.86f, 0.92f)
                    uiState.userTier == AssistUserTier.LOW_VISION -> 0.74f
                    else -> 0f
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

                        // 2. Non-essential background darkening in Low-Vision Foam & Severe Dark modes
                        if (dimOverlayAlpha > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF060A13).copy(alpha = dimOverlayAlpha)),
                            )
                        }

                        // 3. Spatial Overlay: Safe Walkable Corridor + Curb Elevation Strips + Brackets / Foam Blocks
                        if (uiState.trackingHealth != TrackingHealth.LOST) {
                            SolclairSpatialSceneOverlay(
                                userTier = uiState.userTier,
                                hazards = uiState.hazards,
                                detections = uiState.salient2DDetections,
                                pointingTarget = uiState.pointingTarget,
                                walkableOverlay = uiState.walkableOverlay,
                                elevationMarkers = uiState.elevationMarkers,
                                rangefinder = uiState.rangefinder,
                                sourceFrameAspect = srcFrameAspect,
                                breathPhaseRad = cloudBreathRad,
                            )
                        }

                        // 4. Scheme 1 Top Dynamic Optical Liquid Glass Capsule
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 60.dp, start = 76.dp, end = 76.dp),
                        ) {
                            Scheme1TopDynamicCapsule(
                                state = uiState,
                                activeVideoScene = activeVideoScene,
                                sourceMode = sourceMode,
                                onVoicePillClick = {
                                    if (!hasMicrophonePermission(context)) {
                                        requestMicrophonePermissionIfNeeded(context)
                                    }
                                    orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                },
                            )
                        }

                        // 5. Compact Left Optical Liquid Glass OCR / Sobel Magnifier Callout (only when pointing)
                        if (showSemanticCallout) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 20.dp, bottom = 36.dp)
                                    .width(388.dp)
                                    .height(142.dp),
                            ) {
                                LiquidGlassSemanticCalloutCard(
                                    state = effectiveCalloutState,
                                    magnifierBitmap = magnifierBitmap,
                                    slowPulseBrightPhase = slowPulseBrightPhase,
                                )
                            }
                        }

                        // 6. Collapsible Right Optical Liquid Glass Inspector Drawer (folded by default)
                        if (showTesterDrawer) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 96.dp, top = 112.dp, bottom = 104.dp)
                                    .width(336.dp)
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
                            }
                        }

                        // 7. Scheme 1 Floating Water-Droplet Bottom Pill Dock
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 48.dp, start = 68.dp, end = 68.dp),
                        ) {
                            Scheme1WaterDropletDock(
                                state = uiState,
                                drawerExpanded = showTesterDrawer,
                                videoAutoPoint = videoAutoPoint,
                                onSelectTier = { tier ->
                                    orchestrator.setUserTier(tier)
                                    if (tier == AssistUserTier.LOW_VISION || tier == AssistUserTier.SEVERE_DARK) {
                                        drawerExpanded = false
                                    }
                                },
                                onTriggerVoicePtt = {
                                    if (!hasMicrophonePermission(context)) {
                                        requestMicrophonePermissionIfNeeded(context)
                                    }
                                    orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
                                },
                                onToggleRangefinder = { orchestrator.toggleRangefinder() },
                                onMarkRangeWidth = { orchestrator.markRangefinderWidthPoint() },
                                onCycleSceneQuick = {
                                    if (sourceMode != PicoInputSourceMode.VIDEO_3D_SCENE) {
                                        sourceMode = PicoInputSourceMode.VIDEO_3D_SCENE
                                    } else {
                                        activeVideoScene = videoSceneInput.cycleScene()
                                    }
                                },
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
                                onToggleLightWings = { orchestrator.toggleLightPerceptionMode() },
                                onSpeakBlindBrief = { orchestrator.speakImmediateSceneBrief() },
                                onToggleAmapQuick = {
                                    navGateway.toggleSimulatedWalkingRoute()
                                    if (uiState.userTier == AssistUserTier.SIGHTED && !drawerExpanded) {
                                        activeTab = TesterDrawerTab.AMAP
                                    }
                                    if (uiState.userTier == AssistUserTier.TOTALLY_BLIND) {
                                        orchestrator.speakImmediateSceneBrief(prefix = "步行导航")
                                    }
                                },
                                onToggleDrawer = { drawerExpanded = !drawerExpanded },
                            )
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
 * Scheme 1 Top Dynamic Optical Liquid Glass Capsule (`顶部灵动水滴胶囊`):
 * Compact, airy, centered capsule leaving peripheral upper FOV unobstructed while presenting
 * live rangefinder/sonar telemetry and live hands-free voice control status.
 */
@Composable
private fun Scheme1TopDynamicCapsule(
    state: AssistUiState,
    activeVideoScene: RenderedVideoScene,
    sourceMode: PicoInputSourceMode,
    onVoicePillClick: () -> Unit,
) {
    val typo = PicoTheme.typography
    val primary = state.primaryHazard
    val topSign = state.salient2DDetections.firstOrNull()
    val nav = state.navigationTelemetry
    val navActive = nav.state == NavigationConnectionState.AMAP_ROUTING ||
        nav.state == NavigationConnectionState.SIMULATED_ROUTING
    val voice = state.voiceTelemetry
    val voiceActivelyListening = voice.state == VoiceListeningState.PTT_ACTIVE ||
        voice.state == VoiceListeningState.COMMAND_WINDOW

    LiquidGlassSurface(
        modifier = Modifier
            .widthIn(min = 520.dp, max = 880.dp)
            .height(44.dp),
        cornerRadius = 22.dp,
        tone = LiquidGlassTone.NEUTRAL_FROST,
        borderWidth = 1.45.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left Brand Droplet Anchor
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(SolclairPalette.goldBadgeDot),
                )
                Text(
                    text = "Solclair",
                    style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = SolclairPalette.textChampagne,
                )
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(Color(0x40FFFFFF)),
            )

            // Center Telemetry adapted to the active AssistUserTier
            val centerSummary = when (state.userTier) {
                AssistUserTier.LOW_VISION,
                AssistUserTier.SEVERE_DARK,
                -> {
                    when {
                        primary != null -> {
                            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
                            val dStr = "${(primary.distanceM * 10f).roundToInt() / 10f}m"
                            "✦ $dir $dStr ${primary.label ?: primary.semantic.displayNameZh}"
                        }
                        topSign != null -> {
                            val dStr = topSign.estimatedDistanceM?.let { " ${(it * 10f).roundToInt() / 10f}m" }.orEmpty()
                            "✦ ${topSign.category.displayNameZh}$dStr"
                        }
                        state.walkableOverlay.isVisible ->
                            "✦ 安全步道畅通 ${(state.walkableOverlay.safeClearanceM * 10f).roundToInt() / 10f}m"
                        else -> "✦ 规则云雾高明度增强中"
                    }
                }

                AssistUserTier.TOTALLY_BLIND -> {
                    val pitchHz = primary?.let {
                        FeedbackEvent.SpatialBeep.defaultPitchForDistance(it.distanceM, it.risk)
                    } ?: 440
                    val lLv = state.hapticTelemetry.leftLevel
                    val rLv = state.hapticTelemetry.rightLevel
                    "♪ 声呐 ${pitchHz}Hz · 触觉 L$lLv/R$rLv · “${state.lastAnnouncement}”"
                }

                AssistUserTier.SIGHTED -> {
                    val rf = state.rangefinder
                    if (rf.enabled && rf.slantDistanceM != null && rf.horizontalClearanceM != null) {
                        val sStr = "${(rf.slantDistanceM!! * 100f).roundToInt() / 100f} m"
                        val cStr = "${(rf.horizontalClearanceM!! * 10f).roundToInt() / 10f} m"
                        val spanTag = rf.measuredSpanM?.let { sp ->
                            val wStr = "${(sp * 100f).roundToInt() / 100f} m"
                            if (rf.isSpanPassable == true) " · 净宽 $wStr(可通行)" else " · 净宽 $wStr(窄道)"
                        } ?: if (rf.anchorA != null) " · 已钉A点" else ""
                        "测距 $sStr · 净空 $cStr$spanTag"
                    } else if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                        "空间感知 · ${activeVideoScene.titleZh.substringAfter(": ").trim()}"
                    } else {
                        "空间感知 · ${state.sourceName}"
                    }
                }
            }

            Text(
                text = centerSummary,
                style = typo.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = SolclairPalette.textPearl,
            )

            // Contextual Signal or Navigation Turn Micro-Droplet
            val statusChipText = when {
                navActive -> "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM}m ${nav.maneuver.labelZh}"
                topSign != null && state.userTier == AssistUserTier.SIGHTED -> {
                    val d = topSign.estimatedDistanceM?.let { " ${(it * 10f).roundToInt() / 10f}m" }.orEmpty()
                    "${topSign.category.displayNameZh}$d"
                }
                state.elevationMarkers.isNotEmpty() && state.userTier == AssistUserTier.SIGHTED ->
                    "高差 ${state.elevationMarkers.first().heightDeltaCm}cm"
                else -> null
            }
            if (statusChipText != null) {
                val isRedAlert = topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
                    topSign?.category == VisualSignCategory.SIGN_NO_ENTRY
                LiquidGlassSurface(
                    cornerRadius = 14.dp,
                    tone = when {
                        navActive -> LiquidGlassTone.SKY_MINT_ACTIVE
                        isRedAlert -> LiquidGlassTone.CORAL_ALERT
                        else -> LiquidGlassTone.DAWN_GOLD_ACTIVE
                    },
                    borderWidth = 1.0.dp,
                ) {
                    Text(
                        text = statusChipText,
                        style = typo.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = SolclairPalette.textPearl,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            // Live Hands-Free Voice Status Droplet Pill
            val voiceLabel = when {
                voiceActivelyListening -> "🎙 聆听指令中..."
                !voice.lastActionSummaryZh.isNullOrBlank() -> "🎙 ${voice.lastActionSummaryZh}"
                else -> "🎙 “澄明”待命"
            }
            LiquidGlassPillButton(
                label = voiceLabel,
                selected = voiceActivelyListening || !voice.lastActionSummaryZh.isNullOrBlank(),
                tone = when {
                    voiceActivelyListening -> LiquidGlassTone.CORAL_ALERT
                    !voice.lastActionSummaryZh.isNullOrBlank() -> LiquidGlassTone.SKY_MINT_ACTIVE
                    else -> LiquidGlassTone.NEUTRAL_FROST
                },
                leadingDotColor = if (voiceActivelyListening) {
                    SolclairPalette.coralBadgeDot
                } else {
                    SolclairPalette.mintBadgeDot
                },
                textStyle = typo.labelSmall,
                horizontalPadding = 10.dp,
                verticalPadding = 4.dp,
                cornerRadius = 15.dp,
                onClick = onVoicePillClick,
            )
        }
    }
}

/**
 * Scheme 1 Floating Water-Droplet Bottom Pill Dock (`底部水滴灵动胶囊坞`):
 * Combines the 4-tier sliding water-droplet switcher (`健全视界 / 弱视泡沫 / 重度压黑 / 全盲听触`)
 * with Push-To-Talk voice control (`🎙 语音`) and mode-specific ergonomic action droplets.
 */
@Composable
private fun Scheme1WaterDropletDock(
    state: AssistUiState,
    drawerExpanded: Boolean,
    videoAutoPoint: Boolean,
    onSelectTier: (AssistUserTier) -> Unit,
    onTriggerVoicePtt: () -> Unit,
    onToggleRangefinder: () -> Unit,
    onMarkRangeWidth: () -> Unit,
    onCycleSceneQuick: () -> Unit,
    onTogglePointingOcr: () -> Unit,
    onToggleLightWings: () -> Unit,
    onSpeakBlindBrief: () -> Unit,
    onToggleAmapQuick: () -> Unit,
    onToggleDrawer: () -> Unit,
) {
    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
    val pttActive = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW

    LiquidGlassSurface(
        cornerRadius = 28.dp,
        tone = LiquidGlassTone.NEUTRAL_FROST,
        borderWidth = 1.55.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: 4-Mode Water-Droplet Switcher (健全视界 | 弱视泡沫 | 重度压黑 | 全盲听触)
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tier in AssistUserTier.entries) {
                    val isSel = state.userTier == tier
                    val pillTone = when {
                        !isSel -> LiquidGlassTone.NEUTRAL_FROST
                        tier == AssistUserTier.TOTALLY_BLIND -> LiquidGlassTone.SKY_MINT_ACTIVE
                        tier == AssistUserTier.SEVERE_DARK -> LiquidGlassTone.CORAL_ALERT
                        else -> LiquidGlassTone.DAWN_GOLD_ACTIVE
                    }
                    LiquidGlassPillButton(
                        label = tier.labelZh,
                        selected = isSel,
                        tone = pillTone,
                        leadingDotColor = when {
                            !isSel -> null
                            tier == AssistUserTier.TOTALLY_BLIND -> SolclairPalette.mintBadgeDot
                            tier == AssistUserTier.SEVERE_DARK -> SolclairPalette.coralBadgeDot
                            else -> SolclairPalette.goldBadgeDot
                        },
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                        cornerRadius = 20.dp,
                        onClick = { onSelectTier(tier) },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(22.dp)
                    .background(Color(0x42FFFFFF)),
            )

            // Dedicated Push-To-Talk Voice Droplet (synced with PICO Controller X/Y/A/B)
            LiquidGlassPillButton(
                label = if (pttActive) "🎙 请说" else "🎙 语音",
                selected = pttActive,
                tone = if (pttActive) LiquidGlassTone.CORAL_ALERT else LiquidGlassTone.NEUTRAL_FROST,
                horizontalPadding = 12.dp,
                verticalPadding = 7.dp,
                cornerRadius = 20.dp,
                onClick = onTriggerVoicePtt,
            )

            // Right: Contextual Water-Droplet Action Pills
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (state.userTier) {
                    AssistUserTier.SIGHTED -> {
                        LiquidGlassPillButton(
                            label = if (state.rangefinder.enabled) "◎ 测距" else "◎ 测距:关",
                            selected = state.rangefinder.enabled,
                            tone = if (state.rangefinder.enabled) LiquidGlassTone.SKY_MINT_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
                            horizontalPadding = 11.dp,
                            verticalPadding = 7.dp,
                            onClick = onToggleRangefinder,
                        )
                        if (state.rangefinder.enabled) {
                            val widthLabel = when {
                                state.rangefinder.measuredSpanM != null -> "↔ 重测宽"
                                state.rangefinder.anchorA != null -> "↔ 钉B点"
                                else -> "↔ 测宽"
                            }
                            LiquidGlassPillButton(
                                label = widthLabel,
                                selected = state.rangefinder.anchorA != null,
                                horizontalPadding = 11.dp,
                                verticalPadding = 7.dp,
                                onClick = onMarkRangeWidth,
                            )
                        }
                        LiquidGlassPillButton(
                            label = if (navActive) "🧭 导航中" else "🧭 导航",
                            selected = navActive,
                            tone = if (navActive) LiquidGlassTone.SKY_MINT_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
                            horizontalPadding = 11.dp,
                            verticalPadding = 7.dp,
                            onClick = onToggleAmapQuick,
                        )
                        LiquidGlassPillButton(
                            label = "✦ 场景",
                            horizontalPadding = 11.dp,
                            verticalPadding = 7.dp,
                            onClick = onCycleSceneQuick,
                        )
                        LiquidGlassPillButton(
                            label = if (drawerExpanded) "收起 ×" else "≡ 检视",
                            selected = drawerExpanded,
                            horizontalPadding = 11.dp,
                            verticalPadding = 7.dp,
                            onClick = onToggleDrawer,
                        )
                    }

                    AssistUserTier.LOW_VISION -> {
                        LiquidGlassPillButton(
                            label = if (videoAutoPoint || state.pointingTarget != null) "🔍 放大识字:开" else "🔍 放大识字",
                            selected = videoAutoPoint || state.pointingTarget != null,
                            tone = if (videoAutoPoint || state.pointingTarget != null) {
                                LiquidGlassTone.SKY_MINT_ACTIVE
                            } else {
                                LiquidGlassTone.NEUTRAL_FROST
                            },
                            horizontalPadding = 14.dp,
                            verticalPadding = 7.dp,
                            onClick = onTogglePointingOcr,
                        )
                        LiquidGlassPillButton(
                            label = if (navActive) "🧭 导航中" else "🧭 导航",
                            selected = navActive,
                            tone = if (navActive) LiquidGlassTone.SKY_MINT_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
                            horizontalPadding = 13.dp,
                            verticalPadding = 7.dp,
                            onClick = onToggleAmapQuick,
                        )
                        LiquidGlassPillButton(
                            label = "✦ 场景",
                            horizontalPadding = 13.dp,
                            verticalPadding = 7.dp,
                            onClick = onCycleSceneQuick,
                        )
                    }

                    AssistUserTier.SEVERE_DARK -> {
                        LiquidGlassPillButton(
                            label = if (state.enhancementConfig.enableLightPerceptionBlocks) "☀ 微光翼:开" else "☀ 微光翼",
                            selected = state.enhancementConfig.enableLightPerceptionBlocks,
                            tone = if (state.enhancementConfig.enableLightPerceptionBlocks) {
                                LiquidGlassTone.DAWN_GOLD_ACTIVE
                            } else {
                                LiquidGlassTone.NEUTRAL_FROST
                            },
                            horizontalPadding = 14.dp,
                            verticalPadding = 7.dp,
                            onClick = onToggleLightWings,
                        )
                        LiquidGlassPillButton(
                            label = if (videoAutoPoint || state.pointingTarget != null) "🔍 识字:开" else "🔍 识字",
                            selected = videoAutoPoint || state.pointingTarget != null,
                            horizontalPadding = 13.dp,
                            verticalPadding = 7.dp,
                            onClick = onTogglePointingOcr,
                        )
                        LiquidGlassPillButton(
                            label = "✦ 场景",
                            horizontalPadding = 13.dp,
                            verticalPadding = 7.dp,
                            onClick = onCycleSceneQuick,
                        )
                    }

                    AssistUserTier.TOTALLY_BLIND -> {
                        LiquidGlassPillButton(
                            label = "🔊 播报路况",
                            selected = true,
                            tone = LiquidGlassTone.SKY_MINT_ACTIVE,
                            horizontalPadding = 14.dp,
                            verticalPadding = 7.dp,
                            onClick = onSpeakBlindBrief,
                        )
                        LiquidGlassPillButton(
                            label = if (videoAutoPoint) "📖 读字:开" else "📖 读字识物",
                            selected = videoAutoPoint,
                            horizontalPadding = 13.dp,
                            verticalPadding = 7.dp,
                            onClick = onTogglePointingOcr,
                        )
                        LiquidGlassPillButton(
                            label = if (navActive) "🧭 路线中" else "🧭 导航",
                            selected = navActive,
                            tone = if (navActive) LiquidGlassTone.SKY_MINT_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
                            horizontalPadding = 13.dp,
                            verticalPadding = 7.dp,
                            onClick = onToggleAmapQuick,
                        )
                        LiquidGlassPillButton(
                            label = "✦ 场景",
                            horizontalPadding = 11.dp,
                            verticalPadding = 7.dp,
                            onClick = onCycleSceneQuick,
                        )
                    }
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
                        text = "Solclair 空间感知检视窗",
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
                            Text(
                                text = "伴侣地址：${nav.companionUrl ?: "监听 :8765..."}",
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
                                        text = "支持直接说：“澄明 导航去地铁站” 或 “停止导航”",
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
                            text = "全语音操控（唤醒词“澄明” + 手柄 X/Y/A/B 直说）：",
                            style = typo.labelMedium,
                            color = SolclairPalette.textChampagne,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LiquidGlassPillButton(
                                label = "🎙 按键直说",
                                selected = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE,
                                tone = LiquidGlassTone.CORAL_ALERT,
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = onTriggerVoicePtt,
                            )
                            LiquidGlassPillButton(
                                label = "“澄明 弱视泡沫”",
                                modifier = Modifier.weight(1.15f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("澄明切换到弱视泡沫") },
                            )
                            LiquidGlassPillButton(
                                label = "“澄明 路况”",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("澄明前方什么情况") },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LiquidGlassPillButton(
                                label = "“澄明 读一下字”",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("澄明读一下文字") },
                            )
                            LiquidGlassPillButton(
                                label = "“澄明 去地铁站”",
                                modifier = Modifier.weight(1f),
                                verticalPadding = 6.dp,
                                onClick = { onSimulateVoiceCommand("澄明导航去中关村地铁站") },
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
                                label = "色系:${state.enhancementConfig.preset.displayNameZh}",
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
