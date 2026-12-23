package com.xoev53.companion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * XO EV53 dark palette.
 *
 * The companion is designed as a dark-first dashboard (it is normally used
 * in studios / living rooms with media playing), so a single polished dark
 * scheme is shipped rather than a half-tuned light variant. [darkTheme]
 * is therefore always used; there is deliberately no light scheme.
 */
private val XOBrushBackground = Color(0xFF0B0E13)
private val XOSurface = Color(0xFF141922)
private val XOSurfaceVariant = Color(0xFF1D2532)
private val XOOutline = Color(0xFF2B3648)

private val XODarkScheme = darkColorScheme(
    primary = Color(0xFF2EE6A8),
    onPrimary = Color(0xFF05291D),
    primaryContainer = Color(0xFF0E3B2E),
    onPrimaryContainer = Color(0xFF7CF2C8),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF12384D),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF3A2503),
    error = Color(0xFFF87171),
    onError = Color(0xFF380B0B),
    background = XOBrushBackground,
    onBackground = Color(0xFFE6EDF3),
    surface = XOSurface,
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = XOSurfaceVariant,
    onSurfaceVariant = Color(0xFF9FB0C3),
    outline = XOOutline,
    outlineVariant = Color(0xFF223047)
)

@Composable
fun XOTheme(
    content: @Composable () -> Unit
) {
    // Always render the dark scheme: see class doc above.
    MaterialTheme(
        colorScheme = XODarkScheme,
        shapes = Shapes()
        // Typography: platform defaults are used deliberately. A custom
        // font family would require bundling font resources; the system
        // font keeps the APK small and matches Material 3 guidance.
    ) {
        content()
    }
}
