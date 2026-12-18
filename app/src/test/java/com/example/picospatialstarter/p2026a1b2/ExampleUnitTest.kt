package com.example.picospatialstarter.p2026a1b2

import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DimmingGlarePreset
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.orchestrator.AssistUiState
import com.example.picospatialstarter.p2026a1b2.content.buildEyesFreeRotorItems
import com.example.picospatialstarter.p2026a1b2.content.resolveHeadsetScreenBrightness
import com.example.picospatialstarter.p2026a1b2.content.wrapMenuFocusIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun headsetScreenBrightnessDefaultsToPeakInDarkLowVisionAndRespectsPhotophobiaGuards() {
        // Default Low-Vision and Severe-Dark dark palettes -> 100% peak luminance (1.0f)
        assertEquals(
            1.0f,
            resolveHeadsetScreenBrightness(AssistUserTier.LOW_VISION, ClinicalColorProfile.YELLOW_ON_BLACK, false),
            1e-6f,
        )
        assertEquals(
            1.0f,
            resolveHeadsetScreenBrightness(AssistUserTier.SEVERE_DARK, ClinicalColorProfile.NEON_GREEN_ON_BLACK, false),
            1e-6f,
        )
        // White-on-black light backdrop or anti-glare soft preset -> restore system brightness (-1.0f)
        assertEquals(
            -1.0f,
            resolveHeadsetScreenBrightness(AssistUserTier.LOW_VISION, ClinicalColorProfile.BLACK_ON_WHITE, false),
            1e-6f,
        )
        assertEquals(
            -1.0f,
            resolveHeadsetScreenBrightness(AssistUserTier.SEVERE_DARK, ClinicalColorProfile.YELLOW_ON_BLACK, true),
            1e-6f,
        )
        // Totally blind -> power-save dim (0.15f); Sighted -> system comfort (-1.0f)
        assertEquals(
            0.15f,
            resolveHeadsetScreenBrightness(AssistUserTier.TOTALLY_BLIND, ClinicalColorProfile.YELLOW_ON_BLACK, false),
            1e-6f,
        )
        assertEquals(
            -1.0f,
            resolveHeadsetScreenBrightness(AssistUserTier.SIGHTED, ClinicalColorProfile.YELLOW_ON_BLACK, false),
            1e-6f,
        )
    }

    @Test
    fun eyesFreeRotorExposesCoreTunableCategoriesAndWrapsCleanly() {
        val state = AssistUiState(userTier = AssistUserTier.LOW_VISION)
        val items = buildEyesFreeRotorItems(
            state = state,
            drawerExpanded = false,
            biopticOpen = false,
            onStepTier = { AssistUserTier.SEVERE_DARK },
            onCycleSensitivity = { ObstacleSensitivityTier.OUTDOOR_EARLY },
            onStepSensitivity = { ObstacleSensitivityTier.INDOOR_COMPACT },
            onCycleDimming = { DimmingGlarePreset.DEEP_88 },
            onStepDimming = { DimmingGlarePreset.LIGHT_70 },
            onStepClinicalColor = { ClinicalColorProfile.WHITE_ON_BLACK },
            onCycleBioptic = { "双焦点放大2倍" },
            onStepBioptic = { "双焦点放大4倍" },
            onAdjustSpeechRate = {},
            onSpeakBrief = {},
            onToggleAmapQuick = { "模拟导航已开" },
            onRangeAction = { "测距已开" },
            onCycleImpairmentSim = { "正常裸眼" },
            onToggleDrawer = { "检视已展开" },
            onTriggerVoicePtt = {},
        )
        assertEquals(
            listOf(
                "rotor_mode",
                "rotor_sensitivity",
                "rotor_dimming",
                "rotor_palette",
                "rotor_bioptic",
                "rotor_speech_rate",
                "rotor_road_nav",
                "rotor_voice",
            ),
            items.map { it.id },
        )
        assertEquals(items.lastIndex, wrapMenuFocusIndex(0, -1, items.size))
        assertEquals(0, wrapMenuFocusIndex(items.lastIndex, 1, items.size))
    }
}
