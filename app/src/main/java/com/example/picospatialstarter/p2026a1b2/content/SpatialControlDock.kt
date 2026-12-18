package com.example.picospatialstarter.p2026a1b2.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.orchestrator.AssistUiState
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlin.math.abs

@Composable
internal fun EyesFreeMenuReadoutBanner(
    state: AssistUiState,
    item: EyesFreeRotorItem,
    itemIndex: Int,
    itemCount: Int,
    onPrevItem: () -> Unit,
    onNextItem: () -> Unit,
    onStepUp: () -> Unit,
    onStepDown: () -> Unit,
    onConfirm: () -> Unit,
) {
    val typo = PicoTheme.typography
    val isHighContrast = state.userTier != AssistUserTier.SIGHTED
    val profile = state.enhancementConfig.clinicalProfile
    val spec = if (isHighContrast) {
        profile.readableGlass().copy(bevelDp = 9.dp, refractionDp = 24.dp)
    } else GlassEffectSpec.Regular.copy(bevelDp = 8.dp, refractionDp = 20.dp)
    val bannerHeight = if (isHighContrast) 56.dp else 42.dp
    val ink = if (isHighContrast && profile.isLightBackdrop) AccessibleOrnament.ink else Color.White
    val accent = when {
        isHighContrast && profile.isLightBackdrop -> AccessibleOrnament.ink
        isHighContrast -> profile.controlAccent
        else -> SolclairPalette.textChampagne
    }

    Row(
        modifier = Modifier
            .height(bannerHeight)
            .glassEffect(spec = spec, cornerRadius = bannerHeight / 2f)
            .border(
                width = if (isHighContrast) 2.2.dp else 1.dp,
                color = accent.copy(alpha = if (isHighContrast) 0.92f else 0.48f),
                shape = CircleShape,
            )
            .padding(horizontal = if (isHighContrast) 16.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isHighContrast) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val prevInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(if (isHighContrast) 36.dp else 28.dp)
                .clip(CircleShape)
                .spatialHoverEffect()
                .clickable(
                    interactionSource = prevInteraction,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = "上一项",
                    onClick = onPrevItem,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "◀",
                style = typo.labelLarge.copy(
                    fontSize = if (isHighContrast) 18.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = accent,
            )
        }

        val centerInteraction = remember { MutableInteractionSource() }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .spatialHoverEffect()
                .clickable(
                    interactionSource = centerInteraction,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = "确认${item.titleZh}",
                    onClick = onConfirm,
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${itemIndex + 1}/$itemCount ${item.titleZh}",
                style = if (isHighContrast) typo.labelLarge.copy(
                    fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
                ) else typo.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
                ).withLiquidGlassShadow(strong = true),
                color = ink,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .width(if (isHighContrast) 1.5.dp else 1.dp)
                    .height(if (isHighContrast) 20.dp else 13.dp)
                    .background(accent.copy(alpha = 0.55f)),
            )
            Text(
                text = item.valueZh,
                style = if (isHighContrast) typo.labelLarge.copy(
                    fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                ) else typo.labelLarge.copy(fontWeight = FontWeight.Bold).withLiquidGlassShadow(strong = true),
                color = accent,
                maxLines = 1,
            )
        }

        if (item.onStepValue != null) {
            val downInteraction = remember { MutableInteractionSource() }
            val upInteraction = remember { MutableInteractionSource() }
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isHighContrast) 34.dp else 26.dp)
                        .clip(CircleShape)
                        .spatialHoverEffect()
                        .clickable(
                            interactionSource = downInteraction,
                            indication = LocalIndication.current,
                            role = Role.Button,
                            onClickLabel = "下调",
                            onClick = onStepDown,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "▼",
                        style = typo.labelMedium.copy(
                            fontSize = if (isHighContrast) 15.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ink.copy(alpha = 0.86f),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(if (isHighContrast) 34.dp else 26.dp)
                        .clip(CircleShape)
                        .spatialHoverEffect()
                        .clickable(
                            interactionSource = upInteraction,
                            indication = LocalIndication.current,
                            role = Role.Button,
                            onClickLabel = "上调",
                            onClick = onStepUp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "▲",
                        style = typo.labelMedium.copy(
                            fontSize = if (isHighContrast) 15.sp else 11.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ink.copy(alpha = 0.86f),
                    )
                }
            }
        }

        val nextInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(if (isHighContrast) 36.dp else 28.dp)
                .clip(CircleShape)
                .spatialHoverEffect()
                .clickable(
                    interactionSource = nextInteraction,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClickLabel = "下一项",
                    onClick = onNextItem,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "▶",
                style = typo.labelLarge.copy(
                    fontSize = if (isHighContrast) 18.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = accent,
            )
        }
    }
}

/**
 * Bottom `GlassEffectContainer` Ornament:
 * - Compact Sighted dock with 2-character tool captions (`测距 · 导航 · 模拟 · 检视`).
 * - Enlarged high-contrast Low-Vision / Severe-Dark dock (`68.dp` height, bold 21.sp labels).
 * - Full PICO bare-hand two-hand pinch & controller B/Y focus ring (`focusedItemIndex`) across all tiers.
 */
@Composable
internal fun VisionOsJewelOrnamentDock(
    state: AssistUiState,
    drawerExpanded: Boolean,
    biopticOpen: Boolean,
    videoAutoPoint: Boolean,
    focusedItemIndex: Int? = null,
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
) {
    val typo = PicoTheme.typography
    val isFoamMode = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val lightDock = LocalOpticalGlassBackdrop.current.lightDock
    val profile = state.enhancementConfig.clinicalProfile
    val barSpec = if (isFoamMode) {
        profile.readableGlass().copy(bevelDp = 10.dp, refractionDp = 26.dp)
    } else GlassEffectSpec.Regular.copy(lightAppearance = lightDock, bevelDp = 8.2.dp, refractionDp = 22.dp)
    val barHeight = if (isFoamMode) AccessibleOrnament.height else 44.dp
    val radius = barHeight / 2f
    val ink = if (profile.isLightBackdrop) AccessibleOrnament.ink else Color.White
    val reversed = if (profile.isLightBackdrop) Color.White else AccessibleOrnament.ink
    val focusRingColor = when {
        isFoamMode && profile.isLightBackdrop -> AccessibleOrnament.ink
        isFoamMode -> profile.controlAccent
        else -> SolclairPalette.mintBadgeDot
    }
    val subType = state.enhancementConfig.lowVisionSubType

    val navActive = state.navigationTelemetry.state == NavigationConnectionState.AMAP_ROUTING ||
        state.navigationTelemetry.state == NavigationConnectionState.SIMULATED_ROUTING
    val pttActive = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW

    val animatedIndex by animateFloatAsState(
        targetValue = state.userTier.ordinal.toFloat(),
        animationSpec = spring(dampingRatio = 0.94f, stiffness = 480f),
        label = "模式位置",
    )
    val slide = if (isFoamMode) state.userTier.ordinal.toFloat() else animatedIndex
    val selection = GlassSelection(
        childId = "dock_modes", index = slide, count = AssistUserTier.entries.size,
        inset = 4.dp, motion = abs(slide - state.userTier.ordinal).coerceIn(0f, 1f),
    )

    val toolCount = if (state.userTier == AssistUserTier.TOTALLY_BLIND) 3 else 4
    val voiceFocusIdx = AssistUserTier.entries.size + toolCount

    GlassEffectContainer(
        mergeSpacing = 6.dp,
        selection = selection,
        spec = barSpec.copy(listening = isFoamMode && pttActive),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (isFoamMode) 12.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .glassContainerItem(id = "dock_modes", cornerRadius = radius)
                    .padding(4.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tier in AssistUserTier.entries) {
                    val isSelected = tier == state.userTier
                    val isFocused = focusedItemIndex == tier.ordinal
                    val tabInteraction = remember(tier) { MutableInteractionSource() }
                    val onPlate = abs(slide - tier.ordinal) < 0.42f
                    Box(
                        modifier = Modifier
                            .size(if (isFoamMode) AccessibleOrnament.modeWidth else 46.dp, barHeight - 8.dp)
                            .clip(CircleShape)
                            .then(
                                if (isFocused) {
                                    Modifier.border(
                                        width = if (isFoamMode) 3.dp else 2.dp,
                                        color = if (isFoamMode && onPlate) reversed else focusRingColor,
                                        shape = CircleShape,
                                    )
                                } else Modifier,
                            )
                            .spatialHoverEffect()
                            .selectable(
                                selected = isSelected,
                                interactionSource = tabInteraction,
                                indication = LocalIndication.current,
                                role = Role.RadioButton,
                                onClick = { onSelectTier(tier) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tier.shortOrnamentLabelZh(),
                            style = if (isFoamMode) typo.labelLarge.copy(
                                fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold,
                            ) else if (onPlate) typo.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            else if (lightDock) typo.labelLarge.copy(fontWeight = FontWeight.Medium)
                            else typo.labelLarge.copy(fontWeight = FontWeight.Medium).withLiquidGlassShadow(),
                            color = when {
                                isFoamMode -> if (onPlate) reversed else ink
                                onPlate -> if (lightDock) Color(0xFF0056B7) else Color(0xFF021D39)
                                lightDock -> SolclairPalette.selectedInk
                                else -> PicoTheme.colorScheme.labelPrimaryLight
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Sibling Island 2: Tool Capsule (with 2-character captions in Sighted mode)
            Row(
                modifier = Modifier
                    .glassContainerItem(id = "dock_tools", cornerRadius = radius)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val baseIdx = AssistUserTier.entries.size
                when (state.userTier) {
                    AssistUserTier.SIGHTED -> {
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.RANGE_RULER,
                            caption = "测距",
                            selected = state.rangefinder.enabled,
                            controllerFocused = focusedItemIndex == baseIdx,
                            onClick = onRangeAction,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.NAV_ARROW,
                            caption = "导航",
                            selected = navActive,
                            controllerFocused = focusedItemIndex == baseIdx + 1,
                            onClick = onToggleAmapQuick,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.SIM_FILTERS,
                            caption = "模拟",
                            selected = state.visionImpairmentSim != VisionImpairmentSimMode.OFF,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            controllerFocused = focusedItemIndex == baseIdx + 2,
                            onClick = onCycleImpairmentSim,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.INSPECT_SIDEBAR,
                            caption = "检视",
                            selected = drawerExpanded,
                            controllerFocused = focusedItemIndex == baseIdx + 3,
                            onClick = onToggleDrawer,
                        )
                    }

                    AssistUserTier.LOW_VISION,
                    AssistUserTier.SEVERE_DARK,
                    -> {
                        IconOnlyGlassToolButton(
                            accessibleProfile = profile,
                            icon = DockVectorIcon.MAGNIFIER,
                            selected = biopticOpen,
                            badgeText = if (biopticOpen) "${state.enhancementConfig.biopticZoomFactor}×" else null,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            controllerFocused = focusedItemIndex == baseIdx,
                            onClick = onToggleOrCycleBioptic,
                        )
                        IconOnlyGlassToolButton(
                            accessibleProfile = profile,
                            icon = DockVectorIcon.PALETTE,
                            selected = profile != ClinicalColorProfile.YELLOW_ON_BLACK,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            controllerFocused = focusedItemIndex == baseIdx + 1,
                            onClick = onCycleClinicalColor,
                        )
                        IconOnlyGlassToolButton(
                            accessibleProfile = profile,
                            icon = DockVectorIcon.SUBTYPE_SCOPE,
                            selected = subType != LowVisionSubType.CONTRAST_GLARE,
                            activeDotColor = SolclairPalette.goldBadgeDot,
                            controllerFocused = focusedItemIndex == baseIdx + 2,
                            onClick = onCycleSubType,
                        )
                        if (state.userTier == AssistUserTier.SEVERE_DARK) {
                            IconOnlyGlassToolButton(
                                accessibleProfile = profile,
                                icon = DockVectorIcon.SIM_FILTERS,
                                label = "周边光感提示",
                                selected = state.enhancementConfig.enableLightPerceptionBlocks,
                                activeDotColor = SolclairPalette.goldBadgeDot,
                                controllerFocused = focusedItemIndex == baseIdx + 3,
                                onClick = onToggleLightWings,
                            )
                        } else {
                            IconOnlyGlassToolButton(
                                accessibleProfile = profile,
                                icon = DockVectorIcon.SEARCH_SPARKLE,
                                selected = state.targetSearchCategory != null,
                                activeDotColor = SolclairPalette.goldBadgeDot,
                                controllerFocused = focusedItemIndex == baseIdx + 3,
                                onClick = onCycleTargetSearch,
                            )
                        }
                    }

                    AssistUserTier.TOTALLY_BLIND -> {
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.SPEAKER_WAVE,
                            selected = true,
                            controllerFocused = focusedItemIndex == baseIdx,
                            onClick = onSpeakBrief,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.MAGNIFIER,
                            label = "指向识读",
                            selected = videoAutoPoint,
                            controllerFocused = focusedItemIndex == baseIdx + 1,
                            onClick = onTogglePointingOcr,
                        )
                        IconOnlyGlassToolButton(
                            icon = DockVectorIcon.NAV_ARROW,
                            selected = navActive,
                            controllerFocused = focusedItemIndex == baseIdx + 2,
                            onClick = onToggleAmapQuick,
                        )
                    }
                }
            }

            val pttInteraction = remember { MutableInteractionSource() }
            val voiceFocused = focusedItemIndex == voiceFocusIdx
            Box(
                modifier = Modifier
                    .size(barHeight)
                    .glassContainerItem(id = "dock_voice_ptt", cornerRadius = radius)
                    .clip(CircleShape)
                    .background(if (pttActive && !isFoamMode) Color(0x72ED335B) else Color.Transparent)
                    .then(
                        if (voiceFocused) {
                            Modifier.border(
                                width = if (isFoamMode) 3.dp else 2.dp,
                                color = if (isFoamMode) reversed else focusRingColor,
                                shape = CircleShape,
                            )
                        } else Modifier,
                    )
                    .semantics {
                        contentDescription = if (pttActive) "正在聆听指令" else "语音指令"
                    }
                    .spatialHoverEffect()
                    .clickable(
                        interactionSource = pttInteraction,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onTriggerVoicePtt,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                VectorDropletGlyph(
                    icon = if (pttActive) DockVectorIcon.SPEAKER_WAVE else DockVectorIcon.VOICE_MIC,
                    tint = when {
                        isFoamMode -> if (pttActive) Color.White else reversed
                        lightDock && !pttActive -> SolclairPalette.selectedInk
                        else -> PicoTheme.colorScheme.labelPrimaryLight
                    },
                    modifier = Modifier.size(if (isFoamMode) 34.dp else 23.dp),
                    strong = isFoamMode || voiceFocused,
                )
            }
        }
    }
}
