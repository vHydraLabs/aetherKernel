package dev.aether.kernelmanager.ui.ios

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.ui.theme.Ios
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** iOS switch: 51×31 track; the knob stretches while held and springs across. */
@Composable
fun IosSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true, onColor: Color = Ios.colors.green) {
    val c = Ios.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val track by animateColorAsState(if (checked) onColor else c.fill, Motion.smooth(), label = "track")
    val knobW by animateDpAsState(if (pressed && enabled) 34.dp else 27.dp, Motion.bouncy(), label = "knobW")
    val x by animateDpAsState(if (checked) 51.dp - 2.dp - knobW else 2.dp, Motion.bouncy(), label = "knobX")
    Box(
        Modifier
            .size(51.dp, 31.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .background(track)
            .toggleable(checked, source, null, enabled, Role.Switch, onCheckedChange),
    ) {
        Box(
            Modifier
                .offset(x = x, y = 2.dp)
                .size(knobW, 27.dp)
                .shadow(3.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

/** Capsule segmented control with a sliding, springy thumb. */
@Composable
fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Ios.colors
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .background(c.fill)
            .padding(3.dp),
    ) {
        val segW: Dp = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(segW * selected.coerceIn(0, options.lastIndex.coerceAtLeast(0)), Motion.bouncy(), label = "seg")
        Box(
            Modifier
                .offset(x = x)
                .width(segW)
                .fillMaxHeight()
                .shadow(2.dp, CircleShape)
                .background(c.thumb, CircleShape),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { i, o ->
                Box(
                    Modifier
                        .width(segW)
                        .fillMaxHeight()
                        .pointerInput(enabled, i) { detectTapGestures { if (enabled && i != selected) onSelect(i) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(o, style = Ios.type.footnote, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = c.label, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Knob(active: Boolean, modifier: Modifier) {
    val s by animateFloatAsState(if (active) 1.18f else 1f, Motion.bouncy(), label = "knob")
    Box(
        modifier
            .size(KnobSize)
            .graphicsLayer { scaleX = s; scaleY = s }
            .shadow(4.dp, CircleShape)
            .background(Color.White, CircleShape),
    )
}

private val KnobSize = 28.dp

private fun snap(f: Float, range: ClosedFloatingPointRange<Float>, steps: Int): Float {
    val span = range.endInclusive - range.start
    val g = f.coerceIn(0f, 1f)
    val q = if (steps > 0) { val n = steps + 1; (g * n).roundToInt().toFloat() / n } else g
    return range.start + q * span
}

/**
 * Thin iOS-style slider with one or two white knobs that swell while held.
 * Values snap to [steps] intermediate positions, so a frequency slider can
 * only land on table entries.
 */
@Composable
private fun SliderCore(
    values: List<Float>,
    onChange: (index: Int, value: Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onFinished: (() -> Unit)?,
) {
    val c = Ios.colors
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val fr = values.map { ((it - range.start) / span).coerceIn(0f, 1f) }
    var active by remember { mutableStateOf(-1) }
    val change by rememberUpdatedState(onChange)
    val finished by rememberUpdatedState(onFinished)
    val current by rememberUpdatedState(fr)
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .pointerInput(enabled, range, steps) {
                if (!enabled) return@pointerInput
                val pad = KnobSize.toPx() / 2
                fun frac(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val f0 = frac(down.position.x)
                    val idx = if (current.size < 2) 0 else {
                        val d0 = kotlin.math.abs(f0 - current[0]); val d1 = kotlin.math.abs(f0 - current[1])
                        if (d1 < d0 || (d1 == d0 && f0 > current[1])) 1 else 0
                    }
                    active = idx
                    change(idx, snap(f0, range, steps))
                    drag(down.id) { ch -> change(idx, snap(frac(ch.position.x), range, steps)); ch.consume() }
                    active = -1
                    finished?.invoke()
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val travel = maxWidth - KnobSize
        Canvas(Modifier.fillMaxWidth().height(4.dp).padding(horizontal = KnobSize / 2)) {
            val y = size.height / 2
            drawLine(c.fill, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
            val from = if (fr.size > 1) fr[0] else 0f
            val to = fr.last()
            drawLine(c.accent, Offset(size.width * from, y), Offset(size.width * to, y), size.height, StrokeCap.Round)
        }
        fr.forEachIndexed { i, f -> Knob(active == i, Modifier.offset(x = travel * f)) }
    }
}

@Composable
fun IosSlider(value: Float, onValueChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, enabled: Boolean, steps: Int = 0, onFinished: (() -> Unit)? = null) =
    SliderCore(listOf(value), { _, v -> onValueChange(v) }, range, steps, enabled, onFinished)

@Composable
fun IosRangeSlider(value: ClosedFloatingPointRange<Float>, onValueChange: (ClosedFloatingPointRange<Float>) -> Unit, range: ClosedFloatingPointRange<Float>, steps: Int, enabled: Boolean) =
    SliderCore(listOf(value.start, value.endInclusive), { i, v ->
        onValueChange(if (i == 0) minOf(v, value.endInclusive)..value.endInclusive else value.start..maxOf(v, value.start))
    }, range, steps, enabled, null)

enum class ButtonStyle { Prominent, Tinted, Glass, Destructive }

/** Capsule button (iOS 26 "glass" / "prominent" button shapes). */
@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, style: ButtonStyle = ButtonStyle.Prominent, small: Boolean = false) {
    val c = Ios.colors
    val (bg, fg) = when (style) {
        ButtonStyle.Prominent -> c.accent to Color.White
        ButtonStyle.Tinted -> c.accent.copy(alpha = 0.15f) to c.accent
        ButtonStyle.Glass -> c.fill to c.label
        ButtonStyle.Destructive -> c.red.copy(alpha = 0.15f) to c.red
    }
    Box(
        modifier
            .height(if (small) 34.dp else 50.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .pressable(enabled, onClick = onClick)
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = if (small) 16.dp else 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = if (small) Ios.type.subheadline else Ios.type.headline, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}

/** The classic 8-spoke activity indicator. */
@Composable
fun Spinner(modifier: Modifier = Modifier.size(20.dp), color: Color = Ios.colors.secondaryLabel) {
    val t = rememberInfiniteTransition(label = "spin")
    val step by t.animateFloat(0f, 8f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart), label = "step")
    Canvas(modifier) {
        val r = size.minDimension / 2
        val head = step.toInt()
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0 - 90.0)
            val fade = ((i - head + 8) % 8) / 8f
            drawLine(
                color.copy(alpha = 0.25f + 0.75f * (1f - fade)),
                Offset(center.x + (r * 0.45f) * cos(a).toFloat(), center.y + (r * 0.45f) * sin(a).toFloat()),
                Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()),
                strokeWidth = r * 0.22f, cap = StrokeCap.Round,
            )
        }
    }
}

/** Activity-style ring for a value in [0,1], animated with a spring. */
@Composable
fun Ring(fraction: Float, color: Color, modifier: Modifier = Modifier.size(84.dp), stroke: Dp = 11.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), Motion.gentle(), label = "ring")
    Canvas(modifier) {
        val w = stroke.toPx()
        val inset = w / 2
        val arcSize = androidx.compose.ui.geometry.Size(size.width - w, size.height - w)
        drawArc(color.copy(alpha = 0.2f), 0f, 360f, false, Offset(inset, inset), arcSize,
            style = androidx.compose.ui.graphics.drawscope.Stroke(w))
        drawArc(color, -90f, 360f * f, false, Offset(inset, inset), arcSize,
            style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = StrokeCap.Round))
    }
}

/** Thin capsule bar for a value in [0,1]. */
@Composable
fun Bar(fraction: Float, color: Color = Ios.colors.accent, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), Motion.gentle(), label = "bar")
    val track = Ios.colors.fill
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val y = size.height / 2
        drawLine(track, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
        if (f > 0f) drawLine(color, Offset(0f, y), Offset(size.width * f, y), size.height, StrokeCap.Round)
    }
}

@Composable
fun Spacing(content: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

fun khz(f: Long?): String = when {
    f == null -> "—"
    f >= 1_000_000 -> String.format(Locale.US, "%.2f GHz", f / 1_000_000.0)
    else -> "${f / 1000} MHz"
}

fun hz(f: Long?): String = f?.let { "${it / 1_000_000} MHz" } ?: "—"

fun celsius(c: Double?): String = c?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"

fun bytes(b: Long?): String = when {
    b == null -> "—"
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", b / (1L shl 20).toDouble())
    else -> "${b / 1024} KB"
}
