package com.blindassist.contracts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Module 1: Platform-agnostic sensor input stream.
 */
interface SensorInputPort {
    val frames: Flow<SensorFrame>
    val capabilities: StateFlow<PlatformCapabilities>
}

/**
 * Module 1 (pure normalizer): Validates tracking health, estimates velocity, filters invalid frames.
 */
interface SensorInputNormalizer {
    fun normalize(raw: SensorFrame): SensorFrame
    fun reset()
}

/**
 * Module 2: Real-time obstacle perception (geometry + optional semantic cache).
 */
interface ObstaclePerceptionEngine {
    fun evaluate(
        frame: SensorFrame,
        semanticCache: List<TrackedObject> = emptyList(),
    ): List<Hazard>

    fun evaluate(
        frame: SensorFrame,
        semanticCache: List<TrackedObject> = emptyList(),
        sensitivity: ObstacleSensitivityTier,
    ): List<Hazard> = evaluate(frame, semanticCache)
}

/**
 * Module 3: Low-vision MR visual enhancement planner.
 */
interface EnhancementPlanner {
    fun plan(
        frame: SensorFrame,
        hazards: List<Hazard>,
        pointingTarget: PointingTarget?,
        config: EnhancementConfig = EnhancementConfig(),
    ): List<DrawCommand>

    fun planLightGrid(
        frame: SensorFrame,
        hazards: List<Hazard>,
        config: EnhancementConfig = EnhancementConfig(),
    ): LightPerceptionGrid? = null
}

/** Hardware port for external low-vision LED array glasses or visors over BLE or USB-Serial. */
interface PeripheralLightArrayPort {
    fun pushGrid(grid: LightPerceptionGrid)
    fun clear()

    companion object {
        val NO_OP = object : PeripheralLightArrayPort {
            override fun pushGrid(grid: LightPerceptionGrid) = Unit
            override fun clear() = Unit
        }
    }
}

/**
 * Module 4: Finger pointing locator and dwell-lock state machine.
 */
interface PointingLocatorEngine {
    fun update(frame: SensorFrame): PointingTarget?
    fun reset()
}

/**
 * Module 5: Pluggable AI recognition engine (local LiteRT / offline OCR / cloud VLM).
 */
interface RecognitionBackend {
    val backendId: String
    val supportedTasks: Set<RecognitionTask>
    val requiredPrivacy: PrivacyPolicy
    val priority: Int

    suspend fun recognize(request: InferenceRequest): RecognitionResult
}

interface RecognitionRouter {
    suspend fun infer(request: InferenceRequest): RecognitionResult
}

/**
 * Module 6: Feedback priority arbiter and audio/TTS output port.
 */
interface FeedbackOutputPort {
    /** False when the platform has no usable voice for the prompt language. Earcons and haptics still work. */
    val speechAvailable: Boolean get() = true
    fun triggerHaptic(event: FeedbackEvent.HapticPulse) {}
    fun playSpatialBeep(event: FeedbackEvent.SpatialBeep)
    fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean)
    fun stopSpeech()
}

interface FeedbackArbiter {
    val speechAvailable: Boolean get() = true
    fun setSpeechRatePercent(percent: Int) = Unit
    fun submit(event: FeedbackEvent)

    /** Returns true only when the voice announcement was accepted and spoken. */
    fun submitVoice(event: FeedbackEvent.VoiceAnnouncement): Boolean {
        submit(event)
        return true
    }

    /** Returns true only when the pulse was forwarded to the output. */
    fun submitHaptic(event: FeedbackEvent.HapticPulse, distanceM: Float? = null): Boolean {
        submit(event)
        return true
    }

    fun resetAudio() = reset()
    fun cancelRequest(requestId: Long)
    fun reset()
}

/**
 * Platform renderer port for applying abstract DrawCommands to the 3D spatial scene.
 */
interface SceneRenderPort {
    fun render(commands: List<DrawCommand>)
    fun clear()
}

/** Phone companion, map provider or simulated pedestrian guidance. */
interface NavigationPort {
    val telemetry: StateFlow<NavigationTelemetry> get() = NO_OP.telemetry
    val instructions: Flow<RouteInstruction>
    val locationFix: StateFlow<LocationFix?>
    suspend fun startGuidance(destination: GeoPoint)
    fun startDestinationByName(destinationName: String) = Unit
    fun stopGuidance()

    companion object {
        val NO_OP: NavigationPort = object : NavigationPort {
            override val telemetry = MutableStateFlow(NavigationTelemetry()).asStateFlow()
            override val instructions = emptyFlow<RouteInstruction>()
            override val locationFix = MutableStateFlow<LocationFix?>(null).asStateFlow()
            override suspend fun startGuidance(destination: GeoPoint) = Unit
            override fun stopGuidance() = Unit
        }
    }
}

/**
 * Cross-platform Always-On Wake-Word + Controller/Screen Push-To-Talk (PTT) voice control port.
 * Starts automatically upon entering the application so blind and low-vision users can operate
 * every feature 100% hands-free via wake word ("见晴" / "Solclair") or controller PTT button.
 */
interface VoiceControlPort {
    val utterances: Flow<VoiceUtteranceEvent>
    val listeningState: StateFlow<VoiceListeningState>
    /** True when the OS provides a native speech recognition service. */
    val isSpeechRecognitionAvailable: Boolean get() = true
    fun startAlwaysOnWakeListening()
    /** True only if the OS accepted an explicit handoff. It then owns the microphone. */
    suspend fun requestSystemAssistant(): Boolean = false
    /** False while the platform is requesting permission. Resume only on an explicit grant. */
    fun prepareMicrophone(): Boolean = true
    fun triggerPushToTalk(source: VoiceTriggerSource = VoiceTriggerSource.CONTROLLER_PTT)
    fun stopListening()

    companion object {
        val NO_OP: VoiceControlPort = object : VoiceControlPort {
            override val utterances: Flow<VoiceUtteranceEvent> = emptyFlow()
            override val listeningState: StateFlow<VoiceListeningState> =
                MutableStateFlow(VoiceListeningState.WAKE_ARMED).asStateFlow()
            override fun startAlwaysOnWakeListening() = Unit
            override fun triggerPushToTalk(source: VoiceTriggerSource) = Unit
            override fun stopListening() = Unit
        }
    }
}
