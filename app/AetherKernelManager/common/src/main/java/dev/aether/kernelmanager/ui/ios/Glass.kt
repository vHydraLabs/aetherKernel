package dev.aether.kernelmanager.ui.ios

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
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
 * iOS 27 refinements). Without a blur source it falls back to a translucent fill.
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
        .clip(shape)
        .then(blurred)
        .border(0.8.dp, rim, shape)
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
