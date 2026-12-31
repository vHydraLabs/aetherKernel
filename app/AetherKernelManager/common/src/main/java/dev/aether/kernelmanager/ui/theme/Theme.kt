package dev.aether.kernelmanager.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Aether's iOS-style palette: grouped backgrounds, label hierarchy and the
 * system accent colours, in light and dark. Values follow the usual iOS
 * semantic colours; nothing here is an Apple asset.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    val background: Color,      // grouped background
    val group: Color,           // inset group / card
    val groupPressed: Color,
    val elevated: Color,        // alerts, menus
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val fill: Color,            // control tracks, segmented background
    val thumb: Color,           // segmented thumb, switch knob
    val accent: Color,
    val green: Color, val red: Color, val orange: Color, val yellow: Color,
    val teal: Color, val indigo: Color, val purple: Color, val pink: Color, val gray: Color,
)

private val Light = Palette(
    dark = false,
    background = Color(0xFFF2F2F7), group = Color.White, groupPressed = Color(0xFFE5E5EA), elevated = Color(0xFFF9F9F9),
    label = Color.Black, secondaryLabel = Color(0x993C3C43), tertiaryLabel = Color(0x4D3C3C43),
    separator = Color(0x4A3C3C43), fill = Color(0x29787880), thumb = Color.White,
    accent = Color(0xFF007AFF),
    green = Color(0xFF34C759), red = Color(0xFFFF3B30), orange = Color(0xFFFF9500), yellow = Color(0xFFFFCC00),
    teal = Color(0xFF30B0C7), indigo = Color(0xFF5856D6), purple = Color(0xFFAF52DE), pink = Color(0xFFFF2D55),
    gray = Color(0xFF8E8E93),
)

private val Dark = Palette(
    dark = true,
    background = Color.Black, group = Color(0xFF1C1C1E), groupPressed = Color(0xFF2C2C2E), elevated = Color(0xFF2C2C2E),
    label = Color.White, secondaryLabel = Color(0x99EBEBF5), tertiaryLabel = Color(0x4DEBEBF5),
    separator = Color(0x99545458), fill = Color(0x3D767680), thumb = Color(0xFF636366),
    accent = Color(0xFF0A84FF),
    green = Color(0xFF30D158), red = Color(0xFFFF453A), orange = Color(0xFFFF9F0A), yellow = Color(0xFFFFD60A),
    teal = Color(0xFF40C8E0), indigo = Color(0xFF5E5CE6), purple = Color(0xFFBF5AF2), pink = Color(0xFFFF375F),
    gray = Color(0xFF8E8E93),
)

/** iOS text styles (Dynamic Type "Large", the default), in sp. */
@Immutable
data class TypeScale(
    val largeTitle: TextStyle = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp),
    val title1: TextStyle = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    val title2: TextStyle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    val title3: TextStyle = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    val headline: TextStyle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    val body: TextStyle = TextStyle(fontSize = 17.sp, lineHeight = 22.sp),
    val callout: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 21.sp),
    val subheadline: TextStyle = TextStyle(fontSize = 15.sp, lineHeight = 20.sp),
    val footnote: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    val caption: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    val caption2: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium),
)

private val LocalPalette = staticCompositionLocalOf { Light }
private val LocalType = staticCompositionLocalOf { TypeScale() }

object Ios {
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type: TypeScale @Composable @ReadOnlyComposable get() = LocalType.current
}

@Composable
fun AetherTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (darkTheme) Dark else Light
    // Material components that remain (text fields, menus) pick up the same colours.
    val scheme = (if (darkTheme) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = Color.White,
        background = p.background, onBackground = p.label,
        surface = p.group, onSurface = p.label, onSurfaceVariant = p.secondaryLabel,
        surfaceContainer = p.elevated, surfaceContainerHigh = p.elevated, surfaceContainerLow = p.group,
        outline = p.separator, outlineVariant = p.separator, error = p.red,
    )
    CompositionLocalProvider(LocalPalette provides p, LocalType provides TypeScale()) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
