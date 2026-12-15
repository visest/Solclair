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
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.HapticTelemetry
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.InferenceRequest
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
import com.blindassist.contracts.RecognitionTask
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
import com.blindassist.contracts.VoiceControlPort
import com.blindassist.contracts.VoiceControlTelemetry
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DepthEdgeSegment
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.contracts.WalkableGroundOverlay
import com.blindassist.contracts.formatTerseDistanceZh
import com.blindassist.feature.feedback.HapticPulsePlanner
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    val lastAnnouncement: String = "系统就绪",
    val enhancementConfig: EnhancementConfig = EnhancementConfig(),
    val drawCommandCount: Int = 0,
    val voiceMuted: Boolean = false,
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
    val voiceSceneCycleCounter: Long = 0L,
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

    private data class PersistedSignEntry(
        val detection: Salient2DDetection,
        val lastObservedNs: Long,
    )

    private val hazardAudio = HazardAudioPolicy(feedbackArbiter)
    private var capabilitiesJob: Job? = null
    private var navigationJob: Job? = null
    private var lastFrameStamp = Stamp(0, 0)
    private var frameReceivedAt = TimeSource.Monotonic.markNow()
    private var salientScanJob: Job? = null
    private var lastSalientScanNs: Long? = null
    private var lastAnnouncedSignCategory: VisualSignCategory? = null
    private var lastSignSeenNs = 0L
    private val persistedSigns = LinkedHashMap<VisualSignCategory, PersistedSignEntry>()
    private val hapticPlanner = HapticPulsePlanner()
    private var lastPulseNs: Long? = null
    private var pulseExpiry: Job? = null
    private var viewportJob: Job? = null
    private var frameTimeoutJob: Job? = null
    private var lastPublishedLightGrid: LightPerceptionGrid? = null
    private var lastLightGridChangeNs: Long = 0L
    private var lastLightActivationOnsetNs: Long = 0L
    private var hadTrackingLossClear: Boolean = false
    private var lastDomeActivationOnsetNs: Long = 0L
    private var domeClearedByLoss: Boolean = false
    private var framesToSkip = 0
    private var frameLoopJob: Job? = null
    private var slowRecognitionJob: Job? = null
    private var lastTriggeredRequestId: Long = -1L
    private var lastTriggeredOcrMode: Boolean = false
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
    private var commandWindowActive: Boolean = false
    private var prevControllerPttPressed: Boolean = false
    private var syntheticVoiceReqCounter: Long = 900_000L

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
            }
        }
        voiceUtteranceJob = scope.launch {
            voiceControlPort.utterances.collect { evt ->
                if (evt.isFinal) {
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
        commandWindowActive = false
        prevControllerPttPressed = false
        activeScope = null
        voiceControlPort.stopListening()
        lastFrameStamp = Stamp(0, 0)
        frameReceivedAt = TimeSource.Monotonic.markNow()
        hazardAudio.reset()
        resetSignWatch()
        frameLoopJob?.cancel()
        frameLoopJob = null
        frameTimeoutJob?.cancel()
        frameTimeoutJob = null
        slowRecognitionJob?.cancel()
        slowRecognitionJob = null
        lastTriggeredRequestId = -1L
        lastPublishedLightGrid = null
        lastLightGridChangeNs = 0L
        lastLightActivationOnsetNs = 0L
        hadTrackingLossClear = false
        lastDomeActivationOnsetNs = 0L
        domeClearedByLoss = false
        resetPulse()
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
                acousticProfile = it.acousticProfile,
                rangefinder = RangefinderReading(enabled = rangefinderEnabled),
                userTier = it.userTier,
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
                it.userTier == AssistUserTier.TOTALLY_BLIND &&
                    previous.viewerMode == DisplayViewerMode.TESTER_TRANSLUCENT -> AssistUserTier.TOTALLY_BLIND
                else -> AssistUserTier.SIGHTED
            }
            it.copy(
                enhancementConfig = next,
                viewerMode = next.viewerMode,
                userTier = syncedTier,
                magnifierFrame = if (sceneChanged) null else it.magnifierFrame,
                drawCommandCount = if (next.enabled) it.drawCommandCount else 0,
                lightPerceptionGrid = if (next.enableLightPerceptionBlocks) it.lightPerceptionGrid else null,
            )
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
                        backgroundDimAlpha = it.backgroundDimAlpha.coerceIn(0.88f, 0.96f),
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

    /**
     * Eyes-free on-demand terse spoken scene summary for Totally Blind users (or controller shortcut).
     */
    fun speakImmediateSceneBrief(prefix: String? = null) {
        val cur = uiState.value
        val parts = ArrayList<String>(3)
        if (!prefix.isNullOrBlank()) parts += prefix
        val primary = cur.primaryHazard
        val topSign = cur.salient2DDetections.firstOrNull()
        if (primary != null && primary.distanceM > 0.1f) {
            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
            val lbl = primary.label ?: primary.semantic.displayNameZh
            parts += "$dir$lbl${formatTerseDistanceZh(primary.distanceM)}"
        } else {
            val clearM = cur.rangefinder.horizontalClearanceM ?: cur.rangefinder.slantDistanceM
            if (clearM != null && clearM.isFinite()) {
                parts += "前方净空${formatTerseDistanceZh(clearM)}"
            } else {
                parts += "前方畅通"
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
        if (!cur.voiceMuted) {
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
     * Triggered by PICO Controller Grip/Voice button, iPad two-finger double-tap, or voice droplet icon:
     * immediately ducks ongoing TTS speech so the mic hears the user cleanly, emits a subtle confirmation
     * pulse, opens the direct command window, and starts platform PTT listening.
     */
    fun triggerVoicePushToTalk(source: VoiceTriggerSource = VoiceTriggerSource.CONTROLLER_PTT) {
        feedbackArbiter.resetAudio()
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
        if (clean.isEmpty()) return false

        // Anti-self-echo guard: ignore passive wake-word transcripts that merely echo our own last announcement
        if (source == VoiceTriggerSource.WAKE_WORD && !commandWindowActive && clean == uiState.value.lastAnnouncement) {
            return false
        }

        return when (val outcome = VoiceCommandParser.parse(clean, source, commandWindowActive)) {
            is VoiceParseOutcome.Ignored -> false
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
                true
            }
        }
    }

    private fun openCommandWindow(durationMs: Long) {
        commandWindowActive = true
        commandWindowExpiryJob?.cancel()
        commandWindowExpiryJob = activeScope?.launch {
            delay(durationMs)
            commandWindowActive = false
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
            is VoiceCommandIntent.SetBiopticFilter -> {
                setBiopticFilterMode(intent.mode)
            }
            is VoiceCommandIntent.SetBiopticZoom -> {
                setBiopticZoomFactor(intent.zoomFactor)
            }
            is VoiceCommandIntent.SearchSemanticTarget -> {
                setTargetSearchCategory(intent.category)
                spokenReply = describeTargetSearchReply(intent.category)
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
                val rf = uiState.value.rangefinder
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
                markRangefinderWidthPoint()
                val sp = uiState.value.rangefinder.measuredSpanM
                spokenReply = if (sp != null) {
                    val w = (sp * 100f).toInt() / 100f
                    if (uiState.value.rangefinder.isSpanPassable == true) "净宽${w}米，可通行" else "净宽${w}米，偏窄"
                } else {
                    "已记录左边界，请对准右边界再说测宽"
                }
            }
            VoiceCommandIntent.ReadTextOcr -> {
                triggerVoiceSemanticRecognition(requestTextOcr = true)
            }
            VoiceCommandIntent.IdentifyObject -> {
                triggerVoiceSemanticRecognition(requestTextOcr = false)
            }
            is VoiceCommandIntent.ToggleMagnifier -> {
                val targetVal = intent.enabled ?: !uiState.value.enhancementConfig.enableMagnifierViewport
                updateEnhancementConfig { it.copy(enableMagnifierViewport = targetVal) }
            }
            is VoiceCommandIntent.StartNavigation -> {
                navigationPort.startDestinationByName(intent.destinationName)
            }
            VoiceCommandIntent.StopNavigation -> {
                navigationPort.stopGuidance()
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
            VoiceCommandIntent.NextDemoScene -> {
                _uiState.update { it.copy(voiceSceneCycleCounter = it.voiceSceneCycleCounter + 1L) }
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

    private fun triggerVoiceSemanticRecognition(requestTextOcr: Boolean) {
        val scope = activeScope ?: return
        val cur = uiState.value
        val img = cur.latestCameraFrame
        val stamp = currentVoiceStamp()
        val reqId = ++syntheticVoiceReqCounter
        val roi = cur.pointingTarget?.roi
            ?: cur.salient2DDetections.firstOrNull()?.roi
            ?: Roi(0.22f, 0.20f, 0.78f, 0.80f)
        val synthTarget = PointingTarget(
            requestId = reqId,
            stamp = stamp,
            targetId = cur.pointingTarget?.targetId ?: "voice_gaze_target",
            targetLabelHint = cur.pointingTarget?.targetLabelHint ?: cur.salient2DDetections.firstOrNull()?.category?.displayNameZh,
            worldHitPoint = cur.pointingTarget?.worldHitPoint ?: cur.rangefinder.hitPointWorld,
            roi = roi,
            dwellMs = 500L,
            isLocked = true,
            hasReadableTextHint = requestTextOcr,
            requestTextOcr = requestTextOcr,
            confidence = 0.92f,
            source = PointingSource.CONTROLLER,
        )
        lastTriggeredRequestId = reqId
        lastTriggeredOcrMode = requestTextOcr
        if (img != null && cur.enhancementConfig.enableMagnifierViewport) {
            updateViewport(scope, img, synthTarget, cur.enhancementConfig)
        }
        val syntheticFrame = SensorFrame(
            stamp = stamp,
            headPose = Pose.IDENTITY,
            imageRef = img?.let {
                com.blindassist.contracts.FrameRef(
                    id = "voice_frame_$reqId",
                    stamp = stamp,
                    width = it.width,
                    height = it.height,
                    accessDomain = com.blindassist.contracts.FrameAccessDomain.READBACK_ALLOWED,
                )
            },
            capturedImage = img,
        )
        triggerRecognition(scope, syntheticFrame, synthTarget, img)
    }

    private fun speakVoiceControlFeedback(text: String) {
        val stamp = currentVoiceStamp()
        if (!uiState.value.voiceMuted) {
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
        slowRecognitionJob?.cancel()
        lastTriggeredRequestId = -1L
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

    fun setLowVisionSubType(subType: LowVisionSubType) {
        updateEnhancementConfig {
            it.copy(
                lowVisionSubType = subType,
                // Tunnel vision disables magnification so peripheral field is minified instead of cropped
                enableMagnifierViewport = if (subType == LowVisionSubType.TUNNEL_VISION_MINIFY) false else it.enableMagnifierViewport,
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

    private fun describeTargetSearchReply(category: TargetSearchCategory?): String {
        if (category == null) return "已恢复全场景"
        val cur = _uiState.value
        val matchedSign = cur.salient2DDetections.firstOrNull { category.matchesSign(it.category) }
        if (matchedSign != null) {
            val d = matchedSign.estimatedDistanceM?.let { formatTerseDistanceZh(it) } ?: "前方"
            return "已找到${matchedSign.category.displayNameZh}，$d"
        }
        val matchedHz = cur.hazards.firstOrNull { category.matchesHazard(it.semantic, it.label) }
        if (matchedHz != null) {
            val dir = SpatialMath.describeDirectionZh(matchedHz.azimuthDeg)
            return "已锁定${category.labelZh}，$dir${formatTerseDistanceZh(matchedHz.distanceM)}"
        }
        if (category.matchesElevationMarker() && cur.elevationMarkers.isNotEmpty()) {
            val em = cur.elevationMarkers.first()
            return "前方${formatTerseDistanceZh(em.distanceM)}${em.labelZh}"
        }
        return "寻${category.labelZh}，请缓转扫描"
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
        val hit = uiState.value.rangefinder.hitPointWorld ?: return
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
        cancelSignScan()
        frameTimeoutJob?.cancel()
        frameTimeoutJob = null
        slowRecognitionJob?.cancel()
        slowRecognitionJob = null
        lastPublishedLightGrid = null
        lastLightGridChangeNs = 0L
        resetPulse()
        resetViewport()
        lastValidRangeReading = null
        lastValidRangeNs = 0L
        persistedSigns.clear()
        sceneRenderer.clear()
        peripheralLightArray.clear()
        _uiState.update {
            it.copy(
                trackingHealth = TrackingHealth.LOST,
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
        if (frame.voicePttButtonActive && !prevControllerPttPressed) {
            prevControllerPttPressed = true
            triggerVoicePushToTalk(VoiceTriggerSource.CONTROLLER_PTT)
        } else if (!frame.voicePttButtonActive) {
            prevControllerPttPressed = false
        }
        lastFrameStamp = frame.stamp
        frameReceivedAt = TimeSource.Monotonic.markNow()
        if (currentWorldEpoch != frame.stamp.worldEpoch) {
            hazardAudio.reset()
            resetSignWatch()
            slowRecognitionJob?.cancel()
            lastPublishedLightGrid = null
            lastLightGridChangeNs = 0L
            lastLightActivationOnsetNs = 0L
            hadTrackingLossClear = false
            lastDomeActivationOnsetNs = 0L
            domeClearedByLoss = false
            resetPulse()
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
        val hazards = obstacleEngine.evaluate(frame)
        val primaryHazard = hazards.firstOrNull()

        // 2. Fast Safety Loop: Pointing Locator
        val pointing = pointingEngine.update(frame)
        if (pointing?.requestId != lastTriggeredRequestId && slowRecognitionJob?.isActive == true) {
            slowRecognitionJob?.cancel()
            feedbackArbiter.cancelRequest(lastTriggeredRequestId)
        }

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
        val announcement = if (state.audioEnabled) hazardAudio.update(frame, hazards, state.acousticProfile) else null
        val image = frame.capturedImage?.takeIf {
            frame.health != TrackingHealth.LOST && it.stamp.worldEpoch == frame.stamp.worldEpoch &&
                privacyPolicy != PrivacyPolicy.LOCAL_SECURE_ONLY
        }
        if (image == null) {
            cancelSignScan()
            if (frame.health == TrackingHealth.LOST || privacyPolicy == PrivacyPolicy.LOCAL_SECURE_ONLY) {
                resetSignWatch()
            } else {
                pruneExpiredSigns(frame.stamp.timeNs)
                if (frame.stamp.timeNs - lastSignSeenNs > 4_500_000_000L) lastAnnouncedSignCategory = null
            }
        }
        val activeSigns = if (frame.health == TrackingHealth.LOST || privacyPolicy == PrivacyPolicy.LOCAL_SECURE_ONLY) {
            emptyList()
        } else {
            pruneExpiredSigns(frame.stamp.timeNs)
        }
        val hasFreshEnv = frame.health != TrackingHealth.LOST &&
            (frame.meshSnapshot != null || frame.depthFrame != null)
        val rangeReading = if (frame.health == TrackingHealth.LOST) {
            lastValidRangeReading = null
            lastValidRangeNs = 0L
            RangefinderReading(enabled = rangefinderEnabled)
        } else {
            val rawRange = DepthSpaceProjector.measureLaserRange(
                enabled = rangefinderEnabled,
                headPose = frame.headPose,
                depthFrame = frame.depthFrame,
                meshSnapshot = frame.meshSnapshot,
                pointingRay = frame.pointingRay,
                detections = activeSigns,
                anchorA = rangeAnchorA,
                anchorB = rangeAnchorB,
            )
            stabilizeRangefinderReading(rawRange, frame.stamp.timeNs)
        }
        val (walkwayOverlay, elevationList) = if (frame.health == TrackingHealth.LOST) {
            WalkableGroundOverlay() to emptyList()
        } else {
            DepthSpaceProjector.analyzeWalkwayAndElevation(
                depthFrame = frame.depthFrame,
                meshSnapshot = frame.meshSnapshot,
                headPose = frame.headPose,
                hazards = hazards,
                detections = activeSigns,
            )
        }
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
        val showViewport = config.enabled && config.enableMagnifierViewport && image != null
        if (!showViewport) resetViewport()
        _uiState.update {
            it.copy(
                trackingHealth = frame.health,
                hazards = hazards,
                primaryHazard = primaryHazard,
                pointingTarget = pointing,
                lastAnnouncement = announcement ?: it.lastAnnouncement,
                latestCameraFrame = image ?: if (frame.health == TrackingHealth.LOST) null else it.latestCameraFrame,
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
                walkableOverlay = walkwayOverlay,
                elevationMarkers = elevationList,
                depthEdgeSegments = depthEdges,
            )
        }

        if (pointing != null && pointing.isLocked) {
            val isNewTrigger = pointing.requestId != lastTriggeredRequestId ||
                (pointing.requestTextOcr && !lastTriggeredOcrMode)
            if (isNewTrigger) {
                lastTriggeredRequestId = pointing.requestId
                lastTriggeredOcrMode = pointing.requestTextOcr
                triggerRecognition(scope, frame, pointing, image)
            }
        }
        if (image != null) scanSigns(scope, image, frame.stamp, frame.depthFrame, frame.headPose)
        if (showViewport) updateViewport(scope, image, pointing, config)
    }

    private fun resetPulse() {
        pulseExpiry?.cancel()
        pulseExpiry = null
        lastPulseNs = null
    }

    /**
     * Enforces photosensitive safety (<= 4 Hz onset-to-onset reactivation period on rapid LOST <-> TRACKING chatter)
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
                lastLightActivationOnsetNs > 0L &&
                stamp.timeNs - lastLightActivationOnsetNs in 1 until 200_000_000L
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
            if (health == TrackingHealth.LOST && lastDomeActivationOnsetNs > 0L) {
                domeClearedByLoss = true
            }
            return commands
        }
        if (domeClearedByLoss &&
            lastDomeActivationOnsetNs > 0L &&
            stamp.timeNs - lastDomeActivationOnsetNs in 1 until 200_000_000L
        ) {
            return emptyList()
        }
        if (domeClearedByLoss || lastDomeActivationOnsetNs == 0L) {
            domeClearedByLoss = false
            lastDomeActivationOnsetNs = stamp.timeNs
        }
        return commands
    }

    private fun updateHaptics(scope: CoroutineScope, frame: SensorFrame, primary: Hazard?): HapticTelemetry {
        val pulse = hapticPlanner.plan(primary, frame.controllerMode)
        if (pulse != null && feedbackArbiter.submitHaptic(pulse, primary?.distanceM)) {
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
            val focusRoi = target?.roi ?: Roi(0.36f, 0.34f, 0.64f, 0.62f)
            val (edgeResult, biopticResult) = withContext(imageDispatcher) {
                val edge = VisualFrameProcessor.renderEdgeEnhancedMagnifier(image, target?.roi, color, config.edgeThreshold)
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

    private fun triggerRecognition(
        scope: CoroutineScope,
        frame: SensorFrame,
        target: PointingTarget,
        image: CapturedImageFrame?,
    ) {
        slowRecognitionJob?.cancel()
        val task = if (target.requestTextOcr) RecognitionTask.TEXT_OCR else RecognitionTask.OBJECT_IDENTIFY
        val request = InferenceRequest(
            requestId = target.requestId,
            stamp = frame.stamp,
            task = task,
            frameRef = frame.imageRef,
            roi = target.roi,
            targetIdHint = target.targetId,
            targetLabelHint = target.targetLabelHint,
            deadlineMs = 4000L,
            privacy = when {
                privacyPolicy == PrivacyPolicy.LOCAL_SECURE_ONLY -> PrivacyPolicy.LOCAL_SECURE_ONLY
                uiState.value.recognitionMode == RecognitionMode.HYBRID_CLOUD -> PrivacyPolicy.CLOUD_ALLOWED
                else -> PrivacyPolicy.LOCAL_READBACK_ONLY
            },
            croppedImage = image?.let { VisualFrameProcessor.cropRoi(it, target.roi) },
        )

        slowRecognitionJob = scope.launch {
            val result = recognitionRouter.infer(request)
            // Drop stale results after worldEpoch change or newer pointing request
            if (!isActive || result.stamp.worldEpoch != currentWorldEpoch) return@launch
            if (result.requestId != lastTriggeredRequestId) return@launch

            val spokenText = if (!result.isError && task == RecognitionTask.OBJECT_IDENTIFY && target.hasReadableTextHint) {
                "${result.summaryText}，有字"
            } else {
                result.summaryText
            }

            if (uiState.value.audioEnabled) {
                feedbackArbiter.submit(
                    FeedbackEvent.VoiceAnnouncement(
                        id = "recog_${result.requestId}_${task.name}",
                        priority = FeedbackPriority.HIGH,
                        stamp = result.stamp,
                        text = spokenText,
                        requestId = result.requestId,
                        cooldownKey = "recog_${result.requestId}_${task.name}",
                    ),
                )
            }

            _uiState.update { it.copy(lastRecognition = result, lastAnnouncement = spokenText) }
        }
    }

    private fun cancelSignScan() {
        salientScanJob?.cancel()
        salientScanJob = null
        lastSalientScanNs = null
    }

    private fun resetSignWatch() {
        cancelSignScan()
        persistedSigns.clear()
        lastAnnouncedSignCategory = null
        lastSignSeenNs = 0L
    }

    private fun pruneExpiredSigns(nowNs: Long): List<Salient2DDetection> {
        if (persistedSigns.isEmpty()) return emptyList()
        val iter = persistedSigns.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next().value
            if (nowNs - entry.lastObservedNs > 1_850_000_000L) {
                iter.remove()
            }
        }
        return persistedSigns.values
            .sortedByDescending { it.detection.confidence }
            .map { it.detection }
    }

    private fun mergeAndStabilizeSigns(
        observed: List<Salient2DDetection>,
        nowNs: Long,
    ): List<Salient2DDetection> {
        // If an active traffic signal phase is newly observed, immediately evict conflicting older signal colors
        val freshSignal = observed
            .filter { it.category.isTrafficSignal && it.confidence >= 0.65f }
            .maxByOrNull { it.confidence }
        if (freshSignal != null) {
            val iter = persistedSigns.keys.iterator()
            while (iter.hasNext()) {
                val cat = iter.next()
                if (cat.isTrafficSignal && cat != freshSignal.category) {
                    iter.remove()
                }
            }
        }

        for (det in observed) {
            val prev = persistedSigns[det.category]?.detection
            val smoothedRoi = if (prev != null) {
                Roi(
                    left = (prev.roi.left * 0.42f + det.roi.left * 0.58f).coerceIn(0f, 1f),
                    top = (prev.roi.top * 0.42f + det.roi.top * 0.58f).coerceIn(0f, 1f),
                    right = (prev.roi.right * 0.42f + det.roi.right * 0.58f).coerceIn(0f, 1f),
                    bottom = (prev.roi.bottom * 0.42f + det.roi.bottom * 0.58f).coerceIn(0f, 1f),
                )
            } else {
                det.roi
            }
            val smoothedDist = when {
                det.estimatedDistanceM != null && prev?.estimatedDistanceM != null ->
                    prev.estimatedDistanceM!! * 0.45f + det.estimatedDistanceM!! * 0.55f
                det.estimatedDistanceM != null -> det.estimatedDistanceM
                else -> prev?.estimatedDistanceM
            }
            persistedSigns[det.category] = PersistedSignEntry(
                detection = det.copy(
                    roi = if (smoothedRoi.right > smoothedRoi.left && smoothedRoi.bottom > smoothedRoi.top) smoothedRoi else det.roi,
                    estimatedDistanceM = smoothedDist,
                ),
                lastObservedNs = nowNs,
            )
        }
        return pruneExpiredSigns(nowNs)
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
        if (salientScanJob?.isActive == true || last != null && stamp.timeNs - last in 0 until 350_000_000L) return
        lastSalientScanNs = stamp.timeNs
        salientScanJob = scope.launch {
            val rawDetections = withContext(imageDispatcher) {
                val raw = Salient2DSceneAnalyzer.detectAll(image)
                DepthSpaceProjector.enrichDetectionsWithDistance(raw, depthFrame, headPose)
            }
            if (!isActive || stamp.worldEpoch != currentWorldEpoch) return@launch
            val detections = mergeAndStabilizeSigns(rawDetections, stamp.timeNs)
            _uiState.update { it.copy(salient2DDetections = detections) }
            if (rawDetections.any { it.category == lastAnnouncedSignCategory }) {
                lastSignSeenNs = stamp.timeNs
            } else if (stamp.timeNs - lastSignSeenNs > 4_500_000_000L) {
                lastAnnouncedSignCategory = null
            }
            val topDet = rawDetections.firstOrNull { it.confidence >= 0.70f } ?: return@launch
            val top = topDet.category
            if (top == lastAnnouncedSignCategory) return@launch
            if (!uiState.value.audioEnabled) return@launch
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
