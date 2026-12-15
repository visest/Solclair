package com.blindassist.orchestrator

import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ContrastPreset
import com.blindassist.contracts.ControllerMode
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
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.PeripheralLightArrayPort
import com.blindassist.contracts.PointingLocatorEngine
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputNormalizer
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.TrackingHealth
import com.blindassist.feature.feedback.HapticPulsePlanner
import com.blindassist.geometry.SpatialMath
import com.blindassist.geometry.VisualFrameProcessor
import kotlin.math.roundToInt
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
)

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
    ) : this(
        inputNormalizer, obstacleEngine, enhancementPlanner, pointingEngine, recognitionRouter,
        feedbackArbiter, sceneRenderer, privacyPolicy, imageDispatcher, PeripheralLightArrayPort.NO_OP,
    )

    private val initialMode = if (privacyPolicy == PrivacyPolicy.CLOUD_ALLOWED) {
        RecognitionMode.HYBRID_CLOUD
    } else RecognitionMode.OFFLINE_ONLY
    private val _uiState = MutableStateFlow(AssistUiState(recognitionMode = initialMode))
    val uiState: StateFlow<AssistUiState> = _uiState.asStateFlow()

    private val hapticPlanner = HapticPulsePlanner()
    private var lastPulseNs: Long? = null
    private var pulseExpiry: Job? = null
    private var viewportJob: Job? = null
    private var frameTimeoutJob: Job? = null
    private var lastPublishedLightGrid: LightPerceptionGrid? = null
    private var lastLightGridChangeNs: Long = 0L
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

        frameLoopJob = scope.launch {
            sensorInput.frames
                .conflate()
                .collect { rawFrame ->
                    processFrame(scope, rawFrame)
                }
        }
    }

    fun stop() {
        frameLoopJob?.cancel()
        frameLoopJob = null
        frameTimeoutJob?.cancel()
        frameTimeoutJob = null
        slowRecognitionJob?.cancel()
        slowRecognitionJob = null
        lastTriggeredRequestId = -1L
        lastPublishedLightGrid = null
        lastLightGridChangeNs = 0L
        resetPulse()
        resetViewport()
        peripheralLightArray.clear()
        _uiState.update {
            AssistUiState(
                enhancementConfig = it.enhancementConfig,
                recognitionMode = it.recognitionMode,
                voiceMuted = it.voiceMuted,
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
                magnifierFrame = if (sceneChanged) null else it.magnifierFrame,
                drawCommandCount = if (next.enabled) it.drawCommandCount else 0,
                lightPerceptionGrid = if (next.enableLightPerceptionBlocks) it.lightPerceptionGrid else null,
            )
        }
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
        if (muted) {
            feedbackArbiter.resetAudio()
        }
    }

    /** Immediately enters fail-closed LOST state when a platform sensor session stalls or is interrupted. */
    fun notifySensorInterrupted() {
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
        if (currentWorldEpoch != frame.stamp.worldEpoch) {
            slowRecognitionJob?.cancel()
            lastPublishedLightGrid = null
            lastLightGridChangeNs = 0L
            resetPulse()
            resetViewport()
            peripheralLightArray.clear()
            feedbackArbiter.reset()
            _uiState.update { it.copy(magnifierFrame = null, lightPerceptionGrid = null, lastRecognition = null) }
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

        // 3. Fast Safety Loop: MR Enhancement Rendering
        val config = _uiState.value.enhancementConfig
        val drawCommands: List<DrawCommand> = enhancementPlanner.plan(
            frame = frame,
            hazards = hazards,
            pointingTarget = pointing,
            config = config,
        )
        sceneRenderer.render(drawCommands)
        val plannedGrid = enhancementPlanner.planLightGrid(frame, hazards, config)
        val lightGrid = stabilizeLightGrid(plannedGrid, frame.stamp)
        if (lightGrid != null) peripheralLightArray.pushGrid(lightGrid) else peripheralLightArray.clear()

        val telemetry = updateHaptics(scope, frame, primaryHazard)

        // 4. Fast Safety Loop: Immediate Hazard Audio / Voice Feedback
        var announcement = _uiState.value.lastAnnouncement
        if (primaryHazard != null && !_uiState.value.voiceMuted) {
            when (primaryHazard.risk) {
                RiskLevel.CRITICAL -> {
                    feedbackArbiter.submit(
                        FeedbackEvent.SpatialBeep(
                            id = "beep_${primaryHazard.id}",
                            priority = FeedbackPriority.CRITICAL,
                            stamp = frame.stamp,
                            worldPosition = primaryHazard.worldPosition,
                            distanceM = primaryHazard.distanceM,
                            risk = RiskLevel.CRITICAL,
                        ),
                    )
                    val text = formatHazardVoice(primaryHazard, urgent = true)
                    feedbackArbiter.submit(
                        FeedbackEvent.VoiceAnnouncement(
                            id = "voice_${primaryHazard.id}",
                            priority = FeedbackPriority.CRITICAL,
                            stamp = frame.stamp,
                            text = text,
                            cooldownKey = "critical_${primaryHazard.id}",
                        ),
                    )
                    announcement = text
                }
                RiskLevel.WARN -> {
                    feedbackArbiter.submit(
                        FeedbackEvent.SpatialBeep(
                            id = "beep_${primaryHazard.id}",
                            priority = FeedbackPriority.HIGH,
                            stamp = frame.stamp,
                            worldPosition = primaryHazard.worldPosition,
                            distanceM = primaryHazard.distanceM,
                            risk = RiskLevel.WARN,
                        ),
                    )
                    val text = formatHazardVoice(primaryHazard, urgent = false)
                    feedbackArbiter.submit(
                        FeedbackEvent.VoiceAnnouncement(
                            id = "voice_${primaryHazard.id}",
                            priority = FeedbackPriority.HIGH,
                            stamp = frame.stamp,
                            text = text,
                            cooldownKey = "warn_${primaryHazard.id}",
                        ),
                    )
                    announcement = text
                }
                RiskLevel.UNKNOWN -> {
                    val text = primaryHazard.label ?: "空间定位受限，请谨慎行进"
                    feedbackArbiter.submit(
                        FeedbackEvent.VoiceAnnouncement(
                            id = "voice_unknown",
                            priority = FeedbackPriority.HIGH,
                            stamp = frame.stamp,
                            text = text,
                            cooldownKey = "tracking_unknown",
                        ),
                    )
                    announcement = text
                }
                RiskLevel.LOW -> Unit
            }
        }

        val hasFreshEnv = frame.health != TrackingHealth.LOST &&
            (frame.meshSnapshot != null || frame.depthFrame != null)
        val showViewport = config.enabled && config.enableMagnifierViewport &&
            frame.health != TrackingHealth.LOST && frame.capturedImage != null
        if (!showViewport) resetViewport()
        _uiState.update {
            it.copy(
                trackingHealth = frame.health,
                hazards = hazards,
                primaryHazard = primaryHazard,
                pointingTarget = pointing,
                lastAnnouncement = announcement,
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
                triggerRecognition(scope, frame, pointing)
            }
        }
        if (showViewport) updateViewport(scope, requireNotNull(frame.capturedImage), pointing, config)
    }

    private fun resetPulse() {
        pulseExpiry?.cancel()
        pulseExpiry = null
        lastPulseNs = null
    }

    /**
     * Enforces photosensitive safety (< 4 Hz sector layout transitions) against boundary jitter
     * while allowing immediate 0 ms clear whenever [planned] is null (TrackingHealth.LOST or disabled).
     */
    private fun stabilizeLightGrid(
        planned: LightPerceptionGrid?,
        stamp: com.blindassist.contracts.Stamp,
    ): LightPerceptionGrid? {
        if (planned == null) {
            lastPublishedLightGrid = null
            lastLightGridChangeNs = 0L
            return null
        }
        val prev = lastPublishedLightGrid
        if (prev == null) {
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
            croppedImage = frame.capturedImage?.let { VisualFrameProcessor.cropRoi(it, target.roi) },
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

            if (!_uiState.value.voiceMuted) {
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

    private fun formatHazardVoice(hazard: Hazard, urgent: Boolean): String {
        val dir = SpatialMath.describeDirectionZh(hazard.azimuthDeg)
        val distStr = "${(hazard.distanceM * 10f).roundToInt() / 10f}米"
        val name = hazard.label ?: hazard.semantic.displayNameZh
        return if (urgent) {
            "注意，$dir$distStr，$name"
        } else {
            "$dir$distStr，$name"
        }
    }
}
