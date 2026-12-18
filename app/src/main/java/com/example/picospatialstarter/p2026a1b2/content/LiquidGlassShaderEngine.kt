package com.example.picospatialstarter.p2026a1b2.content

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.ImageProjection
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.ImageSpace
import kotlinx.coroutines.flow.onEach
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Mirror only the recorded Z samples. The sensor stream has a single collector and all
 * frames still reach the orchestrator unchanged. Never pair an older Z buffer with new color. */
internal class VideoDepthBackdrop(source: SensorInputPort) : SensorInputPort by source {
    @Volatile private var recent = emptyList<DepthFrame>()
    override val frames = source.frames.onEach { frame ->
        val z = frame.depthFrame
        recent = if (z?.depthMillimeters != null) listOfNotNull(z, recent.firstOrNull()) else emptyList()
    }

    fun matching(stamp: Stamp?): DepthFrame? = recent.firstOrNull { it.stamp == stamp }
}

// A small single-channel distance texture (0–20 m). It is used for appearance only.
// All measurements and safety decisions continue to use the original millimeter values.
internal fun DepthFrame.asExposureDepth(): Bitmap? {
    val values = depthMillimeters ?: return null
    val pixels = IntArray(values.size) { index ->
        val mm = values[index].toInt() and 0xffff
        val grey = ((mm * 255 + 10_000) / 20_000).coerceAtMost(255)
        0xff000000.toInt() or (grey * 0x010101)
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

/** Light samples only for the glass pass. Passthrough and ECS geometry stay binocular. */
internal class GlassExposure(
    val stamp: Stamp,
    private val camera: ImageProjection,
    private val detail: Bitmap,
    private val frost: Bitmap,
) {
    fun onPlane(view: ImageProjection?, depth: Float): RegisteredGlassSample? =
        view?.let { ImageSpace.planeToImage(it, camera, depth) }?.let { RegisteredGlassSample(detail, frost, it) }
}

data class RegisteredGlassSample(
    val detail: Bitmap,
    val frost: Bitmap,
    val projection: ImageSpace.PlaneMap,
)

/**
 * Live optical backdrop supplying both the sharp camera [Bitmap] and the light-frosted vibrancy [Bitmap]
 * to the GPU AGSL shaders (`IOS26_CRYSTAL_LIQUID_GLASS_AGSL` and `CRYSTAL_VOLUME_AGSL`).
 */
data class OpticalGlassBackdropState(
    val sharpAndroidBitmap: Bitmap? = null,
    val blurredAndroidBitmap: Bitmap? = null,
    val depthTexture: Bitmap? = null,
    val rootWidthPx: Float = 0f,
    val rootHeightPx: Float = 0f,
    val ambientDarkenAlpha: Float = 0f,
    val registeredGlass: RegisteredGlassSample? = null,
) {
    val lightDock get() = sharpAndroidBitmap != null && ambientDarkenAlpha < 0.04f
}

val LocalOpticalGlassBackdrop = compositionLocalOf { OpticalGlassBackdropState() }

/**
 * Crisp optical micro-shadow for pure-white typography over ultra-clear high-transmittance Liquid Glass.
 */
fun TextStyle.withLiquidGlassShadow(strong: Boolean = false): TextStyle = copy(
    shadow = Shadow(
        color = if (strong) Color(0x8A030710) else Color(0x5E040A16),
        offset = Offset(0f, 1.0f),
        blurRadius = if (strong) 4.0f else 2.8f,
    ),
)

data class GlassEffectSpec(
    val tint: Color = Color.Transparent,
    val isProminent: Boolean = false,
    val isInteractive: Boolean = false,
    val isHighContrastSmoke: Boolean = false,
    val refractionDp: Dp = 18.dp,
    val bevelDp: Dp = 7.4.dp,
    val lightAppearance: Boolean = false,
    val accessibilityAccent: Color = Color.Transparent,
    val listening: Boolean = false,
) {
    companion object {
        val Regular = GlassEffectSpec()
        val RegularInteractive = Regular.copy(isInteractive = true)
        val ProminentLens = RegularInteractive.copy(isProminent = true)
        val DeepContrastSmoke = GlassEffectSpec(tint = Color.Transparent, isHighContrastSmoke = true)
        fun tinted(
            color: Color, prominent: Boolean = false, interactive: Boolean = true,
            highContrastSmoke: Boolean = false,
        ) = GlassEffectSpec(color, prominent, interactive, highContrastSmoke)
    }
}

/** Position in the participating capsule. The selection is a change in the
 * material's transmission, without a second glass background. */
data class GlassSelection(
    val childId: String,
    val index: Float,
    val count: Int,
    val inset: Dp,
    val motion: Float,
)

internal data class RegisteredGlassChild(
    val id: String,
    val boundsInRoot: Rect,
    val cornerRadiusPx: Float,
)

internal class GlassEffectContainerScopeImpl {
    val children = mutableStateMapOf<String, RegisteredGlassChild>()

    fun upsert(id: String, boundsInRoot: Rect, cornerRadiusPx: Float) {
        val prev = children[id]
        if (prev == null || prev.boundsInRoot != boundsInRoot || prev.cornerRadiusPx != cornerRadiusPx) {
            children[id] = RegisteredGlassChild(id, boundsInRoot, cornerRadiusPx)
        }
    }

    fun remove(id: String) {
        children.remove(id)
    }
}

internal val LocalGlassContainerScope = compositionLocalOf<GlassEffectContainerScopeImpl?> { null }

// The child fields are combined before shading so each pixel has one refracting surface.
private const val IOS26_CRYSTAL_LIQUID_GLASS_AGSL = """
uniform shader sharpScene;
uniform shader blurredScene;
uniform float2 uViewOrigin;
uniform float2 uRootSize;
uniform float2 uSharpSize;
uniform float2 uBlurSize;
uniform float uHasScene;
uniform float uAmbientDim;
uniform float3 uCameraOrigin;
uniform float3 uCameraDx;
uniform float3 uCameraDy;
uniform float uDp;
uniform float uSmokeMode;
uniform float uLightAppearance;
uniform int uShapeCount;
uniform float uMergeK;
uniform float4 uShape0;
uniform float4 uShape1;
uniform float4 uShape2;
uniform float4 uShape3;
uniform float4 uShape4;
uniform float4 uRadii03;
uniform float uRadius4;
uniform float4 uTint;
uniform float uRefractPx;
uniform float uBevelPx;
uniform float uSpecularGain;
uniform float4 uFocus;
uniform float uMotion;
uniform float4 uAccent;
uniform float uListening;

// xy is the derivative of the rounded rectangle, z is signed distance.
float3 boundary(float2 p, float4 shape, float radius) {
    float2 q = p - shape.xy;
    float r = min(radius, min(shape.z, shape.w));
    float2 edge = abs(q) - shape.zw + r;
    float2 curve = max(edge, float2(0.0));
    float len = length(curve);
    float2 axis = edge.x > edge.y ? float2(1,0) : float2(0,1);
    float2 n = len > 0.0001 ? curve / len : axis;
    return float3(n * sign(q), min(max(edge.x,edge.y),0.0) + len - r);
}

float3 joinShapes(float3 a, float3 b) {
    float k = max(uMergeK, 0.001);
    float h = clamp(0.5 + 0.5 * (b.z - a.z) / k, 0.0, 1.0);
    float3 result = mix(b, a, h);
    result.z -= k * h * (1.0-h);
    return result;
}

float3 field(float2 p) {
    float3 f = boundary(p, uShape0, uRadii03.x);
    if (uShapeCount > 1) f = joinShapes(f, boundary(p, uShape1, uRadii03.y));
    if (uShapeCount > 2) f = joinShapes(f, boundary(p, uShape2, uRadii03.z));
    if (uShapeCount > 3) f = joinShapes(f, boundary(p, uShape3, uRadii03.w));
    if (uShapeCount > 4) f = joinShapes(f, boundary(p, uShape4, uRadius4));
    return f;
}

float bell(float x) { return exp(-x*x); }

half4 main(float2 p) {
    float3 f = field(p);
    float dp = max(1.0, uDp);
    float d = -f.z / dp;
    float mask = 1.0 - smoothstep(-0.7, 0.7, f.z);
    float shadowDist = max(0.0, field(p-float2(0.0,2.8*dp)).z / dp);
    float shadow = (0.119*bell(shadowDist/6.7) + 0.053*bell(shadowDist/1.9)) * (1.0-mask);
    float3 shadowColor = float3(0.014,0.033,0.058) * shadow;
    if (mask < 0.001) return half4(half3(shadowColor), half(shadow));

    float2 outward = f.xy / max(length(f.xy),0.001);
    float4 shape = uShape0;
    if (uShapeCount > 1 && p.x > uShape1.x-uShape1.z) shape = uShape1;
    if (uShapeCount > 2 && p.x > uShape2.x-uShape2.z) shape = uShape2;
    if (uShapeCount > 3 && p.x > uShape3.x-uShape3.z) shape = uShape3;
    if (uShapeCount > 4 && p.x > uShape4.x-uShape4.z) shape = uShape4;
    float2 q = (p-shape.xy) / max(float2(1.0),shape.zw);
    float drop = 1.0-step(dp,abs(shape.z-shape.w));

    // A shallow optical crown changes continuously into the steep edge.
    // Snell's law, n = 1.46. A deeper third island acts as a spherical lens.
    float lip = min(min(shape.z,shape.w)*(0.48+drop*0.24),uBevelPx*(1.0+0.65*drop));
    float edge = clamp(1.0+f.z/max(lip,1.0),0.0,1.0);
    float2 tilt = outward*(0.974*pow(edge,2.09)) + q*((1.0-edge)*(0.058+0.23*drop));
    float cosI = sqrt(max(0.001,1.0-dot(tilt,tilt)));
    float3 normal = float3(tilt,cosI);
    float3 ray = refract(float3(0.0,0.0,-1.0),normal,1.0/1.46);
    float2 travel = ray.xy/max(0.01,-ray.z)*uRefractPx*(1.0+0.14*drop);
    // A selected segment changes the transmission of this same piece of glass.
    // The shared surface stays continuous as the selection slides between labels.
    float selected = 0.0;
    float contact = 0.0;
    float glide = 0.0;
    if (uFocus.z > 0.0) {
        float3 segment = boundary(p,uFocus,uFocus.w);
        selected = 1.0-smoothstep(-0.68,0.68,segment.z);
        float shade = boundary(p-float2(0.0,1.5*dp),uFocus,uFocus.w).z;
        contact = (1.0-selected)*bell(max(0.0,shade)/(3.6*dp));
        glide = exp(-length((p-uFocus.xy)/max(uFocus.zw,float2(1.0)))*0.88);
        travel -= selected*(p-uFocus.xy)*(0.041+0.10*uMotion);
    }
    float2 at = p + uViewOrigin + travel - 0.017*(p-shape.xy);
    float scale = max(uRootSize.x/uSharpSize.x,uRootSize.y/uSharpSize.y);
    float2 uv = (at-0.5*uRootSize)/scale + 0.5*uSharpSize;
    // The actual camera image and the headset's attachment panel have
    // different fields of view. Reproject after refraction, including roll.
    float coverage = uHasScene;
    if (uCameraOrigin.z > 0.0) {
        float2 screen = at/uRootSize;
        float3 sampleH = uCameraOrigin + uCameraDx*screen.x + uCameraDy*screen.y;
        float2 aperture = sampleH.xy / max(sampleH.z,0.001);
        float2 border = min(aperture,1.0-aperture);
        coverage *= smoothstep(0.0,0.035,min(border.x,border.y));
        uv = aperture*uSharpSize;
        float2 slope = (uCameraDx.xy-aperture*uCameraDx.z)*uSharpSize;
        scale = uRootSize.x*max(sampleH.z,0.001)/max(1.0,length(slope));
    }
    float rim = pow(edge,3.0);
    float reflectance = 0.035+0.965*pow(1.0-cosI,5.0);
    float3 white = float3(1.0);
    float3 body = float3(0.12,0.125,0.14);
    float3 environment = white;
    if (coverage > 0.0) {
        float2 blurUV = uv*uBlurSize/uSharpSize;
        float3 wide = float3(blurredScene.eval(blurUV).rgb);
        float3 narrow = float3(sharpScene.eval(uv).rgb);
        if (edge > 0.20) {
            float2 split = outward*(rim*1.24*dp/scale);
            narrow.r = float(sharpScene.eval(uv+split).r);
            narrow.b = float(sharpScene.eval(uv-split).b);
        }
        // The broad lobe controls legibility, the narrow lobe retains the bent
        // edges of actual objects. The environment remains in the scene gamut.
        environment = float3(blurredScene.eval(blurUV+outward*29.0*dp*uBlurSize/(scale*uSharpSize)).rgb);
        // Only the very lip transmits fine detail. At the turning point
        // of the refracted ray a broad lobe suppresses stretched image streaks.
        float sharpWeight = 0.078+0.12*drop+(0.818-0.08*drop)*rim*edge;
        float3 source = mix(wide,narrow,sharpWeight);
        float y = dot(source,float3(0.213,0.715,0.072));
        source += (source-y)*0.133;
        float3 transmitted = source*(1.0-uAmbientDim*(1.0-0.28*rim));
        float3 film;
        if (uLightAppearance > 0.5) {
            float lift = 0.208+0.399*(1.0-smoothstep(0.14,0.64,y));
            film = mix(transmitted,white,lift);
        } else {
            float exposure = (1.0-0.94*uAmbientDim)*y;
            float shoulder = 0.34-0.055*uSmokeMode;
            float gain = min(1.0,shoulder/max(0.001,exposure));
            film = transmitted*gain + 0.032 + 0.046*wide;
        }
        float3 glass = mix(film,transmitted,0.72*rim);
        body = mix(body,mix(glass,environment,0.024+0.21*reflectance),coverage);
        environment = mix(white,environment,coverage);
    }
    body = mix(body,uTint.rgb,uTint.a);

    body *= 1.0-0.15*contact;
    float lightness = 0.5+0.5*q.y;
    float lift = (0.54 + 0.11*(1.0-lightness) + 0.08*uMotion);
    body = mix(body,mix(float3(0.98,0.99,1.0),environment,0.082),selected*lift);
    body += glide*(0.015+0.049*uMotion);

    // Accessible islands have two polarities. Bound luminance under the ink
    // but keep the original image and its prism at the edge of the meniscus.
    if (uAccent.a > 0.5) {
        float lum = dot(body,float3(0.213,0.715,0.072));
        float3 night = body*min(0.68,0.137/max(lum,0.001))+float3(0.002,0.009,0.025);
        float3 day = mix(body,float3(0.98,0.993,1.0),0.846);
        float3 surface = mix(night,day,uLightAppearance);
        float3 selection = mix(uAccent.rgb,float3(0.018,0.044,0.078),uLightAppearance);
        float3 inkWell = mix(surface,selection,selected*(0.965+0.027*uMotion));
        if (drop > 0.5) {
            float3 voice = mix(selection,float3(0.637,0.038,0.191),uListening);
            inkWell = mix(inkWell,voice,0.954);
        }
        float brightFace = uLightAppearance*(1.0-drop);
        body = mix(inkWell,body,mix(0.38,0.18,brightFace)*rim);
    }

    // Two large light sources graze opposite arcs. The rest of the edge
    // transmits the image, with no constant-width white outline.
    float2 key = normalize(float2(-0.55-0.24*q.x+0.21*glide,-0.88));
    float l = dot(outward,key);
    float mainLight = pow(max(0.0,l),6.0);
    float fill = pow(max(0.0,-l),9.0);
    float glint = mainLight*(0.82-0.35*q.x) + fill*(0.54+0.19*q.x);
    float hair = bell((d-0.33)/max(0.29,0.50/dp));
    float fold = bell((d-1.36)/0.74);
    float3 sourceLight = mix(white,environment,0.17);
    float occlusion = (0.086+0.083*max(0.0,outward.x))*rim*(1.0-mainLight);
    float3 reflection = sourceLight*(hair*(0.048+0.62*glint)+rim*(0.017+glint*0.095));
    reflection += float3(0.94,0.975,1.0)*(0.068*fold*fill+0.058*reflectance);
    float3 col = body*(1.0-occlusion)+reflection*uSpecularGain;
    if (uAccent.a > 0.5) {
        // A narrow outline helps locate the controls in a dim scene.
        float line = bell((d-0.43)/max(0.42,0.61/dp));
        float3 edgeInk = mix(sourceLight,float3(0.052,0.091,0.15),uLightAppearance);
        col = mix(col,edgeInk,line*(0.34+0.15*glint));
    }
    if (drop > 0.5) {
        float focus = bell((length(q-float2(-0.05,-0.25))-1.107)/0.073);
        col += sourceLight*focus*smoothstep(0.42,0.81,q.y)*0.148;
        float catchlight = bell((length(q-float2(0.16,0.28))-1.073)/0.070);
        col += sourceLight*catchlight*bell((q.x+0.36)/0.36)*0.19;
    }
    float naturalOpacity = uAccent.a > 0.5 ? 0.865+0.095*max(drop,selected) : 0.54+0.34*hair+0.24*selected;
    float opacity = mask*mix(naturalOpacity,1.0,coverage);
    float3 premul = clamp(col, float3(0.0),float3(1.0))*opacity + shadowColor;
    return half4(half3(premul),half(opacity+shadow));
}
"""

// Rounded, light-scattering solids and flat semantic signs share the same frame sampler.
private const val CRYSTAL_VOLUME_AGSL = """
uniform shader sharpScene;
uniform float2 uViewOrigin;
uniform float2 uRootSize;
uniform float2 uSharpSize;
uniform float uHasScene;
uniform float uDp;
uniform float uPulseGain;
uniform shader depthScene;
uniform shader softScene;
uniform float2 uSoftSize;
uniform float2 uEndInsets;
uniform float2 uDepthSize;
uniform float4 uBounds;
uniform float3 uCrystalBright;
uniform float3 uCrystalMid;
uniform float3 uCrystalShadow;
uniform float3 uHalf;
uniform float3 uEye;
uniform float3 uRight;
uniform float3 uDown;
uniform float2 uPrincipal;
uniform float2 uFocal;

float hash31(float3 p) {
    float3 v = fract(p * float3(0.1031,0.11369,0.13787));
    v += dot(v,v.yzx+19.19);
    return fract((v.x+v.y)*v.z);
}
float noise3(float3 p) {
    float3 i = floor(p);
    float3 u = fract(p);
    u = u*u*(3.0-2.0*u);
    float a = mix(hash31(i),hash31(i+float3(1,0,0)),u.x);
    float b = mix(hash31(i+float3(0,1,0)),hash31(i+float3(1,1,0)),u.x);
    float c = mix(hash31(i+float3(0,0,1)),hash31(i+float3(1,0,1)),u.x);
    float d = mix(hash31(i+float3(0,1,1)),hash31(i+float3(1,1,1)),u.x);
    return mix(mix(a,b,u.y),mix(c,d,u.y),u.z);
}

// Joint bilateral upsampling keeps a coarse depth cell from lifting the background
// across a sharp color transition (sleeve, hem, or a gap between legs).
float coverage(float2 pixel, float3 rgb) {
    float2 pos = pixel*uDepthSize/uSharpSize-0.5;
    float2 t = fract(pos);
    float2 origin = floor(pos)+0.5;
    float z = length(uEye);
    float sum = 0.0;
    float total = 0.0;
    for (int i=0; i<4; i++) {
        float2 cell = float2(i==1 || i==3 ? 1.0:0.0, i>=2 ? 1.0:0.0);
        float2 uv = origin+cell;
        float sampleZ = 20.0*float(depthScene.eval(uv).r);
        float3 delta = rgb-float3(sharpScene.eval(uv*uSharpSize/uDepthSize).rgb);
        float2 bilinear = 1.0-abs(cell-t);
        float w = (bilinear.x*bilinear.y)/(0.048+dot(delta,delta));
        float dz = abs(z-sampleZ)-uHalf.z;
        float matchZ = (1.0-smoothstep(0.27,0.64,dz))*step(0.1,sampleZ);
        sum += w*matchZ;
        total += w;
    }
    return smoothstep(0.062,0.891,sum/max(0.001,total));
}

// Round the intersection of the side, crown and end planes. A small taper
// derived from the outer depth bands softens the two upper corners. Unknown
// contours stay box-shaped. Both the normal and root use this same surface.
float4 crystalSurface(float3 p, float r) {
    float3 core = uHalf-r;
    float2 y = float2(-p.y,p.y);
    float2 slopes = uEndInsets / (uHalf.y*float2(0.40,0.33));
    float2 runs = max(float2(0.0),y-uHalf.y*float2(0.6,0.67));
    core.x = max(0.001,core.x-dot(runs,slopes));
    float3 gap = p-clamp(p,-core,core);
    float len = length(gap);
    float3 n = gap/max(0.00001,len);
    float slope = (runs.y>0.0? slopes.y:0.0) - (runs.x>0.0? slopes.x:0.0);
    n.y += abs(n.x)*slope;
    return float4(n, len-r);
}


half4 main(float2 p) {
    float2 extent = max(float2(1.0),uBounds.zw-uBounds.xy);
    float scale = max(uRootSize.x/uSharpSize.x,uRootSize.y/uSharpSize.y);
    float2 px = (p+uViewOrigin-0.5*uRootSize)/scale + 0.5*uSharpSize;
    float3 scene = float3(sharpScene.eval(px).rgb);
    float3 target = clamp(scene*(1.17-0.155*scene)+0.018,float3(0.0),float3(1.0));

    // Planar signs preserve the full luminous signal and the color of the original lamp.
    if (uHalf.z <= 0.0) {
        float r = 0.31*min(extent.x,extent.y);
        float2 q = abs(p-(uBounds.xy+uBounds.zw)*0.5) - 0.5*extent + r;
        float d = (length(max(q,float2(0.0))) + min(max(q.x,q.y),0.0) - r)/uDp;
        float reveal = (1.0-smoothstep(-3.2,2.0,d))*uHasScene;
        float glow = (0.34*exp(-0.037*d*d) + 0.38*exp(-0.52*d*d))*uPulseGain;
        float3 color = mix(uCrystalMid,uCrystalBright,0.42*exp(-0.42*d*d));
        return half4(half3(color*glow+scene*(1.0-glow)*reveal),half(glow+(1.0-glow)*reveal));
    }

    float2 rayUV = (p-uPrincipal)/uFocal;
    float3 ray = -uEye/length(uEye) + uRight*rayUV.x + uDown*rayUV.y;
    float3 invRay = mix(float3(-1.0),float3(1.0),step(float3(0),ray))/max(abs(ray),float3(0.00001));
    // Slabs limit work to the measured volume. Refine the entry point on the
    // rounded solid, including the fillets at a three-face intersection.
    float radius = min(0.096, min(uHalf.x,min(uHalf.y,uHalf.z))*0.302);
    float3 t0 = (-uHalf-uEye)*invRay;
    float3 t1 = ( uHalf-uEye)*invRay;
    float3 enter = min(t0,t1);
    float3 leave = max(t0,t1);
    float nearT = max(max(enter.x,enter.y),max(enter.z,0.001));
    float farT = min(min(leave.x,leave.y),leave.z);
    if (farT <= nearT) return half4(0.0);
    float footprint = max(nearT / max(1.0,min(uFocal.x,uFocal.y)),0.0001);
    float3 hit = uEye + nearT*ray;
    float4 root = crystalSurface(hit,radius);
    for (int i = 0; i < 5; ++i) {
        if (root.w < footprint*0.025) break;
        nearT += root.w/max(0.009,-dot(ray,root.xyz));
        if (nearT >= farT) return half4(0.0);
        hit = uEye + nearT*ray;
        root = crystalSurface(hit,radius);
    }
    float aa = (1.0-smoothstep(0.0,footprint*0.85,root.w))
             * smoothstep(0.0,footprint*2.0,farT-nearT);
    if (aa < 0.001) return half4(0.0);
    float3 n = normalize(root.xyz);
    float3 v = -normalize(ray);
    float front = max(0.0,-n.z);
    float crown = max(0.0,-n.y);
    float height = 0.5-0.5*hit.y/uHalf.y;
    float fresnel = pow(1.0-clamp(dot(n,v),0.0,1.0),2.0);
    float facet = 1.0-max(max(abs(n.x),abs(n.y)),abs(n.z));
    float path = clamp((farT-nearT)/(2.0*uHalf.z),0.0,1.0);

    // A fixed crystal lattice, sampled in metres, follows each face as it turns.
    // Filter the fine grain with distance so it cannot scintillate in motion.
    float3 cell = hit*201.0;
    float large = noise3(cell*0.14);
    float fine = noise3(cell);
    float seed = hash31(floor(cell*1.77));
    float sparkle = smoothstep(0.79,0.99,seed)*smoothstep(0.41,0.76,fine);
    float detail = 1.0-smoothstep(0.0028,0.009,footprint);
    float granules = ((fine-0.5)*0.142+(seed-0.5)*0.051+sparkle*0.177)*detail;
    float scatter = 0.62*front + 0.93*crown + 0.20*height + 0.12*path + facet*0.94;
    float3 transmission = mix(uCrystalShadow,uCrystalMid,smoothstep(0.0,1.07,scatter));
    float3 ice = mix(transmission,uCrystalBright,smoothstep(0.56,1.14,scatter));
    float key = 0.5-0.5*hit.x/uHalf.x;
    // Reserve peak white for bevels and individual grains. The upper face
    // must retain texture even when viewed nearly edge-on.
    float diffuseLight = 0.906+0.056*height + 0.026*key - 0.065*crown;
    float spec = 0.146*fresnel*fresnel*fresnel+0.42*facet;
    ice = clamp(ice*(diffuseLight+0.084*(large-0.5)+granules)
          + uCrystalBright*spec,0.0,1.0);

    // Every face contributes light. Depth only controls how much of the original
    // sample survives the frost. No distance-to-silhouette term in the lighting.
    float subject = 1.0;
    if (uHasScene > 0.5 && uDepthSize.x > 0.0) {
        float2 tap = float2(0.86*uDp/scale,0.0);
        float3 avg = float3(sharpScene.eval(px+tap).rgb) + float3(sharpScene.eval(px-tap).rgb)
                   + float3(sharpScene.eval(px+tap.yx).rgb) + float3(sharpScene.eval(px-tap.yx).rgb);
        subject = coverage(px,0.36*scene+0.16*avg);
    }
    float diffuse = 0.67 + 0.21*(1.0-front) + 0.05*crown + 0.085*path;
    float clarity = subject * (0.69+0.31*front) * (1.0-0.75*crown);
    float opacity = clamp((diffuse-0.573*clarity+0.128*facet+0.044*(large-0.5)
        + granules*0.17+fresnel*0.21)*uPulseGain,0.16,0.98);
    float keep = (1.0-opacity)*uHasScene;
    float3 haze = float3(softScene.eval(px*uSoftSize/uSharpSize).rgb);
    float3 original = mix(haze*0.69,target,subject);
    return half4(half3((ice*opacity+original*keep)*aa),half((opacity+keep)*aa));
}
"""

// Cloud shell: a padded silhouette filled in 2D. Dense frost lives only in the outer ring;
// the measured body keeps its own pixels, brightened, under a thin frost. No raymarch.
private const val CLOUD_SHELL_AGSL = """
uniform shader sharpScene;
uniform shader depthScene;
uniform float2 uViewOrigin;
uniform float2 uRootSize;
uniform float2 uSharpSize;
uniform float2 uDepthSize;
uniform float uHasScene;
uniform float uDp;
uniform float4 uBounds;
uniform float uRange;
uniform float uHalfZ;
uniform float uBoost;
uniform float3 uBright;
uniform float3 uMid;
uniform float3 uShadow;

float hash21(float2 p) {
    float3 v = fract(float3(p.xyx) * float3(0.1031,0.1030,0.0973));
    v += dot(v, v.yzx + 33.33);
    return fract((v.x + v.y) * v.z);
}
float noise2(float2 p) {
    float2 i = floor(p);
    float2 u = fract(p);
    u = u*u*(3.0-2.0*u);
    return mix(mix(hash21(i),hash21(i+float2(1,0)),u.x), mix(hash21(i+float2(0,1)),hash21(i+float2(1,1)),u.x), u.y);
}

// Joint bilateral depth match, as in the crystal volume: 1 on the measured body, 0 elsewhere.
float body(float2 pixel, float3 rgb) {
    float2 pos = pixel*uDepthSize/uSharpSize-0.5;
    float2 t = fract(pos);
    float2 origin = floor(pos)+0.5;
    float sum = 0.0;
    float total = 0.0;
    for (int i=0; i<4; i++) {
        float2 cell = float2(i==1 || i==3 ? 1.0:0.0, i>=2 ? 1.0:0.0);
        float2 uv = origin+cell;
        float sampleZ = 20.0*float(depthScene.eval(uv).r);
        float3 delta = rgb-float3(sharpScene.eval(uv*uSharpSize/uDepthSize).rgb);
        float2 bilinear = 1.0-abs(cell-t);
        float w = (bilinear.x*bilinear.y)/(0.048+dot(delta,delta));
        float dz = abs(uRange-sampleZ)-uHalfZ;
        sum += w*(1.0-smoothstep(0.27,0.64,dz))*step(0.1,sampleZ);
        total += w;
    }
    return smoothstep(0.062,0.891,sum/max(0.001,total));
}

half4 main(float2 p) {
    float scale = max(uRootSize.x/uSharpSize.x,uRootSize.y/uSharpSize.y);
    float2 px = (p+uViewOrigin-0.5*uRootSize)/scale + 0.5*uSharpSize;
    float3 scene = float3(sharpScene.eval(px).rgb);
    // Texture is anchored to the shell, so it travels with the target instead of crawling.
    float2 q = (p-uBounds.xy)/uDp;
    float cloud = 0.5*noise2(q/11.0) + 0.3*noise2(q/5.5) + 0.2*noise2(q/2.7);
    float grain = noise2(q*0.9);
    float vy = clamp((p.y-uBounds.y)/max(1.0,uBounds.w-uBounds.y),0.0,1.0);
    float t = clamp(0.78-0.38*vy+(cloud-0.5)*0.55,0.0,1.0);
    float3 frost = mix(uMid,uBright,t)*(0.94+0.10*grain);
    frost = clamp(frost + smoothstep(0.88,0.97,grain)*0.08, 0.0, 1.0);
    float b = 0.0;
    if (uHasScene > 0.5 && uDepthSize.x > 0.0) {
        b = body(px, scene);
    }
    float3 lit = 1.0-pow(1.0-scene,float3(1.75));
    lit = clamp((lit-0.5)*1.12+0.52,0.0,1.0);
    float fa = clamp(0.16+0.66*(1.0-b)+(cloud-0.5)*0.18+uBoost,0.0,1.0);
    if (uHasScene < 0.5) fa = max(fa,0.86);
    return half4(half3(mix(lit,frost,fa)),1.0);
}
"""

// Edges of the sampled ground corridor, with a perspective falloff into the actual paving.
private const val GROUND_LIGHT_AGSL = """
uniform float4 uNear;
uniform float4 uMid;
uniform float4 uFar;
uniform float uStop;
uniform float uBottom;
uniform float uContrast;
uniform float uInvert;
uniform shader sharpScene;
uniform float2 uRootSize;
uniform float2 uSharpSize;
uniform float uHasScene;

half4 main(float2 p) {
    float v0 = (uFar.y+uFar.w)*0.5;
    float v1 = (uMid.y+uMid.w)*0.5;
    float v2 = (uNear.y+uNear.w)*0.5;
    float4 a = p.y < v1 ? uFar : uMid;
    float4 b = p.y < v1 ? uMid : uNear;
    float2 edges = mix(a.xz,b.xz,clamp((p.y-a.yw)/max(b.yw-a.yw,float2(1.0)),float2(0),float2(1)));
    float x = abs(2.0*p.x-edges.x-edges.y)/max(2.0,edges.y-edges.x);
    float t = (p.y-v0)/max(v2-v0,1.0);
    if (x >= 1.0 || t <= 0.0 || t >= 1.0) return half4(0.0);
    float farFade = mix(smoothstep(0.0,0.13,t), smoothstep(0.0,0.03,t), uStop);
    float nearBoost = 0.72 + 0.34*t;
    float falloff = farFade * nearBoost;
    float pool = pow(max(1.0-x*x,0.0),1.45);
    float arc = x-0.90;
    float rail = exp(-arc*arc*70.0)*0.44 + exp(-arc*arc*1400.0)*0.62;
    float intensity = (0.24*pool + 0.24*rail)*falloff;
    float scale = max(uRootSize.x/uSharpSize.x,uRootSize.y/uSharpSize.y);
    float2 tex = (p-0.5*uRootSize)/scale+0.5*uSharpSize;
    float3 pavement = float3(sharpScene.eval(tex).rgb);
    float luma = dot(pavement,float3(0.2126,0.7152,0.0722));
    // Teal stays reserved exclusively for the walkable corridor; stop bar is drawn at the far boundary.
    float3 color = float3(0.14,0.97,0.80);
    color = mix(color,float3(0.64,1.0,0.96),0.58*rail);
    color = mix(color,float3(0.0,0.25,0.24),uInvert);
    float alpha = intensity * mix(0.88,1.22,uContrast) * mix(1.0,0.58+0.56*luma,uHasScene);
    return half4(half3(color*alpha),half(alpha));
}
"""

internal class CachedAgslGlassPipeline {
    val runtimeShader: RuntimeShader? by lazy { runCatching { RuntimeShader(IOS26_CRYSTAL_LIQUID_GLASS_AGSL) }.getOrNull() }
    val brush: ShaderBrush? by lazy { runtimeShader?.let { ShaderBrush(it) } }
    val crystalShader: RuntimeShader? by lazy { runCatching { RuntimeShader(CRYSTAL_VOLUME_AGSL) }.getOrNull() }
    val crystalBrush: ShaderBrush? by lazy { crystalShader?.let { ShaderBrush(it) } }
    val groundShader: RuntimeShader? by lazy { runCatching { RuntimeShader(GROUND_LIGHT_AGSL) }.getOrNull() }
    val groundBrush: ShaderBrush? by lazy { groundShader?.let { ShaderBrush(it) } }
    val shellShader: RuntimeShader? by lazy { runCatching { RuntimeShader(CLOUD_SHELL_AGSL) }.getOrNull() }
    val shellBrush: ShaderBrush? by lazy { shellShader?.let { ShaderBrush(it) } }

    private var cachedDepthBmp: Bitmap? = null
    private var cachedDepthShader: BitmapShader? = null
    private var cachedSharpBmp: Bitmap? = null
    private var cachedSharpShader: BitmapShader? = null
    private var cachedBlurBmp: Bitmap? = null
    private var cachedBlurShader: BitmapShader? = null

    private val fallbackBmp: Bitmap by lazy {
        Bitmap.createBitmap(
            intArrayOf(
                0xFF2E3E56.toInt(),
                0xFF223044.toInt(),
                0xFF28384E.toInt(),
                0xFF1C283A.toInt(),
            ),
            2,
            2,
            Bitmap.Config.ARGB_8888,
        )
    }
    private val fallbackShader: BitmapShader by lazy {
        BitmapShader(fallbackBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    fun obtainDepthShader(bitmap: Bitmap?): BitmapShader {
        if (bitmap == null || bitmap.isRecycled) return fallbackShader
        if (cachedDepthBmp !== bitmap) {
            cachedDepthBmp = bitmap
            cachedDepthShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        return cachedDepthShader ?: fallbackShader
    }

    fun obtainSharpShader(bmp: Bitmap?): Pair<BitmapShader, Boolean> {
        if (bmp == null || bmp.isRecycled) {
            cachedSharpBmp = null
            cachedSharpShader = null
            return fallbackShader to false
        }
        if (bmp !== cachedSharpBmp || cachedSharpShader == null) {
            cachedSharpBmp = bmp
            cachedSharpShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        }
        return cachedSharpShader!! to true
    }

    fun obtainBlurShader(bmp: Bitmap?): BitmapShader {
        if (bmp == null || bmp.isRecycled) {
            cachedBlurBmp = null
            cachedBlurShader = null
            return fallbackShader
        }
        if (bmp !== cachedBlurBmp || cachedBlurShader == null) {
            cachedBlurBmp = bmp
            cachedBlurShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
        }
        return cachedBlurShader!!
    }
}

@Composable
internal fun rememberAgslGlassPipeline(): CachedAgslGlassPipeline = remember { CachedAgslGlassPipeline() }

internal fun DrawScope.drawCrystalVolume(
    pipeline: CachedAgslGlassPipeline,
    backdrop: OpticalGlassBackdropState,
    viewOriginInRoot: Offset,
    bounds: Rect,
    box: Projected3DCuboid?,
    crystalBright: Color,
    crystalMid: Color,
    crystalShadow: Color,
    pulseGain: Float,
): Boolean {
    val shader = pipeline.crystalShader ?: return false
    val brush = pipeline.crystalBrush ?: return false
    val pad = min(48.dp.toPx(), max(12.dp.toPx(), 0.24f * bounds.width))
    val region = bounds.inflate(pad).intersect(Rect(Offset.Zero, size))
    if (region.isEmpty) return true
    shader.bindScene(pipeline, backdrop, size)
    shader.setFloatUniform("uViewOrigin", viewOriginInRoot.x, viewOriginInRoot.y)
    shader.setFloatUniform("uDp", density)
    shader.setFloatUniform("uPulseGain", pulseGain)
    val depth = backdrop.depthTexture?.takeUnless { it.isRecycled }
    val soft = backdrop.blurredAndroidBitmap
    shader.setInputShader("softScene", pipeline.obtainBlurShader(soft))
    shader.setFloatUniform("uSoftSize", (soft?.width ?: 2).toFloat(), (soft?.height ?: 2).toFloat())
    shader.setFloatUniform("uEndInsets", box?.endInsets?.x ?: 0f, box?.endInsets?.y ?: 0f)
    shader.setInputShader("depthScene", pipeline.obtainDepthShader(depth))
    shader.setFloatUniform("uDepthSize", depth?.width?.toFloat() ?: 0f, depth?.height?.toFloat() ?: 0f)
    shader.setFloatUniform("uBounds", bounds.left, bounds.top, bounds.right, bounds.bottom)
    shader.setFloatUniform("uCrystalBright", crystalBright.red, crystalBright.green, crystalBright.blue)
    shader.setFloatUniform("uCrystalMid", crystalMid.red, crystalMid.green, crystalMid.blue)
    shader.setFloatUniform("uCrystalShadow", crystalShadow.red, crystalShadow.green, crystalShadow.blue)
    shader.setFloatUniform("uHalf", box?.half?.x ?: 0f, box?.half?.y ?: 0f, box?.half?.z ?: 0f)
    if (box != null) {
        shader.setFloatUniform("uEye", box.eye.x, box.eye.y, box.eye.z)
        shader.setFloatUniform("uRight", box.right.x, box.right.y, box.right.z)
        shader.setFloatUniform("uDown", box.down.x, box.down.y, box.down.z)
        shader.setFloatUniform("uPrincipal", size.width * box.principal.x, size.height * box.principal.y)
        shader.setFloatUniform("uFocal", size.width * box.focal.x, size.height * box.focal.y)
    }
    drawRect(brush = brush, topLeft = region.topLeft, size = region.size)
    return true
}

private fun RuntimeShader.bindScene(
    pipeline: CachedAgslGlassPipeline,
    backdrop: OpticalGlassBackdropState,
    size: Size,
) {
    val (sharp, valid) = pipeline.obtainSharpShader(backdrop.sharpAndroidBitmap)
    setInputShader("sharpScene", sharp)
    setFloatUniform("uHasScene", if (valid) 1f else 0f)
    setFloatUniform("uRootSize", max(backdrop.rootWidthPx, size.width), max(backdrop.rootHeightPx, size.height))
    setFloatUniform("uSharpSize", (backdrop.sharpAndroidBitmap?.width ?: 2).toFloat(),
        (backdrop.sharpAndroidBitmap?.height ?: 2).toFloat())
}

/** Fills [shell] with the cloud-shell frost. Returns false when the runtime shader is unavailable. */
internal fun DrawScope.drawCloudShellFill(
    pipeline: CachedAgslGlassPipeline,
    backdrop: OpticalGlassBackdropState,
    viewOriginInRoot: Offset,
    shell: Path,
    shellBounds: Rect,
    box: Projected3DCuboid,
    depthM: Float?,
    bright: Color,
    mid: Color,
    shadow: Color,
    boost: Float,
): Boolean {
    val shader = pipeline.shellShader ?: return false
    val brush = pipeline.shellBrush ?: return false
    shader.bindScene(pipeline, backdrop, size)
    val depth = backdrop.depthTexture?.takeUnless { it.isRecycled }
    shader.setInputShader("depthScene", pipeline.obtainDepthShader(depth))
    shader.setFloatUniform("uDepthSize", depth?.width?.toFloat() ?: 0f, depth?.height?.toFloat() ?: 0f)
    shader.setFloatUniform("uViewOrigin", viewOriginInRoot.x, viewOriginInRoot.y)
    shader.setFloatUniform("uDp", density)
    shader.setFloatUniform("uBounds", shellBounds.left, shellBounds.top, shellBounds.right, shellBounds.bottom)
    val e = box.eye
    val measured = depthM?.takeIf { it > 0.1f }
    shader.setFloatUniform("uRange", measured ?: kotlin.math.sqrt(e.x * e.x + e.y * e.y + e.z * e.z))
    shader.setFloatUniform("uHalfZ", if (measured != null) 0.12f else box.half.z)
    shader.setFloatUniform("uBoost", boost)
    shader.setFloatUniform("uBright", bright.red, bright.green, bright.blue)
    shader.setFloatUniform("uMid", mid.red, mid.green, mid.blue)
    shader.setFloatUniform("uShadow", shadow.red, shadow.green, shadow.blue)
    drawPath(shell, brush)
    return true
}

internal fun DrawScope.drawGroundLight(
    pipeline: CachedAgslGlassPipeline,
    backdrop: OpticalGlassBackdropState,
    polygon: List<Offset>,
    stop: Boolean,
    enhanced: Boolean,
    inverted: Boolean,
) {
    // DepthSpaceProjector orders the left flank near → far and the right flank far → near.
    if (polygon.size < 4 || polygon.size % 2 != 0) return
    val last = polygon.lastIndex
    val apex = last / 2
    val rawLeft = polygon[0]
    val rawRight = polygon[last]
    val farL = polygon[apex]
    val farR = polygon[apex+1]
    val bottom = if (enhanced) size.height else size.height - 82.dp.toPx()
    val farY = (farL.y + farR.y) * 0.5f
    fun extrapolateToBottom(farPt: Offset, nearPt: Offset): Offset {
        val dy = nearPt.y - farPt.y
        if (dy <= 2f) return Offset(nearPt.x, bottom)
        val t = (bottom - farPt.y) / dy
        val x = (farPt.x + (nearPt.x - farPt.x) * t).coerceIn(-0.18f * size.width, 1.18f * size.width)
        return Offset(x, bottom)
    }
    val rawNearY = (rawLeft.y + rawRight.y) * 0.5f
    // Extend from the measured near slice down to the wearer's feet at the panel base.
    val left = if (rawNearY in (farY + 8f)..bottom) extrapolateToBottom(farL, rawLeft) else Offset(rawLeft.x, min(rawLeft.y, bottom))
    val right = if (rawNearY in (farY + 8f)..bottom) extrapolateToBottom(farR, rawRight) else Offset(rawRight.x, min(rawRight.y, bottom))
    val nearY = (left.y + right.y) * 0.5f
    // Skip drawing a corridor stub shorter than 18% of screen height.
    if (nearY - farY < 0.18f * size.height) return
    val midL = (left + farL) * 0.5f
    val midR = (right + farR) * 0.5f
    val allX = listOf(left.x, right.x, midL.x, midR.x, farL.x, farR.x)
    val region = Rect(
        allX.min().coerceAtLeast(0f),
        min(farL.y, farR.y).coerceAtLeast(0f),
        allX.max().coerceAtMost(size.width),
        min(bottom, max(left.y, right.y)),
    )
    if (region.isEmpty) return
    val shader = pipeline.groundShader
    val brush = pipeline.groundBrush
    if (shader == null || brush == null) {
        val color = Color(0x5524F7CC)
        drawLine(Brush.verticalGradient(listOf(Color.Transparent, color, color),
            region.top, region.bottom), (farL+farR)*0.5f, (left+right)*0.5f, 4.dp.toPx())
    } else {
        shader.bindScene(pipeline, backdrop, size)
        shader.setFloatUniform("uNear", left.x, left.y, right.x, right.y)
        shader.setFloatUniform("uMid", midL.x, midL.y, midR.x, midR.y)
        shader.setFloatUniform("uFar", farL.x, farL.y, farR.x, farR.y)
        shader.setFloatUniform("uStop", if (stop) 1f else 0f)
        shader.setFloatUniform("uBottom", bottom)
        shader.setFloatUniform("uContrast", if (enhanced) 1f else 0f)
        shader.setFloatUniform("uInvert", if (inverted) 1f else 0f)
        drawRect(brush = brush, topLeft = region.topLeft, size = region.size)
    }
    if (stop) {
        val pad = Offset(6.dp.toPx(), 0f)
        val stopCol = if (inverted) Color(0xFF005B88) else Color(0xFF7DD8FF)
        drawLine(stopCol.copy(alpha = 0.30f), farL - pad, farR + pad, strokeWidth = 7.5.dp.toPx())
        drawLine(stopCol, farL - pad, farR + pad, strokeWidth = 3.2.dp.toPx())
    }
}

/**
 * Apple iOS 26 `GlassEffectContainer(spacing:)` equivalent in Compose.
 */
@Composable
fun GlassEffectContainer(
    modifier: Modifier = Modifier,
    mergeSpacing: Dp = 12.dp,
    selection: GlassSelection? = null,
    spec: GlassEffectSpec = GlassEffectSpec.Regular,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val scopeImpl = remember { GlassEffectContainerScopeImpl() }
    val backdrop = LocalOpticalGlassBackdrop.current
    val pipeline = rememberAgslGlassPipeline()
    val density = LocalDensity.current
    var containerBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    val dpPx = density.density
    val mergePx = with(density) { mergeSpacing.toPx() }
    val refractPx = with(density) { spec.refractionDp.toPx() }
    val bevelPx = with(density) { spec.bevelDp.toPx() }

    CompositionLocalProvider(LocalGlassContainerScope provides scopeImpl) {
        Box(
            modifier = modifier
                .onGloballyPositioned { coords ->
                    containerBoundsInRoot = coords.boundsInRoot()
                }
                .drawBehind {
                    val items = scopeImpl.children.values
                        .filter { it.boundsInRoot.width > 2f && it.boundsInRoot.height > 2f }
                        .sortedBy { it.boundsInRoot.left }
                        .take(5)
                    if (items.isEmpty()) return@drawBehind

                    val localShapes = items.map { child ->
                        val lx = child.boundsInRoot.center.x - containerBoundsInRoot.left
                        val ly = child.boundsInRoot.center.y - containerBoundsInRoot.top
                        val hw = child.boundsInRoot.width * 0.5f
                        val hh = child.boundsInRoot.height * 0.5f
                        FloatArray(5).apply {
                            this[0] = lx
                            this[1] = ly
                            this[2] = hw
                            this[3] = hh
                            this[4] = child.cornerRadiusPx
                        }
                    }

                    val focus = selection?.let { active ->
                        val index = items.indexOfFirst { it.id == active.childId }
                        val parent = localShapes.getOrNull(index) ?: return@let null
                        if (active.count <= 0) return@let null
                        val inset = active.inset.toPx()
                        val slot = 2f * (parent[2] - inset) / active.count
                        val center = parent[0] - parent[2] + inset +
                            (active.index.coerceIn(0f, active.count-1f) + 0.5f) * slot
                        val radius = (parent[3]-inset).coerceAtLeast(1f)
                        val halfWidth = slot * (0.5f + 0.031f*active.motion)
                        Rect(center-halfWidth, parent[1]-radius, center+halfWidth, parent[1]+radius)
                    }

                    drawAgslLiquidGlassPass(
                        pipeline = pipeline,
                        backdrop = backdrop,
                        viewOriginInRoot = containerBoundsInRoot.topLeft,
                        shapes = localShapes,
                        focus = focus ?: Rect.Zero,
                        motion = selection?.motion ?: 0f,
                        mergeK = mergePx,
                        spec = spec,
                        dpPx = dpPx,
                        refractPx = refractPx,
                        bevelPx = bevelPx,
                    )
                },
            contentAlignment = contentAlignment,
            content = content,
        )
    }
}

@Composable
fun Modifier.glassContainerItem(
    id: String,
    cornerRadius: Dp = 22.dp,
): Modifier {
    val container = LocalGlassContainerScope.current
    val density = LocalDensity.current
    val rPx = with(density) { cornerRadius.toPx() }

    if (container == null) {
        return this.glassEffect(cornerRadius = cornerRadius)
    }

    DisposableEffect(container, id) {
        onDispose { container.remove(id) }
    }

    return this.onGloballyPositioned { coords ->
        container.upsert(id, coords.boundsInRoot(), rPx)
    }
}

@Composable
fun Modifier.glassEffect(
    spec: GlassEffectSpec = GlassEffectSpec.Regular,
    cornerRadius: Dp = 24.dp,
): Modifier {
    val backdrop = LocalOpticalGlassBackdrop.current
    val pipeline = rememberAgslGlassPipeline()
    val density = LocalDensity.current
    var boundsInRoot by remember { mutableStateOf(Rect.Zero) }
    val dpPx = density.density
    val rPx = with(density) { cornerRadius.toPx() }
    val refractPx = with(density) { spec.refractionDp.toPx() }
    val bevelPx = with(density) { spec.bevelDp.toPx() }

    return this
        .onGloballyPositioned { coords ->
            boundsInRoot = coords.boundsInRoot()
        }
        .drawBehind {
            if (size.width < 2f || size.height < 2f) return@drawBehind
            val singleShape = listOf(
                floatArrayOf(
                    size.width * 0.5f,
                    size.height * 0.5f,
                    size.width * 0.5f,
                    size.height * 0.5f,
                    min(rPx, min(size.width, size.height) * 0.5f),
                ),
            )
            drawAgslLiquidGlassPass(
                pipeline = pipeline,
                backdrop = backdrop,
                viewOriginInRoot = boundsInRoot.topLeft,
                shapes = singleShape,
                mergeK = 0f,
                spec = spec,
                dpPx = dpPx,
                refractPx = refractPx,
                bevelPx = bevelPx,
            )
        }
}

private fun DrawScope.drawAgslLiquidGlassPass(
    pipeline: CachedAgslGlassPipeline,
    backdrop: OpticalGlassBackdropState,
    viewOriginInRoot: Offset,
    shapes: List<FloatArray>,
    mergeK: Float,
    spec: GlassEffectSpec,
    dpPx: Float,
    refractPx: Float,
    bevelPx: Float,
    focus: Rect = Rect.Zero,
    motion: Float = 0f,
) {
    val shader = pipeline.runtimeShader
    val brush = pipeline.brush
    if (shader != null && brush != null) {
        val live = backdrop.registeredGlass
        val sharp = live?.detail ?: backdrop.sharpAndroidBitmap
        val blur = live?.frost ?: backdrop.blurredAndroidBitmap
        val (sharpShader, hasRealScene) = pipeline.obtainSharpShader(sharp)
        val blurShader = pipeline.obtainBlurShader(blur)
        fun vector(name: String, p: Vec3?) = shader.setFloatUniform(name, p?.x ?: 0f, p?.y ?: 0f, p?.z ?: 0f)
        vector("uCameraOrigin", live?.projection?.corner)
        vector("uCameraDx", live?.projection?.across)
        vector("uCameraDy", live?.projection?.down)

        shader.setInputShader("sharpScene", sharpShader)
        shader.setInputShader("blurredScene", blurShader)

        val rootW = backdrop.rootWidthPx.coerceAtLeast(size.width.coerceAtLeast(1f))
        val rootH = backdrop.rootHeightPx.coerceAtLeast(size.height.coerceAtLeast(1f))
        val sharpW = (sharp?.width ?: 2).toFloat()
        val sharpH = (sharp?.height ?: 2).toFloat()
        val blurW = (blur?.width ?: 2).toFloat()
        val blurH = (blur?.height ?: 2).toFloat()

        shader.setFloatUniform("uViewOrigin", viewOriginInRoot.x, viewOriginInRoot.y)
        shader.setFloatUniform("uRootSize", rootW, rootH)
        shader.setFloatUniform("uSharpSize", sharpW, sharpH)
        shader.setFloatUniform("uBlurSize", blurW, blurH)
        shader.setFloatUniform("uHasScene", if (hasRealScene) 1f else 0f)
        shader.setFloatUniform("uAmbientDim", backdrop.ambientDarkenAlpha)
        shader.setFloatUniform("uDp", dpPx.coerceAtLeast(1f))
        shader.setFloatUniform("uSmokeMode", if (spec.isHighContrastSmoke) 1f else 0f)
        shader.setFloatUniform("uLightAppearance", if (spec.lightAppearance) 1f else 0f)

        val count = shapes.size.coerceIn(1, 5)
        shader.setIntUniform("uShapeCount", count)
        shader.setFloatUniform("uMergeK", mergeK)

        fun shapeAt(idx: Int): FloatArray = shapes.getOrElse(idx) { shapes[0] }
        val s0 = shapeAt(0)
        val s1 = shapeAt(1)
        val s2 = shapeAt(2)
        val s3 = shapeAt(3)
        val s4 = shapeAt(4)

        shader.setFloatUniform("uShape0", s0[0], s0[1], s0[2], s0[3])
        shader.setFloatUniform("uShape1", s1[0], s1[1], s1[2], s1[3])
        shader.setFloatUniform("uShape2", s2[0], s2[1], s2[2], s2[3])
        shader.setFloatUniform("uShape3", s3[0], s3[1], s3[2], s3[3])
        shader.setFloatUniform("uShape4", s4[0], s4[1], s4[2], s4[3])
        shader.setFloatUniform("uRadii03", s0[4], s1[4], s2[4], s3[4])
        shader.setFloatUniform("uRadius4", s4[4])

        shader.setFloatUniform("uTint", spec.tint.red, spec.tint.green, spec.tint.blue, spec.tint.alpha)
        shader.setFloatUniform("uRefractPx", refractPx)
        shader.setFloatUniform("uBevelPx", bevelPx)
        shader.setFloatUniform("uFocus", focus.center.x, focus.center.y, focus.width*0.5f, focus.height*0.5f)
        shader.setFloatUniform("uMotion", motion)
        val accent = spec.accessibilityAccent
        shader.setFloatUniform("uAccent", accent.red, accent.green, accent.blue, accent.alpha)
        shader.setFloatUniform("uListening", if (spec.listening) 1f else 0f)
        shader.setFloatUniform(
            "uSpecularGain",
            when {
                spec.isProminent -> 1.15f
                spec.isInteractive -> 1.05f
                else -> 0.96f
            },
        )

        val pad = 16f * dpPx.coerceAtLeast(1f)
        drawRect(
            brush = brush,
            topLeft = Offset(-pad, -pad),
            size = Size(size.width + pad * 2f, size.height + pad * 2f),
        )
        return
    }

    val accent = spec.accessibilityAccent
    val accessible = accent.alpha > 0.5f
    val surface = when {
        accessible && spec.lightAppearance -> Color(0xF0F8FCFF)
        accessible -> Color(0xEB0B1422)
        spec.lightAppearance -> Color(0xC8E8F5FF)
        else -> Color(0x991C2E41)
    }
    val selected = if (spec.lightAppearance) Color(0xFF061327) else accent
    val voice = if (spec.listening) Color(0xFFA20A31) else selected
    for (s in shapes) {
        val tl = Offset(s[0] - s[2], s[1] - s[3])
        val sz = Size(s[2] * 2f, s[3] * 2f)
        val cr = CornerRadius(s[4], s[4])
        drawRoundRect(color = if (accessible && abs(sz.width - sz.height) < dpPx) voice else surface,
            topLeft = tl, size = sz, cornerRadius = cr)
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xB8FFFFFF), Color(0x18FFFFFF), Color(0x66FFFFFF)),
                start = tl,
                end = Offset(tl.x + sz.width, tl.y + sz.height),
            ),
            topLeft = tl,
            size = sz,
            cornerRadius = cr,
            style = Stroke(width = 0.85f),
        )
    }
    if (!focus.isEmpty) {
        drawRoundRect(if (accessible) selected else Color.White.copy(alpha = 0.66f), focus.topLeft, focus.size, CornerRadius(focus.height*0.5f))
    }
}
