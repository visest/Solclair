package com.blindassist.shared.ios

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.AssistantHands
import com.blindassist.contracts.Pose
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.ManeuverType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.NavigationTelemetry
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.orchestrator.AssistUiState
import com.blindassist.geometry.VisualFrameProcessor
import com.blindassist.testing.fakes.SimulatedPointingMode
import com.blindassist.testing.fakes.SimulatedRoomSensorInput
import com.blindassist.testing.fakes.SyntheticSceneImageFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class IosAssistFacadeTest {
    private fun InferenceRequest.answer(id: String) =
        RecognitionResult(requestId, stamp, task, "已识别", 0.9f, id)

    private suspend fun externalFrame() = SimulatedRoomSensorInput().apply {
        setPointingMode(SimulatedPointingMode.TRIGGER_INSTANT_OCR)
        setControllerMode(ControllerMode.SINGLE_RIGHT)
    }.frames.first().copy(pointingSource = PointingSource.TOUCH_RAY)

    @Test
    fun facadeBridgesViewerAudioCameraAndCompanionTelemetryAndClearsDataOnStop() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val spoken = mutableListOf<String>()
        val frame = externalFrame()
        val nav = NavigationTelemetry(
            state = NavigationConnectionState.AMAP_ROUTING,
            maneuver = ManeuverType.TURN_RIGHT,
            distanceToManeuverM = 30,
            instructionText = "前方三十米右转",
        )
        facade.addStateObserver { states += it }
        facade.setFeedbackListener(object : IosPlatformFeedbackListener {
            override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
            override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) { spoken += event.text }
            override fun stopSpeech() = Unit
        })
        facade.startExternalSensorMode()
        facade.setViewerMode(DisplayViewerMode.LOW_VISION_CONTOUR)
        facade.cycleViewerMode()
        facade.setBackgroundDimAlpha(0.3f)
        facade.pushNavigationTelemetry(nav)
        runCurrent()
        assertEquals(listOf(nav.instructionText), spoken)
        assertEquals(nav, states.last().navigationTelemetry)
        facade.setAcousticProfile(AcousticProfile.STANDARD)
        facade.cycleAcousticProfile()
        facade.pushExternalSensorFrame(frame)
        runCurrent()
        val state = states.last()
        assertEquals(AcousticProfile.HAPTIC_ONLY, state.acousticProfile)
        assertEquals(DisplayViewerMode.SEVERE_DARK_ISOLATION, state.viewerMode)
        assertEquals(state.viewerMode, state.enhancementConfig.viewerMode)
        assertEquals(0.70f, state.enhancementConfig.backgroundDimAlpha)
        assertSame(frame.capturedImage, state.latestCameraFrame)
        assertNotNull(state.magnifierFrame)
        assertNotNull(state.lastRecognition)
        assertEquals(VisualSignCategory.SIGN_EMERGENCY_EXIT, state.salient2DDetections.single().category)
        assertEquals(1, spoken.size)
        facade.stop()
        runCurrent()
        facade.addStateObserver { states += it }
        facade.startExternalSensorMode()
        runCurrent()
        assertEquals(NavigationTelemetry(), states.last().navigationTelemetry)
        assertNull(states.last().latestCameraFrame)
        facade.stop()
        runCurrent()
    }

    @Test
    fun externalLightArrayFollowsBlockModeAndClearsBeforeListenerRelease() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val outputs = mutableListOf<LightPerceptionGrid?>()
        val listener = object : IosPeripheralLightArrayListener {
            override fun pushGrid(grid: LightPerceptionGrid) { outputs += grid }
            override fun clear() { outputs += null }
        }
        val frame = externalFrame()
        facade.addStateObserver { states += it }
        facade.setLightArrayListener(listener)
        facade.startExternalSensorMode()
        facade.toggleEnhancement()
        facade.toggleLightPerceptionMode()
        facade.pushExternalSensorFrame(frame)
        runCurrent()
        val grid = assertNotNull(states.last().lightPerceptionGrid)
        assertFalse(states.last().enhancementConfig.enabled)
        assertTrue(states.last().enhancementConfig.enableLightPerceptionBlocks)
        assertEquals(RiskLevel.WARN, grid.cellAt(1, 2)?.risk)
        assertEquals(grid, outputs.last())

        facade.pushExternalSensorFrame(frame.copy(health = TrackingHealth.LOST))
        runCurrent()
        assertNull(states.last().lightPerceptionGrid)
        assertNull(outputs.last())
        // Replaying the last sample must not re-light an array cleared by tracking loss.
        facade.pushExternalSensorFrame(frame)
        runCurrent()
        assertNull(outputs.last())
        val recovered = frame.copy(stamp = frame.stamp.copy(
            frameId = frame.stamp.frameId + 1, timeNs = frame.stamp.timeNs + 334_000_000L,
        ))
        facade.pushExternalSensorFrame(recovered)
        runCurrent()
        assertNotNull(outputs.last())
        facade.toggleLightPerceptionMode()
        runCurrent()
        assertNull(states.last().lightPerceptionGrid)
        assertNull(outputs.last())

        facade.toggleLightPerceptionMode()
        facade.pushExternalSensorFrame(recovered.copy(pointingRay = null))
        runCurrent()
        assertNotNull(outputs.last())
        facade.setLightArrayListener(null)
        runCurrent()
        assertNull(outputs.last())
        facade.setLightArrayListener(listener)
        facade.pushExternalSensorFrame(recovered)
        runCurrent()
        assertNotNull(outputs.last())
        facade.stop()
        runCurrent()
        assertNull(outputs.last())
        val count = outputs.size
        facade.startExternalSensorMode()
        facade.pushExternalSensorFrame(frame)
        runCurrent()
        assertEquals(count, outputs.size)
        facade.stop()
        runCurrent()
    }

    @Test
    fun togglingBlocksPreservesTheMagnifierWithoutAnotherSensorFrame() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        facade.addStateObserver { states += it }
        facade.startExternalSensorMode()
        facade.pushExternalSensorFrame(externalFrame())
        runCurrent()
        val viewport = assertNotNull(states.last().magnifierFrame)
        repeat(2) {
            facade.toggleLightPerceptionMode()
            runCurrent()
            assertSame(viewport, states.last().magnifierFrame)
        }
        facade.stop()
        runCurrent()
    }

    @Test
    fun hybridCloudRetriesFailedExternalOcrOnDevice() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val calls = mutableListOf<String>()
        facade.addStateObserver { states += it }
        facade.registerCloudRecognitionBackend { request, done ->
            calls += "cloud"
            done(request.answer("cloud").copy(isError = true))
        }
        facade.registerRecognitionBackend { request, done ->
            calls += "local"
            done(request.answer("local"))
        }
        facade.startExternalSensorMode()
        facade.cycleRecognitionMode()
        facade.pushExternalSensorFrame(externalFrame())
        runCurrent()
        assertEquals(RecognitionMode.HYBRID_CLOUD, states.last().recognitionMode)
        assertEquals(listOf("cloud", "local"), calls)
        assertEquals("local", states.last().lastRecognition?.backendId)
        facade.stop()
        runCurrent()
    }

    @Test
    fun simulationAndExternalFramesDriveViewportHapticsAndRoutedCallbacks() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val pulses = mutableListOf<FeedbackEvent.HapticPulse>()
        val requests = mutableListOf<InferenceRequest>()
        val renders = mutableListOf<List<DrawCommand>>()
        facade.addStateObserver { states += it }
        facade.setFeedbackListener(object : IosPlatformFeedbackListener {
            override fun triggerHaptic(event: FeedbackEvent.HapticPulse) { pulses += event }
            override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
            override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) = Unit
            override fun stopSpeech() = Unit
        })
        facade.setRenderListener(object : IosPlatformRenderListener {
            override fun render(commands: List<DrawCommand>) { renders += commands }
            override fun clear() { renders += emptyList<DrawCommand>() }
        })
        facade.registerRecognitionBackend { request, done ->
            requests += request
            done(request.answer("local"))
        }
        facade.registerCloudRecognitionBackend { request, done ->
            requests += request
            done(request.answer("cloud"))
        }
        facade.startSimulatedMode()
        facade.setVoiceMuted(true)
        facade.cycleSimulatedControllerMode()
        facade.cycleSimulatedPointing()
        advanceTimeBy(501)
        runCurrent()
        val simulated = states.last()
        assertEquals(ControllerMode.DUAL, simulated.controllerMode)
        assertTrue(simulated.hapticTelemetry.leftLevel > 0)
        assertEquals(1, pulses.size)
        assertTrue(renders.last().any { it is DrawCommand.PlanarTargetHighlight })
        assertTrue(renders.last().any { it is DrawCommand.PointingReticle })
        assertEquals("local", simulated.lastRecognition?.backendId)
        assertEquals(RecognitionTask.OBJECT_IDENTIFY, requests.single().task)
        assertEquals(PrivacyPolicy.LOCAL_READBACK_ONLY, requests.single().privacy)
        assertEquals(40, requests.single().croppedImage?.width)
        val viewport = assertNotNull(simulated.magnifierFrame)
        assertFalse(viewport.rgbaBytes.contentEquals(SyntheticSceneImageFactory.createFrame().rgbaBytes))

        facade.startExternalSensorMode()
        facade.cycleRecognitionMode()
        val frame = externalFrame()
        facade.pushExternalSensorFrame(frame)
        runCurrent()
        val external = states.last()
        assertEquals("ARKit", external.sourceName)
        assertEquals(RecognitionMode.HYBRID_CLOUD, external.recognitionMode)
        assertEquals(PointingSource.TOUCH_RAY, external.pointingTarget?.source)
        assertEquals("cloud", external.lastRecognition?.backendId)
        assertEquals(2, requests.size)
        assertEquals(PrivacyPolicy.CLOUD_ALLOWED, requests.last().privacy)
        assertEquals(RecognitionTask.TEXT_OCR, requests.last().task)
        assertEquals("sim_medicine_label", requests.last().targetIdHint)
        assertEquals(32, requests.last().croppedImage?.width)
        assertEquals(2, pulses.size)
        assertEquals(170, external.hapticTelemetry.rightLevel)
        assertEquals(0, external.hapticTelemetry.leftLevel)
        assertEquals(frame.stamp, assertNotNull(external.magnifierFrame).stamp)
        advanceTimeBy(601)
        assertEquals("静止", states.last().hapticTelemetry.patternLabel)
        facade.toggleMagnifierViewport()
        runCurrent()
        assertNull(states.last().magnifierFrame)
        facade.toggleMagnifierViewport()
        facade.pushExternalSensorFrame(frame.copy(health = TrackingHealth.LOST))
        runCurrent()
        assertNull(states.last().magnifierFrame)
        assertTrue(renders.last().isEmpty())
        facade.stop()
        runCurrent()
    }

    @Test
    fun normalSceneAndPrintedRegionsPassTheGateAndUseSimulationOnlyStub() = runTest {
        val scene = SyntheticSceneImageFactory.createFrame()
        val report = VisualFrameProcessor.assessQuality(scene)
        assertTrue(report.isUsable, report.toString())
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        facade.addStateObserver { states += it }
        facade.startSimulatedMode()
        repeat(2) { facade.cycleSimulatedPointing() }
        advanceTimeBy(501)
        val sign = assertNotNull(states.last().lastRecognition)
        assertEquals(RecognitionTask.TEXT_OCR, sign.task)
        assertTrue(sign.summaryText.contains("安全出口"), sign.summaryText)
        facade.cycleSimulatedPointing()
        advanceTimeBy(100)
        val label = assertNotNull(states.last().lastRecognition)
        assertTrue(label.summaryText.contains("药盒"), label.summaryText)
        assertEquals(0L, states.last().pointingTarget?.dwellMs)
        facade.startExternalSensorMode()
        facade.pushExternalSensorFrame(externalFrame())
        runCurrent()
        assertEquals("none", states.last().lastRecognition?.backendId)
        assertTrue(states.last().lastRecognition!!.isError)
        facade.stop()
        runCurrent()
    }

    @Test
    fun invalidImagesNeverReachCallbacksAndLateResultsAreIgnored() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        var reply: (() -> Unit)? = null
        facade.addStateObserver { states += it }
        facade.registerRecognitionBackend { request, done -> reply = { done(request.answer("late")) } }
        facade.startExternalSensorMode()
        val frame = externalFrame()
        for (image in listOf(SyntheticSceneImageFactory.createGlareFrame(), SyntheticSceneImageFactory.createBlurryFrame())) {
            facade.pushExternalSensorFrame(frame.copy(capturedImage = image.copy(stamp = frame.stamp)))
            runCurrent()
            assertNull(reply)
            assertEquals("quality-gate", states.last().lastRecognition?.backendId)
            facade.pushExternalSensorFrame(frame.copy(pointingRay = null))
            runCurrent()
        }
        facade.pushExternalSensorFrame(frame)
        runCurrent()
        val complete = assertNotNull(reply)
        facade.startSimulatedMode()
        runCurrent()
        complete()
        runCurrent()
        assertNull(states.last().lastRecognition)
        facade.stop()
        runCurrent()
        val count = states.size
        advanceTimeBy(1000)
        assertEquals(count, states.size)
    }

    @Test
    fun asyncProtocolBackendsWatchdogInterruptionAndAntiFlickerHoldWorkSafely() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val cancelledIds = mutableListOf<Long>()

        facade.addStateListener(object : IosStateListener {
            override fun onStateChanged(state: AssistUiState) {
                states += state
            }
        })
        facade.registerAsyncCloudRecognitionBackend(object : IosPlatformAsyncRecognitionBackend {
            override fun recognize(request: InferenceRequest, handler: IosRecognitionResultHandler) {
                handler.onResult(request.answer("async-cloud").copy(isError = true))
            }

            override fun cancel(requestId: Long) {
                cancelledIds += requestId
            }
        })
        facade.registerAsyncRecognitionBackend(object : IosPlatformAsyncRecognitionBackend {
            override fun recognize(request: InferenceRequest, handler: IosRecognitionResultHandler) {
                if (!handler.isCancelled) {
                    handler.onResult(request.answer("async-local"))
                }
            }
        })

        facade.startExternalSensorMode()
        facade.cycleRecognitionMode()
        facade.toggleLightPerceptionMode()

        val f1 = externalFrame()
        facade.pushExternalSensorFrame(f1)
        runCurrent()
        assertTrue(states.last().hasFreshEnvironmentFrame)
        assertEquals("async-local", states.last().lastRecognition?.backendId)
        val initialCells = assertNotNull(states.last().lightPerceptionGrid).cells

        // Rapid 50 ms frame with new center CRITICAL obstacle must hold previous sector layout (< 4 Hz anti-flicker)
        val centerHazardBoxes = listOf(
            f1.meshSnapshot!!.boxes.first().copy(
                id = "center_close",
                center = com.blindassist.contracts.Vec3(0f, 1.1f, -0.82f),
            ),
        )
        val f2 = f1.copy(
            stamp = f1.stamp.copy(frameId = f1.stamp.frameId + 1, timeNs = f1.stamp.timeNs + 50_000_000L),
            meshSnapshot = f1.meshSnapshot!!.copy(boxes = centerHazardBoxes),
        )
        facade.pushExternalSensorFrame(f2)
        runCurrent()
        assertEquals(initialCells, assertNotNull(states.last().lightPerceptionGrid).cells)

        // After >= 260 ms, sector layout updates normally
        val f3 = f2.copy(
            stamp = f2.stamp.copy(frameId = f2.stamp.frameId + 1, timeNs = f1.stamp.timeNs + 300_000_000L),
        )
        facade.pushExternalSensorFrame(f3)
        runCurrent()
        assertFalse(initialCells == assertNotNull(states.last().lightPerceptionGrid).cells)

        // Frame stall > 1500 ms triggers Fail-Closed LOST watchdog automatically
        advanceTimeBy(1501)
        runCurrent()
        assertEquals(TrackingHealth.LOST, states.last().trackingHealth)
        assertFalse(states.last().hasFreshEnvironmentFrame)
        assertNull(states.last().lightPerceptionGrid)
        assertNull(states.last().magnifierFrame)

        facade.stop()
        runCurrent()
    }

    @Test
    fun cameraPinchStartsOneIosCommandAndLateMicrophoneResultsAreIgnored() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val starts = mutableListOf<VoiceTriggerSource>()
        val replies = mutableListOf<FeedbackEvent.VoiceAnnouncement>()
        facade.addStateObserver { states += it }
        facade.setFeedbackListener(object : IosPlatformFeedbackListener {
            override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
            override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) { replies += event }
            override fun stopSpeech() = Unit
        })
        facade.setVoiceControlListener(object : IosVoiceControlListener {
            override fun onStartAlwaysOnWake() = Unit
            override fun onTriggerPushToTalk(source: VoiceTriggerSource) { starts += source }
            override fun onStopListening() = Unit
        })
        facade.restoreSpeechRate(125)
        facade.startExternalSensorMode()
        runCurrent()
        assertEquals(125, states.last().speechRatePercent)
        assertTrue(replies.isEmpty())
        for ((i, pinch) in listOf(.08f, .92f, .61f, .12f).withIndex()) {
            facade.pushExternalSensorFrame(SensorFrame(Stamp(i.toLong(), i * 90_000_000L, 3), Pose.IDENTITY,
                assistantHands = AssistantHands(left = pinch)))
            runCurrent()
        }
        assertEquals(listOf(VoiceTriggerSource.HAND_PINCH), starts)
        facade.pushMicrophoneResult("慢一点", VoiceTriggerSource.HAND_PINCH)
        runCurrent()
        assertEquals(115, states.last().speechRatePercent)
        assertEquals(115, replies.last().speechRatePercent)
        facade.pushMicrophoneResult("快一点", VoiceTriggerSource.HAND_PINCH)
        runCurrent()
        assertEquals(115, states.last().speechRatePercent)
        facade.adjustSpeechRate(0)
        runCurrent()
        assertEquals(100, states.last().speechRatePercent)
        facade.stop()
        runCurrent()
    }

    @Test
    fun handsFreeVoiceControlSwitchesModesAndDispatchesNavigationOnIos() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val facade = IosAssistFacade(dispatcher, dispatcher)
        val states = mutableListOf<AssistUiState>()
        val navDestinations = mutableListOf<String>()
        var wakeArmedCalls = 0
        var pttCalls = 0

        facade.addStateObserver { states += it }
        facade.setNavigationCommandListener(object : IosNavigationCommandListener {
            override fun onStartDestination(destinationName: String) {
                navDestinations += destinationName
            }

            override fun onStopNavigation() {
                navDestinations += "STOP"
            }
        })
        facade.setVoiceControlListener(object : IosVoiceControlListener {
            override fun onStartAlwaysOnWake() {
                wakeArmedCalls += 1
            }

            override fun onTriggerPushToTalk(source: com.blindassist.contracts.VoiceTriggerSource) {
                pttCalls += 1
            }

            override fun onStopListening() = Unit
        })

        facade.startSimulatedMode()
        runCurrent()
        assertEquals(1, wakeArmedCalls)
        assertEquals(com.blindassist.contracts.VoiceListeningState.WAKE_ARMED, states.last().voiceTelemetry.state)

        facade.submitVoiceTranscript("见晴切换到弱视泡沫", com.blindassist.contracts.VoiceTriggerSource.WAKE_WORD)
        runCurrent()
        assertEquals(com.blindassist.contracts.AssistUserTier.LOW_VISION, states.last().userTier)

        facade.triggerVoicePushToTalk(com.blindassist.contracts.VoiceTriggerSource.SCREEN_PTT)
        runCurrent()
        assertEquals(1, pttCalls)

        facade.submitVoiceTranscript("导航去中关村地铁站", com.blindassist.contracts.VoiceTriggerSource.SCREEN_PTT)
        runCurrent()
        assertEquals(listOf("中关村地铁站"), navDestinations)

        facade.stop()
        runCurrent()
    }
}
