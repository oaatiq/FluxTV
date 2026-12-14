package com.fluxtv.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

// High-contrast palette for 10-foot viewing (REQ-SEN-012).
val FluxAccent = Color(0xFF2EC4F3)
val FluxBackground = Color(0xFF000000)
val FluxSurface = Color(0xFF121A26)
val FluxSurfaceVariant = Color(0xFF1E2A3A)
val FluxOnSurface = Color(0xFFFFFFFF)
val FluxMuted = Color(0xFFB7C2D0)
val FluxFocus = Color(0xFFFFFFFF)
val FluxWarning = Color(0xFFFFC53D)

/** Text and signs on the accent's fill: a focused control's, or a chosen one's. */
val FluxOnAccent = Color(0xFF00131C)

/** Behind a few words over the picture (the banner, the clock), the picture still seen through it. */
val FluxScrim = Color(0xCC0A0F18)

/** A panel over the picture (the channel list, a film's sound and subtitles), nearly opaque. */
val FluxPanel = Color(0xF2080C14)

/** The background of a whole screen of its own (films and series). */
val FluxPage = Color(0xFF080C14)

// Made once: FluxTheme is composed again whenever FluxApp is.
private val FluxColors = darkColorScheme(
    primary = FluxAccent,
    onPrimary = FluxOnAccent,
    background = FluxBackground,
    onBackground = FluxOnSurface,
    surface = FluxSurface,
    onSurface = FluxOnSurface,
    surfaceVariant = FluxSurfaceVariant,
    onSurfaceVariant = FluxMuted
)

@Composable
fun FluxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = FluxColors, content = content)
}

/**
 * True on a phone or tablet, worked by touch; false on a TV, worked by its remote (see
 * [com.fluxtv.app.isTelevision]). It never changes while FluxTV runs.
 */
val LocalTouchUi = staticCompositionLocalOf { false }

/**
 * How many times the normal size TV's text is (Preferences → Text size): 1, 1.25 or 1.5. Text
 * follows it by itself; layouts read it for the widths that have to grow with the text.
 */
val LocalTextScale = staticCompositionLocalOf { 1f }

/**
 * Whether names written all in capitals are shown in ordinary ones (Preferences → Tidy capitals):
 * [com.fluxtv.app.data.settings.FluxSettings.tidyNames].
 */
val LocalTidyNames = staticCompositionLocalOf { true }

/**
 * [content] with all its text [scale] times its normal size, for Viewers who see poorly. Everything
 * in sp grows, on top of the TV's own font size setting; sizes in dp stay as they are.
 */
@Composable
fun ScaledText(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * scale),
        LocalTextScale provides scale,
        content = content
    )
}
