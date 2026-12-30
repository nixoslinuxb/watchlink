package com.yhcramo.watchlink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LiquidPrimary = Color(0xFF8FB4FF)
private val LiquidTeal = Color(0xFF6FF2DD)
private val LiquidViolet = Color(0xFFC7A8FF)

/**
 * Watch Link is always dark: the whole UI is drawn as liquid glass over the
 * animated aurora backdrop, which only reads as glass against a deep base.
 */
private val DarkScheme = darkColorScheme(
    primary = LiquidPrimary,
    onPrimary = Color(0xFF06122E),
    primaryContainer = Color(0xFF2B4B9E),
    onPrimaryContainer = Color(0xFFE3ECFF),
    secondary = LiquidTeal,
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF0B5A4C),
    onSecondaryContainer = Color(0xFFB9F2E6),
    tertiary = LiquidViolet,
    onTertiary = Color(0xFF2A1152),
    tertiaryContainer = Color(0xFF3D2A6B),
    onTertiaryContainer = Color(0xFFEADDFF),
    background = Color(0xFF05070D),
    onBackground = Color(0xFFF2F5FF),
    surface = Color(0xFF0A0F1B),
    onSurface = Color(0xFFF2F5FF),
    surfaceVariant = Color(0xFF151D2E),
    onSurfaceVariant = Color(0xFFA4AFC6),
    surfaceContainerLow = Color(0xFF0D1322),
    surfaceContainerHigh = Color(0xFF182135),
    outline = Color(0xFF8894AC),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF3A0710),
    errorContainer = Color(0xFF4A1520),
    onErrorContainer = Color(0xFFFFD9DF),
)

@Composable
fun WatchLinkTheme(
    /** Kept for call-site compatibility; the liquid glass theme is always dark. */
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DarkScheme,
        content = content,
    )
}

/** Fixed accent colours for tiles and rings, readable on dark glass. */
val HeartAccent = Color(0xFFFF6B85)
val StepsAccent = Color(0xFF4BE8C8)
val DistanceAccent = Color(0xFF7EA8FF)
val CaloriesAccent = Color(0xFFFFB65C)
val FloorsAccent = Color(0xFFB593FF)
val VioletAccent = Color(0xFFA78BFA)
