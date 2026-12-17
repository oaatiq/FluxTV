package com.fluxtv.app.ui.admin

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxtv.app.AppName
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.FluxTvApplication
import com.fluxtv.app.R
import com.fluxtv.app.ShizukuWake
import com.fluxtv.app.canStartItself
import com.fluxtv.app.data.model.DiagnosticsEvent
import com.fluxtv.app.data.model.DiagnosticsSnapshot
import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.settings.TEXT_SIZE_EXTRA_LARGE
import com.fluxtv.app.data.settings.TEXT_SIZE_LARGE
import com.fluxtv.app.data.settings.TEXT_SIZE_NORMAL
import com.fluxtv.app.data.xtream.FoundSignIn
import com.fluxtv.app.data.xtream.ProviderMessage
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.openSelfStartPermission
import com.fluxtv.app.ui.AccountCheck
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.channelsText
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.ChannelRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.FluxChip
import com.fluxtv.app.ui.components.FluxTextField
import com.fluxtv.app.ui.components.FluxToggleRow
import com.fluxtv.app.ui.components.InfoRow
import com.fluxtv.app.ui.components.LoadProgressLine
import com.fluxtv.app.ui.components.QrCode
import com.fluxtv.app.ui.components.SectionTitle
import com.fluxtv.app.ui.components.TouchBackButton
import com.fluxtv.app.ui.components.formWidth
import com.fluxtv.app.ui.components.loadingShort
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTouchUi
import com.fluxtv.app.update.InstallRoute
import com.fluxtv.app.update.UpdatePhase
import com.fluxtv.app.update.UpdateStatus
import com.fluxtv.app.update.openInstallPermission
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * [PLAYLIST] is one saved playlist; it, [ADD_BY_PHONE], [ADD_BY_TYPING] and [SIGN_IN] (an account with
 * a provider) open from [PLAYLISTS].
 */
internal enum class AdminSection {
    MENU, PLAYLISTS, PLAYLIST, ADD_BY_PHONE, ADD_BY_TYPING, SIGN_IN, CHANNELS, PREFERENCES,
    /** Preferences → When MotionTV opens: the channels to choose the one it opens on from. */
    START_CHANNEL,
    DIAGNOSTICS, UPDATES
}

/**
 * Administrator area, fully separated from Easy Mode (REQ-GEN-003, REQ-CFG-003) and optionally
 * protected by a PIN (REQ-CFG-004). Reached only by a deliberate step (⚙ at the left of the channel
 * list, hold OK, MENU; OK while there are no channels; the ⚙ button on a phone). It also
 * holds "Exit FluxTV" (Back from the Categories view and Home also leave the app).
 *
 * Playlists are managed here and only here: Easy Mode never names a playlist or offers a choice of
 * one, and shows the channels of the one in use, unless Settings → Playlists lets the Viewer switch
 * (PlaylistChooser), with the names given here.
 *
 * On a TV, the first screen is a menu with a panel about the line in focus beside it
 * ([TvSettingsHome]), and every other screen says where it is above its title ("Settings ›") and what
 * Back does at its foot. Back to the menu, the focus is on the part of Settings just left.
 *
 * On a phone, the same screens are worked by touch: buttons wrap onto more lines where the screen is
 * narrow, each screen has a Back button at the top, and what only a TV does (starting when it turns
 * on, refresh-rate matching) is left out. Another phone can still send a playlist link or a sign-in to
 * this one by its QR code, as it does to a TV.
 */
@Composable
fun AdminScreen(state: UiState, vm: AppViewModel, onExitApp: () -> Unit) {
    var unlocked by remember { mutableStateOf(state.settings.adminPin.isBlank()) }
    if (!unlocked) {
        PinGate(expected = state.settings.adminPin, onUnlock = { unlocked = true }, onCancel = { vm.exitAdmin() })
        return
    }

    // With no playlist yet, Settings opens where one is added.
    var section by remember {
        mutableStateOf(if (state.settings.playlists.isEmpty()) AdminSection.PLAYLISTS else AdminSection.MENU)
    }
    var playlistId by remember { mutableStateOf<String?>(null) }
    // The part of Settings last opened from the menu, where the focus is when Back returns to it.
    var menuKey by remember { mutableStateOf<String?>(null) }
    // Where Preferences is when it opens: at its top from the menu; back from the channels of When
    // MotionTV opens, on that setting (the TV's focus) or where it was scrolled to (a phone).
    var preferencesKey by remember { mutableStateOf<String?>(null) }
    var preferencesScroll by remember { mutableStateOf(ScrollState(0)) }
    val open: (AdminSection) -> Unit = {
        menuKey = it.name
        preferencesKey = null
        preferencesScroll = ScrollState(0)
        section = it
    }
    val backToPreferences: () -> Unit = {
        preferencesKey = OPENS_ON_KEY
        section = AdminSection.PREFERENCES
    }
    val goBack: () -> Unit = {
        when (section) {
            AdminSection.MENU -> vm.exitAdmin()
            AdminSection.PLAYLIST, AdminSection.ADD_BY_PHONE, AdminSection.ADD_BY_TYPING, AdminSection.SIGN_IN ->
                section = AdminSection.PLAYLISTS
            AdminSection.START_CHANNEL -> backToPreferences()
            else -> section = AdminSection.MENU
        }
    }
    BackHandler(enabled = true) { goBack() }

    val touch = LocalTouchUi.current
    val inPlaylists = section in PLAYLIST_SCREENS
    val inPreferences = section == AdminSection.START_CHANNEL
    Column(Modifier.fillMaxSize().overscan()) {
        if (section != AdminSection.MENU) {
            if (touch) {
                TouchBackButton(
                    when {
                        inPlaylists -> "Playlists"
                        inPreferences -> "Preferences"
                        else -> "Settings"
                    },
                    onClick = goBack
                )
                Spacer(Modifier.height(8.dp))
            } else {
                TvBreadcrumb(
                    when {
                        inPlaylists -> listOf("Settings", "Playlists")
                        inPreferences -> listOf("Settings", "Preferences")
                        else -> listOf("Settings")
                    }
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (section) {
                AdminSection.MENU -> if (touch) {
                    AdminMenu(
                        state,
                        onSelect = open,
                        onExit = { vm.exitAdmin() },
                        onExitApp = onExitApp
                    )
                } else {
                    TvAdminMenu(
                        state,
                        vm,
                        initialKey = menuKey,
                        onSelect = open,
                        onExit = { vm.exitAdmin() },
                        onExitApp = onExitApp
                    )
                }
                AdminSection.PLAYLISTS -> PlaylistsSection(
                    state,
                    vm,
                    onOpen = { playlistId = it; section = AdminSection.PLAYLIST },
                    onAddByPhone = { section = AdminSection.ADD_BY_PHONE },
                    onAddByTyping = { section = AdminSection.ADD_BY_TYPING },
                    onSignIn = { section = AdminSection.SIGN_IN }
                )
                AdminSection.PLAYLIST -> PlaylistSection(
                    state,
                    vm,
                    id = playlistId.orEmpty(),
                    onGone = { section = AdminSection.PLAYLISTS }
                )
                AdminSection.ADD_BY_PHONE -> PhoneSetupSection(state, vm, onDone = { section = AdminSection.PLAYLISTS })
                AdminSection.ADD_BY_TYPING -> AddByTypingSection(state, vm, onDone = { section = AdminSection.PLAYLISTS })
                AdminSection.SIGN_IN -> SignInSection(state, vm, onDone = { section = AdminSection.PLAYLISTS })
                AdminSection.CHANNELS -> ChannelsSection(state, vm)
                AdminSection.PREFERENCES -> PreferencesSection(
                    state,
                    vm,
                    initialKey = preferencesKey,
                    scroll = preferencesScroll,
                    onChooseStartChannel = { section = AdminSection.START_CHANNEL }
                )
                AdminSection.START_CHANNEL -> StartChannelSection(state, vm, onDone = backToPreferences)
                AdminSection.DIAGNOSTICS -> DiagnosticsSection(state, vm)
                AdminSection.UPDATES -> UpdatesSection(state, vm)
            }
        }
        // The two-pane Preferences says what the keys do in its panel, as the menu does, the list
        // of channels of When MotionTV opens says it under the list, and Diagnostics under its history.
        if (!touch && section != AdminSection.MENU && section != AdminSection.PREFERENCES && !inPreferences &&
            section != AdminSection.DIAGNOSTICS
        ) {
            Spacer(Modifier.height(10.dp))
            TvKeyHint(if (inPlaylists) "Back: Playlists" else "Back: Settings")
        }
    }
}

private val PLAYLIST_SCREENS =
    setOf(AdminSection.PLAYLIST, AdminSection.ADD_BY_PHONE, AdminSection.ADD_BY_TYPING, AdminSection.SIGN_IN)

@Composable
private fun PinGate(expected: String, onUnlock: () -> Unit, onCancel: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val unlock: () -> Unit = { if (pin == expected) onUnlock() else error = true }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            SectionTitle("Enter settings PIN")
            // Dots, not the digits, for whoever looks at the screen too; the keyboard's Done unlocks.
            FluxTextField(
                label = "PIN",
                value = pin,
                onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8); error = false },
                modifier = Modifier.formWidth(0.35f),
                focusRequester = focus,
                keyboardType = KeyboardType.NumberPassword,
                password = true,
                onDone = unlock
            )
            // In the warning colour, and in words (REQ-SEN-013): the accent read as all was well.
            if (error) BasicText("Incorrect PIN", style = TextStyle(color = FluxWarning, fontSize = 18.sp, fontWeight = FontWeight.SemiBold))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FluxButton("Unlock", onClick = unlock)
                FluxButton("Cancel") { onCancel() }
            }
        }
    }
}

/** The first screen of Settings on a phone: one button per row, the screen being narrow. */
@Composable
private fun AdminMenu(
    state: UiState,
    onSelect: (AdminSection) -> Unit,
    onExit: () -> Unit,
    onExitApp: () -> Unit
) {
    // On a touch screen nothing is picked until it is touched: no first focus.
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionTitle("${AppName} Settings")
        BasicText(
            (state.settings.activePlaylist?.let { "“${it.name}” • " } ?: "") + channelsText(state.channels.size) +
                if (state.lastUpdatedMs > 0) " • updated ${saidTime(state.lastUpdatedMs)}" else "",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxMuted, fontSize = 18.sp)
        )
        Spacer(Modifier.height(8.dp))
        // A phone held upright is too narrow for two side by side ("Diagnostic-s" broke in two),
        // and has the height for one per row; held sideways, the menu scrolls.
        FluxButton("Playlists", Modifier.formWidth(0.55f)) { onSelect(AdminSection.PLAYLISTS) }
        FluxButton("Channels & favorites", Modifier.formWidth(0.55f)) { onSelect(AdminSection.CHANNELS) }
        FluxButton("Preferences", Modifier.formWidth(0.55f)) { onSelect(AdminSection.PREFERENCES) }
        FluxButton("Diagnostics", Modifier.formWidth(0.55f)) { onSelect(AdminSection.DIAGNOSTICS) }
        FluxButton("Updates", Modifier.formWidth(0.55f)) { onSelect(AdminSection.UPDATES) }
        FluxButton("Back to TV", Modifier.formWidth(0.55f)) { onExit() }
        FluxButton("Exit ${AppName}", Modifier.formWidth(0.55f)) { onExitApp() }
    }
}

/**
 * The first screen of Settings on a TV ([TvSettingsHome]), with what it says about each part of
 * Settings read from where FluxTV keeps it: the playlist in use, the favorites, the preferences, the
 * last channel's diagnostics and the updater.
 */
@Composable
private fun TvAdminMenu(
    state: UiState,
    vm: AppViewModel,
    initialKey: String?,
    onSelect: (AdminSection) -> Unit,
    onExit: () -> Unit,
    onExitApp: () -> Unit
) {
    val diagnostics by vm.controller.diagnostics.collectAsStateWithLifecycle()
    val updates by vm.updates.collectAsStateWithLifecycle()
    val sections = tvMenuSections(state, diagnostics, updates, vm.installedVersion, onSelect)
    val actions = tvMenuActions(state, onExit, onExitApp)
    TvSettingsHome(sections, actions, initialKey)
}

/** The five parts of Settings in the TV menu, each with its state and what its panel says. */
internal fun tvMenuSections(
    state: UiState,
    d: DiagnosticsSnapshot,
    updates: UpdateStatus,
    installedVersion: String,
    onSelect: (AdminSection) -> Unit
): List<TvMenuEntry> {
    val settings = state.settings
    val active = settings.activePlaylist
    val channelCount = state.channels.size
    val favoriteCount = state.channels.count { it.stableId in state.favorites }
    return listOf(
        TvMenuEntry(
            key = AdminSection.PLAYLISTS.name,
            icon = Icons.AutoMirrored.Filled.List,
            title = "Playlists",
            value = active?.name ?: "None yet",
            description = "Add a playlist from your phone, by typing its link, or by signing in with the " +
                "user name and password your provider gave you, and choose the one TV shows. Each saved " +
                "playlist can be refreshed, renamed, given a programme guide or deleted.",
            facts = listOfNotNull(
                "In use" to (active?.let { "“${it.name}”" } ?: "None yet"),
                "Channels" to if (state.isRefreshing) loadingShort(state.loadProgress) else channelCount.toString(),
                "Updated" to if (state.lastUpdatedMs > 0) saidTime(state.lastUpdatedMs).capitalized() else "—",
                // A refresh since then that put no list in use, which "Updated" alone does not show.
                state.refreshProblem?.takeIf { it.playlistId == active?.id }?.let { problem ->
                    "Last update" to (if (problem.heldBack) "Held back " else "Failed ") + saidTime(problem.atMs)
                },
                ("Saved playlists" to settings.playlists.size.toString()).takeIf { settings.playlists.size > 1 }
            ),
            onClick = { onSelect(AdminSection.PLAYLISTS) }
        ),
        TvMenuEntry(
            key = AdminSection.CHANNELS.name,
            icon = Icons.Filled.Star,
            title = "Channels & favorites",
            value = if (favoriteCount > 0) "$favoriteCount ★" else null,
            description = "Mark the channels watched most with ★. TV can then show only those, so a " +
                "long list stays short. Each playlist keeps its own favorites.",
            facts = listOf(
                "Favorites" to if (favoriteCount > 0) "$favoriteCount of $channelCount" else "None yet",
                "TV shows" to if (settings.favoritesOnly) "Favorites only" else "All channels"
            ),
            onClick = { onSelect(AdminSection.CHANNELS) }
        ),
        TvMenuEntry(
            key = AdminSection.PREFERENCES.name,
            icon = Icons.Filled.Settings,
            title = "Preferences",
            description = "How TV looks and plays: text size, volume, picture quality, starting with the " +
                (if (BuildConfig.CHOSEN_START_CHANNEL) "TV and the channel it opens on" else "TV") +
                ", playlist refresh, the player name and the Settings PIN.",
            facts = listOfNotNull(
                "Text size on TV" to textSizeLabel(settings.textSizePercent),
                "Even volume" to onOff(settings.evenVolume),
                "Maximum quality" to qualityLabel(settings.maxVideoHeight),
                "Start with the TV" to onOff(settings.startOnBoot),
                if (BuildConfig.CHOSEN_START_CHANNEL) "Opens on" to opensOnSummary(state) else null,
                "Settings PIN" to if (settings.adminPin.isBlank()) "None" else "Set"
            ),
            onClick = { onSelect(AdminSection.PREFERENCES) }
        ),
        TvMenuEntry(
            key = AdminSection.DIAGNOSTICS.name,
            icon = Icons.Filled.Build,
            title = "Diagnostics",
            description = "How the channel is playing (decoding, picture, bitrate, buffering) and a " +
                "history of what happened, to find out why a channel stops.",
            facts = listOf(
                "${AppName} version" to installedVersion,
                "Channel" to (d.channelName ?: "—"),
                "Decoding" to decodeLabel(d),
                "Resolution" to if (d.videoWidth > 0) "${d.videoWidth}×${d.videoHeight}" else "—"
            ),
            onClick = { onSelect(AdminSection.DIAGNOSTICS) }
        ),
        if (!BuildConfig.SELF_UPDATE) TvMenuEntry(
            key = AdminSection.UPDATES.name,
            icon = Icons.Filled.Refresh,
            title = "Updates",
            value = "Google Play",
            description = "Google Play keeps $AppName up to date. See the version running, or open its page " +
                "in Google Play.",
            facts = listOf(
                "This $AppName" to installedVersion,
                "Updated by" to "Google Play"
            ),
            onClick = { onSelect(AdminSection.UPDATES) }
        ) else TvMenuEntry(
            key = AdminSection.UPDATES.name,
            icon = Icons.Filled.Refresh,
            title = "Updates",
            value = updateShortStatus(updates),
            description = "${AppName} looks for new versions and installs them when nobody is watching. " +
                "See the version running and the newest, or install one now.",
            facts = listOf(
                "This ${AppName}" to installedVersion,
                "Newest" to (updates.latest?.label ?: if (updates.phase == UpdatePhase.UP_TO_DATE) "The same" else "—"),
                "Automatic updates" to onOff(settings.autoUpdate),
                "Last looked" to if (updates.lastCheckMs > 0) saidTime(updates.lastCheckMs).capitalized() else "Not yet"
            ),
            onClick = { onSelect(AdminSection.UPDATES) }
        )
    )
}

/** Back to TV and Exit FluxTV, under the parts of Settings in the TV menu. */
internal fun tvMenuActions(state: UiState, onExit: () -> Unit, onExitApp: () -> Unit): List<TvMenuEntry> {
    val channel = state.currentChannel
    return listOf(
        TvMenuEntry(
            key = "BACK_TO_TV",
            icon = Icons.Filled.PlayArrow,
            title = "Back to TV",
            description = "Close Settings and go back to watching. Back on the remote does the same.",
            facts = listOfNotNull(channel?.let { "Channel" to "${it.number}  ${it.name}" }),
            opens = false,
            onClick = onExit
        ),
        TvMenuEntry(
            key = "EXIT_APP",
            icon = Icons.AutoMirrored.Filled.ExitToApp,
            title = "Exit ${AppName}",
            description = "Close ${AppName}. Open it again from the TV's home screen: it comes back on " +
                (openingChannel(state)?.let { channelLabel(it, state.settings.tidyNames) } ?: "the last channel") +
                "." + if (state.settings.startOnBoot) " It also opens by itself when the TV turns on." else "",
            opens = false,
            onClick = onExitApp
        )
    )
}

private fun onOff(on: Boolean): String = if (on) "On" else "Off"

private fun textSizeLabel(percent: Int): String = when (percent) {
    TEXT_SIZE_LARGE -> "Large"
    TEXT_SIZE_EXTRA_LARGE -> "Extra large"
    else -> "Normal"
}

private fun qualityLabel(maxHeight: Int): String = if (maxHeight > 0) "Up to ${maxHeight}p" else "Auto"

/** Where the updater is, in a word or two, at the right of Updates in the TV menu. */
private fun updateShortStatus(u: UpdateStatus): String = when (u.phase) {
    UpdatePhase.IDLE -> "Not checked yet"
    UpdatePhase.CHECKING -> "Checking…"
    UpdatePhase.UP_TO_DATE -> "Up to date"
    UpdatePhase.AVAILABLE -> if (u.blocked) "Can't install" else "New version"
    UpdatePhase.DOWNLOADING ->
        "Downloading" + if (u.totalBytes > 0) " ${u.downloadedBytes * 100 / u.totalBytes}%" else "…"
    UpdatePhase.READY -> if (u.blocked) "Can't install" else "Ready to install"
    UpdatePhase.INSTALLING -> "Installing…"
}

private enum class PlaylistEdit { NAME, LINK, SIGN_IN, GUIDE }

/**
 * One saved playlist: put it in use, rename it, give it a new link or its own programme guide, or
 * delete it. An account with a provider shows its server and user name rather than its link, which
 * holds the password, how the account stands (asked of the provider each time this opens), and has
 * its sign-in changed rather than its link.
 */
@Composable
private fun PlaylistSection(state: UiState, vm: AppViewModel, id: String, onGone: () -> Unit) {
    val playlist = state.settings.playlists.firstOrNull { it.id == id }
    if (playlist == null) {
        // Deleted: back to the list.
        LaunchedEffect(Unit) { onGone() }
        return
    }
    val inUse = id == state.settings.activePlaylistId
    val login = remember(playlist.url, playlist.type) {
        if (playlist.type == "file") null else XtreamLogin.fromLink(playlist.url)
    }
    var editing by remember { mutableStateOf<PlaylistEdit?>(null) }
    var lastEdit by remember { mutableStateOf<PlaylistEdit?>(null) }
    var nameDraft by remember { mutableStateOf(playlist.name) }
    var linkDraft by remember { mutableStateOf(playlist.url) }
    var guideDraft by remember { mutableStateOf(playlist.guideUrl) }
    var isFile by remember { mutableStateOf(playlist.type == "file") }
    var serverDraft by remember { mutableStateOf("") }
    var userDraft by remember { mutableStateOf("") }
    var passwordDraft by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val renameButton = remember { FocusRequester() }
    val linkButton = remember { FocusRequester() }
    val guideButton = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    LaunchedEffect(Unit) {
        vm.clearPlaylistMessages()
        if (!touch) runCatching { first.requestFocus() }
    }
    // How the account stands, asked again when its sign-in changes.
    LaunchedEffect(playlist.url) { vm.checkAccount(id) }
    // Into the field when it opens (which brings up a phone's keyboard), and back to its button when
    // it closes, for the remote.
    LaunchedEffect(editing) {
        val edit = editing
        if (edit != null) {
            lastEdit = edit
            runCatching { field.requestFocus() }
        } else if (!touch) {
            val button = when (lastEdit) {
                PlaylistEdit.NAME -> renameButton
                PlaylistEdit.LINK, PlaylistEdit.SIGN_IN -> linkButton
                PlaylistEdit.GUIDE -> guideButton
                null -> null
            }
            button?.let { runCatching { it.requestFocus() } }
        }
    }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionTitle(playlist.name)
        BasicText(
            if (inUse) "In use: TV shows this playlist's ${channelsText(state.channels.size)}."
            else "Saved. Not in use: TV shows “${state.settings.activePlaylist?.name ?: "—"}”.",
            style = TextStyle(color = FluxOnSurface, fontSize = 20.sp)
        )
        if (login != null) {
            BasicText(
                "Server: ${login.serverLabel}   •   User name: ${login.username}",
                modifier = Modifier.formWidth(0.9f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxMuted, fontSize = 16.sp)
            )
            AccountStatus(state.accountCheck?.takeIf { it.playlistId == id })
        } else {
            BasicText(
                playlist.url,
                modifier = Modifier.formWidth(0.9f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxMuted, fontSize = 16.sp)
            )
        }
        GuideStatus(vm, playlist, inUse, account = login != null)
        ButtonRow {
            // One button whose job follows the playlist, so the focus stays on it once it is in use.
            FluxButton(
                if (inUse) "Refresh now" else "Use this playlist",
                focusRequester = first,
                icon = rememberVectorPainter(if (inUse) Icons.Filled.Refresh else Icons.Filled.PlayArrow),
                primary = !inUse
            ) {
                if (inUse) vm.refreshNow() else vm.usePlaylist(id)
            }
            FluxButton("Rename", focusRequester = renameButton) { nameDraft = playlist.name; editing = PlaylistEdit.NAME }
            if (login != null) {
                FluxButton("Change sign-in", focusRequester = linkButton) {
                    serverDraft = login.serverLabel
                    userDraft = login.username
                    passwordDraft = login.password
                    showPassword = false
                    editing = PlaylistEdit.SIGN_IN
                }
            } else {
                FluxButton("Change link", focusRequester = linkButton) {
                    linkDraft = playlist.url
                    isFile = playlist.type == "file"
                    editing = PlaylistEdit.LINK
                }
            }
            FluxButton("Programme guide", focusRequester = guideButton) {
                guideDraft = playlist.guideUrl
                editing = PlaylistEdit.GUIDE
            }
        }
        // Right under the buttons, where they are pressed: the load, how it went, and once Use this
        // playlist has put it in use, TV in a moment.
        PlaylistMessages(state)
        SwitchedCard(state, vm)
        when (editing) {
            PlaylistEdit.NAME -> {
                FluxTextField(
                    label = "Name",
                    value = nameDraft,
                    onValueChange = { nameDraft = it.take(60) },
                    modifier = Modifier.formWidth(0.6f),
                    focusRequester = field
                )
                ButtonRow {
                    FluxButton("Save name") { vm.renamePlaylist(id, nameDraft); editing = null }
                    FluxButton("Cancel") { editing = null }
                }
            }
            PlaylistEdit.LINK -> {
                FluxTextField(
                    label = "Playlist link (M3U) or file path",
                    value = linkDraft,
                    onValueChange = { linkDraft = it },
                    modifier = Modifier.formWidth(0.9f),
                    focusRequester = field,
                    keyboardType = KeyboardType.Uri
                )
                FluxToggleRow("Source is a local file", isFile, Modifier.formWidth(0.6f)) { isFile = it }
                ButtonRow {
                    FluxButton("Check and save link") {
                        vm.editPlaylistLink(id, linkDraft, if (isFile) "file" else "url")
                        editing = null
                    }
                    FluxButton("Cancel") { editing = null }
                }
            }
            PlaylistEdit.SIGN_IN -> {
                SignInFields(
                    server = serverDraft,
                    onServer = { serverDraft = it },
                    username = userDraft,
                    onUsername = { userDraft = it },
                    password = passwordDraft,
                    onPassword = { passwordDraft = it },
                    showPassword = showPassword,
                    onShowPassword = { showPassword = it },
                    focusRequester = field
                )
                ButtonRow {
                    FluxButton("Check and save sign-in") {
                        vm.editSignIn(id, serverDraft, userDraft, passwordDraft)
                        // Kept open when something is missing, which the message under it names.
                        if (XtreamLogin.fromParts(serverDraft, userDraft, passwordDraft) != null) editing = null
                    }
                    FluxButton("Cancel") { editing = null }
                }
            }
            PlaylistEdit.GUIDE -> {
                BasicText(
                    "TV uses the programme guide the playlist names, unless a link is set here. " +
                        "Leave it empty to go back to the playlist's own.",
                    style = TextStyle(color = FluxMuted, fontSize = 16.sp)
                )
                FluxTextField(
                    label = "Programme guide link (XMLTV, may end in .gz)",
                    value = guideDraft,
                    onValueChange = { guideDraft = it },
                    modifier = Modifier.formWidth(0.9f),
                    focusRequester = field,
                    keyboardType = KeyboardType.Uri
                )
                ButtonRow {
                    FluxButton("Save guide link") { vm.setGuideUrl(id, guideDraft); editing = null }
                    FluxButton("Use the playlist's own") { vm.setGuideUrl(id, ""); editing = null }
                    FluxButton("Cancel") { editing = null }
                }
            }
            null -> Unit
        }
        if (inUse) {
            BasicText(
                "To delete this playlist, first choose Use this playlist on another one.",
                style = TextStyle(color = FluxMuted, fontSize = 16.sp)
            )
        } else {
            FluxButton(if (confirmDelete) "Press again to delete “${playlist.name}”" else "Delete this playlist") {
                if (confirmDelete) {
                    vm.deletePlaylist(id)
                    onGone()
                } else {
                    confirmDelete = true
                }
            }
        }
    }
}

/**
 * Where [playlist]'s programme guide comes from and, for the playlist in use (the only one whose guide
 * is loaded), how loading it went.
 */
@Composable
private fun GuideStatus(vm: AppViewModel, playlist: SavedPlaylist, inUse: Boolean, account: Boolean = false) {
    val guide by vm.guide.collectAsStateWithLifecycle()
    val loading by vm.guideLoading.collectAsStateWithLifecycle()
    val problem by vm.guideProblem.collectAsStateWithLifecycle()
    val named by vm.playlistGuideUrls.collectAsStateWithLifecycle()
    val own = playlist.guideUrl.isNotBlank()
    val text = when {
        !inUse && own -> "Programme guide: the link set here."
        !inUse && account -> "Programme guide: the provider's, for this account."
        !inUse -> "Programme guide: the one the playlist names, if it names one."
        loading -> "Loading the programme guide…"
        problem != null -> problem.orEmpty()
        guide.updatedAtMs > 0 && guide.playlistId == playlist.id && guide.channelCount == 0 ->
            "The programme guide has none of this playlist's channels."
        guide.updatedAtMs > 0 && guide.playlistId == playlist.id ->
            "Programme guide: Now and Next for ${channelsText(guide.channelCount)}, updated ${saidTime(guide.updatedAtMs)}" +
                if (own) " (the link set here)." else "."
        !own && named.isEmpty() -> "This playlist names no programme guide. Set one with Programme guide."
        else -> "The programme guide loads shortly after TV starts playing."
    }
    BasicText(text, style = TextStyle(color = FluxOnSurface, fontSize = 18.sp))
}

/**
 * How an account's subscription stands ([AccountCheck]): the line under its server and user name. A
 * problem (it has ended, the password changed) shows in the warning colour.
 */
@Composable
private fun AccountStatus(check: AccountCheck?) {
    when (check) {
        null -> Unit
        is AccountCheck.Checking -> BasicText("Checking the account with the provider…", style = TextStyle(color = FluxAccent, fontSize = 18.sp))
        is AccountCheck.Known -> BasicText(
            check.text,
            modifier = Modifier.formWidth(0.9f),
            style = TextStyle(color = if (check.ok) FluxOnSurface else FluxWarning, fontSize = 18.sp)
        )
    }
}

/**
 * The server address, user name and password of an account, each with its icon, and a way to see the
 * password as it is typed: with a remote, a mistyped character is easy to miss behind dots. On a phone
 * that is the eye inside the password's field; on a TV, whose remote cannot reach inside a field, a
 * switch under it.
 */
@Composable
internal fun SignInFields(
    server: String,
    onServer: (String) -> Unit,
    username: String,
    onUsername: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    showPassword: Boolean,
    onShowPassword: (Boolean) -> Unit,
    focusRequester: FocusRequester? = null
) {
    val touch = LocalTouchUi.current
    FluxTextField(
        label = "Server address",
        value = server,
        onValueChange = onServer,
        modifier = Modifier.formWidth(0.8f),
        placeholder = "http://provider.example:8080",
        focusRequester = focusRequester,
        keyboardType = KeyboardType.Uri,
        icon = painterResource(R.drawable.ic_dns)
    )
    FluxTextField(
        label = "User name",
        value = username,
        onValueChange = onUsername,
        modifier = Modifier.formWidth(0.6f),
        autoCorrect = false,
        icon = rememberVectorPainter(Icons.Filled.Person)
    )
    FluxTextField(
        label = "Password",
        value = password,
        onValueChange = onPassword,
        modifier = Modifier.formWidth(0.6f),
        password = !showPassword,
        autoCorrect = false,
        icon = rememberVectorPainter(Icons.Filled.Lock),
        trailing = if (touch) {
            { EyeButton(showPassword, onShowPassword) }
        } else {
            null
        }
    )
    if (!touch) FluxToggleRow("Show the password", showPassword, Modifier.formWidth(0.6f)) { onShowPassword(it) }
}

/** What the three fields of the sign-in held before a paste filled them in, which Undo puts back. */
private data class SignInDraft(val server: String, val username: String, val password: String)

/**
 * An account with a provider, signed in to with the server address, user name and password the
 * provider gave: far less to type with a remote than a whole playlist link. Saved as the account's
 * playlist link, it is then a playlist like any other, of the account's live channels, and it brings
 * the account's films and series.
 *
 * On a phone, the provider's message can be pasted whole: the three are found in it and filled in
 * ([ProviderMessage]), to be checked and then signed in with. A paste never signs in by itself.
 */
@Composable
private fun SignInSection(state: UiState, vm: AppViewModel, onDone: () -> Unit) {
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    // What the last paste found and what the fields held before it; or why it found nothing.
    var found by remember { mutableStateOf<FoundSignIn?>(null) }
    var beforePaste by remember { mutableStateOf<SignInDraft?>(null) }
    var pasteProblem by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(Unit) {
        vm.clearPlaylistMessages()
        // On a phone, the keyboard would cover the paste box: the fields wait to be touched.
        if (!touch) runCatching { first.requestFocus() }
    }
    val paste: () -> Unit = {
        val text = clipboard.getText()?.text.orEmpty()
        val result = ProviderMessage.signIn(text)
        when {
            text.isBlank() -> pasteProblem = "Nothing to paste. Copy your provider's message first, then tap the box again."
            result != null -> {
                beforePaste = SignInDraft(server, username, password)
                result.server?.let { server = it }
                result.username?.let { username = it }
                result.password?.let { password = it }
                found = result
                pasteProblem = null
            }
            ProviderMessage.firstLink(text) != null ->
                pasteProblem = "What you copied is a playlist link, with no login in it. Go back and choose A link to add it."
            else -> pasteProblem = "No server, user name or password in what you copied. Type them below."
        }
    }
    val undo: () -> Unit = {
        beforePaste?.let {
            server = it.server
            username = it.username
            password = it.password
        }
        beforePaste = null
        found = null
    }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        FormTitle(painterResource(R.drawable.ic_key), "Provider login", "XTREAM CODES")
        BasicText(
            "The server address, user name and password your provider gave you for apps.",
            modifier = Modifier.formWidth(0.9f),
            style = TextStyle(color = FluxMuted, fontSize = 18.sp)
        )
        if (touch) {
            PasteBox(onClick = paste)
            found?.let { PastedBanner(foundText(it), all = it.complete, onUndo = undo) }
            pasteProblem?.let { PasteProblem(it) }
            OrTypeThem()
        }
        SignInFields(
            server = server,
            onServer = { server = it; pasteProblem = null },
            username = username,
            onUsername = { username = it; pasteProblem = null },
            password = password,
            onPassword = { password = it; pasteProblem = null },
            showPassword = showPassword,
            onShowPassword = { showPassword = it },
            focusRequester = first
        )
        FluxTextField(
            label = "Name (optional)",
            value = name,
            onValueChange = { name = it.take(60) },
            modifier = Modifier.formWidth(0.6f),
            placeholder = "For example: Sports package",
            icon = rememberVectorPainter(Icons.Filled.Edit)
        )
        ButtonRow {
            FluxButton("Sign in and add", icon = painterResource(R.drawable.ic_login), primary = true) {
                vm.addSignIn(server, username, password, name)
            }
        }
        AddStatusCard(state, vm, checking = "Signing in…", onNotNow = onDone)
        BasicText(
            "TV loads the account's live channels and their programme guide, and its films and series. " +
                "The password is never shown while watching.",
            modifier = Modifier.formWidth(0.9f),
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
    }
}

/**
 * A playlist link or file, typed with the remote (or a keyboard) when there is no phone at hand, or
 * pasted on a phone, whose Paste finds the link among whatever was copied with it. Under the field: a
 * provider's login link (get.php) brings films and series too, which a plain playlist link does not.
 */
@Composable
private fun AddByTypingSection(state: UiState, vm: AppViewModel, onDone: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var isFile by remember { mutableStateOf(false) }
    var pasteProblem by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(Unit) {
        vm.clearPlaylistMessages()
        // On a phone, the keyboard would cover what is said under the field: it waits to be touched.
        if (!touch) runCatching { first.requestFocus() }
    }
    val isLogin = remember(url) { XtreamLogin.fromLink(url) != null }
    val paste: () -> Unit = {
        val text = clipboard.getText()?.text.orEmpty()
        val link = ProviderMessage.firstLink(text)
        if (link != null) {
            url = link
            isFile = false
            pasteProblem = null
        } else {
            pasteProblem = if (text.isBlank()) "Nothing to paste. Copy the link first, then tap Paste." else "No link in what you copied."
        }
    }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        FormTitle(painterResource(R.drawable.ic_link), if (touch) "A playlist link" else "Type a playlist link", "M3U")
        FluxTextField(
            label = "Playlist address (M3U URL) or file path",
            value = url,
            onValueChange = { url = it; pasteProblem = null },
            modifier = Modifier.formWidth(0.9f),
            placeholder = "https://provider.example/playlist.m3u",
            focusRequester = first,
            keyboardType = KeyboardType.Uri,
            icon = painterResource(R.drawable.ic_link),
            trailing = if (touch) {
                { PasteButton(onClick = paste) }
            } else {
                null
            }
        )
        pasteProblem?.let { PasteProblem(it) }
        if (!isFile) LinkKindHint(isLogin)
        FluxTextField(
            label = "Name (optional)",
            value = name,
            onValueChange = { name = it.take(60) },
            modifier = Modifier.formWidth(0.6f),
            placeholder = "For example: Sports package",
            icon = rememberVectorPainter(Icons.Filled.Edit)
        )
        FluxToggleRow("Source is a local file", isFile, Modifier.formWidth(0.6f)) { isFile = it }
        ButtonRow {
            FluxButton("Check and add", icon = rememberVectorPainter(Icons.Filled.Check), primary = true) {
                vm.addTypedPlaylist(url, name, if (isFile) "file" else "url")
            }
            FluxButton("Use sample test playlist") {
                // The Google Play edition's is a short list of openly licensed test streams (play/).
                url = BuildConfig.SAMPLE_PLAYLIST_URL
                name = BuildConfig.SAMPLE_PLAYLIST_NAME
                isFile = false
                pasteProblem = null
            }
        }
        AddStatusCard(state, vm, onNotNow = onDone)
        BasicText(
            "A user name and password in the link are never shown while watching.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
    }
}

/**
 * The QR code a phone scans to send a playlist link or a sign-in to this device: a TV, or a phone or
 * tablet that another phone sends it to. The phone page answers only while this screen is open (and
 * for 15 minutes at most): leaving it ends the setup session. On a TV the code stands beside the
 * steps; on a touch screen above them, which fits a narrow screen.
 */
@Composable
private fun PhoneSetupSection(state: UiState, vm: AppViewModel, onDone: () -> Unit) {
    DisposableEffect(Unit) {
        vm.startPhoneSetup()
        onDispose { vm.stopPhoneSetup() }
    }
    val touch = LocalTouchUi.current
    val device = if (touch) "device" else "TV"
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!touch) runCatching { done.requestFocus() } }
    val setup = state.phoneSetup
    val address = setup?.address?.takeIf { !setup.ended }
    val muted = TextStyle(color = FluxMuted, fontSize = 18.sp)
    val restart: () -> Unit = { vm.startPhoneSetup(); if (!touch) runCatching { done.requestFocus() } }

    val code: @Composable (Modifier) -> Unit = { modifier ->
        Box(
            modifier.clip(RoundedCornerShape(12.dp)).background(if (address != null) Color.White else FluxSurface),
            contentAlignment = Alignment.Center
        ) {
            if (address != null) {
                QrCode(address, Modifier.fillMaxSize())
            } else {
                BasicText(
                    when {
                        setup == null || setup.starting -> "Preparing the code…"
                        setup.ended -> "Phone setup has ended"
                        else -> "No network"
                    },
                    modifier = Modifier.padding(24.dp),
                    style = TextStyle(color = FluxMuted, fontSize = 20.sp, textAlign = TextAlign.Center)
                )
            }
        }
    }
    val steps: @Composable ColumnScope.() -> Unit = {
        SectionTitle(if (touch) "Add channels from another phone" else "Add channels using your phone")
        when {
            setup == null || setup.starting -> BasicText("Preparing the code…", style = muted)
            setup.ended -> {
                BasicText("Phone setup has ended. Start again for a new code.", style = muted)
                FluxButton("Start again", onClick = restart)
            }
            address == null -> {
                BasicText(
                    "This $device is not connected to a network, so a phone cannot reach it. " +
                        if (touch) "Connect it to your Wi-Fi, then try again."
                        else "Connect the TV to your Wi-Fi or network cable, then try again.",
                    style = muted
                )
                FluxButton("Try again", onClick = restart)
            }
            else -> {
                BasicText(
                    if (touch) "Scan with the other phone to add channels." else "Scan with your phone to add channels.",
                    style = TextStyle(color = FluxOnSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                )
                BasicText(
                    "1. Point the phone's camera at the code and open the page it finds.\n" +
                        "2. Choose what your provider sent, a user name and password or a playlist link, fill it in " +
                        "and press Send to ${device.replaceFirstChar { it.uppercase() }}.",
                    style = TextStyle(color = FluxOnSurface, fontSize = 20.sp)
                )
                BasicText("The phone must be on the same Wi-Fi network as this $device.", style = muted)
                BasicText(
                    "This $device: ${setup.tvName}   •   code ${setup.tvCode}",
                    style = TextStyle(color = FluxOnSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                )
                if (state.addStatus == null) BasicText("Waiting for the phone…", style = TextStyle(color = FluxAccent, fontSize = 20.sp))
            }
        }
        AddStatusCard(state, vm)
        FluxButton("Done", focusRequester = done) { onDone() }
        if (setup != null && address != null && setup.typedAddress != null) {
            BasicText(
                "No camera? Type ${setup.typedAddress} in the phone's browser, then the code ${setup.tvCode}.",
                style = TextStyle(color = FluxMuted, fontSize = 15.sp)
            )
        }
    }

    if (touch) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            code(Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally))
            steps()
        }
    } else {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            code(Modifier.size(300.dp))
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = steps
            )
        }
    }
}

/** What a playlist load is doing while it runs, with the channels counted as they arrive, then how it went. */
@Composable
internal fun PlaylistMessages(state: UiState) {
    if (state.isRefreshing) LoadProgressLine(state.loadProgress, fallback = "Loading…")
    state.lastRefreshMessage?.let {
        BasicText(it, style = TextStyle(color = FluxOnSurface, fontSize = 20.sp))
    }
}

@Composable
private fun ChannelsSection(state: UiState, vm: AppViewModel) {
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    LaunchedEffect(Unit) { if (!touch) runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Channels & favorites")
        state.settings.activePlaylist?.let {
            BasicText("Favorites of “${it.name}”: each playlist keeps its own.", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        }
        FluxToggleRow(
            "Show only favorite channels",
            state.settings.favoritesOnly,
            Modifier.formWidth(0.7f),
            focusRequester = first
        ) { vm.setFavoritesOnly(it) }
        BasicText(
            "TV then lists only the channels marked ★. With none marked, it still shows them all.",
            modifier = Modifier.formWidth(0.8f),
            style = TextStyle(color = FluxMuted, fontSize = 16.sp)
        )
        BasicText(
            if (touch) "Tap a channel to add or remove a favorite ★" else "OK: add or remove a favorite ★",
            style = TextStyle(color = FluxMuted, fontSize = 18.sp)
        )
        if (state.channels.isEmpty()) {
            BasicText("No channels yet. Add a playlist first.", style = TextStyle(color = FluxMuted, fontSize = 22.sp))
        } else {
            LazyColumn(Modifier.formWidth(0.8f).weight(1f)) {
                itemsIndexed(state.channels, key = { _, c -> c.stableId }) { _, channel ->
                    ChannelRow(
                        number = channel.number,
                        name = channel.name,
                        logoUrl = channel.logoUrl,
                        isCurrent = false,
                        isFavorite = channel.stableId in state.favorites,
                        onClick = { vm.toggleFavorite(channel) }
                    )
                }
            }
        }
    }
}

/**
 * Preferences. [initialKey]: the setting the TV's focus starts on (null: the first); [scroll]: where
 * a phone's column is scrolled, kept while the channels of When MotionTV opens are open
 * ([onChooseStartChannel]).
 */
@Composable
private fun PreferencesSection(
    state: UiState,
    vm: AppViewModel,
    initialKey: String?,
    scroll: ScrollState,
    onChooseStartChannel: () -> Unit
) {
    if (LocalTouchUi.current) TouchPreferences(state, vm, scroll, onChooseStartChannel)
    else TvPreferences(state, vm, initialKey, onChooseStartChannel)
}

/**
 * Preferences on a phone: one scrolling column, each setting with its explanation under it. Nothing
 * of what only a TV does (starting when it turns on, its refresh rate) is here.
 */
@Composable
private fun TouchPreferences(state: UiState, vm: AppViewModel, scroll: ScrollState, onChooseStartChannel: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var userAgent by remember { mutableStateOf(state.settings.userAgent) }
    Column(
        modifier = Modifier.verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        SectionTitle("Preferences")
        BasicText("Text size", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        ButtonRow(spacing = 12.dp) {
            FluxChip("Normal", state.settings.textSizePercent == TEXT_SIZE_NORMAL) { vm.setTextSize(TEXT_SIZE_NORMAL) }
            FluxChip("Large", state.settings.textSizePercent == TEXT_SIZE_LARGE) { vm.setTextSize(TEXT_SIZE_LARGE) }
            FluxChip("Extra large", state.settings.textSizePercent == TEXT_SIZE_EXTRA_LARGE) {
                vm.setTextSize(TEXT_SIZE_EXTRA_LARGE)
            }
        }
        // A channel row as TV shows it at the size chosen; Settings itself keeps its size.
        BasicText(
            "12   Channel name, as the channel list shows it",
            style = TextStyle(color = FluxOnSurface, fontSize = 22.sp * (state.settings.textSizePercent / 100f))
        )

        FluxToggleRow(
            "Show what is on in the channel list",
            state.settings.programmeInList,
            Modifier.formWidth(0.7f)
        ) { vm.setProgrammeInList(it) }
        BasicText(
            "The programme on now, in smaller grey letters after each channel name, when the programme guide has it.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )

        FluxToggleRow(
            "Tidy capitals in channel names",
            state.settings.tidyNames,
            Modifier.formWidth(0.7f)
        ) { vm.setTidyNames(it) }
        BasicText(
            TIDY_NAMES_DESCRIPTION,
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )

        FluxToggleRow(
            "Even out the volume between channels",
            state.settings.evenVolume,
            Modifier.formWidth(0.7f)
        ) { vm.setEvenVolume(it) }
        BasicText(
            "Quiet channels are brought up and loud ones down, so changing channel does not need the volume button.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )

        BasicText("Maximum quality", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        ButtonRow(spacing = 12.dp) {
            FluxChip("Auto", state.settings.maxVideoHeight == 0) { vm.setMaxVideoHeight(0) }
            FluxChip("Up to 720p", state.settings.maxVideoHeight == 720) { vm.setMaxVideoHeight(720) }
            FluxChip("Up to 1080p", state.settings.maxVideoHeight == 1080) { vm.setMaxVideoHeight(1080) }
        }

        if (BuildConfig.CHOSEN_START_CHANNEL) {
            TouchOpensOn(rememberStartChannelInfo(state), vm, onChoose = onChooseStartChannel)
        }

        // Phones and tablets only: a TV box stops when its screen goes off, as it always has.
        FluxToggleRow(
            "Keep playing with the screen off",
            state.settings.playWithScreenOff,
            Modifier.formWidth(0.7f)
        ) { vm.setPlayWithScreenOff(it) }
        BasicText(
            "The channel's sound goes on when the phone's screen turns off, with Stop on the lock " +
                "screen. The picture comes back when you return to ${AppName}. Uses more battery and data.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )

        BasicText("Automatic playlist refresh", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        ButtonRow(spacing = 12.dp) {
            FluxChip("Every 6 hours", state.settings.refreshIntervalHours == 6) { vm.setRefreshHours(6) }
            FluxChip("Every 12 hours", state.settings.refreshIntervalHours == 12) { vm.setRefreshHours(12) }
            FluxChip("Every 24 hours", state.settings.refreshIntervalHours == 24) { vm.setRefreshHours(24) }
        }

        BasicText("Player name sent to the provider", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        BasicText(
            "Some providers only serve players they know: enter the name they give (for example " +
                "VLC/3.0.20). Empty: $DEFAULT_USER_AGENT. A channel's own entry in the playlist still comes first.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
        FluxTextField(
            label = "User-Agent",
            value = userAgent,
            onValueChange = { userAgent = it.take(200) },
            modifier = Modifier.formWidth(0.7f),
            placeholder = DEFAULT_USER_AGENT
        )
        ButtonRow {
            FluxButton("Save player name") { vm.setUserAgent(userAgent) }
            FluxButton("Use ${AppName}'s own") { userAgent = ""; vm.setUserAgent("") }
        }

        BasicText("Settings PIN (optional)", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        BasicText(
            if (state.settings.adminPin.isBlank()) "No PIN set" else "A PIN is set",
            style = TextStyle(color = FluxOnSurface, fontSize = 18.sp)
        )
        FluxTextField(
            label = "New PIN (digits)",
            value = pin,
            onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8) },
            modifier = Modifier.formWidth(0.4f),
            keyboardType = KeyboardType.NumberPassword
        )
        ButtonRow {
            FluxButton("Save PIN") { vm.setAdminPin(pin); pin = "" }
            FluxButton("Clear PIN") { vm.setAdminPin(""); pin = "" }
        }
    }
}

/**
 * Preferences on a TV, in two panes ([TvSettingsList]): the settings down the left with their state,
 * and the panel about the one in focus on the right, with its explanation, its options, the field of
 * a setting that is typed, and what Start with the TV still needs from Android or Shizuku. The focus
 * starts on [initialKey], or else on the first setting.
 */
@Composable
private fun TvPreferences(state: UiState, vm: AppViewModel, initialKey: String?, onChooseStartChannel: () -> Unit) {
    val context = LocalContext.current
    val settings = state.settings
    var userAgent by remember { mutableStateOf(settings.userAgent) }
    var pin by remember { mutableStateOf("") }
    val startChannel = if (BuildConfig.CHOSEN_START_CHANNEL) rememberStartChannelInfo(state) else null
    // Android 10+ blocks an app from opening itself unless it is exempt, so on those versions Start
    // with the TV needs one permission from the administrator to have any effect.
    val needsSelfStart = settings.startOnBoot && !canStartItself(context)
    // A force-stopped app is not run again by a wake. Where Shizuku runs on the TV, FluxTV can have a
    // helper that outlives it; without Shizuku there is nothing to show.
    val shizuku = (context.applicationContext as FluxTvApplication).shizukuWake
    val shizukuState by shizuku.state.collectAsState()

    val textSizes = listOf(TEXT_SIZE_NORMAL, TEXT_SIZE_LARGE, TEXT_SIZE_EXTRA_LARGE)
    val qualities = listOf(0, 720, 1080)
    val refreshHours = listOf(6, 12, 24)
    val items = listOfNotNull(
        TvSettingItem(
            key = "textSize",
            label = "Text size on TV",
            description = "The size of the letters while watching: the channel list, the banner and the " +
                "messages. Settings keeps its own size.",
            kind = TvSettingKind.Choice(
                listOf("Normal", "Large", "Extra large"),
                textSizes.indexOf(settings.textSizePercent).coerceAtLeast(0)
            ) { vm.setTextSize(textSizes[it]) },
            panel = {
                Spacer(Modifier.height(12.dp))
                // A channel row as TV shows it at the size chosen.
                BasicText(
                    "12   Channel name, as the channel list shows it",
                    style = TextStyle(color = FluxOnSurface, fontSize = 22.sp * (settings.textSizePercent / 100f))
                )
            }
        ),
        TvSettingItem(
            key = "programmeInList",
            label = "What is on, in the list",
            title = "Show what is on in the channel list",
            description = "The programme on now, in smaller grey letters after each channel name, when the " +
                "programme guide has it.",
            kind = TvSettingKind.Toggle(settings.programmeInList) { vm.setProgrammeInList(it) }
        ),
        TvSettingItem(
            key = "tidyNames",
            label = "Tidy capitals",
            title = "Tidy capitals in channel names",
            description = TIDY_NAMES_DESCRIPTION,
            kind = TvSettingKind.Toggle(settings.tidyNames) { vm.setTidyNames(it) }
        ),
        TvSettingItem(
            key = "evenVolume",
            label = "Even volume",
            title = "Even out the volume between channels",
            description = "Quiet channels are brought up and loud ones down, so changing channel does not " +
                "need the volume button.",
            kind = TvSettingKind.Toggle(settings.evenVolume) { vm.setEvenVolume(it) }
        ),
        TvSettingItem(
            key = "maxQuality",
            label = "Maximum quality",
            description = "The best picture TV takes from a channel that offers several. Auto: the best " +
                "the TV and the connection allow. A lower one uses less data, for a slow connection.",
            kind = TvSettingKind.Choice(
                listOf("Auto", "Up to 720p", "Up to 1080p"),
                qualities.indexOf(settings.maxVideoHeight).coerceAtLeast(0)
            ) { vm.setMaxVideoHeight(qualities[it]) }
        ),
        TvSettingItem(
            key = "frameRate",
            label = "Match refresh rate",
            title = "Match TV refresh rate to the video",
            description = "The TV switches to the refresh rate that suits the channel's frame rate, for " +
                "smooth movement, where it has one at the same resolution. Many TVs go dark for a " +
                "second or more as they switch. Off: the TV goes back to its own mode at once.",
            kind = TvSettingKind.Toggle(settings.frameRateMatching) { vm.setFrameRateMatching(it) }
        ),
        TvSettingItem(
            key = "startOnBoot",
            label = "Start with the TV",
            title = "Start ${AppName} when the TV turns on",
            description = if (BuildConfig.CHOSEN_START_CHANNEL) {
                "${AppName} opens by itself when the TV turns on or wakes, with nothing to press, on the " +
                    "channel Opens on says."
            } else {
                "${AppName} opens by itself on the last channel when the TV turns on or wakes, with " +
                    "nothing to press."
            },
            kind = TvSettingKind.Toggle(settings.startOnBoot) { vm.setStartOnBoot(it) },
            note = if (needsSelfStart) "Needs one more permission" else null,
            interactive = needsSelfStart || shizukuState == ShizukuWake.State.NEEDS_PERMISSION,
            enterHint = "allow",
            panel = { controls ->
                val muted = TextStyle(color = FluxMuted, fontSize = 18.sp, lineHeight = 25.sp)
                var focusTaken = false
                // The first button takes the focus that ▶ moves to.
                fun firstButton(): FocusRequester? = if (focusTaken) null else controls.focusRequester.also { focusTaken = true }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (needsSelfStart) {
                        BasicText(
                            "This Android version needs one more permission before ${AppName} may open itself. " +
                                "Choose ${AppName} on the next screen and allow it.",
                            style = TextStyle(color = FluxWarning, fontSize = 18.sp, lineHeight = 25.sp)
                        )
                        FluxButton("Allow ${AppName} to open itself", focusRequester = firstButton()) {
                            openSelfStartPermission(context)
                        }
                    }
                    when (shizukuState) {
                        ShizukuWake.State.NOT_RUNNING -> Unit
                        ShizukuWake.State.NEEDS_PERMISSION -> {
                            BasicText(
                                "Shizuku is running on this TV. Allow ${AppName} to use it and ${AppName} will also " +
                                    "start by itself when the TV wakes after it was force-stopped.",
                                style = muted
                            )
                            FluxButton("Allow ${AppName} to use Shizuku", focusRequester = firstButton()) {
                                shizuku.requestPermission()
                            }
                        }
                        ShizukuWake.State.STARTING -> BasicText("Starting the Shizuku helper…", style = muted)
                        ShizukuWake.State.ACTIVE -> BasicText(
                            "Shizuku helper active: ${AppName} starts when the TV wakes, even after a force-stop.",
                            style = muted
                        )
                    }
                }
            }
        ),
        startChannel?.let { tvOpensOnItem(it, vm, onChoose = onChooseStartChannel) },
        TvSettingItem(
            key = "refresh",
            label = "Playlist refresh",
            title = "Automatic playlist refresh",
            description = "How often the playlist in use is downloaded again, for the channels the provider " +
                "adds or moves. Channel numbers and favorites stay as they are.",
            kind = TvSettingKind.Choice(
                listOf("Every 6 hours", "Every 12 hours", "Every 24 hours"),
                refreshHours.indexOf(settings.refreshIntervalHours).coerceAtLeast(0)
            ) { vm.setRefreshHours(refreshHours[it]) }
        ),
        TvSettingItem(
            key = "userAgent",
            label = "Player name",
            description = "The name ${AppName} gives the provider. Some only serve players they know: enter " +
                "the one they give, for example VLC/3.0.20. Empty: $DEFAULT_USER_AGENT.",
            kind = TvSettingKind.Edit(settings.userAgent.ifBlank { "${AppName}'s own" }),
            panel = { controls ->
                FluxTextField(
                    label = "User-Agent",
                    value = userAgent,
                    onValueChange = { userAgent = it.take(200) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = DEFAULT_USER_AGENT,
                    focusRequester = controls.focusRequester
                )
                Spacer(Modifier.height(16.dp))
                ButtonRow {
                    FluxButton("Save") { vm.setUserAgent(userAgent); controls.done() }
                    FluxButton("Use ${AppName}'s own") { userAgent = ""; vm.setUserAgent(""); controls.done() }
                }
            }
        ),
        TvSettingItem(
            key = "pin",
            label = "Settings PIN",
            description = "Asked before Settings opens, so that only whoever knows it can change the " +
                "playlists and preferences. Digits only, up to 8. Optional.",
            kind = TvSettingKind.Edit(if (settings.adminPin.isBlank()) "None" else "Set"),
            panel = { controls ->
                FluxTextField(
                    label = "New PIN (digits)",
                    value = pin,
                    onValueChange = { pin = it.filter { c -> c.isDigit() }.take(8) },
                    modifier = Modifier.fillMaxWidth(0.6f),
                    focusRequester = controls.focusRequester,
                    keyboardType = KeyboardType.NumberPassword
                )
                Spacer(Modifier.height(16.dp))
                ButtonRow {
                    FluxButton("Save PIN") { vm.setAdminPin(pin); pin = ""; controls.done() }
                    FluxButton("Clear PIN") { vm.setAdminPin(""); pin = ""; controls.done() }
                }
            }
        )
    )
    TvSettingsList("Preferences", items, initialKey = initialKey)
}

@Composable
private fun DiagnosticsSection(state: UiState, vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    var reachability by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    LaunchedEffect(Unit) { if (!touch) runCatching { first.requestFocus() } }
    // Buffer, bandwidth and dropped frames otherwise only refresh on playback state changes.
    LaunchedEffect(Unit) {
        while (true) {
            vm.refreshDiagnostics()
            delay(1_000)
        }
    }
    // Read from the player directly rather than through UiState, which would change with them.
    val d by vm.controller.diagnostics.collectAsStateWithLifecycle()
    val events by vm.controller.events.collectAsStateWithLifecycle()
    val history = remember(events) { newestFirst(events) }
    val list = rememberLazyListState()
    // ▲ from the newest entry goes back to Check this channel, the screen's first button, rather than
    // to Clear history, which the focus would otherwise find nearest and which OK would empty.
    val backToTop: () -> Unit = {
        scope.launch {
            list.scrollToItem(0)
            delay(60)
            runCatching { first.requestFocus() }
        }
    }

    // One list, figures and history alike, so that a phone held sideways, too short for the figures
    // alone, can scroll down to the history; a TV shows it as before, the history under the figures.
    // On a TV each entry of the history takes the focus: ▼ from the buttons goes down through it,
    // and the list follows, so that whoever helps a Viewer can read it with the remote alone.
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
            item { SectionTitle("Diagnostics", Modifier.padding(bottom = 12.dp)) }
            item {
                ButtonRow(Modifier.padding(bottom = 12.dp)) {
                    FluxButton("Check this channel", focusRequester = first) {
                        val channel = state.currentChannel
                        if (channel != null) {
                            reachability = "Checking…"
                            scope.launch { reachability = if (vm.checkReachable(channel)) "Reachable" else "Not reachable" }
                        }
                    }
                    FluxButton("Clear history") { vm.clearDiagnostics() }
                }
            }

            item {
                Column(Modifier.padding(bottom = 12.dp)) {
                    InfoRow("${AppName} version", vm.installedVersion)
                    InfoRow("Channel", d.channelName ?: "—")
                    reachability?.let { InfoRow("Reachability", it) }
                    InfoRow("Decoding", decodeLabel(d))
                    InfoRow("Resolution", if (d.videoWidth > 0) "${d.videoWidth}×${d.videoHeight}" else "—")
                    InfoRow("Frame rate", frameRateLabel(d))
                    InfoRow("Video codec", d.videoCodec ?: "—")
                    InfoRow("Audio codec", d.audioCodec ?: "—")
                    InfoRow("Sound decoder", soundDecoderLabel(d))
                    InfoRow("Sound output", d.soundOutput ?: "—")
                    InfoRow("Video bitrate", if (d.videoBitrate > 0) "${d.videoBitrate / 1000} kbps" else "—")
                    InfoRow("Estimated bandwidth", if (d.bandwidthBps > 0) formatMbps(d.bandwidthBps) else "—")
                    InfoRow("Buffered", "${d.bufferedMs / 1000} s")
                    InfoRow("Dropped frames", d.droppedFrames.toString())
                    InfoRow("Buffering events", d.bufferingEvents.toString())
                    InfoRow("Recoveries", d.recoveryCount.toString())
                    InfoRow("Channel startup time", if (d.startupTimeMs > 0) "${d.startupTimeMs} ms" else "—")
                    if (BuildConfig.PICTURE_TIMING) InfoRow("Time to picture", pictureTimeLabel(d))
                    if (BuildConfig.START_STEPS) {
                        InfoRow("Last start, step by step", if (d.startSteps.isEmpty()) "—" else "")
                        d.startSteps.forEach { (what, howLong) -> InfoRow("      $what", howLong) }
                    }
                    InfoRow("Volume levelling", d.volumeLevelling)
                    InfoRow("Playback state", d.playbackState)
                }
            }

            item {
                BasicText(
                    "History",
                    modifier = Modifier.padding(bottom = 12.dp),
                    style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                )
            }
            itemsIndexed(history, key = { _, entry -> entry.first }) { i, (_, event) ->
                HistoryEntry(event, focusable = !touch, onUp = if (i == 0) backToTop else null)
            }
        }
        if (!touch) {
            Spacer(Modifier.height(10.dp))
            TvKeyHint(if (history.isEmpty()) "Back: Settings" else "▲ ▼: read the history   •   Back: Settings")
        }
    }
}

/**
 * One entry of the Diagnostics history: when, what kind and on which channel, then what happened.
 * [focusable]: on a TV, so that the remote can go through the history; the entry in focus is framed
 * as an on-or-off setting's line is. [onUp]: what ▲ does there instead of going to what is above.
 */
@Composable
private fun HistoryEntry(event: DiagnosticsEvent, focusable: Boolean, onUp: (() -> Unit)? = null) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val frame = if (focusable) {
        Modifier
            .padding(vertical = 2.dp)
            .onFocusChanged { focused = it.isFocused }
            // Read out as one, when, kind, channel and what happened together.
            .semantics(mergeDescendants = true) {}
            .then(
                if (onUp == null) Modifier
                else Modifier.onPreviewKeyEvent { e ->
                    val up = e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp
                    if (up) onUp()
                    up
                }
            )
            .focusable()
            .clip(shape)
            .background(if (focused) FluxSurfaceVariant else Color.Transparent)
            .border(3.dp, if (focused) FluxAccent else Color.Transparent, shape)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    } else {
        Modifier.padding(vertical = 4.dp)
    }
    Column(Modifier.fillMaxWidth().then(frame)) {
        BasicText(
            "${formatTime(event.timestampMs)}  [${event.category}]  ${event.channelName ?: ""}",
            style = TextStyle(color = FluxMuted, fontSize = 14.sp)
        )
        BasicText(event.message, style = TextStyle(color = FluxOnSurface, fontSize = 16.sp))
    }
}

/**
 * The history newest first, each entry with a key of its own, so that the entry in focus keeps it
 * (and stays where it is on screen) when a new one comes in above it. Two entries alike to the
 * millisecond are told apart by their order.
 */
private fun newestFirst(events: List<DiagnosticsEvent>): List<Pair<String, DiagnosticsEvent>> {
    val seen = HashMap<String, Int>()
    return events.map { event ->
        val same = "${event.timestampMs}|${event.category}|${event.message.hashCode()}"
        val n = seen.merge(same, 1, Int::plus)
        "$same|$n" to event
    }.asReversed()
}

/**
 * Settings → Updates: the version running and the newest one, how this TV installs updates and what
 * it still needs for that, and the switch and address behind it all. Nothing here is needed for
 * updates to happen: it is where an administrator sees that they do, and why not if they do not.
 */
@Composable
private fun UpdatesSection(state: UiState, vm: AppViewModel) {
    if (!BuildConfig.SELF_UPDATE) {
        StoreUpdatesSection(vm)
        return
    }
    val context = LocalContext.current
    val updates by vm.updates.collectAsStateWithLifecycle()
    var route by remember { mutableStateOf(vm.updateRoute()) }
    var canRelaunch by remember { mutableStateOf(vm.canRelaunchAfterUpdate()) }
    var address by remember { mutableStateOf(state.settings.updateUrl) }
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    LaunchedEffect(Unit) { if (!touch) runCatching { first.requestFocus() } }
    // What decides the way updates install changes in Android's own screens, which say nothing back.
    LaunchedEffect(Unit) {
        while (true) {
            route = vm.updateRoute()
            canRelaunch = vm.canRelaunchAfterUpdate()
            delay(1_000)
        }
    }
    val device = if (touch) "device" else "TV"

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        SectionTitle("Updates")
        Column(Modifier.formWidth(0.7f)) {
            InfoRow("This ${AppName}", vm.installedVersion)
            InfoRow(
                "Newest",
                updates.latest?.label ?: if (updates.phase == UpdatePhase.UP_TO_DATE) "The same" else "—"
            )
            InfoRow("Last looked", if (updates.lastCheckMs > 0) saidTime(updates.lastCheckMs).capitalized() else "Not yet")
        }
        BasicText(
            updateStatusText(updates, route, state.settings.autoUpdate),
            style = TextStyle(color = FluxOnSurface, fontSize = 20.sp)
        )
        updates.problem?.let { problem ->
            val retry = if (!updates.blocked && updates.nextTryMs > System.currentTimeMillis()) {
                " Next try: ${saidTime(updates.nextTryMs)}."
            } else {
                ""
            }
            BasicText("$problem.$retry", style = TextStyle(color = FluxMuted, fontSize = 17.sp))
        }
        ButtonRow {
            FluxButton("Check for updates", focusRequester = first) { vm.checkForUpdates() }
            val busy = updates.phase == UpdatePhase.DOWNLOADING || updates.phase == UpdatePhase.INSTALLING ||
                updates.phase == UpdatePhase.CHECKING
            if (updates.latest != null && !busy) FluxButton("Install now") { vm.installUpdateNow() }
        }

        FluxToggleRow(
            "Update ${AppName} automatically",
            state.settings.autoUpdate,
            Modifier.formWidth(0.7f)
        ) { vm.setAutoUpdate(it) }
        BasicText(
            "New versions are downloaded in the background and installed when nobody is watching: in " +
                "standby, or when ${AppName} starts. Settings and channels are kept. Off: ${AppName} still looks, " +
                "and Install now installs.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )

        BasicText("How updates install on this $device", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        BasicText(routeText(route, device), style = TextStyle(color = FluxOnSurface, fontSize = 18.sp))
        if (route == InstallRoute.NOT_ALLOWED) {
            FluxButton("Allow ${AppName} to install updates") { openInstallPermission(context) }
        }
        if (!touch) {
            // Shizuku is the quiet way on every Android version: say so where it runs and is not allowed.
            val shizuku = (context.applicationContext as FluxTvApplication).shizukuWake
            val shizukuState by shizuku.state.collectAsState()
            if (shizukuState == ShizukuWake.State.NEEDS_PERMISSION) {
                BasicText(
                    "Shizuku is running on this TV. Allow ${AppName} to use it and updates install without " +
                        "any question, on any Android version.",
                    style = TextStyle(color = FluxMuted, fontSize = 17.sp)
                )
                FluxButton("Allow ${AppName} to use Shizuku") { shizuku.requestPermission() }
            }
            if ((route == InstallRoute.SILENT || route == InstallRoute.HELPER) && !canRelaunch) {
                BasicText(
                    "To come back by itself after an update installed while it is on screen, ${AppName} needs " +
                        "\"Display over other apps\". Until then, updates are installed only while ${AppName} is " +
                        "off screen (standby).",
                    style = TextStyle(color = FluxMuted, fontSize = 17.sp)
                )
                FluxButton("Allow ${AppName} to open itself") { openSelfStartPermission(context) }
            }
        }

        BasicText("Update address", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        BasicText(
            "Where ${AppName} looks for new versions: the update.json of a release. Empty: ${BuildConfig.UPDATE_URL}",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
        FluxTextField(
            label = "update.json address",
            value = address,
            onValueChange = { address = it.take(500) },
            modifier = Modifier.formWidth(0.7f),
            placeholder = "Default address",
            keyboardType = KeyboardType.Uri
        )
        ButtonRow {
            FluxButton("Save address") { vm.setUpdateUrl(address) }
            FluxButton("Use the default") { address = ""; vm.setUpdateUrl("") }
        }
    }
}

/**
 * Settings → Updates in the Google Play edition. Google Play installs its updates, and its policy lets
 * an app from Google Play be updated no other way, so this shows the version running and opens its
 * page in Google Play, where an update can also be started by hand.
 */
@Composable
private fun StoreUpdatesSection(vm: AppViewModel) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    LaunchedEffect(Unit) { if (!touch) runCatching { first.requestFocus() } }
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        SectionTitle("Updates")
        Column(Modifier.formWidth(0.7f)) {
            InfoRow("This ${AppName}", vm.installedVersion)
        }
        BasicText(
            "Google Play keeps $AppName up to date, as it does the other apps from Google Play. Playlists, " +
                "favorites and settings are kept through each update.",
            style = TextStyle(color = FluxOnSurface, fontSize = 20.sp)
        )
        ButtonRow {
            FluxButton("Open in Google Play", focusRequester = first) { openStorePage(context) }
        }
    }
}

/** This app's page in the Google Play app, or on the web where the Play app cannot open it. */
private fun openStorePage(context: Context) {
    val id = context.packageName
    for (address in listOf("market://details?id=$id", "https://play.google.com/store/apps/details?id=$id")) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: Exception) {
            // No app for that address: try the next one.
        }
    }
}

private fun updateStatusText(u: UpdateStatus, route: InstallRoute, automatic: Boolean): String = when (u.phase) {
    UpdatePhase.IDLE -> "${AppName} has not looked for updates yet."
    UpdatePhase.CHECKING -> "Looking for updates…"
    UpdatePhase.UP_TO_DATE -> "${AppName} is up to date."
    UpdatePhase.AVAILABLE -> when {
        u.blocked -> "A new version is available, but it cannot be installed on this TV."
        automatic -> "A new version is available. It is downloaded by itself."
        else -> "A new version is available. Install now downloads and installs it."
    }
    UpdatePhase.DOWNLOADING -> {
        val percent = if (u.totalBytes > 0) " ${u.downloadedBytes * 100 / u.totalBytes}%" else ""
        "Downloading the new version…$percent"
    }
    UpdatePhase.READY -> "The new version is downloaded and checked. " + when {
        u.blocked -> "It cannot be installed on this TV."
        !automatic -> "Install now installs it."
        route == InstallRoute.HELPER || route == InstallRoute.SILENT ->
            "It installs by itself when ${AppName} is next off screen (standby) or starts."
        route == InstallRoute.CONFIRM -> "Android asks about it when ${AppName} next starts: choose Install."
        else -> "It installs once ${AppName} is allowed to (below)."
    }
    UpdatePhase.INSTALLING -> "Installing the new version…"
}

private fun routeText(route: InstallRoute, device: String): String = when (route) {
    InstallRoute.HELPER ->
        "Silently, through the Shizuku helper: nothing to answer, and ${AppName} comes back by itself."
    InstallRoute.SILENT ->
        "Silently: this Android version installs ${AppName}'s own updates without asking anyone."
    InstallRoute.CONFIRM ->
        "Android asks before each installation on this $device. ${AppName} shows the question when it starts, " +
            "at most once a day: choose Install. With Shizuku running on a TV, nothing is asked."
    InstallRoute.NOT_ALLOWED ->
        "${AppName} is not allowed to install apps yet. Choose ${AppName} on the next screen and allow it; this is " +
            "needed once."
}

/**
 * The picture's decoder: the one Media3 started for this channel, or kept from the channel before
 * (said so); "Not reported" for a picture with neither, "—" with no picture.
 */
private fun decodeLabel(d: DiagnosticsSnapshot): String {
    val name = d.videoDecoder ?: return if (d.videoWidth > 0) "Not reported" else "—"
    val hw = d.hardwareDecoding
    val kind = when (hw) {
        true -> "Hardware"
        false -> "Software"
        null -> "Unknown"
    }
    return "$kind ($name)" + if (d.videoDecoderKept) ", kept from the channel before" else ""
}

/** The sound's decoder, as [decodeLabel]; none for sound passed through undecoded. */
private fun soundDecoderLabel(d: DiagnosticsSnapshot): String = when {
    d.audioDecoder != null -> d.audioDecoder + if (d.audioDecoderKept) ", kept from the channel before" else ""
    d.soundPassedThrough -> "None: passed through"
    d.soundOutput != null -> "Not reported"
    else -> "—"
}

/** "25 fps", "29.97 fps (measured)": measured when the stream does not say it (plain MPEG-TS). */
private fun frameRateLabel(d: DiagnosticsSnapshot): String {
    if (d.frameRate <= 0f) return "—"
    val rate = String.format(Locale.ROOT, "%.3f", d.frameRate).trimEnd('0').trimEnd('.')
    return if (d.frameRateMeasured) "$rate fps (measured)" else "$rate fps"
}

private fun formatMbps(bitsPerSecond: Long): String =
    String.format(Locale.getDefault(), "%.1f Mbps", bitsPerSecond / 1_000_000.0)

/**
 * MotionTV's "Time to picture": how long the channel took to show its picture ("—" while it has not
 * yet), and once three channels have, what is typical of the last ones (see PictureTimes).
 */
private fun pictureTimeLabel(d: DiagnosticsSnapshot): String {
    val now = if (d.pictureTimeMs > 0) "${d.pictureTimeMs} ms" else "—"
    if (d.pictureTimesCounted < 3) return now
    return "$now · typically ${d.typicalPictureTimeMs} ms (last ${channelsText(d.pictureTimesCounted)})"
}

/** A moment in Settings, in words: "today 17:43" ([whenText]). */
private fun saidTime(ms: Long): String = whenText(ms, System.currentTimeMillis())

private fun String.capitalized(): String = replaceFirstChar { it.uppercase() }

/** Diagnostics' history: to the second, as a log is read. */
private fun formatTime(ms: Long): String =
    if (ms <= 0) "—" else SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ms))

/** What Preferences → Tidy capitals does, on the phone and on the TV. */
private const val TIDY_NAMES_DESCRIPTION =
    "Names written all in capitals, such as “POP MASRAHIYAT”, read “Pop Masrahiyat”: quicker to read, " +
        "and more of a long name fits. Initials and codes stay as they are (MBC, HD, 2M)."
