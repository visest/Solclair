package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ContrastPreset
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.DrawCommand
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
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputNormalizer
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.feature.feedback.HapticPulsePlanner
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

    private val hazardAudio = HazardAudioPolicy(feedbackArbiter)
    private var capabilitiesJob: Job? = null
    private var navigationJob: Job? = null
    private var lastFrameStamp = Stamp(0, 0)
    private var frameReceivedAt = TimeSource.Monotonic.markNow()
    private var salientScanJob: Job? = null
    private var lastSalientScanNs: Long? = null
    private var lastAnnouncedSignCategory: VisualSignCategory? = null
    private var lastSignSeenNs = 0L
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

    fun start(
        scope: CoroutineScope,
        sensorInput: SensorInputPort,
    ) {
        stop()
        val sourceName = sensorInput.capabilities.value.platformName
        _uiState.update { it.copy(sourceName = sourceName) }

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
        peripheralLightArray.clear()
        _uiState.update {
            AssistUiState(
                enhancementConfig = it.enhancementConfig,
                recognitionMode = it.recognitionMode,
                voiceMuted = it.voiceMuted,
                acousticProfile = it.acousticProfile,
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
            it.copy(
                enhancementConfig = next,
                viewerMode = next.viewerMode,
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

    fun setVoiceMuted(muted: Boolean) {
        _uiState.update { it.copy(voiceMuted = muted) }
        if (muted) silenceAudio()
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
            peripheralLightArray.clear()
            feedbackArbiter.reset()
            _uiState.update {
                it.copy(
                    magnifierFrame = null, lightPerceptionGrid = null, lastRecognition = null,
                    latestCameraFrame = null, salient2DDetections = emptyList(),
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
            if (frame.stamp.timeNs - lastSignSeenNs > 4_500_000_000L) lastAnnouncedSignCategory = null
        }
        val hasFreshEnv = frame.health != TrackingHealth.LOST &&
            (frame.meshSnapshot != null || frame.depthFrame != null)
        val showViewport = config.enabled && config.enableMagnifierViewport && image != null
        if (!showViewport) resetViewport()
        _uiState.update {
            it.copy(
                trackingHealth = frame.health,
                hazards = hazards,
                primaryHazard = primaryHazard,
                pointingTarget = pointing,
                lastAnnouncement = announcement ?: it.lastAnnouncement,
                latestCameraFrame = image,
                salient2DDetections = if (image == null) emptyList() else it.salient2DDetections,
                drawCommandCount = drawCommands.size,
                controllerMode = frame.controllerMode,
                pointingSource = frame.pointingSource,
                hapticTelemetry = telemetry,
                magnifierFrame = if (showViewport) it.magnifierFrame else null,
                lightPerceptionGrid = lightGrid,
                hasFreshEnvironmentFrame = hasFreshEnv,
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
            val result = withContext(imageDispatcher) {
                VisualFrameProcessor.renderEdgeEnhancedMagnifier(image, target?.roi, color, config.edgeThreshold)
            }
            if (isActive) _uiState.update { it.copy(magnifierFrame = result) }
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
                val hint = when (target.source) {
                    PointingSource.BARE_HAND -> "可捏合朗读"
                    PointingSource.CONTROLLER -> "可按侧握键朗读"
                    PointingSource.TOUCH_RAY -> "可点按读字按钮朗读"
                    PointingSource.NONE -> "可选择朗读"
                }
                "${result.summaryText}，检测到文字，$hint"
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
        lastAnnouncedSignCategory = null
        lastSignSeenNs = 0L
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
            val detections = withContext(imageDispatcher) {
                val raw = Salient2DSceneAnalyzer.detectAll(image)
                DepthSpaceProjector.enrichDetectionsWithDistance(raw, depthFrame, headPose)
            }
            if (!isActive || stamp.worldEpoch != currentWorldEpoch) return@launch
            _uiState.update { it.copy(salient2DDetections = detections) }
            if (detections.any { it.category == lastAnnouncedSignCategory }) {
                lastSignSeenNs = stamp.timeNs
            } else if (stamp.timeNs - lastSignSeenNs > 4_500_000_000L) {
                lastAnnouncedSignCategory = null
            }
            val topDet = detections.firstOrNull { it.confidence >= 0.70f } ?: return@launch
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
