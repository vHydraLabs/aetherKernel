package dev.aether.kernelmanager.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Fallback palette (pre-Android 12): Atlantic teal and Copacabana sand.
private val LightScheme = lightColorScheme(
    primary = Color(0xFF006A62), onPrimary = Color.White,
    primaryContainer = Color(0xFF9EF2E6), onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF7A5900), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDEA2), onSecondaryContainer = Color(0xFF261900),
    tertiary = Color(0xFF3E5F90), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD5E3FF), onTertiaryContainer = Color(0xFF001B3C),
    background = Color(0xFFF4FBF8), onBackground = Color(0xFF161D1C),
    surface = Color(0xFFF4FBF8), onSurface = Color(0xFF161D1C),
    surfaceVariant = Color(0xFFDAE5E2), onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLow = Color(0xFFEEF5F2), surfaceContainer = Color(0xFFE8EFEC),
    surfaceContainerHigh = Color(0xFFE3EAE7), surfaceContainerHighest = Color(0xFFDDE4E1),
    error = Color(0xFFBA1A1A), errorContainer = Color(0xFFFFDAD6),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF82D5CA), onPrimary = Color(0xFF003732),
    primaryContainer = Color(0xFF005049), onPrimaryContainer = Color(0xFF9EF2E6),
    secondary = Color(0xFFF7BD48), onSecondary = Color(0xFF402D00),
    secondaryContainer = Color(0xFF5C4200), onSecondaryContainer = Color(0xFFFFDEA2),
    tertiary = Color(0xFFA8C8FF), onTertiary = Color(0xFF05305F),
    tertiaryContainer = Color(0xFF254777), onTertiaryContainer = Color(0xFFD5E3FF),
    background = Color(0xFF0E1513), onBackground = Color(0xFFDDE4E1),
    surface = Color(0xFF0E1513), onSurface = Color(0xFFDDE4E1),
    surfaceVariant = Color(0xFF3F4947), onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceContainerLow = Color(0xFF161D1C), surfaceContainer = Color(0xFF1A2120),
    surfaceContainerHigh = Color(0xFF252B2A), surfaceContainerHighest = Color(0xFF303635),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF93000A),
)

private val AetherShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val Base = Typography()
private val AetherTypography = Typography(
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AetherTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme: ColorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        darkTheme -> DarkScheme
        else -> LightScheme
    }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = AetherShapes,
        typography = AetherTypography,
        content = content,
    )
}
