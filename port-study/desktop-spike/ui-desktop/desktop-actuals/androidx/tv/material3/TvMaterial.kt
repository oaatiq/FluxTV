package androidx.tv.material3

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Desktop stand-in for the two tv-material names FluxTV uses (only in Theme.kt): Compose
 * Multiplatform has Material 3 itself, which these hand on to.
 */
@Composable
fun MaterialTheme(colorScheme: androidx.compose.material3.ColorScheme, content: @Composable () -> Unit) =
    androidx.compose.material3.MaterialTheme(colorScheme = colorScheme, content = content)

fun darkColorScheme(
    primary: Color, onPrimary: Color, background: Color, onBackground: Color,
    surface: Color, onSurface: Color, surfaceVariant: Color, onSurfaceVariant: Color
) = androidx.compose.material3.darkColorScheme(
    primary = primary, onPrimary = onPrimary, background = background, onBackground = onBackground,
    surface = surface, onSurface = onSurface, surfaceVariant = surfaceVariant, onSurfaceVariant = onSurfaceVariant
)
