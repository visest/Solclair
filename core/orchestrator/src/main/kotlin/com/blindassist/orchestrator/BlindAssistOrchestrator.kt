package com.blindassist.orchestrator

import com.blindassist.contracts.ContrastPreset
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.EnhancementConfig
import com.blindassist.contracts.EnhancementPlanner
import com.blindassist.contracts.FeedbackArbiter
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.PointingLocatorEngine
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputNormalizer
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.TrackingHealth
import com.blindassist.geometry.SpatialMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
) {
    private val _uiState = MutableStateFlow(AssistUiState())
    val uiState: StateFlow<AssistUiState> = _uiState.asStateFlow()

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
        _uiState.value = _uiState.value.copy(sourceName = sourceName)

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
        slowRecognitionJob?.cancel()
        slowRecognitionJob = null
        lastTriggeredRequestId = -1L
        inputNormalizer.reset()
        pointingEngine.reset()
        feedbackArbiter.reset()
        sceneRenderer.clear()
    }

    fun updateEnhancementConfig(transform: (EnhancementConfig) -> EnhancementConfig) {
        _uiState.value = _uiState.value.copy(
            enhancementConfig = transform(_uiState.value.enhancementConfig),
        )
    }

    fun cycleContrastPreset() {
        val presets = ContrastPreset.entries
        val current = _uiState.value.enhancementConfig.preset
        val next = presets[(presets.indexOf(current) + 1) % presets.size]
        updateEnhancementConfig { it.copy(preset = next) }
    }

    fun setVoiceMuted(muted: Boolean) {
        _uiState.value = _uiState.value.copy(voiceMuted = muted)
        if (muted) {
            feedbackArbiter.reset()
        }
    }

    internal fun processFrame(scope: CoroutineScope, rawFrame: SensorFrame) {
        val frame = inputNormalizer.normalize(rawFrame)
        currentWorldEpoch = frame.stamp.worldEpoch

        // 1. Fast Safety Loop: Obstacle Perception
        val hazards = obstacleEngine.evaluate(frame)
        val primaryHazard = hazards.firstOrNull()

        // 2. Fast Safety Loop: Pointing Locator
        val pointing = pointingEngine.update(frame)
        if (pointing == null && slowRecognitionJob?.isActive == true) {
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

        // 5. Slow Semantic Loop: Pointing Lock -> Recognition -> TTS
        if (pointing != null && pointing.isLocked) {
            val isNewTrigger = pointing.requestId != lastTriggeredRequestId ||
                (pointing.requestTextOcr && !lastTriggeredOcrMode)
            if (isNewTrigger) {
                lastTriggeredRequestId = pointing.requestId
                lastTriggeredOcrMode = pointing.requestTextOcr
                triggerRecognition(scope, frame, pointing)
            }
        }

        _uiState.value = _uiState.value.copy(
            trackingHealth = frame.health,
            hazards = hazards,
            primaryHazard = primaryHazard,
            pointingTarget = pointing,
            lastAnnouncement = announcement,
            drawCommandCount = drawCommands.size,
        )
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
            privacy = privacyPolicy,
        )

        slowRecognitionJob = scope.launch {
            val result = recognitionRouter.infer(request)
            // Drop stale results after worldEpoch change or newer pointing request
            if (result.stamp.worldEpoch != currentWorldEpoch) return@launch
            if (result.requestId != lastTriggeredRequestId) return@launch

            val spokenText = if (!result.isError && task == RecognitionTask.OBJECT_IDENTIFY && target.hasReadableTextHint) {
                "${result.summaryText}，检测到文字，可捏合朗读"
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

            _uiState.value = _uiState.value.copy(
                lastRecognition = result,
                lastAnnouncement = spokenText,
            )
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
