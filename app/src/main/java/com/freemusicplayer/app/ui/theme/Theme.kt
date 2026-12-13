package com.freemusicplayer.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// FreeMusicPlayer's own palette: "sunset" coral -> violet on a deep ink background.
val Coral = Color(0xFFFF6B4A)
val Violet = Color(0xFF8B3DFF)
val Orchid = Color(0xFFC54BD8)
val Ink = Color(0xFF0E0B14)
val InkRaised = Color(0xFF1A1524)
val InkHigh = Color(0xFF261F33)

val BrandGradient = Brush.linearGradient(listOf(Coral, Orchid, Violet))

private val Dark = darkColorScheme(
    primary = Coral,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5A2330),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = Violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF3A2366),
    onSecondaryContainer = Color(0xFFEBDCFF),
    tertiary = Orchid,
    background = Ink,
    onBackground = Color(0xFFEDE7F3),
    surface = Ink,
    onSurface = Color(0xFFEDE7F3),
    surfaceVariant = InkHigh,
    onSurfaceVariant = Color(0xFFB8AEC6),
    surfaceContainer = InkRaised,
    surfaceContainerHigh = InkHigh,
    surfaceContainerHighest = Color(0xFF30283E),
    surfaceContainerLow = Color(0xFF15111D),
    outline = Color(0xFF4A4157),
    error = Color(0xFFFF8A80),
)

private val Light = lightColorScheme(
    primary = Color(0xFFD9452A),
    secondary = Violet,
    tertiary = Orchid,
    background = Color(0xFFFCF8FF),
    surface = Color(0xFFFCF8FF),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp),
    )
}

@Composable
fun FmpTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) { "light" -> false; "system" -> isSystemInDarkTheme(); else -> true }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
}
