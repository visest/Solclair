package com.example.picospatialstarter.p2026a1b2.content

import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DimmingGlarePreset
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.orchestrator.AssistUiState

internal data class EyesFreeRotorItem(
    val id: String,
    val titleZh: String,
    val valueZh: String,
    val dockFocusIndex: Int? = null,
    val onConfirm: () -> String?,
    val onStepValue: ((Int) -> String?)? = null,
) {
    val spokenLabelZh: String
        get() = "$titleZh，$valueZh"
}

internal fun AssistUserTier.shortOrnamentLabelZh(): String = when (this) {
    AssistUserTier.SIGHTED -> "健全"
    AssistUserTier.LOW_VISION -> "弱视"
    AssistUserTier.SEVERE_DARK -> "压黑"
    AssistUserTier.TOTALLY_BLIND -> "全盲"
}

internal fun wrapMenuFocusIndex(current: Int, delta: Int, count: Int): Int {
    if (count <= 0) return 0
    val base = current.coerceIn(0, count - 1)
    return ((base + delta) % count + count) % count
}

internal fun resolveEffectiveDimPreset(state: AssistUiState): DimmingGlarePreset {
    state.enhancementConfig.dimmingPreset?.let { return it }
    return if (state.userTier == AssistUserTier.SEVERE_DARK) {
        DimmingGlarePreset.EXTREME_95
    } else {
        DimmingGlarePreset.STANDARD_78
    }
}

/**
 * Headset screen brightness policy (`WindowManager.LayoutParams.screenBrightness`):
 * - `LOW_VISION` / `SEVERE_DARK` on dark backdrops: `1.0f` (100% peak brightness by default so cloud contours stand out).
 * - `BLACK_ON_WHITE` light backdrop, `antiGlareSoftDisplay`, or `SIGHTED`: `-1.0f` (`BRIGHTNESS_OVERRIDE_NONE`, system comfort).
 * - `TOTALLY_BLIND`: `0.15f` (power-saving low screen brightness).
 */
internal fun resolveHeadsetScreenBrightness(
    tier: AssistUserTier,
    profile: ClinicalColorProfile,
    antiGlareSoftDisplay: Boolean,
): Float = when (tier) {
    AssistUserTier.LOW_VISION,
    AssistUserTier.SEVERE_DARK,
    -> if (profile.isLightBackdrop || antiGlareSoftDisplay) -1.0f else 1.0f
    AssistUserTier.TOTALLY_BLIND -> 0.15f
    AssistUserTier.SIGHTED -> -1.0f
}

internal fun buildEyesFreeRotorItems(
    state: AssistUiState,
    drawerExpanded: Boolean,
    biopticOpen: Boolean,
    onStepTier: (Int) -> AssistUserTier,
    onCycleSensitivity: () -> ObstacleSensitivityTier,
    onStepSensitivity: (Int) -> ObstacleSensitivityTier,
    onCycleDimming: () -> DimmingGlarePreset,
    onStepDimming: (Int) -> DimmingGlarePreset,
    onStepClinicalColor: (Int) -> ClinicalColorProfile,
    onCycleBioptic: () -> String,
    onStepBioptic: (Int) -> String,
    onAdjustSpeechRate: (Int) -> Unit,
    onSpeakBrief: () -> Unit,
    onToggleAmapQuick: () -> String?,
    onRangeAction: () -> String,
    onCycleImpairmentSim: () -> String,
    onToggleDrawer: () -> String,
    onTriggerVoicePtt: () -> Unit,
): List<EyesFreeRotorItem> {
    val items = ArrayList<EyesFreeRotorItem>(11)
    val isFoamTier = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
    val profile = state.enhancementConfig.clinicalProfile
    val dimPreset = resolveEffectiveDimPreset(state)
    val zoom = state.enhancementConfig.biopticZoomFactor
    val toolCount = if (state.userTier == AssistUserTier.TOTALLY_BLIND) 3 else 4
    val voiceFocusIdx = AssistUserTier.entries.size + toolCount

    // 1. 工作模式
    items += EyesFreeRotorItem(
        id = "rotor_mode",
        titleZh = "工作模式",
        valueZh = state.userTier.labelZh,
        dockFocusIndex = state.userTier.ordinal,
        onConfirm = {
            val next = onStepTier(1)
            if (next == AssistUserTier.TOTALLY_BLIND) null else "已切到${next.labelZh}"
        },
        onStepValue = { delta ->
            val next = onStepTier(delta)
            if (next == AssistUserTier.TOTALLY_BLIND) null else "已切到${next.labelZh}"
        },
    )

    // 2. 避障灵敏度 (1.3m / 2.0m / 2.8m)
    items += EyesFreeRotorItem(
        id = "rotor_sensitivity",
        titleZh = "避障灵敏度",
        valueZh = state.obstacleSensitivity.labelZh,
        dockFocusIndex = null,
        onConfirm = {
            val next = onCycleSensitivity()
            "避障灵敏度，${next.labelZh}"
        },
        onStepValue = { delta ->
            val next = onStepSensitivity(delta)
            "避障灵敏度，${next.labelZh}"
        },
    )

    // 3. 压暗与防眩 (70% / 78% / 88% / 95% / 防眩柔光)
    items += EyesFreeRotorItem(
        id = "rotor_dimming",
        titleZh = "压暗与防眩",
        valueZh = dimPreset.labelZh,
        dockFocusIndex = null,
        onConfirm = {
            val next = onCycleDimming()
            "压暗与防眩，${next.labelZh}"
        },
        onStepValue = { delta ->
            val next = onStepDimming(delta)
            "压暗与防眩，${next.labelZh}"
        },
    )

    // 4. 高对比配色
    items += EyesFreeRotorItem(
        id = "rotor_palette",
        titleZh = "高对比配色",
        valueZh = profile.labelZh,
        dockFocusIndex = if (isFoamTier) 5 else null,
        onConfirm = { onStepClinicalColor(1).labelZh },
        onStepValue = { delta -> onStepClinicalColor(delta).labelZh },
    )

    // 5. 双焦点放大镜
    items += EyesFreeRotorItem(
        id = "rotor_bioptic",
        titleZh = "双焦点放大",
        valueZh = if (biopticOpen) "${zoom}倍" else "已关闭",
        dockFocusIndex = if (isFoamTier) 4 else null,
        onConfirm = onCycleBioptic,
        onStepValue = onStepBioptic,
    )

    // 6. 播报语速 (50% - 200%)
    items += EyesFreeRotorItem(
        id = "rotor_speech_rate",
        titleZh = "播报语速",
        valueZh = "${state.speechRatePercent}%",
        dockFocusIndex = null,
        onConfirm = {
            onAdjustSpeechRate(0)
            null
        },
        onStepValue = { delta ->
            onAdjustSpeechRate(delta)
            null
        },
    )

    // 7. 路况与步行导航
    items += EyesFreeRotorItem(
        id = "rotor_road_nav",
        titleZh = "路况与导航",
        valueZh = if (navActive) "步行导航中" else "播报前方路况",
        dockFocusIndex = when (state.userTier) {
            AssistUserTier.SIGHTED -> 5
            AssistUserTier.TOTALLY_BLIND -> 4
            else -> null
        },
        onConfirm = {
            onSpeakBrief()
            null
        },
        onStepValue = { _ -> onToggleAmapQuick() },
    )

    if (state.userTier == AssistUserTier.SIGHTED) {
        items += EyesFreeRotorItem(
            id = "rotor_range",
            titleZh = "激光测距",
            valueZh = if (state.rangefinder.enabled) "已开启" else "已关闭",
            dockFocusIndex = 4,
            onConfirm = onRangeAction,
            onStepValue = { _ -> onRangeAction() },
        )
        items += EyesFreeRotorItem(
            id = "rotor_sim",
            titleZh = "视障模拟",
            valueZh = if (state.visionImpairmentSim == VisionImpairmentSimMode.OFF) {
                "已关闭"
            } else state.visionImpairmentSim.shortTagZh,
            dockFocusIndex = 6,
            onConfirm = onCycleImpairmentSim,
            onStepValue = { _ -> onCycleImpairmentSim() },
        )
        items += EyesFreeRotorItem(
            id = "rotor_drawer",
            titleZh = "检视面板",
            valueZh = if (drawerExpanded) "已展开" else "已收起",
            dockFocusIndex = 7,
            onConfirm = onToggleDrawer,
            onStepValue = { _ -> onToggleDrawer() },
        )
    }

    // 系统语音
    items += EyesFreeRotorItem(
        id = "rotor_voice",
        titleZh = "系统语音",
        valueZh = "捏合说话",
        dockFocusIndex = voiceFocusIdx,
        onConfirm = {
            onTriggerVoicePtt()
            null
        },
        onStepValue = { _ ->
            onTriggerVoicePtt()
            null
        },
    )
    return items
}
