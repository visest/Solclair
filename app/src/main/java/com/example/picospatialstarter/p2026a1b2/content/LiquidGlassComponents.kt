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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blindassist.contracts.AssistUserTier
import com.blindassist.contracts.ClinicalColorProfile
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.DepthEdgeSegment
import com.blindassist.contracts.ElevationHazardMarker
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.LowVisionSubType
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.PointingTarget
import com.blindassist.contracts.RangefinderReading
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.TargetSearchCategory
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisionImpairmentSimMode
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.WalkableGroundOverlay
import com.blindassist.geometry.ImageSpace
import com.blindassist.feature.enhancement.AttentionFootprint
import com.blindassist.feature.enhancement.GroundFootprint
import com.blindassist.geometry.ReadingPlacement
import com.blindassist.orchestrator.ReadingWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun RgbaColor.toComposeColor(alphaOverride: Float? = null): Color =
    Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), (alphaOverride ?: a).coerceIn(0f, 1f))

/**
 * 见晴 (Solclair) visionOS 2 / iOS 26 Optical Crystal Color Tokens.
 */
object SolclairPalette {
    val horizonAmberCore = Color(0xFFFFEDAA)
    val foamCoralBright = Color(0xFFFFF7ED)
    val foamCoralMid = Color(0xFFFF795C)
    val foamCoralShadow = Color(0xFFBA4734)
    val foamIvoryBright = Color(0xFFFFFEF8)
    val foamIvoryMid = Color(0xFFE6F4FF)
    val foamIvoryShadow = Color(0xFF9FBAD0)
    /** Cloud-shell rims and attention footprints. Teal stays reserved for the walkable corridor. */
    val shellRimIvory = Color(0xFFFFF2B8)
    val shellRimCoral = Color(0xFFFF5C6B)

    val toolInk = Color(0xFFF3F8FF)
    val selectedInk = Color(0xFF0B2234)
    val textSecondary = Color(0xDCF0F6FF)
    val textMuted = Color(0xA8DCE8FA)
    val textChampagne = Color(0xFFFFEFA8)

    val hairline = Color(0x26FFFFFF)
    val goldBadgeDot = Color(0xFFFFD466)
    val mintBadgeDot = Color(0xFF42F5C5)
    val coralBadgeDot = Color(0xFFFF5A72)
}

// Keep the geometry of all three islands in step with the overlay's exclusion zones.
internal object AccessibleOrnament {
    val height = 68.dp
    val modeWidth = 72.dp
    val toolWidth = 62.dp
    val cueHeight = 48.dp
    val lensTop = 92.dp
    val ink = Color(0xFF071322)
    val sun = Color(0xFFFFEA69)
}

internal val ClinicalColorProfile.controlAccent: Color
    get() = when (this) {
        ClinicalColorProfile.YELLOW_ON_BLACK, ClinicalColorProfile.YELLOW_ON_NAVY -> AccessibleOrnament.sun
        ClinicalColorProfile.BLACK_ON_WHITE -> AccessibleOrnament.ink
        else -> biopticTextFgRgba.toComposeColor()
    }

internal fun ClinicalColorProfile.readableGlass(light: Boolean = isLightBackdrop) =
    GlassEffectSpec.DeepContrastSmoke.copy(lightAppearance = light, accessibilityAccent = controlAccent)

enum class LiquidGlassTone {
    REGULAR,
    PROMINENT,
    TINT_MINT,
    TINT_CORAL,
    TINT_SUNLIGHT,
    DEEP_CONTRAST,
}

fun LiquidGlassTone.toGlassSpec(interactive: Boolean = false): GlassEffectSpec = when (this) {
    LiquidGlassTone.REGULAR -> if (interactive) GlassEffectSpec.RegularInteractive else GlassEffectSpec.Regular
    LiquidGlassTone.PROMINENT -> GlassEffectSpec.ProminentLens
    LiquidGlassTone.TINT_MINT -> GlassEffectSpec.tinted(Color(0x2438E8C0), prominent = true, interactive = interactive)
    LiquidGlassTone.TINT_CORAL -> GlassEffectSpec.tinted(Color(0x2CFF5C77), prominent = true, interactive = interactive)
    LiquidGlassTone.TINT_SUNLIGHT -> GlassEffectSpec.tinted(Color(0x28FFE08C), prominent = true, interactive = interactive)
    LiquidGlassTone.DEEP_CONTRAST -> GlassEffectSpec.DeepContrastSmoke.copy(isInteractive = interactive)
}

enum class DockVectorIcon(val labelZh: String) {
    VOICE_MIC("语音指令"),
    RANGE_RULER("测距与通道测宽"),
    NAV_ARROW("步行导航"),
    INSPECT_SIDEBAR("空间检视"),
    MAGNIFIER("双焦点放大镜"),
    PALETTE("切换对比配色"),
    SUBTYPE_SCOPE("切换低视力类型"),
    SEARCH_SPARKLE("切换寻物类别"),
    SPEAKER_WAVE("播报路况"),
    SIM_FILTERS("切换视觉模拟"),
}

/** Shared 24-unit grid. Outlined and filled portions use separate paths. */
private object PrecisionSfVectorPaths {
    private fun path(data: String) = PathParser().parsePathString(data).toPath()
    val capsule by lazy { path("M8.45 5.7 C8.45 1 15.55 1 15.55 5.7 V10.8 C15.55 15.5 8.45 15.5 8.45 10.8 Z") }
    val mic by lazy { path("M5.4 10.6 C5.4 19.3 18.6 19.3 18.6 10.6 M12 17.25 V21.2 M9.4 21.2 H14.6") }
    val ruler by lazy {
        path("M3.25 15.05 L15.05 3.25 Q16.1 2.2 17.15 3.25 L20.75 6.85 Q21.8 7.9 20.75 8.95 L8.95 20.75 Q7.9 21.8 6.85 20.75 L3.25 17.15 Q2.2 16.1 3.25 15.05 Z " +
            "M6 12.3 L8.5 14.8 M9.1 9.2 L10.6 10.7 M12.2 6.1 L14.7 8.6")
    }
    val navArrow: Path by lazy {
        PathParser().parsePathString(
            "M 20.4 3.6 L 13.3 20 Q 12.6 21.6 12 19.8 L 10.3 13.7 L 4.2 12 Q 2.4 11.4 4 10.7 Z",
        ).toPath()
    }
    val sidebarRight: Path by lazy {
        PathParser().parsePathString(
            "M 4 6.5 C 4 5.12 5.12 4 6.5 4 H 17.5 C 18.88 4 20 5.12 20 6.5 V 17.5 C 20 18.88 18.88 20 17.5 20 H 6.5 C 5.12 20 4 18.88 4 17.5 Z " +
                "M 14.8 4.2 V 19.8",
        ).toPath()
    }
    val magnifierPlus: Path by lazy {
        PathParser().parsePathString(
            "M 10.6 4.6 C 13.91 4.6 16.6 7.29 16.6 10.6 C 16.6 13.91 13.91 16.6 10.6 16.6 C 7.29 16.6 4.6 13.91 4.6 10.6 C 4.6 7.29 7.29 4.6 10.6 4.6 Z " +
                "M 15.1 15.1 L 19.8 19.8 M 8.2 10.6 H 13.0 M 10.6 8.2 V 13.0",
        ).toPath()
    }
    val contrastRing: Path by lazy {
        PathParser().parsePathString(
            "M 12 4 C 16.42 4 20 7.58 20 12 C 20 16.42 16.42 20 12 20 C 7.58 20 4 16.42 4 12 C 4 7.58 7.58 4 12 4 Z",
        ).toPath()
    }
    val contrastHalfFill: Path by lazy {
        PathParser().parsePathString(
            "M 12 4 C 7.58 4 4 7.58 4 12 C 4 16.42 7.58 20 12 20 Z",
        ).toPath()
    }
    val eye by lazy {
        path("M1.8 12 C4.9 6.7 8.6 5.1 12 5.1 C15.4 5.1 19.1 6.7 22.2 12 C19.1 17.3 15.4 18.9 12 18.9 C8.6 18.9 4.9 17.3 1.8 12 Z " +
            "M8.5 12 C8.5 7.3 15.5 7.3 15.5 12 C15.5 16.7 8.5 16.7 8.5 12 Z")
    }
    val sparkle by lazy {
        path("M10.4 3.8 C11.5 10.1 12.7 11.25 18.1 12.5 C12.7 13.8 11.5 15 10.4 21.1 C9.2 15 8.1 13.8 2.6 12.5 C8.1 11.25 9.2 10.1 10.4 3.8 Z " +
            "M18.4 2.45 V8.45 M15.4 5.45 H21.4")
    }
    val waveform: Path by lazy {
        PathParser().parsePathString(
            "M 4.5 10.2 V 13.8 M 8.2 6.8 V 17.2 M 12 3.8 V 20.2 M 15.8 7.4 V 16.6 M 19.5 10.2 V 13.8",
        ).toPath()
    }
    val cameraFilters: Path by lazy {
        PathParser().parsePathString(
            "M 12 4.3 C 14.43 4.3 16.4 6.27 16.4 8.7 C 16.4 11.13 14.43 13.1 12 13.1 C 9.57 13.1 7.6 11.13 7.6 8.7 C 7.6 6.27 9.57 4.3 12 4.3 Z " +
                "M 8.7 10.6 C 11.13 10.6 13.1 12.57 13.1 15.0 C 13.1 17.43 11.13 19.4 8.7 19.4 C 6.27 19.4 4.3 17.43 4.3 15.0 C 4.3 12.57 6.27 10.6 8.7 10.6 Z " +
                "M 15.3 10.6 C 17.73 10.6 19.7 12.57 19.7 15.0 C 19.7 17.43 17.73 19.4 15.3 19.4 C 12.87 19.4 10.9 17.43 10.9 15.0 C 10.9 12.57 12.87 10.6 15.3 10.6 Z",
        ).toPath()
    }
}

@Composable
fun VectorDropletGlyph(
    icon: DockVectorIcon,
    tint: Color,
    modifier: Modifier = Modifier.size(21.dp),
    strong: Boolean = false,
) {
    Canvas(modifier = modifier) {
        val scaleFactor = min(size.width, size.height) / 24f
        val strokeIn24 = if (strong) 2.16f else 1.78f
        val stroke = Stroke(width = strokeIn24, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = Offset.Zero) {
            when (icon) {
                DockVectorIcon.VOICE_MIC -> {
                    drawPath(PrecisionSfVectorPaths.capsule, tint)
                    drawPath(PrecisionSfVectorPaths.mic, tint, style = stroke)
                }
                DockVectorIcon.RANGE_RULER -> drawPath(PrecisionSfVectorPaths.ruler, tint, style = stroke)
                DockVectorIcon.NAV_ARROW -> drawPath(PrecisionSfVectorPaths.navArrow, tint, style = stroke)
                DockVectorIcon.INSPECT_SIDEBAR -> drawPath(PrecisionSfVectorPaths.sidebarRight, tint, style = stroke)
                DockVectorIcon.MAGNIFIER -> drawPath(PrecisionSfVectorPaths.magnifierPlus, tint, style = stroke)
                DockVectorIcon.PALETTE -> {
                    drawPath(PrecisionSfVectorPaths.contrastRing, tint, style = stroke)
                    drawPath(PrecisionSfVectorPaths.contrastHalfFill, tint.copy(alpha = 0.85f))
                }
                DockVectorIcon.SUBTYPE_SCOPE -> drawPath(PrecisionSfVectorPaths.eye, tint, style = stroke)
                DockVectorIcon.SEARCH_SPARKLE -> drawPath(PrecisionSfVectorPaths.sparkle, tint, style = stroke)
                DockVectorIcon.SPEAKER_WAVE -> drawPath(PrecisionSfVectorPaths.waveform, tint, style = stroke)
                DockVectorIcon.SIM_FILTERS -> drawPath(PrecisionSfVectorPaths.cameraFilters, tint, style = stroke)
            }
        }
    }
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    tone: LiquidGlassTone = LiquidGlassTone.REGULAR,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.glassEffect(
            spec = tone.toGlassSpec(interactive = false),
            cornerRadius = cornerRadius,
        ),
        contentAlignment = contentAlignment,
        content = content,
    )
}

@Composable
fun SheetInlineActionChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    quiet: Boolean = false,
    emphasized: Boolean = false,
    textStyle: TextStyle = PicoTheme.typography.labelSmall,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 5.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val surface = when {
        emphasized -> Color(0xD8C2FFF0)
        selected -> Color(0xDCF0F7FF)
        quiet -> Color.Transparent
        else -> Color(0x17FFFFFF)
    }
    val chipMod = modifier.clip(RoundedCornerShape(18.dp)).background(surface)
    Box(
        modifier = chipMod
            .semantics { this.selected = selected }
            .spatialHoverEffect()
            .clickable(
                role = Role.Button,
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = if (selected || emphasized) textStyle.copy(fontWeight = FontWeight.SemiBold)
                else textStyle.copy(fontWeight = FontWeight.Medium).withLiquidGlassShadow(),
            color = if (selected || emphasized) SolclairPalette.selectedInk else Color.White,
        )
    }
}

/** Icon actions keep a stable hit area as the active state changes. */
@Composable
fun IconOnlyGlassToolButton(
    icon: DockVectorIcon,
    onClick: () -> Unit,
    selected: Boolean = false,
    badgeText: String? = null,
    activeDotColor: Color = SolclairPalette.mintBadgeDot,
    label: String = icon.labelZh,
    caption: String? = null,
    controllerFocused: Boolean = false,
    accessibleProfile: ClinicalColorProfile? = null,
) {
    val accessible = accessibleProfile != null
    val interaction = remember { MutableInteractionSource() }
    val lightDock = LocalOpticalGlassBackdrop.current.lightDock
    val description = if (badgeText == null) label else "$label，$badgeText"
    val focusRingColor = when {
        accessibleProfile?.isLightBackdrop == true -> AccessibleOrnament.ink
        accessibleProfile != null -> accessibleProfile.controlAccent
        else -> SolclairPalette.mintBadgeDot
    }
    val glyphTint = when {
        accessibleProfile?.isLightBackdrop == true -> AccessibleOrnament.ink
        accessibleProfile != null && (selected || controllerFocused) -> accessibleProfile.controlAccent
        accessible -> Color.White
        lightDock -> SolclairPalette.selectedInk
        selected || controllerFocused -> Color.White
        else -> SolclairPalette.toolInk
    }
    Box(
        modifier = Modifier
            .size(
                width = when {
                    accessible -> AccessibleOrnament.toolWidth
                    caption != null -> 48.dp
                    else -> 38.dp
                },
                height = if (accessible) AccessibleOrnament.height - 6.dp else 40.dp,
            )
            .clip(RoundedCornerShape(if (accessible) 28.dp else 18.dp))
            .then(
                if (controllerFocused) {
                    Modifier
                        .background(focusRingColor.copy(alpha = if (accessible) 0.22f else 0.16f))
                        .border(
                            width = if (accessible) 3.dp else 2.dp,
                            color = focusRingColor,
                            shape = RoundedCornerShape(if (accessible) 28.dp else 18.dp),
                        )
                } else Modifier,
            )
            .semantics {
                contentDescription = description
                this.selected = selected
            }
            .spatialHoverEffect()
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (caption != null && !accessible) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                VectorDropletGlyph(
                    icon = icon,
                    tint = glyphTint,
                    modifier = Modifier.size(16.5.dp),
                    strong = selected || controllerFocused,
                )
                Text(
                    text = caption,
                    style = PicoTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    ).let { if (lightDock) it else it.withLiquidGlassShadow() },
                    color = glyphTint,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        } else {
            VectorDropletGlyph(
                icon = icon,
                tint = glyphTint,
                modifier = Modifier.size(if (accessible) 32.dp else 21.dp),
                strong = accessible || controllerFocused,
            )
        }
        if (selected && (caption == null || accessible)) {
            val marker = accessibleProfile?.controlAccent ?: if (lightDock) Color(0xFF007866) else activeDotColor
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = if (accessible) 5.dp else 3.dp)
                    .size(if (accessible) 18.dp else 3.5.dp, if (accessible) 4.5.dp else 3.5.dp)
                    .background(marker, CircleShape),
            )
        }
    }
}

/** Camera-space basis for the measured box. Local +Z points from the near face into the scene. */
internal data class Projected3DCuboid(
    val half: Vec3,
    val eye: Vec3,
    val right: Vec3,
    val down: Vec3,
    val principal: Offset,
    val focal: Offset,
    val endInsets: Offset,
    val corners: List<Offset>,
) {
    val bounds = Rect(
        corners.minOf { it.x }, corners.minOf { it.y },
        corners.maxOf { it.x }, corners.maxOf { it.y },
    )
}

/**
 * Projects the eight world-space corners of [hazard] directly through [view] (`rangeView`) so
 * sighted cuboids align with the true camera perspective and street vanishing point.
 */
private fun projectTrue3DCuboid(
    view: ImageProjection,
    roi: Roi,
    hazard: Hazard,
    srcAspect: Float,
    dstAspect: Float,
    unclippedBase: Float = roi.bottom,
): Projected3DCuboid? {
    val sx = hazard.size.x.coerceAtLeast(0.12f)
    val sy = hazard.size.y.coerceAtLeast(0.12f)
    val sz = hazard.size.z.coerceIn(0.12f, 2.2f)
    val half = Vec3(sx * 0.5f, sy * 0.5f, sz * 0.5f)
    val c = hazard.worldPosition
    val eyeWorld = view.pose.position
    val frontZ = if (eyeWorld.z >= c.z) half.z else -half.z
    val rawPts = ArrayList<Offset>(8)
    for (i in 0 until 8) {
        val wx = c.x + if (i % 4 == 0 || i % 4 == 3) -half.x else half.x
        val wy = c.y + if (i % 4 < 2) half.y else -half.y
        val wz = c.z + if (i < 4) frontZ else -frontZ
        val pt = ImageSpace.panelPoint(view, Vec3(wx, wy, wz), srcAspect, dstAspect) ?: return null
        rawPts += Offset(pt.u, pt.v)
    }
    val minX = rawPts.minOf { it.x }
    val maxX = rawPts.maxOf { it.x }
    val minY = rawPts.minOf { it.y }
    val maxY = rawPts.maxOf { it.y }
    val spanX = maxX - minX
    val spanY = maxY - minY
    if (spanX < 0.004f || spanY < 0.006f) return null
    val targetBottom = max(roi.top + 0.01f, unclippedBase)
    // Register minor IMU pitch/crop drift to the observed footprint while preserving perspective convergence.
    val corners = rawPts.map { p ->
        Offset(
            x = roi.left + (p.x - minX) * (roi.right - roi.left) / spanX,
            y = roi.top + (p.y - minY) * (targetBottom - roi.top) / spanY,
        )
    }
    val eyeRel = Vec3(
        eyeWorld.x - c.x,
        c.y - eyeWorld.y,
        -max(0.35f, hazard.distanceM + half.z),
    )
    return Projected3DCuboid(
        half = half,
        eye = eyeRel,
        right = Vec3(1f, 0f, 0f),
        down = Vec3(0f, 1f, 0f),
        principal = Offset(view.cx, view.cy),
        focal = Offset(view.fx, view.fy),
        endInsets = Offset.Zero,
        corners = corners,
    )
}

private data class EdgeClippedTargetCue(
    val isLeft: Boolean,
    val panelV: Float,
    val text: String,
    val dotColor: Color,
    val arrowColor: Color,
)

private fun buildEdgeClippedCues(
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    srcAspect: Float,
    dstAspect: Float,
    isFoamMode: Boolean,
    clinicalProfile: ClinicalColorProfile,
): List<EdgeClippedTargetCue> {
    val cues = ArrayList<EdgeClippedTargetCue>(2)
    var hasLeft = false
    var hasRight = false
    val arrowWarn = if (isFoamMode && clinicalProfile != ClinicalColorProfile.YELLOW_ON_BLACK) {
        clinicalProfile.warnRgba.toComposeColor()
    } else SolclairPalette.shellRimIvory
    val arrowCrit = if (isFoamMode && clinicalProfile != ClinicalColorProfile.YELLOW_ON_BLACK) {
        clinicalProfile.criticalPrimaryRgba.toComposeColor()
    } else SolclairPalette.shellRimCoral

    val sortedHazards = hazards
        .filter {
            it.risk == RiskLevel.CRITICAL || it.risk == RiskLevel.WARN ||
                (it.semantic == SemanticClass.HUMAN && it.distanceM <= 4.0f)
        }
        .sortedWith(compareByDescending<Hazard> { it.risk == RiskLevel.CRITICAL }.thenBy { it.distanceM })

    for (hz in sortedHazards) {
        if (hasLeft && hasRight) break
        val raw = hz.imageRoi
        val mapped = raw?.let { mapRoiForCenterCrop(it, srcAspect, dstAspect) }
        val clippedLeft = when {
            mapped != null -> mapped.left <= 0.008f && mapped.right <= 0.16f
            else -> hz.azimuthDeg <= -25f && hz.distanceM <= 3.2f
        }
        val clippedRight = when {
            mapped != null -> mapped.right >= 0.992f && mapped.left >= 0.84f
            else -> hz.azimuthDeg >= 25f && hz.distanceM <= 3.2f
        }
        if (!clippedLeft && !clippedRight) continue
        if (clippedLeft && hasLeft || clippedRight && hasRight) continue
        val sideZh = if (clippedLeft) "左侧" else "右侧"
        val title = simplifyObjectTitleZh(hz.semantic, hz.label)
        val distStr = "${(hz.distanceM * 10f).roundToInt() / 10f} m"
        val crit = hz.risk == RiskLevel.CRITICAL || hz.distanceM <= 1.85f
        val v = mapped?.let { ((it.top + it.bottom) * 0.5f).coerceIn(0.24f, 0.78f) } ?: 0.52f
        cues += EdgeClippedTargetCue(
            isLeft = clippedLeft,
            panelV = v,
            text = "$sideZh $title $distStr",
            dotColor = if (crit) SolclairPalette.coralBadgeDot else SolclairPalette.mintBadgeDot,
            arrowColor = if (crit) arrowCrit else arrowWarn,
        )
        if (clippedLeft) hasLeft = true else hasRight = true
    }

    for (det in detections.filter { it.category.isTrafficSignal }) {
        if (hasLeft && hasRight) break
        val mapped = mapRoiForCenterCrop(det.roi, srcAspect, dstAspect)
        val clippedLeft = mapped.left <= 0.008f && mapped.right <= 0.14f
        val clippedRight = mapped.right >= 0.992f && mapped.left >= 0.86f
        if (!clippedLeft && !clippedRight) continue
        if (clippedLeft && hasLeft || clippedRight && hasRight) continue
        val sideZh = if (clippedLeft) "左侧" else "右侧"
        val dist = det.estimatedDistanceM?.takeIf { it.isFinite() && it > 0.3f }
            ?.let { " ${(it * 10f).roundToInt() / 10f} m" }.orEmpty()
        val crit = det.category == VisualSignCategory.TRAFFIC_LIGHT_RED
        cues += EdgeClippedTargetCue(
            isLeft = clippedLeft,
            panelV = ((mapped.top + mapped.bottom) * 0.5f).coerceIn(0.22f, 0.74f),
            text = "$sideZh ${shortSignTitleZh(det.category)}$dist",
            dotColor = if (crit) SolclairPalette.coralBadgeDot else SolclairPalette.mintBadgeDot,
            arrowColor = if (crit) arrowCrit else arrowWarn,
        )
        if (clippedLeft) hasLeft = true else hasRight = true
    }
    return cues
}

/** Project all eight corners with one pinhole camera. The two scale factors register the
 *  projection to the cropped detector footprint. Camera position and all three axes are
 *  also sent to the volume shader so the overlays agree at every depth.
 */
private fun project3DPerspectiveCuboid(
    roi: Roi, hazard: Hazard, measuredBody: TargetSilhouette? = null, unclippedBase: Float = roi.bottom,
): Projected3DCuboid {
    val sx = hazard.size.x.coerceAtLeast(0.12f)
    val sy = hazard.size.y.coerceAtLeast(0.12f)
    val sz = hazard.size.z.coerceIn(0.12f, 2.2f)
    val half = Vec3(sx * 0.5f, sy * 0.5f, sz * 0.5f)
    val range = hazard.distanceM.coerceAtLeast(0.35f) + half.z
    // A close person's lower body often leaves the camera. An image crop must not
    // become the bottom face, or we artificially converge the hands and feet.
    val clippedBody = measuredBody != null && unclippedBase > 1f
    val yaw = ((if (clippedBody) .115f else .19f) - hazard.azimuthDeg * (PI / 180.0).toFloat()).coerceIn(-.55f, .55f)
    val nominalPitch = (atan2((1.60f - half.y).coerceAtLeast(0.15f), range) + 0.201f).coerceAtMost(0.53f)
    val pitch = if (measuredBody == null) nominalPitch else {
        // Limit perspective convergence by the spare width in every measured body band.
        val radius = (roi.right - roi.left) * .5f
        val center = (roi.left + roi.right) * .5f
        val slack = (1..7).minOf { i ->
            val span = max(center - measuredBody.left[i], measuredBody.right[i] - center)
            ((radius - span) / radius - .03f) * 8f / (i + .5f)
        }.coerceIn(.025f, .32f)
        min(nominalPitch, min(if (clippedBody) .105f else .25f, atan2(slack * range, sy)))
    }
    val cy = cos(yaw)
    val syaw = sin(yaw)
    val cp = cos(pitch)
    val sp = sin(pitch)
    val right = Vec3(cy, 0f, syaw)
    val down = Vec3(syaw * sp, cp, -cy * sp)
    val forward = Vec3(-syaw * cp, sp, cy * cp)
    val z = max(range, abs(forward.x) * half.x + sp * half.y + forward.z * half.z + 0.24f)
    val eye = Vec3(-forward.x * z, -forward.y * z, -forward.z * z)
    val plane = List(8) { i ->
        val x = if (i % 4 == 0 || i % 4 == 3) -half.x else half.x
        val y = if (i % 4 < 2) -half.y else half.y
        val depth = if (i < 4) -half.z else half.z
        val invZ = 1f / (z + x * forward.x + y * forward.y + depth * forward.z)
        Offset(
            (x * right.x + depth * right.z) * invZ,
            (x * down.x + y * down.y + depth * down.z) * invZ,
        )
    }
    val left = plane.minOf { it.x }
    val top = plane.minOf { it.y }
    val fx = (roi.right - roi.left) / (plane.maxOf { it.x } - left).coerceAtLeast(0.001f)
    val fy = (unclippedBase - roi.top) / (plane.maxOf { it.y } - top).coerceAtLeast(0.001f)
    val principal = Offset(roi.left - left * fx, roi.top - top * fy)
    // DepthSpaceProjector publishes eight pairs of flanks plus crown and base.
    // Keep one convex block. Only the two end slopes may follow narrower bands.
    val contour = hazard.contourPolygon
    val insets = if (contour.size == 18) {
        fun span(row: Int) = abs(contour[1 + row].u - contour[17 - row].u)
        val width = (1..6).maxOf(::span).coerceAtLeast(0.001f)
        val topInset = (1f - span(0) / width).coerceIn(0f, 0.26f)
        val baseInset = if (clippedBody) 0f else (1f - span(7) / width).coerceIn(0f, 0.14f)
        Offset(topInset * half.x, baseInset * half.x)
    } else Offset.Zero
    return Projected3DCuboid(
        half, eye, right, down, principal, Offset(fx, fy), insets,
        plane.map { principal + Offset(it.x * fx, it.y * fy) },
    )
}

/** Left and right silhouette intersections at eight heights. Empty or mesh-only contours
 *  use the bounds. These are used for exposure only, never to derive a new detection. */
internal data class TargetSilhouette(val left: FloatArray, val right: FloatArray)

private fun targetSilhouette(points: List<NormalizedPoint>, bounds: Roi, pedestrian: Boolean = false): TargetSilhouette {
    val left = FloatArray(8) { bounds.left }
    val right = FloatArray(8) { bounds.right }
    if (points.size >= 3) {
        val top = points.minOf { it.v }
        val bottom = points.maxOf { it.v }
        for (index in 0..7) {
            val v = top + (index + 0.5f) * (bottom - top) / 8f
            var lo = Float.POSITIVE_INFINITY
            var hi = Float.NEGATIVE_INFINITY
            var prev = points.last()
            for (p in points) {
                if ((p.v > v) != (prev.v > v)) {
                    val u = prev.u + (p.u - prev.u) * (v - prev.v) / (p.v - prev.v)
                    lo = min(lo, u)
                    hi = max(hi, u)
                }
                prev = p
            }
            if (hi > lo) {
                left[index] = lo
                right[index] = hi
            }
        }
    }
    // Undo the depth cluster’s safety padding for the exposure mask only. The geometry
    // stays at the measured bounds. A softer falloff keeps sky out of the head region.
    if (pedestrian && points.size != 18) {
        for (i in 0..7) {
            val center = (left[i] + right[i])*0.5f
            val width = (right[i]-left[i])*0.5f
            val limit = (bounds.right-bounds.left) * when (i) {
                0 -> 0.22f
                1 -> 0.41f
                in 2..4 -> 0.48f
                else -> 0.36f
            }
            val radius = min(width, limit)
            left[i] = center - radius
            right[i] = center + radius
        }
    }
    return TargetSilhouette(left, right)
}

private data class SpatialTargetVisualItem(
    val id: String,
    val regularRoi: Roi,
    val cuboid3D: Projected3DCuboid?,
    val badgeText: String,
    val distanceM: Float,
    val silhouette: TargetSilhouette,
    val risk: RiskLevel,
    val isCriticalAlert: Boolean,
    val sightPrismColor: Color,
    val foamBright: Color,
    val foamMid: Color,
    val foamShadow: Color,
    val clinicalPrimary: Color,
    /** Floor footprint once the target needs attention; null otherwise. */
    val footprint: GroundFootprint? = null,
    val widthM: Float = 0f,
    val hasContour: Boolean = false,
    /** Measured box in camera image coordinates, for the depth-traced shell. */
    val imageRoi: Roi? = null,
    /** Grounded pedestrians: the image height of the lowest 25 cm that the depth cluster drops. */
    val imageFeet: Float = 0f,
)

internal fun ElevationHazardMarker.heightText(): String {
    val prefix = if (id == "elev_curb_crosswalk") "约 " else ""
    return "$prefix${abs(heightDeltaCm)} cm"
}

private data class MappedElevationStrip(
    val marker: ElevationHazardMarker,
    val left: NormalizedPoint,
    val right: NormalizedPoint,
)

private val minifiedWidth = 320.dp
private val minifiedHeight = 184.dp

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
    passthroughVeil: Color = Color.Transparent,
    sourceFrameAspect: Float = 4f / 3f,
    topCueBounds: Rect = Rect.Zero,
    occludedLeftCalloutOpen: Boolean = false,
    occludedRightDrawerOpen: Boolean = false,
    occludedBiopticOpen: Boolean = false,
    readingWindow: ReadingWindow? = null,
    readingPixels: ImageBitmap? = null,
    zoom: Int = 4,
    worldGeometry: Boolean = false,
    rangeView: ImageProjection? = null,
    cameraHazards: List<Hazard> = hazards,
    cameraSigns: List<Salient2DDetection> = detections,
    /** Replay depth matching the drawn frame; traces the cloud shell. Null on hardware. */
    shellDepth: DepthFrame? = null,
    modifier: Modifier = Modifier,
) {
    val isFoamBlockMode = userTier == AssistUserTier.LOW_VISION || userTier == AssistUserTier.SEVERE_DARK
    val backdrop = LocalOpticalGlassBackdrop.current
    val agslPipeline = rememberAgslGlassPipeline()
    var overlayOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                overlayOriginInRoot = coords.boundsInRoot().topLeft
            },
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val dstAspect = (widthPx / heightPx).coerceIn(1.0f, 2.4f)

        val safeSideInsetPx = with(density) { 166.dp.toPx() }
        val safeRightLimitPx = if (occludedRightDrawerOpen) {
            (widthPx - with(density) { 456.dp.toPx() }).coerceAtLeast(safeSideInsetPx + 120f)
        } else {
            (widthPx - safeSideInsetPx).coerceAtLeast(safeSideInsetPx + 120f)
        }
        val safeTopInsetPx = with(density) { (if (isFoamBlockMode) 34.dp else 74.dp).toPx() }
        val safeBottomLimitPx = (heightPx - with(density) { (if (isFoamBlockMode) 40.dp else 94.dp).toPx() }).coerceAtLeast(safeTopInsetPx + 80f)

        val biopticRectPx = if (occludedBiopticOpen) {
            val bw = with(density) { 304.dp.toPx() }
            val bh = with(density) { 174.dp.toPx() }
            val shiftPx = if (lowVisionSubType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) {
                with(density) { 185.dp.toPx() }
            } else {
                0f
            }
            val bl = widthPx * 0.5f - bw * 0.5f + shiftPx
            val bt = with(density) { AccessibleOrnament.lensTop.toPx() }
            Rect(bl, bt, bl + bw, bt + bh)
        } else {
            null
        }

        val targetItems = remember(
            hazards,
            detections,
            pointingTarget,
            rangeView,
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
                rangeView = rangeView,
                srcAspect = sourceFrameAspect,
                dstAspect = dstAspect,
                isFoamBlockMode = isFoamBlockMode,
                clinicalProfile = clinicalProfile,
                searchFilter = targetSearchCategory,
            )
        }

        val edgeCues = remember(
            hazards,
            detections,
            sourceFrameAspect,
            dstAspect,
            isFoamBlockMode,
            clinicalProfile,
        ) {
            buildEdgeClippedCues(
                hazards = hazards,
                detections = detections,
                srcAspect = sourceFrameAspect,
                dstAspect = dstAspect,
                isFoamMode = isFoamBlockMode,
                clinicalProfile = clinicalProfile,
            )
        }

        val ground = remember(walkableOverlay, targetSearchCategory, sourceFrameAspect, dstAspect, widthPx, heightPx) {
            if (walkableOverlay?.isVisible == true) {
                walkableOverlay.polygon.map {
                    val p = mapUvForCenterCrop(it.u, it.v, sourceFrameAspect, dstAspect)
                    Offset(p.u * widthPx, p.v * heightPx)
                }
            } else emptyList()
        }

        val mappedElevations = remember(elevationMarkers, sourceFrameAspect, dstAspect, targetSearchCategory) {
            elevationMarkers.sortedBy { it.distanceM }.take(2).mapNotNull { marker ->
                val a = mapUvForCenterCrop(marker.leftPoint.u, marker.leftPoint.v, sourceFrameAspect, dstAspect)
                val b = mapUvForCenterCrop(marker.rightPoint.u, marker.rightPoint.v, sourceFrameAspect, dstAspect)
                if (abs(b.u-a.u) <= 0.002f || min(a.v,b.v) >= 0.995f) null
                else MappedElevationStrip(marker, if (a.u < b.u) a else b, if (a.u < b.u) b else a)
            }
        }

        val foreground = remember(targetItems, widthPx, heightPx) {
            Path().apply {
                for (item in targetItems) {
                    if (item.cuboid3D == null) continue
                    val r = item.regularRoi
                    val outline = item.silhouette
                    fun row(i: Int) = (r.top + (r.bottom-r.top)*(i+0.5f)/8f)*heightPx
                    moveTo(outline.left[0]*widthPx, r.top*heightPx)
                    for (i in 0..7) lineTo(outline.left[i]*widthPx, row(i))
                    lineTo(outline.left[7]*widthPx, r.bottom*heightPx)
                    lineTo(outline.right[7]*widthPx, r.bottom*heightPx)
                    for (i in 7 downTo 0) lineTo(outline.right[i]*widthPx, row(i))
                    lineTo(outline.right[0]*widthPx, r.top*heightPx)
                    close()
                }
            }
        }
        // The compositor owns live passthrough pixels. Leave openings in the tint so
        // targets stay visible without copying or reading back the headset camera.
        val openings = remember(foreground, targetItems, passthroughVeil) {
            if (passthroughVeil.alpha > 0.01f) Path().apply {
                addPath(foreground)
                for (item in targetItems) {
                    if (item.cuboid3D != null) continue
                    val r = item.regularRoi
                    val rect = Rect(r.left*widthPx, r.top*heightPx, r.right*widthPx, r.bottom*heightPx)
                    addRoundRect(RoundRect(rect, CornerRadius(rect.minDimension*0.24f)))
                }
            } else null
        }
        val stopAtBoundary = walkableOverlay?.isStopBeforeRedOrDrop == true ||
            detections.any { it.category == VisualSignCategory.TRAFFIC_LIGHT_RED } ||
            elevationMarkers.any { it.isDropOff }
        val mappedDepthEdges = remember(
            depthEdgeSegments,
            mappedElevations,
            targetItems,
            sourceFrameAspect,
            dstAspect,
            isFoamBlockMode,
            targetSearchCategory,
        ) {
            if (!isFoamBlockMode || mappedElevations.isNotEmpty()) {
                emptyList()
            } else {
                depthEdgeSegments
                    .map { seg ->
                        seg.copy(
                            start = mapUvForCenterCrop(seg.start.u, seg.start.v, sourceFrameAspect, dstAspect),
                            end = mapUvForCenterCrop(seg.end.u, seg.end.v, sourceFrameAspect, dstAspect),
                        )
                    }
                    .filter { seg ->
                        val midV = (seg.start.v + seg.end.v) * 0.5f
                        val midU = (seg.start.u + seg.end.u) * 0.5f
                        val dx = abs(seg.end.u - seg.start.u)
                        val dy = abs(seg.end.v - seg.start.v)
                        val insideAnyCuboid = targetItems.any { item ->
                            midU in (item.regularRoi.left - 0.03f)..(item.regularRoi.right + 0.03f) &&
                                midV in (item.regularRoi.top - 0.03f)..(item.regularRoi.bottom + 0.03f)
                        }
                        !insideAnyCuboid &&
                            midV in 0.67f..0.78f &&
                            seg.start.u in 0.30f..0.70f &&
                            seg.end.u in 0.30f..0.70f &&
                            dx in 0.06f..0.16f &&
                            dy <= 0.022f
                    }
                    .take(3)
            }
        }

        if (openings != null) {
            // Feather just the veil. The independent passthrough image stays in focus.
            Canvas(modifier = Modifier.fillMaxSize().blur(7.dp)) {
                clipPath(openings, ClipOp.Difference) { drawRect(passthroughVeil) }
            }
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // The sampled solid replaces the floor at each ray hit. A second silhouette
            // cutout would leave an angular notch under its rounded base.
            fun DrawScope.floorLighting() {
                if (ground.isNotEmpty()) {
                    drawGroundLight(
                        agslPipeline, backdrop, ground, stopAtBoundary,
                        isFoamBlockMode, isFoamBlockMode && clinicalProfile.isLightBackdrop,
                    )
                }
                for (strip in mappedElevations) {
                    drawLuminousCurbHorizonRibbon(strip, w, h, isFoamBlockMode, clinicalProfile)
                }
            }

            if (isFoamBlockMode && backdrop.sharpAndroidBitmap != null && agslPipeline.crystalShader != null) {
                floorLighting()
            } else {
                clipPath(foreground, ClipOp.Difference) { floorLighting() }
            }

            if (mappedDepthEdges.isNotEmpty()) {
                drawDepthDiscontinuityStructureEdges(
                    edges = mappedDepthEdges,
                    w = w,
                    h = h,
                    profile = clinicalProfile,
                    pulseBright = slowPulseBrightPhase,
                )
            }

            // Attention footprints lie on the floor, under every shell.
            val footprintGeo = HashMap<String, Pair<CloudShell.FootprintGeometry, Color>>()
            if (!worldGeometry) {
                val minRadius = 14.dp.toPx()
                for (item in targetItems) {
                    val fp = item.footprint ?: continue
                    val geo = CloudShell.footprintGeometry(
                        fp, item.silhouette, item.regularRoi, rangeView, sourceFrameAspect, dstAspect, w, h, minRadius,
                    ) ?: continue
                    val color = when {
                        isFoamBlockMode && clinicalProfile != ClinicalColorProfile.YELLOW_ON_BLACK -> item.clinicalPrimary
                        item.isCriticalAlert -> SolclairPalette.shellRimCoral
                        isFoamBlockMode -> SolclairPalette.shellRimIvory
                        else -> Color(0xFFFFFBF2)
                    }
                    footprintGeo[item.id] = geo to color
                    with(CloudShell) { drawFootprint(geo, fp.emphasis, color) }
                }
            }

            // Composite back to front. The solid and sighted wireframe share the same 3D transform.
            for (item in targetItems.sortedByDescending { it.distanceM }) {
                val roi = item.regularRoi
                val bounds = Rect(roi.left*w, roi.top*h, roi.right*w, roi.bottom*h)
                val box = item.cuboid3D
                // Hardware cuboids are already world-locked ECS geometry with binocular disparity.
                if (worldGeometry && box != null) continue
                var filled = false
                if (isFoamBlockMode) {
                    val standard = clinicalProfile == ClinicalColorProfile.YELLOW_ON_BLACK
                    val core = item.clinicalPrimary
                    val shadowCore = Color(core.red*0.63f, core.green*0.63f, core.blue*0.63f)
                    if (box != null && item.hasContour) {
                        val pxPerM = bounds.width / item.widthM.coerceAtLeast(0.2f)
                        val pad = (CloudShell.PAD_M * pxPerM).coerceIn(6.dp.toPx(), 22.dp.toPx())
                        val trace = item.imageRoi?.let { imageRoi ->
                            shellDepth?.let {
                                CloudShell.depthPath(it, imageRoi, sourceFrameAspect, dstAspect, w, h, pad, item.imageFeet)
                            }
                        }
                        val shell = trace?.path ?: CloudShell.path(item.silhouette, roi, w, h, pad)
                        with(CloudShell) {
                            drawShell(
                                pipeline = agslPipeline, backdrop = backdrop, viewOriginInRoot = overlayOriginInRoot,
                                shell = shell, box = box, depthM = trace?.depthM,
                                bright = if (standard) item.foamBright else core,
                                mid = if (standard) item.foamMid else core,
                                shadow = if (standard) item.foamShadow else shadowCore,
                                rim = when {
                                    !standard -> core
                                    item.isCriticalAlert -> SolclairPalette.shellRimCoral
                                    else -> SolclairPalette.shellRimIvory
                                },
                                critical = item.isCriticalAlert,
                                dimPhase = !slowPulseBrightPhase,
                                emphasis = item.footprint?.emphasis ?: 0f,
                            )
                        }
                        filled = true
                    } else filled = drawCrystalVolume(
                        pipeline = agslPipeline, backdrop = backdrop, viewOriginInRoot = overlayOriginInRoot,
                        bounds = bounds, box = box,
                        crystalBright = if (standard) item.foamBright else core,
                        crystalMid = if (standard) item.foamMid else core,
                        crystalShadow = if (standard) item.foamShadow else shadowCore,
                        pulseGain = if (item.isCriticalAlert && !slowPulseBrightPhase) 0.86f else 1.0f,
                    )
                }
                if (box != null) {
                    if (!filled) drawSpatialGlass3DPrismCuboid(item, box, w, h, isFoamBlockMode,
                        clinicalProfile.takeIf { isFoamBlockMode })
                } else if (!filled) {
                    drawDelicateOpticalBrackets(item, w, h)
                }
                footprintGeo[item.id]?.let { (geo, color) ->
                    with(CloudShell) { drawFootprint(geo, item.footprint?.emphasis ?: 0f, color, front = true) }
                }
            }

            // 4. Sighted Rangefinder Aim Reticle & Two-Point Passage Width Endpoints
            if (userTier == AssistUserTier.SIGHTED && rangefinder.enabled) {
                val aimPt = mapUvForCenterCrop(rangefinder.aimU, rangefinder.aimV, sourceFrameAspect, dstAspect)
                val rcx = (aimPt.u * w).coerceIn(safeSideInsetPx + 24f, safeRightLimitPx - 24f)
                val rcy = (aimPt.v * h).coerceIn(safeTopInsetPx + 24f, safeBottomLimitPx - 24f)
                val ringR = 11.5.dp.toPx()
                val tickInner = 5.5.dp.toPx()
                val tickOuter = 16.5.dp.toPx()
                drawCircle(color = Color(0x66000000), radius = ringR, center = Offset(rcx, rcy), style = Stroke(3.2.dp.toPx()))
                drawCircle(color = Color.White, radius = ringR, center = Offset(rcx, rcy), style = Stroke(1.35.dp.toPx()))
                for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
                    drawLine(
                        color = Color(0x66000000),
                        start = Offset(rcx + dx * tickInner, rcy + dy * tickInner),
                        end = Offset(rcx + dx * tickOuter, rcy + dy * tickOuter),
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(rcx + dx * tickInner, rcy + dy * tickInner),
                        end = Offset(rcx + dx * tickOuter, rcy + dy * tickOuter),
                        strokeWidth = 1.25.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawCircle(color = SolclairPalette.mintBadgeDot, radius = 2.2.dp.toPx(), center = Offset(rcx, rcy))

                if (rangeView != null && rangefinder.anchorA != null) {
                    fun projectPin(point: Vec3?) = point?.let {
                        ImageSpace.visiblePin(rangeView, it, sourceFrameAspect, dstAspect)
                    }
                    val ptA = projectPin(rangefinder.anchorA)
                    if (ptA != null) {
                        val ax = ptA.u * w
                        val ay = ptA.v * h
                        drawCircle(color = SolclairPalette.mintBadgeDot.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = Offset(ax, ay))
                        drawCircle(color = Color.White, radius = 2.6.dp.toPx(), center = Offset(ax, ay))
                        val ptB = projectPin(rangefinder.anchorB)
                        if (ptB != null) {
                            val bx = ptB.u * w
                            val by = ptB.v * h
                            drawLine(
                                color = Color(0x70FFFFFF),
                                start = Offset(ax, ay),
                                end = Offset(bx, by),
                                strokeWidth = 1.1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
                            )
                            drawCircle(color = SolclairPalette.mintBadgeDot.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = Offset(bx, by))
                            drawCircle(color = Color.White, radius = 2.6.dp.toPx(), center = Offset(bx, by))
                        }
                    }
                }
            }

            // 5. Edge-clipped target direction chevrons pinned inside the safe area
            for (cue in edgeCues) {
                val arrowW = 14.dp.toPx()
                val arrowH = 20.dp.toPx()
                val cy = (cue.panelV * h).coerceIn(safeTopInsetPx + 42f, safeBottomLimitPx - 42f)
                val tipX = if (cue.isLeft) safeSideInsetPx else safeRightLimitPx
                val baseX = if (cue.isLeft) tipX + arrowW else tipX - arrowW
                val tri = Path().apply {
                    moveTo(tipX, cy)
                    lineTo(baseX, cy - arrowH * 0.5f)
                    lineTo(baseX, cy + arrowH * 0.5f)
                    close()
                }
                drawPath(tri, Color(0x88000000), style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
                drawPath(tri, cue.arrowColor)
            }
        }

        // Text may move to an unoccupied side of a target. The target itself never moves.
        val labelStyle = if (isFoamBlockMode) {
            PicoTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp,
                fontFeatureSettings = "tnum",
            )
        } else PicoTheme.typography.labelMedium
            .copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
            .withLiquidGlassShadow()
        val measure = rememberTextMeasurer()
        val occupied = mutableListOf<Rect>()
        val insetImage = rawCameraBitmap?.takeIf {
            isFoamBlockMode && lowVisionSubType == LowVisionSubType.TUNNEL_VISION_MINIFY
        }
        if (insetImage != null) with(density) {
            val x = (widthPx - minifiedWidth.toPx()) / 2
            val y = (heightPx - minifiedHeight.toPx()) / 2
            occupied += Rect(x, y, widthPx - x, heightPx - y).inflate(7.dp.toPx())
        }
        if (biopticRectPx != null) occupied += biopticRectPx
        if (!topCueBounds.isEmpty) occupied += topCueBounds.translate(-overlayOriginInRoot)
        if (occludedLeftCalloutOpen) with(density) {
            val top = heightPx * 0.5f - 75.dp.toPx()
            occupied += Rect(safeSideInsetPx, top, safeSideInsetPx + 308.dp.toPx(), top + 118.dp.toPx())
        }
        val gap = with(density) { 8.dp.toPx() }
        val safe = Rect(safeSideInsetPx, safeTopInsetPx, safeRightLimitPx, safeBottomLimitPx)
        // Prefer a location that survives the short listening cue. This is only
        // a preference for labels, never an empty exclusion over printed text.
        val listeningSlot = with(density) {
            Rect(widthPx / 2 - 73.dp.toPx(), 30.dp.toPx(), widthPx / 2 + 73.dp.toPx(), 84.dp.toPx())
        }
        val targetBounds = targetItems.map { item ->
            val roi = item.regularRoi
            Rect(roi.left*widthPx, roi.top*heightPx, roi.right*widthPx, roi.bottom*heightPx)
        }
        fun place(text: String, anchor: Rect, sideFirst: Boolean): Rect? {
            val measured = measure.measure(text, style = labelStyle, maxLines = 1).size
            val w = measured.width + with(density) { (if (isFoamBlockMode) 44.dp else 32.dp).toPx() }
            val h = max(measured.height + with(density) { 6.dp.toPx() },
                with(density) { (if (isFoamBlockMode) 38.dp else 24.dp).toPx() })
            if (w > safe.width || h > safe.height || !anchor.overlaps(safe)) return null
            val cx = (anchor.center.x - w/2).coerceIn(safe.left, safe.right - w)
            val cy = (anchor.center.y - h/2).coerceIn(safe.top, safe.bottom - h)
            val above = Offset(cx, anchor.top - gap - h)
            val below = Offset(cx, anchor.bottom + gap)
            val right = Offset(anchor.right+gap, cy)
            val left = Offset(anchor.left-gap-w, cy)
            // Wider low-vision labels may still fit above a target beside the cue.
            // Keep the anchor within the label span and never cover the object.
            val lateral = if (isFoamBlockMode && !topCueBounds.isEmpty) {
                val cue = topCueBounds.translate(-overlayOriginInRoot)
                val origin = if (anchor.center.x < cue.center.x) cue.left-gap-w else cue.right+gap
                listOf(Offset(origin, above.y)).filter { it.x <= anchor.center.x && it.x + w >= anchor.center.x }
            } else emptyList()
            val options = if (sideFirst) listOf(right, left, above) + lateral + below
                else listOf(above) + lateral + listOf(below, right, left)
            val ordered = if (isFoamBlockMode && topCueBounds.isEmpty && !sideFirst) {
                options.sortedBy { Rect(it, Size(w, h)).overlaps(listeningSlot) }
            } else options
            for (origin in ordered) {
                val candidate = Rect(origin, Size(w,h))
                // Use the space beside the actual cue before switching a moving label to a side.
                val topLimit = if ((origin == above || (isFoamBlockMode && origin.y == above.y)) && !topCueBounds.isEmpty) {
                    with(density) { 28.dp.toPx() }
                } else safe.top
                if (candidate.left < safe.left || candidate.top < topLimit ||
                    candidate.right > safe.right || candidate.bottom > safe.bottom) continue
                if (occupied.any { it.inflate(gap*0.5f).overlaps(candidate) } ||
                    targetBounds.any { it.overlaps(candidate) }) continue
                occupied += candidate
                return candidate
            }
            return null
        }
        if (userTier == AssistUserTier.SIGHTED && rangefinder.enabled &&
            rangefinder.slantDistanceM != null && rangefinder.measuredSpanM == null
        ) {
            val aimPt = mapUvForCenterCrop(rangefinder.aimU, rangefinder.aimV, sourceFrameAspect, dstAspect)
            val rcx = (aimPt.u * widthPx).coerceIn(safeSideInsetPx + 24f, safeRightLimitPx - 24f)
            val rcy = (aimPt.v * heightPx).coerceIn(safeTopInsetPx + 24f, safeBottomLimitPx - 24f)
            val rText = "${(rangefinder.slantDistanceM!! * 10f).roundToInt() / 10f} m"
            val measured = measure.measure(rText, style = labelStyle, maxLines = 1).size
            val lw = measured.width + with(density) { 26.dp.toPx() }
            val lh = max(measured.height + with(density) { 6.dp.toPx() }, with(density) { 24.dp.toPx() })
            val offsetPx = with(density) { 20.dp.toPx() }
            val rx = (rcx + offsetPx).takeIf { it + lw <= safe.right } ?: (rcx - offsetPx - lw)
            val reticleBadge = Rect(Offset(rx.coerceIn(safe.left, safe.right - lw), (rcy - lh * 0.5f).coerceIn(safe.top, safe.bottom - lh)), Size(lw, lh))
            occupied += reticleBadge
            SpatialMeasureLabel(reticleBadge, rText, SolclairPalette.mintBadgeDot, labelStyle, null)
        }

        for (cue in edgeCues) {
            val cy = (cue.panelV * heightPx).coerceIn(safeTopInsetPx + 42f, safeBottomLimitPx - 42f)
            val measured = measure.measure(cue.text, style = labelStyle, maxLines = 1).size
            val lw = measured.width + with(density) { (if (isFoamBlockMode) 44.dp else 32.dp).toPx() }
            val lh = max(measured.height + with(density) { 6.dp.toPx() }, with(density) { (if (isFoamBlockMode) 38.dp else 24.dp).toPx() })
            val inset = with(density) { 20.dp.toPx() }
            val lx = if (cue.isLeft) safe.left + inset else safe.right - inset - lw
            val edgeRect = Rect(Offset(lx.coerceIn(safe.left, safe.right - lw), (cy - lh * 0.5f).coerceIn(safe.top, safe.bottom - lh)), Size(lw, lh))
            if (occupied.none { it.overlaps(edgeRect) }) {
                occupied += edgeRect
                SpatialMeasureLabel(edgeRect, cue.text, cue.dotColor, labelStyle, clinicalProfile.takeIf { isFoamBlockMode })
            }
        }

        for ((index, item) in targetItems.withIndex()) {
            val bounds = targetBounds[index]
            val candidate = place(item.badgeText, bounds, item.cuboid3D == null) ?: continue
            val dot = when {
                item.isCriticalAlert -> SolclairPalette.coralBadgeDot
                item.risk == RiskLevel.WARN -> SolclairPalette.goldBadgeDot
                else -> SolclairPalette.mintBadgeDot
            }
            SpatialMeasureLabel(candidate, item.badgeText, dot, labelStyle, clinicalProfile.takeIf { isFoamBlockMode })
        }

        if (mappedElevations.isNotEmpty()) {
            for (strip in mappedElevations) {
                val marker = strip.marker
                val title = (if (marker.isDropOff) "落差 " else "台阶 ") + marker.heightText()
                val anchor = Rect(
                    strip.left.u*widthPx, min(strip.left.v, strip.right.v)*heightPx - gap,
                    strip.right.u*widthPx, max(strip.left.v, strip.right.v)*heightPx + gap,
                )
                // A sheet may occupy the far endpoint, leaving the middle of the ribbon visible.
                val candidate = place(title, anchor, true) ?: run {
                    val end = min(anchor.right,safe.right)
                    val start = max(anchor.left,safe.left)
                    val segment = Rect(max(start,end-safe.width*0.23f), anchor.top,end,anchor.bottom)
                    if (segment.width > 0f) place(title,segment,false) else null
                } ?: continue
                SpatialMeasureLabel(candidate, title, SolclairPalette.goldBadgeDot, labelStyle, clinicalProfile.takeIf { isFoamBlockMode })
            }
        }

        if (readingWindow != null && isFoamBlockMode) {
            val exclusions = occupied + targetBounds + mappedElevations.map {
                Rect(it.left.u * widthPx, min(it.left.v, it.right.v) * heightPx - gap,
                    it.right.u * widthPx, max(it.left.v, it.right.v) * heightPx + gap)
            } + hazards.filter { it.risk == RiskLevel.CRITICAL || it.semantic == SemanticClass.HUMAN }
                .mapNotNull { it.imageRoi }.map { mapRoiForCenterCrop(it, sourceFrameAspect, dstAspect) }
                .map { Rect(it.left * widthPx, it.top * heightPx, it.right * widthPx, it.bottom * heightPx) } +
                detections.filter { it.category.isTrafficSignal }.map { mapRoiForCenterCrop(it.roi, sourceFrameAspect, dstAspect) }
                    .map { Rect(it.left * widthPx, it.top * heightPx, it.right * widthPx, it.bottom * heightPx) }
            AnchoredReadingWindow(
                readingWindow, readingPixels, sourceFrameAspect, widthPx, heightPx,
                safe, exclusions, clinicalProfile, lowVisionSubType, zoom, foreground,
            )
        }

        // 7. Glaucoma / RP Tunnel-Vision 0.42x Wide-Angle Minification Keyhole
        if (insetImage != null) {
            TunnelVisionMinificationKeyhole(
                rawCameraBitmap = insetImage,
                hazards = cameraHazards,
                detections = cameraSigns,
                clinicalProfile = clinicalProfile,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

internal data class ReadingPanelLayout(
    val frame: Roi,
    val width: Dp,
    val height: Dp,
    val text: String?,
    val style: TextStyle,
    val pixels: ImageBitmap?,
    val profile: ClinicalColorProfile,
    val surface: com.blindassist.contracts.SurfaceHit?,
    val stamp: com.blindassist.contracts.Stamp,
)

/** The Stage host can move this one sheet to a measured surface. Replay uses the same content inline. */
internal val LocalReadingPanel = compositionLocalOf<((ReadingPanelLayout?) -> Unit)?> { null }

@Composable
private fun BoxScope.AnchoredReadingWindow(
    reading: ReadingWindow,
    pixels: ImageBitmap?,
    srcAspect: Float,
    width: Float,
    height: Float,
    safe: Rect,
    occupied: List<Rect>,
    profile: ClinicalColorProfile,
    subType: LowVisionSubType,
    zoom: Int,
    foreground: Path,
) {
    val roi = reading.panelRoi ?: mapRoiForCenterCrop(reading.sourceRoi, srcAspect, width / height)
    if (roi.right <= roi.left || roi.bottom <= roi.top) return
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val phrase = reading.transcript.orEmpty()
    val style = PicoTheme.typography.labelLarge.copy(
        fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum, lnum",
        letterSpacing = .35.sp,
    )
    val maxW = with(density) { 316.dp.toPx() }
    val pad = with(density) { 21.dp.toPx() }
    val preferred = when {
        zoom >= 6 -> 72
        zoom <= 2 -> 46
        else -> 60
    }
    // Reduce type only while legibility is preserved. Never ellipsize a numeric string.
    val font = if (phrase.isNotEmpty()) (preferred downTo 30 step 2).firstOrNull { sp ->
        val s = style.copy(fontSize = sp.sp, lineHeight = (sp * 1.22f).sp)
        measure.measure(phrase, style = s, maxLines = 1).size.width + 2 * pad <= maxW
    } else null
    if (font == null && pixels == null) return
    val type = style.copy(fontSize = (font ?: 30).sp, lineHeight = ((font ?: 30) * 1.22f).sp)
    val measured = if (font != null) measure.measure(phrase, style = type, maxLines = 1).size else null
    val w = if (measured != null) max(measured.width + 2 * pad, with(density) { 126.dp.toPx() })
        else min(maxW, max((roi.right - roi.left) * width * 2.75f, with(density) { 176.dp.toPx() }))
    val h = if (measured != null) measured.height + with(density) { 19.dp.toPx() }
        else (w * reading.enlargedPixels.height / reading.enlargedPixels.width + with(density) { 18.dp.toPx() })
            .coerceIn(with(density) { 74.dp.toPx() }, with(density) { 132.dp.toPx() })
    fun Rect.unitBounds() = ImageSpace.clipped(left / width, top / height, right / width, bottom / height)
    val reserved = occupied.mapNotNull { it.unitBounds() }
    val frame = ReadingPlacement.place(
        source = roi, width = w / width, height = h / height, safe = safe.unitBounds() ?: return,
        reserved = reserved, peripheral = subType == LowVisionSubType.CENTRAL_SCOTOMA_AMD,
    ) ?: return
    val x = frame.left * width
    val y = frame.top * height
    val accent = profile.controlAccent
    val target = Rect(roi.left * width, roi.top * height, roi.right * width, roi.bottom * height)
    val window = Rect(x, y, x + w, y + h)
    if (!window.contains(target.center) && occupied.none { it.overlaps(target) }) {
        Canvas(Modifier.fillMaxSize()) {
            val markerY = target.bottom + 3.dp.toPx()
            val start = Offset(target.left, markerY)
            val end = Offset(target.right, markerY)
            drawLine(Color(0xCC09111E), start, end, 4.dp.toPx(), cap = StrokeCap.Round)
            drawLine(accent, start, end, 2.4.dp.toPx(), cap = StrokeCap.Round)
            val from = Offset(target.center.x, markerY)
            val to = Offset(from.x.coerceIn(window.left, window.right), from.y.coerceIn(window.top, window.bottom))
            val pathBox = Rect(min(from.x, to.x), min(from.y, to.y), max(from.x, to.x), max(from.y, to.y))
            if (occupied.none { it.overlaps(pathBox.inflate(3.dp.toPx())) }) {
                drawLine(accent.copy(alpha = .80f), from, to, 1.25.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
    val layout = ReadingPanelLayout(
        frame, with(density) { w.toDp() }, with(density) { h.toDp() },
        phrase.takeIf { font != null }, type, pixels.takeIf { font == null }, profile,
        reading.surface, reading.enlargedPixels.stamp,
    )
    val present = LocalReadingPanel.current
    if (present != null && layout.surface != null) {
        DisposableEffect(present) { onDispose { present(null) } }
        SideEffect { present(layout) }
    } else {
        if (window.overlaps(target)) {
            val maskColor = when {
                profile == ClinicalColorProfile.BLACK_ON_WHITE -> Color(0xF0EEF1F5)
                profile == ClinicalColorProfile.YELLOW_ON_NAVY -> Color(0xF0051026)
                else -> Color(0xF2151922)
            }
            Canvas(Modifier.fillMaxSize()) {
                val padX = 10.dp.toPx()
                val padY = 8.dp.toPx()
                val plaqueRect = Rect(
                    (target.left - padX).coerceAtLeast(0f),
                    (target.top - padY).coerceAtLeast(0f),
                    (target.right + padX).coerceAtMost(size.width),
                    (target.bottom + padY).coerceAtMost(size.height),
                )
                clipPath(foreground, ClipOp.Difference) {
                    drawRoundRect(
                        color = maskColor,
                        topLeft = plaqueRect.topLeft,
                        size = plaqueRect.size,
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    )
                }
            }
        }
        ReadingPanel(layout, Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) })
    }
}

@Composable
internal fun ReadingPanel(layout: ReadingPanelLayout, modifier: Modifier = Modifier) {
    val phrase = layout.text
    Box(
        modifier = modifier.size(layout.width, layout.height)
            .glassEffect(spec = layout.profile.readableGlass(), cornerRadius = 24.dp)
            .semantics { contentDescription = if (phrase == null) "原文放大" else "放大文字 $phrase" },
        contentAlignment = Alignment.Center,
    ) {
        if (phrase != null) {
            Text(text = phrase, style = layout.style, maxLines = 1, color = layout.profile.controlAccent)
        } else if (layout.pixels != null) {
            Image(
                bitmap = layout.pixels, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(10.dp).clip(RoundedCornerShape(14.dp)),
            )
        }
    }
}

@Composable
private fun SpatialMeasureLabel(
    frame: Rect,
    title: String,
    accent: Color,
    style: TextStyle,
    profile: ClinicalColorProfile?,
) {
    val density = LocalDensity.current
    val enhanced = profile != null
    val positive = profile?.isLightBackdrop == true
    val marker = when {
        !positive -> accent
        accent == SolclairPalette.coralBadgeDot -> Color(0xFFBD1631)
        accent == SolclairPalette.goldBadgeDot -> Color(0xFF985300)
        else -> Color(0xFF00705B)
    }
    Row(
        modifier = Modifier
            .offset { IntOffset(frame.left.roundToInt(), frame.top.roundToInt()) }
            .size(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() })
            .glassEffect(
                spec = profile?.readableGlass(positive) ?: GlassEffectSpec.Regular,
                cornerRadius = if (enhanced) 24.dp else 16.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (enhanced) 8.dp else 6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (enhanced) 8.dp else 5.dp).background(marker, CircleShape))
        Text(
            text = title, style = style, maxLines = 1,
            color = if (positive) AccessibleOrnament.ink else profile?.controlAccent ?: Color.White,
        )
    }
}

/**
 * Sleek Thin-Bezel Crystal Liquid Glass Bioptic Reading Loupe (`2x / 4x / 6x` Adaptive Binarized Reader).
 */
@Composable
fun BiopticTelescopeFloatingWindow(
    biopticBitmap: ImageBitmap?,
    zoomFactor: Int,
    vorMotionSuppressed: Boolean,
    clinicalProfile: ClinicalColorProfile,
    lowVisionSubType: LowVisionSubType,
    modifier: Modifier = Modifier,
) {
    if (vorMotionSuppressed) {
        Box(
            modifier = modifier
                .glassEffect(spec = clinicalProfile.readableGlass(), cornerRadius = 22.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = "行进防眩晕 · 已暂收 ${zoomFactor}× 镜",
                style = PicoTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp),
                color = clinicalProfile.controlAccent,
            )
        }
        return
    }

    if (biopticBitmap == null) return

    val prlHint = if (lowVisionSubType == LowVisionSubType.CENTRAL_SCOTOMA_AMD) " · PRL" else ""
    Box(
        modifier = modifier
            .size(width = 296.dp, height = 164.dp)
            .glassEffect(spec = GlassEffectSpec.DeepContrastSmoke, cornerRadius = 22.dp)
            .padding(7.dp),
    ) {
        Image(
            bitmap = biopticBitmap,
            contentDescription = "双焦点二值化局部阅读放大窗",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp)),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(clinicalProfile.biopticTextBgRgba.toComposeColor().copy(alpha = 0.87f))
                .padding(horizontal = 9.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${zoomFactor}×$prlHint · ${clinicalProfile.shortTagZh}",
                style = PicoTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp),
                color = clinicalProfile.controlAccent,
            )
        }
    }
}

@Composable
private fun TunnelVisionMinificationKeyhole(
    rawCameraBitmap: ImageBitmap,
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    clinicalProfile: ClinicalColorProfile,
    modifier: Modifier = Modifier,
) {
    val warnCol = clinicalProfile.warnRgba.toComposeColor()
    val critCol = clinicalProfile.criticalPrimaryRgba.toComposeColor()

    Box(
        modifier = modifier
            .size(width = minifiedWidth, height = minifiedHeight)
            .glassEffect(spec = GlassEffectSpec.DeepContrastSmoke, cornerRadius = 22.dp)
            .padding(7.dp),
    ) {
        Image(
            bitmap = rawCameraBitmap,
            contentDescription = "管状视野广角微缩窗",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            // The inset uses Fit, including the letterbox. Place markers in the
            // source image coordinates instead of estimating a screen y from range.
            val scale = min(size.width / rawCameraBitmap.width, size.height / rawCameraBitmap.height)
            val w = rawCameraBitmap.width * scale
            val h = rawCameraBitmap.height * scale
            fun at(r: Roi): Offset {
                val center = ImageSpace.center(r)
                return Offset(size.width * .5f + (center.u - .5f) * w, size.height * .5f + (center.v - .5f) * h)
            }
            for (hz in hazards.filter { it.risk == RiskLevel.WARN || it.risk == RiskLevel.CRITICAL }.take(5)) {
                val p = at(hz.imageRoi ?: continue)
                val col = if (hz.risk == RiskLevel.CRITICAL) critCol else warnCol
                drawCircle(color = col.copy(alpha = 0.30f), radius = 11.dp.toPx(), center = p)
                drawCircle(color = col, radius = 4.5.dp.toPx(), center = p)
            }
            for (det in detections.take(2)) {
                val p = at(det.roi)
                drawRoundRect(
                    color = warnCol,
                    topLeft = Offset(p.x - 10.dp.toPx(), p.y - 8.dp.toPx()),
                    size = Size(20.dp.toPx(), 16.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }
    }
}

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
            }
            VisionImpairmentSimMode.TUNNEL_GLAUCOMA -> {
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
                drawRect(color = Color(0x6E8E7B52))
            }
            VisionImpairmentSimMode.ACHROMATOPSIA_GRAY -> {
                drawRect(color = Color(0x46E8ECF2))
            }
        }
    }
}

/** A short, signed riser at the measured curb, with a tapered reflection on its lower plane. */
private fun DrawScope.drawLuminousCurbHorizonRibbon(
    strip: MappedElevationStrip,
    w: Float,
    h: Float,
    isFoamMode: Boolean,
    clinicalProfile: ClinicalColorProfile,
) {
    val a = Offset(strip.left.u*w, strip.left.v*h)
    val b = Offset(strip.right.u*w, strip.right.v*h)
    val span = (b-a).getDistance()
    if (span < 1f) return
    val color = if (isFoamMode && clinicalProfile != ClinicalColorProfile.YELLOW_ON_BLACK) {
        clinicalProfile.warnRgba.toComposeColor()
    } else {
        Color(0xFFFFBE54)
    }
    val highlight = if (isFoamMode && clinicalProfile.isLightBackdrop) color else SolclairPalette.horizonAmberCore
    val rise = (h * strip.marker.heightDeltaCm * 0.004f / strip.marker.distanceM.coerceAtLeast(0.5f))
        .coerceIn(3.dp.toPx(), 12.dp.toPx())
    val normal = Offset(a.y-b.y, b.x-a.x) / span
    val depth = normal * (if (strip.marker.isDropOff) rise else -rise)
    val reflected = Path().apply {
        moveTo(a.x,a.y)
        lineTo(b.x,b.y)
        val c = b + depth - (b-a)*0.024f
        val d = a + depth + (b-a)*0.024f
        lineTo(c.x,c.y)
        lineTo(d.x,d.y)
        close()
    }
    drawPath(reflected, Brush.linearGradient(
        listOf(color.copy(alpha = if (isFoamMode) 0.44f else 0.31f),color.copy(alpha = 0f)),
        a, a + depth,
    ))
    fun filament(width: Dp, tint: Color, alpha: Float) {
        drawLine(
            Brush.linearGradient(
                0f to tint.copy(alpha = 0f), 0.12f to tint.copy(alpha = alpha*0.8f),
                0.52f to tint.copy(alpha = alpha), 0.88f to tint.copy(alpha = alpha*0.8f),
                1f to tint.copy(alpha = 0f), start = a, end = b,
            ), a, b, width.toPx(), StrokeCap.Round,
        )
    }
    filament(9.dp, color, 0.07f)
    filament(4.dp, color, 0.2f)
    filament(2.6.dp, Color(0xFF552A0A), 0.36f)
    filament(if (isFoamMode) 1.95.dp else 1.38.dp, highlight, 0.98f)
    for (f in listOf(0.07f, 0.93f)) {
        val start = a + (b-a)*f
        drawLine(highlight, start, start + depth*0.78f, 1.4.dp.toPx(), StrokeCap.Round)
    }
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
        val alpha = if (isCrit) (if (pulseBright) 0.48f else 0.26f) else 0.32f
        val col = (if (isCrit) critCol else warnCol).copy(alpha = alpha)
        val p0 = Offset(seg.start.u * w, seg.start.v * h)
        val p1 = Offset(seg.end.u * w, seg.end.v * h)
        drawLine(color = col, start = p0, end = p1, strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
    }
}

/** Twelve projected edges. Rear edges are attenuated and contact light is placed on the
 *  projected bottom face. All edge accents are measured in dp along the projected axis. */
private fun DrawScope.drawSpatialGlass3DPrismCuboid(
    item: SpatialTargetVisualItem,
    cuboid: Projected3DCuboid,
    w: Float,
    h: Float,
    solidFallback: Boolean,
    profile: ClinicalColorProfile?,
) {
    val pts = cuboid.corners.map { Offset(it.x * w, it.y * h) }
    val clinicalInk = profile != null && profile != ClinicalColorProfile.YELLOW_ON_BLACK
    val base = when {
        clinicalInk -> item.clinicalPrimary
        solidFallback -> item.foamMid
        else -> item.sightPrismColor
    }
    val ink = when {
        clinicalInk -> item.clinicalPrimary
        solidFallback -> item.foamBright
        else -> Color.White
    }
    fun face(vararg indices: Int) = Path().apply {
        moveTo(pts[indices[0]].x, pts[indices[0]].y)
        for (i in 1 until indices.size) lineTo(pts[indices[i]].x, pts[indices[i]].y)
        close()
    }
    val foot = (pts[2]+pts[3]+pts[6]+pts[7]) * 0.25f
    val rx = (pts[2]-pts[3]).getDistance() * 0.69f
    val ry = (abs(pts[3].y-pts[7].y)*0.64f).coerceIn(4.dp.toPx(), 17.dp.toPx())
    if (rx > 1f && foot.y < h - 80.dp.toPx()) {
        scale(1f, ry/rx, pivot = foot) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to base.copy(alpha = if (solidFallback) 0.27f else 0.17f),
                    0.58f to base.copy(alpha = 0.12f), 1f to base.copy(alpha = 0f),
                    center = foot, radius = rx,
                ),
                radius = rx, center = foot,
            )
        }
    }
    val right = cuboid.eye.x > 0f
    val side = if (right) face(1,5,6,2) else face(0,4,7,3)
    val near = if (right) 1 else 0
    if (!solidFallback) {
        drawPath(side, Brush.linearGradient(
            listOf(base.copy(alpha = 0.05f), base.copy(alpha = 0.18f)),
            pts[near], pts[near+4],
        ))
        drawPath(face(0,1,5,4), Color.White.copy(alpha = 0.12f))
        drawPath(face(2,3,7,6), base.copy(alpha = 0.08f))
    }
    fun edge(i: Int, j: Int, alpha: Float) {
        val a = pts[i]
        val b = pts[j]
        if ((b-a).getDistance() < 0.5f) return
        if (!solidFallback) {
            drawLine(Color(0xFF123247).copy(alpha = alpha*0.38f), a, b, 1.52.dp.toPx(), StrokeCap.Round)
        }
        drawLine(
            brush = Brush.linearGradient(
                0f to base.copy(alpha = alpha),
                0.45f to base.copy(alpha = alpha*0.44f),
                1f to base.copy(alpha = alpha*0.9f),
                start = a, end = b,
            ),
            start = a, end = b, strokeWidth = (if (solidFallback) 0.65.dp else 0.78.dp).toPx(),
            cap = StrokeCap.Round,
        )
    }
    // Back, connecting and front edges share their vertices; no overlapping rounded rectangles.
    for (i in 0..3) {
        val j = (i+1)%4
        val exterior = i == 0 || i == (if (right) 1 else 3)
        edge(i+4,j+4, if (solidFallback) 0.27f else if (exterior) 0.71f else 0.22f)
        edge(i,i+4, if (solidFallback) 0.56f else 0.75f)
        edge(i,j, if (solidFallback) 0.48f else 0.74f)
    }
    val leg = min(16.dp.toPx(), min(rx*0.27f, (pts[0]-pts[3]).getDistance()*0.14f))
    for (i in pts.indices) {
        val rear = i >= 4
        val idx = i%4
        if (rear && idx >= 2 && idx != (if (right) 2 else 3)) continue
        val corner = pts[i]
        val len = leg * (if (rear) 0.56f else 1f) * (if (solidFallback) 0.78f else 1f)
        fun along(j: Int, amount: Float): Offset {
            val v = pts[j]-corner
            return corner + v * min(0.38f, amount/v.getDistance().coerceAtLeast(0.1f))
        }
        val a = along(i xor 1, len)
        val b = along(i xor 3, len)
        val c = along(i xor 4, len * 0.70f)
        val round = Path().apply {
            moveTo(a.x,a.y)
            val a1 = corner+(a-corner)*0.22f
            val b1 = corner+(b-corner)*0.22f
            lineTo(a1.x,a1.y)
            quadraticTo(corner.x,corner.y,b1.x,b1.y)
            lineTo(b.x,b.y)
        }
        val alpha = (if (rear) 0.61f else 0.97f) * (if (solidFallback) 0.78f else 1f)
        val width = (if (rear) 0.95.dp else 1.52.dp).toPx()
        drawPath(round, ink.copy(alpha = alpha), style = Stroke(width, cap = StrokeCap.Round))
        drawLine(base.copy(alpha = alpha*0.82f), corner, c, width*0.81f, StrokeCap.Round)
    }
}

private fun DrawScope.drawDelicateOpticalBrackets(
    item: SpatialTargetVisualItem,
    w: Float,
    h: Float,
) {
    val left = item.regularRoi.left*w
    val top = item.regularRoi.top*h
    val right = item.regularRoi.right*w
    val bottom = item.regularRoi.bottom*h
    if (min(right-left, bottom-top) <= 2f) return
    val bw = right - left
    val bh = bottom - top
    val r = min(minOf(bw, bh) * 0.22f, 10.dp.toPx())
    val arm = min(minOf(bw, bh) * 0.34f, 20.dp.toPx())

    val corners = Path().apply {
        moveTo(left, top + arm); lineTo(left, top + r); quadraticTo(left, top, left + r, top); lineTo(left + arm, top)
        moveTo(right - arm, top); lineTo(right - r, top); quadraticTo(right, top, right, top + r); lineTo(right, top + arm)
        moveTo(right, bottom - arm); lineTo(right, bottom - r); quadraticTo(right, bottom, right - r, bottom); lineTo(right - arm, bottom)
        moveTo(left + arm, bottom); lineTo(left + r, bottom); quadraticTo(left, bottom, left, bottom - r); lineTo(left, bottom - arm)
    }
    drawPath(
        path = corners,
        color = Color.White.copy(alpha = 0.88f),
        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/** A wall-sized stationary surface gets a range cue. Leave its lettering unobscured. */
private fun buildTargetVisualItems(
    hazards: List<Hazard>,
    detections: List<Salient2DDetection>,
    pointingTarget: PointingTarget?,
    rangeView: ImageProjection?,
    srcAspect: Float,
    dstAspect: Float,
    isFoamBlockMode: Boolean,
    clinicalProfile: ClinicalColorProfile,
    searchFilter: TargetSearchCategory?,
): List<SpatialTargetVisualItem> {
    val out = ArrayList<SpatialTargetVisualItem>(4)
    val pad = if (isFoamBlockMode) 0.008f else 0.005f
    val warnClinical = clinicalProfile.warnRgba.toComposeColor()
    val critClinical = clinicalProfile.criticalPrimaryRgba.toComposeColor()

    val candidateHazards = hazards
        .filter { hz ->
            if (isFoamBlockMode && ImageSpace.isBroadSurface(hz)) return@filter false
            if (searchFilter != null) {
                hz.risk == RiskLevel.CRITICAL || hz.risk == RiskLevel.WARN ||
                    searchFilter.matchesHazard(hz.semantic, hz.label)
            } else {
                val isHuman = hz.semantic == SemanticClass.HUMAN || hz.label?.contains("行人") == true
                when {
                    hz.risk == RiskLevel.CRITICAL -> true
                    isHuman -> hz.distanceM <= 4.6f
                    else -> hz.risk == RiskLevel.WARN && abs(hz.azimuthDeg) <= 18f
                }
            }
        }
        .sortedWith(
            compareByDescending<Hazard> { it.risk == RiskLevel.CRITICAL }
                .thenByDescending { it.semantic == SemanticClass.HUMAN }
                .thenBy { abs(it.azimuthDeg) * 0.025f + it.distanceM },
        )

    val maxCuboids = if (candidateHazards.count { it.semantic == SemanticClass.HUMAN } >= 2) 3 else 2
    val trafficLightSignals = detections.filter {
        it.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
            it.category == VisualSignCategory.TRAFFIC_LIGHT_GREEN ||
            it.category == VisualSignCategory.TRAFFIC_LIGHT_YELLOW
    }

    for (hz in candidateHazards) {
        if (out.size >= maxCuboids) break
        val raw = hz.imageRoi ?: resolveRegularBoundingRoi(hz.contourPolygon, null) ?: continue
        val isHuman = hz.semantic == SemanticClass.HUMAN || hz.label?.contains("行人") == true
        val visible = mapRoiForCenterCrop(raw, srcAspect, dstAspect)
        if (visible.right - visible.left < 0.006f || visible.bottom - visible.top < 0.008f) continue
        // Heavily edge-sliced slivers are represented by an edge direction arrow + badge instead of a half box.
        if ((visible.left <= 0.008f && visible.right <= 0.16f) || (visible.right >= 0.992f && visible.left >= 0.84f)) continue
        // The depth clusterer excludes the lowest 25 cm to reject the ground plane.
        // Restore that proportion only on grounded pedestrian clusters, never on image signs.
        val feet = if (isHuman && hz.contourPolygon.size == 18 && raw.bottom < 0.98f) {
            (visible.bottom-visible.top) * (0.25f / (hz.size.y - 0.25f).coerceAtLeast(0.85f))
        } else 0f
        val measuredBody = isFoamBlockMode && isHuman && hz.contourPolygon.size == 18
        val crown = if (measuredBody && visible.bottom >= .98f) .059f else .034f
        val mappedRoi = Roi(
            (visible.left-0.021f).coerceAtLeast(0f), (visible.top-crown).coerceAtLeast(0f),
            (visible.right+0.024f).coerceAtMost(1f), (visible.bottom+feet+0.027f).coerceAtMost(1f),
        )
        val outline = hz.contourPolygon.map { mapUvForCenterCrop(it.u, it.v, srcAspect, dstAspect) }
        val hzCenterU = (mappedRoi.left + mappedRoi.right) * 0.5f
        val isTrafficSignalSupportPole = abs(hz.azimuthDeg) > 10.0f && trafficLightSignals.any { sig ->
            val mappedSig = mapRoiForCenterCrop(sig.roi, srcAspect, dstAspect)
            val sigCenterU = (mappedSig.left + mappedSig.right) * 0.5f
            abs(hzCenterU - sigCenterU) < 0.12f
        }
        if (isTrafficSignalSupportPole && hz.risk != RiskLevel.CRITICAL && !isHuman) continue
        if (out.any { roiOverlapRatio(it.regularRoi, mappedRoi) > 0.16f }) continue

        val distStr = "${(hz.distanceM * 10f).roundToInt() / 10f} m"
        val title = simplifyObjectTitleZh(hz.semantic, hz.label)
        val isCrit = hz.risk == RiskLevel.CRITICAL || (hz.distanceM <= 1.85f && hz.risk == RiskLevel.WARN)
        val silhouette = targetSilhouette(outline, mappedRoi, isHuman)
        val lowerEdge = if (measuredBody && mappedRoi.bottom >= .998f) {
            val spanV = (srcAspect / dstAspect).coerceIn(.25f, 1f)
            val projected = (raw.bottom - .5f) / spanV + .5f
            // Keep the bevel off-screen if the depth cluster itself reached the edge.
            max(mappedRoi.bottom, projected + if (raw.bottom >= .98f) .11f else feet)
        } else mappedRoi.bottom
        val cuboid3D = if (!isFoamBlockMode && rangeView != null) {
            projectTrue3DCuboid(rangeView, mappedRoi, hz, srcAspect, dstAspect, lowerEdge)
                ?: project3DPerspectiveCuboid(mappedRoi, hz, silhouette.takeIf { measuredBody }, lowerEdge)
        } else {
            project3DPerspectiveCuboid(mappedRoi, hz, silhouette.takeIf { measuredBody }, lowerEdge)
        }

        out += SpatialTargetVisualItem(
            id = "hz_${hz.id}",
            regularRoi = mappedRoi,
            cuboid3D = cuboid3D,
            badgeText = "$title  $distStr",
            distanceM = hz.distanceM,
            silhouette = silhouette,
            risk = hz.risk,
            isCriticalAlert = isCrit,
            sightPrismColor = if (isCrit) Color(0xFFFF8298) else Color(0xFFA8ECFF),
            foamBright = if (isCrit) SolclairPalette.foamCoralBright else SolclairPalette.foamIvoryBright,
            foamMid = if (isCrit) SolclairPalette.foamCoralMid else SolclairPalette.foamIvoryMid,
            foamShadow = if (isCrit) SolclairPalette.foamCoralShadow else SolclairPalette.foamIvoryShadow,
            clinicalPrimary = if (isCrit) critClinical else warnClinical,
            footprint = AttentionFootprint.plan(hz),
            widthM = hz.size.x,
            hasContour = outline.size >= 3,
            imageRoi = raw,
            imageFeet = if (isHuman && hz.contourPolygon.size == 18 && raw.bottom < 0.98f) {
                (raw.bottom - raw.top) * (0.25f / (hz.size.y - 0.25f).coerceAtLeast(0.85f))
            } else 0f,
        )
    }

    val filteredSigns = detections.filter { det ->
        if (searchFilter != null) {
            det.category.isTrafficSignal || det.category == VisualSignCategory.SIGN_NO_ENTRY ||
                det.category == VisualSignCategory.SIGN_CAUTION_HAZARD || searchFilter.matchesSign(det.category)
        } else {
            val midU = (det.roi.left + det.roi.right) * 0.5f
            det.category != VisualSignCategory.ZEBRA_CROSSING &&
                det.category != VisualSignCategory.SIGN_CAUTION_HAZARD &&
                midU in 0.12f..0.88f
        }
    }
    for (det in filteredSigns.take(1)) {
        val signal = mapRoiForCenterCrop(det.roi, srcAspect, dstAspect)
        if (signal.right <= signal.left || signal.bottom <= signal.top) continue
        val mappedRoi = expandSignRoi(signal, pad + 0.003f)
        if (out.any { roiOverlapRatio(it.regularRoi, mappedRoi) > 0.30f }) continue

        val distLabel = det.estimatedDistanceM?.takeIf { it.isFinite() && it > 0.3f }?.let {
            "  ${(it * 10f).roundToInt() / 10f} m"
        }.orEmpty()
        val isCritSign = det.category == VisualSignCategory.TRAFFIC_LIGHT_RED ||
            det.category == VisualSignCategory.SIGN_NO_ENTRY

        out += SpatialTargetVisualItem(
            id = "det_${det.category.name}",
            regularRoi = mappedRoi,
            cuboid3D = null,
            badgeText = "${shortSignTitleZh(det.category)}$distLabel",
            distanceM = det.estimatedDistanceM ?: Float.MAX_VALUE,
            silhouette = targetSilhouette(emptyList(), mappedRoi),
            risk = when {
                isCritSign -> RiskLevel.CRITICAL
                det.category == VisualSignCategory.TRAFFIC_LIGHT_GREEN -> RiskLevel.LOW
                else -> RiskLevel.WARN
            },
            isCriticalAlert = isCritSign,
            sightPrismColor = if (isCritSign) Color(0xFFFF8298) else Color(0xFF72F5CE),
            foamBright = if (isCritSign) SolclairPalette.foamCoralBright else SolclairPalette.foamIvoryBright,
            foamMid = if (isCritSign) SolclairPalette.foamCoralMid else SolclairPalette.foamIvoryMid,
            foamShadow = if (isCritSign) SolclairPalette.foamCoralShadow else SolclairPalette.foamIvoryShadow,
            clinicalPrimary = if (isCritSign) critClinical else warnClinical,
        )
    }

    if (pointingTarget != null && pointingTarget.hasImageProjection && searchFilter == null && !isFoamBlockMode) {
        val mappedRoi = expandSignRoi(mapRoiForCenterCrop(pointingTarget.roi, srcAspect, dstAspect), pad + 0.003f)
        if (out.none { roiOverlapRatio(it.regularRoi, mappedRoi) > 0.30f }) {
            val hint = pointingTarget.targetLabelHint ?: if (pointingTarget.isLocked) "识读" else "对焦"
            out += SpatialTargetVisualItem(
                id = "pointing_target",
                regularRoi = mappedRoi,
                cuboid3D = null,
                badgeText = hint.take(10),
                distanceM = 0f,
                silhouette = targetSilhouette(emptyList(), mappedRoi),
                risk = RiskLevel.WARN,
                isCriticalAlert = false,
                sightPrismColor = Color(0xFF72F5CE),
                foamBright = SolclairPalette.foamIvoryBright,
                foamMid = SolclairPalette.foamIvoryMid,
                foamShadow = SolclairPalette.foamIvoryShadow,
                clinicalPrimary = warnClinical,
            )
        }
    }

    return out
}

private fun simplifyObjectTitleZh(semantic: SemanticClass, rawLabel: String?): String = when {
    semantic == SemanticClass.HUMAN || rawLabel?.contains("行人") == true -> "行人"
    semantic == SemanticClass.STAIRWAY || rawLabel?.contains("台阶") == true -> "台阶"
    semantic == SemanticClass.DOOR -> "门框"
    rawLabel?.contains("立柱") == true -> "立柱"
    !rawLabel.isNullOrBlank() -> rawLabel.take(4)
    else -> semantic.displayNameZh
}

private fun shortSignTitleZh(cat: VisualSignCategory): String = when (cat) {
    VisualSignCategory.TRAFFIC_LIGHT_RED -> "红灯"
    VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "绿灯"
    VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "黄灯"
    VisualSignCategory.ZEBRA_CROSSING -> "斑马线"
    VisualSignCategory.SIGN_EMERGENCY_EXIT -> "安全出口"
    VisualSignCategory.SIGN_ACCESSIBLE -> "无障碍"
    VisualSignCategory.SIGN_NO_ENTRY -> "禁行"
    VisualSignCategory.SIGN_CAUTION_HAZARD -> "注意"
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

private fun expandSignRoi(roi: Roi, pad: Float) = Roi(
    (roi.left-pad).coerceAtLeast(0f), (roi.top-pad).coerceAtLeast(0f),
    (roi.right+pad).coerceAtMost(1f), (roi.bottom+pad).coerceAtMost(1f),
)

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
