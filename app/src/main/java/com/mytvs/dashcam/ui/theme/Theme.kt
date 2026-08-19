package com.mytvs.dashcam.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mytvs.dashcam.model.ThemeMode

/**
 * Instrument-cluster palette: near-black graphite with a cyan readout and a red that only ever
 * means "recording". Deliberately not dynamic colour — a safety tool shouldn't change meaning
 * because the wallpaper did.
 */
private val Cyan = Color(0xFF35C4F0)
private val CyanDeep = Color(0xFF004E63)
private val Mint = Color(0xFF7FD1C1)
private val Amber = Color(0xFFFFB86B)
private val Alarm = Color(0xFFFF5A5A)

private val DarkScheme = darkColorScheme(
    primary = Cyan,
    onPrimary = Color(0xFF00212C),
    primaryContainer = CyanDeep,
    onPrimaryContainer = Color(0xFFC5ECFA),
    secondary = Mint,
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF005046),
    onSecondaryContainer = Color(0xFF9DF2DE),
    tertiary = Amber,
    onTertiary = Color(0xFF442B00),
    error = Alarm,
    onError = Color(0xFF3A0909),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF070B0F),
    onBackground = Color(0xFFE3EAF1),
    surface = Color(0xFF0C1218),
    onSurface = Color(0xFFE3EAF1),
    surfaceVariant = Color(0xFF1A242E),
    onSurfaceVariant = Color(0xFFA7B6C3),
    surfaceContainer = Color(0xFF121A22),
    surfaceContainerHigh = Color(0xFF18222B),
    surfaceContainerHighest = Color(0xFF1E2A34),
    outline = Color(0xFF33414E),
    outlineVariant = Color(0xFF232F3A),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF00688A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC0E8F8),
    onPrimaryContainer = Color(0xFF001F2B),
    secondary = Color(0xFF00695C),
    onSecondary = Color.White,
    tertiary = Color(0xFF8A5100),
    onTertiary = Color.White,
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF6F9FC),
    onBackground = Color(0xFF111A21),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111A21),
    surfaceVariant = Color(0xFFE0E8EF),
    onSurfaceVariant = Color(0xFF414C56),
    outline = Color(0xFF9FADB9),
)

private val DashcamShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val DashcamTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    )
}

@Composable
fun DashcamTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        shapes = DashcamShapes,
        typography = DashcamTypography,
        content = content,
    )
}
