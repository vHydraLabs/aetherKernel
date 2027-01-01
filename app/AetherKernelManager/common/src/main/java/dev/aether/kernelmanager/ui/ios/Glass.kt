package dev.aether.kernelmanager.ui.ios

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.ui.theme.Ios
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** The content layer that glass blurs. Null where no blur source exists (dialogs). */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** 0 = clear glass, 1 = tinted glass (the app's equivalent of iOS 27's slider). */
val LocalGlassTint = compositionLocalOf { 0.4f }

/** iOS-like springs: quick, slightly bouncy for movement, critically damped for fades. */
object Motion {
    fun <T> bouncy() = spring<T>(dampingRatio = 0.72f, stiffness = 420f)
    fun <T> smooth() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f)
    fun <T> gentle() = spring<T>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
}

/**
 * A "Liquid Glass"-style surface: the content behind is blurred and tinted,
 * with a bright rim on top and a darker edge below for separation (the
 * iOS 27 refinements), and refracted at its edge (liquid). Without a blur source it
 * falls back to a translucent fill.
 */
@Composable
fun Modifier.glass(shape: Shape, elevation: Dp = 0.dp, tint: Color? = null): Modifier {
    val c = Ios.colors
    val haze = LocalHaze.current
    val level = LocalGlassTint.current
    val base = tint ?: if (c.dark) Color(0xFF26262A) else Color.White
    val alpha = 0.18f + 0.62f * level
    val rim = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (c.dark) 0.30f else 0.95f),
        0.45f to Color.White.copy(alpha = if (c.dark) 0.06f else 0.25f),
        1f to Color.Black.copy(alpha = if (c.dark) 0.55f else 0.10f),
    )
    val blurred = if (haze != null) {
        Modifier.hazeEffect(
            state = haze,
            style = HazeStyle(
                backgroundColor = c.background,
                tints = listOf(HazeTint(base.copy(alpha = alpha))),
                blurRadius = 22.dp,
                noiseFactor = 0f,
            ),
        )
    } else {
        Modifier.background(base.copy(alpha = maxOf(alpha, 0.94f)))
    }
    return this
        .then(if (elevation > 0.dp) Modifier.shadow(elevation, shape, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.22f)) else Modifier)
        .liquid(shape, c.dark)
        .clip(shape)
        .then(blurred)
        .border(0.8.dp, rim, shape)
}

/**
 * Liquid glass refraction (AGSL, Android 13+): inside the shape, what is drawn near
 * the edge is sampled from further in, as a thick glass edge bends light, and the rim
 * gets a specular highlight from the top left. The same shader as aetherOS' SystemUI
 * (aetheros/systemui/java/.../Glass.java); `aetheros/systemui/check_agsl.py` compiles
 * both with Skia. It refracts this layer: the blurred page behind (Haze) and, within
 * the bezel only, the content near the edge.
 */
internal const val LIQUID_SHADER = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bezel;
uniform float depth;
uniform float highlight;
float sd(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
half4 main(float2 fc) {
  float2 c = size * 0.5;
  float2 p = fc - c;
  float r = min(radius, min(c.x, c.y));
  float inside = -sd(p, c, r);
  float2 g = float2(sd(p + float2(1.0, 0.0), c, r) - sd(p - float2(1.0, 0.0), c, r),
                    sd(p + float2(0.0, 1.0), c, r) - sd(p - float2(0.0, 1.0), c, r));
  float gl = length(g);
  float2 n = gl > 0.0001 ? g / gl : float2(0.0, 0.0);
  float t = clamp(1.0 - inside / max(bezel, 1.0), 0.0, 1.0);
  float lens = 1.0 - sqrt(max(1.0 - t * t, 0.0));
  float2 q = clamp(fc - n * depth * lens, float2(0.5), size - 0.5);
  float4 col = float4(content.eval(q));
  float key = pow(clamp(dot(n, float2(-0.6, -0.8)), 0.0, 1.0), 1.5);
  float fill = 0.35 * pow(clamp(dot(n, float2(0.6, 0.8)), 0.0, 1.0), 1.5);
  float line = 1.0 - smoothstep(0.0, 2.5, inside);
  float glow = highlight * (line * 0.6 + lens * 0.22) * (key + fill);
  float a = max(col.a, glow);
  return half4(min(col.rgb + float3(glow), float3(a)), a);
}
"""

/** Corner radius of [shape] at [size], in px (a pill: half its height). */
private fun cornerRadius(shape: Shape, size: Size, density: Density): Float =
    when (val o = shape.createOutline(size, LayoutDirection.Ltr, density)) {
        is Outline.Rounded -> o.roundRect.topLeftCornerRadius.x
        is Outline.Rectangle -> 0f
        is Outline.Generic -> minOf(size.width, size.height) / 2f
    }

/** The refraction layer; nothing before Android 13, for edge-to-edge bars or if it fails. */
fun Modifier.liquid(shape: Shape, dark: Boolean): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shape === RectangleShape) return this
    return graphicsLayer {
        val w = size.width
        val h = size.height
        renderEffect = if (w < 1f || h < 1f) null else runCatching {
            val short = minOf(w, h)
            val s = RuntimeShader(LIQUID_SHADER)
            s.setFloatUniform("size", w, h)
            s.setFloatUniform("radius", cornerRadius(shape, size, this))
            s.setFloatUniform("bezel", minOf(14.dp.toPx(), short * 0.3f))
            s.setFloatUniform("depth", minOf(8.dp.toPx(), short * 0.15f))
            s.setFloatUniform("highlight", if (dark) 0.75f else 0.45f)
            RenderEffect.createRuntimeShaderEffect(s, "content").asComposeRenderEffect()
        }.getOrNull()
        this.shape = shape
        clip = true
    }
}

/** Tap target that shrinks slightly while pressed and springs back, like iOS buttons. */
@Composable
fun Modifier.pressable(enabled: Boolean = true, scaleTo: Float = 0.96f, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) scaleTo else 1f, Motion.bouncy(), label = "press")
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
}
