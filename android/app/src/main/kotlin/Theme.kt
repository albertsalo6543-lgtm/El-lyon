package com.bible.app

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = Color(0xFF765022),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF5DDB5),
    onPrimaryContainer = Color(0xFF332007),
    secondary = Color(0xFF655136),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEE1C9),
    onSecondaryContainer = Color(0xFF302415),
    tertiary = Color(0xFF785033),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF1D7C0),
    onTertiaryContainer = Color(0xFF382312),
    background = Color(0xFFFCF8EF),
    onBackground = Color(0xFF291E13),
    surface = Color(0xFFFCF8EF),
    onSurface = Color(0xFF291E13),
    surfaceVariant = Color(0xFFEEE3D0),
    onSurfaceVariant = Color(0xFF574838),
    surfaceContainerLowest = Color(0xFFFFFCF7),
    surfaceContainerLow = Color(0xFFF8F1E4),
    surfaceContainer = Color(0xFFF3EADB),
    surfaceContainerHigh = Color(0xFFEDE1CF),
    surfaceContainerHighest = Color(0xFFE6D9C5),
    outline = Color(0xFF796757),
    outlineVariant = Color(0xFFD6C5AE),
    inverseSurface = Color(0xFF36291A),
    inverseOnSurface = Color(0xFFFAEFDC),
    inversePrimary = Color(0xFFF2BE78),
    surfaceTint = Color(0xFF765022),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF2BE78),
    onPrimary = Color(0xFF392409),
    primaryContainer = Color(0xFF563914),
    onPrimaryContainer = Color(0xFFF9DFB8),
    secondary = Color(0xFFDCC4A0),
    onSecondary = Color(0xFF342716),
    secondaryContainer = Color(0xFF4B3B26),
    onSecondaryContainer = Color(0xFFF1DFC3),
    tertiary = Color(0xFFE6BA98),
    onTertiary = Color(0xFF442B1A),
    tertiaryContainer = Color(0xFF5B3D2A),
    onTertiaryContainer = Color(0xFFFADEC8),
    background = Color(0xFF211911),
    onBackground = Color(0xFFF2E6D4),
    surface = Color(0xFF211911),
    onSurface = Color(0xFFF2E6D4),
    surfaceVariant = Color(0xFF4F4131),
    onSurfaceVariant = Color(0xFFDCCCB7),
    surfaceContainerLowest = Color(0xFF1A140E),
    surfaceContainerLow = Color(0xFF2A2117),
    surfaceContainer = Color(0xFF30261B),
    surfaceContainerHigh = Color(0xFF3A2E21),
    surfaceContainerHighest = Color(0xFF453829),
    outline = Color(0xFFAD987F),
    outlineVariant = Color(0xFF5C4A37),
    inverseSurface = Color(0xFFF2E6D4),
    inverseOnSurface = Color(0xFF35291B),
    inversePrimary = Color(0xFF765022),
    surfaceTint = Color(0xFFF2BE78),
)

private val SepiaColors = lightColorScheme(
    primary = Color(0xFF69441D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEBD0A4),
    onPrimaryContainer = Color(0xFF2F1C0A),
    secondary = Color(0xFF625036),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8D5B3),
    onSecondaryContainer = Color(0xFF302415),
    tertiary = Color(0xFF754A2E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEDCFB3),
    onTertiaryContainer = Color(0xFF362316),
    background = Color(0xFFF4E8D2),
    onBackground = Color(0xFF352719),
    surface = Color(0xFFF4E8D2),
    onSurface = Color(0xFF352719),
    surfaceVariant = Color(0xFFE6D6BB),
    onSurfaceVariant = Color(0xFF594635),
    surfaceContainerLowest = Color(0xFFFBF2E0),
    surfaceContainerLow = Color(0xFFF0E2C9),
    surfaceContainer = Color(0xFFEBDBC0),
    surfaceContainerHigh = Color(0xFFE5D3B4),
    surfaceContainerHighest = Color(0xFFDECAAA),
    outline = Color(0xFF75614D),
    outlineVariant = Color(0xFFCAB699),
    inverseSurface = Color(0xFF392A1A),
    inverseOnSurface = Color(0xFFFAEFDC),
    inversePrimary = Color(0xFFF2BE78),
    surfaceTint = Color(0xFF69441D),
)

private val AppTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Colores de resaltado: amarillo, verde, azul, rosa, naranja. */
val HighlightColors = listOf(
    Color(0xFFFFE066), Color(0xFF9BE59B), Color(0xFF8EC9FF), Color(0xFFFFA8C9), Color(0xFFFFC078)
)

val LocalIsDark = staticCompositionLocalOf { false }

fun highlightColor(index: Int, dark: Boolean): Color =
    HighlightColors.getOrElse(index) { HighlightColors[0] }.copy(alpha = if (dark) 0.32f else 0.55f)

@Composable
fun BibleTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        "dark" -> true
        "light", "sepia" -> false
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        settings.theme == "sepia" -> SepiaColors
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalIsDark provides dark) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}

/** Estilo del texto bíblico: serif, tamaño y espaciado según los ajustes. */
fun readingStyle(settings: Settings): TextStyle {
    val size = 19f * settings.fontScale
    return TextStyle(
        fontFamily = FontFamily.Serif,
        fontSize = size.sp,
        lineHeight = (size * settings.lineSpacing).sp,
    )
}
