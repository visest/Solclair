package com.example.picospatialstarter.p2026a1b2.content

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blindassist.adapter.ai.RenderedVideoScene
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.RecognitionMode
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.orchestrator.AssistUiState
import com.blindassist.testing.fakes.SimulatedPointingMode
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import kotlin.math.roundToInt

@Composable
internal fun LiquidGlassSemanticCalloutCard(
    state: AssistUiState,
    magnifierBitmap: ImageBitmap?,
    slowPulseBrightPhase: Boolean,
) {
    val typo = PicoTheme.typography
    val topSign = state.salient2DDetections.firstOrNull()
    val detailText = when {
        state.lastRecognition != null && !state.lastRecognition!!.isError -> state.lastRecognition!!.summaryText
        topSign != null -> topSign.formatAnnouncementZh()
        else -> state.lastAnnouncement
    }

    val reading = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val profile = state.enhancementConfig.clinicalProfile
    Box(
        modifier = Modifier.fillMaxSize().glassEffect(
            spec = if (reading) profile.readableGlass() else GlassEffectSpec.Regular,
            cornerRadius = 20.dp,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(11.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (state.pointingTarget != null) "指向识读" else "空间识读",
                    style = if (reading) typo.labelLarge.copy(fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                    else typo.labelMedium.copy(fontWeight = FontWeight.Bold).withLiquidGlassShadow(),
                    color = if (reading) profile.controlAccent else SolclairPalette.textChampagne,
                )
                Text(
                    text = detailText,
                    style = if (reading) typo.bodyMedium.copy(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                    else typo.bodySmall.withLiquidGlassShadow(),
                    color = if (reading && profile.isLightBackdrop) AccessibleOrnament.ink else Color.White,
                )
                if (state.enhancementConfig.enableLightPerceptionBlocks) {
                    CompactFiveSectorBar(grid = state.lightPerceptionGrid, brightPhase = slowPulseBrightPhase)
                }
            }

            if (magnifierBitmap != null && state.enhancementConfig.enableMagnifierViewport) {
                Image(
                    bitmap = magnifierBitmap,
                    contentDescription = "局部边缘放大镜",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(96.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
        }
    }
}

@Composable
internal fun PeripheralLightGlowWing(
    grid: LightPerceptionGrid?,
    isLeft: Boolean,
    brightPhase: Boolean,
) {
    val colsToCheck = if (isLeft) listOf(0, 1, 2) else listOf(2, 3, 4)
    var maxRisk = RiskLevel.LOW
    var maxLum = 0f
    var shouldPulse = false
    for (r in 0..2) {
        for (c in colsToCheck) {
            val cell = grid?.cellAt(c, r) ?: continue
            val weight = if (c == 2) 0.65f else 1.0f
            val effLum = cell.luminance * weight
            if (effLum > maxLum) maxLum = effLum
            if (cell.risk.severity > maxRisk.severity) maxRisk = cell.risk
            if (cell.pulseSlow3Hz) shouldPulse = true
        }
    }
    if (maxLum <= 0.02f) {
        Spacer(modifier = Modifier.fillMaxSize())
        return
    }
    val alpha = if (shouldPulse) {
        if (brightPhase) 0.88f else 0.24f
    } else {
        maxLum.coerceIn(0.45f, 0.82f)
    }
    val glowColor = when (maxRisk) {
        RiskLevel.CRITICAL -> SolclairPalette.coralBadgeDot.copy(alpha = alpha)
        else -> SolclairPalette.goldBadgeDot.copy(alpha = alpha)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(glowColor, RoundedCornerShape(56.dp)),
    )
}

@Composable
internal fun CompactFiveSectorBar(
    grid: LightPerceptionGrid?,
    brightPhase: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(12.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (col in 0 until 5) {
            val cell = grid?.cellAt(col, 1)
            val lum = cell?.luminance ?: 0f
            val pulse = cell?.pulseSlow3Hz == true
            val alpha = when {
                lum <= 0.01f -> 0.14f
                pulse -> if (brightPhase) 0.96f else 0.28f
                else -> lum.coerceIn(0.55f, 0.92f)
            }
            val bg = when (cell?.risk) {
                RiskLevel.CRITICAL -> SolclairPalette.coralBadgeDot.copy(alpha = alpha)
                RiskLevel.WARN -> SolclairPalette.goldBadgeDot.copy(alpha = alpha)
                else -> Color(0x28FFFFFF)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(bg, RoundedCornerShape(4.dp)),
            )
        }
    }
}

/**
 * Compact VisionOS Floating Spatial Popover (`272×336 dp` high-transmittance Crystal Liquid Glass).
 */
@Composable
internal fun LiquidGlassInspectorPopover(
    state: AssistUiState,
    activeTab: TesterDrawerTab,
    sourceMode: PicoInputSourceMode,
    activeVideoScene: RenderedVideoScene,
    videoAutoPoint: Boolean,
    showColorAnnotatedPreview: Boolean,
    annotatedCameraBitmap: ImageBitmap?,
    magnifierBitmap: ImageBitmap?,
    cloudConfigured: Boolean,
    simPointingMode: SimulatedPointingMode,
    simApproachActive: Boolean,
    startupVoiceHintEnabled: Boolean,
    onSelectTab: (TesterDrawerTab) -> Unit,
    onTogglePreviewKind: () -> Unit,
    onSelectSourceMode: (PicoInputSourceMode) -> Unit,
    onCycleVideoScene: () -> Unit,
    onToggleVideoAutoPoint: () -> Unit,
    onSimulateVoiceCommand: (String) -> Unit,
    onTriggerVoicePtt: () -> Unit,
    onCycleAcousticProfile: () -> Unit,
    onAdjustSpeechRate: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onToggleStartupVoiceHint: () -> Unit,
    onCycleContrast: () -> Unit,
    onToggleRecognitionMode: () -> Unit,
    onStartDestinationByName: (String) -> Unit,
    onToggleSimAmap: () -> Unit,
    onCycleSimPointing: () -> Unit,
    onToggleSimApproach: () -> Unit,
) {
    val typo = PicoTheme.typography

    LiquidGlassSurface(
        modifier = Modifier.fillMaxSize(),
        cornerRadius = 24.dp,
        tone = LiquidGlassTone.REGULAR,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "空间检视",
                    style = typo.labelLarge.copy(fontWeight = FontWeight.Bold).withLiquidGlassShadow(),
                    color = Color.White,
                )
                val ok = state.trackingHealth == TrackingHealth.TRACKING
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.5.dp)
                            .clip(CircleShape)
                            .background(if (ok) SolclairPalette.mintBadgeDot else SolclairPalette.goldBadgeDot),
                    )
                    Text(
                        text = if (ok) "追踪中" else "受限",
                        style = typo.labelSmall.copy(fontWeight = FontWeight.Medium).withLiquidGlassShadow(),
                        color = SolclairPalette.textSecondary,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color(0x1408101E))
                    .padding(2.5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                for (tab in TesterDrawerTab.entries) {
                    SheetInlineActionChip(
                        label = tab.labelZh,
                        selected = tab == activeTab,
                        quiet = true,
                        textStyle = typo.labelMedium,
                        modifier = Modifier.weight(1f),
                        verticalPadding = 5.dp,
                        horizontalPadding = 4.dp,
                        onClick = { onSelectTab(tab) },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(SolclairPalette.hairline),
            )

            when (activeTab) {
                TesterDrawerTab.VISION -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x22060C16)),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = if (showColorAnnotatedPreview) annotatedCameraBitmap else magnifierBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "空间检出预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = "指向目标预览",
                                style = typo.labelSmall.withLiquidGlassShadow(),
                                color = SolclairPalette.textMuted,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SheetInlineActionChip(
                            label = if (showColorAnnotatedPreview) "Sobel 镜" else "检出图",
                            modifier = Modifier.weight(1f),
                            onClick = onTogglePreviewKind,
                        )
                        SheetInlineActionChip(
                            label = "切换场景",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (sourceMode != PicoInputSourceMode.VIDEO_3D_SCENE) {
                                    onSelectSourceMode(PicoInputSourceMode.VIDEO_3D_SCENE)
                                } else {
                                    onCycleVideoScene()
                                }
                            },
                        )
                    }
                }

                TesterDrawerTab.AMAP -> {
                    val nav = state.navigationTelemetry
                    val active = nav.state == NavigationConnectionState.SIMULATED_ROUTING ||
                        nav.state == NavigationConnectionState.AMAP_ROUTING
                    var destinationDraft by remember(nav.destinationName) {
                        mutableStateOf(nav.destinationName ?: "中关村地铁站A口")
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = if (active) nav.state.labelZh else "步行目的地（支持系统键盘语音输入）",
                            style = typo.labelSmall.withLiquidGlassShadow(),
                            color = SolclairPalette.textSecondary,
                        )
                        TextField(
                            value = destinationDraft,
                            onValueChange = { destinationDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("输入或语音听写目的地") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    val clean = destinationDraft.trim()
                                    if (clean.isNotEmpty()) onStartDestinationByName(clean)
                                },
                            ),
                            colors = TextFieldDefaults.textFieldColors(
                                backgroundColor = Color(0x38101C30),
                                focusedColor = Color(0x54162640),
                                textColor = Color.White,
                                placeholderColor = SolclairPalette.textMuted,
                            ),
                        )
                        if (active) {
                            Text(
                                text = "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM} m ${nav.maneuver.labelZh}  ·  剩余 ${nav.remainingTotalM} m",
                                style = typo.labelLarge.copy(fontWeight = FontWeight.SemiBold).withLiquidGlassShadow(strong = true),
                                color = SolclairPalette.textChampagne,
                            )
                        }
                        val rf = state.rangefinder
                        if (rf.measuredSpanM != null) {
                            val widthCue = when (rf.isSpanPassable) {
                                true -> ""
                                false -> " · 偏窄"
                                null -> ""
                            }
                            Text(
                                text = "两点间距 ${(rf.measuredSpanM!! * 100f).roundToInt() / 100f} m$widthCue",
                                style = typo.labelSmall.withLiquidGlassShadow(),
                                color = if (rf.isSpanPassable == false) SolclairPalette.coralBadgeDot else Color.White,
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SheetInlineActionChip(
                                label = "路线导航",
                                emphasized = !active,
                                modifier = Modifier.weight(1f),
                                verticalPadding = 7.dp,
                                onClick = {
                                    val clean = destinationDraft.trim()
                                    if (clean.isNotEmpty()) onStartDestinationByName(clean)
                                },
                            )
                            SheetInlineActionChip(
                                label = if (active) "结束导航" else "模拟路线",
                                emphasized = active,
                                modifier = Modifier.weight(1f),
                                verticalPadding = 7.dp,
                                onClick = onToggleSimAmap,
                            )
                        }
                    }
                }

                TesterDrawerTab.DEBUG -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = "按下说话",
                                selected = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE,
                                modifier = Modifier.weight(1f),
                                onClick = onTriggerVoicePtt,
                            )
                            SheetInlineActionChip(
                                label = "播报路况",
                                modifier = Modifier.weight(1f),
                                onClick = { onSimulateVoiceCommand("播报路况") },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "播报语速", color = Color.White,
                                style = typo.labelLarge.withLiquidGlassShadow(strong = true),
                            )
                            Text(
                                "${state.speechRatePercent}%", color = Color.White,
                                style = typo.labelLarge.copy(
                                    fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
                                ).withLiquidGlassShadow(strong = true),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = "慢一点", modifier = Modifier.weight(1f), verticalPadding = 8.dp,
                                onClick = { onAdjustSpeechRate(-1) },
                            )
                            SheetInlineActionChip(
                                label = "恢复原速", modifier = Modifier.weight(1.18f), verticalPadding = 8.dp,
                                onClick = { onAdjustSpeechRate(0) },
                            )
                            SheetInlineActionChip(
                                label = "快一点", modifier = Modifier.weight(1f), verticalPadding = 8.dp,
                                onClick = { onAdjustSpeechRate(1) },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (mode in PicoInputSourceMode.entries) {
                                SheetInlineActionChip(
                                    label = mode.labelZh,
                                    selected = mode == sourceMode,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSelectSourceMode(mode) },
                                )
                            }
                        }
                        if (sourceMode == PicoInputSourceMode.VIDEO_3D_SCENE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SheetInlineActionChip(
                                    label = activeVideoScene.name.take(6),
                                    modifier = Modifier.weight(1f),
                                    onClick = onCycleVideoScene,
                                )
                                SheetInlineActionChip(
                                    label = if (videoAutoPoint) "指向:开" else "指向:关",
                                    selected = videoAutoPoint,
                                    modifier = Modifier.weight(1f),
                                    onClick = onToggleVideoAutoPoint,
                                )
                            }
                        } else if (sourceMode == PicoInputSourceMode.SIMULATED_ROOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SheetInlineActionChip(
                                    label = simPointingMode.labelZh,
                                    modifier = Modifier.weight(1f),
                                    onClick = onCycleSimPointing,
                                )
                                SheetInlineActionChip(
                                    label = if (simApproachActive) "停逼近" else "逼近",
                                    selected = simApproachActive,
                                    modifier = Modifier.weight(1f),
                                    onClick = onToggleSimApproach,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = state.acousticProfile.displayNameZh,
                                modifier = Modifier.weight(1f),
                                onClick = onCycleAcousticProfile,
                            )
                            SheetInlineActionChip(
                                label = if (state.voiceMuted) "静音" else "声音开",
                                selected = !state.voiceMuted,
                                modifier = Modifier.weight(1f),
                                onClick = onToggleMute,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SheetInlineActionChip(
                                label = if (startupVoiceHintEnabled) "启动提示:开" else "启动提示:关",
                                selected = startupVoiceHintEnabled,
                                modifier = Modifier.weight(1f),
                                onClick = onToggleStartupVoiceHint,
                            )
                            val tag = if (cloudConfigured) "云端" else "离线"
                            SheetInlineActionChip(
                                label = if (state.recognitionMode == RecognitionMode.OFFLINE_ONLY) "AI:离线" else "AI:$tag",
                                modifier = Modifier.weight(1f),
                                onClick = onToggleRecognitionMode,
                            )
                        }
                        SheetInlineActionChip(
                            label = "配色 · ${state.enhancementConfig.clinicalProfile.shortTagZh}",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = onCycleContrast,
                        )
                    }
                }
            }
        }
    }
}
