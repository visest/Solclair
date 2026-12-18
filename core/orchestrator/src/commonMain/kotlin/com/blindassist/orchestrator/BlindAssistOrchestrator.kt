package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ContrastPreset
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.ElevationHazardMarker
import com.blindassist.contracts.EnhancementConfig
import com.blindassist.contracts.EnhancementPlanner
import com.blindassist.contracts.FeedbackArbiter
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.FrameRegistration
import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.HapticTelemetry
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.TextLocatorPort
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.NavigationPort
import com.blindassist.contracts.NavigationTelemetry
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.PeripheralLightArrayPort
import com.blindassist.contracts.PointingLocatorEngine
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RangefinderReading
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputNormalizer
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.SpeechRate
import com.blindassist.contracts.VoiceControlPort
import com.blindassist.contracts.VoiceControlTelemetry
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DepthEdgeSegment
import com.blindassist.contracts.DimmingGlarePreset
import com.blindassist.contracts.HandMenuAction
import com.blindassist.contracts.HandMenuActionKind
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.contracts.WalkableGroundOverlay
import com.blindassist.contracts.formatTerseDistanceZh
import com.blindassist.feature.feedback.HapticPulsePlanner
import com.blindassist.feature.feedback.SteadyHapticGate
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.RegisteredGround
import com.blindassist.geometry.SpatialMath
import com.blindassist.geometry.DepthSpaceProjector
import com.blindassist.geometry.Salient2DSceneAnalyzer
import com.blindassist.geometry.VisualFrameProcessor
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AssistUiState(
    val sourceName: String = "未连接",
    val trackingHealth: TrackingHealth = TrackingHealth.LIMITED,
    val hazards: List<Hazard> = emptyList(),
    val primaryHazard: Hazard? = null,
    val pointingTarget: PointingTarget? = null,
    val lastRecognition: RecognitionResult? = null,
    val readingWindow: ReadingWindow? = null,
    val activeCue: String? = null,
    val isInspecting: Boolean = false,
    val registration: FrameRegistration? = null,
    val rangeView: ImageProjection? = null,
    val lastAnnouncement: String = "系统就绪",
    val enhancementConfig: EnhancementConfig = EnhancementConfig(),
    val drawCommandCount: Int = 0,
    val voiceMuted: Boolean = false,
    val speechRatePercent: Int = SpeechRate.NORMAL,
    val speechRateNotice: String? = null,
    /** False when the platform has no usable voice. Earcons and haptics replace spoken prompts. */
    val speechAvailable: Boolean = true,
    /** Short-lived notice shown when spoken prompts become unavailable. */
    val speechEngineNotice: String? = null,
    val controllerMode: ControllerMode = ControllerMode.NONE,
    val pointingSource: PointingSource = PointingSource.NONE,
    val hapticTelemetry: HapticTelemetry = HapticTelemetry(),
    val recognitionMode: RecognitionMode = RecognitionMode.OFFLINE_ONLY,
    val magnifierFrame: CapturedImageFrame? = null,
    val lightPerceptionGrid: LightPerceptionGrid? = null,
    val hasFreshEnvironmentFrame: Boolean = false,
    val viewerMode: DisplayViewerMode = enhancementConfig.viewerMode,
    val acousticProfile: AcousticProfile = AcousticProfile.QUIET_EDGE_ONLY,
    val salient2DDetections: List<Salient2DDetection> = emptyList(),
    val latestCameraFrame: CapturedImageFrame? = null,
    val navigationTelemetry: NavigationTelemetry = NavigationTelemetry(),
    val rangefinder: RangefinderReading = RangefinderReading(),
    val userTier: AssistUserTier = AssistUserTier.SIGHTED,
    val walkableOverlay: WalkableGroundOverlay = WalkableGroundOverlay(),
    val elevationMarkers: List<ElevationHazardMarker> = emptyList(),
    val depthEdgeSegments: List<DepthEdgeSegment> = emptyList(),
    val biopticFrame: CapturedImageFrame? = null,
    val vorMotionSuppressed: Boolean = false,
    val targetSearchCategory: TargetSearchCategory? = null,
    val visionImpairmentSim: VisionImpairmentSimMode = VisionImpairmentSimMode.OFF,
    val voiceTelemetry: VoiceControlTelemetry = VoiceControlTelemetry(),
    val voiceRequestedDrawerOpen: Boolean? = null,
    val voiceRequestedMenuOpen: Boolean? = null,
    val voiceMenuRequestEpoch: Long = 0L,
    val voiceSceneCycleCounter: Long = 0L,
    val obstacleSensitivity: ObstacleSensitivityTier = ObstacleSensitivityTier.STANDARD,
    val eyesFreeMenuOpen: Boolean = false,
    val lastSpatialBeepStampNs: Long = 0L,
    val lastSpatialBeepPitchHz: Int = 440,
)

private val AssistUiState.audioEnabled: Boolean
    get() = !voiceMuted && acousticProfile != AcousticProfile.HAPTIC_ONLY

/**
 * Dual-loop coordinator connecting the 6 decoupled feature modules:
 * - Fast Safety Loop: frame normalization -> obstacle geometry evaluation -> MR contour plan -> critical audio alert.
 * - Slow Semantic Loop: pointing dwell lock -> single-flight async recognition -> voice announcement (preemptible by CRITICAL hazard).
 */
class BlindAssistOrchestrator(
    private val inputNormalizer: SensorInputNormalizer,
    private val obstacleEngine: ObstaclePerceptionEngine,
    private val enhancementPlanner: EnhancementPlanner,
    private val pointingEngine: PointingLocatorEngine,
    private val recognitionRouter: RecognitionRouter,
    private val feedbackArbiter: FeedbackArbiter,
    private val sceneRenderer: SceneRenderPort,
    private val privacyPolicy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
    private val imageDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val peripheralLightArray: PeripheralLightArrayPort = PeripheralLightArrayPort.NO_OP,
    private val navigationPort: NavigationPort = NavigationPort.NO_OP,
    private val voiceControlPort: VoiceControlPort = VoiceControlPort.NO_OP,
    textLocator: TextLocatorPort? = null,
) {
    @Deprecated("Preserves the original constructor for compiled clients", level = DeprecationLevel.HIDDEN)
    constructor(
        inputNormalizer: SensorInputNormalizer,
        obstacleEngine: ObstaclePerceptionEngine,
        enhancementPlanner: EnhancementPlanner,
        pointingEngine: PointingLocatorEngine,
        recognitionRouter: RecognitionRouter,
        feedbackArbiter: FeedbackArbiter,
        sceneRenderer: SceneRenderPort,
        privacyPolicy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
        imageDispatcher: CoroutineDispatcher = Dispatchers.Default,
        peripheralLightArray: PeripheralLightArrayPort = PeripheralLightArrayPort.NO_OP,
    ) : this(
        inputNormalizer, obstacleEngine, enhancementPlanner, pointingEngine, recognitionRouter,
        feedbackArbiter, sceneRenderer, privacyPolicy, imageDispatcher, peripheralLightArray, NavigationPort.NO_OP,
    )

    @Deprecated("Preserves the original constructor for compiled clients", level = DeprecationLevel.HIDDEN)
    constructor(
        inputNormalizer: SensorInputNormalizer,
        obstacleEngine: ObstaclePerceptionEngine,
        enhancementPlanner: EnhancementPlanner,
        pointingEngine: PointingLocatorEngine,
        recognitionRouter: RecognitionRouter,
        feedbackArbiter: FeedbackArbiter,
        sceneRenderer: SceneRenderPort,
        privacyPolicy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
        imageDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(
        inputNormalizer, obstacleEngine, enhancementPlanner, pointingEngine, recognitionRouter,
        feedbackArbiter, sceneRenderer, privacyPolicy, imageDispatcher, PeripheralLightArrayPort.NO_OP, NavigationPort.NO_OP,
    )

    private val initialMode = if (privacyPolicy == PrivacyPolicy.CLOUD_ALLOWED) {
        RecognitionMode.HYBRID_CLOUD
    } else RecognitionMode.OFFLINE_ONLY
    private val _uiState = MutableStateFlow(AssistUiState(recognitionMode = initialMode))
    val uiState: StateFlow<AssistUiState> = _uiState.asStateFlow()
    private val _handMenuActions = MutableSharedFlow<HandMenuAction>(extraBufferCapacity = 8)
    val handMenuActions: Flow<HandMenuAction> = _handMenuActions.asSharedFlow()

    private var signPose: Pose? = null
    private var lastSignImageNs: Long? = null
    private val signMemory = SignMemory()

    private val hazardAudio = HazardAudioPolicy(feedbackArbiter)
    private val stepFeedback = StepFeedback(feedbackArbiter)
    private val usesLineReader = textLocator != null && privacyPolicy != PrivacyPolicy.LOCAL_SECURE_ONLY
    private var biopticRequested = false
    private var capabilitiesJob: Job? = null
    private var navigationJob: Job? = null
    private var lastFrameStamp = Stamp(0, 0)
    private var frameReceivedAt = TimeSource.Monotonic.markNow()
    private var salientScanJob: Job? = null
    private var lastSalientScanNs: Long? = null
    private var lastAnnouncedSignCategory: VisualSignCategory? = null
    private var lastSignSeenNs = 0L
    private val hapticPlanner = HapticPulsePlanner()
    private val hapticGate = SteadyHapticGate()
    private var lastPulseNs: Long? = null
    private var pulseExpiry: Job? = null
    private var viewportJob: Job? = null
    private var frameTimeoutJob: Job? = null
    private var lastPublishedLightGrid: LightPerceptionGrid? = null
    private var lastLightGridChangeNs: Long = 0L
    private val reactivationPeriodNs = 334_000_000L
    private var lastLightActivationOnsetNs: Long = -1L
    private var hadTrackingLossClear: Boolean = false
    private var lastDomeActivationOnsetNs: Long = -1L
    private var domeClearedByLoss: Boolean = false
    private var framesToSkip = 0
    private var frameLoopJob: Job? = null
    private val perception = ActivePerception(
        _uiState, recognitionRouter, feedbackArbiter, privacyPolicy, imageDispatcher, textLocator,
    )
    private var currentWorldEpoch: Long = 0L
    private var rangefinderEnabled: Boolean = true
    private var rangeAnchorA: Vec3? = null
    private var rangeAnchorB: Vec3? = null
    private var lastValidRangeReading: RangefinderReading? = null
    private var lastValidRangeNs: Long = 0L
    private var activeScope: CoroutineScope? = null
    private var voiceUtteranceJob: Job? = null
    private var voiceStateJob: Job? = null
    private var commandWindowExpiryJob: Job? = null
    private val handGestureTracker = EyesFreeHandGestureTracker()
    private var assistantHandoff: Job? = null
    private var rateNoticeExpiry: Job? = null
    private var speechNoticeExpiry: Job? = null
    private var lastSpeechAvailable = true
    private var commandWindowActive: Boolean = false
    private var prevControllerPttPressed: Boolean = false

    fun start(
        scope: CoroutineScope,
        sensorInput: SensorInputPort,
    ) {
        stop()
        activeScope = scope
        val sourceName = sensorInput.capabilities.value.platformName
        _uiState.update { it.copy(sourceName = sourceName) }

        voiceControlPort.startAlwaysOnWakeListening()
        voiceStateJob = scope.launch {
            voiceControlPort.listeningState.collect { st ->
                _uiState.update { cur ->
                    val effective = if (commandWindowActive && st == VoiceListeningState.WAKE_ARMED) {
                        VoiceListeningState.COMMAND_WINDOW
                    } else {
                        st
                    }
                    cur.copy(voiceTelemetry = cur.voiceTelemetry.copy(state = effective))
                }
                if (st == VoiceListeningState.UNAVAILABLE && commandWindowActive) {
                    finishUnheard("语音暂不可用")
                }
            }
        }
        voiceUtteranceJob = scope.launch {
            voiceControlPort.utterances.collect { evt ->
                if (evt.isFinal && (evt.source == VoiceTriggerSource.WAKE_WORD || commandWindowActive)) {
                    submitVoiceTranscript(evt.transcript, evt.source)
                }
            }
        }

        capabilitiesJob = scope.launch {
            sensorInput.capabilities.collect { caps ->
                _uiState.update { it.copy(sourceName = caps.platformName) }
            }
        }

        navigationJob = scope.launch {
            val prompts = NavigationPrompts()
            var milestoneId = 0L
            navigationPort.telemetry.collect { telemetry ->
                _uiState.update { it.copy(navigationTelemetry = telemetry) }
                val text = prompts.next(telemetry) ?: return@collect
                if (!uiState.value.audioEnabled) return@collect
                // Companion events can arrive between frames or before the first sensor frame.
                val stamp = lastFrameStamp.copy(
                    timeNs = lastFrameStamp.timeNs + frameReceivedAt.elapsedNow().inWholeNanoseconds,
                )
                feedbackArbiter.submit(
                    FeedbackEvent.VoiceAnnouncement(
                        "navigation", FeedbackPriority.NORMAL, stamp, text, cooldownKey = "nav_${++milestoneId}",
                    ),
                )
                _uiState.update { it.copy(lastAnnouncement = text) }
            }
        }
        frameLoopJob = scope.launch {
            sensorInput.frames
                .conflate()
                .collect { rawFrame ->
                    processFrame(scope, rawFrame)
                }
        }
    }

    fun stop() {
        capabilitiesJob?.cancel()
        capabilitiesJob = null
        navigationJob?.cancel()
        navigationJob = null
        voiceUtteranceJob?.cancel()
        voiceUtteranceJob = null
        voiceStateJob?.cancel()
        voiceStateJob = null
        commandWindowExpiryJob?.cancel()
        commandWindowExpiryJob = null
        rateNoticeExpiry?.cancel()
        rateNoticeExpiry = null
        speechNoticeExpiry?.cancel()
        speechNoticeExpiry = null
        assistantHandoff?.cancel()
        assistantHandoff = null
        handGestureTracker.reset()
        commandWindowActive = false
        prevControllerPttPressed = false
        activeScope = null
        voiceControlPort.stopListening()
        lastFrameStamp = Stamp(0, 0)
        currentWorldEpoch = 0L
        frameReceivedAt = TimeSource.Monotonic.markNow()
        hazardAudio.reset()
        stepFeedback.reset()
        resetSignWatch()
        frameLoopJob?.cancel()
        frameLoopJob = null
        frameTimeoutJob?.cancel()
        frameTimeoutJob = null
        perception.reset()
        lastPublishedLightGrid = null
        lastLightGridChangeNs = 0L
        lastLightActivationOnsetNs = -1L
        hadTrackingLossClear = false
        lastDomeActivationOnsetNs = -1L
        domeClearedByLoss = false
        resetPulse()
        hapticGate.reset()
        resetViewport()
        rangeAnchorA = null
        rangeAnchorB = null
        lastValidRangeReading = null
        lastValidRangeNs = 0L
        peripheralLightArray.clear()
        _uiState.update {
            AssistUiState(
                enhancementConfig = it.enhancementConfig,
                recognitionMode = it.recognitionMode,
                voiceMuted = it.voiceMuted,
                speechRatePercent = it.speechRatePercent,
                speechAvailable = it.speechAvailable,
                acousticProfile = it.acousticProfile,
                rangefinder = RangefinderReading(enabled = rangefinderEnabled),
                userTier = it.userTier,
                obstacleSensitivity = it.obstacleSensitivity,
            )
        }
        inputNormalizer.reset()
        pointingEngine.reset()
        feedbackArbiter.reset()
        sceneRenderer.clear()
    }

    fun updateEnhancementConfig(transform: (EnhancementConfig) -> EnhancementConfig) {
        val previous = uiState.value.enhancementConfig
        val next = transform(previous)
        val sceneChanged = previous.copy(enableLightPerceptionBlocks = next.enableLightPerceptionBlocks) != next
        if (sceneChanged) {
            resetViewport()
            if (!next.enabled) sceneRenderer.clear()
        }
        if (previous.enableLightPerceptionBlocks && !next.enableLightPerceptionBlocks) {
            lastPublishedLightGrid = null
            lastLightGridChangeNs = 0L
            peripheralLightArray.clear()
        }
        _uiState.update {
            val syncedTier = when {
                next.viewerMode == DisplayViewerMode.SEVERE_DARK_ISOLATION -> AssistUserTier.SEVERE_DARK
                next.viewerMode == DisplayViewerMode.LOW_VISION_CONTOUR -> AssistUserTier.LOW_VISION
                it.userTier == AssistUserTier.TOTALLY_BLIND -> AssistUserTier.TOTALLY_BLIND
                else -> AssistUserTier.SIGHTED
            }
            it.copy(
                enhancementConfig = next,
                viewerMode = next.viewerMode,
                userTier = syncedTier,
                magnifierFrame = if (sceneChanged) null else it.magnifierFrame,
                biopticFrame = if (sceneChanged) null else it.biopticFrame,
                drawCommandCount = if (next.enabled) it.drawCommandCount else 0,
                lightPerceptionGrid = if (next.enableLightPerceptionBlocks) it.lightPerceptionGrid else null,
            )
        }
        if (previous.viewerMode != next.viewerMode || !next.enabled || !next.enableMagnifierViewport) {
            perception.clearReading()
        }
    }

    fun setViewerMode(mode: DisplayViewerMode) = updateEnhancementConfig { it.copy(viewerMode = mode) }

    fun cycleViewerMode() {
        val modes = DisplayViewerMode.entries
        setViewerMode(modes[(uiState.value.viewerMode.ordinal + 1) % modes.size])
    }

    /**
     * Switches between the 4 dedicated user-experience modes (Sighted / Low-Vision Foam / Severe Dark 88% / Totally Blind).
     */
    fun setUserTier(tier: AssistUserTier) {
        when (tier) {
            AssistUserTier.SIGHTED -> {
                _uiState.update { it.copy(userTier = AssistUserTier.SIGHTED, acousticProfile = AcousticProfile.QUIET_EDGE_ONLY) }
                updateEnhancementConfig {
                    it.copy(
                        viewerMode = DisplayViewerMode.TESTER_TRANSLUCENT,
                        enableLightPerceptionBlocks = false,
                    )
                }
            }
            AssistUserTier.LOW_VISION -> {
                _uiState.update { it.copy(userTier = AssistUserTier.LOW_VISION) }
                updateEnhancementConfig {
                    it.copy(
                        viewerMode = DisplayViewerMode.LOW_VISION_CONTOUR,
                        dimmingPreset = null,
                        antiGlareSoftDisplay = false,
                        enableMagnifierViewport = true,
                        enableLightPerceptionBlocks = false,
                    )
                }
            }
            AssistUserTier.SEVERE_DARK -> {
                _uiState.update { it.copy(userTier = AssistUserTier.SEVERE_DARK) }
                updateEnhancementConfig {
                    it.copy(
                        viewerMode = DisplayViewerMode.SEVERE_DARK_ISOLATION,
                        backgroundDimAlpha = maxOf(it.backgroundDimAlpha, 0.95f).coerceIn(0.94f, 0.96f),
                        dimmingPreset = null,
                        antiGlareSoftDisplay = false,
                        enableMagnifierViewport = true,
                    )
                }
            }
            AssistUserTier.TOTALLY_BLIND -> {
                setVoiceMuted(false)
                setAcousticProfile(AcousticProfile.STANDARD)
                _uiState.update { it.copy(userTier = AssistUserTier.TOTALLY_BLIND) }
                updateEnhancementConfig {
                    it.copy(
                        viewerMode = DisplayViewerMode.TESTER_TRANSLUCENT,
                        enableLightPerceptionBlocks = false,
                    )
                }
                speakImmediateSceneBrief(prefix = "全盲导盲")
            }
        }
    }

    fun cycleUserTier() {
        val tiers = AssistUserTier.entries
        setUserTier(tiers[(uiState.value.userTier.ordinal + 1) % tiers.size])
    }

    fun stepUserTier(delta: Int): AssistUserTier {
        val tiers = AssistUserTier.entries
        val cur = uiState.value.userTier.ordinal
        val next = tiers[((cur + delta) % tiers.size + tiers.size) % tiers.size]
        setUserTier(next)
        return next
    }

    fun setEyesFreeMenuOpen(open: Boolean) {
        _uiState.update {
            if (it.eyesFreeMenuOpen == open) it else it.copy(eyesFreeMenuOpen = open)
        }
    }

    fun setObstacleSensitivity(tier: ObstacleSensitivityTier) {
        _uiState.update { it.copy(obstacleSensitivity = tier) }
    }

    fun cycleObstacleSensitivity(): ObstacleSensitivityTier {
        val entries = ObstacleSensitivityTier.entries
        val next = entries[(uiState.value.obstacleSensitivity.ordinal + 1) % entries.size]
        setObstacleSensitivity(next)
        return next
    }

    fun stepObstacleSensitivity(delta: Int): ObstacleSensitivityTier {
        val entries = ObstacleSensitivityTier.entries
        val cur = uiState.value.obstacleSensitivity.ordinal
        val next = entries[(cur + delta.coerceIn(-1, 1)).coerceIn(0, entries.lastIndex)]
        setObstacleSensitivity(next)
        return next
    }

    fun effectiveDimmingPreset(): DimmingGlarePreset {
        val cur = uiState.value
        cur.enhancementConfig.dimmingPreset?.let { return it }
        return if (cur.userTier == AssistUserTier.SEVERE_DARK) {
            DimmingGlarePreset.EXTREME_95
        } else {
            DimmingGlarePreset.STANDARD_78
        }
    }

    fun setDimmingGlarePreset(preset: DimmingGlarePreset) {
        updateEnhancementConfig {
            it.copy(
                dimmingPreset = preset,
                backgroundDimAlpha = preset.dimAlpha.coerceIn(0.70f, 0.96f),
                antiGlareSoftDisplay = preset.antiGlareSoftDisplay,
            )
        }
    }

    fun cycleDimmingGlarePreset(): DimmingGlarePreset {
        val entries = DimmingGlarePreset.entries
        val cur = effectiveDimmingPreset().ordinal
        val next = entries[(cur + 1) % entries.size]
        setDimmingGlarePreset(next)
        return next
    }

    fun stepDimmingGlarePreset(delta: Int): DimmingGlarePreset {
        val entries = DimmingGlarePreset.entries
        val cur = effectiveDimmingPreset().ordinal
        val next = entries[(cur + delta.coerceIn(-1, 1)).coerceIn(0, entries.lastIndex)]
        setDimmingGlarePreset(next)
        return next
    }

    /**
     * Eyes-free on-demand terse spoken scene summary for Totally Blind users (or controller shortcut).
     */
    fun speakImmediateSceneBrief(prefix: String? = null) {
        val cur = uiState.value
        val parts = ArrayList<String>(3)
        if (!prefix.isNullOrBlank()) parts += prefix
        val primary = cur.primaryHazard
        val topSign = cur.salient2DDetections.firstOrNull()
        if (cur.trackingHealth == TrackingHealth.LOST) {
            parts += "追踪丢失，暂停感知"
        } else if (!cur.hasFreshEnvironmentFrame || primary?.risk == RiskLevel.UNKNOWN) {
            parts += "暂无可靠空间数据"
        } else if (primary != null && primary.distanceM.isFinite() && primary.distanceM >= 0f) {
            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
            val lbl = primary.label ?: primary.semantic.displayNameZh
            parts += "$dir$lbl${formatTerseDistanceZh(primary.distanceM)}"
        } else {
            val clearM = cur.rangefinder.slantDistanceM
            if (clearM != null && clearM.isFinite()) {
                parts += "测得距离${formatTerseDistanceZh(clearM)}"
            } else {
                parts += "暂未检出障碍"
            }
        }
        if (topSign != null) {
            parts += topSign.formatAnnouncementZh()
        }
        val nearestElev = cur.elevationMarkers.minByOrNull { it.distanceM }
        if (nearestElev != null && nearestElev.distanceM <= 3.6f) {
            parts += "前方${formatTerseDistanceZh(nearestElev.distanceM)}${nearestElev.labelZh}"
        }
        val text = parts.joinToString("，")
        val stamp = lastFrameStamp.copy(
            timeNs = lastFrameStamp.timeNs + frameReceivedAt.elapsedNow().inWholeNanoseconds,
        )
        if (cur.audioEnabled) {
            feedbackArbiter.submit(
                FeedbackEvent.VoiceAnnouncement(
                    id = "eyes_free_brief",
                    priority = FeedbackPriority.HIGH,
                    stamp = stamp,
                    text = text,
                    cooldownKey = null,
                ),
            )
        }
        _uiState.update { it.copy(lastAnnouncement = text) }
    }

    /**
     * Triggered by the PICO voice key, iPad two-finger double-tap, or voice droplet icon:
     * immediately ducks ongoing TTS speech so the mic hears the user cleanly, emits a subtle confirmation
     * pulse, opens the direct command window, and starts platform PTT listening.
     */
    fun triggerVoicePushToTalk(source: VoiceTriggerSource = VoiceTriggerSource.CONTROLLER_PTT) {
        if (assistantHandoff?.isActive == true) return
        if (handGestureTracker.speechPending) {
            // A standard UI pinch can also click the microphone. Consume only one request.
            handGestureTracker.reset()
        } else if (!perception.beginSpeech()) return
        startVoiceCapture(source)
    }

    private fun sampleAssistantHands(
        scope: CoroutineScope,
        frame: SensorFrame,
        speechBlocked: Boolean,
        horizSpeedMps: Float,
    ) {
        val menuOpen = _uiState.value.eyesFreeMenuOpen
        val hands = frame.assistantHands.takeUnless {
            frame.health == TrackingHealth.LOST ||
                commandWindowActive ||
                assistantHandoff?.isActive == true ||
                frame.voicePttButtonActive ||
                (!menuOpen && (frame.primaryTriggerActive || frame.secondaryTriggerActive))
        }
        when (val outcome = handGestureTracker.sample(
            hands = hands,
            nowNs = frame.stamp.timeNs,
            menuOpen = menuOpen,
            allowMenuSummon = horizSpeedMps <= 0.55f,
        )) {
            EyesFreeHandGestureTracker.Outcome.BeginSpeechSnapshot -> {
                if (speechBlocked || !perception.beginSpeech(fromPinch = true)) {
                    handGestureTracker.reset()
                }
            }
            EyesFreeHandGestureTracker.Outcome.CancelSpeechSnapshot -> perception.endSpeech()
            EyesFreeHandGestureTracker.Outcome.Speak -> {
                if (speechBlocked) perception.endSpeech()
                else startVoiceCapture(VoiceTriggerSource.HAND_PINCH)
            }
            EyesFreeHandGestureTracker.Outcome.HandoffAssistant -> {
                if (speechBlocked) {
                    perception.endSpeech()
                } else {
                    // The platform can require a main-thread hop. Do not suspend the safety loop.
                    assistantHandoff = scope.launch {
                        val accepted = voiceControlPort.requestSystemAssistant()
                        if (!isActive) return@launch
                        if (accepted) {
                            feedbackArbiter.resetAudio()
                            perception.endSpeech()
                        } else startVoiceCapture(VoiceTriggerSource.HAND_PINCH)
                    }
                }
            }
            is EyesFreeHandGestureTracker.Outcome.Menu -> {
                if (outcome.cancelPendingSpeech) perception.endSpeech()
                if (outcome.action.kind == HandMenuActionKind.TOGGLE) {
                    _uiState.update { it.copy(eyesFreeMenuOpen = !it.eyesFreeMenuOpen) }
                }
                _handMenuActions.tryEmit(outcome.action)
            }
            null -> Unit
        }
    }

    private fun startVoiceCapture(source: VoiceTriggerSource) {
        if (!voiceControlPort.isSpeechRecognitionAvailable) {
            perception.endSpeech()
            val scope = activeScope
            if (scope != null) {
                assistantHandoff = scope.launch {
                    val accepted = voiceControlPort.requestSystemAssistant()
                    if (!isActive) return@launch
                    if (accepted) {
                        feedbackArbiter.resetAudio()
                    } else {
                        speakImmediateSceneBrief(prefix = "当前路况")
                    }
                }
            } else {
                speakImmediateSceneBrief(prefix = "当前路况")
            }
            return
        }
        if (!voiceControlPort.prepareMicrophone()) {
            perception.endSpeech()
            return
        }
        perception.confirmSpeechStart()
        if (uiState.value.primaryHazard?.risk != RiskLevel.CRITICAL) feedbackArbiter.resetAudio()
        openCommandWindow(durationMs = 9000L)
        val stamp = currentVoiceStamp()
        feedbackArbiter.submitHaptic(
            FeedbackEvent.HapticPulse(
                id = "voice_ptt_tick",
                priority = FeedbackPriority.HIGH,
                stamp = stamp,
                target = HapticTarget.BOTH,
                level = 130,
                frequencyHz = 180,
                durationMs = 70,
                patternLabel = "语音按键唤醒",
            ),
        )
        _uiState.update {
            it.copy(
                voiceTelemetry = it.voiceTelemetry.copy(
                    state = VoiceListeningState.PTT_ACTIVE,
                    lastActionSummaryZh = "正在聆听指令...",
                ),
            )
        }
        voiceControlPort.triggerPushToTalk(source)
    }

    /**
     * Entry point for recognized speech transcripts from both PICO Android `SpeechRecognizer` and
     * iPadOS `SFSpeechRecognizer`. Parses wake-word & PTT commands identically across platforms.
     */
    fun submitVoiceTranscript(
        transcript: String,
        source: VoiceTriggerSource = VoiceTriggerSource.WAKE_WORD,
    ): Boolean {
        val clean = transcript.trim()
        if (clean.isEmpty()) {
            if (commandWindowActive) finishUnheard("没听清")
            return false
        }

        // Anti-self-echo guard: ignore passive wake-word transcripts that merely echo our own last announcement
        if (source == VoiceTriggerSource.WAKE_WORD && !commandWindowActive && clean == uiState.value.lastAnnouncement) {
            return false
        }

        return when (val outcome = VoiceCommandParser.parse(clean, source, commandWindowActive)) {
            is VoiceParseOutcome.Ignored -> {
                if (source != VoiceTriggerSource.WAKE_WORD) {
                    perception.endSpeech()
                    commandWindowActive = false
                    commandWindowExpiryJob?.cancel()
                    speakVoiceControlFeedback("没听清")
                    _uiState.update { it.copy(voiceTelemetry = it.voiceTelemetry.copy(state = VoiceListeningState.WAKE_ARMED)) }
                }
                false
            }
            is VoiceParseOutcome.WakeAcknowledged -> {
                openCommandWindow(durationMs = 8500L)
                speakVoiceControlFeedback("在，请说")
                _uiState.update {
                    it.copy(
                        voiceTelemetry = it.voiceTelemetry.copy(
                            state = VoiceListeningState.COMMAND_WINDOW,
                            lastTranscript = clean,
                            lastActionSummaryZh = "已唤醒，请说指令",
                        ),
                    )
                }
                true
            }
            is VoiceParseOutcome.Matched -> {
                commandWindowActive = false
                commandWindowExpiryJob?.cancel()
                executeVoiceIntent(outcome.intent, outcome.confirmationZh, clean)
                perception.endSpeech()
                true
            }
        }
    }

    private fun abortSpeechCapture() {
        if (handGestureTracker.speechPending || assistantHandoff?.isActive == true) perception.endSpeech()
        assistantHandoff?.cancel()
        assistantHandoff = null
        handGestureTracker.reset()
        if (!commandWindowActive) return
        commandWindowActive = false
        commandWindowExpiryJob?.cancel()
        perception.endSpeech()
        voiceControlPort.stopListening()
        voiceControlPort.startAlwaysOnWakeListening()
        _uiState.update { it.copy(voiceTelemetry = VoiceControlTelemetry(state = VoiceListeningState.WAKE_ARMED)) }
    }

    /** An explicit microphone request was declined. Hands and local OCR stay available. */
    fun notifyMicrophoneDenied() {
        abortSpeechCapture()
        val text = "麦克风未授权"
        val state = uiState.value
        if (state.primaryHazard?.risk != RiskLevel.CRITICAL && state.elevationMarkers.none { it.isImmediateStep() } &&
            state.trackingHealth != TrackingHealth.LOST
        ) speakVoiceControlFeedback(text)
        _uiState.update { it.copy(voiceTelemetry = VoiceControlTelemetry(
            state = VoiceListeningState.UNAVAILABLE, lastActionSummaryZh = text,
        )) }
    }

    private fun finishUnheard(text: String) {
        perception.endSpeech()
        commandWindowActive = false
        commandWindowExpiryJob?.cancel()
        speakVoiceControlFeedback(text)
        _uiState.update {
            it.copy(voiceTelemetry = it.voiceTelemetry.copy(
                state = voiceControlPort.listeningState.value,
                lastActionSummaryZh = text,
            ))
        }
    }

    private fun openCommandWindow(durationMs: Long) {
        commandWindowActive = true
        commandWindowExpiryJob?.cancel()
        commandWindowExpiryJob = activeScope?.launch {
            delay(durationMs)
            abortSpeechCapture()
            _uiState.update {
                if (it.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW ||
                    it.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE
                ) {
                    it.copy(voiceTelemetry = it.voiceTelemetry.copy(state = VoiceListeningState.WAKE_ARMED))
                } else {
                    it
                }
            }
        }
    }

    private fun executeVoiceIntent(
        intent: VoiceCommandIntent,
        defaultConfirmationZh: String,
        rawTranscript: String,
    ) {
        var spokenReply: String? = defaultConfirmationZh
        when (intent) {
            is VoiceCommandIntent.SwitchTier -> {
                setUserTier(intent.tier)
                if (intent.tier == AssistUserTier.TOTALLY_BLIND) {
                    // setUserTier(TOTALLY_BLIND) already speaks the scene brief
                    spokenReply = null
                }
            }
            is VoiceCommandIntent.SwitchClinicalColor -> {
                val chosen = intent.profile ?: nextClinicalColorProfile()
                setClinicalColorProfile(chosen)
                spokenReply = chosen.labelZh
            }
            is VoiceCommandIntent.SwitchLowVisionSubType -> {
                setLowVisionSubType(intent.subType)
                spokenReply = intent.subType.shortTagZh
            }
            is VoiceCommandIntent.SetObstacleSensitivity -> {
                setObstacleSensitivity(intent.tier)
                spokenReply = "避障灵敏度，${intent.tier.labelZh}"
            }
            is VoiceCommandIntent.AdjustDimmingGlare -> {
                val chosen = intent.preset ?: stepDimmingGlarePreset(intent.stepDelta)
                if (intent.preset != null) setDimmingGlarePreset(chosen)
                spokenReply = chosen.labelZh
            }
            is VoiceCommandIntent.SetBiopticFilter -> {
                setBiopticFilterMode(intent.mode)
            }
            is VoiceCommandIntent.SetBiopticZoom -> {
                setBiopticZoomFactor(intent.zoomFactor)
            }
            is VoiceCommandIntent.SearchSemanticTarget -> {
                if (intent.category == null) {
                    perception.stopInspection()
                    setTargetSearchCategory(null)
                } else {
                    activeScope?.let { perception.startSearch(it, intent) }
                    spokenReply = null
                }
            }
            is VoiceCommandIntent.SetImpairmentSim -> {
                setVisionImpairmentSim(intent.simMode)
            }
            VoiceCommandIntent.AnnounceRoadBrief -> {
                speakImmediateSceneBrief()
                spokenReply = null
            }
            VoiceCommandIntent.AnnounceRange -> {
                setRangefinderEnabled(true)
                val rf = perception.pressedRange() ?: uiState.value.rangefinder
                val d = rf.slantDistanceM
                val c = rf.horizontalClearanceM
                spokenReply = if (d != null && c != null) {
                    "前方${(d * 10f).toInt() / 10f}米，净空${(c * 10f).toInt() / 10f}米"
                } else {
                    "当前无测距回波"
                }
            }
            is VoiceCommandIntent.SetRangefinder -> {
                setRangefinderEnabled(intent.enabled)
            }
            VoiceCommandIntent.MeasureWidth -> {
                setRangefinderEnabled(true)
                val hit = (perception.pressedRange() ?: uiState.value.rangefinder).hitPointWorld
                if (hit == null) {
                    spokenReply = "没有测距回波"
                } else {
                    markRangefinderWidthPoint(hit)
                    val sp = uiState.value.rangefinder.measuredSpanM
                    spokenReply = if (sp != null) {
                        "两点间距约${(sp * 100f).toInt() / 100f}米"
                    } else "记下了第一点"
                }
            }
            VoiceCommandIntent.StopInspection -> {
                perception.stopInspection()
                setTargetSearchCategory(null)
                if (uiState.value.primaryHazard?.risk != RiskLevel.CRITICAL &&
                    uiState.value.elevationMarkers.none { it.isImmediateStep() }
                ) feedbackArbiter.resetAudio()
                spokenReply = null
            }
            VoiceCommandIntent.ReadTextOcr, VoiceCommandIntent.IdentifyObject, is VoiceCommandIntent.Inspect -> {
                val q = when (intent) {
                    is VoiceCommandIntent.Inspect -> intent.query
                    VoiceCommandIntent.ReadTextOcr -> SceneQuestion(SceneQuestion.Kind.TEXT)
                    else -> SceneQuestion(SceneQuestion.Kind.OBJECT)
                }
                if (uiState.value.trackingHealth == TrackingHealth.LOST || lastFrameStamp == Stamp(0, 0)) {
                    spokenReply = "暂时没有画面"
                } else {
                    activeScope?.let { perception.inspect(it, q) }
                    spokenReply = null
                }
            }
            is VoiceCommandIntent.ToggleMagnifier -> {
                val targetVal = intent.enabled ?: !uiState.value.enhancementConfig.enableMagnifierViewport
                updateEnhancementConfig { it.copy(enableMagnifierViewport = targetVal) }
                if (!targetVal) {
                    perception.stopInspection()
                } else if (usesLineReader) {
                    activeScope?.let { perception.inspect(it, SceneQuestion(SceneQuestion.Kind.TEXT)) }
                    spokenReply = null
                }
            }
            is VoiceCommandIntent.StartNavigation -> {
                navigationPort.startDestinationByName(intent.destinationName)
            }
            VoiceCommandIntent.StopNavigation -> {
                navigationPort.stopGuidance()
            }
            is VoiceCommandIntent.ChangeSpeechRate -> {
                val rate = intent.percent ?: (uiState.value.speechRatePercent + intent.steps * SpeechRate.STEP)
                setSpeechRatePercent(rate)
                spokenReply = null
            }
            is VoiceCommandIntent.SetVoiceMuted -> {
                if (!intent.muted) {
                    setVoiceMuted(false)
                } else {
                    // Speak short confirmation before muting
                    speakVoiceControlFeedback("已静音")
                    setVoiceMuted(true)
                    spokenReply = null
                }
            }
            is VoiceCommandIntent.SetAcousticProfile -> {
                setAcousticProfile(intent.profile)
            }
            is VoiceCommandIntent.SetInspectorOpen -> {
                _uiState.update { it.copy(voiceRequestedDrawerOpen = intent.open) }
            }
            is VoiceCommandIntent.SetControlMenuOpen -> {
                _uiState.update {
                    it.copy(
                        voiceRequestedMenuOpen = intent.open,
                        voiceMenuRequestEpoch = it.voiceMenuRequestEpoch + 1L,
                    )
                }
            }
            VoiceCommandIntent.NextDemoScene -> {
                if (uiState.value.registration != null) spokenReply = "当前为实景"
                else _uiState.update { it.copy(voiceSceneCycleCounter = it.voiceSceneCycleCounter + 1L) }
            }
        }

        if (spokenReply != null) {
            speakVoiceControlFeedback(spokenReply)
        }
        _uiState.update {
            it.copy(
                voiceTelemetry = it.voiceTelemetry.copy(
                    state = VoiceListeningState.WAKE_ARMED,
                    lastTranscript = rawTranscript,
                    lastActionSummaryZh = spokenReply ?: defaultConfirmationZh,
                ),
            )
        }
    }

    /** Direct spoken and tactile confirmation for eyes-free control menu navigation. */
    fun announceUiControlFeedback(text: String, hapticConfirm: Boolean = false) {
        val stamp = currentVoiceStamp()
        val state = uiState.value
        if (hapticConfirm) {
            feedbackArbiter.submit(
                FeedbackEvent.HapticPulse(
                    id = "ui_ctrl_haptic_${stamp.timeNs}",
                    priority = FeedbackPriority.NORMAL,
                    stamp = stamp,
                    target = HapticTarget.BOTH,
                    level = 135,
                    frequencyHz = 175,
                    durationMs = 55,
                    patternLabel = "控制反馈",
                ),
            )
        }
        val safeToSpeak = state.primaryHazard?.risk != RiskLevel.CRITICAL &&
            state.elevationMarkers.none { it.isImmediateStep() }
        if (state.audioEnabled && safeToSpeak && text.isNotBlank()) {
            feedbackArbiter.submit(
                FeedbackEvent.VoiceAnnouncement(
                    id = "ui_ctrl_voice_${stamp.timeNs}",
                    priority = FeedbackPriority.HIGH,
                    stamp = stamp,
                    text = text,
                    cooldownKey = null,
                ),
            )
            _uiState.update { it.copy(lastAnnouncement = text) }
        }
    }

    private fun speakVoiceControlFeedback(text: String) {
        val stamp = currentVoiceStamp()
        if (uiState.value.audioEnabled) {
            feedbackArbiter.submit(
                FeedbackEvent.VoiceAnnouncement(
                    id = "voice_ctrl_ack_${stamp.timeNs}",
                    priority = FeedbackPriority.HIGH,
                    stamp = stamp,
                    text = text,
                    cooldownKey = null,
                ),
            )
        }
        _uiState.update { it.copy(lastAnnouncement = text) }
    }

    private fun currentVoiceStamp(): Stamp = lastFrameStamp.copy(
        timeNs = lastFrameStamp.timeNs + frameReceivedAt.elapsedNow().inWholeNanoseconds,
    )

    fun setBackgroundDimAlpha(alpha: Float) {
        if (alpha.isFinite()) updateEnhancementConfig { it.copy(backgroundDimAlpha = alpha.coerceIn(0.70f, 0.96f)) }
    }

    /** Absolute percentage for settings restoration and spoken rates. */
    fun setSpeechRatePercent(percent: Int, announce: Boolean = true) {
        val rate = SpeechRate.bounded(percent)
        val text = "语速 ${rate}%"
        feedbackArbiter.setSpeechRatePercent(rate)
        val current = uiState.value
        val notify = announce && current.primaryHazard?.risk != RiskLevel.CRITICAL &&
            current.elevationMarkers.none { it.isImmediateStep() } && current.trackingHealth != TrackingHealth.LOST
        rateNoticeExpiry?.cancel()
        _uiState.update { it.copy(speechRatePercent = rate, speechRateNotice = text.takeIf { notify }) }
        if (!notify) return
        if (!commandWindowActive && assistantHandoff?.isActive != true) speakVoiceControlFeedback("语速百分之$rate")
        rateNoticeExpiry = activeScope?.launch {
            delay(2_400L)
            _uiState.update { it.copy(speechRateNotice = null) }
        }
    }

    /** One detent per action. A centred click returns to the engine's natural rate. */
    fun adjustSpeechRate(direction: Int) {
        val rate = if (direction == 0) SpeechRate.NORMAL
            else uiState.value.speechRatePercent + direction.coerceIn(-1, 1) * SpeechRate.STEP
        setSpeechRatePercent(rate)
    }

    fun setAcousticProfile(profile: AcousticProfile) {
        _uiState.update { it.copy(acousticProfile = profile) }
        if (profile == AcousticProfile.HAPTIC_ONLY) silenceAudio()
    }

    fun cycleAcousticProfile() {
        val profiles = AcousticProfile.entries
        setAcousticProfile(profiles[(uiState.value.acousticProfile.ordinal + 1) % profiles.size])
    }

    fun toggleLightPerceptionMode() {
        updateEnhancementConfig { it.copy(enableLightPerceptionBlocks = !it.enableLightPerceptionBlocks) }
    }

    fun toggleMagnifierViewport() {
        updateEnhancementConfig { it.copy(enableMagnifierViewport = !it.enableMagnifierViewport) }
    }

    fun setRecognitionMode(mode: RecognitionMode) {
        if (mode == uiState.value.recognitionMode || privacyPolicy == PrivacyPolicy.LOCAL_SECURE_ONLY) return
        abortSpeechCapture()
        perception.reset()
        _uiState.update { it.copy(recognitionMode = mode) }
    }

    fun cycleContrastPreset() {
        val presets = ContrastPreset.entries
        val current = _uiState.value.enhancementConfig.preset
        val next = presets[(presets.indexOf(current) + 1) % presets.size]
        updateEnhancementConfig { it.copy(preset = next) }
    }

    private fun nextClinicalColorProfile(): ClinicalColorProfile {
        val all = ClinicalColorProfile.entries
        val cur = _uiState.value.enhancementConfig.clinicalProfile
        return all[(all.indexOf(cur) + 1) % all.size]
    }

    fun setClinicalColorProfile(profile: ClinicalColorProfile) {
        updateEnhancementConfig { it.copy(clinicalProfile = profile) }
    }

    fun cycleClinicalColorProfile() {
        setClinicalColorProfile(nextClinicalColorProfile())
    }

    fun stepClinicalColorProfile(delta: Int): ClinicalColorProfile {
        val all = ClinicalColorProfile.entries
        val cur = _uiState.value.enhancementConfig.clinicalProfile.ordinal
        val next = all[((cur + delta) % all.size + all.size) % all.size]
        setClinicalColorProfile(next)
        return next
    }

    fun setLowVisionSubType(subType: LowVisionSubType) {
        updateEnhancementConfig {
            it.copy(
                lowVisionSubType = subType,
                // The central minified view replaces the bioptic crop. A separate
                // short line can still be enlarged outside that reserved view.
                enableMagnifierViewport = it.enableMagnifierViewport &&
                    (usesLineReader || subType != LowVisionSubType.TUNNEL_VISION_MINIFY),
            )
        }
    }

    fun cycleLowVisionSubType() {
        val all = LowVisionSubType.entries
        val cur = _uiState.value.enhancementConfig.lowVisionSubType
        setLowVisionSubType(all[(all.indexOf(cur) + 1) % all.size])
    }

    fun setBiopticFilterMode(mode: BiopticFilterMode) {
        updateEnhancementConfig { it.copy(biopticFilterMode = mode, enableMagnifierViewport = true) }
    }

    fun cycleBiopticFilterMode() {
        val all = BiopticFilterMode.entries
        val cur = _uiState.value.enhancementConfig.biopticFilterMode
        setBiopticFilterMode(all[(all.indexOf(cur) + 1) % all.size])
    }

    fun setBiopticZoomFactor(zoomFactor: Int) {
        val clamped = zoomFactor.coerceIn(2, 6)
        updateEnhancementConfig { it.copy(biopticZoomFactor = clamped, enableMagnifierViewport = true) }
    }

    fun cycleBiopticZoomFactor() {
        val cur = _uiState.value.enhancementConfig.biopticZoomFactor
        val next = when {
            cur < 3 -> 4
            cur < 5 -> 6
            else -> 2
        }
        setBiopticZoomFactor(next)
    }

    fun setTargetSearchCategory(category: TargetSearchCategory?) {
        _uiState.update { it.copy(targetSearchCategory = category) }
    }

    fun cycleTargetSearchCategory() {
        val sequence: List<TargetSearchCategory?> = listOf(null) + TargetSearchCategory.entries
        val cur = _uiState.value.targetSearchCategory
        val idx = sequence.indexOf(cur).coerceAtLeast(0)
        val next = sequence[(idx + 1) % sequence.size]
        setTargetSearchCategory(next)
    }

    fun setVisionImpairmentSim(simMode: VisionImpairmentSimMode) {
        _uiState.update { it.copy(visionImpairmentSim = simMode) }
    }

    fun cycleVisionImpairmentSim() {
        val all = VisionImpairmentSimMode.entries
        val cur = _uiState.value.visionImpairmentSim
        setVisionImpairmentSim(all[(all.indexOf(cur) + 1) % all.size])
    }

    fun setVoiceMuted(muted: Boolean) {
        _uiState.update { it.copy(voiceMuted = muted) }
        if (muted) silenceAudio()
    }

    fun setRangefinderEnabled(enabled: Boolean) {
        rangefinderEnabled = enabled
        if (!enabled) {
            rangeAnchorA = null
            rangeAnchorB = null
            lastValidRangeReading = null
            lastValidRangeNs = 0L
        }
        _uiState.update {
            it.copy(
                rangefinder = if (enabled) {
                    it.rangefinder.copy(enabled = true)
                } else {
                    RangefinderReading(enabled = false)
                },
            )
        }
    }

    fun toggleRangefinder() {
        setRangefinderEnabled(!rangefinderEnabled)
    }

    fun markRangefinderWidthPoint() {
        markRangefinderWidthPoint(uiState.value.rangefinder.hitPointWorld ?: return)
    }

    private fun markRangefinderWidthPoint(hit: Vec3) {
        if (rangeAnchorA == null || rangeAnchorB != null) {
            rangeAnchorA = hit
            rangeAnchorB = null
        } else {
            rangeAnchorB = hit
        }
        val a = rangeAnchorA
        val b = rangeAnchorB
        val span = if (a != null && b != null) {
            val dx = b.x - a.x
            val dz = b.z - a.z
            kotlin.math.sqrt(dx * dx + dz * dz)
        } else {
            null
        }
        _uiState.update {
            it.copy(
                rangefinder = it.rangefinder.copy(
                    anchorA = a,
                    anchorB = b,
                    measuredSpanM = span,
                    isSpanPassable = span?.let { s -> s >= 0.75f },
                ),
            )
        }
    }

    fun clearRangefinderWidthPoints() {
        rangeAnchorA = null
        rangeAnchorB = null
        _uiState.update {
            it.copy(
                rangefinder = it.rangefinder.copy(
                    anchorA = null,
                    anchorB = null,
                    measuredSpanM = null,
                    isSpanPassable = null,
                ),
            )
        }
    }

    fun pinRangefinderWidthSpan(pointA: Vec3, pointB: Vec3) {
        rangeAnchorA = pointA
        rangeAnchorB = pointB
        val dx = pointB.x - pointA.x
        val dz = pointB.z - pointA.z
        val span = kotlin.math.sqrt(dx * dx + dz * dz)
        _uiState.update {
            it.copy(
                rangefinder = it.rangefinder.copy(
                    anchorA = pointA,
                    anchorB = pointB,
                    measuredSpanM = span,
                    isSpanPassable = span >= 0.75f,
                ),
            )
        }
    }

    private fun silenceAudio() {
        hazardAudio.reset()
        feedbackArbiter.resetAudio()
    }

    /** Immediately enters fail-closed LOST state when a platform sensor session stalls or is interrupted. */
    fun notifySensorInterrupted() {
        val firstLoss = uiState.value.trackingHealth != TrackingHealth.LOST
        abortSpeechCapture()
        stepFeedback.reset()
        resetSignWatch()
        pointingEngine.reset()
        inputNormalizer.reset()
        rangeAnchorA = null
        rangeAnchorB = null
        frameTimeoutJob?.cancel()
        frameTimeoutJob = null
        perception.reset()
        if (lastPublishedLightGrid != null) hadTrackingLossClear = true
        if (lastDomeActivationOnsetNs >= 0L) domeClearedByLoss = true
        lastPublishedLightGrid = null
        lastLightGridChangeNs = 0L
        resetPulse()
        hapticGate.reset()
        resetViewport()
        lastValidRangeReading = null
        lastValidRangeNs = 0L
        if (firstLoss && uiState.value.audioEnabled) {
            feedbackArbiter.submitVoice(FeedbackEvent.VoiceAnnouncement(
                "voice_interrupted", FeedbackPriority.CRITICAL, currentVoiceStamp(), "追踪丢失，暂停感知",
                cooldownKey = "tracking_unknown",
            ))
        }
        sceneRenderer.clear()
        peripheralLightArray.clear()
        _uiState.update {
            it.copy(
                trackingHealth = TrackingHealth.LOST,
                registration = null, rangeView = null,
                biopticFrame = null, depthEdgeSegments = emptyList(),
                lastAnnouncement = "追踪丢失，暂停感知",
                hasFreshEnvironmentFrame = false,
                latestCameraFrame = null,
                salient2DDetections = emptyList(),
                hazards = emptyList(),
                primaryHazard = null,
                pointingTarget = null,
                drawCommandCount = 0,
                magnifierFrame = null,
                lightPerceptionGrid = null,
                rangefinder = RangefinderReading(enabled = rangefinderEnabled),
                walkableOverlay = WalkableGroundOverlay(),
                elevationMarkers = emptyList(),
            )
        }
    }

    internal fun processFrame(scope: CoroutineScope, rawFrame: SensorFrame) {
        if (frameLoopJob?.isActive == true) {
            frameTimeoutJob?.cancel()
            frameTimeoutJob = scope.launch {
                delay(1500L)
                notifySensorInterrupted()
            }
        }

        val frame = inputNormalizer.normalize(rawFrame)
        lastFrameStamp = frame.stamp
        frameReceivedAt = TimeSource.Monotonic.markNow()
        if (currentWorldEpoch != frame.stamp.worldEpoch) {
            handGestureTracker.reset()
            if (assistantHandoff?.isActive == true || _uiState.value.registration != null ||
                _uiState.value.hasFreshEnvironmentFrame
            ) abortSpeechCapture()
            hazardAudio.reset()
            stepFeedback.reset()
            resetSignWatch()
            perception.reset()
            lastPublishedLightGrid = null
            lastLightGridChangeNs = 0L
            lastLightActivationOnsetNs = -1L
            hadTrackingLossClear = false
            lastDomeActivationOnsetNs = -1L
            domeClearedByLoss = false
            resetPulse()
            hapticGate.reset()
            resetViewport()
            rangeAnchorA = null
            rangeAnchorB = null
            lastValidRangeReading = null
            lastValidRangeNs = 0L
            peripheralLightArray.clear()
            feedbackArbiter.reset()
            _uiState.update {
                it.copy(
                    magnifierFrame = null, biopticFrame = null, lightPerceptionGrid = null, lastRecognition = null,
                    latestCameraFrame = null, salient2DDetections = emptyList(), depthEdgeSegments = emptyList(),
                    rangefinder = RangefinderReading(enabled = rangefinderEnabled),
                )
            }
            currentWorldEpoch = frame.stamp.worldEpoch
        }

        // 1. Fast Safety Loop: Obstacle Perception
        val hazards = obstacleEngine.evaluate(frame, emptyList(), _uiState.value.obstacleSensitivity)
        val primaryHazard = hazards.firstOrNull()
        if (frame.health == TrackingHealth.LOST || primaryHazard?.risk == RiskLevel.CRITICAL) abortSpeechCapture()

        // 2. Fast Safety Loop: Pointing Locator
        val pointing = pointingEngine.update(frame)

        // 3. Fast Safety Loop: MR Enhancement Rendering (with < 4 Hz photosensitive reactivation cap after LOST)
        val config = _uiState.value.enhancementConfig
        val rawCommands: List<DrawCommand> = enhancementPlanner.plan(
            frame = frame,
            hazards = hazards,
            pointingTarget = pointing,
            config = config,
        )
        val drawCommands = stabilizeDomeCommands(rawCommands, frame.health, frame.stamp)
        sceneRenderer.render(drawCommands)
        val plannedGrid = enhancementPlanner.planLightGrid(frame, hazards, config)
        val lightGrid = stabilizeLightGrid(plannedGrid, frame.health, frame.stamp)
        if (lightGrid != null) peripheralLightArray.pushGrid(lightGrid) else peripheralLightArray.clear()

        val telemetry = updateHaptics(scope, frame, primaryHazard)

        // 4. Fast Safety Loop: Immediate Hazard Audio / Voice Feedback
        val state = uiState.value
        val speechAvailable = feedbackArbiter.speechAvailable
        if (speechAvailable != lastSpeechAvailable) onSpeechAvailabilityChanged(scope, speechAvailable)
        val announcement = if (state.audioEnabled) {
            hazardAudio.update(frame, hazards, state.acousticProfile, speechAvailable)
        } else null
        val image = frame.capturedImage?.takeIf {
            frame.health != TrackingHealth.LOST && it.stamp.worldEpoch == frame.stamp.worldEpoch &&
                frame.stamp.timeNs - it.stamp.timeNs in 0L..650_000_000L &&
                frame.imageRef?.accessDomain != com.blindassist.contracts.FrameAccessDomain.SECURE_ONLY &&
                privacyPolicy != PrivacyPolicy.LOCAL_SECURE_ONLY
        }
        // A fast turn hides the next image. It must not cancel an utterance already
        // tied to a pair of permitted exposures. Losing readback does cancel it.
        val registration = frame.registration?.let { r ->
            if (r.cameraAwaitingPose && (frame.capturedImage != null || frame.imageRef != null ||
                    privacyPolicy == PrivacyPolicy.LOCAL_SECURE_ONLY || frame.health == TrackingHealth.LOST)
            ) r.copy(cameraAwaitingPose = false) else r
        }
        if (image == null && registration?.cameraAwaitingPose != true &&
            (state.latestCameraFrame != null || state.registration?.cameraAwaitingPose == true)
        ) abortSpeechCapture()
        val registered = frame.registration != null
        val poseChanged = signPose?.let { !ImageSpace.near(it, frame.headPose, .11f, .9992f) } == true
        if (frame.health == TrackingHealth.LOST || privacyPolicy == PrivacyPolicy.LOCAL_SECURE_ONLY) {
            resetSignWatch()
        } else if (image == null || poseChanged) {
            cancelSignScan()
            if (registered || poseChanged) signMemory.clear()
            if (frame.stamp.timeNs - lastSignSeenNs > 4_500_000_000L) lastAnnouncedSignCategory = null
        }
        val activeSigns = signMemory.current(frame.stamp.timeNs, registered)
        val hasFreshEnv = frame.health != TrackingHealth.LOST &&
            (frame.meshSnapshot != null || frame.depthFrame != null)
        val rangeReading = if (frame.health == TrackingHealth.LOST) {
            lastValidRangeReading = null
            lastValidRangeNs = 0L
            RangefinderReading(enabled = rangefinderEnabled)
        } else {
            val rawRange = if (frame.registration != null) {
                RegisteredGround.range(frame, rangefinderEnabled, rangeAnchorA, rangeAnchorB)
            } else DepthSpaceProjector.measureLaserRange(
                enabled = rangefinderEnabled,
                headPose = frame.headPose,
                depthFrame = frame.depthFrame,
                meshSnapshot = frame.meshSnapshot,
                pointingRay = frame.pointingRay,
                detections = activeSigns,
                anchorA = rangeAnchorA,
                anchorB = rangeAnchorB,
            )
            if (frame.registration != null) rawRange else stabilizeRangefinderReading(rawRange, frame.stamp.timeNs)
        }
        val (walkwayOverlay, elevationList) = if (frame.health == TrackingHealth.LOST) {
            WalkableGroundOverlay() to emptyList()
        } else if (frame.registration != null) {
            RegisteredGround.project(frame.registration!!, hazards, activeSigns)
        } else {
            DepthSpaceProjector.analyzeWalkwayAndElevation(
                depthFrame = frame.depthFrame,
                meshSnapshot = frame.meshSnapshot,
                headPose = frame.headPose,
                hazards = hazards,
                detections = activeSigns,
            )
        }
        val immediateStep = elevationList.any { it.isImmediateStep() }
        if (immediateStep) abortSpeechCapture()
        val stepAlert = stepFeedback.update(
            frame, elevationList, state.audioEnabled, primaryHazard?.risk == RiskLevel.CRITICAL ||
                !immediateStep && (commandWindowActive || announcement != null),
        )
        val depthEdges = if (frame.health == TrackingHealth.LOST || !config.enableDepthStepEdges) {
            emptyList()
        } else {
            DepthSpaceProjector.extractDepthDiscontinuitySegments(
                depthFrame = frame.depthFrame,
                headPose = frame.headPose,
                maxRangeM = config.maxRangeM,
            )
        }
        val horizSpeedMps = frame.velocityHint?.let { SpatialMath.length(Vec3(it.x, 0f, it.z)) } ?: 0f
        val vorSuppressed = horizSpeedMps > 0.55f
        val showViewport = config.enabled && config.enableMagnifierViewport && image != null &&
            (!usesLineReader || biopticRequested && config.lowVisionSubType != LowVisionSubType.TUNNEL_VISION_MINIFY &&
                !vorSuppressed && !immediateStep && primaryHazard?.risk != RiskLevel.CRITICAL)
        if (!showViewport) resetViewport()
        _uiState.update {
            it.copy(
                trackingHealth = frame.health,
                registration = registration.takeUnless { frame.health == TrackingHealth.LOST },
                hazards = hazards,
                primaryHazard = primaryHazard,
                pointingTarget = pointing,
                lastAnnouncement = stepAlert ?: announcement ?: it.lastAnnouncement,
                latestCameraFrame = image,
                salient2DDetections = activeSigns,
                drawCommandCount = drawCommands.size,
                controllerMode = frame.controllerMode,
                pointingSource = frame.pointingSource,
                hapticTelemetry = telemetry,
                magnifierFrame = if (showViewport) it.magnifierFrame else null,
                biopticFrame = if (showViewport && !vorSuppressed && config.lowVisionSubType != LowVisionSubType.TUNNEL_VISION_MINIFY) {
                    it.biopticFrame
                } else {
                    null
                },
                vorMotionSuppressed = vorSuppressed,
                lightPerceptionGrid = lightGrid,
                hasFreshEnvironmentFrame = hasFreshEnv,
                rangefinder = rangeReading,
                rangeView = if (frame.health == TrackingHealth.LOST) null else registration?.viewport
                    ?: frame.depthFrame?.let { d -> ImageSpace.depthView(d, frame.headPose) },
                walkableOverlay = walkwayOverlay,
                elevationMarkers = elevationList,
                depthEdgeSegments = depthEdges,
                lastSpatialBeepStampNs = hazardAudio.lastEmittedBeepNs,
                lastSpatialBeepPitchHz = hazardAudio.lastEmittedPitchHz,
            )
        }

        sampleAssistantHands(
            scope = scope,
            frame = frame,
            speechBlocked = immediateStep || frame.health == TrackingHealth.LOST ||
                hazards.any { it.risk == RiskLevel.CRITICAL },
            horizSpeedMps = horizSpeedMps,
        )
        perception.update(
            scope, SceneSample(
                frame = if (registration === frame.registration &&
                    (image != null || frame.capturedImage == null && frame.imageRef == null)
                ) frame else frame.copy(capturedImage = image, imageRef = frame.imageRef.takeIf { image != null },
                    registration = registration),
                point = pointing, signs = activeSigns, hazards = hazards, steps = elevationList,
            ),
        )
        if (frame.health != TrackingHealth.LOST && frame.voicePttButtonActive && !prevControllerPttPressed) {
            prevControllerPttPressed = true
            triggerVoicePushToTalk(VoiceTriggerSource.CONTROLLER_PTT)
        } else if (!frame.voicePttButtonActive) {
            prevControllerPttPressed = false
        }
        if (image != null) scanSigns(scope, image, frame.stamp, frame.depthFrame, frame.headPose)
        if (showViewport) updateViewport(scope, image, pointing?.takeIf { it.isLocked && it.hasImageProjection }, config)
    }

    private fun onSpeechAvailabilityChanged(scope: CoroutineScope, available: Boolean) {
        lastSpeechAvailable = available
        speechNoticeExpiry?.cancel()
        speechNoticeExpiry = null
        val notice = if (available) null else "语音不可用 · 已改用提示音"
        _uiState.update { it.copy(speechAvailable = available, speechEngineNotice = notice) }
        if (notice != null) speechNoticeExpiry = scope.launch {
            delay(6_000L)
            _uiState.update { it.copy(speechEngineNotice = null) }
        }
    }

    private fun resetPulse() {
        pulseExpiry?.cancel()
        pulseExpiry = null
        lastPulseNs = null
    }

    /**
     * Enforces photosensitive safety (<= 3 Hz onset-to-onset reactivation period on rapid LOST <-> TRACKING chatter)
     * while preserving 0 ms immediate Fail-Closed clearing whenever [planned] is null.
     */
    private fun stabilizeLightGrid(
        planned: LightPerceptionGrid?,
        health: TrackingHealth,
        stamp: Stamp,
    ): LightPerceptionGrid? {
        if (planned == null) {
            if (lastPublishedLightGrid != null && health == TrackingHealth.LOST) {
                hadTrackingLossClear = true
            }
            lastPublishedLightGrid = null
            lastLightGridChangeNs = 0L
            return null
        }
        val prev = lastPublishedLightGrid
        if (prev == null) {
            if (hadTrackingLossClear &&
                lastLightActivationOnsetNs >= 0L &&
                stamp.timeNs - lastLightActivationOnsetNs in 0L until reactivationPeriodNs
            ) {
                return null
            }
            hadTrackingLossClear = false
            lastLightActivationOnsetNs = stamp.timeNs
            lastPublishedLightGrid = planned
            lastLightGridChangeNs = stamp.timeNs
            return planned
        }
        if (prev.cells == planned.cells) {
            lastPublishedLightGrid = planned
            return planned
        }
        val elapsedNs = stamp.timeNs - lastLightGridChangeNs
        return if (elapsedNs in 1 until 260_000_000L) {
            prev.copy(stamp = stamp)
        } else {
            lastPublishedLightGrid = planned
            lastLightGridChangeNs = stamp.timeNs
            planned
        }
    }

    private fun stabilizeDomeCommands(
        commands: List<DrawCommand>,
        health: TrackingHealth,
        stamp: Stamp,
    ): List<DrawCommand> {
        val hasDome = commands.any { it is DrawCommand.BackgroundDimmerDome && it.enabled }
        if (!hasDome) {
            if (health == TrackingHealth.LOST && lastDomeActivationOnsetNs >= 0L) {
                domeClearedByLoss = true
            }
            return commands
        }
        if (domeClearedByLoss &&
            lastDomeActivationOnsetNs >= 0L &&
            stamp.timeNs - lastDomeActivationOnsetNs in 0L until reactivationPeriodNs
        ) {
            return emptyList()
        }
        if (domeClearedByLoss || lastDomeActivationOnsetNs < 0L) {
            domeClearedByLoss = false
            lastDomeActivationOnsetNs = stamp.timeNs
        }
        return commands
    }

    private fun updateHaptics(scope: CoroutineScope, frame: SensorFrame, primary: Hazard?): HapticTelemetry {
        val pulse = hapticPlanner.plan(primary, frame.controllerMode)
        if (pulse == null || primary == null || frame.health == TrackingHealth.LOST) hapticGate.reset()
        if (pulse != null && primary != null && hapticGate.permits(pulse, primary, frame.stamp.timeNs) &&
            feedbackArbiter.submitHaptic(pulse, primary.distanceM)
        ) {
            hapticGate.record(frame.stamp.timeNs)
            resetPulse()
            lastPulseNs = frame.stamp.timeNs
            // Also expire when the sensor stops delivering frames.
            pulseExpiry = scope.launch {
                delay(600)
                lastPulseNs = null
                _uiState.update { it.copy(hapticTelemetry = HapticTelemetry()) }
            }
            return HapticTelemetry(
                leftLevel = if (pulse.target == HapticTarget.RIGHT) 0 else pulse.level,
                rightLevel = if (pulse.target == HapticTarget.LEFT) 0 else pulse.level,
                frequencyHz = pulse.frequencyHz,
                durationMs = pulse.durationMs,
                patternLabel = pulse.patternLabel,
            )
        }
        val last = lastPulseNs
        if (last == null || frame.stamp.timeNs - last >= 600_000_000L ||
            frame.controllerMode != uiState.value.controllerMode || frame.health == TrackingHealth.LOST
        ) {
            resetPulse()
            return HapticTelemetry()
        }
        return uiState.value.hapticTelemetry
    }

    /** PICO uses local line enlargement normally. Render the full bioptic view only while it is visible. */
    fun setBiopticVisible(visible: Boolean) {
        biopticRequested = visible
        if (!visible && usesLineReader) {
            resetViewport()
            _uiState.update { it.copy(magnifierFrame = null, biopticFrame = null) }
        }
    }

    private fun resetViewport() {
        viewportJob?.cancel()
        viewportJob = null
        framesToSkip = 0
    }

    private fun updateViewport(
        scope: CoroutineScope,
        image: CapturedImageFrame,
        target: PointingTarget?,
        config: EnhancementConfig,
    ) {
        if (framesToSkip > 0) {
            framesToSkip--
            return
        }
        if (viewportJob?.isActive == true) return
        framesToSkip = 2
        val color = when (config.preset) {
            ContrastPreset.HIGH_CONTRAST_YELLOW -> RgbaColor(1f, 0.95f, 0f)
            ContrastPreset.DANGER_RED_CYAN -> RgbaColor(0f, 1f, 1f)
            ContrastPreset.MONOCHROME_WHITE -> RgbaColor(1f, 1f, 1f)
        }
        viewportJob = scope.launch {
            val detectedSignRoi = _uiState.value.salient2DDetections.firstOrNull {
                it.category != VisualSignCategory.ZEBRA_CROSSING
            }?.roi
            val focusRoi = target?.roi ?: detectedSignRoi ?: Roi(0.36f, 0.34f, 0.64f, 0.62f)
            val (edgeResult, biopticResult) = withContext(imageDispatcher) {
                val edge = if (usesLineReader) null else
                    VisualFrameProcessor.renderEdgeEnhancedMagnifier(image, target?.roi, color, config.edgeThreshold)
                val bioptic = if (config.lowVisionSubType != LowVisionSubType.TUNNEL_VISION_MINIFY) {
                    VisualFrameProcessor.renderBiopticMagnifier(
                        sourceFrame = image,
                        focusRoi = focusRoi,
                        zoomFactor = config.biopticZoomFactor,
                        filterMode = config.biopticFilterMode,
                        profile = config.clinicalProfile,
                    )
                } else {
                    null
                }
                edge to bioptic
            }
            if (isActive) {
                _uiState.update {
                    it.copy(
                        magnifierFrame = edgeResult,
                        biopticFrame = if (it.vorMotionSuppressed) null else biopticResult,
                    )
                }
            }
        }
    }

    private fun cancelSignScan() {
        salientScanJob?.cancel()
        salientScanJob = null
        lastSalientScanNs = null
        signPose = null
        lastSignImageNs = null
    }

    private fun resetSignWatch() {
        cancelSignScan()
        signMemory.clear()
        lastAnnouncedSignCategory = null
        lastSignSeenNs = 0L
    }

    private fun stabilizeRangefinderReading(
        raw: RangefinderReading,
        nowNs: Long,
    ): RangefinderReading {
        if (!raw.enabled) {
            lastValidRangeReading = null
            lastValidRangeNs = 0L
            return raw
        }
        val prev = lastValidRangeReading
        if (raw.hasValidEcho) {
            val rawSlant = raw.slantDistanceM!!
            val rawClear = raw.horizontalClearanceM ?: rawSlant
            val prevSlant = prev?.slantDistanceM
            val prevClear = prev?.horizontalClearanceM
            val smoothed = if (prevSlant != null && prevClear != null &&
                nowNs - lastValidRangeNs in 0..900_000_000L &&
                kotlin.math.abs(rawSlant - prevSlant) < 1.25f
            ) {
                raw.copy(
                    slantDistanceM = prevSlant * 0.44f + rawSlant * 0.56f,
                    horizontalClearanceM = prevClear * 0.44f + rawClear * 0.56f,
                    targetLabel = raw.targetLabel ?: prev.targetLabel,
                )
            } else {
                raw
            }
            lastValidRangeReading = smoothed
            lastValidRangeNs = nowNs
            return smoothed
        }

        // Hold last valid laser echo across transient < 750 ms speckle holes so rangefinder never blinks
        if (prev != null && nowNs - lastValidRangeNs in 1..750_000_000L) {
            return prev.copy(
                aimU = raw.aimU,
                aimV = raw.aimV,
                anchorA = raw.anchorA,
                anchorB = raw.anchorB,
                measuredSpanM = raw.measuredSpanM,
                isSpanPassable = raw.isSpanPassable,
            )
        }
        return raw
    }

    private fun scanSigns(
        scope: CoroutineScope,
        image: CapturedImageFrame,
        stamp: Stamp,
        depthFrame: DepthFrame?,
        headPose: Pose,
    ) {
        val last = lastSalientScanNs
        if (salientScanJob?.isActive == true || lastSignImageNs == image.stamp.timeNs ||
            last != null && stamp.timeNs - last in 0 until 350_000_000L
        ) return
        lastSalientScanNs = stamp.timeNs
        signPose = headPose
        lastSignImageNs = image.stamp.timeNs
        salientScanJob = scope.launch {
            val rawDetections = withContext(imageDispatcher) {
                val raw = Salient2DSceneAnalyzer.detectAll(image)
                DepthSpaceProjector.enrichDetectionsWithDistance(raw, depthFrame, headPose)
            }
            if (!isActive || stamp.worldEpoch != currentWorldEpoch) return@launch
            if (lastFrameStamp.timeNs - image.stamp.timeNs !in 0L..700_000_000L) return@launch
            val detections = signMemory.accept(rawDetections, lastFrameStamp.timeNs, uiState.value.registration != null)
            _uiState.update { it.copy(salient2DDetections = detections) }
            if (perception.onSigns(detections)) return@launch
            val observed = detections.filter { it.stamp == image.stamp }
            if (observed.any { it.category == lastAnnouncedSignCategory }) {
                lastSignSeenNs = stamp.timeNs
            } else if (stamp.timeNs - lastSignSeenNs > 4_500_000_000L) {
                lastAnnouncedSignCategory = null
            }
            val multipleSignals = detections.count { it.category.isTrafficSignal && it.confidence >= .70f } > 1
            val topDet = observed.firstOrNull {
                it.confidence >= .70f && !(multipleSignals && it.category.isTrafficSignal)
            } ?: return@launch
            val top = topDet.category
            if (top == lastAnnouncedSignCategory) return@launch
            if (!uiState.value.audioEnabled || commandWindowActive || uiState.value.isInspecting ||
                uiState.value.primaryHazard?.risk == RiskLevel.CRITICAL || uiState.value.elevationMarkers.any { it.isImmediateStep() }
            ) return@launch
            val priority = if (top.isTrafficSignal || top == VisualSignCategory.SIGN_NO_ENTRY) {
                FeedbackPriority.HIGH
            } else FeedbackPriority.NORMAL
            val key = "sign_${top.name}"
            val spokenPrompt = topDet.formatAnnouncementZh()
            val accepted = feedbackArbiter.submitVoice(
                FeedbackEvent.VoiceAnnouncement(key, priority, stamp, spokenPrompt, cooldownKey = key),
            )
            if (accepted) {
                lastAnnouncedSignCategory = top
                lastSignSeenNs = stamp.timeNs
                _uiState.update { it.copy(lastAnnouncement = spokenPrompt) }
            }
        }
    }
}
