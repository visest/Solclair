package com.example.picospatialstarter.p2026a1b2.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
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
import com.blindassist.adapter.ai.RenderedVideoScene
import com.blindassist.adapter.ai.RenderedVideoSceneSensorInput
import com.blindassist.adapter.pico.AndroidAudioFeedbackAdapter
import com.blindassist.adapter.pico.AndroidSpeechVoiceControlAdapter
import com.blindassist.adapter.pico.PeripheralLedArrayTelemetryAdapter
import com.blindassist.adapter.pico.PicoEnhancementRenderer
import com.blindassist.adapter.pico.PicoSensingAdapter
import com.blindassist.contracts.AssistUserTier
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
import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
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
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.ReadingPlacement
import com.blindassist.geometry.SpatialMath
import com.blindassist.contracts.MeshBoxSummary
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
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PicoInputSourceMode(val labelZh: String) {
    SIMULATED_ROOM("室内"),
    VIDEO_3D_SCENE("实景"),
    PICO_HARDWARE("真机"),
}

// SpaceOS can expose the headset's device name to an ARM app running on its x86 emulator.
internal fun isPicoEmulator(device: String, hardware: String, model: String, fingerprint: String): Boolean =
    device.startsWith("pico_spaceos_emulator_") ||
        (hardware == "ranchu" && (model == "swan_x86_64" || fingerprint.contains("/pico_spaceos_emulator_")))

private enum class TesterDrawerTab(val labelZh: String) {
    VISION("检视"),
    AMAP("导航"),
    DEBUG("设置"),
}

private fun AssistUserTier.shortOrnamentLabelZh(): String = when (this) {
    AssistUserTier.SIGHTED -> "健全"
    AssistUserTier.LOW_VISION -> "弱视"
    AssistUserTier.SEVERE_DARK -> "压黑"
    AssistUserTier.TOTALLY_BLIND -> "全盲"
}

internal data class ReplayPreset(val scene: RenderedVideoScene, val autoPoint: Boolean = false)

/** Viewer tiers share the crossing. Only explicit recognition demos inject pointing input. */
internal fun replayForPreset(preset: String): ReplayPreset = when (preset) {
    "video_signal" -> ReplayPreset(RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL)
    "video_workzone" -> ReplayPreset(RenderedVideoScene.SCENE2_WORKZONE_NO_ENTRY)
    "video_signs_ocr", "detail_4_clinical_bioptic" ->
        ReplayPreset(RenderedVideoScene.SCENE3_INDOOR_SIGNS, autoPoint = true)
    "video_2d_objects" -> ReplayPreset(RenderedVideoScene.SCENE4_REAL_2D_OBJECTS, autoPoint = true)
    "video_distractors" -> ReplayPreset(RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS)
    "video_crowd", "video_crowd_dark" -> ReplayPreset(RenderedVideoScene.SCENE6_DYNAMIC_CROWD)
    "blender_crowd", "blender_crowd_dark", "ultra_light_wings", "detail_2_crowd",
    "detail_2_sighted_crowd", "detail_5_blind_sonar", "detail_5_voice_sonar" ->
        ReplayPreset(RenderedVideoScene.SCENE8_BLENDER_CROWD)
    "detail_4_street_bioptic" -> ReplayPreset(RenderedVideoScene.SCENE8_BLENDER_CROWD, autoPoint = true)
    "solclair_entry" -> ReplayPreset(RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY)
    "detail_3_lowvision_ocr" -> ReplayPreset(RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY, autoPoint = true)
    else -> ReplayPreset(RenderedVideoScene.SCENE7_BLENDER_STREET)
}

/** Full Space Mixed stage. The camera plate, overlays and controls share one cropped viewport. */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val handControllerHaptic = LocalHandControllerHaptic.current
    val launchPreset = remember(context) {
        context.findActivity()?.intent?.getStringExtra("blind_assist_preset").orEmpty()
    }
    val initialSourceMode = when (launchPreset) {
        "sim_room", "ocr_led" -> PicoInputSourceMode.SIMULATED_ROOM
        "sighted_default", "low_vision", "low_vision_dock", "dark_isolation", "blind_mode", "ultra_light_wings", "solclair_entry",
        "video_signal", "video_workzone", "video_signs_ocr", "video_2d_objects", "video_distractors",
        "video_crowd", "video_crowd_dark", "blender_crowd", "blender_crowd_dark", "blender_street",
        "detail_1_sighted_street", "detail_2_crowd", "detail_2_sighted_crowd", "detail_3_lowvision_ocr",
        "detail_4_clinical_bioptic", "detail_4_street_bioptic", "detail_4_range_amap", "detail_5_blind_sonar",
        "detail_5_voice_sonar", "tester_amap", "tester_drawer_open", "rangefinder_span" -> PicoInputSourceMode.VIDEO_3D_SCENE
        else -> if (launchPreset.isEmpty() && isPicoEmulator(Build.DEVICE, Build.HARDWARE, Build.MODEL, Build.FINGERPRINT)) {
            PicoInputSourceMode.VIDEO_3D_SCENE
        } else PicoInputSourceMode.PICO_HARDWARE
    }
    val replay = remember(launchPreset) { replayForPreset(launchPreset) }
    val initialVideoScene = replay.scene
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
    var videoAutoPoint by remember { mutableStateOf(replay.autoPoint) }
    var biopticLensOpen by remember {
        mutableStateOf(
            launchPreset == "detail_4_clinical_bioptic" ||
                launchPreset == "detail_4_street_bioptic",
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
            if (launchPreset == "ocr_led") {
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
            // ACTION_ASSIST would also resolve to our own inbound assistant entry point.
            showAssistant = { context.findActivity()?.showAssist(android.os.Bundle()) == true },
            requestMicrophone = { requestMicrophonePermissionIfNeeded(context) },
        )
    }
    val speechPrefs = remember { context.getSharedPreferences("speech", Context.MODE_PRIVATE) }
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
            textLocator = mlKitOcrBackend,
        ).also { orch ->
            orch.setSpeechRatePercent(speechPrefs.getInt("ratePercent", 100), announce = false)
            orch.setUserTier(initialUserTier)
            orch.updateEnhancementConfig { cfg ->
                cfg.copy(
                    showLowRiskContours = false,
                    enableLightPerceptionBlocks = launchPreset == "ocr_led" ||
                        launchPreset == "dark_isolation" ||
                        launchPreset == "ultra_light_wings",
                    biopticZoomFactor = if (
                        launchPreset == "detail_4_clinical_bioptic" ||
                        launchPreset == "detail_4_street_bioptic"
                    ) {
                        4
                    } else {
                        cfg.biopticZoomFactor
                    },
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

    LaunchedEffect(launchPreset) {
        val voiceToRun = when {
            launchPreset == "detail_5_voice_sonar" -> "见晴播报前方路况"
            launchPreset == "detail_4_range_amap" -> "见晴导航去中关村地铁站"
            else -> ""
        }
        if (voiceToRun.isNotEmpty()) {
            delay(550L)
            orchestrator.submitVoiceTranscript(voiceToRun, VoiceTriggerSource.WAKE_WORD)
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
                // System assistants may deliver the command without a wake prefix on cold or warm starts.
                withTimeoutOrNull(1_400L) {
                    orchestrator.uiState.first { it.latestCameraFrame != null || it.hasFreshEnvironmentFrame }
                }
                orchestrator.submitVoiceTranscript(query, VoiceTriggerSource.SCREEN_PTT)
            }
        }
    }

    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val sceneBackdropEntity = remember { Entity() }
    val readingEntity = remember { Entity() }
    var readingLayout by remember { mutableStateOf<ReadingPanelLayout?>(null) }
    val presentReading: (ReadingPanelLayout?) -> Unit = remember {
        { placement -> readingLayout = placement }
    }
    val leftGlowWingEntity = remember { Entity() }
    val rightGlowWingEntity = remember { Entity() }

    // The live attachment follows the wearer. Replay keeps its original fixed stage coordinates.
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
                val panel = com.blindassist.geometry.SpatialMath.add(
                    position, com.blindassist.geometry.SpatialMath.rotate(rotation, Vec3(0f, 0f, -2.55f)),
                )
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

    val rawAndroidBitmap = remember(uiState.latestCameraFrame, sourceMode, drawerExpanded, uiState.enhancementConfig.lowVisionSubType) {
        val needPixels = sourceMode != PicoInputSourceMode.PICO_HARDWARE || drawerExpanded ||
            uiState.enhancementConfig.lowVisionSubType == LowVisionSubType.TUNNEL_VISION_MINIFY
        uiState.latestCameraFrame?.takeIf { needPixels }?.let { ImageFrameBitmapConverter.toBitmap(it) }
    }
    val rawCameraBitmap: ImageBitmap? = remember(rawAndroidBitmap) {
        rawAndroidBitmap?.asImageBitmap()
    }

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
        needsAnnotations,
        uiState.latestCameraFrame,
        uiState.salient2DDetections,
        uiState.pointingTarget?.roi,
        uiState.hazards,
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

    val magnifierBitmap: ImageBitmap? = remember(uiState.magnifierFrame) {
        uiState.magnifierFrame?.takeIf { uiState.userTier == AssistUserTier.SIGHTED }?.let { frame -> ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap() }
    }

    val readingPixels = remember(uiState.readingWindow?.enlargedPixels) {
        uiState.readingWindow?.enlargedPixels?.let { ImageFrameBitmapConverter.toBitmap(it).asImageBitmap() }
    }
    val biopticBitmap: ImageBitmap? = remember(uiState.biopticFrame, biopticLensOpen) {
        uiState.biopticFrame?.takeIf { biopticLensOpen }?.let { frame -> ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap() }
    }

    val srcFrameAspect = remember(uiState.latestCameraFrame?.width, uiState.latestCameraFrame?.height) {
        val f = uiState.latestCameraFrame
        if (f != null && f.height > 0) f.width.toFloat() / f.height.toFloat() else 4f / 3f
    }

    val isFoamDarkTier = uiState.userTier == AssistUserTier.LOW_VISION ||
        uiState.userTier == AssistUserTier.SEVERE_DARK
    var foamDockRevealed by remember { mutableStateOf(launchPreset == "low_vision_dock") }
    var foamDockTouchEpoch by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isFoamDarkTier, foamDockRevealed, foamDockTouchEpoch, uiState.voiceTelemetry.state) {
        val listening = uiState.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
            uiState.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW
        if (!isFoamDarkTier) {
            foamDockRevealed = false
        } else if (foamDockRevealed && !listening) {
            delay(8_000L)
            foamDockRevealed = false
        }
    }
    // Keep the camera texture separate from the binocular passthrough. Reuse
    // the prior sample only during the next short decode, never after permission loss.
    val liveImage = uiState.latestCameraFrame?.takeIf {
        foreground && sourceMode == PicoInputSourceMode.PICO_HARDWARE && isFoamDarkTier &&
            uiState.registration?.camera != null && uiState.trackingHealth != TrackingHealth.LOST
    }
    val liveGlass = if (liveImage != null) {
        var lighting by remember { mutableStateOf<GlassExposure?>(null) }
        val camera = uiState.registration?.camera
        LaunchedEffect(liveImage.stamp, camera) {
            if (camera != null) lighting = withContext(Dispatchers.Default) {
                GlassExposure(liveImage.stamp, camera, ImageFrameBitmapConverter.toGlassDetail(liveImage),
                    ImageFrameBitmapConverter.toBlurredBackdropBitmap(liveImage))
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
        // Hold just the short caption. Camera pixels and mesh snapshots belong to the live frame.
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

    val triggerPttAction = {
        if (hasMicrophonePermission(context)) {
            orchestrator.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
        } else requestMicrophonePermissionIfNeeded(context)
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

    val sceneBackdropComponent = attachmentPanelComponent(size = panelSize(1120.dp, 630.dp)) {
        PicoTheme {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val rootWpx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                var cueBounds by remember { mutableStateOf(Rect.Zero) }
                val recordCueBounds: (Rect) -> Unit = { cueBounds = it }
                val rootHpx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val clinicalProfile = uiState.enhancementConfig.clinicalProfile
                val subType = uiState.enhancementConfig.lowVisionSubType

                val dimOverlayAlpha = when {
                    uiState.userTier == AssistUserTier.SEVERE_DARK ||
                        uiState.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION ->
                        uiState.enhancementConfig.backgroundDimAlpha.coerceIn(0.88f, 0.92f)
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
                    liveGlass,
                    glassView,
                    rawAndroidBitmap,
                    blurredAndroidBitmap,
                    exposureDepth,
                    rootWpx,
                    rootHpx,
                    dimOverlayAlpha,
                    isSimulatedBackdrop,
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
                // A measured line owns one attachment. A bearing-only line stays in the overlay.
                val attach = if (isSimulatedBackdrop || surface == null || displayView == null) null else
                    presentReading.takeIf { -ImageSpace.local(displayView.pose, surface.point).z in .50f..6f }
                CompositionLocalProvider(
                    LocalOpticalGlassBackdrop provides backdropState,
                    LocalReadingPanel provides attach,
                ) {
                    val backdropTapInteraction = remember { MutableInteractionSource() }
                    val backdropTapModifier = if (isFoamDarkTier) {
                        Modifier.clickable(
                            interactionSource = backdropTapInteraction,
                            indication = null,
                            onClickLabel = if (foamDockRevealed) "收起控制栏" else "展开控制栏",
                        ) {
                            foamDockRevealed = !foamDockRevealed
                            foamDockTouchEpoch += 1L
                        }
                    } else {
                        Modifier
                    }
                    Box(modifier = Modifier.fillMaxSize().then(backdropTapModifier)) {
                        // Center-cropped playback uses the same transform as the depth and sign overlays.
                        if (isSimulatedBackdrop && rawCameraBitmap != null) {
                            Image(
                                bitmap = rawCameraBitmap,
                                contentDescription = "MR空间实景画面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        // The video shader restores target pixels from the unmodified frame.
                        // On optical passthrough the severe tier already has a world-space dome.
                        if (isSimulatedBackdrop && dimOverlayAlpha > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(backdropVeilColor),
                            )
                        }

                        // Stop drawing scene annotations on tracking loss.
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

                        // The bioptic lens retains its peripheral reading offset.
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

                        // Keep the single cue inside the visible frustum.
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

                        // 6. Compact Left Semantic Callout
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

                        // 7. Compact Floating VisionOS Spatial Popover Card (272×336 dp, high-transmittance crystal)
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
                                    onToggleSimApproach = {
                                        simApproachActive = !simApproachActive
                                        simulatedInput.setCriticalApproach(simApproachActive)
                                    },
                                )
                            }
                        }

                        // Low-vision tiers stay clutter-free by default and reveal the high-contrast dock on tap.
                        if (!isFoamDarkTier || foamDockRevealed) Box(
                            modifier = controls
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 32.dp),
                        ) {
                            val keepDockAlive = {
                                if (isFoamDarkTier) foamDockTouchEpoch += 1L
                            }
                            VisionOsJewelOrnamentDock(
                                state = uiState,
                                drawerExpanded = showTesterDrawer,
                                biopticOpen = showBiopticWindow,
                                videoAutoPoint = videoAutoPoint,
                                onSelectTier = { tier ->
                                    keepDockAlive()
                                    orchestrator.setUserTier(tier)
                                    if (tier == AssistUserTier.LOW_VISION || tier == AssistUserTier.SEVERE_DARK) {
                                        drawerExpanded = false
                                    } else {
                                        foamDockRevealed = false
                                        if (tier == AssistUserTier.SIGHTED) {
                                            biopticLensOpen = false
                                        }
                                    }
                                },
                                onRangeAction = {
                                    keepDockAlive()
                                    if (!uiState.rangefinder.enabled) {
                                        orchestrator.setRangefinderEnabled(true)
                                    } else if (uiState.rangefinder.hitPointWorld != null && uiState.rangefinder.measuredSpanM == null) {
                                        orchestrator.markRangefinderWidthPoint()
                                    } else {
                                        orchestrator.toggleRangefinder()
                                    }
                                },
                                onToggleAmapQuick = {
                                    keepDockAlive()
                                    navGateway.toggleSimulatedWalkingRoute()
                                    if (uiState.userTier == AssistUserTier.TOTALLY_BLIND) {
                                        orchestrator.speakImmediateSceneBrief(prefix = "步行导航")
                                    } else if (!drawerExpanded) {
                                        activeTab = TesterDrawerTab.AMAP
                                    }
                                },
                                onCycleImpairmentSim = {
                                    keepDockAlive()
                                    orchestrator.cycleVisionImpairmentSim()
                                },
                                onToggleDrawer = {
                                    keepDockAlive()
                                    drawerExpanded = !drawerExpanded
                                },
                                onToggleOrCycleBioptic = {
                                    keepDockAlive()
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
                                onCycleClinicalColor = {
                                    keepDockAlive()
                                    orchestrator.cycleClinicalColorProfile()
                                },
                                onCycleSubType = {
                                    keepDockAlive()
                                    orchestrator.cycleLowVisionSubType()
                                },
                                onCycleTargetSearch = {
                                    keepDockAlive()
                                    orchestrator.cycleTargetSearchCategory()
                                },
                                onToggleLightWings = {
                                    keepDockAlive()
                                    orchestrator.toggleLightPerceptionMode()
                                },
                                onSpeakBrief = {
                                    keepDockAlive()
                                    orchestrator.speakImmediateSceneBrief()
                                },
                                onTogglePointingOcr = {
                                    keepDockAlive()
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
                                onTriggerVoicePtt = {
                                    keepDockAlive()
                                    triggerPttAction()
                                },
                            )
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
                                uiState.enhancementConfig.backgroundDimAlpha.coerceIn(.88f, .92f)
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

/** Only transient feedback occupies the reading field. The microphone is never opened by recomposition. */
@Composable
private fun ActiveAssistCue(
    state: AssistUiState,
    live: Boolean,
    onBoundsChanged: (Rect) -> Unit,
) {
    val profile = state.enhancementConfig.clinicalProfile
    val listening = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW
    val lost = state.trackingHealth == TrackingHealth.LOST
    val edge = state.elevationMarkers.firstOrNull { it.distanceM in .01f..1.10f }
    val urgent = state.primaryHazard?.risk == RiskLevel.CRITICAL
    val wide = state.primaryHazard?.takeIf { hazard ->
        hazard.risk == RiskLevel.WARN && ImageSpace.isBroadSurface(hazard, state.registration?.viewport)
    }
    val rangeCue = wide?.takeIf { it.distanceM.isFinite() && it.distanceM > 0f }?.let {
        "前方障碍  ${(it.distanceM * 10f).roundToInt() / 10f} m"
    }
    val cue = when {
        lost -> "追踪丢失  暂停感知"
        urgent -> state.primaryHazard?.let { SpatialMath.describeDirectionZh(it.azimuthDeg) + "  " + (it.label ?: it.semantic.displayNameZh) }
        edge != null -> edge.labelZh
        listening -> "正在听"
        state.speechEngineNotice != null -> state.speechEngineNotice
        state.speechRateNotice != null -> state.speechRateNotice
        state.readingWindow != null && state.lastRecognition?.isError == true -> state.activeCue
        rangeCue != null && (state.activeCue == null || state.readingWindow != null) -> rangeCue
        state.readingWindow != null -> null
        state.activeCue != null -> state.activeCue
        state.targetSearchCategory != null -> "正在找${state.targetSearchCategory?.labelZh}"
        live && !state.hasFreshEnvironmentFrame && state.latestCameraFrame == null -> "空间和画面未就绪"
        live && !state.hasFreshEnvironmentFrame -> "空间数据不足"
        live && state.latestCameraFrame == null -> "读字画面不可用"
        live && state.registration?.camera == null -> "文字定位不可用"
        state.voiceTelemetry.state == VoiceListeningState.UNAVAILABLE -> "语音暂不可用"
        state.isInspecting -> "正在辨认"
        else -> null
    }
    if (cue == null) {
        LaunchedEffect(Unit) { onBoundsChanged(Rect.Zero) }
        return
    }
    val ink = when {
        profile.isLightBackdrop -> AccessibleOrnament.ink
        listening -> Color.White
        else -> profile.controlAccent
    }
    Row(
        Modifier
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .glassEffect(spec = profile.readableGlass(), cornerRadius = 26.dp)
            .padding(horizontal = 21.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (listening && !lost && !urgent) {
            VectorDropletGlyph(DockVectorIcon.SPEAKER_WAVE, profile.controlAccent, Modifier.size(28.dp), strong = true)
        } else {
            Box(Modifier.size(11.dp).background(if (urgent || lost || edge != null) SolclairPalette.coralBadgeDot else if (wide != null) SolclairPalette.goldBadgeDot else ink, CircleShape))
        }
        val cueStyle = PicoTheme.typography.labelLarge.copy(
            fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 31.sp, fontFeatureSettings = "tnum",
        )
        val keepRange = !lost && !urgent && edge == null && rangeCue != null && cue != rangeCue
        val caption = if (cue.length <= (if (keepRange) 12 else 19)) cue else "已识读"
        Text(text = caption, style = cueStyle, color = ink, maxLines = 1)
        if (keepRange) {
            Box(Modifier.size(7.dp).background(SolclairPalette.goldBadgeDot, CircleShape))
            Text(text = rangeCue, style = cueStyle, color = profile.controlAccent, maxLines = 1)
        }
    }
}

/** A single cue. Report its measured footprint for target-label placement. */
@Composable
private fun MinimalistSpatialCuePill(
    state: AssistUiState,
    biopticOpen: Boolean,
    onVoiceClick: () -> Unit,
    onBoundsChanged: (Rect) -> Unit,
) {
    val typo = PicoTheme.typography
    val isFoamMode = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val subType = state.enhancementConfig.lowVisionSubType
    val profile = state.enhancementConfig.clinicalProfile
    val spec = if (isFoamMode) profile.readableGlass() else GlassEffectSpec.Regular
    val darkInk = isFoamMode && profile.isLightBackdrop
    val cueHeight = if (isFoamMode) AccessibleOrnament.cueHeight else 32.dp

    val topSign = state.salient2DDetections.firstOrNull { it.category == VisualSignCategory.TRAFFIC_LIGHT_RED }
        ?: state.salient2DDetections.firstOrNull()
    val humanFirst = state.hazards
        .filter { it.semantic == SemanticClass.HUMAN && it.distanceM <= 4.6f }
        .minByOrNull { it.distanceM }
    val primary = state.primaryHazard?.takeIf { it.risk == RiskLevel.CRITICAL } ?: humanFirst ?: state.primaryHazard
    val elev = state.elevationMarkers.firstOrNull()
    val nav = state.navigationTelemetry
    val navActive = nav.state == NavigationConnectionState.AMAP_ROUTING ||
        nav.state == NavigationConnectionState.SIMULATED_ROUTING
    val voice = state.voiceTelemetry
    val voiceListening = voice.state == VoiceListeningState.PTT_ACTIVE ||
        voice.state == VoiceListeningState.COMMAND_WINDOW

    val (dotColor, leftCue, rightCue) = when {
        voiceListening -> Triple(SolclairPalette.coralBadgeDot, "正在聆听指令", null)
        state.trackingHealth == TrackingHealth.LOST -> Triple(SolclairPalette.goldBadgeDot, "追踪丢失", "暂停感知")
        state.userTier == AssistUserTier.SIGHTED -> {
            val rf = state.rangefinder
            val distCue = when {
                state.speechEngineNotice != null && primary?.risk != RiskLevel.CRITICAL && elev == null ->
                    state.speechEngineNotice.orEmpty()
                state.speechRateNotice != null && primary?.risk != RiskLevel.CRITICAL && elev == null ->
                    state.speechRateNotice.orEmpty()
                rf.measuredSpanM != null -> "净宽 ${(rf.measuredSpanM!! * 100f).roundToInt() / 100f} m"
                rf.enabled && rf.slantDistanceM != null -> "中心距 ${(rf.slantDistanceM!! * 10f).roundToInt() / 10f} m"
                humanFirst != null -> "行人 ${(humanFirst.distanceM * 10f).roundToInt() / 10f} m"
                else -> "空间感知"
            }
            val secCue = when {
                navActive && topSign?.category != VisualSignCategory.TRAFFIC_LIGHT_RED -> "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM}m ${nav.maneuver.labelZh}"
                topSign != null -> {
                    val d = topSign.estimatedDistanceM?.let { " ${(it * 10f).roundToInt() / 10f} m" }.orEmpty()
                    "${shortSightedSignName(topSign.category)}$d"
                }
                state.visionImpairmentSim != VisionImpairmentSimMode.OFF -> state.visionImpairmentSim.labelZh
                else -> null
            }
            val dot = if (topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED) {
                SolclairPalette.coralBadgeDot
            } else {
                SolclairPalette.mintBadgeDot
            }
            Triple(dot, distCue, secCue)
        }
        state.userTier == AssistUserTier.TOTALLY_BLIND -> {
            val pitchHz = primary?.let {
                FeedbackEvent.SpatialBeep.defaultPitchForDistance(it.distanceM, it.risk)
            } ?: 440
            Triple(SolclairPalette.mintBadgeDot, state.speechEngineNotice ?: state.speechRateNotice ?: "${pitchHz} Hz", state.lastAnnouncement.take(10))
        }
        else -> {
            val mainText = when {
                state.targetSearchCategory != null -> "寻物 · ${state.targetSearchCategory!!.labelZh}"
                primary != null && (primary.risk == RiskLevel.CRITICAL || primary == humanFirst) -> {
                    val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
                    val kind = if (primary.semantic == SemanticClass.HUMAN) "行人" else primary.semantic.displayNameZh
                    "$dir  $kind ${(primary.distanceM * 10f).roundToInt() / 10f} m"
                }
                topSign != null -> shortSightedSignName(topSign.category)
                state.walkableOverlay.isVisible -> "通道 ${(state.walkableOverlay.safeClearanceM * 10f).roundToInt() / 10f} m"
                else -> "感知环境中"
            }
            val secText = when {
                biopticOpen -> "${state.enhancementConfig.biopticZoomFactor}× ${state.enhancementConfig.clinicalProfile.shortTagZh}"
                topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED && mainText != "红灯" -> "红灯"
                elev != null -> "高差 ${elev.heightText()}"
                else -> null
            }
            val isCrit = topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
                primary?.risk == RiskLevel.CRITICAL || (humanFirst != null && humanFirst.distanceM <= 1.85f)
            Triple(
                if (isCrit) SolclairPalette.coralBadgeDot else SolclairPalette.goldBadgeDot,
                mainText,
                secText,
            )
        }
    }

    val prlShiftX = if (isFoamMode && subType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) 92.dp else 0.dp
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .offset(x = prlShiftX)
            .height(cueHeight)
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .glassEffect(spec = spec, cornerRadius = cueHeight / 2f)
            .clip(CircleShape)
            .spatialHoverEffect()
            .clickable(
                role = Role.Button,
                onClickLabel = "语音指令",
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onVoiceClick,
            )
            .padding(horizontal = if (isFoamMode) 19.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isFoamMode) 11.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(if (isFoamMode) 9.dp else 5.5.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = leftCue,
            style = if (isFoamMode) typo.labelLarge.copy(
                fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
            ) else typo.labelLarge.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.SemiBold,
            ).withLiquidGlassShadow(strong = true),
            color = if (darkInk) AccessibleOrnament.ink else Color.White,
            maxLines = 1,
        )
        if (!rightCue.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .width(if (isFoamMode) 1.5.dp else 0.75.dp)
                    .height(if (isFoamMode) 20.dp else 11.dp)
                    .background(if (isFoamMode) profile.controlAccent.copy(alpha = 0.62f) else SolclairPalette.hairline),
            )
            Text(
                text = rightCue,
                style = if (isFoamMode) typo.labelLarge.copy(
                    fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
                ) else typo.labelLarge.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum").withLiquidGlassShadow(strong = true),
                color = if (isFoamMode) profile.controlAccent else SolclairPalette.textSecondary,
                maxLines = 1,
            )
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
    VisualSignCategory.SIGN_NO_ENTRY -> "禁行"
    VisualSignCategory.SIGN_CAUTION_HAZARD -> "注意"
}

/**
 * Jewel-Compact Bottom `GlassEffectContainer` Ornament (`~428.dp` total width):
 * 1. Compact 2-character Mode Switcher (`健全 · 弱视 · 压黑 · 全盲`)
 * 2. Pure Icon-Only Precision SF-Symbols Action Capsule (`glassEffectUnion`)
 * 3. Detached Spherical Voice PTT Crystal Droplet
 */
@Composable
private fun VisionOsJewelOrnamentDock(
    state: AssistUiState,
    drawerExpanded: Boolean,
    biopticOpen: Boolean,
    videoAutoPoint: Boolean,
    onSelectTier: (AssistUserTier) -> Unit,
    onRangeAction: () -> Unit,
    onToggleAmapQuick: () -> Unit,
    onCycleImpairmentSim: () -> Unit,
    onToggleDrawer: () -> Unit,
    onToggleOrCycleBioptic: () -> Unit,
    onCycleClinicalColor: () -> Unit,
    onCycleSubType: () -> Unit,
    onCycleTargetSearch: () -> Unit,
    onToggleLightWings: () -> Unit,
    onSpeakBrief: () -> Unit,
    onTogglePointingOcr: () -> Unit,
    onTriggerVoicePtt: () -> Unit,
) {
    val typo = PicoTheme.typography
    val isFoamMode = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val lightDock = LocalOpticalGlassBackdrop.current.lightDock
    val profile = state.enhancementConfig.clinicalProfile
    val barSpec = if (isFoamMode) {
        profile.readableGlass().copy(bevelDp = 10.dp, refractionDp = 26.dp)
    } else GlassEffectSpec.Regular.copy(lightAppearance = lightDock, bevelDp = 8.2.dp, refractionDp = 22.dp)
    val barHeight = if (isFoamMode) AccessibleOrnament.height else 44.dp
    val radius = barHeight / 2f
    val ink = if (profile.isLightBackdrop) AccessibleOrnament.ink else Color.White
    val reversed = if (profile.isLightBackdrop) Color.White else AccessibleOrnament.ink
    val subType = state.enhancementConfig.lowVisionSubType

    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
    val pttActive = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW

    val animatedIndex by animateFloatAsState(
        targetValue = state.userTier.ordinal.toFloat(),
        animationSpec = spring(dampingRatio = 0.94f, stiffness = 480f),
        label = "模式位置",
    )
    // In the accessible tiers switch fill and reversed lettering in the same frame.
    val slide = if (isFoamMode) state.userTier.ordinal.toFloat() else animatedIndex
    val selection = GlassSelection(
        childId = "dock_modes", index = slide, count = AssistUserTier.entries.size,
        inset = 4.dp, motion = abs(slide - state.userTier.ordinal).coerceIn(0f, 1f),
    )

    GlassEffectContainer(
        mergeSpacing = 6.dp,
        selection = selection,
        spec = barSpec.copy(listening = isFoamMode && pttActive),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (isFoamMode) 12.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .glassContainerItem(id = "dock_modes", cornerRadius = radius)
                    .padding(4.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tier in AssistUserTier.entries) {
                    val isSelected = tier == state.userTier
                    val tabInteraction = remember(tier) { MutableInteractionSource() }
                    val onPlate = abs(slide - tier.ordinal) < 0.42f
                    Box(
                        modifier = Modifier
                            .size(if (isFoamMode) AccessibleOrnament.modeWidth else 46.dp, barHeight - 8.dp)
                            .clip(CircleShape)
                            .spatialHoverEffect()
                            .selectable(
                                selected = isSelected,
                                interactionSource = tabInteraction,
                                indication = LocalIndication.current,
                                role = Role.RadioButton,
                                onClick = { onSelectTier(tier) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tier.shortOrnamentLabelZh(),
                            style = if (isFoamMode) typo.labelLarge.copy(
                                fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                            ) else if (onPlate) typo.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                else if (lightDock) typo.labelLarge.copy(fontWeight = FontWeight.Medium)
                                else typo.labelLarge.copy(fontWeight = FontWeight.Medium).withLiquidGlassShadow(),
                            color = when {
                                isFoamMode -> if (onPlate) reversed else ink
                                onPlate -> if (lightDock) Color(0xFF0056B7) else Color(0xFF021D39)
                                lightDock -> SolclairPalette.selectedInk
                                else -> PicoTheme.colorScheme.labelPrimaryLight
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Sibling Island 2: Pure Icon-Only Crystal Tool Capsule (`glassEffectUnion`)
            Row(
                modifier = Modifier
                    .glassContainerItem(id = "dock_tools", cornerRadius = radius)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (state.userTier) {
                    AssistUserTier.SIGHTED -> {
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.RANGE_RULER,
                            selected = state.rangefinder.enabled,
                            onClick = onRangeAction,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.NAV_ARROW,
                            selected = navActive,
                            onClick = onToggleAmapQuick,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.SIM_FILTERS,
                            selected = state.visionImpairmentSim != VisionImpairmentSimMode.OFF,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            onClick = onCycleImpairmentSim,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.INSPECT_SIDEBAR,
                            selected = drawerExpanded,
                            onClick = onToggleDrawer,
                        )
                    }

                    AssistUserTier.LOW_VISION,
                    AssistUserTier.SEVERE_DARK,
                    -> {
                        IconOnlyGlassToolButton(
                            accessibleProfile = profile,
                            icon = DockVectorIcon.MAGNIFIER,
                            selected = biopticOpen,
                            badgeText = if (biopticOpen) "${state.enhancementConfig.biopticZoomFactor}×" else null,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            onClick = onToggleOrCycleBioptic,
                        )
                        IconOnlyGlassToolButton(
                            accessibleProfile = profile,
                            icon = DockVectorIcon.PALETTE,
                            selected = profile != ClinicalColorProfile.YELLOW_ON_BLACK,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            onClick = onCycleClinicalColor,
                        )
                        IconOnlyGlassToolButton(
                            accessibleProfile = profile,
                            icon = DockVectorIcon.SUBTYPE_SCOPE,
                            selected = subType != LowVisionSubType.CONTRAST_GLARE,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            onClick = onCycleSubType,
                        )
                        if (state.userTier == AssistUserTier.SEVERE_DARK) {
                            IconOnlyGlassToolButton(
                                accessibleProfile = profile,
                                icon = DockVectorIcon.SIM_FILTERS,
                                label = "周边光感提示",
                                selected = state.enhancementConfig.enableLightPerceptionBlocks,
                                activeDotColor = SolclairPalette.goldBadgeDot,
                                onClick = onToggleLightWings,
                            )
                        } else {
                            IconOnlyGlassToolButton(
                                accessibleProfile = profile,
                                icon = DockVectorIcon.SEARCH_SPARKLE,
                                selected = state.targetSearchCategory != null,
                                activeDotColor = SolclairPalette.goldBadgeDot,
                                onClick = onCycleTargetSearch,
                            )
                        }
                    }

                    AssistUserTier.TOTALLY_BLIND -> {
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.SPEAKER_WAVE,
                            selected = true,
                            onClick = onSpeakBrief,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.MAGNIFIER,
                            label = "指向识读",
                            selected = videoAutoPoint,
                            onClick = onTogglePointingOcr,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.NAV_ARROW,
                            selected = navActive,
                            onClick = onToggleAmapQuick,
                        )
                    }
                }
            }

            // The lens curvature is part of the same material pass as both sibling capsules.
            val pttInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(barHeight)
                    .glassContainerItem(id = "dock_voice_ptt", cornerRadius = radius)
                    .clip(CircleShape)
                    .background(if (pttActive && !isFoamMode) Color(0x72ED335B) else Color.Transparent)
                    .semantics {
                        contentDescription = if (pttActive) "正在聆听指令" else "语音指令"
                    }
                    .spatialHoverEffect()
                    .clickable(
                        interactionSource = pttInteraction,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onTriggerVoicePtt,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                VectorDropletGlyph(
                    icon = if (pttActive) DockVectorIcon.SPEAKER_WAVE else DockVectorIcon.VOICE_MIC,
                    tint = when {
                        isFoamMode -> if (pttActive) Color.White else reversed
                        lightDock && !pttActive -> SolclairPalette.selectedInk
                        else -> PicoTheme.colorScheme.labelPrimaryLight
                    },
                    modifier = Modifier.size(if (isFoamMode) 33.dp else 23.dp),
                    strong = isFoamMode,
                )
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
    val detailText = when {
        state.lastRecognition != null && !state.lastRecognition!!.isError -> state.lastRecognition!!.summaryText
        topSign != null -> topSign.formatAnnouncementZh()
        else -> state.lastAnnouncement
    }

    val reading = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val profile = state.enhancementConfig.clinicalProfile
    Box(
        modifier = Modifier.fillMaxSize().glassEffect(
            spec = if (reading) profile.readableGlass() else GlassEffectSpec.Regular,
            cornerRadius = 20.dp,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(11.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (state.pointingTarget != null) "指向识读" else "空间识读",
                    style = if (reading) typo.labelLarge.copy(fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                        else typo.labelMedium.copy(fontWeight = FontWeight.Bold).withLiquidGlassShadow(),
                    color = if (reading) profile.controlAccent else SolclairPalette.textChampagne,
                )
                Text(
                    text = detailText,
                    style = if (reading) typo.bodyMedium.copy(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                        else typo.bodySmall.withLiquidGlassShadow(),
                    color = if (reading && profile.isLightBackdrop) AccessibleOrnament.ink else Color.White,
                )
                if (state.enhancementConfig.enableLightPerceptionBlocks) {
                    CompactFiveSectorBar(grid = state.lightPerceptionGrid, brightPhase = slowPulseBrightPhase)
                }
            }

            if (magnifierBitmap != null && state.enhancementConfig.enableMagnifierViewport) {
                Image(
                    bitmap = magnifierBitmap,
                    contentDescription = "局部边缘放大镜",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(96.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp)),
                )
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
        RiskLevel.CRITICAL -> SolclairPalette.coralBadgeDot.copy(alpha = alpha)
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
        modifier = Modifier.fillMaxWidth().height(12.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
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
                else -> Color(0x28FFFFFF)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(bg, RoundedCornerShape(4.dp)),
            )
        }
    }
}

/**
 * Compact VisionOS Floating Spatial Popover (`272×336 dp` high-transmittance Crystal Liquid Glass):
 * The inspector is one surface. Tabs only change the foreground selection fill.
 */
@Composable
private fun LiquidGlassInspectorPopover(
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
    simApproachActive: Boolean,
    onSelectTab: (TesterDrawerTab) -> Unit,
    onTogglePreviewKind: () -> Unit,
    onSelectSourceMode: (PicoInputSourceMode) -> Unit,
    onCycleVideoScene: () -> Unit,
    onToggleVideoAutoPoint: () -> Unit,
    onSimulateVoiceCommand: (String) -> Unit,
    onTriggerVoicePtt: () -> Unit,
    onCycleAcousticProfile: () -> Unit,
    onAdjustSpeechRate: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onCycleContrast: () -> Unit,
    onToggleRecognitionMode: () -> Unit,
    onToggleSimAmap: () -> Unit,
    onCycleSimPointing: () -> Unit,
    onToggleSimApproach: () -> Unit,
) {
    val typo = PicoTheme.typography

    LiquidGlassSurface(
        modifier = Modifier.fillMaxSize(),
        cornerRadius = 24.dp,
        tone = LiquidGlassTone.REGULAR,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "空间检视",
                    style = typo.labelLarge.copy(fontWeight = FontWeight.Bold).withLiquidGlassShadow(),
                    color = Color.White,
                )
                val ok = state.trackingHealth == TrackingHealth.TRACKING
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.5.dp)
                            .clip(CircleShape)
                            .background(if (ok) SolclairPalette.mintBadgeDot else SolclairPalette.goldBadgeDot),
                    )
                    Text(
                        text = if (ok) "追踪中" else "受限",
                        style = typo.labelSmall.copy(fontWeight = FontWeight.Medium).withLiquidGlassShadow(),
                        color = SolclairPalette.textSecondary,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color(0x1408101E))
                    .padding(2.5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                for (tab in TesterDrawerTab.entries) {
                    SheetInlineActionChip(
                        label = tab.labelZh,
                        selected = tab == activeTab,
                        quiet = true,
                        textStyle = typo.labelMedium,
                        modifier = Modifier.weight(1f),
                        verticalPadding = 5.dp,
                        horizontalPadding = 4.dp,
                        onClick = { onSelectTab(tab) },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(SolclairPalette.hairline),
            )

            when (activeTab) {
                TesterDrawerTab.VISION -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x22060C16)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = if (showColorAnnotatedPreview) annotatedCameraBitmap else magnifierBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "空间检出预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = "指向目标预览",
                                style = typo.labelSmall.withLiquidGlassShadow(),
                                color = SolclairPalette.textMuted,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SheetInlineActionChip(
                            label = if (showColorAnnotatedPreview) "Sobel 镜" else "检出图",
                            modifier = Modifier.weight(1f),
                            onClick = onTogglePreviewKind,
                        )
                        SheetInlineActionChip(
                            label = "切换场景",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (sourceMode != PicoInputSourceMode.VIDEO_3D_SCENE) {
                                    onSelectSourceMode(PicoInputSourceMode.VIDEO_3D_SCENE)
                                } else {
                                    onCycleVideoScene()
                                }
                            },
                        )
                    }
                }

                TesterDrawerTab.AMAP -> {
                    val nav = state.navigationTelemetry
                    val active = nav.state == NavigationConnectionState.SIMULATED_ROUTING ||
                        nav.state == NavigationConnectionState.AMAP_ROUTING
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (active) nav.state.labelZh else "步行目的地",
                            style = typo.labelMedium.withLiquidGlassShadow(),
                            color = SolclairPalette.textSecondary,
                        )
                        Text(
                            text = nav.destinationName ?: "中关村地铁站A口",
                            style = typo.titleSmall.copy(fontWeight = FontWeight.Bold).withLiquidGlassShadow(strong = true),
                            color = Color.White,
                            maxLines = 2,
                        )
                        if (active) {
                            Text(
                                text = "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM} m ${nav.maneuver.labelZh}  ·  剩余 ${nav.remainingTotalM} m",
                                style = typo.labelLarge.copy(fontWeight = FontWeight.SemiBold).withLiquidGlassShadow(strong = true),
                                color = SolclairPalette.textChampagne,
                            )
                        }
                        val rf = state.rangefinder
                        if (rf.measuredSpanM != null) {
                            val widthCue = when (rf.isSpanPassable) {
                                true -> ""
                                false -> " · 偏窄"
                                null -> ""
                            }
                            Text(
                                text = "两点间距 ${(rf.measuredSpanM!! * 100f).roundToInt() / 100f} m$widthCue",
                                style = typo.labelSmall.withLiquidGlassShadow(),
                                color = if (rf.isSpanPassable == false) SolclairPalette.coralBadgeDot else Color.White,
                            )
                        }
                        if (!active) {
                            Text(
                                text = nav.state.labelZh,
                                style = typo.labelMedium.withLiquidGlassShadow(),
                                color = SolclairPalette.textSecondary,
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        SheetInlineActionChip(
                            label = if (active) "结束步行导航" else "开始模拟步行",
                            emphasized = true,
                            textStyle = typo.labelLarge,
                            modifier = Modifier.fillMaxWidth(),
                            verticalPadding = 7.dp,
                            onClick = onToggleSimAmap,
                        )
                    }
                }

                TesterDrawerTab.DEBUG -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = "按下说话",
                                selected = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE,
                                modifier = Modifier.weight(1f),
                                onClick = onTriggerVoicePtt,
                            )
                            SheetInlineActionChip(
                                label = "播报路况",
                                modifier = Modifier.weight(1f),
                                onClick = { onSimulateVoiceCommand("播报路况") },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("播报语速", color = Color.White,
                                style = typo.labelLarge.withLiquidGlassShadow(strong = true))
                            Text("${state.speechRatePercent}%", color = Color.White, style = typo.labelLarge.copy(
                                fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
                            ).withLiquidGlassShadow(strong = true))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(label = "慢一点", modifier = Modifier.weight(1f), verticalPadding = 8.dp,
                                onClick = { onAdjustSpeechRate(-1) })
                            SheetInlineActionChip(label = "恢复原速", modifier = Modifier.weight(1.18f), verticalPadding = 8.dp,
                                onClick = { onAdjustSpeechRate(0) })
                            SheetInlineActionChip(label = "快一点", modifier = Modifier.weight(1f), verticalPadding = 8.dp,
                                onClick = { onAdjustSpeechRate(1) })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (mode in PicoInputSourceMode.entries) {
                                SheetInlineActionChip(
                                    label = mode.labelZh,
                                    selected = mode == sourceMode,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSelectSourceMode(mode) },
                                )
                            }
                        }
                        if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SheetInlineActionChip(
                                    label = activeVideoScene.name.take(6),
                                    modifier = Modifier.weight(1f),
                                    onClick = onCycleVideoScene,
                                )
                                SheetInlineActionChip(
                                    label = if (videoAutoPoint) "指向:开" else "指向:关",
                                    selected = videoAutoPoint,
                                    modifier = Modifier.weight(1f),
                                    onClick = onToggleVideoAutoPoint,
                                )
                            }
                        } else if (sourceMode == PicoInputSourceMode.SIMULATED_ROOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SheetInlineActionChip(
                                    label = simPointingMode.labelZh,
                                    modifier = Modifier.weight(1f),
                                    onClick = onCycleSimPointing,
                                )
                                SheetInlineActionChip(
                                    label = if (simApproachActive) "停逼近" else "逼近",
                                    selected = simApproachActive,
                                    modifier = Modifier.weight(1f),
                                    onClick = onToggleSimApproach,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = state.acousticProfile.displayNameZh,
                                modifier = Modifier.weight(1f),
                                onClick = onCycleAcousticProfile,
                            )
                            SheetInlineActionChip(
                                label = if (state.voiceMuted) "静音" else "声音开",
                                selected = !state.voiceMuted,
                                modifier = Modifier.weight(1f),
                                onClick = onToggleMute,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = state.enhancementConfig.clinicalProfile.shortTagZh,
                                modifier = Modifier.weight(1f),
                                onClick = onCycleContrast,
                            )
                            val tag = if (cloudConfigured) "云端" else "离线"
                            SheetInlineActionChip(
                                label = if (state.recognitionMode == RecognitionMode.OFFLINE_ONLY) "AI:离线" else "AI:$tag",
                                modifier = Modifier.weight(1f),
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
