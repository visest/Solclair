package com.blindassist.shared.ios

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.BiopticFilterMode
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DimmingGlarePreset
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.HandMenuAction
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceControlPort
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.contracts.VoiceUtteranceEvent
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.NavigationPort
import com.blindassist.contracts.NavigationTelemetry
import com.blindassist.contracts.PeripheralLightArrayPort
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionRouter
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.obstacle.DefaultObstaclePerceptionEngine
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.feature.recognition.DefaultRecognitionRouter
import com.blindassist.orchestrator.AssistUiState
import com.blindassist.orchestrator.BlindAssistOrchestrator
import com.blindassist.testing.fakes.SimulatedImageQuality
import com.blindassist.testing.fakes.SimulatedPointingMode
import com.blindassist.testing.fakes.SimulatedRoomSensorInput
import com.blindassist.testing.fakes.StubRecognitionBackend
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Start asynchronous recognition and return promptly. Completion can arrive on any queue. */
fun interface IosPlatformRecognitionBackend {
    fun recognize(request: InferenceRequest, completion: (RecognitionResult) -> Unit)
}

/** Objective-C / Swift protocol handler avoiding KotlinUnit closure return-type bridging. */
interface IosRecognitionResultHandler {
    val isCancelled: Boolean
    fun onResult(result: RecognitionResult)
}

/** Objective-C / Swift friendly async backend with explicit request cancellation hook. */
interface IosPlatformAsyncRecognitionBackend {
    fun recognize(request: InferenceRequest, handler: IosRecognitionResultHandler)
    fun cancel(requestId: Long) {}
}

interface IosStateListener {
    fun onStateChanged(state: AssistUiState)
}

interface IosPlatformFeedbackListener : FeedbackOutputPort
interface IosPlatformRenderListener : SceneRenderPort
interface IosPeripheralLightArrayListener : PeripheralLightArrayPort

interface IosNavigationCommandListener {
    fun onStartDestination(destinationName: String)
    fun onStopNavigation()
}

interface IosVoiceControlListener {
    fun onStartAlwaysOnWake()
    fun onTriggerPushToTalk(source: VoiceTriggerSource)
    fun onStopListening()
}

interface IosHandMenuListener {
    fun onHandMenuAction(action: HandMenuAction)
}

internal expect fun callbackDispatcher(): CoroutineDispatcher

private class PlatformBackend(
    private val callback: IosPlatformRecognitionBackend,
    override val requiredPrivacy: PrivacyPolicy,
) : RecognitionBackend {
    private val cloud = requiredPrivacy == PrivacyPolicy.CLOUD_ALLOWED
    override val backendId = if (cloud) "ios-cloud" else "ios-local"
    override val priority = if (cloud) 100 else 50
    override val supportedTasks = setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.TEXT_OCR)

    override suspend fun recognize(request: InferenceRequest): RecognitionResult =
        suspendCancellableCoroutine { continuation ->
            val completed = MutableStateFlow(false)
            callback.recognize(request) { result ->
                if (continuation.isActive && completed.compareAndSet(false, true)) continuation.resume(result)
            }
        }
}

private class PlatformAsyncBackend(
    private val backend: IosPlatformAsyncRecognitionBackend,
    override val requiredPrivacy: PrivacyPolicy,
) : RecognitionBackend {
    private val cloud = requiredPrivacy == PrivacyPolicy.CLOUD_ALLOWED
    override val backendId = if (cloud) "ios-cloud" else "ios-local"
    override val priority = if (cloud) 100 else 50
    override val supportedTasks = setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.TEXT_OCR)

    override suspend fun recognize(request: InferenceRequest): RecognitionResult =
        suspendCancellableCoroutine { continuation ->
            val completed = MutableStateFlow(false)
            val handler = object : IosRecognitionResultHandler {
                override val isCancelled: Boolean
                    get() = !continuation.isActive

                override fun onResult(result: RecognitionResult) {
                    if (continuation.isActive && completed.compareAndSet(false, true)) {
                        continuation.resume(result)
                    }
                }
            }
            continuation.invokeOnCancellation {
                backend.cancel(request.requestId)
            }
            backend.recognize(request, handler)
        }
}

private class ExternalInput : SensorInputPort {
    val latest = MutableStateFlow<SensorFrame?>(null)
    override val frames = latest.filterNotNull()
    override val capabilities = MutableStateFlow(
        PlatformCapabilities("ARKit", true, true, false, true, true),
    )
}

/** iOS delivers state and platform callbacks on the main queue. Call stop when the view closes. */
class IosAssistFacade internal constructor(
    dispatcher: CoroutineDispatcher,
    imageDispatcher: CoroutineDispatcher,
) {
    constructor() : this(callbackDispatcher(), Dispatchers.Default)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val simulated = SimulatedRoomSensorInput()
    private val external = ExternalInput()
    private val navigation = object : NavigationPort by NavigationPort.NO_OP {
        override val telemetry = MutableStateFlow(NavigationTelemetry())

        override fun startDestinationByName(destinationName: String) {
            navigationCommandListener?.onStartDestination(destinationName)
        }

        override fun stopGuidance() {
            navigationCommandListener?.onStopNavigation()
        }
    }
    private val voiceListeningFlow = MutableStateFlow(VoiceListeningState.UNAVAILABLE)
    private val voiceUtteranceFlow = MutableSharedFlow<VoiceUtteranceEvent>(extraBufferCapacity = 16)
    private val voicePort = object : VoiceControlPort {
        override val listeningState = voiceListeningFlow
        override val utterances = voiceUtteranceFlow

        override fun startAlwaysOnWakeListening() {
            voiceListeningFlow.value = VoiceListeningState.WAKE_ARMED
            voiceControlListener?.onStartAlwaysOnWake()
        }

        override fun triggerPushToTalk(source: VoiceTriggerSource) {
            voiceListeningFlow.value = VoiceListeningState.PTT_ACTIVE
            voiceControlListener?.onTriggerPushToTalk(source)
        }

        override fun stopListening() {
            voiceListeningFlow.value = VoiceListeningState.UNAVAILABLE
            voiceControlListener?.onStopListening()
        }
    }
    private val stub = StubRecognitionBackend()
    private val observers = mutableListOf<Job>()
    private var localBackend: RecognitionBackend? = null
    private var cloudBackend: RecognitionBackend? = null
    private var feedback: IosPlatformFeedbackListener? = null
    private var renderer: IosPlatformRenderListener? = null
    private var lightArrayListener: IosPeripheralLightArrayListener? = null
    private var navigationCommandListener: IosNavigationCommandListener? = null
    private var voiceControlListener: IosVoiceControlListener? = null
    private var handMenuListener: IosHandMenuListener? = null
    private var input: SensorInputPort? = null

    private val output = object : FeedbackOutputPort {
        override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) {
            feedback?.playSpatialBeep(event)
        }

        override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
            feedback?.speak(event, interruptCurrent)
        }

        override fun stopSpeech() {
            feedback?.stopSpeech()
        }

        override fun triggerHaptic(event: FeedbackEvent.HapticPulse) {
            feedback?.triggerHaptic(event)
        }
    }

    private val scene = object : SceneRenderPort {
        override fun render(commands: List<DrawCommand>) {
            renderer?.render(commands)
        }

        override fun clear() {
            renderer?.clear()
        }
    }

    private val lightArray = object : PeripheralLightArrayPort {
        override fun pushGrid(grid: LightPerceptionGrid) {
            lightArrayListener?.pushGrid(grid)
        }

        override fun clear() {
            lightArrayListener?.clear()
        }
    }

    private val router = object : RecognitionRouter {
        override suspend fun infer(request: InferenceRequest): RecognitionResult {
            val backends = listOfNotNull(cloudBackend, localBackend, stub.takeIf { input === simulated })
            return DefaultRecognitionRouter(backends).infer(request)
        }
    }

    private val assist = BlindAssistOrchestrator(
        inputNormalizer = DefaultSensorInputNormalizer(),
        obstacleEngine = DefaultObstaclePerceptionEngine(),
        enhancementPlanner = DefaultEnhancementPlanner(),
        pointingEngine = DefaultPointingLocatorEngine(),
        recognitionRouter = router,
        feedbackArbiter = DefaultFeedbackArbiter(output),
        sceneRenderer = scene,
        imageDispatcher = imageDispatcher,
        peripheralLightArray = lightArray,
        navigationPort = navigation,
        voiceControlPort = voicePort,
    )

    private fun dispatch(action: () -> Unit) {
        scope.launch { action() }
    }

    /** Register only on-device recognition here. Network backends use registerCloudRecognitionBackend. */
    fun registerRecognitionBackend(backend: IosPlatformRecognitionBackend?) = dispatch {
        localBackend = backend?.let { PlatformBackend(it, PrivacyPolicy.LOCAL_READBACK_ONLY) }
    }

    fun registerCloudRecognitionBackend(backend: IosPlatformRecognitionBackend?) = dispatch {
        cloudBackend = backend?.let { PlatformBackend(it, PrivacyPolicy.CLOUD_ALLOWED) }
    }

    fun registerAsyncRecognitionBackend(backend: IosPlatformAsyncRecognitionBackend?) = dispatch {
        localBackend = backend?.let { PlatformAsyncBackend(it, PrivacyPolicy.LOCAL_READBACK_ONLY) }
    }

    fun registerAsyncCloudRecognitionBackend(backend: IosPlatformAsyncRecognitionBackend?) = dispatch {
        cloudBackend = backend?.let { PlatformAsyncBackend(it, PrivacyPolicy.CLOUD_ALLOWED) }
    }

    fun setFeedbackListener(listener: IosPlatformFeedbackListener?) = dispatch { feedback = listener }

    fun setRenderListener(listener: IosPlatformRenderListener?) = dispatch { renderer = listener }

    fun setLightArrayListener(listener: IosPeripheralLightArrayListener?) = dispatch {
        if (lightArrayListener !== listener) {
            lightArrayListener?.clear()
            lightArrayListener = listener
        }
    }

    fun setNavigationCommandListener(listener: IosNavigationCommandListener?) = dispatch {
        navigationCommandListener = listener
    }

    fun setVoiceControlListener(listener: IosVoiceControlListener?) = dispatch {
        voiceControlListener = listener
    }

    fun setHandMenuListener(listener: IosHandMenuListener?) = dispatch {
        handMenuListener = listener
    }

    /** Only a live command window may consume a microphone result. App shortcuts use submitVoiceTranscript. */
    fun pushMicrophoneResult(transcript: String, source: VoiceTriggerSource) = dispatch {
        if (source != VoiceTriggerSource.WAKE_WORD) voiceUtteranceFlow.tryEmit(VoiceUtteranceEvent(transcript, source))
    }

    fun pushVoiceListeningState(state: VoiceListeningState) = dispatch {
        voiceListeningFlow.value = state
    }

    fun addStateObserver(observer: (AssistUiState) -> Unit) = dispatch {
        observers += scope.launch { assist.uiState.collect { observer(it) } }
    }

    fun addStateListener(listener: IosStateListener) = dispatch {
        observers += scope.launch { assist.uiState.collect { listener.onStateChanged(it) } }
        observers += scope.launch { assist.handMenuActions.collect { handMenuListener?.onHandMenuAction(it) } }
    }

    fun notifySensorInterrupted() = dispatch {
        if (input === external) {
            external.latest.value = null
            assist.notifySensorInterrupted()
        }
    }

    private fun start(source: SensorInputPort) = dispatch {
        external.latest.value = null
        input = source
        assist.start(scope, source)
    }

    fun startSimulatedMode() = start(simulated)

    fun startExternalSensorMode() = start(external)

    fun setExternalSourceName(name: String) = dispatch {
        external.capabilities.value = external.capabilities.value.copy(platformName = name)
    }

    fun pushExternalSensorFrame(frame: SensorFrame) = dispatch {
        if (input === external) external.latest.value = frame
    }

    fun toggleEnhancement() = dispatch { assist.updateEnhancementConfig { it.copy(enabled = !it.enabled) } }

    fun cycleContrastPreset() = dispatch { assist.cycleContrastPreset() }

    fun setClinicalColorProfile(profile: ClinicalColorProfile) = dispatch { assist.setClinicalColorProfile(profile) }

    fun cycleClinicalColorProfile() = dispatch { assist.cycleClinicalColorProfile() }

    fun setLowVisionSubType(subType: LowVisionSubType) = dispatch { assist.setLowVisionSubType(subType) }

    fun cycleLowVisionSubType() = dispatch { assist.cycleLowVisionSubType() }

    fun setBiopticFilterMode(mode: BiopticFilterMode) = dispatch { assist.setBiopticFilterMode(mode) }

    fun cycleBiopticFilterMode() = dispatch { assist.cycleBiopticFilterMode() }

    fun cycleBiopticZoomFactor() = dispatch { assist.cycleBiopticZoomFactor() }

    fun setTargetSearchCategory(category: TargetSearchCategory?) = dispatch { assist.setTargetSearchCategory(category) }

    fun cycleTargetSearchCategory() = dispatch { assist.cycleTargetSearchCategory() }

    fun setVisionImpairmentSim(simMode: VisionImpairmentSimMode) = dispatch { assist.setVisionImpairmentSim(simMode) }

    fun cycleVisionImpairmentSim() = dispatch { assist.cycleVisionImpairmentSim() }

    fun setViewerMode(mode: DisplayViewerMode) = dispatch { assist.setViewerMode(mode) }

    fun cycleViewerMode() = dispatch { assist.cycleViewerMode() }

    fun setUserTier(tier: AssistUserTier) = dispatch { assist.setUserTier(tier) }

    fun cycleUserTier() = dispatch { assist.cycleUserTier() }

    fun stepUserTier(delta: Int) = dispatch { assist.stepUserTier(delta) }

    fun setEyesFreeMenuOpen(open: Boolean) = dispatch { assist.setEyesFreeMenuOpen(open) }

    fun setObstacleSensitivity(tier: ObstacleSensitivityTier) = dispatch { assist.setObstacleSensitivity(tier) }

    fun cycleObstacleSensitivity() = dispatch { assist.cycleObstacleSensitivity() }

    fun stepObstacleSensitivity(delta: Int) = dispatch { assist.stepObstacleSensitivity(delta) }

    fun setDimmingGlarePreset(preset: DimmingGlarePreset) = dispatch { assist.setDimmingGlarePreset(preset) }

    fun cycleDimmingGlarePreset() = dispatch { assist.cycleDimmingGlarePreset() }

    fun stepDimmingGlarePreset(delta: Int) = dispatch { assist.stepDimmingGlarePreset(delta) }

    fun stepClinicalColorProfile(delta: Int) = dispatch { assist.stepClinicalColorProfile(delta) }

    fun setBiopticZoomFactor(zoomFactor: Int) = dispatch { assist.setBiopticZoomFactor(zoomFactor) }

    fun speakImmediateSceneBrief() = dispatch { assist.speakImmediateSceneBrief() }

    fun announceUiControlFeedback(text: String, hapticConfirm: Boolean = false) = dispatch {
        assist.announceUiControlFeedback(text, hapticConfirm)
    }

    fun triggerVoicePushToTalk(source: VoiceTriggerSource = VoiceTriggerSource.SCREEN_PTT) = dispatch {
        assist.triggerVoicePushToTalk(source)
    }

    fun submitVoiceTranscript(transcript: String, source: VoiceTriggerSource = VoiceTriggerSource.WAKE_WORD) = dispatch {
        assist.submitVoiceTranscript(transcript, source)
    }

    fun setBackgroundDimAlpha(alpha: Float) = dispatch { assist.setBackgroundDimAlpha(alpha) }

    fun setAcousticProfile(profile: AcousticProfile) = dispatch { assist.setAcousticProfile(profile) }

    fun cycleAcousticProfile() = dispatch { assist.cycleAcousticProfile() }

    fun pushNavigationTelemetry(telemetry: NavigationTelemetry) = dispatch { navigation.telemetry.value = telemetry }

    fun toggleMagnifierViewport() = dispatch { assist.toggleMagnifierViewport() }

    fun toggleLightPerceptionMode() = dispatch { assist.toggleLightPerceptionMode() }

    fun cycleRecognitionMode() = dispatch {
        val current = assist.uiState.value.recognitionMode
        assist.setRecognitionMode(
            if (current == RecognitionMode.OFFLINE_ONLY) RecognitionMode.HYBRID_CLOUD else RecognitionMode.OFFLINE_ONLY,
        )
    }

    fun cycleSimulatedPointing() = dispatch {
        val modes = SimulatedPointingMode.entries
        simulated.setPointingMode(modes[(simulated.getPointingMode().ordinal + 1) % modes.size])
    }

    fun cycleSimulatedControllerMode() = dispatch { simulated.cycleControllerMode() }

    fun toggleSimulatedApproach() = dispatch {
        simulated.setCriticalApproach(!simulated.isCriticalApproachActive())
    }

    fun setSimulatedImageQuality(quality: SimulatedImageQuality) = dispatch { simulated.setImageQuality(quality) }

    fun restoreSpeechRate(percent: Int) = dispatch { assist.setSpeechRatePercent(percent, announce = false) }

    fun adjustSpeechRate(direction: Int) = dispatch { assist.adjustSpeechRate(direction) }

    fun setVoiceMuted(muted: Boolean) = dispatch { assist.setVoiceMuted(muted) }

    fun toggleRangefinder() = dispatch { assist.toggleRangefinder() }

    fun markRangefinderWidthPoint() = dispatch { assist.markRangefinderWidthPoint() }

    fun clearRangefinderWidthPoints() = dispatch { assist.clearRangefinderWidthPoints() }

    /** Releases Swift callbacks. Re-register them before starting another session. */
    fun stop() = dispatch {
        input = null
        assist.stop()
        navigation.telemetry.value = NavigationTelemetry()
        external.latest.value = null
        observers.forEach { it.cancel() }
        observers.clear()
        localBackend = null
        cloudBackend = null
        feedback = null
        renderer = null
        lightArrayListener = null
        navigationCommandListener = null
        voiceControlListener = null
        handMenuListener = null
    }
}
