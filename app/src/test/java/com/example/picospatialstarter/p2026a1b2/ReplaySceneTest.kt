package com.example.picospatialstarter.p2026a1b2

import com.blindassist.adapter.ai.RenderedVideoScene
import com.blindassist.contracts.*
import com.blindassist.feature.obstacle.DefaultObstaclePerceptionEngine
import com.example.picospatialstarter.p2026a1b2.content.buildEyesFreeRotorItems
import com.example.picospatialstarter.p2026a1b2.content.isPicoEmulator
import com.example.picospatialstarter.p2026a1b2.content.replayForPreset
import com.example.picospatialstarter.p2026a1b2.content.resolveLaunchPreset
import com.example.picospatialstarter.p2026a1b2.content.wrapMenuFocusIndex
import com.blindassist.orchestrator.AssistUiState
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class ReplaySceneTest {
    @Test fun allViewerPresetsStartOnTheCrossingWithoutScriptedPointing() {
        for (preset in listOf("", "sighted_default", "low_vision", "dark_isolation", "blind_mode")) {
            val replay = replayForPreset(preset)
            assertEquals(preset, RenderedVideoScene.SCENE7_BLENDER_STREET, replay.scene)
            assertFalse(preset, replay.autoPoint)
        }
        assertEquals(RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY, replayForPreset("solclair_entry").scene)
        assertFalse(replayForPreset("solclair_entry").autoPoint)
        assertTrue(replayForPreset("detail_3_lowvision_ocr").autoPoint)
        assertTrue(replayForPreset("video_signs_ocr").autoPoint)
    }

    @Test fun translatedPicoEmulatorStartsInReplayWithoutMatchingPhysicalHeadsets() {
        assertTrue(isPicoEmulator("swan", "ranchu", "swan_x86_64", "Pico/swan/pico_spaceos_emulator_x86_64:16"))
        assertTrue(isPicoEmulator("pico_spaceos_emulator_x86_64", "ranchu", "", ""))
        assertFalse(isPicoEmulator("swan", "qcom", "swan", "Pico/swan/swan:16"))
        assertFalse(isPicoEmulator("generic", "ranchu", "unrelated", ""))
    }

    @Test fun bothAppsShipTheSameColorAndDepthRecordings() {
        for (scene in listOf(RenderedVideoScene.SCENE7_BLENDER_STREET, RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY)) {
            for (asset in listOf(scene.assetPath, requireNotNull(scene.depthAssetPath))) {
                val pico = File("src/main/assets", asset)
                val pad = File("../iosApp/BlindAssistPad/Resources/TestVideos", pico.name)
                assertTrue(pico.length() > 0)
                assertArrayEquals(asset, pico.readBytes(), pad.readBytes())
            }
        }
    }

    @Test fun crossingKeepsOnePedestrianTrackAcrossAllFortyFiveDepthFrames() {
        val path = requireNotNull(RenderedVideoScene.SCENE7_BLENDER_STREET.depthAssetPath)
        val data = ByteBuffer.wrap(File("src/main/assets", path).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x42445031, data.int)
        val frames = data.int
        assertEquals(45, frames)
        val w = data.int
        val h = data.int
        assertEquals(80, w)
        assertEquals(60, h)
        val engine = DefaultObstaclePerceptionEngine()
        var pedestrianId: String? = null
        repeat(frames) { i ->
            val stamp = Stamp(i.toLong(), 2_000_000_000L + i * 200_000_000L)
            val eye = Vec3(data.float, data.float, data.float)
            val rotation = Quat(data.float, data.float, data.float, data.float)
            val mm = ShortArray(w * h) { data.short }
            val frame = SensorFrame(
                stamp, Pose(Vec3(0f, eye.y, 0f), rotation), velocityHint = Vec3.ZERO,
                depthFrame = DepthFrame(stamp, w, h, .35f, 18.5f, mm, 66f, 51.85f),
            )
            val pedestrians = engine.evaluate(frame).filter { it.semantic == SemanticClass.HUMAN }
            assertEquals("Crossing frame $i", 1, pedestrians.size)
            val person = pedestrians.single()
            if (i == 0) pedestrianId = person.id
            assertEquals(pedestrianId, person.id)
            assertTrue("The signal pole must stay outside the pedestrian box", requireNotNull(person.imageRoi).right < .5f)
        }
        assertFalse(data.hasRemaining())
    }

    @Test fun centralizedPresetsAndMenuFocusDescriptorsMatchAllTiers() {
        val menuPreset = resolveLaunchPreset("low_vision_menu", isEmulator = true)
        assertTrue(menuPreset.dockRevealed)
        assertTrue(menuPreset.controllerMenuFocused)
        assertEquals(AssistUserTier.LOW_VISION, menuPreset.userTier)
        assertNotNull(resolveLaunchPreset("rangefinder_span", isEmulator = true).demoRangeSpan)

        val lowVisionItems = buildEyesFreeRotorItems(
            state = AssistUiState(userTier = AssistUserTier.LOW_VISION),
            drawerExpanded = false,
            biopticOpen = false,
            onStepTier = { AssistUserTier.LOW_VISION },
            onCycleSensitivity = { ObstacleSensitivityTier.STANDARD },
            onStepSensitivity = { ObstacleSensitivityTier.STANDARD },
            onCycleDimming = { DimmingGlarePreset.STANDARD_78 },
            onStepDimming = { DimmingGlarePreset.STANDARD_78 },
            onStepClinicalColor = { ClinicalColorProfile.YELLOW_ON_BLACK },
            onCycleBioptic = { "放大窗已关" },
            onStepBioptic = { "放大窗已关" },
            onAdjustSpeechRate = {},
            onSpeakBrief = {},
            onToggleAmapQuick = { null },
            onRangeAction = { "测距已开" },
            onCycleImpairmentSim = { "正常裸眼" },
            onToggleDrawer = { "检视已展开" },
            onTriggerVoicePtt = {},
        )
        assertEquals(8, lowVisionItems.size)
        assertEquals(7, wrapMenuFocusIndex(0, -1, lowVisionItems.size))
        assertEquals(0, wrapMenuFocusIndex(7, 1, lowVisionItems.size))

        val sightedItems = buildEyesFreeRotorItems(
            state = AssistUiState(userTier = AssistUserTier.SIGHTED),
            drawerExpanded = false,
            biopticOpen = false,
            onStepTier = { AssistUserTier.SIGHTED },
            onCycleSensitivity = { ObstacleSensitivityTier.STANDARD },
            onStepSensitivity = { ObstacleSensitivityTier.STANDARD },
            onCycleDimming = { DimmingGlarePreset.STANDARD_78 },
            onStepDimming = { DimmingGlarePreset.STANDARD_78 },
            onStepClinicalColor = { ClinicalColorProfile.YELLOW_ON_BLACK },
            onCycleBioptic = { "放大窗已关" },
            onStepBioptic = { "放大窗已关" },
            onAdjustSpeechRate = {},
            onSpeakBrief = {},
            onToggleAmapQuick = { null },
            onRangeAction = { "测距已开" },
            onCycleImpairmentSim = { "正常裸眼" },
            onToggleDrawer = { "检视已展开" },
            onTriggerVoicePtt = {},
        )
        assertEquals(11, sightedItems.size)
    }
}
