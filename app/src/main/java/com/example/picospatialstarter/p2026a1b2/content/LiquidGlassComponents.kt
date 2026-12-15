package com.example.picospatialstarter.p2026a1b2.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ElevationHazardMarker
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.RangefinderReading
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.WalkableGroundOverlay
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Live blurred backdrop context enabling every [LiquidGlassSurface] and [LiquidGlassPillButton]
 * inside the full-bleed spatial viewport to genuinely refract and frost the underlying camera stream
 * (Apple iOS 26 / visionOS Optical Liquid Glass water-droplet aesthetic).
 */
data class OpticalGlassBackdropState(
    val blurredFrame: ImageBitmap? = null,
    val rootWidthPx: Float = 0f,
    val rootHeightPx: Float = 0f,
    val sourceAspect: Float = 4f / 3f,
    val ambientDarkenAlpha: Float = 0f,
)

val LocalOpticalGlassBackdrop = compositionLocalOf { OpticalGlassBackdropState() }

/**
 * Scheme 1 Optical Water-Droplet Liquid Glass & Volumetric Cloud-Foam Palette.
 */
object SolclairPalette {
    // Clear frosted optical water-glass fills (translucent crystal frost over real blurred backdrop)
    val clearFrostTopLeft = Color(0x46FFFFFF)
    val clearFrostMid = Color(0x22EEF5FF)
    val clearFrostBottomRight = Color(0x36E4F0FF)
    val legibilityContrastVeil = Color(0x2A0B1322)

    // Sliding water-droplet active fills
    val dropletGoldTop = Color(0x74FFE7B3)
    val dropletGoldBottom = Color(0x48FFC773)
    val dropletGoldVeil = Color(0x2426190B)

    val dropletMintTop = Color(0x667CF7E0)
    val dropletMintBottom = Color(0x3E38DEC4)
    val dropletMintVeil = Color(0x24092422)

    val dropletCoralTop = Color(0x6EFF99AD)
    val dropletCoralBottom = Color(0x46FF6482)
    val dropletCoralVeil = Color(0x28290C15)

    // Curved top water-meniscus specular highlight & double refractive bevels
    val meniscusBright = Color(0x6EFFFFFF)
    val meniscusSoft = Color(0x1CFFFFFF)

    val rimPearlBright = Color(0xF0FFFFFF)
    val rimWarmFrost = Color(0x78FFF4DE)
    val rimCausticIce = Color(0xCCBCEEFF)
    val innerBevelHighlight = Color(0x44FFFFFF)

    // Safe walkable corridor emerald-aqua carpet & amber elevation markers
    val safeCarpetFar = Color(0x222CE8AC)
    val safeCarpetMid = Color(0x3E36F0B8)
    val safeCarpetNear = Color(0x563CF5C2)
    val safeRailBright = Color(0xBA7EFFD4)
    val safeRailGlow = Color(0x4838F2B8)

    val elevationAmberCore = Color(0xFFFFE28A)
    val elevationAmberBand = Color(0x54FFAE24)
    val elevationAmberChevron = Color(0xFFFFF2C6)

    // High-Luminance Regular Cloud-Foam Geometric Blocks & Corner-Bracket Tokens (Value >= 96%)
    val coralOuterBloom = Color(0x5CFF8FA3)
    val coralMidAura = Color(0xBAFFB8C5)
    val coralFoamBright = Color(0xFFFFF3F6)
    val coralFoamMid = Color(0xFFFFC4D0)
    val coralFoamDeep = Color(0xFFFF96AC)
    val coralPearlRim = Color(0xFFFFF8FA)
    val coralBadgeDot = Color(0xFFFF889E)

    val goldOuterBloom = Color(0x58FFCC66)
    val goldMidAura = Color(0xB8FFE299)
    val goldFoamBright = Color(0xFFFFFCF0)
    val goldFoamMid = Color(0xFFFFE4A3)
    val goldFoamDeep = Color(0xFFFFC86B)
    val goldPearlRim = Color(0xFFFFFEF7)
    val goldBadgeDot = Color(0xFFFFD875)

    val mintOuterBloom = Color(0x545CECE0)
    val mintMidAura = Color(0xB49EFBF2)
    val mintFoamBright = Color(0xFFF3FFFD)
    val mintFoamMid = Color(0xFFB3FCF3)
    val mintFoamDeep = Color(0xFF6AEAE0)
    val mintPearlRim = Color(0xFFF7FFFF)
    val mintBadgeDot = Color(0xFF6CF7E6)

    val textPearl = Color(0xFFFFFFFF)
    val textSoftMist = Color(0xEBEEF4FF)
    val textChampagne = Color(0xFFFFEEBF)
}

enum class LiquidGlassTone {
    NEUTRAL_FROST,
    DAWN_GOLD_ACTIVE,
    SKY_MINT_ACTIVE,
    CORAL_ALERT,
}

/**
 * Scheme 1 Optical Water-Droplet Liquid Glass modifier.
 *
 * 1. Samples & draws the exact UV-aligned sub-rectangle of the live blurred camera backdrop
 *    ([LocalOpticalGlassBackdrop]) with a subtle `3%` convex droplet magnification.
 * 2. Overlays a clear pearlescent crystal frost tint (never opaque dark navy), curved top water
 *    meniscus highlight, and double refractive specular rim bevel.
 */
@Composable
fun Modifier.liquidGlass(
    cornerRadius: Dp = 26.dp,
    tone: LiquidGlassTone = LiquidGlassTone.NEUTRAL_FROST,
    borderWidth: Dp = 1.5.dp,
): Modifier {
    val backdrop = LocalOpticalGlassBackdrop.current
    var boundsInRoot by remember { mutableStateOf(Rect.Zero) }

    return this
        .onGloballyPositioned { coords ->
            boundsInRoot = coords.boundsInRoot()
        }
        .clip(RoundedCornerShape(cornerRadius))
        .drawBehind {
            val rPx = cornerRadius.toPx()
            val strokePx = borderWidth.toPx()
            val cr = CornerRadius(rPx, rPx)

            // 1. Real optical backdrop refraction from the downscaled Gaussian-blurred camera stream
            val blurredBmp = backdrop.blurredFrame
            if (blurredBmp != null &&
                backdrop.rootWidthPx > 2f &&
                backdrop.rootHeightPx > 2f &&
                boundsInRoot.width > 1f &&
                boundsInRoot.height > 1f
            ) {
                drawRefractedBackdrop(
                    blurredBmp = blurredBmp,
                    boundsInRoot = boundsInRoot,
                    rootW = backdrop.rootWidthPx,
                    rootH = backdrop.rootHeightPx,
                    srcAspect = backdrop.sourceAspect,
                )
                if (backdrop.ambientDarkenAlpha > 0.04f) {
                    drawRect(
                        color = Color(0xFF070C16).copy(
                            alpha = (backdrop.ambientDarkenAlpha * 0.54f).coerceAtMost(0.56f),
                        ),
                    )
                }
            } else {
                // Fallback clear glass base when operating over native VST hardware passthrough
                drawRoundRect(
                    color = Color(0x36141E30),
                    cornerRadius = cr,
                )
            }

            // 2. Subtle text-contrast micro-veil + clear optical crystal body sheen
            val veilColor = when (tone) {
                LiquidGlassTone.NEUTRAL_FROST -> SolclairPalette.legibilityContrastVeil
                LiquidGlassTone.DAWN_GOLD_ACTIVE -> SolclairPalette.dropletGoldVeil
                LiquidGlassTone.SKY_MINT_ACTIVE -> SolclairPalette.dropletMintVeil
                LiquidGlassTone.CORAL_ALERT -> SolclairPalette.dropletCoralVeil
            }
            drawRoundRect(color = veilColor, cornerRadius = cr)

            val bodyBrush = when (tone) {
                LiquidGlassTone.NEUTRAL_FROST -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.clearFrostTopLeft,
                        SolclairPalette.clearFrostMid,
                        SolclairPalette.clearFrostBottomRight,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.DAWN_GOLD_ACTIVE -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.dropletGoldTop,
                        SolclairPalette.dropletGoldBottom,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.SKY_MINT_ACTIVE -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.dropletMintTop,
                        SolclairPalette.dropletMintBottom,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.CORAL_ALERT -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.dropletCoralTop,
                        SolclairPalette.dropletCoralBottom,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
            }
            drawRoundRect(brush = bodyBrush, cornerRadius = cr)

            // 3. Curved water-droplet top meniscus highlight
            val meniscusH = (size.height * 0.46f).coerceAtLeast(10f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        SolclairPalette.meniscusBright,
                        SolclairPalette.meniscusSoft,
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = meniscusH,
                ),
                size = Size(size.width, meniscusH),
                cornerRadius = cr,
            )

            // 4. Double water-droplet refractive bevel (outer specular rim + inner caustic cushion)
            val rimBrush = when (tone) {
                LiquidGlassTone.DAWN_GOLD_ACTIVE -> Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF),
                        Color(0xD8FFE29E),
                        Color(0xEEFFF5D6),
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.SKY_MINT_ACTIVE -> Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF),
                        Color(0xCC82F7E2),
                        Color(0xE6C4FFF6),
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.CORAL_ALERT -> Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFFFFFFF),
                        Color(0xD8FF98AC),
                        Color(0xEEFFD2DC),
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.NEUTRAL_FROST -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.rimPearlBright,
                        SolclairPalette.rimWarmFrost,
                        SolclairPalette.rimCausticIce,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
            }

            val half = strokePx * 0.5f
            if (size.width > strokePx * 3f && size.height > strokePx * 3f) {
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = Offset(half, half),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius((rPx - half).coerceAtLeast(1f), (rPx - half).coerceAtLeast(1f)),
                    style = Stroke(width = strokePx),
                )
                val inset = strokePx + 1.4.dp.toPx()
                if (size.width > inset * 2.5f && size.height > inset * 2.5f) {
                    drawRoundRect(
                        color = SolclairPalette.innerBevelHighlight,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - inset * 2f, size.height - inset * 2f),
                        cornerRadius = CornerRadius((rPx - inset).coerceAtLeast(1f), (rPx - inset).coerceAtLeast(1f)),
                        style = Stroke(width = 0.85.dp.toPx()),
                    )
                }
            }
        }
}

private fun DrawScope.drawRefractedBackdrop(
    blurredBmp: ImageBitmap,
    boundsInRoot: Rect,
    rootW: Float,
    rootH: Float,
    srcAspect: Float,
) {
    val dstAspect = (rootW / rootH).coerceIn(1.0f, 2.4f)
    val normL = (boundsInRoot.left / rootW).coerceIn(0f, 0.99f)
    val normT = (boundsInRoot.top / rootH).coerceIn(0f, 0.99f)
    val normR = (boundsInRoot.right / rootW).coerceIn(normL + 0.005f, 1f)
    val normB = (boundsInRoot.bottom / rootH).coerceIn(normT + 0.005f, 1f)

    // Invert CenterCrop transform back to blurred source bitmap UVs, plus subtle 3% convex lens zoom
    val (u0, v0) = unmapCenterCropToSourceUv(normL, normT, srcAspect, dstAspect)
    val (u1, v1) = unmapCenterCropToSourceUv(normR, normB, srcAspect, dstAspect)
    val cu = (u0 + u1) * 0.5f
    val cv = (v0 + v1) * 0.5f
    val zoom = 0.97f
    val zu0 = (cu + (u0 - cu) * zoom).coerceIn(0f, 0.98f)
    val zv0 = (cv + (v0 - cv) * zoom).coerceIn(0f, 0.98f)
    val zu1 = (cu + (u1 - cu) * zoom).coerceIn(zu0 + 0.01f, 1f)
    val zv1 = (cv + (v1 - cv) * zoom).coerceIn(zv0 + 0.01f, 1f)

    val bw = blurredBmp.width
    val bh = blurredBmp.height
    val sx = (zu0 * bw).roundToInt().coerceIn(0, (bw - 2).coerceAtLeast(0))
    val sy = (zv0 * bh).roundToInt().coerceIn(0, (bh - 2).coerceAtLeast(0))
    val sw = ((zu1 - zu0) * bw).roundToInt().coerceIn(1, (bw - sx).coerceAtLeast(1))
    val sh = ((zv1 - zv0) * bh).roundToInt().coerceIn(1, (bh - sy).coerceAtLeast(1))

    drawImage(
        image = blurredBmp,
        srcOffset = IntOffset(sx, sy),
        srcSize = IntSize(sw, sh),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.Medium,
    )
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    tone: LiquidGlassTone = LiquidGlassTone.NEUTRAL_FROST,
    borderWidth: Dp = 1.5.dp,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.liquidGlass(
            cornerRadius = cornerRadius,
            tone = tone,
            borderWidth = borderWidth,
        ),
        contentAlignment = contentAlignment,
        content = content,
    )
}

@Composable
fun LiquidGlassPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    tone: LiquidGlassTone = if (selected) LiquidGlassTone.DAWN_GOLD_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
    leadingDotColor: Color? = null,
    textStyle: TextStyle = PicoTheme.typography.labelMedium,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 8.dp,
    cornerRadius: Dp = 22.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val textColor = when (tone) {
        LiquidGlassTone.DAWN_GOLD_ACTIVE -> Color(0xFFFFFBE8)
        LiquidGlassTone.SKY_MINT_ACTIVE -> Color(0xFFEAFFFC)
        LiquidGlassTone.CORAL_ALERT -> Color(0xFFFFF0F3)
        LiquidGlassTone.NEUTRAL_FROST -> SolclairPalette.textPearl
    }
    Box(
        modifier = modifier
            .liquidGlass(
                cornerRadius = cornerRadius,
                tone = tone,
                borderWidth = if (selected) 1.7.dp else 1.15.dp,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .drawWithCache {
                            onDrawBehind { drawCircle(leadingDotColor) }
                        },
                )
            }
            Text(
                text = label,
                style = textStyle.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                color = textColor,
            )
        }
    }
}

private data class SpatialTargetVisualItem(
    val id: String,
    val regularRoi: Roi,
    val badgeText: String,
    val outerBloom: Color,
    val midAura: Color,
    val foamBright: Color,
    val foamMid: Color,
    val foamDeep: Color,
    val pearlRim: Color,
    val dotColor: Color,
    val badgeTone: LiquidGlassTone,
)

private data class MappedElevationStrip(
    val id: String,
    val left: NormalizedPoint,
    val right: NormalizedPoint,
    val labelZh: String,
)

/**
 * Scheme 1 Full-Viewport Spatial Overlay:
 *
 * 1. **Translucent Safe Walkable Corridor Carpet**: Perspective-projected emerald-aqua floor zone
 *    showing the safe walkable path ahead, narrowing around obstacles and stopping before curbs/red lights.
 * 2. **Elevation Difference / Curb / Step Warning Strip**: Glowing warm amber-gold chevron band
 *    marking vertical step/curb transitions (`↑↓ 路沿高差 15cm`).
 * 3. **User-Tier-Specific Target Highlighting (ZERO distracting center circle!)**:
 *    - `SIGHTED` / `TOTALLY_BLIND`: Clean rounded L-corner bracket selection frames (`直接用框来选取`).
 *    - `LOW_VISION` / `SEVERE_DARK`: Strictly regular rounded-rectangle geometric blocks filled
 *      inside with high-luminance volumetric cloud-mist & foam texture (`形状规则 + 云雾泡沫质感`).
 */
@Composable
fun SolclairSpatialSceneOverlay(
    userTier: AssistUserTier,
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    pointingTarget: PointingTarget?,
    walkableOverlay: WalkableGroundOverlay?,
    elevationMarkers: List<ElevationHazardMarker>,
    rangefinder: RangefinderReading,
    sourceFrameAspect: Float = 4f / 3f,
    breathPhaseRad: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val isFoamBlockMode = userTier == AssistUserTier.LOW_VISION || userTier == AssistUserTier.SEVERE_DARK

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val dstAspect = (widthPx / heightPx).coerceIn(1.0f, 2.4f)

        val targetItems = remember(
            hazards,
            detections,
            pointingTarget,
            dstAspect,
            sourceFrameAspect,
            isFoamBlockMode,
        ) {
            buildTargetVisualItems(
                hazards = hazards,
                detections = detections,
                pointingTarget = pointingTarget,
                srcAspect = sourceFrameAspect,
                dstAspect = dstAspect,
                isFoamBlockMode = isFoamBlockMode,
            )
        }

        val mappedWalkway = remember(walkableOverlay, sourceFrameAspect, dstAspect) {
            walkableOverlay?.takeIf { it.isVisible }?.polygon?.map { pt ->
                val m = mapUvForCenterCrop(pt.u, pt.v, sourceFrameAspect, dstAspect)
                NormalizedPoint(m.u.coerceIn(0.08f, 0.92f), m.v.coerceIn(0.53f, 0.815f))
            }
        }

        val mappedElevations = remember(elevationMarkers, sourceFrameAspect, dstAspect) {
            elevationMarkers.take(2).map { em ->
                val l = mapUvForCenterCrop(em.leftPoint.u, em.leftPoint.v, sourceFrameAspect, dstAspect)
                val r = mapUvForCenterCrop(em.rightPoint.u, em.rightPoint.v, sourceFrameAspect, dstAspect)
                MappedElevationStrip(
                    id = em.id,
                    left = NormalizedPoint(l.u.coerceIn(0.12f, 0.86f), l.v.coerceIn(0.56f, 0.785f)),
                    right = NormalizedPoint(r.u.coerceIn(0.14f, 0.88f), r.v.coerceIn(0.56f, 0.785f)),
                    labelZh = em.labelZh,
                )
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Translucent Safe Walkable Corridor Carpet on the ground plane
            if (mappedWalkway != null && mappedWalkway.size >= 4) {
                drawWalkableSafeCorridor(
                    poly = mappedWalkway,
                    w = w,
                    h = h,
                    boostForDarkenedScene = isFoamBlockMode,
                )
            }

            // 2. Ground Elevation / Curb / Step Warning Strips
            for (strip in mappedElevations) {
                drawElevationWarningStrip(strip = strip, w = w, h = h)
            }

            // 3. Target Highlighting: Regular Cloud-Foam Blocks (Low-Vision) vs Clean Corner-Brackets (Sighted)
            for (item in targetItems) {
                if (isFoamBlockMode) {
                    drawRegularCloudFoamBlock(
                        item = item,
                        w = w,
                        h = h,
                        breathPhaseRad = breathPhaseRad,
                    )
                } else {
                    drawCornerBracketSelectionFrame(
                        item = item,
                        w = w,
                        h = h,
                    )
                }
            }

            // 4. Optional Two-Point Passage Width Ruler Endpoints ONLY when an anchor is actively pinned
            // (NO idle center circle in Sighted mode!)
            val anchorA = rangefinder.anchorA
            if (userTier == AssistUserTier.SIGHTED && rangefinder.enabled && anchorA != null) {
                val ptA = mapUvForCenterCrop(0.38f, 0.62f, sourceFrameAspect, dstAspect)
                val ax = ptA.u * w
                val ay = ptA.v * h
                drawCircle(color = SolclairPalette.mintBadgeDot, radius = 4.5.dp.toPx(), center = Offset(ax, ay))
                if (rangefinder.anchorB != null) {
                    val ptB = mapUvForCenterCrop(0.62f, 0.62f, sourceFrameAspect, dstAspect)
                    val bx = ptB.u * w
                    val by = ptB.v * h
                    drawLine(
                        color = SolclairPalette.mintBadgeDot.copy(alpha = 0.85f),
                        start = Offset(ax, ay),
                        end = Offset(bx, by),
                        strokeWidth = 2.0.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f)),
                    )
                    drawCircle(color = SolclairPalette.mintBadgeDot, radius = 4.5.dp.toPx(), center = Offset(bx, by))
                }
            }
        }

        // 5. Floating Optical Liquid Glass Micro-Tags for Targets
        val occupiedTagRects = ArrayList<Rect>(targetItems.size + mappedElevations.size)
        for (item in targetItems) {
            val badgeWpx = with(density) { 142.dp.toPx() }
            val badgeHpx = with(density) { 25.dp.toPx() }
            val centerX = ((item.regularRoi.left + item.regularRoi.right) * 0.5f) * widthPx
            val rawX = (centerX - badgeWpx * 0.5f).coerceIn(14f, (widthPx - badgeWpx - 14f).coerceAtLeast(14f))
            var rawY = if (item.regularRoi.top * heightPx > badgeHpx + 92f) {
                item.regularRoi.top * heightPx - badgeHpx - 6f
            } else {
                (item.regularRoi.bottom * heightPx + 6f).coerceAtMost(heightPx - badgeHpx - 102f)
            }
            rawY = rawY.coerceIn(88f, (heightPx - badgeHpx - 98f).coerceAtLeast(88f))

            var candidate = Rect(rawX, rawY, rawX + badgeWpx, rawY + badgeHpx)
            if (occupiedTagRects.any { it.overlaps(candidate) }) {
                val shiftedY = (rawY - badgeHpx - 5f).coerceAtLeast(62f)
                candidate = Rect(rawX, shiftedY, rawX + badgeWpx, shiftedY + badgeHpx)
            }
            occupiedTagRects += candidate

            Box(
                modifier = Modifier
                    .offset { IntOffset(candidate.left.roundToInt(), candidate.top.roundToInt()) }
                    .liquidGlass(
                        cornerRadius = 13.dp,
                        tone = item.badgeTone,
                        borderWidth = 1.05.dp,
                    )
                    .padding(horizontal = 9.dp, vertical = 3.5.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .drawWithCache {
                                onDrawBehind { drawCircle(item.dotColor) }
                            },
                    )
                    Text(
                        text = item.badgeText,
                        style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = SolclairPalette.textPearl,
                    )
                }
            }
        }

        // 6. Floating Optical Liquid Glass Badges for Ground Elevation / Curb Warnings
        for (strip in mappedElevations) {
            val badgeWpx = with(density) { 154.dp.toPx() }
            val badgeHpx = with(density) { 24.dp.toPx() }
            val midX = ((strip.left.u + strip.right.u) * 0.5f) * widthPx
            val midY = ((strip.left.v + strip.right.v) * 0.5f) * heightPx
            val bx = (midX - badgeWpx * 0.5f).coerceIn(18f, (widthPx - badgeWpx - 18f).coerceAtLeast(18f))
            val by = (midY - badgeHpx - 10f).coerceIn(72f, (heightPx - badgeHpx - 80f).coerceAtLeast(72f))

            Box(
                modifier = Modifier
                    .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                    .liquidGlass(
                        cornerRadius = 12.dp,
                        tone = LiquidGlassTone.DAWN_GOLD_ACTIVE,
                        borderWidth = 1.1.dp,
                    )
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "↑↓ ${strip.labelZh}",
                    style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFFFFF8E4),
                )
            }
        }
    }
}

private fun DrawScope.drawWalkableSafeCorridor(
    poly: List<NormalizedPoint>,
    w: Float,
    h: Float,
    boostForDarkenedScene: Boolean,
) {
    val path = Path().apply {
        moveTo(poly[0].u * w, poly[0].v * h)
        for (i in 1 until poly.size) {
            lineTo(poly[i].u * w, poly[i].v * h)
        }
        close()
    }
    val topY = (poly.minOf { it.v } * h).coerceAtLeast(0f)
    val botY = (poly.maxOf { it.v } * h).coerceAtLeast(topY + 12f)
    val alphaMul = if (boostForDarkenedScene) 1.24f else 1.0f

    drawPath(
        path = path,
        brush = Brush.verticalGradient(
            colors = listOf(
                SolclairPalette.safeCarpetFar.copy(alpha = (SolclairPalette.safeCarpetFar.alpha * alphaMul).coerceAtMost(0.32f)),
                SolclairPalette.safeCarpetMid.copy(alpha = (SolclairPalette.safeCarpetMid.alpha * alphaMul).coerceAtMost(0.46f)),
                SolclairPalette.safeCarpetNear.copy(alpha = (SolclairPalette.safeCarpetNear.alpha * alphaMul).coerceAtMost(0.58f)),
            ),
            startY = topY,
            endY = botY,
        ),
    )

    // Soft glowing perspective side rails along the left and right walkable corridor edges
    if (poly.size == 6) {
        val leftRail = Path().apply {
            moveTo(poly[0].u * w, poly[0].v * h)
            lineTo(poly[1].u * w, poly[1].v * h)
            lineTo(poly[2].u * w, poly[2].v * h)
        }
        val rightRail = Path().apply {
            moveTo(poly[5].u * w, poly[5].v * h)
            lineTo(poly[4].u * w, poly[4].v * h)
            lineTo(poly[3].u * w, poly[3].v * h)
        }
        for (rail in listOf(leftRail, rightRail)) {
            drawPath(
                path = rail,
                color = SolclairPalette.safeRailGlow,
                style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = rail,
                color = SolclairPalette.safeRailBright,
                style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }

    // Subtle forward flow chevrons on the walkable carpet
    val cx = poly.map { it.u }.average().toFloat() * w
    for (frac in listOf(0.42f, 0.70f)) {
        val cy = topY + (botY - topY) * frac
        val halfSpan = (16f + 18f * frac).dp.toPx()
        val chevH = (6f + 4f * frac).dp.toPx()
        val chevron = Path().apply {
            moveTo(cx - halfSpan, cy + chevH)
            lineTo(cx, cy)
            lineTo(cx + halfSpan, cy + chevH)
        }
        drawPath(
            path = chevron,
            color = SolclairPalette.safeRailBright.copy(alpha = 0.52f),
            style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

private fun DrawScope.drawElevationWarningStrip(
    strip: MappedElevationStrip,
    w: Float,
    h: Float,
) {
    val start = Offset(strip.left.u * w, strip.left.v * h)
    val end = Offset(strip.right.u * w, strip.right.v * h)
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy).coerceAtLeast(1f)

    // Warm amber-gold glowing caution band
    drawLine(
        color = SolclairPalette.elevationAmberBand,
        start = start,
        end = end,
        strokeWidth = 14.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(
        color = SolclairPalette.elevationAmberCore,
        start = start,
        end = end,
        strokeWidth = 2.4.dp.toPx(),
        cap = StrokeCap.Round,
    )

    // Repeating up/down chevron ticks indicating vertical step / curb drop
    val stepPx = 22.dp.toPx()
    val count = (len / stepPx).toInt().coerceIn(3, 18)
    val ux = dx / len
    val uy = dy / len
    val nx = -uy
    val ny = ux
    val tickH = 5.2.dp.toPx()
    val tickW = 5.5.dp.toPx()
    for (i in 1 until count) {
        val t = i.toFloat() / count.toFloat()
        val px = start.x + dx * t
        val py = start.y + dy * t
        val chev = Path().apply {
            moveTo(px - ux * tickW + nx * tickH, py - uy * tickW + ny * tickH)
            lineTo(px - nx * (tickH * 0.5f), py - ny * (tickH * 0.5f))
            lineTo(px + ux * tickW + nx * tickH, py + uy * tickW + ny * tickH)
        }
        drawPath(
            path = chev,
            color = SolclairPalette.elevationAmberChevron,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * Sighted Mode (`健全视界`): Crisp geometric L-corner bracket selection frame (`直接用框来选取`).
 * Zero cloud scallops, zero interior blur/obstruction, keeping the real scene 100% clear.
 */
private fun DrawScope.drawCornerBracketSelectionFrame(
    item: SpatialTargetVisualItem,
    w: Float,
    h: Float,
) {
    val left = (item.regularRoi.left * w).coerceIn(4f, w - 12f)
    val top = (item.regularRoi.top * h).coerceIn(4f, h - 12f)
    val right = (item.regularRoi.right * w).coerceIn(left + 14f, w - 4f)
    val bottom = (item.regularRoi.bottom * h).coerceIn(top + 14f, h - 4f)
    val bw = right - left
    val bh = bottom - top
    val r = (minOf(bw, bh) * 0.16f).coerceIn(6.dp.toPx(), 16.dp.toPx())
    val arm = (minOf(bw, bh) * 0.27f).coerceIn(12.dp.toPx(), 28.dp.toPx())

    // Ultra-subtle frosted selection guide hairline
    drawRoundRect(
        color = item.pearlRim.copy(alpha = 0.045f),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(r, r),
    )
    drawRoundRect(
        color = item.pearlRim.copy(alpha = 0.28f),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 1.0.dp.toPx()),
    )

    val corners = Path().apply {
        // Top-left L bracket
        moveTo(left, top + arm)
        lineTo(left, top + r)
        quadraticTo(left, top, left + r, top)
        lineTo(left + arm, top)
        // Top-right L bracket
        moveTo(right - arm, top)
        lineTo(right - r, top)
        quadraticTo(right, top, right, top + r)
        lineTo(right, top + arm)
        // Bottom-right L bracket
        moveTo(right, bottom - arm)
        lineTo(right, bottom - r)
        quadraticTo(right, bottom, right - r, bottom)
        lineTo(right - arm, bottom)
        // Bottom-left L bracket
        moveTo(left + arm, bottom)
        lineTo(left + r, bottom)
        quadraticTo(left, bottom, left, bottom - r)
        lineTo(left, bottom - arm)
    }

    drawPath(
        path = corners,
        color = item.midAura.copy(alpha = 0.42f),
        style = Stroke(width = 5.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = corners,
        color = item.pearlRim,
        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private data class FoamPuffAnchor(
    val relX: Float,
    val relY: Float,
    val radiusScale: Float,
    val alphaScale: Float,
    val phaseOffset: Float,
)

private val FOAM_PUFF_LATTICE: List<FoamPuffAnchor> = listOf(
    // Perimeter cloud-foam cushion lobes
    FoamPuffAnchor(0.14f, 0.16f, 0.42f, 0.92f, 0.0f),
    FoamPuffAnchor(0.50f, 0.12f, 0.46f, 0.95f, 0.7f),
    FoamPuffAnchor(0.86f, 0.16f, 0.42f, 0.90f, 1.4f),
    FoamPuffAnchor(0.12f, 0.50f, 0.45f, 0.88f, 2.1f),
    FoamPuffAnchor(0.88f, 0.50f, 0.45f, 0.88f, 2.8f),
    FoamPuffAnchor(0.15f, 0.84f, 0.42f, 0.86f, 3.5f),
    FoamPuffAnchor(0.50f, 0.88f, 0.46f, 0.90f, 4.2f),
    FoamPuffAnchor(0.85f, 0.84f, 0.42f, 0.86f, 4.9f),
    // Interior volumetric cloud-mist & dense foam billows
    FoamPuffAnchor(0.32f, 0.30f, 0.50f, 0.96f, 0.4f),
    FoamPuffAnchor(0.68f, 0.32f, 0.48f, 0.92f, 1.8f),
    FoamPuffAnchor(0.50f, 0.48f, 0.56f, 0.84f, 3.1f),
    FoamPuffAnchor(0.30f, 0.68f, 0.48f, 0.90f, 4.6f),
    FoamPuffAnchor(0.70f, 0.68f, 0.50f, 0.92f, 5.4f),
    FoamPuffAnchor(0.50f, 0.26f, 0.38f, 1.00f, 1.1f),
)

/**
 * Low-Vision Foam Mode (`弱视泡沫` & `重度压黑`):
 * Strictly regular rounded-rectangle geometric block (`形状是规则的圆角几何体`) whose interior is
 * filled with high-luminance volumetric cloud-mist & foam puffs (`有云雾泡沫质感`) against a
 * darkened non-essential background.
 */
private fun DrawScope.drawRegularCloudFoamBlock(
    item: SpatialTargetVisualItem,
    w: Float,
    h: Float,
    breathPhaseRad: Float,
) {
    val left = (item.regularRoi.left * w).coerceIn(4f, w - 16f)
    val top = (item.regularRoi.top * h).coerceIn(4f, h - 16f)
    val right = (item.regularRoi.right * w).coerceIn(left + 18f, w - 4f)
    val bottom = (item.regularRoi.bottom * h).coerceIn(top + 18f, h - 4f)
    val bw = right - left
    val bh = bottom - top
    val cornerPx = (minOf(bw, bh) * 0.22f).coerceIn(12.dp.toPx(), 24.dp.toPx())
    val cr = CornerRadius(cornerPx, cornerPx)

    val regularBlockRect = Rect(left, top, right, bottom)
    val regularClipPath = Path().apply {
        addRoundRect(RoundRect(regularBlockRect, cr))
    }

    // 1. Soft outer ambient dawn halo around the regular rounded-rectangle block
    drawRoundRect(
        color = item.outerBloom.copy(alpha = 0.46f),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = cr,
        style = Stroke(width = 10.dp.toPx()),
    )

    // 2. Strictly clipped inside the regular RoundRect: volumetric cloud-mist & foam texture
    clipPath(regularClipPath) {
        // 2. Strictly clipped inside the regular RoundRect: soft borderless volumetric cloud-mist & foam
        //    (multi-layered radial mist billows without hard soap-bubble ring outlines)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    item.foamMid.copy(alpha = 0.42f),
                    item.foamBright.copy(alpha = 0.28f),
                    item.foamDeep.copy(alpha = 0.38f),
                ),
                startY = top,
                endY = bottom,
            ),
            topLeft = Offset(left, top),
            size = Size(bw, bh),
        )

        // Gentle cloud-valley contrast pockets for natural 3D billowing cloud relief
        for ((vx, vy) in listOf(0.35f to 0.48f, 0.67f to 0.54f, 0.50f to 0.76f)) {
            val vr = (minOf(bw, bh) * 0.36f).coerceAtLeast(14.dp.toPx())
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color(0x2A0B1222),
                    1.0f to Color.Transparent,
                    center = Offset(left + bw * vx, top + bh * vy),
                    radius = vr,
                ),
                radius = vr,
                center = Offset(left + bw * vx, top + bh * vy),
            )
        }

        // Soft borderless billowing cloud-mist & dense foam puffs inside the regular block
        val baseSpan = minOf(bw, bh).coerceAtLeast(24f)
        val seed = (item.id.hashCode() and 0x7FF) * 0.013f
        for (puff in FOAM_PUFF_LATTICE) {
            val driftX = cos(breathPhaseRad + puff.phaseOffset + seed) * (bw * 0.022f)
            val driftY = sin(breathPhaseRad + puff.phaseOffset + seed) * (bh * 0.022f)
            val cx = left + bw * puff.relX + driftX
            val cy = top + bh * puff.relY + driftY
            val radius = (baseSpan * (puff.radiusScale * 1.05f)).coerceAtLeast(15.dp.toPx())
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to item.foamBright.copy(alpha = (0.72f * puff.alphaScale).coerceAtMost(0.80f)),
                    0.46f to item.foamMid.copy(alpha = (0.40f * puff.alphaScale).coerceAtMost(0.48f)),
                    0.82f to item.foamDeep.copy(alpha = 0.12f),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(cx, cy),
            )
        }

        // Soft borderless pearlescent cloud-crest highlights (zero hard circle strokes!)
        val crestHighlights = listOf(
            Triple(0.24f, 0.24f, 0.24f),
            Triple(0.52f, 0.22f, 0.28f),
            Triple(0.76f, 0.28f, 0.22f),
            Triple(0.32f, 0.62f, 0.25f),
            Triple(0.68f, 0.58f, 0.26f),
        )
        for ((bx, by, br) in crestHighlights) {
            val bc = Offset(left + bw * bx, top + bh * by)
            val bRad = (baseSpan * br).coerceAtLeast(10.dp.toPx())
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color(0x68FFFFFF),
                    0.50f to Color(0x28FFFFFF),
                    1.0f to Color.Transparent,
                    center = bc,
                    radius = bRad,
                ),
                radius = bRad,
                center = bc,
            )
        }

        // Inner soft foam cushion border glow + top sunlit crown sheen
        drawRoundRect(
            color = item.foamMid.copy(alpha = 0.42f),
            topLeft = Offset(left, top),
            size = Size(bw, bh),
            cornerRadius = cr,
            style = Stroke(width = 12.dp.toPx()),
        )
        val crownH = (bh * 0.30f).coerceAtLeast(10f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0x56FFFFFF),
                    Color.Transparent,
                ),
                startY = top,
                endY = top + crownH,
            ),
            topLeft = Offset(left, top),
            size = Size(bw, crownH),
        )
    }

    // 3. Clean regular rounded-rectangle luminous foam rim bevel
    drawRoundRect(
        color = item.midAura.copy(alpha = 0.72f),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = cr,
        style = Stroke(width = 4.2.dp.toPx()),
    )
    drawRoundRect(
        color = item.pearlRim,
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = cr,
        style = Stroke(width = 2.0.dp.toPx()),
    )
}

private fun buildTargetVisualItems(
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    pointingTarget: PointingTarget?,
    srcAspect: Float,
    dstAspect: Float,
    isFoamBlockMode: Boolean,
): List<SpatialTargetVisualItem> {
    val out = ArrayList<SpatialTargetVisualItem>(8)
    val pad = if (isFoamBlockMode) 0.012f else 0.008f

    // 1. 3D Obstacles & Pedestrians (include visible lateral pedestrians <= 4.2m as well)
    val relevantHazards = hazards
        .filter {
            it.risk == RiskLevel.CRITICAL ||
                it.risk == RiskLevel.WARN ||
                (it.semantic == com.blindassist.contracts.SemanticClass.HUMAN && it.distanceM <= 4.2f)
        }
        .ifEmpty {
            if (isFoamBlockMode) hazards.filter { it.risk == RiskLevel.LOW && it.distanceM <= 3.8f }.take(2)
            else emptyList()
        }
        .take(3)

    for (hz in relevantHazards) {
        val rawRoi = resolveRegularBoundingRoi(hz.contourPolygon, hz.imageRoi) ?: continue
        val mappedRoi = expandRegularRoi(mapRoiForCenterCrop(rawRoi, srcAspect, dstAspect), pad)
        val distStr = "${(hz.distanceM * 10f).roundToInt() / 10f} m"
        val title = hz.label ?: hz.semantic.displayNameZh
        val isCrit = hz.risk == RiskLevel.CRITICAL
        out += SpatialTargetVisualItem(
            id = "hz_${hz.id}",
            regularRoi = mappedRoi,
            badgeText = "$title · $distStr",
            outerBloom = if (isCrit) SolclairPalette.coralOuterBloom else SolclairPalette.goldOuterBloom,
            midAura = if (isCrit) SolclairPalette.coralMidAura else SolclairPalette.goldMidAura,
            foamBright = if (isCrit) SolclairPalette.coralFoamBright else SolclairPalette.goldFoamBright,
            foamMid = if (isCrit) SolclairPalette.coralFoamMid else SolclairPalette.goldFoamMid,
            foamDeep = if (isCrit) SolclairPalette.coralFoamDeep else SolclairPalette.goldFoamDeep,
            pearlRim = if (isCrit) SolclairPalette.coralPearlRim else SolclairPalette.goldPearlRim,
            dotColor = if (isCrit) SolclairPalette.coralBadgeDot else SolclairPalette.goldBadgeDot,
            badgeTone = if (isCrit) LiquidGlassTone.CORAL_ALERT else LiquidGlassTone.DAWN_GOLD_ACTIVE,
        )
    }

    // 2. 2D Traffic Signals & Public Safety Signs (deduplicate if already covered by an overlapping 3D block)
    for (det in detections.take(3)) {
        val mappedRoi = expandRegularRoi(mapRoiForCenterCrop(det.roi, srcAspect, dstAspect), pad + 0.004f)
        val overlapsExisting = out.any { existing ->
            roiOverlapRatio(existing.regularRoi, mappedRoi) > 0.42f
        }
        if (overlapsExisting) continue
        val distSuffix = det.estimatedDistanceM?.takeIf { it.isFinite() && it > 0.3f }?.let {
            " · ${(it * 10f).roundToInt() / 10f} m"
        }.orEmpty()

        when (det.category) {
            VisualSignCategory.TRAFFIC_LIGHT_RED,
            VisualSignCategory.SIGN_NO_ENTRY -> {
                out += SpatialTargetVisualItem(
                    id = "det_${det.category.name}",
                    regularRoi = mappedRoi,
                    badgeText = "${det.category.displayNameZh}$distSuffix",
                    outerBloom = SolclairPalette.coralOuterBloom,
                    midAura = SolclairPalette.coralMidAura,
                    foamBright = SolclairPalette.coralFoamBright,
                    foamMid = SolclairPalette.coralFoamMid,
                    foamDeep = SolclairPalette.coralFoamDeep,
                    pearlRim = SolclairPalette.coralPearlRim,
                    dotColor = SolclairPalette.coralBadgeDot,
                    badgeTone = LiquidGlassTone.CORAL_ALERT,
                )
            }
            VisualSignCategory.TRAFFIC_LIGHT_YELLOW,
            VisualSignCategory.SIGN_CAUTION_HAZARD -> {
                out += SpatialTargetVisualItem(
                    id = "det_${det.category.name}",
                    regularRoi = mappedRoi,
                    badgeText = "${det.category.displayNameZh}$distSuffix",
                    outerBloom = SolclairPalette.goldOuterBloom,
                    midAura = SolclairPalette.goldMidAura,
                    foamBright = SolclairPalette.goldFoamBright,
                    foamMid = SolclairPalette.goldFoamMid,
                    foamDeep = SolclairPalette.goldFoamDeep,
                    pearlRim = SolclairPalette.goldPearlRim,
                    dotColor = SolclairPalette.goldBadgeDot,
                    badgeTone = LiquidGlassTone.DAWN_GOLD_ACTIVE,
                )
            }
            VisualSignCategory.TRAFFIC_LIGHT_GREEN,
            VisualSignCategory.SIGN_EMERGENCY_EXIT,
            VisualSignCategory.SIGN_ACCESSIBLE,
            VisualSignCategory.ZEBRA_CROSSING -> {
                out += SpatialTargetVisualItem(
                    id = "det_${det.category.name}",
                    regularRoi = mappedRoi,
                    badgeText = "${det.category.displayNameZh}$distSuffix",
                    outerBloom = SolclairPalette.mintOuterBloom,
                    midAura = SolclairPalette.mintMidAura,
                    foamBright = SolclairPalette.mintFoamBright,
                    foamMid = SolclairPalette.mintFoamMid,
                    foamDeep = SolclairPalette.mintFoamDeep,
                    pearlRim = SolclairPalette.mintPearlRim,
                    dotColor = SolclairPalette.mintBadgeDot,
                    badgeTone = LiquidGlassTone.SKY_MINT_ACTIVE,
                )
            }
        }
    }

    // 3. Active Finger / Controller Pointing OCR Target (if not overlapping an existing sign tag)
    if (pointingTarget != null) {
        val mappedRoi = expandRegularRoi(mapRoiForCenterCrop(pointingTarget.roi, srcAspect, dstAspect), pad + 0.004f)
        val overlapsSign = detections.any { d ->
            val sr = mapRoiForCenterCrop(d.roi, srcAspect, dstAspect)
            abs((sr.left + sr.right) - (mappedRoi.left + mappedRoi.right)) < 0.16f &&
                abs((sr.top + sr.bottom) - (mappedRoi.top + mappedRoi.bottom)) < 0.16f
        }
        if (!overlapsSign) {
            val hint = pointingTarget.targetLabelHint ?: if (pointingTarget.isLocked) "指向已锁定" else "指向识读中"
            out += SpatialTargetVisualItem(
                id = "pointing_target",
                regularRoi = mappedRoi,
                badgeText = "✦ $hint",
                outerBloom = SolclairPalette.mintOuterBloom,
                midAura = SolclairPalette.mintMidAura,
                foamBright = SolclairPalette.mintFoamBright,
                foamMid = SolclairPalette.mintFoamMid,
                foamDeep = SolclairPalette.mintFoamDeep,
                pearlRim = SolclairPalette.mintPearlRim,
                dotColor = SolclairPalette.mintBadgeDot,
                badgeTone = LiquidGlassTone.SKY_MINT_ACTIVE,
            )
        }
    }

    return out
}

private fun roiOverlapRatio(a: Roi, b: Roi): Float {
    val ix0 = maxOf(a.left, b.left)
    val iy0 = maxOf(a.top, b.top)
    val ix1 = minOf(a.right, b.right)
    val iy1 = minOf(a.bottom, b.bottom)
    if (ix1 <= ix0 || iy1 <= iy0) return 0f
    val inter = (ix1 - ix0) * (iy1 - iy0)
    val minArea = minOf((a.right - a.left) * (a.bottom - a.top), (b.right - b.left) * (b.bottom - b.top)).coerceAtLeast(1e-4f)
    return inter / minArea
}

private fun resolveRegularBoundingRoi(
    contourPolygon: List<NormalizedPoint>,
    fallbackRoi: Roi?,
): Roi? {
    if (contourPolygon.size >= 3) {
        val minU = contourPolygon.minOf { it.u }.coerceIn(0.01f, 0.96f)
        val maxU = contourPolygon.maxOf { it.u }.coerceIn(minU + 0.025f, 0.99f)
        val minV = contourPolygon.minOf { it.v }.coerceIn(0.01f, 0.96f)
        val maxV = contourPolygon.maxOf { it.v }.coerceIn(minV + 0.025f, 0.99f)
        return Roi(minU, minV, maxU, maxV)
    }
    return fallbackRoi
}

private fun expandRegularRoi(roi: Roi, pad: Float): Roi {
    var l = (roi.left - pad).coerceIn(0.055f, 0.89f)
    var r = (roi.right + pad).coerceIn(l + 0.042f, 0.945f)
    // Cap overly wide merged sidewalk clusters so a single block never covers the center safe corridor
    if (r - l > 0.34f) {
        val mid = (l + r) * 0.5f
        l = (mid - 0.17f).coerceAtLeast(0.055f)
        r = (l + 0.34f).coerceAtMost(0.945f)
    }
    val t = (roi.top - pad).coerceIn(0.145f, 0.74f)
    val b = (roi.bottom + pad).coerceIn(t + 0.052f, 0.805f)
    return Roi(l, t, r, b)
}

/**
 * Forward transform matching `ContentScale.Crop` from source frame (`srcAspect`) onto viewport (`dstAspect`).
 */
internal fun mapUvForCenterCrop(
    u: Float,
    v: Float,
    srcAspect: Float,
    dstAspect: Float,
): NormalizedPoint {
    if (srcAspect <= 0f || dstAspect <= 0f) return NormalizedPoint(u, v)
    return if (dstAspect > srcAspect) {
        val visibleSpanV = (srcAspect / dstAspect).coerceIn(0.25f, 1.0f)
        val cropTop = (1f - visibleSpanV) * 0.5f
        val mappedV = ((v - cropTop) / visibleSpanV).coerceIn(0.015f, 0.985f)
        NormalizedPoint(u.coerceIn(0.015f, 0.985f), mappedV)
    } else {
        val visibleSpanU = (dstAspect / srcAspect).coerceIn(0.25f, 1.0f)
        val cropLeft = (1f - visibleSpanU) * 0.5f
        val mappedU = ((u - cropLeft) / visibleSpanU).coerceIn(0.015f, 0.985f)
        NormalizedPoint(mappedU, v.coerceIn(0.015f, 0.985f))
    }
}

/**
 * Inverse transform mapping viewport coordinates `(normX, normY)` back to source bitmap UVs for
 * pixel-aligned Liquid Glass backdrop refraction.
 */
private fun unmapCenterCropToSourceUv(
    normX: Float,
    normY: Float,
    srcAspect: Float,
    dstAspect: Float,
): Pair<Float, Float> {
    if (srcAspect <= 0f || dstAspect <= 0f) return normX.coerceIn(0f, 1f) to normY.coerceIn(0f, 1f)
    return if (dstAspect > srcAspect) {
        val visibleSpanV = (srcAspect / dstAspect).coerceIn(0.25f, 1.0f)
        val cropTop = (1f - visibleSpanV) * 0.5f
        val u = normX.coerceIn(0f, 1f)
        val v = (cropTop + normY * visibleSpanV).coerceIn(0f, 1f)
        u to v
    } else {
        val visibleSpanU = (dstAspect / srcAspect).coerceIn(0.25f, 1.0f)
        val cropLeft = (1f - visibleSpanU) * 0.5f
        val u = (cropLeft + normX * visibleSpanU).coerceIn(0f, 1f)
        val v = normY.coerceIn(0f, 1f)
        u to v
    }
}

private fun mapRoiForCenterCrop(
    roi: Roi,
    srcAspect: Float,
    dstAspect: Float,
): Roi {
    val tl = mapUvForCenterCrop(roi.left, roi.top, srcAspect, dstAspect)
    val br = mapUvForCenterCrop(roi.right, roi.bottom, srcAspect, dstAspect)
    val l = minOf(tl.u, br.u).coerceIn(0f, 1f)
    val r = maxOf(tl.u, br.u).coerceIn(l, 1f)
    val t = minOf(tl.v, br.v).coerceIn(0f, 1f)
    val b = maxOf(tl.v, br.v).coerceIn(t, 1f)
    return Roi(l, t, r, b)
}
