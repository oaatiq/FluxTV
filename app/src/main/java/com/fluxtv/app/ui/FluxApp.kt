package com.fluxtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxtv.app.ui.admin.AdminScreen
import com.fluxtv.app.ui.components.LocalNetworkReturns
import com.fluxtv.app.ui.easymode.EasyModeScreen
import com.fluxtv.app.ui.easymode.TouchEasyModeScreen
import com.fluxtv.app.ui.library.LibraryScreen
import com.fluxtv.app.ui.startup.StartingScreen
import com.fluxtv.app.ui.startup.UpdatingScreen
import com.fluxtv.app.ui.theme.FluxTheme
import com.fluxtv.app.ui.theme.LocalTouchUi
import com.fluxtv.app.ui.theme.LocalTidyNames
import com.fluxtv.app.ui.theme.ScaledText
import com.fluxtv.app.ui.welcome.WelcomeScreen

/**
 * Routes between the top-level modes (§25): STARTING, EASY (watching), ADMIN, LIBRARY, and on
 * MotionTV's first run WELCOME, its quick setup. What the Viewer sees takes the text size of
 * Preferences; Settings and the quick setup, which are for the administrator, keep their own.
 *
 * [touchUi]: a phone or tablet, where Easy Mode is worked by touch ([TouchEasyModeScreen]) instead of
 * a remote; Settings adapts its layout to the narrower screen. [onFullscreen] turns a phone sideways
 * (true) or back upright (false). [onPictureBounds] hears where the phone's picture is on screen, for
 * the picture-in-picture window (MotionTV; null without one).
 *
 * While FluxTV installs its own update on screen, "Updating FluxTV…" covers everything: FluxTV is
 * closed and comes back on the new version by itself (UpdateManager).
 */
@Composable
fun FluxApp(
    vm: AppViewModel,
    touchUi: Boolean,
    onExit: () -> Unit,
    onFullscreen: (Boolean) -> Unit,
    onPictureBounds: ((Rect) -> Unit)? = null
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val updates by vm.updates.collectAsStateWithLifecycle()
    val networkReturns by vm.networkReturns.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalTouchUi provides touchUi,
        LocalNetworkReturns provides networkReturns,
        LocalTidyNames provides state.settings.tidyNames
    ) {
        FluxTheme {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val textScale = state.settings.textSizePercent / 100f
                if (updates.updatingOnScreen) {
                    ScaledText(textScale) { UpdatingScreen() }
                } else when (state.mode) {
                    AppMode.STARTING -> ScaledText(textScale) {
                        StartingScreen(state.startupMessage, networkLost = state.playback.networkLost, progress = state.loadProgress)
                    }
                    // The quick setup is for whoever sets FluxTV up, as Settings is, and keeps its sizes.
                    AppMode.WELCOME -> WelcomeScreen(state, vm, onExit)
                    AppMode.EASY -> ScaledText(textScale) {
                        if (touchUi) TouchEasyModeScreen(state, vm, onFullscreen, onPictureBounds)
                        else EasyModeScreen(state, vm, onExit)
                    }
                    AppMode.ADMIN -> AdminScreen(state, vm, onExit)
                    AppMode.LIBRARY -> ScaledText(textScale) { LibraryScreen(state, vm, onFullscreen) }
                }
            }
        }
    }
}
