package com.example.picospatialstarter.p2026a1b2.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.blindassist.adapter.ai.AmapCompanionNavigationGateway
import com.blindassist.adapter.ai.AndroidRenderedSimSensorInput
import com.blindassist.adapter.ai.CloudVlmConfig
import com.blindassist.adapter.ai.ImageFrameBitmapConverter
import com.blindassist.adapter.ai.MlKitOffline2DObjectBackend
import com.blindassist.adapter.ai.MlKitOfflineChineseOcrBackend
import com.blindassist.adapter.ai.OfflineSceneObjectBackend
import com.blindassist.adapter.ai.OpenAiCompatibleCloudVlmBackend
import com.blindassist.adapter.ai.RenderedVideoSceneSensorInput
import com.blindassist.adapter.pico.AndroidAudioFeedbackAdapter
import com.blindassist.adapter.pico.AndroidSpeechVoiceControlAdapter
import com.blindassist.adapter.pico.PeripheralLedArrayTelemetryAdapter
import com.blindassist.adapter.pico.PicoEnhancementRenderer
import com.blindassist.adapter.pico.PicoSensingAdapter
import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.HandMenuActionKind
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.obstacle.DefaultObstaclePerceptionEngine
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.feature.recognition.DefaultRecognitionRouter
import com.blindassist.feature.recognition.Visual2DSignRecognitionBackend
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.ReadingPlacement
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
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val ACCESSIBLE_DOCK_AUTO_HIDE_MS = 15_000L

/** Full Space Mixed stage. The camera plate, overlays and controls share one cropped viewport. */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val handControllerHaptic = LocalHandControllerHaptic.current
    val launchPreset = remember(context) {
        context.findActivity()?.intent?.getStringExtra("blind_assist_preset").orEmpty()
    }
    val presetSpec = remember(launchPreset) {
        resolveLaunchPreset(
            preset = launchPreset,
            isEmulator = isPicoEmulator(Build.DEVICE, Build.HARDWARE, Build.MODEL, Build.FINGERPRINT),
        )
    }

    var sourceMode by remember { mutableStateOf(presetSpec.sourceMode) }
    var activeVideoScene by remember { mutableStateOf(presetSpec.replay.scene) }
    var videoAutoPoint by remember { mutableStateOf(presetSpec.replay.autoPoint) }
    var biopticLensOpen by remember { mutableStateOf(presetSpec.biopticOpen) }
    var drawerExpanded by remember { mutableStateOf(presetSpec.drawerOpen) }
    var activeTab by remember { mutableStateOf(presetSpec.initialTab) }
    var showColorAnnotatedPreview by remember { mutableStateOf(true) }

    var simPointingMode by remember { mutableStateOf(presetSpec.simPointingMode) }
    var simApproachActive by remember { mutableStateOf(false) }
    val simImageQuality by remember { mutableStateOf(SimulatedImageQuality.NORMAL) }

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
            initialScene = presetSpec.replay.scene,
        ).apply {
            setControllerMode(ControllerMode.DUAL)
            setAutoPointAtSign(videoAutoPoint)
        }
    }

    val videoWithDepth = remember(videoSceneInput) { VideoDepthBackdrop(videoSceneInput) }
    val renderer = remember { PicoEnhancementRenderer() }
    val picoSensing = remember {
        PicoSensingAdapter(context.applicationContext).apply {
            meshAnchorListener = renderer
        }
    }
    val audioOutput = remember { AndroidAudioFeedbackAdapter(context.applicationContext) }
    val voiceControl = remember {
        AndroidSpeechVoiceControlAdapter(
            context.applicationContext,
            showAssistant = { context.findActivity()?.showAssist(android.os.Bundle()) == true },
            requestMicrophone = { requestMicrophonePermissionIfNeeded(context) },
        )
    }
    val speechPrefs = remember { context.getSharedPreferences("speech", Context.MODE_PRIVATE) }
    var startupVoiceHintEnabled by remember {
        mutableStateOf(speechPrefs.getBoolean("startupHintEnabled", true))
    }
    val ledArrayOutput = remember { PeripheralLedArrayTelemetryAdapter() }
    val navGateway = remember {
        AmapCompanionNavigationGateway(context.applicationContext).apply {
            startServer()
            if (presetSpec.startSimulatedAmap) {
                startSimulatedWalkingRoute(presetSpec.amapDestination)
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
            textLocator = mlKitOcrBackend,
        ).also { orch ->
            orch.setSpeechRatePercent(speechPrefs.getInt("ratePercent", 100), announce = false)
            orch.setUserTier(presetSpec.userTier)
            orch.updateEnhancementConfig { cfg ->
                cfg.copy(
                    showLowRiskContours = false,
                    enableLightPerceptionBlocks = presetSpec.enableLightBlocks,
                    biopticZoomFactor = presetSpec.biopticZoom ?: cfg.biopticZoomFactor,
                )
            }
        }
    }

    val uiState by orchestrator.uiState.collectAsState()
    LaunchedEffect(uiState.speechRatePercent) {
        speechPrefs.edit().putInt("ratePercent", uiState.speechRatePercent).apply()
    }

    val hostLifecycle = remember(context) { (context.findActivity() as? LifecycleOwner)?.lifecycle }
    var foreground by remember(hostLifecycle) {
        mutableStateOf(hostLifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != false)
    }
    DisposableEffect(hostLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> foreground = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    foreground = false
                    picoSensing.onControllerVoicePttPressed = null
                    picoSensing.onControllerMenuTogglePressed = null
                    picoSensing.onControllerMenuConfirmPressed = null
                    picoSensing.setControllerMenuOpen(false)
                    VoiceHardwareBridge.menuCaptureActive = false
                    orchestrator.setEyesFreeMenuOpen(false)
                    picoSensing.stopSensors(keepControllerButtonWatch = false)
                    orchestrator.stop()
                }
                else -> Unit
            }
        }
        hostLifecycle?.addObserver(observer)
        onDispose { hostLifecycle?.removeObserver(observer) }
    }

    var requestedSpatialAccess by remember { mutableStateOf(false) }

    LaunchedEffect(presetSpec) {
        val voiceToRun = presetSpec.initialVoiceCommand
        if (!voiceToRun.isNullOrEmpty()) {
            delay(550L)
            orchestrator.submitVoiceTranscript(voiceToRun, VoiceTriggerSource.WAKE_WORD)
        }
    }

    // Spoken eyes-free onboarding hint (first launch full, subsequent launches brief, toggleable in settings).
    LaunchedEffect(foreground, presetSpec.suppressStartupHint) {
        if (!foreground || presetSpec.suppressStartupHint || !startupVoiceHintEnabled) return@LaunchedEffect
        delay(1_250L)
        val seen = speechPrefs.getBoolean("startupHintSeen", false)
        val prompt = if (!seen) {
            speechPrefs.edit().putBoolean("startupHintSeen", true).apply()
            "双手捏合或按 B 键打开菜单，单手捏合或按 A 键说话"
        } else {
            "双手捏合菜单，单手捏合说话"
        }
        orchestrator.announceUiControlFeedback(prompt)
    }

    // Smart headset screen brightness: default 100% max in Low-Vision / Severe-Dark dark backdrops,
    // system comfort on White-on-Black / Anti-Glare Soft / Sighted, and 15% power-save in Totally Blind.
    val hostActivity = remember(context) { context.findActivity() }
    LaunchedEffect(
        foreground,
        uiState.userTier,
        uiState.enhancementConfig.clinicalProfile,
        uiState.enhancementConfig.antiGlareSoftDisplay,
    ) {
        val win = hostActivity?.window ?: return@LaunchedEffect
        val targetBrightness = if (!foreground) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            resolveHeadsetScreenBrightness(
                tier = uiState.userTier,
                profile = uiState.enhancementConfig.clinicalProfile,
                antiGlareSoftDisplay = uiState.enhancementConfig.antiGlareSoftDisplay,
            )
        }
        val attrs = win.attributes
        if (attrs.screenBrightness != targetBrightness) {
            attrs.screenBrightness = targetBrightness
            win.attributes = attrs
        }
    }
    DisposableEffect(hostActivity) {
        onDispose {
            hostActivity?.window?.let { win ->
                val attrs = win.attributes
                if (attrs.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                    attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    win.attributes = attrs
                }
            }
        }
    }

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
            if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                activeVideoScene = videoSceneInput.cycleScene()
            }
        }
    }

    var spanAutoAnchored by remember { mutableStateOf(false) }
    LaunchedEffect(presetSpec, uiState.rangefinder.hasValidEcho) {
        val span = presetSpec.demoRangeSpan
        if (span != null && uiState.rangefinder.hasValidEcho && !spanAutoAnchored) {
            spanAutoAnchored = true
            orchestrator.pinRangefinderWidthSpan(pointA = span.first, pointB = span.second)
        }
    }

    DisposableEffect(voiceControl, orchestrator) {
        voiceControl.onSpeechReady = {
            val current = orchestrator.uiState.value
            if (!current.voiceMuted && current.acousticProfile != AcousticProfile.HAPTIC_ONLY &&
                current.primaryHazard?.risk != RiskLevel.CRITICAL && current.trackingHealth != TrackingHealth.LOST
            ) audioOutput.signalMicrophoneReady()
        }
        onDispose { voiceControl.onSpeechReady = null }
    }

    DisposableEffect(handControllerHaptic, audioOutput) {
        audioOutput.hapticHandler = { pulse ->
            val hapticType = HandControllerHapticType(
                level = pulse.level,
                frequency = pulse.frequencyHz,
                duration = pulse.durationMs,
            )
            when (pulse.target) {
                HapticTarget.LEFT -> handControllerHaptic.feedback(type = hapticType, handController = HandController.Left)
                HapticTarget.RIGHT -> handControllerHaptic.feedback(type = hapticType, handController = HandController.Right)
                HapticTarget.BOTH -> {
                    handControllerHaptic.feedback(type = hapticType, handController = HandController.Left)
                    handControllerHaptic.feedback(type = hapticType, handController = HandController.Right)
                }
            }
        }
        onDispose {
            audioOutput.hapticHandler = null
        }
    }

    var slowPulseBrightPhase by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(167L) // Safe 3.0 Hz half-period
            val needsSafe3HzPulse = uiState.userTier == AssistUserTier.LOW_VISION ||
                uiState.userTier == AssistUserTier.SEVERE_DARK ||
                uiState.enhancementConfig.enableLightPerceptionBlocks
            slowPulseBrightPhase = if (needsSafe3HzPulse) !slowPulseBrightPhase else true
        }
    }

    LaunchedEffect(sourceMode, foreground) {
        if (!foreground) return@LaunchedEffect
        picoSensing.startControllerButtonWatch()
        picoSensing.onControllerVoicePttPressed = { VoiceHardwareBridge.emitHardwarePtt() }
        picoSensing.onControllerMenuTogglePressed = { VoiceHardwareBridge.emitMenuToggle() }
        picoSensing.onControllerMenuConfirmPressed = { VoiceHardwareBridge.emitMenuConfirm() }
        renderer.setVideoBackdropProjectionActive(sourceMode != PicoInputSourceMode.PICO_HARDWARE)
        when (sourceMode) {
            PicoInputSourceMode.PICO_HARDWARE -> {
                if (!requestedSpatialAccess) {
                    requestedSpatialAccess = true
                    requestSpatialPermissionsIfNeeded(context)
                }
                picoSensing.startSensors()
                orchestrator.start(this, picoSensing)
            }
            PicoInputSourceMode.VIDEO_3D_SCENE -> {
                picoSensing.stopSensors(keepControllerButtonWatch = true)
                orchestrator.start(this, videoWithDepth)
            }
            PicoInputSourceMode.SIMULATED_ROOM -> {
                picoSensing.stopSensors(keepControllerButtonWatch = true)
                orchestrator.start(this, renderedSimInput)
            }
        }
    }

    LaunchedEffect(picoSensing, foreground) {
        if (foreground) picoSensing.speechRateSteps.collect { orchestrator.adjustSpeechRate(it) }
    }
    LaunchedEffect(picoSensing, foreground) {
        if (foreground) picoSensing.menuFocusSteps.collect { VoiceHardwareBridge.emitMenuMove(it) }
    }
    LaunchedEffect(picoSensing, foreground) {
        if (foreground) picoSensing.menuValueAdjustSteps.collect { VoiceHardwareBridge.emitMenuAdjust(it) }
    }

    LaunchedEffect(orchestrator, foreground) {
        if (!foreground) return@LaunchedEffect
        VoiceHardwareBridge.requests.collect { request ->
            if (SystemClock.elapsedRealtime() - request.elapsedMs > 8_000L) return@collect
            if (request.microphoneDenied) {
                if (!hasMicrophonePermission(context)) {
                    orchestrator.notifyMicrophoneDenied()
                    voiceControl.notifyPermissionChanged()
                }
                return@collect
            }
            val query = request.query
            if (query == null || query.trim() in listOf("见晴", "你好见晴", "小晴")) {
                if (hasMicrophonePermission(context)) {
                    orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.CONTROLLER_PTT)
                } else requestMicrophonePermissionIfNeeded(context)
            } else {
                withTimeoutOrNull(1_400L) {
                    orchestrator.uiState.first { it.latestCameraFrame != null || it.hasFreshEnvironmentFrame }
                }
                orchestrator.submitVoiceTranscript(query, VoiceTriggerSource.SCREEN_PTT)
            }
        }
    }

    val isFoamDarkTier = uiState.userTier == AssistUserTier.LOW_VISION ||
        uiState.userTier == AssistUserTier.SEVERE_DARK
    var foamDockRevealed by remember { mutableStateOf(presetSpec.dockRevealed) }
    var controllerFocusActive by remember { mutableStateOf(presetSpec.controllerMenuFocused) }
    var focusedRotorIndex by remember { mutableIntStateOf(0) }
    var foamDockTouchEpoch by remember { mutableLongStateOf(0L) }

    // Sync hardware Trigger/Thumbstick & bare-hand two-hand pinch menu state whenever eyes-free menu is active.
    LaunchedEffect(controllerFocusActive, foamDockRevealed, isFoamDarkTier) {
        val active = controllerFocusActive && (!isFoamDarkTier || foamDockRevealed)
        picoSensing.setControllerMenuOpen(active)
        VoiceHardwareBridge.menuCaptureActive = active
        orchestrator.setEyesFreeMenuOpen(active)
    }

    // 15-second inactivity auto-hide for eyes-free menu; resets on every interaction.
    LaunchedEffect(isFoamDarkTier, foamDockRevealed, controllerFocusActive, foamDockTouchEpoch, uiState.voiceTelemetry.state) {
        val listening = uiState.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
            uiState.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW
        if (!isFoamDarkTier) {
            foamDockRevealed = false
            if (controllerFocusActive && !listening) {
                delay(ACCESSIBLE_DOCK_AUTO_HIDE_MS)
                controllerFocusActive = false
            }
        } else if (foamDockRevealed && !listening) {
            delay(ACCESSIBLE_DOCK_AUTO_HIDE_MS)
            foamDockRevealed = false
            controllerFocusActive = false
        }
    }

    var observedMenuEpoch by remember { mutableLongStateOf(0L) }
    LaunchedEffect(uiState.voiceMenuRequestEpoch) {
        if (uiState.voiceMenuRequestEpoch > observedMenuEpoch) {
            observedMenuEpoch = uiState.voiceMenuRequestEpoch
            val open = uiState.voiceRequestedMenuOpen == true
            if (isFoamDarkTier) {
                foamDockRevealed = open
                controllerFocusActive = open
            } else {
                controllerFocusActive = open
            }
            if (open) {
                focusedRotorIndex = 0
                foamDockTouchEpoch += 1L
            }
        }
    }

    val rawAndroidBitmap = remember(uiState.latestCameraFrame, sourceMode, drawerExpanded, uiState.enhancementConfig.lowVisionSubType) {
        val needPixels = sourceMode != PicoInputSourceMode.PICO_HARDWARE || drawerExpanded ||
            uiState.enhancementConfig.lowVisionSubType == LowVisionSubType.TUNNEL_VISION_MINIFY
        uiState.latestCameraFrame?.takeIf { needPixels }?.let { ImageFrameBitmapConverter.toBitmap(it) }
    }
    val rawCameraBitmap: ImageBitmap? = remember(rawAndroidBitmap) { rawAndroidBitmap?.asImageBitmap() }
    val blurredAndroidBitmap = remember(uiState.latestCameraFrame, sourceMode) {
        uiState.latestCameraFrame?.takeIf { sourceMode != PicoInputSourceMode.PICO_HARDWARE }
            ?.let { ImageFrameBitmapConverter.toBlurredBackdropBitmap(it) }
    }
    val exposureDepth = remember(uiState.latestCameraFrame, sourceMode, uiState.userTier) {
        if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE &&
            (uiState.userTier == AssistUserTier.LOW_VISION || uiState.userTier == AssistUserTier.SEVERE_DARK)
        ) videoWithDepth.matching(uiState.latestCameraFrame?.stamp)?.asExposureDepth() else null
    }

    val needsAnnotations = drawerExpanded && activeTab == TesterDrawerTab.VISION && showColorAnnotatedPreview
    val annotatedCameraBitmap: ImageBitmap? = remember(
        needsAnnotations, uiState.latestCameraFrame, uiState.salient2DDetections, uiState.pointingTarget?.roi, uiState.hazards,
    ) {
        uiState.latestCameraFrame?.takeIf { needsAnnotations }?.let { frame ->
            ImageFrameBitmapConverter.toAnnotatedBitmap(
                frame = frame,
                detections = uiState.salient2DDetections,
                pointingRoi = uiState.pointingTarget?.roi,
                hazards = uiState.hazards,
            ).asImageBitmap()
        }
    }
    val magnifierBitmap: ImageBitmap? = remember(uiState.magnifierFrame, uiState.userTier) {
        uiState.magnifierFrame?.takeIf { uiState.userTier == AssistUserTier.SIGHTED }
            ?.let { ImageFrameBitmapConverter.toBitmap(it).asImageBitmap() }
    }
    val readingPixels = remember(uiState.readingWindow?.enlargedPixels) {
        uiState.readingWindow?.enlargedPixels?.let { ImageFrameBitmapConverter.toBitmap(it).asImageBitmap() }
    }
    val biopticBitmap: ImageBitmap? = remember(uiState.biopticFrame, biopticLensOpen) {
        uiState.biopticFrame?.takeIf { biopticLensOpen }?.let { ImageFrameBitmapConverter.toBitmap(it).asImageBitmap() }
    }
    val srcFrameAspect = remember(uiState.latestCameraFrame?.width, uiState.latestCameraFrame?.height) {
        val f = uiState.latestCameraFrame
        if (f != null && f.height > 0) f.width.toFloat() / f.height.toFloat() else 4f / 3f
    }

    val liveImage = uiState.latestCameraFrame?.takeIf {
        foreground && sourceMode == PicoInputSourceMode.PICO_HARDWARE && isFoamDarkTier &&
            uiState.registration?.camera != null && uiState.trackingHealth != TrackingHealth.LOST
    }
    val liveGlass = if (liveImage != null) {
        var lighting by remember { mutableStateOf<GlassExposure?>(null) }
        val camera = uiState.registration?.camera
        LaunchedEffect(liveImage.stamp, camera) {
            if (camera != null) lighting = withContext(Dispatchers.Default) {
                GlassExposure(
                    liveImage.stamp, camera, ImageFrameBitmapConverter.toGlassDetail(liveImage),
                    ImageFrameBitmapConverter.toBlurredBackdropBitmap(liveImage),
                )
            }
        }
        lighting?.takeIf {
            it.stamp.worldEpoch == liveImage.stamp.worldEpoch &&
                liveImage.stamp.timeNs - it.stamp.timeNs in 0L..250_000_000L
        }
    } else null

    val showTesterDrawer = !isFoamDarkTier && drawerExpanded
    val showPeripheralLightWings = uiState.enhancementConfig.enableLightPerceptionBlocks &&
        (uiState.userTier == AssistUserTier.SEVERE_DARK ||
            uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION)

    val canShowCallout = foreground && uiState.userTier == AssistUserTier.SIGHTED &&
        uiState.trackingHealth != TrackingHealth.LOST && !showPeripheralLightWings
    val rawPointingCallout = canShowCallout && (uiState.pointingTarget?.isLocked == true ||
        (uiState.lastRecognition?.isError == false && videoAutoPoint))
    var latchedCalloutState by remember(canShowCallout, sourceMode, uiState.latestCameraFrame?.stamp?.worldEpoch) {
        mutableStateOf<AssistUiState?>(null)
    }
    if (rawPointingCallout) {
        SideEffect {
            latchedCalloutState = AssistUiState(
                enhancementConfig = uiState.enhancementConfig, userTier = uiState.userTier,
                lastRecognition = uiState.lastRecognition, lastAnnouncement = uiState.lastAnnouncement,
                pointingTarget = uiState.pointingTarget, salient2DDetections = uiState.salient2DDetections,
                lightPerceptionGrid = uiState.lightPerceptionGrid,
            )
        }
    } else if (latchedCalloutState != null) {
        LaunchedEffect(Unit) {
            delay(2_000L)
            latchedCalloutState = null
        }
    }
    LaunchedEffect(biopticLensOpen, uiState.enhancementConfig.enableMagnifierViewport) {
        orchestrator.setBiopticVisible(biopticLensOpen && uiState.enhancementConfig.enableMagnifierViewport)
    }
    LaunchedEffect(biopticLensOpen, uiState.trackingHealth, uiState.vorMotionSuppressed) {
        if (biopticLensOpen) {
            if (uiState.trackingHealth != TrackingHealth.LOST && !uiState.vorMotionSuppressed) delay(4_500L)
            biopticLensOpen = false
        }
    }
    val showBiopticWindow = isFoamDarkTier && uiState.readingWindow == null &&
        uiState.trackingHealth != TrackingHealth.LOST && !uiState.vorMotionSuppressed && biopticBitmap != null &&
        uiState.enhancementConfig.lowVisionSubType != LowVisionSubType.TUNNEL_VISION_MINIFY &&
        biopticLensOpen
    val showSemanticCallout = canShowCallout && !showBiopticWindow &&
        (rawPointingCallout || latchedCalloutState != null)
    val effectiveCalloutState = if (rawPointingCallout) uiState else (latchedCalloutState ?: uiState)

    val triggerPttAction: () -> Unit = {
        if (hasMicrophonePermission(context)) {
            orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
        } else requestMicrophonePermissionIfNeeded(context)
    }

    val keepDockAlive: () -> Unit = {
        foamDockTouchEpoch += 1L
    }
    val onSelectTierAction: (AssistUserTier) -> Unit = { tier ->
        keepDockAlive()
        orchestrator.setUserTier(tier)
        if (tier == AssistUserTier.LOW_VISION || tier == AssistUserTier.SEVERE_DARK) {
            drawerExpanded = false
            if (controllerFocusActive) foamDockRevealed = true
        } else {
            foamDockRevealed = false
            if (tier == AssistUserTier.SIGHTED) biopticLensOpen = false
        }
    }
    val onRangeAction: () -> Unit = {
        keepDockAlive()
        if (!uiState.rangefinder.enabled) {
            orchestrator.setRangefinderEnabled(true)
        } else if (uiState.rangefinder.hitPointWorld != null && uiState.rangefinder.measuredSpanM == null) {
            orchestrator.markRangefinderWidthPoint()
        } else {
            orchestrator.toggleRangefinder()
        }
    }
    val onToggleAmapQuick: () -> Unit = {
        keepDockAlive()
        navGateway.toggleSimulatedWalkingRoute()
        if (uiState.userTier == AssistUserTier.TOTALLY_BLIND) {
            orchestrator.speakImmediateSceneBrief(prefix = "步行导航")
        } else if (!drawerExpanded) {
            activeTab = TesterDrawerTab.AMAP
        }
    }
    val onCycleImpairmentSim: () -> Unit = {
        keepDockAlive()
        orchestrator.cycleVisionImpairmentSim()
    }
    val onToggleDrawer: () -> Unit = {
        keepDockAlive()
        drawerExpanded = !drawerExpanded
    }
    val onStepTierAction: (Int) -> AssistUserTier = { delta ->
        keepDockAlive()
        val next = orchestrator.stepUserTier(delta)
        if (next == AssistUserTier.LOW_VISION || next == AssistUserTier.SEVERE_DARK) {
            drawerExpanded = false
            if (controllerFocusActive) foamDockRevealed = true
        } else {
            foamDockRevealed = false
            if (next == AssistUserTier.SIGHTED) biopticLensOpen = false
        }
        next
    }
    val onCycleBiopticWithPrompt: () -> String = {
        keepDockAlive()
        if (!biopticLensOpen) {
            biopticLensOpen = true
            videoAutoPoint = true
            videoSceneInput.setAutoPointAtSign(true)
            "双焦点放大${uiState.enhancementConfig.biopticZoomFactor}倍"
        } else {
            val curZ = uiState.enhancementConfig.biopticZoomFactor
            if (curZ < 6) {
                orchestrator.cycleBiopticZoomFactor()
                "双焦点放大${orchestrator.uiState.value.enhancementConfig.biopticZoomFactor}倍"
            } else {
                orchestrator.setBiopticZoomFactor(2)
                biopticLensOpen = false
                videoAutoPoint = false
                videoSceneInput.setAutoPointAtSign(false)
                "放大窗已关"
            }
        }
    }
    val onStepBiopticWithPrompt: (Int) -> String = { delta ->
        keepDockAlive()
        val tiers = listOf(0, 2, 4, 6)
        val curLevel = if (!biopticLensOpen) 0 else when {
            uiState.enhancementConfig.biopticZoomFactor >= 5 -> 6
            uiState.enhancementConfig.biopticZoomFactor >= 3 -> 4
            else -> 2
        }
        val curIdx = tiers.indexOf(curLevel).coerceAtLeast(0)
        val nextLevel = tiers[(curIdx + delta.coerceIn(-1, 1)).coerceIn(0, tiers.lastIndex)]
        if (nextLevel == 0) {
            biopticLensOpen = false
            videoAutoPoint = false
            videoSceneInput.setAutoPointAtSign(false)
            "放大窗已关"
        } else {
            orchestrator.setBiopticZoomFactor(nextLevel)
            biopticLensOpen = true
            videoAutoPoint = true
            videoSceneInput.setAutoPointAtSign(true)
            "双焦点放大${nextLevel}倍"
        }
    }
    val onToggleOrCycleBioptic: () -> Unit = {
        onCycleBiopticWithPrompt()
    }
    val onCycleClinicalColor: () -> Unit = {
        keepDockAlive()
        orchestrator.cycleClinicalColorProfile()
    }
    val onCycleSubType: () -> Unit = {
        keepDockAlive()
        orchestrator.cycleLowVisionSubType()
    }
    val onCycleTargetSearch: () -> Unit = {
        keepDockAlive()
        orchestrator.cycleTargetSearchCategory()
    }
    val onToggleLightWings: () -> Unit = {
        keepDockAlive()
        orchestrator.toggleLightPerceptionMode()
    }
    val onSpeakBrief: () -> Unit = {
        keepDockAlive()
        orchestrator.speakImmediateSceneBrief()
    }
    val onTogglePointingOcr: () -> Unit = {
        keepDockAlive()
        if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
            videoAutoPoint = !videoAutoPoint
            videoSceneInput.setAutoPointAtSign(videoAutoPoint)
        } else {
            val next = if (simPointingMode == SimulatedPointingMode.OFF) {
                SimulatedPointingMode.POINT_TEXT_OCR
            } else SimulatedPointingMode.OFF
            simPointingMode = next
            simulatedInput.setPointingMode(next)
        }
    }
    val onTriggerVoiceFromDock: () -> Unit = {
        keepDockAlive()
        triggerPttAction()
    }

    val rotorItems = buildEyesFreeRotorItems(
        state = uiState,
        drawerExpanded = showTesterDrawer,
        biopticOpen = showBiopticWindow,
        onStepTier = onStepTierAction,
        onCycleSensitivity = {
            keepDockAlive()
            orchestrator.cycleObstacleSensitivity()
        },
        onStepSensitivity = { delta ->
            keepDockAlive()
            orchestrator.stepObstacleSensitivity(delta)
        },
        onCycleDimming = {
            keepDockAlive()
            orchestrator.cycleDimmingGlarePreset()
        },
        onStepDimming = { delta ->
            keepDockAlive()
            orchestrator.stepDimmingGlarePreset(delta)
        },
        onStepClinicalColor = { delta ->
            keepDockAlive()
            orchestrator.stepClinicalColorProfile(delta)
        },
        onCycleBioptic = onCycleBiopticWithPrompt,
        onStepBioptic = onStepBiopticWithPrompt,
        onAdjustSpeechRate = { delta ->
            keepDockAlive()
            orchestrator.adjustSpeechRate(delta)
        },
        onSpeakBrief = onSpeakBrief,
        onToggleAmapQuick = {
            val wasActive = uiState.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
                uiState.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
            onToggleAmapQuick()
            if (uiState.userTier == AssistUserTier.TOTALLY_BLIND) null
            else if (wasActive) "步行导航已停" else "模拟导航已开"
        },
        onRangeAction = {
            val wasOn = uiState.rangefinder.enabled
            onRangeAction()
            if (wasOn) "已更新测距" else "测距已开"
        },
        onCycleImpairmentSim = {
            onCycleImpairmentSim()
            orchestrator.uiState.value.visionImpairmentSim.labelZh
        },
        onToggleDrawer = {
            onToggleDrawer()
            if (drawerExpanded) "检视已展开" else "检视已收起"
        },
        onTriggerVoicePtt = onTriggerVoiceFromDock,
    )
    val latestRotorItems by rememberUpdatedState(rotorItems)
    val latestIsFoamTier by rememberUpdatedState(isFoamDarkTier)

    val dispatchEyesFreeMenuEvent: (VoiceHardwareBridge.MenuEvent) -> Unit = { event ->
        val items = latestRotorItems
        if (items.isNotEmpty()) {
            when (event) {
                VoiceHardwareBridge.MenuEvent.Toggle -> {
                    if (latestIsFoamTier) {
                        val opening = !(foamDockRevealed && controllerFocusActive)
                        foamDockRevealed = opening
                        controllerFocusActive = opening
                        if (opening) {
                            focusedRotorIndex = focusedRotorIndex.coerceIn(0, items.lastIndex)
                            foamDockTouchEpoch += 1L
                            orchestrator.announceUiControlFeedback(
                                "控制已打开，${items[focusedRotorIndex].spokenLabelZh}",
                                hapticConfirm = true,
                            )
                        } else {
                            orchestrator.announceUiControlFeedback("控制已收起", hapticConfirm = true)
                        }
                    } else {
                        val entering = !controllerFocusActive
                        controllerFocusActive = entering
                        if (entering) {
                            focusedRotorIndex = focusedRotorIndex.coerceIn(0, items.lastIndex)
                            foamDockTouchEpoch += 1L
                            orchestrator.announceUiControlFeedback(
                                "控制已打开，${items[focusedRotorIndex].spokenLabelZh}",
                                hapticConfirm = true,
                            )
                        } else {
                            orchestrator.announceUiControlFeedback("控制已收起", hapticConfirm = true)
                        }
                    }
                }
                is VoiceHardwareBridge.MenuEvent.Move -> {
                    val menuVisible = if (latestIsFoamTier) foamDockRevealed && controllerFocusActive else controllerFocusActive
                    if (menuVisible) {
                        focusedRotorIndex = wrapMenuFocusIndex(focusedRotorIndex, event.delta, items.size)
                        foamDockTouchEpoch += 1L
                        orchestrator.announceUiControlFeedback(
                            items[focusedRotorIndex].spokenLabelZh,
                            hapticConfirm = true,
                        )
                    }
                }
                is VoiceHardwareBridge.MenuEvent.AdjustValue -> {
                    val menuVisible = if (latestIsFoamTier) foamDockRevealed && controllerFocusActive else controllerFocusActive
                    if (menuVisible) {
                        val target = items[focusedRotorIndex.coerceIn(0, items.lastIndex)]
                        foamDockTouchEpoch += 1L
                        val reply = target.onStepValue?.invoke(event.delta) ?: target.onConfirm()
                        orchestrator.announceUiControlFeedback(reply.orEmpty(), hapticConfirm = true)
                    }
                }
                VoiceHardwareBridge.MenuEvent.Confirm -> {
                    val menuVisible = if (latestIsFoamTier) foamDockRevealed && controllerFocusActive else controllerFocusActive
                    if (menuVisible) {
                        val target = items[focusedRotorIndex.coerceIn(0, items.lastIndex)]
                        foamDockTouchEpoch += 1L
                        val reply = target.onConfirm()
                        orchestrator.announceUiControlFeedback(reply.orEmpty(), hapticConfirm = true)
                    }
                }
            }
        }
    }
    val latestDispatchMenu by rememberUpdatedState(dispatchEyesFreeMenuEvent)

    LaunchedEffect(orchestrator, foreground) {
        if (!foreground) return@LaunchedEffect
        VoiceHardwareBridge.menuEvents.collect { event ->
            latestDispatchMenu(event)
        }
    }
    LaunchedEffect(orchestrator, foreground) {
        if (!foreground) return@LaunchedEffect
        orchestrator.handMenuActions.collect { action ->
            val evt = when (action.kind) {
                HandMenuActionKind.TOGGLE -> VoiceHardwareBridge.MenuEvent.Toggle
                HandMenuActionKind.STEP_ITEM -> VoiceHardwareBridge.MenuEvent.Move(action.delta)
                HandMenuActionKind.STEP_VALUE -> VoiceHardwareBridge.MenuEvent.AdjustValue(action.delta)
                HandMenuActionKind.CONFIRM -> VoiceHardwareBridge.MenuEvent.Confirm
            }
            latestDispatchMenu(evt)
        }
    }

    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val sceneBackdropEntity = remember { Entity() }
    val readingEntity = remember { Entity() }
    var readingLayout by remember { mutableStateOf<ReadingPanelLayout?>(null) }
    val presentReading: (ReadingPanelLayout?) -> Unit = remember { { placement -> readingLayout = placement } }
    val leftGlowWingEntity = remember { Entity() }
    val rightGlowWingEntity = remember { Entity() }

    val units = LocalPhysicalLengthConverter.current
    val panelWidthM = units.dpToLength(1120.dp, LengthUnit.Meters) * 8.68f
    val panelHeightM = units.dpToLength(630.dp, LengthUnit.Meters) * 8.68f
    LaunchedEffect(sourceMode, panelWidthM, panelHeightM, foreground) {
        if (!foreground || sourceMode != PicoInputSourceMode.PICO_HARDWARE) return@LaunchedEffect
        picoSensing.updateViewport(panelWidthM, panelHeightM, 2.55f)
        val identity = Transform()
        while (isActive) {
            withFrameNanos {
                if (cameraAnchor.scene == null) return@withFrameNanos
                val world = cameraAnchor.convertTransformTo(identity, null)
                val p = world.position
                val q = world.quaternion
                val position = Vec3(p.x, p.y, p.z)
                val rotation = Quat(q.x, q.y, q.z, q.w)
                picoSensing.updateHeadPose(Pose(position, rotation))
                renderer.updateHeadCenter(position)
                val panel = SpatialMath.add(position, SpatialMath.rotate(rotation, Vec3(0f, 0f, -2.55f)))
                sceneBackdropEntity.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(panel.x, panel.y, panel.z))
                    setQuaternion(q)
                }
            }
        }
    }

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
            runCatching { readingEntity.destroy() }
            runCatching { leftGlowWingEntity.destroy() }
            runCatching { rightGlowWingEntity.destroy() }
            runCatching { cameraAnchor.destroy() }
        }
    }

    val controls = Modifier.pointerInput(picoSensing) {
        var pressed = false
        try {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                    if (down != pressed) {
                        pressed = down
                        picoSensing.setPanelPressed(down)
                    }
                }
            }
        } finally {
            if (pressed) picoSensing.setPanelPressed(false)
        }
    }

    val severeDesaturateFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.25f) })
    }

    val sceneBackdropComponent = attachmentPanelComponent(size = panelSize(1120.dp, 630.dp)) {
        val panelView = LocalView.current
        DisposableEffect(panelView) {
            val listener = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
                VoiceHardwareBridge.handleKeyEvent(event)
            }
            ViewCompat.addOnUnhandledKeyEventListener(panelView, listener)
            onDispose { ViewCompat.removeOnUnhandledKeyEventListener(panelView, listener) }
        }
        PicoTheme {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val rootWpx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                var cueBounds by remember { mutableStateOf(Rect.Zero) }
                val recordCueBounds: (Rect) -> Unit = { cueBounds = it }
                val rootHpx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val clinicalProfile = uiState.enhancementConfig.clinicalProfile
                val subType = uiState.enhancementConfig.lowVisionSubType
                val isSevereDark = uiState.userTier == AssistUserTier.SEVERE_DARK ||
                    uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION

                val explicitDimPreset = uiState.enhancementConfig.dimmingPreset
                val dimOverlayAlpha = when {
                    isFoamDarkTier && explicitDimPreset != null ->
                        if (clinicalProfile.isLightBackdrop) maxOf(explicitDimPreset.dimAlpha, 0.76f) else explicitDimPreset.dimAlpha
                    isSevereDark ->
                        maxOf(uiState.enhancementConfig.backgroundDimAlpha, 0.95f).coerceIn(0.94f, 0.96f)
                    uiState.userTier == AssistUserTier.LOW_VISION ->
                        if (clinicalProfile.isLightBackdrop) 0.82f else 0.75f
                    uiState.targetSearchCategory != null -> 0.76f
                    else -> 0f
                }
                val backdropVeilColor = when {
                    isFoamDarkTier && clinicalProfile == ClinicalColorProfile.BLACK_ON_WHITE ->
                        Color(0xFFF3F5F8).copy(alpha = dimOverlayAlpha)
                    isFoamDarkTier && clinicalProfile == ClinicalColorProfile.YELLOW_ON_NAVY ->
                        Color(0xFF040E24).copy(alpha = dimOverlayAlpha)
                    else ->
                        Color(0xFF040811).copy(alpha = dimOverlayAlpha)
                }

                val isSimulatedBackdrop = sourceMode != PicoInputSourceMode.PICO_HARDWARE
                val glassView = uiState.registration?.viewport
                val backdropState = remember(
                    liveGlass, glassView, rawAndroidBitmap, blurredAndroidBitmap, exposureDepth,
                    rootWpx, rootHpx, dimOverlayAlpha, isSimulatedBackdrop,
                ) {
                    OpticalGlassBackdropState(
                        sharpAndroidBitmap = if (isSimulatedBackdrop) rawAndroidBitmap else null,
                        blurredAndroidBitmap = if (isSimulatedBackdrop) blurredAndroidBitmap else null,
                        depthTexture = exposureDepth,
                        rootWidthPx = rootWpx,
                        rootHeightPx = rootHpx,
                        ambientDarkenAlpha = dimOverlayAlpha,
                        registeredGlass = liveGlass?.onPlane(glassView, 2.55f),
                    )
                }

                val surface = uiState.readingWindow?.surface
                val displayView = uiState.registration?.viewport
                val attach = if (isSimulatedBackdrop || surface == null || displayView == null) null else
                    presentReading.takeIf { -ImageSpace.local(displayView.pose, surface.point).z in .50f..6f }
                CompositionLocalProvider(
                    LocalOpticalGlassBackdrop provides backdropState,
                    LocalReadingPanel provides attach,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (isSimulatedBackdrop && rawCameraBitmap != null) {
                            Image(
                                bitmap = rawCameraBitmap,
                                contentDescription = "MR空间实景画面",
                                contentScale = ContentScale.Crop,
                                colorFilter = if (isSevereDark) severeDesaturateFilter else null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        if (isSimulatedBackdrop && dimOverlayAlpha > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(backdropVeilColor),
                            )
                        }

                        if (uiState.trackingHealth != TrackingHealth.LOST) {
                            val registration = uiState.registration
                            val viewport = registration?.viewport
                            val camera = registration?.camera
                            val displayHazards = if (viewport == null) uiState.hazards else uiState.hazards.map { h ->
                                h.copy(imageRoi = ImageSpace.projectBox(viewport, MeshBoxSummary(h.id, h.worldPosition, h.size)))
                            }
                            val displaySigns = if (registration == null) uiState.salient2DDetections else {
                                uiState.salient2DDetections.mapNotNull { det ->
                                    if (viewport == null || camera == null) null else
                                        ImageSpace.mapBearing(det.roi, camera, viewport)?.let { det.copy(roi = it) }
                                }
                            }
                            SolclairSpatialSceneOverlay(
                                userTier = uiState.userTier,
                                clinicalProfile = clinicalProfile,
                                lowVisionSubType = subType,
                                targetSearchCategory = uiState.targetSearchCategory,
                                hazards = displayHazards,
                                detections = displaySigns,
                                pointingTarget = uiState.pointingTarget?.takeIf { isSimulatedBackdrop },
                                walkableOverlay = uiState.walkableOverlay,
                                elevationMarkers = uiState.elevationMarkers,
                                depthEdgeSegments = uiState.depthEdgeSegments,
                                rangefinder = uiState.rangefinder,
                                rangeView = uiState.rangeView,
                                cameraHazards = when {
                                    registration == null -> uiState.hazards
                                    camera == null || subType != LowVisionSubType.TUNNEL_VISION_MINIFY -> emptyList()
                                    else -> uiState.hazards.map { h ->
                                        h.copy(imageRoi = ImageSpace.projectBox(camera, MeshBoxSummary(h.id, h.worldPosition, h.size)))
                                    }
                                },
                                cameraSigns = uiState.salient2DDetections,
                                rawCameraBitmap = rawCameraBitmap,
                                passthroughVeil = if (!isSimulatedBackdrop &&
                                    uiState.viewerMode != DisplayViewerMode.SEVERE_DARK_ISOLATION
                                ) backdropVeilColor else Color.Transparent,
                                slowPulseBrightPhase = slowPulseBrightPhase,
                                sourceFrameAspect = if (viewport == null) srcFrameAspect else rootWpx / rootHpx,
                                readingWindow = uiState.readingWindow,
                                readingPixels = readingPixels,
                                zoom = uiState.enhancementConfig.biopticZoomFactor,
                                worldGeometry = !isSimulatedBackdrop,
                                shellDepth = if (viewport == null && exposureDepth != null) {
                                    videoWithDepth.matching(uiState.latestCameraFrame?.stamp)
                                } else null,
                                topCueBounds = cueBounds,
                                occludedLeftCalloutOpen = showSemanticCallout,
                                occludedRightDrawerOpen = showTesterDrawer,
                                occludedBiopticOpen = showBiopticWindow,
                            )
                        }

                        if (uiState.visionImpairmentSim != VisionImpairmentSimMode.OFF) {
                            ClinicalImpairmentSimulationOverlay(simMode = uiState.visionImpairmentSim)
                        }

                        if (showBiopticWindow) {
                            val prlOffsetX = if (subType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) 185.dp else 0.dp
                            BiopticTelescopeFloatingWindow(
                                biopticBitmap = biopticBitmap,
                                zoomFactor = uiState.enhancementConfig.biopticZoomFactor,
                                vorMotionSuppressed = uiState.vorMotionSuppressed,
                                clinicalProfile = clinicalProfile,
                                lowVisionSubType = subType,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = AccessibleOrnament.lensTop)
                                    .offset(x = prlOffsetX),
                            )
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 32.dp),
                        ) {
                            if (isFoamDarkTier) {
                                ActiveAssistCue(uiState, !isSimulatedBackdrop, recordCueBounds)
                            } else {
                                MinimalistSpatialCuePill(
                                    state = uiState,
                                    biopticOpen = showBiopticWindow,
                                    onVoiceClick = triggerPttAction,
                                    onBoundsChanged = recordCueBounds,
                                )
                            }
                        }

                        if (showSemanticCallout) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 166.dp, bottom = 32.dp)
                                    .width(308.dp)
                                    .height(118.dp),
                            ) {
                                LiquidGlassSemanticCalloutCard(
                                    state = effectiveCalloutState,
                                    magnifierBitmap = magnifierBitmap,
                                    slowPulseBrightPhase = slowPulseBrightPhase,
                                )
                            }
                        }

                        if (showTesterDrawer) {
                            Box(
                                modifier = controls
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 166.dp)
                                    .width(272.dp)
                                    .height(336.dp),
                            ) {
                                LiquidGlassInspectorPopover(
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
                                    simApproachActive = simApproachActive,
                                    startupVoiceHintEnabled = startupVoiceHintEnabled,
                                    onSelectTab = { activeTab = it },
                                    onTogglePreviewKind = { showColorAnnotatedPreview = !showColorAnnotatedPreview },
                                    onSelectSourceMode = { sourceMode = it },
                                    onCycleVideoScene = { activeVideoScene = videoSceneInput.cycleScene() },
                                    onToggleVideoAutoPoint = {
                                        videoAutoPoint = !videoAutoPoint
                                        videoSceneInput.setAutoPointAtSign(videoAutoPoint)
                                    },
                                    onSimulateVoiceCommand = { cmd ->
                                        orchestrator.submitVoiceTranscript(cmd, VoiceTriggerSource.SCREEN_PTT)
                                    },
                                    onTriggerVoicePtt = triggerPttAction,
                                    onCycleAcousticProfile = { orchestrator.cycleAcousticProfile() },
                                    onAdjustSpeechRate = { orchestrator.adjustSpeechRate(it) },
                                    onToggleMute = { orchestrator.setVoiceMuted(!uiState.voiceMuted) },
                                    onToggleStartupVoiceHint = {
                                        val next = !startupVoiceHintEnabled
                                        startupVoiceHintEnabled = next
                                        speechPrefs.edit().putBoolean("startupHintEnabled", next).apply()
                                    },
                                    onCycleContrast = { orchestrator.cycleClinicalColorProfile() },
                                    onToggleRecognitionMode = {
                                        val next = if (uiState.recognitionMode == RecognitionMode.OFFLINE_ONLY) {
                                            RecognitionMode.HYBRID_CLOUD
                                        } else RecognitionMode.OFFLINE_ONLY
                                        orchestrator.setRecognitionMode(next)
                                    },
                                    onStartDestinationByName = { dest ->
                                        navGateway.startDestinationByName(dest)
                                    },
                                    onToggleSimAmap = { navGateway.toggleSimulatedWalkingRoute() },
                                    onCycleSimPointing = {
                                        val entries = SimulatedPointingMode.entries
                                        val next = entries[(entries.indexOf(simPointingMode) + 1) % entries.size]
                                        simPointingMode = next
                                        simulatedInput.setPointingMode(next)
                                    },
                                    onToggleSimApproach = {
                                        simApproachActive = !simApproachActive
                                        simulatedInput.setCriticalApproach(simApproachActive)
                                    },
                                )
                            }
                        }

                        // Low-vision tiers stay clutter-free by default; two-hand pinch, controller B/Y, or voice reveals the eyes-free menu & dock.
                        val eyesFreeMenuVisible = controllerFocusActive && (!isFoamDarkTier || foamDockRevealed)
                        if (!isFoamDarkTier || foamDockRevealed) {
                            val clampedRotorIdx = focusedRotorIndex.coerceIn(0, (rotorItems.size - 1).coerceAtLeast(0))
                            val activeRotor = rotorItems.getOrNull(clampedRotorIdx)?.takeIf { eyesFreeMenuVisible }
                            val activeDockFocus = activeRotor?.dockFocusIndex
                            Column(
                                modifier = controls
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 26.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                if (activeRotor != null) {
                                    EyesFreeMenuReadoutBanner(
                                        state = uiState,
                                        item = activeRotor,
                                        itemIndex = clampedRotorIdx,
                                        itemCount = rotorItems.size,
                                        onPrevItem = { latestDispatchMenu(VoiceHardwareBridge.MenuEvent.Move(-1)) },
                                        onNextItem = { latestDispatchMenu(VoiceHardwareBridge.MenuEvent.Move(1)) },
                                        onStepUp = { latestDispatchMenu(VoiceHardwareBridge.MenuEvent.AdjustValue(1)) },
                                        onStepDown = { latestDispatchMenu(VoiceHardwareBridge.MenuEvent.AdjustValue(-1)) },
                                        onConfirm = { latestDispatchMenu(VoiceHardwareBridge.MenuEvent.Confirm) },
                                    )
                                }
                                VisionOsJewelOrnamentDock(
                                    state = uiState,
                                    drawerExpanded = showTesterDrawer,
                                    biopticOpen = showBiopticWindow,
                                    videoAutoPoint = videoAutoPoint,
                                    focusedItemIndex = activeDockFocus,
                                    onSelectTier = onSelectTierAction,
                                    onRangeAction = onRangeAction,
                                    onToggleAmapQuick = onToggleAmapQuick,
                                    onCycleImpairmentSim = onCycleImpairmentSim,
                                    onToggleDrawer = onToggleDrawer,
                                    onToggleOrCycleBioptic = onToggleOrCycleBioptic,
                                    onCycleClinicalColor = onCycleClinicalColor,
                                    onCycleSubType = onCycleSubType,
                                    onCycleTargetSearch = onCycleTargetSearch,
                                    onToggleLightWings = onToggleLightWings,
                                    onSpeakBrief = onSpeakBrief,
                                    onTogglePointingOcr = onTogglePointingOcr,
                                    onTriggerVoicePtt = onTriggerVoiceFromDock,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val readingView = uiState.registration?.viewport
    val currentReading = uiState.readingWindow
    val sheet = readingLayout?.takeIf {
        foreground && sourceMode == PicoInputSourceMode.PICO_HARDWARE && currentReading != null &&
            currentReading.enlargedPixels.stamp == it.stamp && currentReading.surface == it.surface &&
            uiState.trackingHealth != TrackingHealth.LOST
    }
    val depthPanel = if (sheet?.surface != null && readingView != null) {
        ReadingPlacement.panel(readingView, sheet.surface.point, sheet.frame, 2.55f)?.takeIf { it.scale < 1f }
    } else null
    val readingComponent = attachmentPanelComponent(size = panelSize(336.dp, 160.dp)) {
        PicoTheme {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (sheet != null && depthPanel != null && readingView != null) {
                    val subview = ImageSpace.panelView(
                        readingView, ImageSpace.center(sheet.frame), 336f / 1120f, 160f / 630f,
                    )
                    val optical = with(LocalDensity.current) {
                        OpticalGlassBackdropState(
                            rootWidthPx = 336.dp.toPx(), rootHeightPx = 160.dp.toPx(),
                            ambientDarkenAlpha = if (uiState.userTier == AssistUserTier.SEVERE_DARK) {
                                maxOf(uiState.enhancementConfig.backgroundDimAlpha, 0.95f).coerceIn(.94f, .96f)
                            } else if (sheet.profile.isLightBackdrop) .82f else .75f,
                            registeredGlass = liveGlass?.onPlane(subview, depthPanel.scale * 2.55f),
                        )
                    }
                    CompositionLocalProvider(LocalOpticalGlassBackdrop provides optical) { ReadingPanel(sheet) }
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
            if (sourceMode != PicoInputSourceMode.PICO_HARDWARE) {
                sceneBackdropEntity.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(0f, 1.63f, -2.55f))
                    setQuaternion(com.pico.spatial.core.math.Quat(0f, 0f, 0f, 1f))
                    scaleVector = Vector3(8.68f, 8.68f, 1f)
                }
            }

            readingEntity.components[TransformComponent::class.java]?.apply {
                if (depthPanel != null && readingView != null) {
                    val p = depthPanel.position
                    val q = readingView.pose.rotation
                    val scale = 8.68f * depthPanel.scale
                    setPosition(Vector3(p.x, p.y, p.z))
                    setQuaternion(com.pico.spatial.core.math.Quat(q.x, q.y, q.z, q.w))
                    scaleVector = Vector3(scale, scale, 1f)
                } else setPosition(Vector3(0f, -40f, 8f))
            }

            leftGlowWingEntity.components[TransformComponent::class.java]?.apply {
                if (showPeripheralLightWings) {
                    setPosition(Vector3(-1.08f, 1.60f, -1.18f))
                    setQuaternion(com.pico.spatial.core.math.Quat(0f, 0.12f, 0f, 0.9928f))
                    scaleVector = Vector3(2.45f, 2.45f, 1f)
                } else setPosition(Vector3(0f, -40f, 8f))
            }
            rightGlowWingEntity.components[TransformComponent::class.java]?.apply {
                if (showPeripheralLightWings) {
                    setPosition(Vector3(1.08f, 1.60f, -1.18f))
                    setQuaternion(com.pico.spatial.core.math.Quat(0f, -0.12f, 0f, 0.9928f))
                    scaleVector = Vector3(2.45f, 2.45f, 1f)
                } else setPosition(Vector3(0f, -40f, 8f))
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

        readingEntity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -40f, 8f))
        readingEntity.components.set(readingComponent)
        content.addEntity(readingEntity)

        leftGlowWingEntity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -40f, 8f))
        leftGlowWingEntity.components.set(leftGlowWingComponent)
        content.addEntity(leftGlowWingEntity)

        rightGlowWingEntity.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -40f, 8f))
        rightGlowWingEntity.components.set(rightGlowWingComponent)
        content.addEntity(rightGlowWingEntity)
    }
}

private fun hasMicrophonePermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, PicoSensingAdapter.PERMISSION_RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

private fun requestMicrophonePermissionIfNeeded(context: Context) {
    val activity = context.findActivity() ?: run {
        VoiceHardwareBridge.microphoneDenied()
        return
    }
    if (!hasMicrophonePermission(activity)) {
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(PicoSensingAdapter.PERMISSION_RECORD_AUDIO),
            VoiceHardwareBridge.MICROPHONE_REQUEST,
        )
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
