package com.example.picospatialstarter.p2026a1b2.content

import com.blindassist.adapter.ai.RenderedVideoScene
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.Vec3
import com.blindassist.testing.fakes.SimulatedPointingMode

internal enum class PicoInputSourceMode(val labelZh: String) {
    SIMULATED_ROOM("室内"),
    VIDEO_3D_SCENE("实景"),
    PICO_HARDWARE("真机"),
}

internal enum class TesterDrawerTab(val labelZh: String) {
    VISION("检视"),
    AMAP("导航"),
    DEBUG("设置"),
}

internal data class ReplayPreset(
    val scene: RenderedVideoScene,
    val autoPoint: Boolean = false,
)

internal data class LaunchPresetSpec(
    val sourceMode: PicoInputSourceMode,
    val replay: ReplayPreset,
    val userTier: AssistUserTier = AssistUserTier.LOW_VISION,
    val biopticOpen: Boolean = false,
    val biopticZoom: Int? = null,
    val drawerOpen: Boolean = false,
    val initialTab: TesterDrawerTab = TesterDrawerTab.VISION,
    val simPointingMode: SimulatedPointingMode = SimulatedPointingMode.OFF,
    val startSimulatedAmap: Boolean = false,
    val amapDestination: String = "中关村地铁站A口",
    val enableLightBlocks: Boolean = false,
    val initialVoiceCommand: String? = null,
    val demoRangeSpan: Pair<Vec3, Vec3>? = null,
    val dockRevealed: Boolean = false,
    val controllerMenuFocused: Boolean = false,
    val suppressStartupHint: Boolean = false,
)

private val DEMO_CROSSING_SPAN = Vec3(-0.74f, 0.35f, -3.10f) to Vec3(0.72f, 0.35f, -3.10f)

// SpaceOS can expose the headset's device name to an ARM app running on its x86 emulator.
internal fun isPicoEmulator(device: String, hardware: String, model: String, fingerprint: String): Boolean =
    device.startsWith("pico_spaceos_emulator_") ||
        (hardware == "ranchu" && (model == "swan_x86_64" || fingerprint.contains("/pico_spaceos_emulator_")))

/** Viewer tiers share the crossing. Only explicit recognition demos inject pointing input. */
internal fun replayForPreset(preset: String): ReplayPreset = when (preset) {
    "video_signal" -> ReplayPreset(RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL)
    "video_workzone" -> ReplayPreset(RenderedVideoScene.SCENE2_WORKZONE_NO_ENTRY)
    "video_signs_ocr", "detail_4_clinical_bioptic" ->
        ReplayPreset(RenderedVideoScene.SCENE3_INDOOR_SIGNS, autoPoint = true)
    "video_2d_objects" -> ReplayPreset(RenderedVideoScene.SCENE4_REAL_2D_OBJECTS, autoPoint = true)
    "video_distractors" -> ReplayPreset(RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS)
    "video_crowd", "video_crowd_dark" -> ReplayPreset(RenderedVideoScene.SCENE6_DYNAMIC_CROWD)
    "blender_crowd", "blender_crowd_dark", "ultra_light_wings", "detail_2_crowd",
    "detail_2_sighted_crowd", "detail_5_blind_sonar", "detail_5_voice_sonar",
    -> ReplayPreset(RenderedVideoScene.SCENE8_BLENDER_CROWD)
    "detail_4_street_bioptic" -> ReplayPreset(RenderedVideoScene.SCENE8_BLENDER_CROWD, autoPoint = true)
    "solclair_entry" -> ReplayPreset(RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY)
    "detail_3_lowvision_ocr" -> ReplayPreset(RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY, autoPoint = true)
    else -> ReplayPreset(RenderedVideoScene.SCENE7_BLENDER_STREET)
}

internal fun resolveLaunchPreset(preset: String, isEmulator: Boolean): LaunchPresetSpec {
    val replay = replayForPreset(preset)
    if (preset.isEmpty()) {
        return LaunchPresetSpec(
            sourceMode = if (isEmulator) PicoInputSourceMode.VIDEO_3D_SCENE else PicoInputSourceMode.PICO_HARDWARE,
            replay = replay,
            userTier = AssistUserTier.LOW_VISION,
            suppressStartupHint = false,
        )
    }
    val source = when (preset) {
        "sim_room", "ocr_led" -> PicoInputSourceMode.SIMULATED_ROOM
        "sighted_default", "low_vision", "low_vision_dock", "low_vision_menu",
        "dark_isolation", "blind_mode", "ultra_light_wings", "solclair_entry",
        "video_signal", "video_workzone", "video_signs_ocr", "video_2d_objects", "video_distractors",
        "video_crowd", "video_crowd_dark", "blender_crowd", "blender_crowd_dark", "blender_street",
        "detail_1_sighted_street", "detail_2_crowd", "detail_2_sighted_crowd", "detail_3_lowvision_ocr",
        "detail_4_clinical_bioptic", "detail_4_street_bioptic", "detail_4_range_amap", "detail_5_blind_sonar",
        "detail_5_voice_sonar", "tester_amap", "tester_drawer_open", "rangefinder_span",
        -> PicoInputSourceMode.VIDEO_3D_SCENE
        else -> PicoInputSourceMode.PICO_HARDWARE
    }
    val tier = when (preset) {
        "sighted_default", "detail_1_sighted_street", "detail_2_crowd", "detail_2_sighted_crowd",
        "tester_amap", "tester_drawer_open", "detail_4_range_amap", "rangefinder_span",
        -> AssistUserTier.SIGHTED
        "dark_isolation", "video_crowd_dark", "blender_crowd_dark", "ultra_light_wings" ->
            AssistUserTier.SEVERE_DARK
        "blind_mode", "detail_5_blind_sonar", "detail_5_voice_sonar" ->
            AssistUserTier.TOTALLY_BLIND
        else -> AssistUserTier.LOW_VISION
    }
    val bioptic = preset == "detail_4_clinical_bioptic" || preset == "detail_4_street_bioptic"
    val amap = preset == "tester_amap" || preset == "detail_4_range_amap"
    return LaunchPresetSpec(
        sourceMode = source,
        replay = replay,
        userTier = tier,
        biopticOpen = bioptic,
        biopticZoom = if (bioptic) 4 else null,
        drawerOpen = amap || preset == "tester_drawer_open",
        initialTab = if (amap) TesterDrawerTab.AMAP else TesterDrawerTab.VISION,
        simPointingMode = if (preset == "ocr_led") SimulatedPointingMode.POINT_TEXT_OCR else SimulatedPointingMode.OFF,
        startSimulatedAmap = amap,
        enableLightBlocks = preset in setOf("ocr_led", "dark_isolation", "ultra_light_wings"),
        initialVoiceCommand = when (preset) {
            "detail_5_voice_sonar" -> "见晴播报前方路况"
            "detail_4_range_amap" -> "见晴导航去中关村地铁站"
            else -> null
        },
        demoRangeSpan = DEMO_CROSSING_SPAN.takeIf { preset == "rangefinder_span" || preset == "detail_4_range_amap" },
        dockRevealed = preset == "low_vision_dock" || preset == "low_vision_menu",
        controllerMenuFocused = preset == "low_vision_menu",
        suppressStartupHint = preset.startsWith("detail_") || preset.isNotEmpty(),
    )
}
