package com.blindassist.orchestrator

import com.blindassist.contracts.*
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.geometry.ImageSpace
import kotlin.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ActivePerceptionTest {
    private class Rig(val scope: TestScope, local: Boolean = true) :
        FeedbackOutputPort, SceneRenderPort, SensorInputPort, RecognitionRouter, TextLocatorPort {
        val spoken = mutableListOf<String>()
        val requests = mutableListOf<InferenceRequest>()
        val scans = mutableListOf<Long>()
        val audio = MutableSharedFlow<VoiceUtteranceEvent>(extraBufferCapacity = 2)
        var ptt = 0
        var source: VoiceTriggerSource? = null
        var systemAvailable = false
        var systemRequests = 0
        var handoffDelayMs = 0L
        var microphoneReady = true
        var permissionChecks = 0
        val spokenRates = mutableListOf<Int>()
        var delayMs = 0L
        var lines = listOf(TextLineObservation("B-007.50", Roi(.58f, .40f, .72f, .53f)))
        var detected = emptyList<Hazard>()
        override val frames = emptyFlow<SensorFrame>()
        override val capabilities = MutableStateFlow(PlatformCapabilities("test", true, false, true, true, true))
        override fun render(commands: List<DrawCommand>) = Unit
        override fun clear() = Unit
        override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
        override fun stopSpeech() = Unit
        override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
            spoken += event.text
            spokenRates += event.speechRatePercent
        }
        override suspend fun infer(request: InferenceRequest): RecognitionResult {
            requests += request
            delay(delayMs)
            return RecognitionResult(request.requestId, request.stamp, request.task, "纸杯", .85f, "test")
        }
        override suspend fun locate(frame: CapturedImageFrame): List<TextLineObservation> {
            scans += frame.stamp.timeNs
            delay(delayMs)
            return lines
        }
        val engine = BlindAssistOrchestrator(
            DefaultSensorInputNormalizer(),
            object : ObstaclePerceptionEngine {
                override fun evaluate(frame: SensorFrame, semanticCache: List<TrackedObject>) =
                    detected.map { it.copy(stamp = frame.stamp) }
            },
            DefaultEnhancementPlanner(), DefaultPointingLocatorEngine(), this, DefaultFeedbackArbiter(this), this,
            imageDispatcher = StandardTestDispatcher(scope.testScheduler),
            voiceControlPort = object : VoiceControlPort by VoiceControlPort.NO_OP {
                override val utterances = audio
                override suspend fun requestSystemAssistant(): Boolean {
                    systemRequests++
                    delay(handoffDelayMs)
                    return systemAvailable
                }
                override fun prepareMicrophone(): Boolean {
                    permissionChecks++
                    return microphoneReady
                }
                override fun triggerPushToTalk(source: VoiceTriggerSource) {
                    this@Rig.source = source
                    ptt++
                }
            },
            textLocator = if (local) this else null,
        )
        val state get() = engine.uiState.value

        init {
            engine.setUserTier(AssistUserTier.LOW_VISION)
            engine.start(scope.backgroundScope, this)
            scope.runCurrent()
        }

        fun frame(
            ms: Long, at: Float? = null, trigger: Boolean = false, epoch: Long = 1,
            health: TrackingHealth = TrackingHealth.TRACKING, imageMs: Long? = ms, waitingForPose: Boolean = false,
            hands: AssistantHands? = null,
            rangePoint: Vec3? = null, surface: SurfaceQuery? = null, grip: Boolean = false, speed: Float = 0f, secure: Boolean = false, pose: Pose = Pose.IDENTITY,
        ) {
            val stamp = Stamp(ms, ms * 1_000_000L, epoch)
            val image = imageMs?.let {
                CapturedImageFrame(Stamp(it, it * 1_000_000L, epoch), 160, 96, ByteArray(160 * 96 * 4) { i ->
                    if (i % 4 == 3 || (i / 12) % 2 == 0) -1 else 0
                })
            }
            val panel = MeshBoxSummary("store", Vec3(0f, 0f, -2f), Vec3(4f, 2f, .01f), SemanticClass.SCREEN)
            val view = ImageProjection(pose, .5f, .8f, .5f, .5f)
            engine.processFrame(scope.backgroundScope, SensorFrame(
                stamp, pose, Vec3(speed, 0f, 0f), MeshSnapshot(stamp, listOf(panel)),
                pointingRay = at?.let { ImageSpace.ray(view, NormalizedPoint(it, .47f)) },
                primaryTriggerActive = trigger, secondaryTriggerActive = grip, capturedImage = image, health = health,
                assistantHands = hands,
                imageRef = if (secure) FrameRef("private", stamp, 160, 96) else null,
                registration = FrameRegistration(view, viewport = view, surfaces = surface, cameraAwaitingPose = waitingForPose,
                    rangeHit = rangePoint?.let { SurfaceHit("store", it) }),
            ))
            scope.runCurrent()
        }

        fun voice(text: String) {
            assertTrue(engine.submitVoiceTranscript(text, VoiceTriggerSource.CONTROLLER_PTT))
            scope.runCurrent()
        }
    }

    @Test fun pinchWithoutRayStartsOnlyOneShortCommandAndRemembersTheRate() = runTest {
        with(Rig(this)) {
            frame(0, hands = AssistantHands(left = .12f))
            frame(80, hands = AssistantHands(left = .86f))
            frame(150, hands = AssistantHands(left = .62f))
            assertEquals(0, ptt)
            frame(230, hands = AssistantHands(left = .15f))
            frame(280, hands = AssistantHands(left = .07f))
            assertEquals(VoiceTriggerSource.HAND_PINCH, source)
            assertEquals(1, ptt)
            assertEquals(0, systemRequests)
            assertTrue(requests.isEmpty() && scans.isEmpty())
            audio.emit(VoiceUtteranceEvent("语速调到一点二五倍", VoiceTriggerSource.HAND_PINCH))
            scope.runCurrent()
            assertEquals(125, state.speechRatePercent)
            assertEquals("语速 125%", state.speechRateNotice)
            assertEquals(listOf(125), spokenRates)
            scope.advanceTimeBy(2500)
            assertNull(state.speechRateNotice)
            engine.stop()
            engine.start(scope.backgroundScope, this)
            voice("语速多少")
            assertEquals(125, state.speechRatePercent)
            assertEquals(125, spokenRates.last())
        }
    }

    @Test fun pinchKeepsTheLastPointAcrossFingerCurlAndRejectsALaterRay() = runTest {
        with(Rig(this)) {
            val open = AssistantHands(right = .10f)
            val a = Vec3(-.7f, 0f, -2f)
            val b = Vec3(.7f, 0f, -2f)
            frame(10, .65f, hands = open, rangePoint = a)
            frame(420, .65f, hands = open, rangePoint = a)
            assertTrue(state.pointingTarget?.isLocked == true)
            frame(450, hands = open, rangePoint = b)
            frame(500, hands = AssistantHands(right = .92f), rangePoint = b)
            frame(620, hands = open, rangePoint = b)
            frame(750, .1f, hands = open, rangePoint = b)
            assertEquals(1, ptt)
            audio.emit(VoiceUtteranceEvent("测宽", VoiceTriggerSource.HAND_PINCH))
            scope.runCurrent()
            assertEquals(a, state.rangefinder.anchorA)
        }
    }

    @Test fun holdRequestsOneSystemAssistantOrOneFallbackButNeverBothMicrophones() = runTest {
        for (available in listOf(true, false)) with(Rig(this)) {
            systemAvailable = available
            frame(0, hands = AssistantHands(right = 0f))
            for (t in 100L..1600L step 100) frame(t, hands = AssistantHands(right = .9f))
            frame(1700, hands = AssistantHands(right = .1f))
            assertEquals(1, systemRequests)
            assertEquals(if (available) 0 else 1, permissionChecks)
            assertEquals(permissionChecks, ptt)
            assertEquals(!available, state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE)
        }
    }

    @Test fun lateAssistantFailureCannotReopenTheMicrophoneAfterInterruption() = runTest {
        for (interrupt in 0..3) with(Rig(this)) {
            handoffDelayMs = 650
            frame(0, hands = AssistantHands(right = 0f))
            for (t in 100L..1000L step 100) frame(t, hands = AssistantHands(right = .9f))
            assertEquals(1, systemRequests)
            engine.triggerVoicePushToTalk()
            assertEquals(0, permissionChecks)
            when (interrupt) {
                0 -> engine.stop()
                1 -> frame(1100, health = TrackingHealth.LOST)
                2 -> frame(1100, epoch = 2)
                else -> {
                    detected = listOf(hazard.copy(risk = RiskLevel.CRITICAL))
                    frame(1100)
                }
            }
            scope.advanceTimeBy(800)
            assertEquals(0, ptt)
            assertEquals(0, permissionChecks)
        }
    }

    @Test fun interruptedClicksAndPermissionGrantsDoNotSuppressTheFirstValidPtt() = runTest {
        with(Rig(this)) {
            frame(0, hands = AssistantHands(left = .1f))
            frame(80, hands = AssistantHands(left = .91f))
            frame(145, hands = null) // SpatialUI claimed the pointer
            engine.triggerVoicePushToTalk(VoiceTriggerSource.SCREEN_PTT)
            assertEquals(1, ptt)
            engine.triggerVoicePushToTalk()
            assertEquals(1, ptt)
        }
        with(Rig(this)) {
            microphoneReady = false
            frame(0, hands = AssistantHands(right = .1f))
            frame(80, hands = AssistantHands(right = .91f))
            frame(220, hands = AssistantHands(right = .15f))
            microphoneReady = true
            engine.triggerVoicePushToTalk()
            assertEquals(1, ptt)
        }
    }

    @Test fun lostHandRecenterControllerAndDangerAbortThePinch() = runTest {
        for (interruption in 0..5) with(Rig(this)) {
            val open = AssistantHands(right = .1f)
            val shut = AssistantHands(right = .95f)
            frame(0, hands = open)
            frame(80, hands = shut)
            when (interruption) {
                0 -> frame(180, hands = AssistantHands(left = .1f))
                1 -> frame(180, hands = shut, health = TrackingHealth.LOST)
                2 -> frame(180, hands = shut, epoch = 2)
                3 -> frame(180, hands = shut, trigger = true)
                4 -> {
                    detected = listOf(hazard.copy(risk = RiskLevel.CRITICAL))
                    frame(180, hands = shut)
                    detected = emptyList()
                }
                else -> engine.notifySensorInterrupted()
            }
            frame(260, hands = open)
            assertEquals(0, ptt, "interruption $interruption")
            assertEquals(0, systemRequests)
        }
    }

    @Test fun aMissingMicrophonePermissionDoesNotLeaveAPendingCaptureOrBlockReading() = runTest {
        with(Rig(this)) {
            microphoneReady = false
            frame(0, hands = AssistantHands(left = 0f))
            frame(80, hands = AssistantHands(left = .9f))
            frame(200, hands = AssistantHands(left = .1f))
            assertEquals(1, permissionChecks)
            assertEquals(0, ptt)
            assertNotEquals(VoiceListeningState.PTT_ACTIVE, state.voiceTelemetry.state)
            engine.notifyMicrophoneDenied()
            frame(360, .65f)
            frame(820, .65f)
            frame(930, .65f)
            assertEquals("B-007.50", state.readingWindow?.transcript)
        }
    }

    @Test fun speechRateClampsStepsPersistsAcrossResetAndHonoursMute() = runTest {
        with(Rig(this)) {
            engine.setSpeechRatePercent(-10, announce = false)
            assertEquals(50, state.speechRatePercent)
            assertTrue(spoken.isEmpty())
            frame(10)
            voice("读快一点")
            assertEquals(60, spokenRates.last())
            engine.adjustSpeechRate(-1)
            assertEquals(50, spokenRates.last())
            voice("语速三倍")
            assertEquals(200, state.speechRatePercent)
            engine.adjustSpeechRate(1)
            assertEquals(200, state.speechRatePercent)
            engine.adjustSpeechRate(0)
            assertEquals(100, state.speechRatePercent)
            val spokenBefore = spoken.size
            engine.setVoiceMuted(true)
            voice("说慢一点")
            assertEquals(90, state.speechRatePercent)
            assertEquals(spokenBefore, spoken.size)
            engine.setVoiceMuted(false)
            frame(70, epoch = 2)
            voice("语速是多少")
            assertEquals(90, spokenRates.last())
        }
    }

    @Test fun noMenuTwoIndependentObservationsAndAutomaticRelease() = runTest {
        with(Rig(this)) {
            frame(0)
            frame(400)
            frame(840, imageMs = 400)
            assertNull(state.readingWindow)
            assertEquals(1, scans.size)
            frame(1100)
            val lens = assertNotNull(state.readingWindow)
            assertEquals("B-007.50", lens.transcript)
            assertEquals(.58f, lens.panelRoi!!.left, .001f)
            assertTrue(lens.enlargedPixels.width < 100)
            assertTrue(spoken.isEmpty())
            frame(1200, speed = .8f)
            assertNull(state.readingWindow)
            frame(1800)
            frame(2500)
            assertNotNull(state.readingWindow)
            frame(2600, health = TrackingHealth.LOST)
            assertNull(state.readingWindow)
            assertNull(state.latestCameraFrame)
            assertNull(state.biopticFrame)
        }
    }

    @Test fun changingToSpeechOnlyKeepsTheBlindTierAndClearsThePaneImmediately() = runTest {
        with(Rig(this)) {
            frame(0)
            frame(400)
            frame(1100)
            assertNotNull(state.readingWindow)
            engine.setUserTier(AssistUserTier.TOTALLY_BLIND)
            assertEquals(AssistUserTier.TOTALLY_BLIND, state.userTier)
            assertNull(state.readingWindow)
            frame(1800)
            frame(2500)
            assertEquals(2, scans.size)
            assertNull(state.readingWindow)
            engine.setUserTier(AssistUserTier.SIGHTED)
            assertEquals(AssistUserTier.SIGHTED, state.userTier)
            frame(3200)
            frame(3900)
            assertEquals(2, scans.size)
        }
    }

    @Test fun fieldMinificationAndAutomaticLineReadingCanCoexistWithoutForcingASetting() = runTest {
        with(Rig(this)) {
            engine.setLowVisionSubType(LowVisionSubType.TUNNEL_VISION_MINIFY)
            frame(0)
            frame(400)
            frame(1100)
            assertEquals("B-007.50", state.readingWindow?.transcript)
            assertNull(state.biopticFrame)
            engine.updateEnhancementConfig { it.copy(enableMagnifierViewport = false) }
            assertNull(state.readingWindow)
            engine.setLowVisionSubType(LowVisionSubType.CENTRAL_SCOTOMA_AMD)
            engine.setLowVisionSubType(LowVisionSubType.TUNNEL_VISION_MINIFY)
            assertFalse(state.enhancementConfig.enableMagnifierViewport)
            frame(1800)
            frame(2500)
            assertNull(state.readingWindow)
            assertEquals(2, scans.size)
        }
    }

    @Test fun heldPlateReprojectsAgainstHeadTranslationAndReleasesOnRecenter() = runTest {
        val wall = SurfaceQuery { ray ->
            val d = (-2f - ray.origin.z) / ray.direction.z
            SurfaceHit("store", Vec3(ray.origin.x + ray.direction.x * d, ray.origin.y + ray.direction.y * d, -2f))
        }
        with(Rig(this)) {
            frame(0, surface = wall)
            frame(410, surface = wall)
            frame(1100, surface = wall)
            val first = assertNotNull(state.readingWindow)
            assertFalse(first.approximate)
            assertEquals("store", first.surface?.anchorId)
            frame(1200, surface = wall, pose = Pose(Vec3(.04f, 0f, 0f)))
            val next = assertNotNull(state.readingWindow)
            assertEquals(first.panelRoi!!.left - .01f, next.panelRoi!!.left, .0001f)
            frame(1300, epoch = 2)
            assertNull(state.readingWindow)
        }
    }

    @Test fun staleMissingOrSecurePixelsCannotOpenALens() = runTest {
        with(Rig(this)) {
            frame(0)
            frame(500, secure = true)
            frame(1500, imageMs = 0)
            frame(2200, imageMs = null)
            assertNull(state.latestCameraFrame)
            assertTrue(scans.isEmpty())
            assertNull(state.readingWindow)
            engine.setUserTier(AssistUserTier.SIGHTED)
            frame(3000)
            frame(4000)
            assertTrue(scans.isEmpty())
        }
    }

    @Test fun disagreeingDigitsStayAsPixelsAndAreNeverSpoken() = runTest {
        with(Rig(this)) {
            frame(10)
            voice("读一下右边的号码")
            assertNull(assertNotNull(state.readingWindow).transcript)
            lines = listOf(lines.single().copy(text = "B-00750"))
            frame(210)
            assertNull(assertNotNull(state.readingWindow).transcript)
            assertTrue(spoken.single().contains("没看清"))
            assertTrue(spoken.none { it.any(Char::isDigit) })
            voice("停")
            assertNull(state.readingWindow)
            assertNull(state.lastRecognition)
        }
    }

    @Test fun speakingWhilePointingStaysBoundToOriginalExposure() = runTest {
        with(Rig(this, local = false)) {
            delayMs = 800
            frame(100, .23f)
            frame(530, .23f)
            engine.triggerVoicePushToTalk()
            engine.triggerVoicePushToTalk()
            assertEquals(1, ptt)
            frame(610)
            frame(700, .77f)
            voice("我指的是什么")
            frame(820, .77f)
            frame(1190, .77f)
            advanceTimeBy(850)
            runCurrent()
            val voice = requests.last()
            assertEquals(530, voice.stamp.frameId)
            assertTrue(voice.roi!!.right < .5f)
            assertEquals("纸杯", state.lastRecognition?.summaryText)
            frame(1240, .77f)
            assertEquals(2, requests.size)
            assertEquals(listOf("左侧，纸杯"), spoken)
        }
    }

    @Test fun steadyPointReadsTextWithoutASecondGesture() = runTest {
        with(Rig(this)) {
            lines = listOf(TextLineObservation("问询处", lines.single().roi))
            frame(100, .65f)
            assertNull(state.readingWindow)
            frame(520, .65f)
            assertEquals("问询处", state.readingWindow?.transcript)
            assertEquals(listOf("右侧，问询处"), spoken)
            frame(620, .65f)
            assertEquals(1, scans.size)
            frame(710)
            assertNull(state.readingWindow)
        }
    }

    @Test fun twoExposuresBelongToThePressEvenAfterASlowUtteranceAndTurn() = runTest {
        with(Rig(this)) {
            frame(20)
            engine.triggerVoicePushToTalk()
            frame(230)
            frame(2400, pose = Pose(Vec3(1f, 0f, 0f)))
            voice("读一下右边的号码")
            assertEquals(listOf(20_000_000L, 230_000_000L), scans)
            assertTrue(spoken.any { it.contains("B-007.50") })
            assertNull(state.readingWindow)
        }
    }

    @Test fun releasingAShortGripAllowsAResultButChangingAPassivePointCancelsIt() = runTest {
        with(Rig(this)) {
            delayMs = 180
            lines = listOf(lines.single().copy(text = "问询处"))
            frame(20, .65f, grip = true)
            frame(90)
            advanceTimeBy(210)
            runCurrent()
            assertEquals("问询处", state.readingWindow?.transcript)
            assertEquals("右侧，问询处", spoken.single())
        }
        with(Rig(this, local = false)) {
            delayMs = 350
            frame(20, .65f)
            frame(460, .65f)
            frame(540, .23f)
            advanceTimeBy(400)
            runCurrent()
            assertTrue(spoken.isEmpty())
            assertNull(state.lastRecognition)
        }
    }

    @Test fun ordinalCountsAcrossTheWholeSceneFromTheSpecifiedEdge() = runTest {
        with(Rig(this)) {
            lines = listOf(
                TextLineObservation("服务台", Roi(.28f, .40f, .38f, .53f)),
                TextLineObservation("盥洗室", Roi(.07f, .40f, .17f, .53f)),
                TextLineObservation("出口", Roi(.78f, .40f, .90f, .53f)),
                TextLineObservation("阅览室", Roi(.51f, .40f, .66f, .53f)),
            )
            frame(80)
            voice("读从右往左第二个门牌")
            assertEquals("阅览室", state.readingWindow?.transcript)
            voice("读从左数第二个门牌")
            assertEquals("服务台", state.readingWindow?.transcript)
        }
    }

    @Test fun queuedVoiceEventsCannotTargetADifferentWorld() = runTest {
        with(Rig(this)) {
            frame(10)
            engine.triggerVoicePushToTalk()
            frame(40, epoch = 2)
            audio.emit(VoiceUtteranceEvent("读一下右边的号码", VoiceTriggerSource.CONTROLLER_PTT))
            runCurrent()
            assertTrue(scans.isEmpty())
            assertNull(state.readingWindow)
        }
    }

    @Test fun stopLossNewEpochAndDangerDiscardLateAnswers() = runTest {
        for (cause in 0..3) with(Rig(this, local = false)) {
            delayMs = 350
            frame(20)
            voice("这是什么")
            when (cause) {
                0 -> voice("停")
                1 -> frame(60, health = TrackingHealth.LOST)
                2 -> frame(60, epoch = 2)
                else -> {
                    detected = listOf(hazard.copy(risk = RiskLevel.CRITICAL))
                    frame(60)
                }
            }
            advanceTimeBy(400)
            runCurrent()
            assertNull(state.lastRecognition)
            assertTrue(spoken.none { it.contains("纸杯") })
        }
    }

    private val hazard = Hazard("door", Stamp(0, 0), Vec3(-1f, 0f, -2f), Vec3.UP, 2f, -30f,
        null, SemanticClass.DOOR, "门", .9f, RiskLevel.LOW)

    @Test fun searchFindsANewObjectOnceAndTimesOutWithoutSelections() = runTest {
        with(Rig(this)) {
            frame(100)
            voice("找左边的门")
            assertEquals(TargetSearchCategory.EXIT_OR_DOOR, state.targetSearchCategory)
            detected = listOf(hazard)
            frame(500)
            frame(550)
            assertNull(state.targetSearchCategory)
            assertEquals(1, spoken.count { it.contains("左前方") && it.contains("门") })
            voice("寻找楼梯")
            assertNotNull(state.targetSearchCategory)
            repeat(9) {
                advanceTimeBy(1000)
                frame(1550L + it * 1000)
            }
            assertNull(state.targetSearchCategory)
            assertEquals("暂时没找到", state.lastAnnouncement)
        }
    }

    @Test fun mutuallyExclusiveDirectionsAndAmbiguousSignsStayUnresolved() = runTest {
        val stamp = Stamp(1, 1)
        val a = Salient2DDetection(VisualSignCategory.TRAFFIC_LIGHT_RED, Roi(.15f, .1f, .2f, .20f), .9f, stamp)
        val b = a.copy(category = VisualSignCategory.TRAFFIC_LIGHT_GREEN, roi = Roi(.7f, .1f, .8f, .2f))
        val s = SceneSample(SensorFrame(stamp, Pose.IDENTITY), null, listOf(a,b), emptyList(), emptyList())
        val q = SceneQuestion(SceneQuestion.Kind.SIGNAL, SceneSide.RIGHT)
        assertEquals("右侧绿灯", s.signal(q, s.focus(q, 1)!!))
        val any = q.copy(side = SceneSide.ANY)
        assertNull(s.signal(any, s.focus(any, 2)!!))
        assertNull(s.copy(signs = listOf(a)).signal(q, s.focus(q, 3)!!))
        assertNull(s.focus(q.copy(requiresPoint = true), 4))
        assertEquals("绿灯", b.formatAnnouncementZh())
    }

    @Test fun lostCameraInvalidatesSpokenPointEvenIfTheCameraRecovers() = runTest {
        with(Rig(this)) {
            frame(20, .65f)
            engine.triggerVoicePushToTalk()
            frame(90, imageMs = null)
            frame(120, .22f)
            audio.emit(VoiceUtteranceEvent("读一下右边的号码", VoiceTriggerSource.CONTROLLER_PTT))
            runCurrent()
            assertTrue(scans.isEmpty())
            assertNull(state.readingWindow)
            assertFalse(state.isInspecting)
        }
    }

    @Test fun microphoneDenialGivesFeedbackWithoutDisablingPointing() = runTest {
        with(Rig(this)) {
            lines = listOf(TextLineObservation("入口", lines.single().roi))
            frame(10)
            engine.notifyMicrophoneDenied()
            assertEquals(0, ptt)
            assertEquals(listOf("麦克风未授权"), spoken)
            assertEquals(VoiceListeningState.UNAVAILABLE, state.voiceTelemetry.state)
            frame(110, .65f)
            frame(530, .65f)
            assertEquals("入口", state.readingWindow?.transcript)
        }
    }

    @Test fun explicitNumberCannotMigrateToTheStatusCueWhenTheSignLeavesView() = runTest {
        with(Rig(this)) {
            frame(10)
            voice("读右边的号码")
            frame(230)
            assertEquals("B-007.50", state.readingWindow?.transcript)
            frame(410, pose = Pose(Vec3(.35f, 0f, 0f)))
            assertNull(state.readingWindow)
            assertNull(state.activeCue)
            assertNull(state.lastRecognition)
        }
    }

    @Test fun motionGapPreservesOnlyTheAuthorizedAudioAnswerAtThePress() = runTest {
        with(Rig(this)) {
            frame(20)
            engine.triggerVoicePushToTalk()
            frame(215)
            frame(340, imageMs = null, waitingForPose = true, pose = Pose(Vec3(.45f, 0f, 0f)))
            audio.emit(VoiceUtteranceEvent("读一下右边的号码", VoiceTriggerSource.CONTROLLER_PTT))
            runCurrent()
            assertEquals(listOf(20_000_000L, 215_000_000L), scans)
            assertEquals(listOf("右侧，B-007.50"), spoken)
            assertNull(state.readingWindow)
            assertNull(state.activeCue)
        }
    }

    @Test fun revokedOrRestrictedReadbackAfterAMotionGapInvalidatesThePair() = runTest {
        for (secure in listOf(false, true)) with(Rig(this)) {
            frame(20)
            engine.triggerVoicePushToTalk()
            frame(215)
            frame(340, imageMs = null, waitingForPose = true)
            frame(380, imageMs = null, waitingForPose = secure, secure = secure)
            frame(450)
            audio.emit(VoiceUtteranceEvent("读一下右边的号码", VoiceTriggerSource.CONTROLLER_PTT))
            runCurrent()
            assertTrue(scans.isEmpty())
            assertTrue(spoken.isEmpty())
            assertNull(state.readingWindow)
            assertNull(state.activeCue)
        }
    }

    @Test fun widthUsesTheRayAtThePressAndAMissCannotBorrowALaterHit() = runTest {
        val a = Vec3(-.7f, 0f, -2f)
        val b = Vec3(.7f, 0f, -2f)
        for (initial in listOf(a, null)) with(Rig(this)) {
            frame(100, rangePoint = initial)
            engine.triggerVoicePushToTalk()
            frame(260, rangePoint = b)
            voice("测宽")
            assertEquals(initial, state.rangefinder.anchorA)
            assertNull(state.rangefinder.anchorB)
        }
    }

    @Test fun speechBeforeAStableFingerWaitsForThatPointAndReadsOnce() = runTest {
        with(Rig(this)) {
            frame(10)
            voice("读我指的号码")
            assertTrue(state.isInspecting)
            assertTrue(scans.isEmpty())
            frame(300, .65f)
            assertTrue(scans.isEmpty())
            frame(730, .65f)
            assertNull(assertNotNull(state.readingWindow).transcript)
            frame(820, .65f)
            frame(900, .65f)
            assertEquals("B-007.50", state.readingWindow?.transcript)
            assertEquals(listOf("右侧，B-007.50"), spoken)
            assertEquals(2, scans.size)
            assertFalse(state.isInspecting)
        }
    }

    @Test fun missingGestureCannotTurnIntoACenterReadAndStopCancelsTheWait() = runTest {
        for (stop in listOf(false, true)) with(Rig(this)) {
            frame(10)
            voice("读我指的号码")
            if (stop) voice("停")
            advanceTimeBy(2_250L)
            runCurrent()
            assertFalse(state.isInspecting)
            assertNull(state.readingWindow)
            assertTrue(scans.isEmpty())
            assertEquals(if (stop) emptyList() else listOf("没定位到指向"), spoken)
        }
    }

    @Test fun pendingImageCannotBeSilentlyRetargetedByATurn() = runTest {
        with(Rig(this)) {
            frame(10, imageMs = null)
            voice("读右边的号码")
            frame(160, pose = Pose(Vec3(.3f, 0f, 0f)))
            assertTrue(scans.isEmpty())
            assertNull(state.readingWindow)
            assertFalse(state.isInspecting)
        }
        with(Rig(this)) {
            frame(10, imageMs = null)
            voice("读右边的号码")
            frame(160)
            frame(380)
            assertEquals("B-007.50", state.readingWindow?.transcript)
        }
    }

    @Test fun changingDigitalSignClearsFirstAndOnlyReturnsAfterAgreement() = runTest {
        with(Rig(this)) {
            frame(20)
            voice("放大右边的数字")
            assertTrue(state.isInspecting)
            frame(130)
            assertEquals("B-007.50", state.readingWindow?.transcript)
            assertFalse(state.isInspecting)
            lines = listOf(lines.single().copy(text = "B-009.30"))
            frame(800)
            assertNull(state.readingWindow)
            assertNull(state.activeCue)
            frame(910)
            assertNull(state.readingWindow)
            frame(1500)
            assertEquals("B-009.30", state.readingWindow?.transcript)
            lines = emptyList()
            frame(2230)
            assertNull(state.readingWindow)
            assertEquals(1, spoken.size)
        }
    }

    @Test fun stopWithFingerStillHeldDoesNotRestartOrLeaveABusyLabel() = runTest {
        with(Rig(this)) {
            delayMs = 350
            frame(20, .65f)
            frame(510, .65f)
            assertTrue(state.isInspecting)
            voice("别念了")
            advanceTimeBy(400)
            frame(1000, .65f)
            frame(4500, .65f)
            assertNull(state.readingWindow)
            assertFalse(state.isInspecting)
            assertEquals(1, scans.size)
            assertTrue(spoken.none { it.contains("B-007") })
        }
    }

    @Test fun touchOnFirstCharacterOfWideLineIncludesTheWholeLine() = runTest {
        with(Rig(this)) {
            lines = listOf(TextLineObservation("城市图书馆阅览室", Roi(.22f, .4f, .85f, .54f)))
            frame(0, .23f)
            frame(420, .23f)
            assertEquals("城市图书馆阅览室", state.readingWindow?.transcript)
        }
    }

    @Test fun ambientDoorplateStaysVisibleBeyondFiveSecondsWhileSteadyAndClearsOnStop() = runTest {
        with(Rig(this)) {
            frame(0)
            frame(400)
            frame(1100)
            assertEquals("B-007.50", state.readingWindow?.transcript)
            for (t in 1800L..6800L step 700L) {
                frame(t)
                assertEquals("B-007.50", state.readingWindow?.transcript, "at ${t}ms")
            }
            voice("停")
            assertNull(state.readingWindow)
            frame(10_200L)
            assertNull(state.readingWindow)
        }
    }

    @Test fun questionsAreParsedBeforeGenericVerbsAndStopIsNotAnAccidentalNewSearch() {
        fun parse(text: String) = assertIs<VoiceParseOutcome.Matched>(
            VoiceCommandParser.parse(text, VoiceTriggerSource.CONTROLLER_PTT, false),
        ).intent
        assertEquals(VoiceCommandIntent.StopInspection, parse("停"))
        assertEquals(VoiceCommandIntent.ReadTextOcr, parse("把那边的字放大"))
        assertEquals(SceneQuestion(SceneQuestion.Kind.TEXT, SceneSide.RIGHT),
            assertIs<VoiceCommandIntent.Inspect>(parse("看一下右边的字")).query)
        assertEquals(SceneQuestion.Kind.NUMBER,
            assertIs<VoiceCommandIntent.Inspect>(parse("放大我指的数字")).query.kind)
        assertEquals(VoiceCommandIntent.SearchSemanticTarget(null), parse("停止寻找"))
        assertEquals(VoiceCommandIntent.SearchSemanticTarget(null), parse("取消寻找"))
        assertEquals(SceneQuestion(SceneQuestion.Kind.SIGNAL, SceneSide.RIGHT),
            assertIs<VoiceCommandIntent.Inspect>(parse("右边是什么灯")).query)
        assertEquals(SceneQuestion(SceneQuestion.Kind.TEXT, SceneSide.LEFT, ordinal = 2),
            assertIs<VoiceCommandIntent.Inspect>(parse("帮我读一下左边第二个门牌")).query)
        assertTrue(assertIs<VoiceCommandIntent.Inspect>(parse("我指的是什么")).query.requiresPoint)
    }
}
