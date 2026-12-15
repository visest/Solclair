package com.example.picospatialstarter.p2026a1b2.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.layout.ContentScale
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
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DepthEdgeSegment
import com.blindassist.contracts.ElevationHazardMarker
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.RangefinderReading
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.WalkableGroundOverlay
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class OpticalGlassBackdropState(
    val blurredFrame: ImageBitmap? = null,
    val rootWidthPx: Float = 0f,
    val rootHeightPx: Float = 0f,
    val sourceAspect: Float = 4f / 3f,
    val ambientDarkenAlpha: Float = 0f,
)

val LocalOpticalGlassBackdrop = compositionLocalOf { OpticalGlassBackdropState() }

fun RgbaColor.toComposeColor(alphaOverride: Float? = null): Color =
    Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), (alphaOverride ?: a).coerceIn(0f, 1f))

/**
 * 见晴 (Solclair) Scheme 1 Optical Liquid Glass & Clinical High-Visibility Palette.
 */
object SolclairPalette {
    // Sighted Mode: Delicate ultra-clear Apple Optical Liquid Glass tokens (matching solclair_scheme1a)
    val clearGlassTopLeft = Color(0x36FFFFFF)
    val clearGlassMid = Color(0x18F2F7FF)
    val clearGlassBottomRight = Color(0x28E6F2FF)
    val clearGlassMicroVeil = Color(0x24101826)

    // Sliding warm-champagne active water droplet (only on the single selected tab!)
    val champagneDropletTop = Color(0x78FFE4AF)
    val champagneDropletBottom = Color(0x52FFC674)
    val champagneDropletVeil = Color(0x20261A0C)

    val mintDropletTop = Color(0x6478F5DC)
    val mintDropletBottom = Color(0x3C36DEC2)

    val coralDropletTop = Color(0x6CFF96AA)
    val coralDropletBottom = Color(0x46FF607E)

    val meniscusTop = Color(0x58FFFFFF)
    val meniscusMid = Color(0x14FFFFFF)
    val rimWhiteBright = Color(0xEBFFFFFF)
    val rimWarmSoft = Color(0x6CFFF4DF)
    val rimIceSoft = Color(0xB8C6F0FF)

    // Full-perspective walkable safe corridor emerald-mint pavement tint
    val safePavementFar = Color(0x2638E8B0)
    val safePavementMid = Color(0x3A38EBBA)
    val safePavementNear = Color(0x4836E5B2)
    val safePavementEdge = Color(0x9874FFD0)

    // Perspective 3D curb chevron hazard ramp
    val curbRampBase = Color(0x9C4E330E)
    val curbChevronGold = Color(0xF0FFC63A)
    val curbRimHighlight = Color(0xCCFFE494)

    // Dense Cotton-Cloud Foam Volume Colors (matching solclair_scheme_1b)
    val foamCoralBright = Color(0xFFFFE5EA)
    val foamCoralMid = Color(0xFFFFA0B0)
    val foamCoralShadow = Color(0xFFD95B72)

    val foamIvoryBright = Color(0xFFFFFDF2)
    val foamIvoryMid = Color(0xFFFFE1A0)
    val foamIvoryShadow = Color(0xFFD6A85C)

    val textPearl = Color(0xFFFFFFFF)
    val textSoftMist = Color(0xE0EDF3FF)
    val textChampagne = Color(0xFFFFECC0)

    val goldBadgeDot = Color(0xFFFFD166)
    val mintBadgeDot = Color(0xFF36E5B2)
    val coralBadgeDot = Color(0xFFFF5268)
    val rimPearlBright = Color(0xD8FFFFFF)
    val coralPearlRim = Color(0xFFFF6E82)
}

enum class LiquidGlassTone {
    NEUTRAL_FROST,
    DAWN_GOLD_ACTIVE,
    SKY_MINT_ACTIVE,
    CORAL_ALERT,
}

enum class DockVectorIcon {
    VOICE_MIC,
    RANGE_RULER,
    NAV_ARROW,
    INSPECT_EYE,
    MAGNIFIER,
    PALETTE,
    SUBTYPE_TARGET,
    SPEAKER,
    SIM_LENS,
}

/**
 * Crisp vector Canvas icon for circular water-droplet buttons (zero emoji).
 */
@Composable
fun VectorDropletGlyph(
    icon: DockVectorIcon,
    tint: Color,
    modifier: Modifier = Modifier.size(16.dp),
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = 1.7.dp.toPx()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (icon) {
            DockVectorIcon.VOICE_MIC -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.34f, h * 0.12f),
                    size = Size(w * 0.32f, h * 0.46f),
                    cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.28f),
                    size = Size(w * 0.60f, h * 0.46f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.50f, h * 0.74f), Offset(w * 0.50f, h * 0.90f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            DockVectorIcon.RANGE_RULER -> {
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.78f)
                    lineTo(w * 0.78f, h * 0.22f)
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.24f, h * 0.76f))
                drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.76f, h * 0.24f))
            }
            DockVectorIcon.NAV_ARROW -> {
                val p = Path().apply {
                    moveTo(w * 0.82f, h * 0.18f)
                    lineTo(w * 0.16f, h * 0.46f)
                    lineTo(w * 0.46f, h * 0.54f)
                    lineTo(w * 0.54f, h * 0.84f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }
            DockVectorIcon.INSPECT_EYE -> {
                val p = Path().apply {
                    moveTo(w * 0.10f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.14f, w * 0.90f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.86f, w * 0.10f, h * 0.50f)
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.50f, h * 0.50f))
            }
            DockVectorIcon.MAGNIFIER -> {
                drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.44f, h * 0.44f), style = stroke)
                drawLine(tint, Offset(w * 0.65f, h * 0.65f), Offset(w * 0.86f, h * 0.86f), strokeWidth = sw * 1.15f, cap = StrokeCap.Round)
            }
            DockVectorIcon.PALETTE -> {
                drawCircle(tint, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                val half = Path().apply {
                    addArc(Rect(w * 0.18f, h * 0.18f, w * 0.82f, h * 0.82f), -90f, 180f)
                    close()
                }
                drawPath(half, tint.copy(alpha = 0.85f))
            }
            DockVectorIcon.SUBTYPE_TARGET -> {
                drawCircle(tint, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.50f, h * 0.50f))
            }
            DockVectorIcon.SPEAKER -> {
                val sp = Path().apply {
                    moveTo(w * 0.16f, h * 0.38f)
                    lineTo(w * 0.34f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.20f)
                    lineTo(w * 0.54f, h * 0.80f)
                    lineTo(w * 0.34f, h * 0.62f)
                    lineTo(w * 0.16f, h * 0.62f)
                    close()
                }
                drawPath(sp, tint, style = stroke)
                drawArc(
                    color = tint,
                    startAngle = -45f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.42f, h * 0.26f),
                    size = Size(w * 0.42f, h * 0.48f),
                    style = stroke,
                )
            }
            DockVectorIcon.SIM_LENS -> {
                drawCircle(tint, radius = w * 0.26f, center = Offset(w * 0.38f, h * 0.50f), style = stroke)
                drawCircle(tint, radius = w * 0.26f, center = Offset(w * 0.62f, h * 0.50f), style = stroke)
            }
        }
    }
}

@Composable
fun Modifier.liquidGlass(
    cornerRadius: Dp = 26.dp,
    tone: LiquidGlassTone = LiquidGlassTone.NEUTRAL_FROST,
    borderWidth: Dp = 1.35.dp,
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
                            alpha = (backdrop.ambientDarkenAlpha * 0.55f).coerceAtMost(0.58f),
                        ),
                    )
                }
            } else {
                drawRoundRect(color = Color(0x32121A2A), cornerRadius = cr)
            }

            val veilColor = when (tone) {
                LiquidGlassTone.NEUTRAL_FROST -> SolclairPalette.clearGlassMicroVeil
                LiquidGlassTone.DAWN_GOLD_ACTIVE -> SolclairPalette.champagneDropletVeil
                LiquidGlassTone.SKY_MINT_ACTIVE -> Color(0x22082220)
                LiquidGlassTone.CORAL_ALERT -> Color(0x26280C14)
            }
            drawRoundRect(color = veilColor, cornerRadius = cr)

            val bodyBrush = when (tone) {
                LiquidGlassTone.NEUTRAL_FROST -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.clearGlassTopLeft,
                        SolclairPalette.clearGlassMid,
                        SolclairPalette.clearGlassBottomRight,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.DAWN_GOLD_ACTIVE -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.champagneDropletTop,
                        SolclairPalette.champagneDropletBottom,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.SKY_MINT_ACTIVE -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.mintDropletTop,
                        SolclairPalette.mintDropletBottom,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.CORAL_ALERT -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.coralDropletTop,
                        SolclairPalette.coralDropletBottom,
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
            }
            drawRoundRect(brush = bodyBrush, cornerRadius = cr)

            val meniscusH = (size.height * 0.44f).coerceAtLeast(9f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        SolclairPalette.meniscusTop,
                        SolclairPalette.meniscusMid,
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = meniscusH,
                ),
                size = Size(size.width, meniscusH),
                cornerRadius = cr,
            )

            val rimBrush = when (tone) {
                LiquidGlassTone.DAWN_GOLD_ACTIVE -> Brush.linearGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xD8FFE3A2), Color(0xEEFFF5DA)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.SKY_MINT_ACTIVE -> Brush.linearGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xCC82F7E2), Color(0xE6C4FFF6)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.CORAL_ALERT -> Brush.linearGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xD8FF98AC), Color(0xEEFFD2DC)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                LiquidGlassTone.NEUTRAL_FROST -> Brush.linearGradient(
                    colors = listOf(
                        SolclairPalette.rimWhiteBright,
                        SolclairPalette.rimWarmSoft,
                        SolclairPalette.rimIceSoft,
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

    val (u0, v0) = unmapCenterCropToSourceUv(normL, normT, srcAspect, dstAspect)
    val (u1, v1) = unmapCenterCropToSourceUv(normR, normB, srcAspect, dstAspect)
    val cu = (u0 + u1) * 0.5f
    val cv = (v0 + v1) * 0.5f
    val zoom = 0.975f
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
    borderWidth: Dp = 1.35.dp,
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
    Box(
        modifier = modifier
            .liquidGlass(
                cornerRadius = cornerRadius,
                tone = tone,
                borderWidth = if (selected) 1.5.dp else 1.1.dp,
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
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(leadingDotColor),
                )
            }
            Text(
                text = label,
                style = textStyle.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                color = SolclairPalette.textPearl,
            )
        }
    }
}

/**
 * Scheme 1A Circular Frosted Glass Droplet Icon Button + 2-Char Caption (`测距`, `导航`, `检视`, `语音`).
 * Restores the exact circular droplet aesthetic of `solclair_scheme1a_liquid_glass_sighted_v3`.
 */
@Composable
fun CircularGlassIconDroplet(
    icon: DockVectorIcon,
    captionZh: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    tone: LiquidGlassTone = if (selected) LiquidGlassTone.SKY_MINT_ACTIVE else LiquidGlassTone.NEUTRAL_FROST,
    highContrastMode: Boolean = false,
    highContrastAccent: Color = Color(0xFFFFFF00),
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            onClick = onClick,
        ),
    ) {
        if (highContrastMode) {
            val bg = if (selected) highContrastAccent else Color(0xE8161C28)
            val fg = if (selected) Color(0xFF0A0A0A) else Color(0xFFFFFFFF)
            val rim = if (selected) Color.White else highContrastAccent.copy(alpha = 0.72f)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(bg)
                    .border(1.6.dp, rim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                VectorDropletGlyph(icon = icon, tint = fg, modifier = Modifier.size(17.dp))
            }
            Text(
                text = captionZh,
                style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (selected) highContrastAccent else Color.White,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .liquidGlass(
                        cornerRadius = 17.dp,
                        tone = tone,
                        borderWidth = if (selected) 1.5.dp else 1.15.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                VectorDropletGlyph(
                    icon = icon,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = captionZh,
                style = PicoTheme.typography.labelSmall,
                color = if (selected) SolclairPalette.textChampagne else SolclairPalette.textSoftMist,
            )
        }
    }
}

/**
 * 8-vertex projected 3D perspective cuboid (`Front Face` at `zNear` + `Back Face` at `zFar = zNear + depthM`).
 */
private data class Projected3DCuboid(
    val fTL: NormalizedPoint,
    val fTR: NormalizedPoint,
    val fBR: NormalizedPoint,
    val fBL: NormalizedPoint,
    val bTL: NormalizedPoint,
    val bTR: NormalizedPoint,
    val bBR: NormalizedPoint,
    val bBL: NormalizedPoint,
    val showRightSideFace: Boolean,
) {
    val minTopV: Float get() = minOf(fTL.v, fTR.v, bTL.v, bTR.v)
    val maxBottomV: Float get() = maxOf(fBL.v, fBR.v, bBL.v, bBR.v)
    val centerU: Float get() = (minOf(fTL.u, bTL.u) + maxOf(fTR.u, bTR.u)) * 0.5f
}

private data class SpatialTargetVisualItem(
    val id: String,
    val regularRoi: Roi,
    val cuboid3D: Projected3DCuboid?,
    val badgeText: String,
    val risk: RiskLevel,
    val isCriticalAlert: Boolean,
    val sightBracketColor: Color,
    val foamBright: Color,
    val foamMid: Color,
    val foamShadow: Color,
    val clinicalPrimary: Color,
    val clinicalSecondaryRim: Color,
)

private data class MappedElevationStrip(
    val id: String,
    val left: NormalizedPoint,
    val right: NormalizedPoint,
    val labelZh: String,
)

/**
 * Unified Spatial Scene Overlay strictly faithful to:
 * - **Scheme 1A (`SIGHTED` / `TOTALLY_BLIND`)**: Pure 4-corner L-brackets (`┌ ┐ / └ ┘`), small borderless
 *   frosted micro-tags, full-perspective emerald walkable carpet flowing from `v = 1.0` under the dock,
 *   and 3D perspective amber diagonal-chevron curb ramp (`路沿高差 15cm`).
 * - **Scheme 1B (`LOW_VISION` / `SEVERE_DARK`)**: Upright regular rounded-rectangle geometric volumes with
 *   dense 64-puff cottony perimeter cloud-foam cushion + misty center window + Clinical Color Profile &
 *   Triple-Redundancy `CRITICAL` double-notched 3 Hz slow pulse + depth-step physical structure edges.
 */
@Composable
fun SolclairSpatialSceneOverlay(
    userTier: AssistUserTier,
    clinicalProfile: ClinicalColorProfile,
    lowVisionSubType: LowVisionSubType,
    targetSearchCategory: TargetSearchCategory?,
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    pointingTarget: PointingTarget?,
    walkableOverlay: WalkableGroundOverlay?,
    elevationMarkers: List<ElevationHazardMarker>,
    depthEdgeSegments: List<DepthEdgeSegment>,
    rangefinder: RangefinderReading,
    rawCameraBitmap: ImageBitmap?,
    slowPulseBrightPhase: Boolean,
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
            clinicalProfile,
            targetSearchCategory,
        ) {
            buildTargetVisualItems(
                hazards = hazards,
                detections = detections,
                pointingTarget = pointingTarget,
                srcAspect = sourceFrameAspect,
                dstAspect = dstAspect,
                isFoamBlockMode = isFoamBlockMode,
                clinicalProfile = clinicalProfile,
                searchFilter = targetSearchCategory,
            )
        }

        val mappedWalkway = remember(walkableOverlay, sourceFrameAspect, dstAspect, targetSearchCategory) {
            if (targetSearchCategory != null && targetSearchCategory != TargetSearchCategory.STAIRS_OR_STEP) {
                null
            } else {
                walkableOverlay?.takeIf { it.isVisible }?.polygon?.mapIndexed { idx, pt ->
                    val m = mapUvForCenterCrop(pt.u, pt.v, sourceFrameAspect, dstAspect)
                    // Bottom vertices (idx 0 and last) anchor cleanly at v = 1.00 so carpet flows beneath dock!
                    val vClamped = if (idx == 0 || idx == walkableOverlay.polygon.lastIndex) {
                        1.0f
                    } else {
                        m.v.coerceIn(0.54f, 0.92f)
                    }
                    NormalizedPoint(m.u.coerceIn(0.10f, 0.90f), vClamped)
                }
            }
        }

        val mappedElevations = remember(elevationMarkers, sourceFrameAspect, dstAspect, targetSearchCategory) {
            val filtered = if (targetSearchCategory != null && !targetSearchCategory.matchesElevationMarker()) {
                emptyList()
            } else {
                elevationMarkers.take(1)
            }
            filtered.map { em ->
                val l = mapUvForCenterCrop(em.leftPoint.u, em.leftPoint.v, sourceFrameAspect, dstAspect)
                val r = mapUvForCenterCrop(em.rightPoint.u, em.rightPoint.v, sourceFrameAspect, dstAspect)
                val bandV = ((l.v + r.v) * 0.5f).coerceIn(0.55f, 0.69f)
                MappedElevationStrip(
                    id = em.id,
                    left = NormalizedPoint(l.u.coerceIn(0.22f, 0.44f), bandV),
                    right = NormalizedPoint(r.u.coerceIn(0.56f, 0.78f), bandV),
                    labelZh = em.labelZh,
                )
            }
        }

        val mappedDepthEdges = remember(depthEdgeSegments, sourceFrameAspect, dstAspect, isFoamBlockMode, targetSearchCategory) {
            if (!isFoamBlockMode || targetSearchCategory != null) {
                emptyList()
            } else {
                depthEdgeSegments.take(24).map { seg ->
                    seg.copy(
                        start = mapUvForCenterCrop(seg.start.u, seg.start.v, sourceFrameAspect, dstAspect),
                        end = mapUvForCenterCrop(seg.end.u, seg.end.v, sourceFrameAspect, dstAspect),
                    )
                }
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Full-Perspective Emerald Walkable Safe Corridor Carpet (flows from v=1.0 beneath the glass dock!)
            if (mappedWalkway != null && mappedWalkway.size >= 4) {
                drawFullPerspectiveWalkableCarpet(
                    poly = mappedWalkway,
                    w = w,
                    h = h,
                    isFoamMode = isFoamBlockMode,
                    lightBackdrop = isFoamBlockMode && clinicalProfile.isLightBackdrop,
                )
            }

            // 2. 3D Perspective Curb Diagonal-Chevron Hazard Ramp (matching solclair_scheme1a & 1b)
            for (strip in mappedElevations) {
                drawPerspectiveCurbChevronRamp(
                    strip = strip,
                    w = w,
                    h = h,
                    isFoamMode = isFoamBlockMode,
                    clinicalProfile = clinicalProfile,
                    pulseBright = slowPulseBrightPhase,
                )
            }

            // 3. World-Anchored 3D Depth-Discontinuity Physical Structure Edges (zero flat-texture noise)
            if (mappedDepthEdges.isNotEmpty()) {
                drawDepthDiscontinuityStructureEdges(
                    edges = mappedDepthEdges,
                    w = w,
                    h = h,
                    profile = clinicalProfile,
                    pulseBright = slowPulseBrightPhase,
                )
            }

            // 4. Target Highlighting: True 3D Volumetric Cloud-Foam Cuboids (Low-Vision) vs 3D Stereoscopic Cuboid Brackets (Sighted)
            for (item in targetItems) {
                if (isFoamBlockMode) {
                    if (item.cuboid3D != null) {
                        drawVolumetric3DCloudFoamCuboid(
                            item = item,
                            cuboid = item.cuboid3D,
                            w = w,
                            h = h,
                            clinicalProfile = clinicalProfile,
                            pulseBright = slowPulseBrightPhase,
                            breathPhaseRad = breathPhaseRad,
                        )
                    } else {
                        drawDensePerimeterCloudFoamBlock(
                            item = item,
                            w = w,
                            h = h,
                            clinicalProfile = clinicalProfile,
                            pulseBright = slowPulseBrightPhase,
                            breathPhaseRad = breathPhaseRad,
                        )
                    }
                } else {
                    if (item.cuboid3D != null) {
                        drawStereoscopic3DCuboidBrackets(
                            item = item,
                            cuboid = item.cuboid3D,
                            w = w,
                            h = h,
                        )
                    } else {
                        drawPureFourCornerBrackets(
                            item = item,
                            w = w,
                            h = h,
                        )
                    }
                }
            }

            // 5. Two-Point Passage Width Endpoints ONLY when width points are pinned (zero center circle!)
            if (userTier == AssistUserTier.SIGHTED && rangefinder.enabled && rangefinder.anchorA != null) {
                val ptA = mapUvForCenterCrop(0.36f, 0.64f, sourceFrameAspect, dstAspect)
                val ax = ptA.u * w
                val ay = ptA.v * h
                drawCircle(color = SolclairPalette.safePavementEdge, radius = 4.dp.toPx(), center = Offset(ax, ay))
                if (rangefinder.anchorB != null) {
                    val ptB = mapUvForCenterCrop(0.64f, 0.64f, sourceFrameAspect, dstAspect)
                    val bx = ptB.u * w
                    val by = ptB.v * h
                    drawLine(
                        color = SolclairPalette.safePavementEdge,
                        start = Offset(ax, ay),
                        end = Offset(bx, by),
                        strokeWidth = 1.8.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 6f)),
                    )
                    drawCircle(color = SolclairPalette.safePavementEdge, radius = 4.dp.toPx(), center = Offset(bx, by))
                }
            }
        }

        // 6. Clean Micro-Tags above Targets (High-Contrast in Low-Vision; Restraint Frosted Pill in Sighted)
        val occupiedTagRects = ArrayList<Rect>(targetItems.size + mappedElevations.size)
        for (item in targetItems) {
            val badgeWpx = with(density) { (if (isFoamBlockMode) 158.dp else 132.dp).toPx() }
            val badgeHpx = with(density) { (if (isFoamBlockMode) 30.dp else 24.dp).toPx() }
            val anchorU = item.cuboid3D?.centerU ?: ((item.regularRoi.left + item.regularRoi.right) * 0.5f)
            val topV = item.cuboid3D?.minTopV ?: item.regularRoi.top
            val botV = item.cuboid3D?.maxBottomV ?: item.regularRoi.bottom
            val centerX = anchorU * widthPx
            val rawX = (centerX - badgeWpx * 0.5f).coerceIn(156f, (widthPx - badgeWpx - 156f).coerceAtLeast(156f))
            var rawY = if (topV * heightPx > badgeHpx + 96f) {
                topV * heightPx - badgeHpx - 10f
            } else {
                (botV * heightPx + 10f).coerceAtMost(heightPx - badgeHpx - 112f)
            }
            rawY = rawY.coerceIn(96f, (heightPx - badgeHpx - 112f).coerceAtLeast(96f))

            var candidate = Rect(rawX, rawY, rawX + badgeWpx, rawY + badgeHpx)
            if (occupiedTagRects.any { it.overlaps(candidate) }) {
                val shiftedY = (rawY - badgeHpx - 6f).coerceAtLeast(88f)
                candidate = Rect(rawX, shiftedY, rawX + badgeWpx, shiftedY + badgeHpx)
            }
            occupiedTagRects += candidate

            if (isFoamBlockMode) {
                val tagBg = if (clinicalProfile.isLightBackdrop) Color(0xF0FFFFFF) else Color(0xEA0B0F18)
                val tagBorder = if (item.isCriticalAlert) item.clinicalPrimary else item.clinicalPrimary.copy(alpha = 0.85f)
                val tagFg = if (clinicalProfile.isLightBackdrop) Color(0xFF080808) else item.clinicalPrimary
                Box(
                    modifier = Modifier
                        .offset { IntOffset(candidate.left.roundToInt(), candidate.top.roundToInt()) }
                        .clip(RoundedCornerShape(15.dp))
                        .background(tagBg)
                        .border(1.5.dp, tagBorder, RoundedCornerShape(15.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = item.badgeText,
                        style = PicoTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = tagFg,
                    )
                }
            } else {
                // Sighted Mode: Restrained borderless-feel translucent frosted micro-pill (1:1 to solclair_scheme1a)
                Box(
                    modifier = Modifier
                        .offset { IntOffset(candidate.left.roundToInt(), candidate.top.roundToInt()) }
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x6E18202E))
                        .border(0.85.dp, Color(0x78FFFFFF), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 3.5.dp),
                ) {
                    Text(
                        text = item.badgeText,
                        style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                    )
                }
            }
        }

        // 7. Curb Elevation Pill Centered Above the Perspective Curb Ramp
        for (strip in mappedElevations) {
            val badgeWpx = with(density) { 152.dp.toPx() }
            val badgeHpx = with(density) { 26.dp.toPx() }
            val midX = ((strip.left.u + strip.right.u) * 0.5f) * widthPx
            val midY = ((strip.left.v + strip.right.v) * 0.5f) * heightPx
            val bx = (midX - badgeWpx * 0.5f).coerceIn(24f, (widthPx - badgeWpx - 24f).coerceAtLeast(24f))
            val by = (midY - badgeHpx - 14f).coerceIn(96f, (heightPx - badgeHpx - 116f).coerceAtLeast(96f))

            if (isFoamBlockMode) {
                val bg = if (clinicalProfile.isLightBackdrop) Color(0xF2FFFFFF) else Color(0xEC0B0F18)
                val fg = if (clinicalProfile.isLightBackdrop) Color(0xFF0A0A0A) else clinicalProfile.warnRgba.toComposeColor()
                Box(
                    modifier = Modifier
                        .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                        .clip(RoundedCornerShape(14.dp))
                        .background(bg)
                        .border(1.5.dp, fg, RoundedCornerShape(14.dp))
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "↑↓ ${strip.labelZh}",
                        style = PicoTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = fg,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                        .liquidGlass(cornerRadius = 13.dp, tone = LiquidGlassTone.NEUTRAL_FROST, borderWidth = 1.0.dp)
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "↑↓ ${strip.labelZh}",
                        style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                    )
                }
            }
        }

        // 8. Glaucoma / RP Tunnel-Vision Central 0.42x Wide-Angle Minification Keyhole HUD
        if (isFoamBlockMode && lowVisionSubType == LowVisionSubType.TUNNEL_VISION_MINIFY) {
            TunnelVisionMinificationKeyhole(
                rawCameraBitmap = rawCameraBitmap,
                hazards = hazards,
                detections = detections,
                clinicalProfile = clinicalProfile,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/**
 * Bioptic Telescope Floating Magnifier Window (`2x / 4x / 6x` Adaptive Binarized High-Contrast Reader):
 * Keeps full-field VST at 1:1 scale to prevent Vestibulo-Ocular Reflex (VOR) walking vertigo while floating
 * a high-contrast binarized reading lens in the upper brow zone (or shifted to the right-upper Preferred
 * Retinal Locus when `LowVisionSubType.CENTRAL_SCOTOMA_AMD` is active). Automatically parks when walking
 * faster than `0.55 m/s`.
 */
@Composable
fun BiopticTelescopeFloatingWindow(
    biopticBitmap: ImageBitmap?,
    zoomFactor: Int,
    vorMotionSuppressed: Boolean,
    clinicalProfile: ClinicalColorProfile,
    lowVisionSubType: LowVisionSubType,
    summaryText: String?,
    modifier: Modifier = Modifier,
) {
    val accent = clinicalProfile.warnRgba.toComposeColor()
    val bg = if (clinicalProfile.isLightBackdrop) Color(0xF6FFFFFF) else Color(0xF2070A10)
    val fg = if (clinicalProfile.isLightBackdrop) Color(0xFF0A0A0A) else accent

    if (vorMotionSuppressed) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(16.dp))
                .background(bg)
                .border(1.8.dp, accent, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                text = "行进防晕保护：步行 > 0.55m/s 已暂收 ${zoomFactor}x 放大窗 (驻足自动展开)",
                style = PicoTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = fg,
            )
        }
        return
    }

    if (biopticBitmap == null) return

    val prlHint = if (lowVisionSubType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) " · PRL偏心映射" else ""
    Box(
        modifier = modifier
            .size(width = 304.dp, height = 166.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .border(2.2.dp, accent, RoundedCornerShape(20.dp)),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (clinicalProfile.isLightBackdrop) Color(0xFFEAECEF) else Color(0xFF101622))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "双焦点放大镜 ${zoomFactor}x · 二值化反色$prlHint",
                    style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = fg,
                )
                Text(
                    text = clinicalProfile.shortTagZh,
                    style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (clinicalProfile.isLightBackdrop) Color(0xFF111111) else Color.White,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                Image(
                    bitmap = biopticBitmap,
                    contentDescription = "双焦点二值化局部阅读放大窗",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (!summaryText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xD805070C))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = summaryText.take(22),
                            style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (clinicalProfile.isLightBackdrop) Color.White else accent,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Glaucoma / Retinitis Pigmentosa Tunnel-Vision Wide-Angle Minification Keyhole (`0.42x` compressed
 * central 16° window): pulls peripheral `-60°..+60°` hazards and wide-angle camera context directly
 * into the surviving central macular keyhole instead of magnifying them out of sight.
 */
@Composable
private fun TunnelVisionMinificationKeyhole(
    rawCameraBitmap: ImageBitmap?,
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    clinicalProfile: ClinicalColorProfile,
    modifier: Modifier = Modifier,
) {
    val warnCol = clinicalProfile.warnRgba.toComposeColor()
    val critCol = clinicalProfile.criticalPrimaryRgba.toComposeColor()
    val bgCol = if (clinicalProfile.isLightBackdrop) Color(0xEEFFFFFF) else Color(0xE6060A12)

    Box(
        modifier = modifier
            .size(width = 330.dp, height = 192.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(bgCol)
            .border(2.2.dp, warnCol, RoundedCornerShape(22.dp)),
    ) {
        if (rawCameraBitmap != null) {
            Image(
                bitmap = rawCameraBitmap,
                contentDescription = "管状视野 90° 广角中心微缩视窗",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp).clip(RoundedCornerShape(18.dp)),
            )
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Compress -65°..+65° peripheral hazards onto the central minified radar strip
            for (hz in hazards.filter { it.risk != RiskLevel.UNKNOWN }.take(5)) {
                val normX = (0.5f + (hz.azimuthDeg / 130f)).coerceIn(0.08f, 0.92f)
                val normY = (0.86f - (hz.distanceM.coerceIn(0.6f, 4.5f) / 4.5f) * 0.62f).coerceIn(0.18f, 0.86f)
                val col = if (hz.risk == RiskLevel.CRITICAL) critCol else warnCol
                drawCircle(color = col.copy(alpha = 0.34f), radius = 14.dp.toPx(), center = Offset(normX * w, normY * h))
                drawCircle(color = col, radius = 6.dp.toPx(), center = Offset(normX * w, normY * h))
            }
            for (det in detections.take(2)) {
                val cx = ((det.roi.left + det.roi.right) * 0.5f) * w
                val cy = ((det.roi.top + det.roi.bottom) * 0.5f) * h
                drawRoundRect(
                    color = warnCol,
                    topLeft = Offset(cx - 12.dp.toPx(), cy - 10.dp.toPx()),
                    size = Size(24.dp.toPx(), 20.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xCC000000))
                .padding(horizontal = 9.dp, vertical = 2.dp),
        ) {
            Text(
                text = "管状视野 0.42x 广角微缩窗 (周边±65°障碍汇入中心)",
                style = PicoTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = warnCol,
            )
        }
    }
}

/**
 * Sighted-Developer Clinical Vision-Impairment Simulation Overlay (OFF by default).
 * Lets sighted testers experience AMD central scotoma, glaucoma tunnel vision, cataract haze/blue-loss,
 * and rod-only achromatopsia directly inside the headset.
 */
@Composable
fun ClinicalImpairmentSimulationOverlay(
    simMode: VisionImpairmentSimMode,
    modifier: Modifier = Modifier,
) {
    if (simMode == VisionImpairmentSimMode.OFF) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val cx = w * 0.50f
        val cy = h * 0.50f
        when (simMode) {
            VisionImpairmentSimMode.OFF -> Unit

            VisionImpairmentSimMode.MACULAR_SCOTOMA_AMD -> {
                // Irregular central ~17° dark metamorphopsia scotoma blocking central fixation
                val rMain = min(w, h) * 0.23f
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color(0xF608090C),
                        0.56f to Color(0xE0101218),
                        0.82f to Color(0x78181A22),
                        1.0f to Color.Transparent,
                        center = Offset(cx, cy),
                        radius = rMain,
                    ),
                    radius = rMain,
                    center = Offset(cx, cy),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color(0xD80A0B0F),
                        1.0f to Color.Transparent,
                        center = Offset(cx + rMain * 0.28f, cy - rMain * 0.18f),
                        radius = rMain * 0.65f,
                    ),
                    radius = rMain * 0.65f,
                    center = Offset(cx + rMain * 0.28f, cy - rMain * 0.18f),
                )
            }

            VisionImpairmentSimMode.TUNNEL_GLAUCOMA -> {
                // Narrow ~18° surviving central keyhole surrounded by deep peripheral vision loss
                val tunnelR = min(w, h) * 0.24f
                val outerR = max(w, h) * 0.78f
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to Color.Transparent,
                        (tunnelR / outerR).coerceIn(0.15f, 0.35f) to Color(0x3804060A),
                        ((tunnelR * 1.38f) / outerR).coerceIn(0.22f, 0.48f) to Color(0xEB030408),
                        1.0f to Color(0xFA020306),
                        center = Offset(cx, cy),
                        radius = outerR,
                    ),
                )
            }

            VisionImpairmentSimMode.CATARACT_HAZE_BLUE_LOSS -> {
                // Brunescent yellow-brown milky lens scatter + contrast wash-out + glare bloom
                drawRect(color = Color(0x6E8E7B52))
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to Color(0x44FFF6DC),
                        0.65f to Color(0x30C8B68E),
                        1.0f to Color(0x487A6842),
                        center = Offset(cx, h * 0.34f),
                        radius = max(w, h) * 0.65f,
                    ),
                )
            }

            VisionImpairmentSimMode.ACHROMATOPSIA_GRAY -> {
                // Photophobic dazzling white glare veil simulating cone-absent rod saturation
                drawRect(color = Color(0x46E8ECF2))
            }
        }
    }
}

private fun DrawScope.drawFullPerspectiveWalkableCarpet(
    poly: List<NormalizedPoint>,
    w: Float,
    h: Float,
    isFoamMode: Boolean,
    lightBackdrop: Boolean,
) {
    val path = Path().apply {
        moveTo(poly[0].u * w, poly[0].v * h)
        for (i in 1 until poly.size) {
            lineTo(poly[i].u * w, poly[i].v * h)
        }
        close()
    }
    val topY = (poly.minOf { it.v } * h).coerceAtLeast(0f)
    val botY = (poly.maxOf { it.v } * h).coerceAtLeast(topY + 16f)

    if (lightBackdrop) {
        drawPath(
            path = path,
            color = Color(0x28005544),
        )
        drawPath(
            path = path,
            color = Color(0xAA00382B),
            style = Stroke(width = 2.0.dp.toPx()),
        )
        return
    }

    val boost = if (isFoamMode) 1.18f else 1.0f
    drawPath(
        path = path,
        brush = Brush.verticalGradient(
            colors = listOf(
                SolclairPalette.safePavementFar.copy(alpha = (SolclairPalette.safePavementFar.alpha * boost).coerceAtMost(0.38f)),
                SolclairPalette.safePavementMid.copy(alpha = (SolclairPalette.safePavementMid.alpha * boost).coerceAtMost(0.46f)),
                SolclairPalette.safePavementNear.copy(alpha = (SolclairPalette.safePavementNear.alpha * boost).coerceAtMost(0.54f)),
            ),
            startY = topY,
            endY = botY,
        ),
    )

    // Clean perspective side borders along left and right pavement edges (matching solclair_scheme1a & 1b)
    if (poly.size == 6) {
        val leftEdge = Path().apply {
            moveTo(poly[0].u * w, poly[0].v * h)
            lineTo(poly[1].u * w, poly[1].v * h)
            lineTo(poly[2].u * w, poly[2].v * h)
        }
        val rightEdge = Path().apply {
            moveTo(poly[5].u * w, poly[5].v * h)
            lineTo(poly[4].u * w, poly[4].v * h)
            lineTo(poly[3].u * w, poly[3].v * h)
        }
        for (edge in listOf(leftEdge, rightEdge)) {
            if (isFoamMode) {
                drawPath(
                    path = edge,
                    color = SolclairPalette.safePavementEdge.copy(alpha = 0.34f),
                    style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            drawPath(
                path = edge,
                color = SolclairPalette.safePavementEdge.copy(alpha = if (isFoamMode) 0.90f else 0.62f),
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * 3D perspective foreshortened curb bevel hazard ramp (`solclair_scheme1a` diagonal gold-amber chevrons).
 */
private fun DrawScope.drawPerspectiveCurbChevronRamp(
    strip: MappedElevationStrip,
    w: Float,
    h: Float,
    isFoamMode: Boolean,
    clinicalProfile: ClinicalColorProfile,
    pulseBright: Boolean,
) {
    val topL = Offset(strip.left.u * w, strip.left.v * h)
    val topR = Offset(strip.right.u * w, strip.right.v * h)
    val rampH = if (isFoamMode) 15.dp.toPx() else 18.dp.toPx()
    val flareX = 16.dp.toPx()
    val botL = Offset((topL.x - flareX).coerceAtLeast(8f), topL.y + rampH)
    val botR = Offset((topR.x + flareX).coerceAtMost(w - 8f), topR.y + rampH)

    val rampPoly = Path().apply {
        moveTo(topL.x, topL.y)
        lineTo(topR.x, topR.y)
        lineTo(botR.x, botR.y)
        lineTo(botL.x, botL.y)
        close()
    }

    val chevronCol = if (isFoamMode) {
        val base = clinicalProfile.warnRgba.toComposeColor()
        if (!pulseBright && clinicalProfile == ClinicalColorProfile.WHITE_ON_BLACK) base.copy(alpha = 0.78f) else base
    } else {
        SolclairPalette.curbChevronGold
    }

    // Perspective curb bevel base
    drawPath(
        path = rampPoly,
        color = if (isFoamMode && clinicalProfile.isLightBackdrop) Color(0xCC222222) else SolclairPalette.curbRampBase,
    )

    // Clipped diagonal chevron hazard stripes across the curb bevel (like solclair_scheme1a!)
    clipPath(rampPoly) {
        val span = (botR.x - botL.x).coerceAtLeast(24f)
        val midX = (topL.x + topR.x) * 0.5f
        val step = 22.dp.toPx()
        val halfCount = ((span * 0.5f) / step).toInt().coerceIn(3, 14)
        for (i in 0..halfCount) {
            val slant = 12.dp.toPx()
            // Left half angled inward `>>>`
            val lx = midX - i * step
            val lStripe = Path().apply {
                moveTo(lx - slant, topL.y)
                lineTo(lx - slant + 9.dp.toPx(), topL.y)
                lineTo(lx + 9.dp.toPx(), botL.y)
                lineTo(lx, botL.y)
                close()
            }
            drawPath(lStripe, chevronCol.copy(alpha = 0.88f))

            // Right half angled inward `<<<`
            if (i > 0) {
                val rx = midX + i * step
                val rStripe = Path().apply {
                    moveTo(rx + slant, topR.y)
                    lineTo(rx + slant - 9.dp.toPx(), topR.y)
                    lineTo(rx - 9.dp.toPx(), botR.y)
                    lineTo(rx, botR.y)
                    close()
                }
                drawPath(rStripe, chevronCol.copy(alpha = 0.88f))
            }
        }
    }

    drawPath(
        path = rampPoly,
        color = if (isFoamMode) chevronCol else SolclairPalette.curbRimHighlight,
        style = Stroke(width = if (isFoamMode) 2.2.dp.toPx() else 1.4.dp.toPx(), join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawDepthDiscontinuityStructureEdges(
    edges: List<DepthEdgeSegment>,
    w: Float,
    h: Float,
    profile: ClinicalColorProfile,
    pulseBright: Boolean,
) {
    val warnCol = profile.warnRgba.toComposeColor()
    val critCol = profile.criticalPrimaryRgba.toComposeColor()
    for (seg in edges) {
        val isCrit = seg.risk == RiskLevel.CRITICAL
        val alpha = if (isCrit) {
            if (pulseBright) 0.96f else 0.48f
        } else {
            0.78f
        }
        val col = (if (isCrit) critCol else warnCol).copy(alpha = alpha)
        val p0 = Offset(seg.start.u * w, seg.start.v * h)
        val p1 = Offset(seg.end.u * w, seg.end.v * h)
        drawLine(
            color = col,
            start = p0,
            end = p1,
            strokeWidth = if (isCrit) 3.4.dp.toPx() else 2.1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/**
 * Sighted Mode (`健全视界`): True 3D Stereoscopic Bounding Cuboid (`8` 3D vertices + glowing 3D ground-plane
 * footprint quad + translucent 3D depth planes + crisp 3-axis `(X, Y, Z)` corner triads).
 * Preserves unobstructed center visibility while communicating full 3D width, height, AND metric depth!
 */
private fun DrawScope.drawStereoscopic3DCuboidBrackets(
    item: SpatialTargetVisualItem,
    cuboid: Projected3DCuboid,
    w: Float,
    h: Float,
) {
    fun pt(np: NormalizedPoint) = Offset(np.u * w, np.v * h)
    val fTL = pt(cuboid.fTL)
    val fTR = pt(cuboid.fTR)
    val fBR = pt(cuboid.fBR)
    val fBL = pt(cuboid.fBL)
    val bTL = pt(cuboid.bTL)
    val bTR = pt(cuboid.bTR)
    val bBR = pt(cuboid.bBR)
    val bBL = pt(cuboid.bBL)

    val mainCol = item.sightBracketColor
    val accentTint = if (item.isCriticalAlert) Color(0xFFFF6B81) else Color(0xFF56F0C8)

    // 1. 3D Ground-Plane Footprint Quad anchored on the street pavement (`fBL - fBR - bBR - bBL`)
    val floorQuad = Path().apply {
        moveTo(fBL.x, fBL.y)
        lineTo(fBR.x, fBR.y)
        lineTo(bBR.x, bBR.y)
        lineTo(bBL.x, bBL.y)
        close()
    }
    drawPath(path = floorQuad, color = accentTint.copy(alpha = 0.14f))
    drawPath(
        path = floorQuad,
        color = accentTint.copy(alpha = 0.52f),
        style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round),
    )

    // 2. Subtle translucent 3D visible Side Depth Plane & Top Roof Plane
    val sideFace = Path().apply {
        if (cuboid.showRightSideFace) {
            moveTo(fTR.x, fTR.y); lineTo(bTR.x, bTR.y); lineTo(bBR.x, bBR.y); lineTo(fBR.x, fBR.y)
        } else {
            moveTo(bTL.x, bTL.y); lineTo(fTL.x, fTL.y); lineTo(fBL.x, fBL.y); lineTo(bBL.x, bBL.y)
        }
        close()
    }
    val topFace = Path().apply {
        moveTo(bTL.x, bTL.y); lineTo(bTR.x, bTR.y); lineTo(fTR.x, fTR.y); lineTo(fTL.x, fTL.y); close()
    }
    drawPath(path = sideFace, color = mainCol.copy(alpha = 0.065f))
    drawPath(path = topFace, color = mainCol.copy(alpha = 0.085f))

    // 3. Full 12-edge 3D structural wireframe (faint occluded back edges + crisp visible perspective edges)
    val backWire = Path().apply {
        moveTo(bTL.x, bTL.y); lineTo(bTR.x, bTR.y); lineTo(bBR.x, bBR.y); lineTo(bBL.x, bBL.y); close()
    }
    drawPath(
        path = backWire,
        color = mainCol.copy(alpha = 0.28f),
        style = Stroke(
            width = 1.15.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f)),
        ),
    )

    val depthEdges = listOf(fTL to bTL, fTR to bTR, fBR to bBR, fBL to bBL)
    for ((fPt, bPt) in depthEdges) {
        drawLine(
            color = mainCol.copy(alpha = 0.48f),
            start = fPt,
            end = bPt,
            strokeWidth = 1.45.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

    val frontWire = Path().apply {
        moveTo(fTL.x, fTL.y); lineTo(fTR.x, fTR.y); lineTo(fBR.x, fBR.y); lineTo(fBL.x, fBL.y); close()
    }
    drawPath(
        path = frontWire,
        color = mainCol.copy(alpha = 0.36f),
        style = Stroke(width = 1.25.dp.toPx(), join = StrokeJoin.Round),
    )

    // 4. Crisp Glowing 3-Axis `(X, Y, Z)` Corner Triads at all 4 Front 3D Vertices + 4 Back 3D Vertices
    fun drawCornerTriad(origin: Offset, armA: Offset, armB: Offset, armZ: Offset, frac: Float, strokeW: Float, alpha: Float) {
        fun lerpPt(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        val pA = lerpPt(origin, armA, frac)
        val pB = lerpPt(origin, armB, frac)
        val pZ = lerpPt(origin, armZ, (frac * 2.1f).coerceAtMost(0.68f))
        val triad = Path().apply {
            moveTo(pA.x, pA.y); lineTo(origin.x, origin.y); lineTo(pB.x, pB.y)
            moveTo(origin.x, origin.y); lineTo(pZ.x, pZ.y)
        }
        drawPath(
            path = triad,
            color = mainCol.copy(alpha = alpha * 0.28f),
            style = Stroke(width = strokeW * 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = triad,
            color = mainCol.copy(alpha = alpha),
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    val frontStroke = 2.4.dp.toPx()
    val backStroke = 1.7.dp.toPx()
    drawCornerTriad(fTL, fTR, fBL, bTL, 0.23f, frontStroke, 0.98f)
    drawCornerTriad(fTR, fTL, fBR, bTR, 0.23f, frontStroke, 0.98f)
    drawCornerTriad(fBR, fBL, fTR, bBR, 0.23f, frontStroke, 0.98f)
    drawCornerTriad(fBL, fBR, fTL, bBL, 0.23f, frontStroke, 0.98f)

    drawCornerTriad(bTL, bTR, bBL, fTL, 0.20f, backStroke, 0.72f)
    drawCornerTriad(bTR, bTL, bBR, fTR, 0.20f, backStroke, 0.72f)
    drawCornerTriad(bBR, bBL, bTR, fBR, 0.20f, backStroke, 0.72f)
    drawCornerTriad(bBL, bBR, bTL, fBL, 0.20f, backStroke, 0.72f)
}

/**
 * Low-Vision Mode (`弱视泡沫` & `重度压黑`): True 3D Volumetric Cloud-Foam Cuboid (`solclair_scheme_1b_low_vision_foam_v3`).
 * Renders a genuine 3-face shaded 3D perspective foam hexahedron:
 * 1. Shaded 3D Side Depth Plane (`72%` side-lit volumetric foam billows)
 * 2. Sunlit 3D Top Roof Plane (`100%` brightest crown foam billows)
 * 3. High-luminance 3D Front Plane (dense 48-puff cotton-foam perimeter walls + translucent misty interior silhouette)
 * 4. Crisp 3D perspective ridge bevels + Triple-Redundancy `CRITICAL` outer 3D double-rim & safe `3 Hz` slow pulse!
 */
private fun DrawScope.drawVolumetric3DCloudFoamCuboid(
    item: SpatialTargetVisualItem,
    cuboid: Projected3DCuboid,
    w: Float,
    h: Float,
    clinicalProfile: ClinicalColorProfile,
    pulseBright: Boolean,
    breathPhaseRad: Float,
) {
    fun pt(np: NormalizedPoint) = Offset(np.u * w, np.v * h)
    fun bilerp(tl: Offset, tr: Offset, br: Offset, bl: Offset, u: Float, v: Float): Offset {
        val topX = tl.x + (tr.x - tl.x) * u
        val topY = tl.y + (tr.y - tl.y) * u
        val botX = bl.x + (br.x - bl.x) * u
        val botY = bl.y + (br.y - bl.y) * u
        return Offset(topX + (botX - topX) * v, topY + (botY - topY) * v)
    }

    val fTL = pt(cuboid.fTL)
    val fTR = pt(cuboid.fTR)
    val fBR = pt(cuboid.fBR)
    val fBL = pt(cuboid.fBL)
    val bTL = pt(cuboid.bTL)
    val bTR = pt(cuboid.bTR)
    val bBR = pt(cuboid.bBR)
    val bBL = pt(cuboid.bBL)

    val pulseGain = if (item.isCriticalAlert && !pulseBright) 0.62f else 1.0f
    val isDefaultWarmFoam = clinicalProfile == ClinicalColorProfile.YELLOW_ON_BLACK
    val primaryCol = item.clinicalPrimary
    val puffBright = if (isDefaultWarmFoam) item.foamBright else primaryCol
    val puffMid = if (isDefaultWarmFoam) item.foamMid else primaryCol.copy(alpha = 0.86f)
    val puffShadow = if (isDefaultWarmFoam) item.foamShadow else Color(
        (primaryCol.red * 0.56f).coerceIn(0f, 1f),
        (primaryCol.green * 0.56f).coerceIn(0f, 1f),
        (primaryCol.blue * 0.56f).coerceIn(0f, 1f),
        1f,
    )

    val outerSilhouette = Path().apply {
        if (cuboid.showRightSideFace) {
            moveTo(fTL.x, fTL.y)
            lineTo(bTL.x, bTL.y)
            lineTo(bTR.x, bTR.y)
            lineTo(bBR.x, bBR.y)
            lineTo(fBR.x, fBR.y)
            lineTo(fBL.x, fBL.y)
        } else {
            moveTo(bTL.x, bTL.y)
            lineTo(bTR.x, bTR.y)
            lineTo(fTR.x, fTR.y)
            lineTo(fBR.x, fBR.y)
            lineTo(fBL.x, fBL.y)
            lineTo(bBL.x, bBL.y)
        }
        close()
    }

    // 1. Seamless 3-Face Volumetric Cloud-Foam Hexahedron (zero dark gaps between Front, Top & Side 3D planes!)
    val seed = (item.id.hashCode() and 0x3FF) * 0.017f
    val frontW = (fTR.x - fTL.x).coerceAtLeast(28f)
    val frontH = (fBL.y - fTL.y).coerceAtLeast(32f)
    val unitSpan = minOf(frontW, frontH).coerceAtLeast(36f)

    // Soft outer volumetric cloud aura around the 3D hexahedron
    drawPath(
        path = outerSilhouette,
        color = puffMid.copy(alpha = 0.24f * pulseGain),
        style = Stroke(width = 18.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round),
    )
    drawPath(
        path = outerSilhouette,
        color = puffBright.copy(alpha = 0.36f * pulseGain),
        style = Stroke(width = 8.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round),
    )

    // A) Shaded 3D Side Depth Face (deeper 3D side-lit foam tone receding toward horizon vanishing point)
    val sTL: Offset
    val sTR: Offset
    val sBR: Offset
    val sBL: Offset
    if (cuboid.showRightSideFace) {
        sTL = fTR; sTR = bTR; sBR = bBR; sBL = fBR
    } else {
        sTL = bTL; sTR = fTL; sBR = fBL; sBL = bBL
    }
    val sidePath = Path().apply {
        moveTo(sTL.x, sTL.y); lineTo(sTR.x, sTR.y); lineTo(sBR.x, sBR.y); lineTo(sBL.x, sBL.y); close()
    }
    clipPath(sidePath) {
        val sideTopCol = if (clinicalProfile.isLightBackdrop) primaryCol.copy(alpha = 0.30f * pulseGain) else puffMid.copy(alpha = 0.78f * pulseGain)
        val sideBotCol = if (clinicalProfile.isLightBackdrop) primaryCol.copy(alpha = 0.22f * pulseGain) else puffShadow.copy(alpha = 0.88f * pulseGain)
        drawPath(
            path = sidePath,
            brush = Brush.verticalGradient(
                colors = listOf(sideTopCol, sideBotCol),
                startY = minOf(sTL.y, sTR.y),
                endY = maxOf(sBL.y, sBR.y),
            ),
        )
        val sideRad = (unitSpan * 0.32f).coerceAtLeast(18.dp.toPx())
        for (row in 0..5) {
            val v = 0.10f + (row / 5f) * 0.80f
            val u = if (row % 2 == 0) 0.32f else 0.68f
            val c = bilerp(sTL, sTR, sBR, sBL, u, v)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to puffBright.copy(alpha = 0.56f * pulseGain),
                    0.58f to puffMid.copy(alpha = 0.34f * pulseGain),
                    1.0f to Color.Transparent,
                    center = c,
                    radius = sideRad,
                ),
                radius = sideRad,
                center = c,
            )
        }
    }

    // B) Sunlit 3D Top Roof Face (brightest sunlit cotton-foam top deck)
    val topPath = Path().apply {
        moveTo(bTL.x, bTL.y); lineTo(bTR.x, bTR.y); lineTo(fTR.x, fTR.y); lineTo(fTL.x, fTL.y); close()
    }
    clipPath(topPath) {
        val topColA = if (clinicalProfile.isLightBackdrop) primaryCol.copy(alpha = 0.24f * pulseGain) else Color.White.copy(alpha = 0.90f * pulseGain)
        val topColB = if (clinicalProfile.isLightBackdrop) primaryCol.copy(alpha = 0.18f * pulseGain) else puffBright.copy(alpha = 0.86f * pulseGain)
        drawPath(
            path = topPath,
            brush = Brush.linearGradient(
                colors = listOf(topColA, topColB),
                start = bTL,
                end = fBR,
            ),
        )
        val topRad = (unitSpan * 0.34f).coerceAtLeast(18.dp.toPx())
        for (col in 0..4) {
            val u = 0.12f + (col / 4f) * 0.76f
            val c = bilerp(bTL, bTR, fTR, fTL, u, if (col % 2 == 0) 0.36f else 0.66f)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to (if (clinicalProfile.isLightBackdrop) primaryCol else Color.White).copy(alpha = 0.76f * pulseGain),
                    0.62f to puffBright.copy(alpha = 0.42f * pulseGain),
                    1.0f to Color.Transparent,
                    center = c,
                    radius = topRad,
                ),
                radius = topRad,
                center = c,
            )
        }
    }

    // C) 3D Front Face: Seamless full-quad cotton-foam body (allowing soft obstacle silhouette visibility like solclair_scheme_1b!)
    val frontQuad = Path().apply {
        moveTo(fTL.x, fTL.y); lineTo(fTR.x, fTR.y); lineTo(fBR.x, fBR.y); lineTo(fBL.x, fBL.y); close()
    }
    clipPath(frontQuad) {
        if (clinicalProfile.isLightBackdrop) {
            drawRect(
                color = primaryCol.copy(alpha = 0.16f * pulseGain),
                topLeft = fTL,
                size = Size(frontW, frontH),
            )
        } else {
            // Smooth luminous aerogel-foam body (42% translucent center so pedestrian/scooter silhouette reads clearly,
            // rising smoothly to 78% dense cotton foam at the 3D cuboid walls — zero dark hole or polka-dot grid!)
            drawRect(
                brush = Brush.radialGradient(
                    0.0f to puffMid.copy(alpha = 0.36f * pulseGain),
                    0.46f to puffMid.copy(alpha = 0.54f * pulseGain),
                    0.82f to puffBright.copy(alpha = 0.76f * pulseGain),
                    1.0f to puffShadow.copy(alpha = 0.84f * pulseGain),
                    center = Offset(fTL.x + frontW * 0.5f, fTL.y + frontH * 0.52f),
                    radius = (max(frontW, frontH) * 0.66f).coerceAtLeast(28f),
                ),
                topLeft = fTL,
                size = Size(frontW, frontH),
            )
        }

        // Organic overlapping large cloud billows (varied scale + organic jitter, never uniform small dots!)
        for ((idx, lobe) in PERIMETER_CLOUD_LOBES.withIndex()) {
            val jitterX = sin(idx * 2.37f + seed) * 0.045f
            val jitterY = cos(idx * 1.91f + seed) * 0.045f
            val dx = cos(breathPhaseRad + lobe.phase + seed) * (frontW * 0.012f)
            val dy = sin(breathPhaseRad + lobe.phase + seed) * (frontH * 0.012f)
            val cx = fTL.x + frontW * (lobe.relX + jitterX).coerceIn(0.02f, 0.98f) + dx
            val cy = fTL.y + frontH * (lobe.relY + jitterY).coerceIn(0.02f, 0.98f) + dy
            val scaleBoost = 1.48f + (idx % 3) * 0.24f
            val rad = (unitSpan * lobe.radiusFrac * scaleBoost).coerceAtLeast(22.dp.toPx())

            if (!clinicalProfile.isLightBackdrop) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to puffShadow.copy(alpha = 0.24f * pulseGain),
                        0.78f to Color.Transparent,
                        center = Offset(cx + rad * 0.12f, cy + rad * 0.15f),
                        radius = rad,
                    ),
                    radius = rad,
                    center = Offset(cx + rad * 0.12f, cy + rad * 0.15f),
                )
            }

            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to puffBright.copy(alpha = (0.58f * pulseGain).coerceAtMost(0.74f)),
                    0.55f to puffMid.copy(alpha = (0.34f * pulseGain).coerceAtMost(0.48f)),
                    0.88f to puffMid.copy(alpha = 0.12f * pulseGain),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = rad,
                ),
                radius = rad,
                center = Offset(cx, cy),
            )
        }
    }

    // 4. Soft Volumetric 3D Foam Ridge Bevels separating Front, Top, and Side 3D Faces (soft foam highlight, not harsh CAD wire)
    val ridgeGlowCol = (if (clinicalProfile.isLightBackdrop) primaryCol else Color.White).copy(alpha = 0.42f * pulseGain)
    val ridgeCoreCol = (if (clinicalProfile.isLightBackdrop) primaryCol else puffBright).copy(alpha = 0.88f * pulseGain)
    fun drawSoftFoamRidge(a: Offset, b: Offset) {
        drawLine(ridgeGlowCol, a, b, strokeWidth = 8.dp.toPx(), cap = StrokeCap.Round)
        drawLine(ridgeCoreCol, a, b, strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
    }
    drawSoftFoamRidge(fTL, fTR)
    if (cuboid.showRightSideFace) {
        drawSoftFoamRidge(fTR, fBR)
        drawSoftFoamRidge(fTR, bTR)
    } else {
        drawSoftFoamRidge(fTL, fBL)
        drawSoftFoamRidge(fTL, bTL)
    }

    // Soft glowing outer 3D hexahedron rim + Triple-Redundancy CRITICAL double 3D rim
    drawPath(
        path = outerSilhouette,
        color = (if (clinicalProfile == ClinicalColorProfile.YELLOW_ON_BLACK) puffBright else primaryCol).copy(alpha = 0.86f * pulseGain),
        style = Stroke(
            width = if (item.isCriticalAlert) 3.0.dp.toPx() else 2.2.dp.toPx(),
            join = StrokeJoin.Round,
            cap = StrokeCap.Round,
        ),
    )

    if (item.isCriticalAlert && clinicalProfile != ClinicalColorProfile.YELLOW_ON_BLACK) {
        // Redundant double-border shape cue for severe CVD / monochrome profiles
        val cx = (fTL.x + fTR.x) * 0.5f
        val cy = (fTL.y + fBL.y) * 0.5f
        val expandedPath = Path().apply {
            fun pushOut(p: Offset, amt: Float): Offset {
                val vx = p.x - cx
                val vy = p.y - cy
                val len = kotlin.math.sqrt(vx * vx + vy * vy).coerceAtLeast(1f)
                return Offset(p.x + (vx / len) * amt, p.y + (vy / len) * amt)
            }
            val amt = 5.5.dp.toPx()
            val pts = if (cuboid.showRightSideFace) {
                listOf(fTL, bTL, bTR, bBR, fBR, fBL).map { pushOut(it, amt) }
            } else {
                listOf(bTL, bTR, fTR, fBR, fBL, bBL).map { pushOut(it, amt) }
            }
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
            close()
        }
        drawPath(
            path = expandedPath,
            color = item.clinicalSecondaryRim.copy(alpha = 0.90f * pulseGain),
            style = Stroke(width = 2.0.dp.toPx(), join = StrokeJoin.Round),
        )
    }
}

/**
 * Sighted Mode (`健全视界`): Pure 4-Corner Rounded L-Brackets for flat distant 2D traffic signals & signs.
 */
private fun DrawScope.drawPureFourCornerBrackets(
    item: SpatialTargetVisualItem,
    w: Float,
    h: Float,
) {
    val left = (item.regularRoi.left * w).coerceIn(8f, w - 16f)
    val top = (item.regularRoi.top * h).coerceIn(8f, h - 16f)
    val right = (item.regularRoi.right * w).coerceIn(left + 18f, w - 8f)
    val bottom = (item.regularRoi.bottom * h).coerceIn(top + 18f, h - 8f)
    val bw = right - left
    val bh = bottom - top
    val r = (minOf(bw, bh) * 0.14f).coerceIn(6.dp.toPx(), 14.dp.toPx())
    val arm = (minOf(bw, bh) * 0.23f).coerceIn(12.dp.toPx(), 26.dp.toPx())

    val corners = Path().apply {
        moveTo(left, top + arm)
        lineTo(left, top + r)
        quadraticTo(left, top, left + r, top)
        lineTo(left + arm, top)

        moveTo(right - arm, top)
        lineTo(right - r, top)
        quadraticTo(right, top, right, top + r)
        lineTo(right, top + arm)

        moveTo(right, bottom - arm)
        lineTo(right, bottom - r)
        quadraticTo(right, bottom, right - r, bottom)
        lineTo(right - arm, bottom)

        moveTo(left + arm, bottom)
        lineTo(left + r, bottom)
        quadraticTo(left, bottom, left, bottom - r)
        lineTo(left, bottom - arm)
    }

    drawPath(
        path = corners,
        color = item.sightBracketColor.copy(alpha = 0.28f),
        style = Stroke(width = 4.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = corners,
        color = item.sightBracketColor,
        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private data class PerimeterCloudLobe(
    val relX: Float,
    val relY: Float,
    val radiusFrac: Float,
    val phase: Float,
)

/**
 * 48-lobe dense cotton-cloud perimeter lattice: packs fluffy overlapping cloud-foam billows densely
 * along all 4 walls and corners of the regular rounded rectangle while leaving a soft misty central
 * window so the obstacle volume looks like a sculpted 3D cotton-foam cuboid (`solclair_scheme_1b`).
 */
private val PERIMETER_CLOUD_LOBES: List<PerimeterCloudLobe> = buildList {
    val steps = 8
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val rTop = if (i % 2 == 0) 0.24f else 0.20f
        add(PerimeterCloudLobe(0.06f + t * 0.88f, 0.08f, rTop, i * 0.45f))
        add(PerimeterCloudLobe(0.06f + t * 0.88f, 0.92f, rTop, i * 0.45f + 1.2f))
    }
    for (j in 1 until steps) {
        val t = j.toFloat() / steps
        val rSide = if (j % 2 == 0) 0.25f else 0.21f
        add(PerimeterCloudLobe(0.08f, 0.08f + t * 0.84f, rSide, j * 0.52f + 2.1f))
        add(PerimeterCloudLobe(0.92f, 0.08f + t * 0.84f, rSide, j * 0.52f + 3.4f))
    }
    // Second inner cotton-cushion ring (~20% inset) for rich billowing cloud thickness
    for (k in 0..5) {
        val t = k.toFloat() / 5f
        add(PerimeterCloudLobe(0.16f + t * 0.68f, 0.19f, 0.22f, k * 0.7f + 0.3f))
        add(PerimeterCloudLobe(0.16f + t * 0.68f, 0.81f, 0.22f, k * 0.7f + 1.9f))
        add(PerimeterCloudLobe(0.18f, 0.20f + t * 0.60f, 0.22f, k * 0.7f + 2.8f))
        add(PerimeterCloudLobe(0.82f, 0.20f + t * 0.60f, 0.22f, k * 0.7f + 4.1f))
    }
}

private fun DrawScope.drawDensePerimeterCloudFoamBlock(
    item: SpatialTargetVisualItem,
    w: Float,
    h: Float,
    clinicalProfile: ClinicalColorProfile,
    pulseBright: Boolean,
    breathPhaseRad: Float,
) {
    val left = (item.regularRoi.left * w).coerceIn(8f, w - 20f)
    val top = (item.regularRoi.top * h).coerceIn(8f, h - 20f)
    val right = (item.regularRoi.right * w).coerceIn(left + 24f, w - 8f)
    val bottom = (item.regularRoi.bottom * h).coerceIn(top + 24f, h - 8f)
    val bw = right - left
    val bh = bottom - top
    val cornerPx = (minOf(bw, bh) * 0.18f).coerceIn(14.dp.toPx(), 26.dp.toPx())
    val cr = CornerRadius(cornerPx, cornerPx)

    val regularRect = Rect(left, top, right, bottom)
    val regularClip = Path().apply {
        addRoundRect(RoundRect(regularRect, cr))
    }

    // Safe 3 Hz duty-cycle luminance modulation ONLY on CRITICAL targets (triple redundancy!)
    val pulseGain = if (item.isCriticalAlert && !pulseBright) 0.62f else 1.0f

    // 1. Soft ambient outer glow around the regular rounded-rectangle block
    drawRoundRect(
        color = item.clinicalPrimary.copy(alpha = 0.28f * pulseGain),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = cr,
        style = Stroke(width = 12.dp.toPx()),
    )

    // 2. Clipped strictly inside the regular RoundRect: dense cotton-foam perimeter walls + misty center window
    clipPath(regularClip) {
        if (clinicalProfile.isLightBackdrop) {
            // Inverted Black-on-White profile: translucent crisp charcoal-ink cloud frame on bright anti-glare field
            drawRect(
                color = item.clinicalPrimary.copy(alpha = 0.14f * pulseGain),
                topLeft = Offset(left, top),
                size = Size(bw, bh),
            )
        } else {
            // Translucent warm/tinted misty interior (lets 55% of obstacle silhouette remain visible like solclair_scheme_1b!)
            drawRect(
                brush = Brush.radialGradient(
                    0.0f to item.foamMid.copy(alpha = 0.18f * pulseGain),
                    0.58f to item.foamMid.copy(alpha = 0.36f * pulseGain),
                    1.0f to item.foamShadow.copy(alpha = 0.62f * pulseGain),
                    center = Offset(left + bw * 0.5f, top + bh * 0.52f),
                    radius = (max(bw, bh) * 0.68f).coerceAtLeast(24f),
                ),
                topLeft = Offset(left, top),
                size = Size(bw, bh),
            )
        }

        val unitSpan = minOf(bw, bh).coerceAtLeast(32f)
        val seed = (item.id.hashCode() and 0x3FF) * 0.017f
        val puffBright = if (clinicalProfile == ClinicalColorProfile.YELLOW_ON_BLACK) {
            item.foamBright
        } else {
            item.clinicalPrimary
        }
        val puffMid = if (clinicalProfile == ClinicalColorProfile.YELLOW_ON_BLACK) {
            item.foamMid
        } else {
            item.clinicalPrimary.copy(alpha = 0.85f)
        }

        for (lobe in PERIMETER_CLOUD_LOBES) {
            val dx = cos(breathPhaseRad + lobe.phase + seed) * (bw * 0.014f)
            val dy = sin(breathPhaseRad + lobe.phase + seed) * (bh * 0.014f)
            val cx = left + bw * lobe.relX + dx
            val cy = top + bh * lobe.relY + dy
            val rad = (unitSpan * lobe.radiusFrac).coerceAtLeast(14.dp.toPx())

            // Subtle lower-right 3D cloud-underside shadow giving volumetric cotton texture
            if (!clinicalProfile.isLightBackdrop) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to item.foamShadow.copy(alpha = 0.32f * pulseGain),
                        0.75f to Color.Transparent,
                        center = Offset(cx + rad * 0.14f, cy + rad * 0.18f),
                        radius = rad,
                    ),
                    radius = rad,
                    center = Offset(cx + rad * 0.14f, cy + rad * 0.18f),
                )
            }

            // High-luminance sunlit cotton-cloud puff
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to puffBright.copy(alpha = (0.76f * pulseGain).coerceAtMost(0.88f)),
                    0.50f to puffMid.copy(alpha = (0.44f * pulseGain).coerceAtMost(0.56f)),
                    0.85f to puffMid.copy(alpha = 0.12f * pulseGain),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = rad,
                ),
                radius = rad,
                center = Offset(cx, cy),
            )
        }

        // Top sunlit foam bevel highlight
        val topCrown = (bh * 0.22f).coerceAtLeast(10f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    (if (clinicalProfile.isLightBackdrop) item.clinicalPrimary else Color.White).copy(alpha = 0.42f * pulseGain),
                    Color.Transparent,
                ),
                startY = top,
                endY = top + topCrown,
            ),
            topLeft = Offset(left, top),
            size = Size(bw, topCrown),
        )
    }

    // 3. Regular rounded-rectangle outer rim + Triple-Redundancy CRITICAL double border & midpoint ticks
    drawRoundRect(
        color = item.clinicalPrimary.copy(alpha = 0.88f * pulseGain),
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = cr,
        style = Stroke(width = if (item.isCriticalAlert) 3.6.dp.toPx() else 2.0.dp.toPx()),
    )

    if (item.isCriticalAlert) {
        // Redundant shape cue for achromatopsia / severe CVD: outer secondary double rim + 4 midpoint hazard ticks
        val expand = 5.dp.toPx()
        drawRoundRect(
            color = item.clinicalSecondaryRim.copy(alpha = 0.92f * pulseGain),
            topLeft = Offset(left - expand, top - expand),
            size = Size(bw + expand * 2f, bh + expand * 2f),
            cornerRadius = CornerRadius(cornerPx + expand, cornerPx + expand),
            style = Stroke(width = 2.0.dp.toPx()),
        )
        val tick = 7.dp.toPx()
        val mx = (left + right) * 0.5f
        val my = (top + bottom) * 0.5f
        drawLine(item.clinicalSecondaryRim, Offset(mx, top - expand - tick), Offset(mx, top), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(item.clinicalSecondaryRim, Offset(mx, bottom), Offset(mx, bottom + expand + tick), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(item.clinicalSecondaryRim, Offset(left - expand - tick, my), Offset(left, my), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(item.clinicalSecondaryRim, Offset(right, my), Offset(right + expand + tick, my), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
    }
}

private fun buildTargetVisualItems(
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    pointingTarget: PointingTarget?,
    srcAspect: Float,
    dstAspect: Float,
    isFoamBlockMode: Boolean,
    clinicalProfile: ClinicalColorProfile,
    searchFilter: TargetSearchCategory?,
): List<SpatialTargetVisualItem> {
    val out = ArrayList<SpatialTargetVisualItem>(7)
    val pad = if (isFoamBlockMode) 0.010f else 0.006f
    val warnClinical = clinicalProfile.warnRgba.toComposeColor()
    val critClinical = clinicalProfile.criticalPrimaryRgba.toComposeColor()
    val critRimClinical = clinicalProfile.criticalSecondaryRimRgba.toComposeColor()

    // 1. 3D Obstacles & Pedestrians (filtered by semantic TargetSearchCategory when active!)
    val relevantHazards = hazards
        .filter { hz ->
            if (searchFilter != null) {
                searchFilter.matchesHazard(hz.semantic, hz.label)
            } else {
                hz.risk == RiskLevel.CRITICAL ||
                    hz.risk == RiskLevel.WARN ||
                    (hz.semantic == SemanticClass.HUMAN && hz.distanceM <= 4.2f)
            }
        }
        .ifEmpty {
            if (searchFilter == null && isFoamBlockMode) {
                hazards.filter { it.risk == RiskLevel.LOW && it.distanceM <= 3.8f }.take(2)
            } else {
                emptyList()
            }
        }
        .take(3)

    for (hz in relevantHazards) {
        val rawRoi = resolveRegularBoundingRoi(hz.contourPolygon, hz.imageRoi) ?: continue
        val mappedRoi = normalizeObjectProportionalRoi(
            roi = mapRoiForCenterCrop(rawRoi, srcAspect, dstAspect),
            pad = pad,
            isHuman = hz.semantic == SemanticClass.HUMAN,
            isFoamMode = isFoamBlockMode,
        )
        val distStr = "${(hz.distanceM * 10f).roundToInt() / 10f}m"
        val title = simplifyObjectTitleZh(hz.semantic, hz.label)
        val isCrit = hz.risk == RiskLevel.CRITICAL || (hz.distanceM <= 1.95f && hz.risk == RiskLevel.WARN)
        val depthM = when {
            hz.semantic == SemanticClass.HUMAN -> hz.size.z.coerceIn(0.48f, 0.72f)
            else -> hz.size.z.coerceIn(0.55f, 1.05f)
        }
        val cuboid3D = project3DPerspectiveCuboid(
            frontRoi = mappedRoi,
            distanceM = hz.distanceM.coerceIn(0.9f, 6.0f),
            depthExtentM = depthM,
            azimuthDeg = hz.azimuthDeg,
        )

        out += SpatialTargetVisualItem(
            id = "hz_${hz.id}",
            regularRoi = mappedRoi,
            cuboid3D = cuboid3D,
            badgeText = "$title · $distStr",
            risk = hz.risk,
            isCriticalAlert = isCrit,
            sightBracketColor = if (isCrit) Color(0xFFFFD4DC) else Color(0xFFFFF8EA),
            foamBright = if (isCrit) SolclairPalette.foamCoralBright else SolclairPalette.foamIvoryBright,
            foamMid = if (isCrit) SolclairPalette.foamCoralMid else SolclairPalette.foamIvoryMid,
            foamShadow = if (isCrit) SolclairPalette.foamCoralShadow else SolclairPalette.foamIvoryShadow,
            clinicalPrimary = if (isCrit) critClinical else warnClinical,
            clinicalSecondaryRim = critRimClinical,
        )
    }

    // 2. 2D Traffic Signals & Public Safety Signs (skip ground ZEBRA_CROSSING box unless explicitly searched,
    //    because the 3D perspective safe corridor + curb chevron ramp already demarcates the crossing cleanly!)
    val filteredSigns = detections.filter { det ->
        if (searchFilter != null) {
            searchFilter.matchesSign(det.category)
        } else {
            det.category != VisualSignCategory.ZEBRA_CROSSING
        }
    }
    for (det in filteredSigns.take(3)) {
        val mappedRoi = expandSignRoi(mapRoiForCenterCrop(det.roi, srcAspect, dstAspect), pad + 0.004f)
        if (out.any { roiOverlapRatio(it.regularRoi, mappedRoi) > 0.40f }) continue

        val distSuffix = det.estimatedDistanceM?.takeIf { it.isFinite() && it > 0.3f }?.let {
            " · ${(it * 10f).roundToInt() / 10f}m"
        }.orEmpty()
        val isCritSign = det.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
            det.category == VisualSignCategory.SIGN_NO_ENTRY

        out += SpatialTargetVisualItem(
            id = "det_${det.category.name}",
            regularRoi = mappedRoi,
            cuboid3D = null,
            badgeText = "${shortSignTitleZh(det.category)}$distSuffix",
            risk = if (isCritSign) RiskLevel.CRITICAL else RiskLevel.WARN,
            isCriticalAlert = isCritSign,
            sightBracketColor = if (isCritSign) Color(0xFFFFCBD4) else Color(0xFFFFF8EA),
            foamBright = if (isCritSign) SolclairPalette.foamCoralBright else SolclairPalette.foamIvoryBright,
            foamMid = if (isCritSign) SolclairPalette.foamCoralMid else SolclairPalette.foamIvoryMid,
            foamShadow = if (isCritSign) SolclairPalette.foamCoralShadow else SolclairPalette.foamIvoryShadow,
            clinicalPrimary = if (isCritSign) critClinical else warnClinical,
            clinicalSecondaryRim = critRimClinical,
        )
    }

    // 3. Active Pointing Target
    if (pointingTarget != null && searchFilter == null) {
        val mappedRoi = expandSignRoi(mapRoiForCenterCrop(pointingTarget.roi, srcAspect, dstAspect), pad + 0.004f)
        if (out.none { roiOverlapRatio(it.regularRoi, mappedRoi) > 0.38f }) {
            val hint = pointingTarget.targetLabelHint ?: if (pointingTarget.isLocked) "指向识读" else "指向对焦"
            out += SpatialTargetVisualItem(
                id = "pointing_target",
                regularRoi = mappedRoi,
                cuboid3D = null,
                badgeText = hint,
                risk = RiskLevel.WARN,
                isCriticalAlert = false,
                sightBracketColor = Color(0xFFD8FFF6),
                foamBright = SolclairPalette.foamIvoryBright,
                foamMid = SolclairPalette.foamIvoryMid,
                foamShadow = SolclairPalette.foamIvoryShadow,
                clinicalPrimary = warnClinical,
                clinicalSecondaryRim = critRimClinical,
            )
        }
    }

    return out
}

/**
 * Projects a pixel-aligned 3D obstacle bounding volume `(frontRoi at zNear = distanceM, zFar = distanceM + depthExtentM)`
 * into an 8-vertex 3D perspective cuboid receding toward the street horizon vanishing point.
 */
private fun project3DPerspectiveCuboid(
    frontRoi: Roi,
    distanceM: Float,
    depthExtentM: Float,
    azimuthDeg: Float,
): Projected3DCuboid {
    val k = (distanceM / (distanceM + depthExtentM)).coerceIn(0.77f, 0.86f)
    val midU = (frontRoi.left + frontRoi.right) * 0.5f

    // Street horizon principal vanishing X (with gentle stereo parallax offset if dead-center so 3D side depth is always legible)
    val vpU = when {
        abs(midU - 0.50f) < 0.07f -> if (azimuthDeg >= 0f) midU - 0.16f else midU + 0.16f
        else -> 0.50f
    }
    val vpGroundV = 0.42f
    val vpCrownV = min(0.39f, frontRoi.top - 0.085f)

    val bLeft = (vpU + (frontRoi.left - vpU) * k).coerceIn(0.03f, 0.96f)
    val bRight = (vpU + (frontRoi.right - vpU) * k).coerceIn(bLeft + 0.04f, 0.97f)
    val bTop = (vpCrownV + (frontRoi.top - vpCrownV) * k).coerceIn(0.11f, frontRoi.top - 0.012f)
    val bBottom = (vpGroundV + (frontRoi.bottom - vpGroundV) * k).coerceIn(bTop + 0.08f, frontRoi.bottom - 0.016f)

    val showRightSide = midU < vpU
    return Projected3DCuboid(
        fTL = NormalizedPoint(frontRoi.left, frontRoi.top),
        fTR = NormalizedPoint(frontRoi.right, frontRoi.top),
        fBR = NormalizedPoint(frontRoi.right, frontRoi.bottom),
        fBL = NormalizedPoint(frontRoi.left, frontRoi.bottom),
        bTL = NormalizedPoint(bLeft, bTop),
        bTR = NormalizedPoint(bRight, bTop),
        bBR = NormalizedPoint(bRight, bBottom),
        bBL = NormalizedPoint(bLeft, bBottom),
        showRightSideFace = showRightSide,
    )
}

private fun simplifyObjectTitleZh(semantic: SemanticClass, rawLabel: String?): String = when {
    semantic == SemanticClass.HUMAN || rawLabel?.contains("行人") == true -> "行人"
    semantic == SemanticClass.STAIRWAY || rawLabel?.contains("台阶") == true -> "台阶"
    semantic == SemanticClass.DOOR -> "门框"
    rawLabel?.contains("车辆") == true || rawLabel?.contains("路障") == true -> "路侧障碍"
    rawLabel?.contains("立柱") == true -> "路侧立柱"
    !rawLabel.isNullOrBlank() -> rawLabel.take(5)
    else -> semantic.displayNameZh
}

private fun shortSignTitleZh(cat: VisualSignCategory): String = when (cat) {
    VisualSignCategory.TRAFFIC_LIGHT_RED -> "红灯"
    VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "绿灯"
    VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "黄灯"
    VisualSignCategory.ZEBRA_CROSSING -> "斑马线"
    VisualSignCategory.SIGN_EMERGENCY_EXIT -> "安全出口"
    VisualSignCategory.SIGN_ACCESSIBLE -> "无障碍"
    VisualSignCategory.SIGN_NO_ENTRY -> "禁止通行"
    VisualSignCategory.SIGN_CAUTION_HAZARD -> "注意警示"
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

/**
 * Ensures 3D obstacles and pedestrians render as upright, object-proportional regular geometric cuboids
 * (`solclair_scheme1a` & `solclair_scheme_1b`) rather than flat squashed horizontal bars at the bottom edge.
 */
private fun normalizeObjectProportionalRoi(
    roi: Roi,
    pad: Float,
    isHuman: Boolean,
    isFoamMode: Boolean,
): Roi {
    // Keep strictly within visible camera frustum [0.138..0.862] of the 1120dp stage backdrop so 3D cuboids never clip
    var l = (roi.left - pad).coerceIn(0.138f, 0.78f)
    var r = (roi.right + pad).coerceIn(l + 0.085f, 0.862f)
    val maxW = if (isHuman) 0.18f else 0.20f
    if (r - l > maxW) {
        val mid = (l + r) * 0.5f
        l = (mid - maxW * 0.5f).coerceIn(0.138f, 0.862f - maxW)
        r = (l + maxW).coerceAtMost(0.862f)
    }

    val b = (roi.bottom + pad).coerceIn(0.42f, 0.77f)
    val minH = if (isHuman) 0.36f else if (isFoamMode) 0.29f else 0.25f
    val rawT = (roi.top - pad).coerceIn(0.18f, b - 0.08f)
    val t = min(rawT, (b - minH).coerceAtLeast(0.20f))
    return Roi(l, t, r, b)
}

private fun expandSignRoi(roi: Roi, pad: Float): Roi {
    val l = (roi.left - pad).coerceIn(0.06f, 0.89f)
    val r = (roi.right + pad).coerceIn(l + 0.045f, 0.94f)
    val t = (roi.top - pad).coerceIn(0.15f, 0.74f)
    val b = (roi.bottom + pad).coerceIn(t + 0.055f, 0.80f)
    return Roi(l, t, r, b)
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
        val mappedV = ((v - cropTop) / visibleSpanV).coerceIn(0.015f, 0.995f)
        NormalizedPoint(u.coerceIn(0.015f, 0.985f), mappedV)
    } else {
        val visibleSpanU = (dstAspect / srcAspect).coerceIn(0.25f, 1.0f)
        val cropLeft = (1f - visibleSpanU) * 0.5f
        val mappedU = ((u - cropLeft) / visibleSpanU).coerceIn(0.015f, 0.985f)
        NormalizedPoint(mappedU, v.coerceIn(0.015f, 0.995f))
    }
}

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
