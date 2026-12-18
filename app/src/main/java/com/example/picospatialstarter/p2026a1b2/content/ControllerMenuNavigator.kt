package com.example.picospatialstarter.p2026a1b2.content

import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.orchestrator.AssistUiState

internal data class DockControlDescriptor(
    val id: String,
    val spokenLabelZh: String,
    val confirmationZh: String? = null,
    val onActivate: () -> Unit,
)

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

internal fun buildDockControlDescriptors(
    state: AssistUiState,
    drawerExpanded: Boolean,
    biopticOpen: Boolean,
    videoAutoPoint: Boolean,
    onSelectTier: (AssistUserTier) -> Unit,
    onRangeAction: () -> Unit,
    onToggleAmapQuick: () -> Unit,
    onCycleImpairmentSim: () -> Unit,
    onToggleDrawer: () -> Unit,
    onToggleOrCycleBioptic: () -> Unit,
    onCycleClinicalColor: () -> Unit,
    onCycleSubType: () -> Unit,
    onCycleTargetSearch: () -> Unit,
    onToggleLightWings: () -> Unit,
    onSpeakBrief: () -> Unit,
    onTogglePointingOcr: () -> Unit,
    onTriggerVoicePtt: () -> Unit,
): List<DockControlDescriptor> {
    val items = ArrayList<DockControlDescriptor>(10)
    for (tier in AssistUserTier.entries) {
        val currentSuffix = if (tier == state.userTier) "，当前模式" else ""
        items += DockControlDescriptor(
            id = "mode_${tier.name}",
            spokenLabelZh = "${tier.labelZh}$currentSuffix",
            confirmationZh = if (tier == AssistUserTier.TOTALLY_BLIND) null else "已切到${tier.labelZh}",
            onActivate = { onSelectTier(tier) },
        )
    }

    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
    val profile = state.enhancementConfig.clinicalProfile
    val subType = state.enhancementConfig.lowVisionSubType

    when (state.userTier) {
        AssistUserTier.SIGHTED -> {
            items += DockControlDescriptor(
                id = "tool_range",
                spokenLabelZh = if (state.rangefinder.enabled) "测距，已开启" else "测距，已关闭",
                confirmationZh = if (state.rangefinder.enabled) "已更新测距" else "测距已开",
                onActivate = onRangeAction,
            )
            items += DockControlDescriptor(
                id = "tool_nav",
                spokenLabelZh = if (navActive) "步行导航，进行中" else "步行导航，未开启",
                confirmationZh = if (navActive) "导航已停" else "模拟导航已开",
                onActivate = onToggleAmapQuick,
            )
            items += DockControlDescriptor(
                id = "tool_sim",
                spokenLabelZh = if (state.visionImpairmentSim == VisionImpairmentSimMode.OFF) {
                    "视障模拟，已关闭"
                } else {
                    "视障模拟，${state.visionImpairmentSim.labelZh}"
                },
                confirmationZh = "已切换视障模拟",
                onActivate = onCycleImpairmentSim,
            )
            items += DockControlDescriptor(
                id = "tool_drawer",
                spokenLabelZh = if (drawerExpanded) "检视面板，已展开" else "检视面板，已收起",
                confirmationZh = if (drawerExpanded) "检视已收起" else "检视已展开",
                onActivate = onToggleDrawer,
            )
        }

        AssistUserTier.LOW_VISION,
        AssistUserTier.SEVERE_DARK,
        -> {
            val zoom = state.enhancementConfig.biopticZoomFactor
            items += DockControlDescriptor(
                id = "tool_bioptic",
                spokenLabelZh = if (biopticOpen) "双焦点放大窗，${zoom}倍" else "双焦点放大窗，已关闭",
                confirmationZh = if (!biopticOpen) "放大窗已开" else if (zoom < 6) "已切换放大倍数" else "放大窗已关",
                onActivate = onToggleOrCycleBioptic,
            )
            items += DockControlDescriptor(
                id = "tool_palette",
                spokenLabelZh = "高对比配色，${profile.shortTagZh}",
                confirmationZh = "已切换配色",
                onActivate = onCycleClinicalColor,
            )
            items += DockControlDescriptor(
                id = "tool_subtype",
                spokenLabelZh = "低视力类型，${subType.shortTagZh}",
                confirmationZh = "已切换低视力类型",
                onActivate = onCycleSubType,
            )
            if (state.userTier == AssistUserTier.SEVERE_DARK) {
                val wings = state.enhancementConfig.enableLightPerceptionBlocks
                items += DockControlDescriptor(
                    id = "tool_wings",
                    spokenLabelZh = if (wings) "周边光感提示，已开启" else "周边光感提示，已关闭",
                    confirmationZh = if (wings) "周边光感已关" else "周边光感已开",
                    onActivate = onToggleLightWings,
                )
            } else {
                val search = state.targetSearchCategory
                items += DockControlDescriptor(
                    id = "tool_search",
                    spokenLabelZh = if (search != null) "语义寻物，${search.labelZh}" else "语义寻物，未开启",
                    confirmationZh = "已切换寻物目标",
                    onActivate = onCycleTargetSearch,
                )
            }
        }

        AssistUserTier.TOTALLY_BLIND -> {
            items += DockControlDescriptor(
                id = "tool_brief",
                spokenLabelZh = "播报前方路况",
                confirmationZh = null,
                onActivate = onSpeakBrief,
            )
            items += DockControlDescriptor(
                id = "tool_ocr",
                spokenLabelZh = if (videoAutoPoint) "指向识读，已开启" else "指向识读，已关闭",
                confirmationZh = if (videoAutoPoint) "指向识读已关" else "指向识读已开",
                onActivate = onTogglePointingOcr,
            )
            items += DockControlDescriptor(
                id = "tool_nav_blind",
                spokenLabelZh = if (navActive) "步行导航，进行中" else "步行导航，未开启",
                confirmationZh = null,
                onActivate = onToggleAmapQuick,
            )
        }
    }

    items += DockControlDescriptor(
        id = "voice_ptt",
        spokenLabelZh = "语音指令",
        confirmationZh = null,
        onActivate = onTriggerVoicePtt,
    )
    return items
}
