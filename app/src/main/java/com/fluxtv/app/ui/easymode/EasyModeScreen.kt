package com.fluxtv.app.ui.easymode

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxtv.app.AppName
import com.fluxtv.app.data.remote.LoadStep
import com.fluxtv.app.playback.PlaybackProblem
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.EasyOverlay
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.LoadProgressBlock
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface

/**
 * The WATCHING state (§25). Full-screen video with transient overlays layered above it; playback
 * keeps running underneath the channel list (REQ-CH-003). Back takes two presses: watching -> the
 * two-pane list on the current channel's category -> leave the app. The last channel is remembered,
 * so the next launch resumes it.
 *
 * Whatever keeps the channel from playing normally is on screen while it lasts: in the middle, a
 * [StreamNotice] (a slow start or a stall, a retry and why, a picture that stopped, sound only, a
 * pause), or the reconnecting screen once retries are used up; at the top right, a lost or slow
 * connection ([ConnectionNotice]), also over the channel list and the number entry.
 */
@Composable
fun EasyModeScreen(state: UiState, vm: AppViewModel, onExit: () -> Unit) {
    val player by vm.controller.activePlayer.collectAsStateWithLifecycle()
    val pausedBySystem by vm.controller.pausedBySystem.collectAsStateWithLifecycle()
    val surfaceGeneration by vm.surfaceGeneration.collectAsStateWithLifecycle()
    val guide by vm.displayedGuide.collectAsStateWithLifecycle()
    val okHeldSince by vm.okHeldSince.collectAsStateWithLifecycle()
    // Moves on every frame while OK is held: only whether it shows is read here.
    val hold = rememberHoldProgress(okHeldSince)
    val holding by remember(hold) { derivedStateOf { hold.value != null } }
    // More, beside the TV channel list: kept here so that Back closes it before it leaves the app.
    var listMore by remember { mutableStateOf(false) }
    LaunchedEffect(state.overlay) {
        if (state.overlay != EasyOverlay.CHANNEL_LIST) listMore = false
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PlayerSurface(
            player = player,
            onSurfaceReady = vm::onVideoSurfaceReady,
            onSurfaceLost = vm::onVideoSurfaceLost,
            generation = surfaceGeneration,
            modifier = Modifier.fillMaxSize()
        )

        if (state.channels.isEmpty()) {
            NoChannelsHint(loading = state.isRefreshing, failed = state.firstLoadFailed, progress = state.loadProgress)
        }

        val channel = state.currentChannel
        val watching = state.overlay == EasyOverlay.NONE
        val showRecovery = state.playback.showRecoveryPrompt && watching
        val notice = rememberStreamNotice(state.playback, pausedBySystem)
        val showBanner = state.showInfoBanner && channel != null && watching && !showRecovery
        // Not twice: a retry and the reconnecting screen show the connection's icon themselves.
        val connection = state.playback.connectionNotice()
            ?.takeUnless { watching && (showRecovery || notice is StreamNotice.Retrying) }

        if (showBanner) ChannelInfoBanner(channel, guide, brief = state.briefBanner)
        // The channel list says it in its own header, the top right being under its panel.
        val cornerConnection = connection.takeIf { state.overlay != EasyOverlay.CHANNEL_LIST }
        if (showBanner || cornerConnection != null) TopRightOverlay(clock = showBanner, connection = cornerConnection)

        // OK held on the picture: a ring filling towards Settings, in the middle, where a notice
        // would be (the notice comes back once OK is let go). With no channels, OK opens Settings
        // anyway, and the screen says so.
        val showHold = holding && watching && state.channels.isNotEmpty()
        if (watching && !showRecovery && notice != null && !showHold) StreamNoticeOverlay(notice)

        if (showRecovery) {
            val problem = state.playback.problem ?: PlaybackProblem.UNAVAILABLE
            val wayOut = rememberNotOnWayOut(state)
            ReconnectingScreen(
                channel = state.playback.channel ?: channel,
                problem = problem,
                hint = state.playback.hint(problem),
                // Healing needs nothing from the Viewer; a channel that is not on gets its one way
                // out on OK (MainActivity), and one this TV cannot play at all needs another
                // channel, the one thing worth showing.
                actions = when {
                    problem.notOn -> { { NotOnKeys(wayOut) } }
                    problem.healing -> null
                    else -> { { KeyHint("▲ ▼", "Change channel") } }
                }
            )
        }

        if (state.overlay == EasyOverlay.CHANNEL_LIST) {
            // Where the guide stands, as Settings says it: only read while the list is open.
            val guideLoading by vm.guideLoading.collectAsStateWithLifecycle()
            val guideProblem by vm.guideProblem.collectAsStateWithLifecycle()
            val namedGuides by vm.playlistGuideUrls.collectAsStateWithLifecycle()
            val playlist = state.settings.activePlaylist
            val readiness = guideReadiness(
                guide = guide,
                playlistId = vm.displayedPlaylistId,
                loading = guideLoading,
                problem = guideProblem,
                hasSource = playlist?.guideUrl?.isNotBlank() == true || namedGuides.isNotEmpty()
            )
            InstantScroll {
                ChannelListOverlay(
                    allChannels = state.channels,
                    byGroup = state.groups,
                    searchIndex = state.searchIndex,
                    favorites = state.favorites,
                    currentId = state.currentChannel?.stableId,
                    startKey = state.browseStartKey,
                    pane = state.browsePane,
                    onPaneChange = vm::setBrowsePane,
                    onSelect = vm::selectChannel,
                    // Said in words, at the top: the ★ alone, on the row in focus, was easy to miss.
                    onToggleFavorite = { vm.toggleFavorite(it, announce = true) },
                    onOpenSettings = vm::requestAdmin,
                    guide = guide.takeIf { state.settings.programmeInList },
                    // Only the connection's: it is why channels picked now may not start.
                    connection = connection?.takeIf { it.isConnection },
                    onOpenLibrary = if (state.libraryAvailable) vm::openLibrary else null,
                    onOpenPlaylists = if (state.switchablePlaylists.isNotEmpty()) vm::openPlaylists else null,
                    // The guide there is, whether or not the rows show it: More only reads it.
                    moreGuide = guide,
                    // The playlist the channels are from, not the one Settings still holds during a
                    // switch: More waits for the guide of the lineup on TV, else it says loading.
                    guidePlaylistId = vm.displayedPlaylistId,
                    guideReadiness = readiness,
                    moreOpen = listMore,
                    onMoreOpenChange = { listMore = it }
                )
            }
        }

        if (state.overlay == EasyOverlay.PLAYLISTS) {
            PlaylistChooser(
                playlists = state.switchablePlaylists,
                activeId = state.settings.activePlaylistId,
                switch = state.playlistSwitch,
                onPick = vm::watchPlaylist,
                onClose = vm::closeOverlay
            )
        }

        if (state.overlay == EasyOverlay.NUMBER_ENTRY) {
            val target = remember(state.numberEntry, state.channels, state.favorites, state.favoritesOnly) {
                state.numberEntry.toIntOrNull()?.let(state::channelNumbered)
            }
            NumberEntryOverlay(state.numberEntry, target)
        }

        if (showHold) HoldForSettingsHint(hold)

        state.transientMessage?.let { TransientMessage(it) }
    }

    BackHandler(enabled = true) {
        when (backAction(state.overlay, listMore, state.channels.isNotEmpty())) {
            // More beside the channels closes first, the focus staying on the same channel.
            BackAction.CLOSE_MORE -> listMore = false
            // The channel list, whichever of its columns has focus, is the last stop: Back leaves the
            // app. (◀ is what steps from the channels to the categories and Settings.) With no
            // channels there is no list to open, so Back leaves the app straight away instead of
            // answering with nothing.
            BackAction.EXIT, BackAction.EXIT_EMPTY -> onExit()
            BackAction.CLOSE_OVERLAY -> vm.closeOverlay()
            BackAction.OPEN_LIST -> vm.openChannelList()
        }
    }
}

/**
 * [loading]: a first playlist download is still running (it can take minutes over a slow line), and
 * [progress] is where it is: signing in, the channels counted as they arrive.
 * [failed]: a playlist is set but could not be loaded, and FluxTV is trying again.
 *
 * With no channels there is no list to open, so OK opens Settings here (`MainActivity`), and the
 * button says so. That is the way in for a remote with no MENU key and no long press of OK, such as
 * a TV's own remote through HDMI-CEC.
 */
@Composable
private fun NoChannelsHint(loading: Boolean, failed: Boolean, progress: LoadStep?) {
    if (loading) {
        Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LoadProgressBlock(progress, fallback = "Loading channels…", titleSize = 34.sp, countSize = 26.sp, dotSize = 14.dp)
                Spacer(Modifier.height(16.dp))
                BasicText(
                    "The first time can take a few minutes. TV starts on its own when they arrive.",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = TextStyle(color = FluxMuted, fontSize = 22.sp, textAlign = TextAlign.Center)
                )
                Spacer(Modifier.height(36.dp))
                OpenSettingsPrompt()
            }
        }
        return
    }
    val (title, detail) = when {
        failed -> "Can't load the channels" to
            "${AppName} keeps trying, and TV starts on its own when they arrive.\n" +
            "If this lasts, check the internet connection and the playlist in Settings."
        else -> "No channels yet" to "Open Settings to add your playlist."
    }
    Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(
                title,
                style = TextStyle(color = FluxOnSurface, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(16.dp))
            BasicText(
                detail,
                modifier = Modifier.padding(horizontal = 24.dp),
                style = TextStyle(color = FluxMuted, fontSize = 22.sp, textAlign = TextAlign.Center)
            )
            Spacer(Modifier.height(36.dp))
            OpenSettingsPrompt()
        }
    }
}

/**
 * "Open Settings", drawn as the focused button OK presses. It takes no focus of its own: the remote's
 * OK reaches Settings through the central key handler whatever is focused, so it cannot be missed.
 */
@Composable
private fun OpenSettingsPrompt() {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(FluxAccent)
            .border(3.dp, FluxFocus, shape)
            .padding(horizontal = 28.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            Icons.Filled.Settings,
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            colorFilter = ColorFilter.tint(FluxOnAccent)
        )
        Spacer(Modifier.width(12.dp))
        BasicText(
            "Open Settings",
            style = TextStyle(color = FluxOnAccent, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}
