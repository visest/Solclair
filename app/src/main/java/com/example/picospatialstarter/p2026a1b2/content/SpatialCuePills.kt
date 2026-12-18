package com.example.picospatialstarter.p2026a1b2.content

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.SpatialMath
import com.blindassist.orchestrator.AssistUiState
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlin.math.roundToInt

/** Only transient feedback occupies the reading field. The microphone is never opened by recomposition. */
@Composable
internal fun ActiveAssistCue(
    state: AssistUiState,
    live: Boolean,
    onBoundsChanged: (Rect) -> Unit,
) {
    val profile = state.enhancementConfig.clinicalProfile
    val listening = state.voiceTelemetry.state == VoiceListeningState.PTT_ACTIVE ||
        state.voiceTelemetry.state == VoiceListeningState.COMMAND_WINDOW
    val lost = state.trackingHealth == TrackingHealth.LOST
    val edge = state.elevationMarkers.firstOrNull { it.distanceM in .01f..1.10f }
    val urgent = state.primaryHazard?.risk == RiskLevel.CRITICAL
    val wide = state.primaryHazard?.takeIf { hazard ->
        hazard.risk == RiskLevel.WARN && ImageSpace.isBroadSurface(hazard, state.registration?.viewport)
    }
    val rangeCue = wide?.takeIf { it.distanceM.isFinite() && it.distanceM > 0f }?.let {
        "前方障碍  ${(it.distanceM * 10f).roundToInt() / 10f} m"
    }
    val cue = when {
        lost -> "追踪丢失  暂停感知"
        urgent -> state.primaryHazard?.let { SpatialMath.describeDirectionZh(it.azimuthDeg) + "  " + (it.label ?: it.semantic.displayNameZh) }
        edge != null -> edge.labelZh
        listening -> "正在听"
        state.speechEngineNotice != null -> state.speechEngineNotice
        state.speechRateNotice != null -> state.speechRateNotice
        state.readingWindow != null && state.lastRecognition?.isError == true -> state.activeCue
        rangeCue != null && (state.activeCue == null || state.readingWindow != null) -> rangeCue
        state.readingWindow != null -> null
        state.activeCue != null -> state.activeCue
        state.targetSearchCategory != null -> "正在找${state.targetSearchCategory?.labelZh}"
        live && !state.hasFreshEnvironmentFrame && state.latestCameraFrame == null -> "空间和画面未就绪"
        live && !state.hasFreshEnvironmentFrame -> "空间数据不足"
        live && state.latestCameraFrame == null -> "读字画面不可用"
        live && state.registration?.camera == null -> "文字定位不可用"
        state.voiceTelemetry.state == VoiceListeningState.UNAVAILABLE -> "语音暂不可用"
        state.isInspecting -> "正在辨认"
        else -> null
    }
    if (cue == null) {
        LaunchedEffect(Unit) { onBoundsChanged(Rect.Zero) }
        return
    }
    val ink = when {
        profile.isLightBackdrop -> AccessibleOrnament.ink
        listening -> Color.White
        else -> profile.controlAccent
    }
    Row(
        Modifier
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .glassEffect(spec = profile.readableGlass(), cornerRadius = 26.dp)
            .padding(horizontal = 21.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (listening && !lost && !urgent) {
            VectorDropletGlyph(DockVectorIcon.SPEAKER_WAVE, profile.controlAccent, Modifier.size(28.dp), strong = true)
        } else {
            Box(
                Modifier
                    .size(11.dp)
                    .background(
                        if (urgent || lost || edge != null) SolclairPalette.coralBadgeDot
                        else if (wide != null) SolclairPalette.goldBadgeDot
                        else ink,
                        CircleShape,
                    ),
            )
        }
        val cueStyle = PicoTheme.typography.labelLarge.copy(
            fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 31.sp, fontFeatureSettings = "tnum",
        )
        val keepRange = !lost && !urgent && edge == null && rangeCue != null && cue != rangeCue
        val caption = if (cue.length <= (if (keepRange) 12 else 19)) cue else "已识读"
        Text(text = caption, style = cueStyle, color = ink, maxLines = 1)
        if (keepRange) {
            Box(Modifier.size(7.dp).background(SolclairPalette.goldBadgeDot, CircleShape))
            Text(text = rangeCue, style = cueStyle, color = profile.controlAccent, maxLines = 1)
        }
    }
}

/**
 * Top status pill for Sighted and Totally-Blind tiers:
 * - Sighted (2.6): deduplicates objects that already wear floating spatial badges; shows only rangefinder,
 *   navigation, impairment simulation, or voice state, and collapses to a quiet dot when idle.
 * - Totally Blind (2.9): displays readable direction + object + distance + pitch tier for accompanied testers,
 *   with a concentric beat ring synced strictly to actual [AssistUiState.lastSpatialBeepStampNs] emissions.
 */
@Composable
internal fun MinimalistSpatialCuePill(
    state: AssistUiState,
    biopticOpen: Boolean,
    onVoiceClick: () -> Unit,
    onBoundsChanged: (Rect) -> Unit,
) {
    val typo = PicoTheme.typography
    val isFoamMode = state.userTier == AssistUserTier.LOW_VISION || state.userTier == AssistUserTier.SEVERE_DARK
    val subType = state.enhancementConfig.lowVisionSubType
    val profile = state.enhancementConfig.clinicalProfile
    val spec = if (isFoamMode) profile.readableGlass() else GlassEffectSpec.Regular
    val darkInk = isFoamMode && profile.isLightBackdrop
    val cueHeight = if (isFoamMode) AccessibleOrnament.cueHeight else 32.dp

    val topSign = state.salient2DDetections.firstOrNull { it.category == VisualSignCategory.TRAFFIC_LIGHT_RED }
        ?: state.salient2DDetections.firstOrNull()
    val humanFirst = state.hazards
        .filter { it.semantic == SemanticClass.HUMAN && it.distanceM <= 4.6f }
        .minByOrNull { it.distanceM }
    val primary = state.primaryHazard?.takeIf { it.risk == RiskLevel.CRITICAL } ?: humanFirst ?: state.primaryHazard
    val elev = state.elevationMarkers.firstOrNull()
    val nav = state.navigationTelemetry
    val navActive = nav.state == NavigationConnectionState.AMAP_ROUTING ||
        nav.state == NavigationConnectionState.SIMULATED_ROUTING
    val voice = state.voiceTelemetry
    val voiceListening = voice.state == VoiceListeningState.PTT_ACTIVE ||
        voice.state == VoiceListeningState.COMMAND_WINDOW

    val beatProgress = remember { Animatable(0f) }
    LaunchedEffect(state.lastSpatialBeepStampNs) {
        if (state.userTier == AssistUserTier.TOTALLY_BLIND && state.lastSpatialBeepStampNs > 0L) {
            beatProgress.snapTo(1f)
            beatProgress.animateTo(0f, animationSpec = tween(durationMillis = 280))
        }
    }

    val (dotColor, leftCue, rightCue) = when {
        voiceListening -> Triple(SolclairPalette.coralBadgeDot, "正在聆听指令", null)
        state.trackingHealth == TrackingHealth.LOST -> Triple(SolclairPalette.goldBadgeDot, "追踪丢失", "暂停感知")
        state.userTier == AssistUserTier.SIGHTED -> {
            val rf = state.rangefinder
            val primaryCue = when {
                state.speechEngineNotice != null && primary?.risk != RiskLevel.CRITICAL && elev == null ->
                    state.speechEngineNotice.orEmpty()
                state.speechRateNotice != null && primary?.risk != RiskLevel.CRITICAL && elev == null ->
                    state.speechRateNotice.orEmpty()
                rf.enabled && rf.measuredSpanM != null ->
                    "净宽 ${(rf.measuredSpanM!! * 100f).roundToInt() / 100f} m"
                rf.enabled && rf.slantDistanceM != null ->
                    "中心距 ${(rf.slantDistanceM!! * 10f).roundToInt() / 10f} m"
                navActive ->
                    "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM} m ${nav.maneuver.labelZh}"
                state.visionImpairmentSim != VisionImpairmentSimMode.OFF ->
                    state.visionImpairmentSim.labelZh
                else -> ""
            }
            val secCue = when {
                primaryCue.isEmpty() -> null
                navActive && !primaryCue.contains(nav.maneuver.labelZh) ->
                    "${nav.maneuver.arrowSymbol} ${nav.distanceToManeuverM} m ${nav.maneuver.labelZh}"
                state.visionImpairmentSim != VisionImpairmentSimMode.OFF && primaryCue != state.visionImpairmentSim.labelZh ->
                    state.visionImpairmentSim.labelZh
                else -> null
            }
            Triple(SolclairPalette.mintBadgeDot, primaryCue, secCue)
        }
        state.userTier == AssistUserTier.TOTALLY_BLIND -> {
            val pitchHz = primary?.let {
                FeedbackEvent.SpatialBeep.defaultPitchForDistance(it.distanceM, it.risk)
            } ?: state.lastSpatialBeepPitchHz
            val tierZh = FeedbackEvent.SpatialBeep.pitchTierLabelZh(pitchHz)
            val blindMain = state.speechEngineNotice ?: state.speechRateNotice ?: if (primary != null) {
                val dir = SpatialMath.describeTerseDirectionZh(primary.azimuthDeg)
                val kind = if (primary.semantic == SemanticClass.HUMAN) "行人" else primary.semantic.displayNameZh.take(3)
                val dist = "${(primary.distanceM * 10f).roundToInt() / 10f} m"
                "$dir $kind $dist · $tierZh"
            } else {
                "前方畅通 · 声呐待机"
            }
            val dot = if (primary?.risk == RiskLevel.CRITICAL) SolclairPalette.coralBadgeDot else SolclairPalette.mintBadgeDot
            Triple(dot, blindMain, state.lastAnnouncement.take(10).takeIf { it.isNotBlank() && it != "系统就绪" })
        }
        else -> {
            val mainText = when {
                state.targetSearchCategory != null -> "寻物 · ${state.targetSearchCategory!!.labelZh}"
                primary != null && (primary.risk == RiskLevel.CRITICAL || primary == humanFirst) -> {
                    val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
                    val kind = if (primary.semantic == SemanticClass.HUMAN) "行人" else primary.semantic.displayNameZh
                    "$dir  $kind ${(primary.distanceM * 10f).roundToInt() / 10f} m"
                }
                topSign != null -> shortSightedSignName(topSign.category)
                state.walkableOverlay.isVisible -> "通道 ${(state.walkableOverlay.safeClearanceM * 10f).roundToInt() / 10f} m"
                else -> "感知环境中"
            }
            val secText = when {
                biopticOpen -> "${state.enhancementConfig.biopticZoomFactor}× ${state.enhancementConfig.clinicalProfile.shortTagZh}"
                topSign?.category == VisualSignCategory.TRAFFIC_LIGHT_RED && mainText != "红灯" -> "红灯"
                elev != null -> "高差 ${elev.heightText()}"
                else -> null
            }
            Triple(SolclairPalette.mintBadgeDot, mainText, secText)
        }
    }

    val prlShiftX = if (isFoamMode && subType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) 185.dp else 0.dp
    val interaction = remember { MutableInteractionSource() }

    // Sighted idle state collapses to a compact status dot instead of repeating scene labels.
    if (leftCue.isBlank()) {
        Box(
            modifier = Modifier
                .offset(x = prlShiftX)
                .size(26.dp)
                .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
                .glassEffect(spec = spec, cornerRadius = 13.dp)
                .clip(CircleShape)
                .spatialHoverEffect()
                .clickable(
                    role = Role.Button,
                    onClickLabel = "语音指令",
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    onClick = onVoiceClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        return
    }

    Row(
        modifier = Modifier
            .offset(x = prlShiftX)
            .height(cueHeight)
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .glassEffect(spec = spec, cornerRadius = cueHeight / 2f)
            .clip(CircleShape)
            .spatialHoverEffect()
            .clickable(
                role = Role.Button,
                onClickLabel = "语音指令",
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onVoiceClick,
            )
            .padding(horizontal = if (isFoamMode) 19.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isFoamMode) 11.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.userTier == AssistUserTier.TOTALLY_BLIND) {
            val beat = beatProgress.value
            Box(
                modifier = Modifier.size(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (beat > 0.02f) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        val rMax = size.minDimension * 0.5f
                        drawCircle(
                            color = dotColor.copy(alpha = 0.58f * beat),
                            radius = rMax * (0.45f + 0.55f * (1f - beat)),
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }
                } else {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        drawCircle(
                            color = dotColor.copy(alpha = 0.30f),
                            radius = size.minDimension * 0.42f,
                            style = Stroke(width = 1.1.dp.toPx()),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(if (isFoamMode) 9.dp else 5.5.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = leftCue,
            style = if (isFoamMode) typo.labelLarge.copy(
                fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
            ) else typo.labelLarge.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.SemiBold,
            ).withLiquidGlassShadow(strong = true),
            color = if (darkInk) AccessibleOrnament.ink else Color.White,
            maxLines = 1,
        )
        if (!rightCue.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .width(if (isFoamMode) 1.5.dp else 0.75.dp)
                    .height(if (isFoamMode) 20.dp else 11.dp)
                    .background(if (isFoamMode) profile.controlAccent.copy(alpha = 0.62f) else SolclairPalette.hairline),
            )
            Text(
                text = rightCue,
                style = if (isFoamMode) typo.labelLarge.copy(
                    fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum",
                ) else typo.labelLarge.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum").withLiquidGlassShadow(strong = true),
                color = if (isFoamMode) profile.controlAccent else SolclairPalette.textSecondary,
                maxLines = 1,
            )
        }
    }
}

private fun shortSightedSignName(cat: VisualSignCategory): String = when (cat) {
    VisualSignCategory.TRAFFIC_LIGHT_RED -> "红灯"
    VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "绿灯"
    VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "黄灯"
    VisualSignCategory.ZEBRA_CROSSING -> "斑马线"
    VisualSignCategory.SIGN_EMERGENCY_EXIT -> "安全出口"
    VisualSignCategory.SIGN_ACCESSIBLE -> "无障碍"
    VisualSignCategory.SIGN_NO_ENTRY -> "禁行"
    VisualSignCategory.SIGN_CAUTION_HAZARD -> "注意"
}
