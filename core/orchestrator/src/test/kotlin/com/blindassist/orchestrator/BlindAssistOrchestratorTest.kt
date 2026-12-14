package com.blindassist.orchestrator

import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Ray
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.obstacle.DefaultObstaclePerceptionEngine
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.feature.recognition.DefaultRecognitionRouter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BlindAssistOrchestratorTest {

    @Test
    fun coordinatesObstacleEnhancementAndPointingRecognitionEndToEnd() = runTest {
        val renderedCommands = mutableListOf<List<DrawCommand>>()
        val spokenTexts = mutableListOf<String>()
        val beeps = mutableListOf<FeedbackEvent.SpatialBeep>()

        val feedbackOutput = object : FeedbackOutputPort {
            override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) {
                beeps += event
            }

            override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
                spokenTexts += event.text
            }

            override fun stopSpeech() = Unit
        }

        val renderer = object : SceneRenderPort {
            override fun render(commands: List<DrawCommand>) {
                renderedCommands += commands
            }

            override fun clear() = Unit
        }

        val stubBackend = object : RecognitionBackend {
            override val backendId = "stub-v0"
            override val supportedTasks = setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.TEXT_OCR)
            override val requiredPrivacy = PrivacyPolicy.LOCAL_READBACK_ONLY
            override val priority = 10
            override suspend fun recognize(request: InferenceRequest): RecognitionResult {
                val text = if (request.task == RecognitionTask.TEXT_OCR) {
                    "识别文字：鲜牛奶，保质期至2026年12月20日"
                } else {
                    "识别物品：${request.targetLabelHint ?: "未知物品"}"
                }
                return RecognitionResult(request.requestId, request.stamp, request.task, text, 0.95f, backendId)
            }
        }

        val orchestrator = BlindAssistOrchestrator(
            inputNormalizer = DefaultSensorInputNormalizer(),
            obstacleEngine = DefaultObstaclePerceptionEngine(),
            enhancementPlanner = DefaultEnhancementPlanner(),
            pointingEngine = DefaultPointingLocatorEngine(dwellThresholdMs = 400L),
            recognitionRouter = DefaultRecognitionRouter(listOf(stubBackend)),
            feedbackArbiter = DefaultFeedbackArbiter(feedbackOutput),
            sceneRenderer = renderer,
        )

        val milkBox = MeshBoxSummary(
            id = "milk_box",
            center = Vec3(0f, 1.3f, -1.6f),
            size = Vec3(0.3f, 0.35f, 0.2f),
            semantic = SemanticClass.TABLE,
            label = "牛奶包装盒",
            hasReadableText = true,
        )
        val ray = Ray(Vec3(0f, 1.3f, 0f), Vec3(0f, 0f, -1f))

        orchestrator.processFrame(
            this,
            SensorFrame(
                stamp = Stamp(1L, 1_000_000_000L),
                headPose = Pose(Vec3(0f, 1.6f, 0f)),
                meshSnapshot = MeshSnapshot(Stamp(1L, 1_000_000_000L), listOf(milkBox)),
                pointingRay = ray,
            ),
        )
        orchestrator.processFrame(
            this,
            SensorFrame(
                stamp = Stamp(2L, 1_500_000_000L),
                headPose = Pose(Vec3(0f, 1.6f, 0f)),
                meshSnapshot = MeshSnapshot(Stamp(2L, 1_500_000_000L), listOf(milkBox)),
                pointingRay = ray,
                pinchActive = true,
            ),
        )
        advanceUntilIdle()

        assertTrue(renderedCommands.last().isNotEmpty())
        assertEquals(RiskLevel.WARN, orchestrator.uiState.value.primaryHazard?.risk)
        assertNotNull(orchestrator.uiState.value.lastRecognition)
        assertTrue(spokenTexts.any { it.contains("保质期") })
        assertTrue(beeps.isNotEmpty())
    }
}
