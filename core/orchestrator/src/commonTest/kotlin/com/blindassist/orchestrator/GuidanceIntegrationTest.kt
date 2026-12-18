package com.blindassist.orchestrator

import com.blindassist.contracts.AcousticProfile
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.FeedbackPriority
import com.blindassist.contracts.FrameRegistration
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.ManeuverType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.NavigationPort
import com.blindassist.contracts.NavigationTelemetry
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackedObject
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.feature.recognition.DefaultRecognitionRouter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class GuidanceIntegrationTest {
    private class Session(
        val scope: TestScope,
        privacy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
    ) : FeedbackOutputPort, SceneRenderPort, SensorInputPort {
        val voices = mutableListOf<FeedbackEvent.VoiceAnnouncement>()
        val beeps = mutableListOf<FeedbackEvent.SpatialBeep>()
        val pulses = mutableListOf<FeedbackEvent.HapticPulse>()
        val navigation = MutableStateFlow(NavigationTelemetry())
        var hazards = emptyList<Hazard>()
        var voiceAvailable = true
        override val speechAvailable get() = voiceAvailable
        override val frames = emptyFlow<SensorFrame>()
        override val capabilities = MutableStateFlow(PlatformCapabilities("test", true, false, false, true, true))
        override fun render(commands: List<DrawCommand>) = Unit
        override fun clear() = Unit
        override fun stopSpeech() = Unit
        override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) { voices += event }
        override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) { beeps += event }
        override fun triggerHaptic(event: FeedbackEvent.HapticPulse) { pulses += event }

        val assist = BlindAssistOrchestrator(
            inputNormalizer = DefaultSensorInputNormalizer(),
            obstacleEngine = object : ObstaclePerceptionEngine {
                override fun evaluate(frame: SensorFrame, semanticCache: List<TrackedObject>) =
                    hazards.map { it.copy(stamp = frame.stamp) }
            },
            enhancementPlanner = DefaultEnhancementPlanner(),
            pointingEngine = DefaultPointingLocatorEngine(),
            recognitionRouter = DefaultRecognitionRouter(emptyList()),
            feedbackArbiter = DefaultFeedbackArbiter(this),
            sceneRenderer = this,
            privacyPolicy = privacy,
            imageDispatcher = StandardTestDispatcher(scope.testScheduler),
            navigationPort = object : NavigationPort by NavigationPort.NO_OP {
                override val telemetry = navigation
            },
        )
        val state get() = assist.uiState.value

        fun frame(
            ms: Long,
            mode: ControllerMode = ControllerMode.NONE,
            epoch: Long = 0,
            image: CapturedImageFrame? = null,
            health: TrackingHealth = TrackingHealth.TRACKING,
            pose: Pose = Pose.IDENTITY,
            registration: FrameRegistration? = null,
        ) {
            val stamp = Stamp(ms, ms * 1_000_000, epoch)
            assist.processFrame(
                scope,
                SensorFrame(
                    stamp,
                    pose,
                    controllerMode = mode,
                    capturedImage = image,
                    health = health,
                    registration = registration,
                ),
            )
        }

        fun scan(
            ms: Long,
            color: Int,
            pose: Pose = Pose.IDENTITY,
            registration: FrameRegistration? = null,
        ) {
            val rgba = ByteArray(40 * 32 * 4)
            for (i in 0 until 40 * 32) {
                val x = i % 40 - 20
                val y = i / 40 - 16
                val rgb = if (x * x + y * y <= 36) color else 0x161616
                rgba[4 * i] = (rgb shr 16).toByte()
                rgba[4 * i + 1] = (rgb shr 8).toByte()
                rgba[4 * i + 2] = rgb.toByte()
                rgba[4 * i + 3] = -1
            }
            val image = CapturedImageFrame(Stamp(ms, ms * 1_000_000), 40, 32, rgba)
            frame(ms, image = image, pose = pose, registration = registration)
            scope.runCurrent()
            assertSame(image, state.latestCameraFrame)
        }
    }

    private val warn = Hazard(
        "a", Stamp(0, 0), Vec3.FORWARD, Vec3.UP, 1.8f, 0f, null, SemanticClass.CHAIR, "椅子", 1f, RiskLevel.WARN,
    )
    private val critical = warn.copy(risk = RiskLevel.CRITICAL, distanceM = 0.8f)

    @Test
    fun missingVoiceIsAnnouncedOnceAndWarningsFallBackToEarconsWithControllers() = runTest {
        with(Session(this)) {
            voiceAvailable = false
            hazards = listOf(warn)
            frame(0, ControllerMode.DUAL)
            assertEquals(false, state.speechAvailable)
            assertNotNull(state.speechEngineNotice)
            assertTrue(beeps.isNotEmpty(), "a held controller must not leave a voiceless warning silent")
            scope.advanceTimeBy(6_100L)
            scope.runCurrent()
            assertNull(state.speechEngineNotice)
            assertEquals(false, state.speechAvailable)
        }
        with(Session(this)) {
            hazards = listOf(warn)
            frame(0, ControllerMode.DUAL)
            assertTrue(state.speechAvailable)
            assertNull(state.speechEngineNotice)
            assertTrue(beeps.isEmpty(), "with a voice, controllers carry WARN by vibration only")
        }
    }

    @Test
    fun warnOnlyBeepsOnBareHandEntryAndUsesProfileSpecificVoiceIntervals() = runTest {
        for ((profile, interval) in listOf(AcousticProfile.QUIET_EDGE_ONLY to 18_000L, AcousticProfile.STANDARD to 8_000L)) {
            for (mode in ControllerMode.entries) {
                val session = Session(this)
                with(session) {
                    assist.setAcousticProfile(profile)
                    hazards = listOf(warn)
                    frame(0, mode)
                    frame(interval - 1, mode)
                    frame(interval, mode)
                    assertEquals(listOf(0L, interval), voices.map { it.stamp.frameId })
                    assertEquals(if (mode == ControllerMode.NONE) 1 else 0, beeps.size)
                    assertEquals(mode == ControllerMode.NONE, pulses.isEmpty())
                    assist.stop()
                }
            }
        }
    }

    @Test
    fun approachAccumulatesAndEscalationPreemptsThePreviousCooldown() = runTest {
        with(Session(this)) {
            hazards = listOf(warn)
            frame(0)
            hazards = listOf(warn.copy(distanceM = 1.60f))
            frame(100)
            hazards = listOf(warn.copy(distanceM = 1.45f))
            frame(200)
            hazards = listOf(critical)
            frame(250)
            hazards = listOf(critical.copy(distanceM = 0.62f))
            frame(300)
            assertEquals(listOf(0L, 200L, 250L, 300L), voices.map { it.stamp.frameId })
            assertEquals(listOf(0L, 250L, 300L), beeps.map { it.stamp.frameId })
            assertEquals(FeedbackPriority.CRITICAL, voices.last().priority)
        }
    }

    @Test
    fun stationaryCriticalHasIndependentBeepAndVoiceDeadlinesAndShortTtcRemainsUrgent() = runTest {
        with(Session(this)) {
            hazards = listOf(critical)
            for (time in listOf(0L, 1799L, 1800L, 3600L, 5400L, 6499L, 6500L)) frame(time)
            assertEquals(listOf(0L, 1800L, 3600L, 5400L), beeps.map { it.stamp.frameId })
            assertEquals(listOf(0L, 6500L), voices.map { it.stamp.frameId })
            hazards = listOf(critical.copy(ttcSec = 1.1f))
            frame(6600)
            assertEquals(6600L, beeps.last().stamp.frameId)
            frame(9300)
            assertEquals(9300L, voices.last().stamp.frameId)
        }
    }

    @Test
    fun hazardMemorySurvivesSecondaryRankAndBriefAbsenceButExpiresOnLossEpochAndStop() = runTest {
        with(Session(this)) {
            hazards = listOf(warn)
            frame(0)
            hazards = listOf(warn.copy(id = "b"), warn)
            frame(4000)
            hazards = listOf(warn)
            frame(5000)
            hazards = emptyList()
            frame(6000)
            hazards = listOf(warn)
            frame(8000)
            assertEquals(2, voices.size)
            hazards = emptyList()
            frame(8100)
            hazards = listOf(warn)
            frame(11001)
            frame(11050, epoch = 1)
            assist.stop()
            frame(11100, epoch = 1)
            assertEquals(listOf(0L, 4000L, 11001L, 11050L, 11100L), voices.map { it.stamp.frameId })
        }
    }

    @Test
    fun hapticOnlyAndMuteSilenceHazardsSignsAndNavigationWithoutDisablingHaptics() = runTest {
        for (mute in listOf(true, false)) {
            with(Session(this)) {
                if (mute) assist.setVoiceMuted(true) else assist.setAcousticProfile(AcousticProfile.HAPTIC_ONLY)
                assist.start(scope, this)
                navigation.value = NavigationTelemetry(state = NavigationConnectionState.GPS_WEAK_PAUSED)
                hazards = listOf(critical)
                frame(0, ControllerMode.DUAL)
                scan(500, 0xff0000)
                assertEquals(1, pulses.size)
                assertEquals(1, state.salient2DDetections.size)
                assertEquals(navigation.value, state.navigationTelemetry)
                assertTrue(voices.isEmpty() && beeps.isEmpty())
                assist.stop()
            }
        }
    }

    @Test
    fun passiveWatchSamplesAt350msAnnouncesTransitionsAndRearmsOnlyAfterAbsence() = runTest {
        with(Session(this)) {
            val red = VisualSignCategory.TRAFFIC_LIGHT_RED
            val green = VisualSignCategory.TRAFFIC_LIGHT_GREEN
            scan(0, 0xff1000)
            assertEquals(red, state.salient2DDetections.single().category)
            assertNotNull(state.magnifierFrame)
            scan(349, 0x00ff28)
            assertEquals(red, state.salient2DDetections.single().category)
            scan(350, 0x00ff28)
            // Transient 1-2 frame occlusion (750 ms & 1200 ms blank frames within 1.85 s hold window) must NOT blink sign off
            scan(750, 0)
            assertEquals(green, state.salient2DDetections.single().category)
            scan(1000, 0x00ff28)
            scan(6000, 0x00ff28)
            scan(10500, 0)
            assertTrue(state.salient2DDetections.isEmpty())
            scan(10900, 0x00ff28)
            assertEquals(listOf(red, green).map { it.defaultAnnouncementZh }, voices.map { it.text })
            scan(15401, 0)
            scan(15800, 0x00ff28)
            assertEquals(listOf(red, green, green).map { "sign_${it.name}" }, voices.map { it.cooldownKey })
            assertTrue(voices.all { it.priority == FeedbackPriority.HIGH })
            assist.notifySensorInterrupted()
            assertNull(state.latestCameraFrame)
            assertTrue(state.salient2DDetections.isEmpty())
            scan(16200, 0xff1000)
            frame(16600, image = state.latestCameraFrame, health = TrackingHealth.LOST)
            runCurrent()
            assertTrue(state.salient2DDetections.isEmpty())
            assertNull(state.latestCameraFrame)
        }
    }

    @Test
    fun cameraPreviewAndPassiveWatchRejectSecureAndWrongEpochImages() = runTest {
        val image = Session(this).run {
            scan(0, 0xff1000)
            assertNotNull(state.latestCameraFrame)
        }
        for (privacy in listOf(PrivacyPolicy.LOCAL_SECURE_ONLY, PrivacyPolicy.LOCAL_READBACK_ONLY)) {
            with(Session(this, privacy)) {
                frame(0, epoch = if (privacy == PrivacyPolicy.LOCAL_SECURE_ONLY) 0 else 1, image = image)
                runCurrent()
                assertNull(state.latestCameraFrame)
                assertNull(state.magnifierFrame)
                assertTrue(state.salient2DDetections.isEmpty())
                assertTrue(voices.isEmpty())
            }
        }
    }

    @Test
    fun pendingScanIsCancelledWhenTheWorldChangesOrSessionStops() = runTest {
        with(Session(this)) {
            scan(0, 0xff1000)
            val image = assertNotNull(state.latestCameraFrame)
            frame(400, image = image)
            frame(500, epoch = 1)
            runCurrent()
            assertTrue(state.salient2DDetections.isEmpty())
            frame(900, epoch = 1, image = image.copy(stamp = Stamp(900, 900_000_000, 1)))
            assist.stop()
            runCurrent()
            assertNull(state.latestCameraFrame)
            assertTrue(state.salient2DDetections.isEmpty())
            assertEquals(1, voices.size)
        }
    }

    @Test
    fun navigationPublishesEveryUpdateButOnlySpeaksMilestonesAndOnePause() = runTest {
        with(Session(this)) {
            assist.start(scope, this)
            val route = NavigationTelemetry(
                state = NavigationConnectionState.AMAP_ROUTING, roadName = "甲路", maneuver = ManeuverType.TURN_LEFT,
            )
            fun push(next: NavigationTelemetry) {
                navigation.value = next
                scope.runCurrent()
                assertEquals(next, state.navigationTelemetry)
            }
            push(route.copy(state = NavigationConnectionState.COMPANION_READY))
            for (distance in listOf(100, 72, 51, 50, 36, 35, 16, 15, 9, 0)) {
                push(route.copy(distanceToManeuverM = distance, instructionText = "左转$distance"))
            }
            assertEquals(listOf("左转100", "左转35", "左转15"), voices.map { it.text })
            val paused = route.copy(state = NavigationConnectionState.GPS_WEAK_PAUSED)
            push(paused)
            push(paused.copy(gpsAccuracyM = 60f))
            assertEquals(4, voices.size)
            assertEquals(paused.state.labelZh, voices.last().text)
            val nextRoad = route.copy(roadName = "乙路", state = NavigationConnectionState.SIMULATED_ROUTING)
            push(nextRoad)
            push(nextRoad.copy(maneuver = ManeuverType.TURN_RIGHT))
            push(nextRoad.copy(maneuver = ManeuverType.ARRIVED))
            push(nextRoad.copy(maneuver = ManeuverType.ARRIVED, instructionText = "已抵达"))
            assertEquals(listOf("左转", "右转", "已到达"), voices.takeLast(3).map { it.text })
            assertEquals(7, voices.size)
            assertTrue(voices.all { it.priority == FeedbackPriority.NORMAL })
            assist.stop()
            navigation.value = route
            runCurrent()
            assertEquals(NavigationTelemetry(), state.navigationTelemetry)
            assertEquals(7, voices.size)
        }
    }

    @Test
    fun viewerSettingsAndProfileSurviveRestartsAndStaySynchronizedWithConfig() = runTest {
        with(Session(this)) {
            assertEquals(DisplayViewerMode.TESTER_TRANSLUCENT, state.viewerMode)
            assertEquals(AcousticProfile.QUIET_EDGE_ONLY, state.acousticProfile)
            assist.cycleViewerMode()
            assertEquals(DisplayViewerMode.LOW_VISION_CONTOUR, state.enhancementConfig.viewerMode)
            assist.updateEnhancementConfig { it.copy(viewerMode = DisplayViewerMode.SEVERE_DARK_ISOLATION) }
            assist.setBackgroundDimAlpha(1.4f)
            assist.cycleAcousticProfile()
            assist.stop()
            assertEquals(AcousticProfile.STANDARD, state.acousticProfile)
            assertEquals(DisplayViewerMode.SEVERE_DARK_ISOLATION, state.viewerMode)
            assertEquals(0.96f, state.enhancementConfig.backgroundDimAlpha)
            assist.cycleViewerMode()
            assertEquals(DisplayViewerMode.TESTER_TRANSLUCENT, state.viewerMode)
        }
    }

    @Test
    fun redLightDeferredDuringCriticalSpeechRetriesImmediatelyAfterSpeechClears() = runTest {
        with(Session(this)) {
            hazards = listOf(critical)
            frame(0)
            assertEquals(1, voices.size)
            assertEquals(FeedbackPriority.CRITICAL, voices.single().priority)

            // Red signal appears while CRITICAL speech window (~1.8s) is still active -> deferred, not permanently swallowed
            hazards = emptyList()
            scan(400, 0xff1000)
            assertEquals(1, voices.size)

            // Next passive scan after CRITICAL speech window clears -> immediately announces the red light
            scan(2500, 0xff1000)
            assertEquals(2, voices.size)
            assertEquals(VisualSignCategory.TRAFFIC_LIGHT_RED.defaultAnnouncementZh, voices.last().text)
        }
    }

    @Test
    fun rapidTrackingLossClearsImmediatelyAndCapsBothReactivationsAt3Hz() = runTest {
        val rendered = mutableListOf<List<DrawCommand>>()
        val session = object : FeedbackOutputPort, SceneRenderPort {
            override fun render(commands: List<DrawCommand>) { rendered.add(commands) }
            override fun clear() { rendered.add(emptyList()) }
            override fun stopSpeech() = Unit
            override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) = Unit
            override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) = Unit
        }
        val assist = BlindAssistOrchestrator(
            inputNormalizer = DefaultSensorInputNormalizer(),
            obstacleEngine = object : ObstaclePerceptionEngine {
                override fun evaluate(frame: SensorFrame, semanticCache: List<TrackedObject>) =
                    if (frame.health == TrackingHealth.LOST) emptyList() else listOf(warn.copy(stamp = frame.stamp))
            },
            enhancementPlanner = DefaultEnhancementPlanner(),
            pointingEngine = DefaultPointingLocatorEngine(),
            recognitionRouter = DefaultRecognitionRouter(emptyList()),
            feedbackArbiter = DefaultFeedbackArbiter(session),
            sceneRenderer = session,
            imageDispatcher = StandardTestDispatcher(testScheduler),
        )
        assist.setViewerMode(DisplayViewerMode.SEVERE_DARK_ISOLATION)
        assist.toggleLightPerceptionMode()

        // Include a clock starting at zero, the previous 200 ms threshold, and the boundary.
        val gridOnsets = mutableListOf<Long>()
        var prevGridActive = false
        val domeOnsets = mutableListOf<Long>()
        val times = listOf(0L, 50L, 200L, 250L, 333L, 333L, 334L, 400L, 500L, 600L, 668L)
        for ((step, ms) in times.withIndex()) {
            val health = if (step % 2 == 0) TrackingHealth.TRACKING else TrackingHealth.LOST
            val stamp = Stamp(step.toLong() + 1L, ms * 1_000_000L)
            assist.processFrame(this, SensorFrame(stamp, Pose.IDENTITY, health = health))
            val curActive = assist.uiState.value.lightPerceptionGrid != null
            if (health == TrackingHealth.LOST) {
                // Immediate 0 ms Fail-Closed clear on LOST
                assertTrue(!curActive)
                assertTrue(rendered.last().none { it is DrawCommand.BackgroundDimmerDome })
            }
            if (rendered.last().any { it is DrawCommand.BackgroundDimmerDome && it.enabled }) domeOnsets += ms
            if (curActive && !prevGridActive) {
                gridOnsets += ms
            }
            prevGridActive = curActive
        }
        assertEquals(listOf(0L, 334L, 668L), gridOnsets)
        assertEquals(gridOnsets, domeOnsets)
    }

    @Test
    fun multiPersonCrowdConsolidatesWarnChatterIntoCorridorGuidanceWhileKeepingCriticalPreemption() = runTest {
        with(Session(this)) {
            val pedLeft1 = Hazard("p1", Stamp(0, 0), Vec3(-0.7f, 0.9f, -1.7f), Vec3(0.5f, 1.7f, 0.5f), 1.65f, -24f, 2.2f, SemanticClass.HUMAN, "横向穿行行人", 0.9f, RiskLevel.WARN)
            val pedLeft2 = Hazard("p2", Stamp(0, 0), Vec3(-0.4f, 0.9f, -1.9f), Vec3(0.5f, 1.7f, 0.5f), 1.85f, -14f, 2.4f, SemanticClass.HUMAN, "迎面行人", 0.9f, RiskLevel.WARN)
            val pedLeft3 = Hazard("p3", Stamp(0, 0), Vec3(-0.9f, 0.9f, -1.5f), Vec3(0.5f, 1.7f, 0.5f), 1.55f, -30f, 2.0f, SemanticClass.HUMAN, "横向穿行行人", 0.9f, RiskLevel.WARN)

            // t = 0 ms: left-heavy crowd enters -> emits a single consolidated right-corridor recommendation (zero WARN beep spam)
            hazards = listOf(pedLeft1, pedLeft2)
            frame(0)
            assertEquals(listOf("人多，靠右"), voices.map { it.text })
            assertTrue(beeps.isEmpty())

            // t = 1200 ms & 2800 ms: new pedestrian IDs swap into rank #1 within the 8.5s quiet window -> zero extra voice chatter!
            hazards = listOf(pedLeft3, pedLeft1, pedLeft2)
            frame(1200)
            hazards = listOf(pedLeft2.copy(distanceM = 1.48f), pedLeft3)
            frame(2800)
            assertEquals(1, voices.size)

            // t = 3400 ms: an oncoming pedestrian breaches CRITICAL collision threshold -> preempts immediately!
            val pedCritical = pedLeft2.copy(id = "p_crit", distanceM = 1.15f, azimuthDeg = 0f, ttcSec = 0.9f, risk = RiskLevel.CRITICAL)
            hazards = listOf(pedCritical, pedLeft3)
            frame(3400)
            assertEquals(2, voices.size)
            assertEquals(FeedbackPriority.CRITICAL, voices.last().priority)
            assertEquals("前1米，来人", voices.last().text)

            // t = 3600 ms & 3800 ms: fast walker closes by 0.24 m every 200 ms -> beeps accelerate & climb pitch,
            // while CRITICAL TTS does NOT cut off its own sentence within the utterance guard!
            hazards = listOf(pedCritical.copy(distanceM = 0.91f), pedLeft3)
            frame(3600)
            hazards = listOf(pedCritical.copy(distanceM = 0.67f), pedLeft3)
            frame(3800)
            assertEquals(2, voices.size)
            assertEquals(3, beeps.size)
            assertEquals(listOf(784, 784, 1046), beeps.map { it.pitchHz })
            assertTrue(beeps.last().doublePulse)
        }
    }

    @Test
    fun approachingObstacleStepsUpFourQuantizedPitchTiersWithHysteresisAndStopsWhenStationary() = runTest {
        with(Session(this)) {
            // Walk smoothly from 2.5 m -> 1.8 m -> 1.1 m -> 0.65 m on bare-hand mode
            hazards = listOf(warn.copy(distanceM = 2.50f, ttcSec = 2.2f))
            frame(0)
            hazards = listOf(warn.copy(distanceM = 1.80f, ttcSec = 1.8f))
            frame(1150)
            hazards = listOf(critical.copy(distanceM = 1.10f, ttcSec = 1.0f))
            frame(1950)
            hazards = listOf(critical.copy(distanceM = 0.65f, ttcSec = 0.6f))
            frame(2400)

            assertEquals(listOf(440, 587, 784, 1046), beeps.map { it.pitchHz })
            assertEquals(listOf(false, false, false, true), beeps.map { it.doublePulse })
            assertTrue(voices.all { it.text.length <= 7 })

            // Slight +0.18 m ToF jitter (0.65 m -> 0.85 m, within 0.92 m retreat hysteresis) keeps 1046 Hz without wobble
            hazards = listOf(critical.copy(distanceM = 0.85f, ttcSec = 0.8f))
            frame(2700)
            assertEquals(1046, beeps.last().pitchHz)

            // Backing past 0.95 m cleanly drops back to Tier 3 (784 Hz)
            hazards = listOf(critical.copy(distanceM = 0.98f, ttcSec = 0.9f))
            frame(3200)
            assertEquals(784, beeps.last().pitchHz)
        }
    }

    @Test
    fun walkingWatchTracksTrafficLightTransitionsWithoutBlinkingAndClearsOnHeadTurn() = runTest {
        with(Session(this)) {
            val reg = FrameRegistration(camera = null)
            val red = VisualSignCategory.TRAFFIC_LIGHT_RED
            val green = VisualSignCategory.TRAFFIC_LIGHT_GREEN

            scan(0, 0xff1000, Pose(Vec3(0f, 0f, 0f)), reg)
            assertEquals(red, state.salient2DDetections.single().category)

            scan(350, 0xff1000, Pose(Vec3(0f, 0f, -0.35f)), reg)
            assertEquals(red, state.salient2DDetections.single().category)

            scan(700, 0x00ff28, Pose(Vec3(0f, 0f, -0.70f)), reg)
            assertEquals(green, state.salient2DDetections.single().category)

            // Transient blank frame while walking forward stays within hold window without signMemory blinking out
            scan(1050, 0, Pose(Vec3(0f, 0f, -1.05f)), reg)
            assertEquals(green, state.salient2DDetections.single().category)

            scan(1400, 0x00ff28, Pose(Vec3(0f, 0f, -1.40f)), reg)
            assertEquals(green, state.salient2DDetections.single().category)
            assertEquals(listOf(red, green).map { it.defaultAnnouncementZh }, voices.map { it.text })

            // Turning 45 degrees clears signMemory immediately
            val turnedPose = Pose(Vec3(0f, 0f, -1.40f), Quat(0f, 0.3827f, 0f, 0.9239f))
            frame(1450, pose = turnedPose, registration = reg)
            assertTrue(state.salient2DDetections.isEmpty())
            scan(1750, 0, turnedPose, reg)
            assertTrue(state.salient2DDetections.isEmpty())
        }
    }
}
