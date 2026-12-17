package com.fluxtv.app.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.AppName
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.R
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.setup.AddStatus
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.FluxToggleRow
import com.fluxtv.app.ui.components.LoadProgressLine
import com.fluxtv.app.ui.components.SectionTitle
import com.fluxtv.app.ui.components.formWidth
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.delay

/** The dark of text on the accent, as the theme's onPrimary. */

/** The background of an icon in the accent: the accent, faint. */
private val AccentFaint = FluxAccent.copy(alpha = 0.16f)

/** Where an example of what a provider sends is written, darker than the tile it is on. */
private val SampleBackground = Color(0xFF0B1118)

/** The small labels in capitals beside a title (M3U, XTREAM). */
private val TagText = Color(0xFFE3EAF2)

/**
 * Settings → Playlists, asking first what the provider gave, in the provider's own words: a link (an
 * M3U playlist) or a login (an Xtream Codes server, user name and password). Each way says what it
 * brings, since a login also brings films and series and a link does not. Then the saved playlists,
 * each with what it is and, for a login, how its subscription stands.
 *
 * On a phone, the two ways are tiles side by side, one above the other when the phone's text is large;
 * another phone can send either one. On a TV, the phone comes first and has the focus: typing a link
 * with a remote is the slowest way.
 */
@Composable
internal fun PlaylistsSection(
    state: UiState,
    vm: AppViewModel,
    onOpen: (String) -> Unit,
    onAddByPhone: () -> Unit,
    onAddByTyping: () -> Unit,
    onSignIn: () -> Unit
) {
    val first = remember { FocusRequester() }
    val touch = LocalTouchUi.current
    LaunchedEffect(Unit) {
        vm.clearPlaylistMessages()
        if (!touch) runCatching { first.requestFocus() }
    }
    val settings = state.settings
    // The playlist whose Use this playlist was pressed in the list, which says it is loading.
    var switchingId by remember { mutableStateOf<String?>(null) }
    // Days to an end are counted from when the screen opened: near enough, and it opens often.
    val now = remember { System.currentTimeMillis() }
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (touch) 20.dp else 14.dp)
    ) {
        val firstRun = settings.playlists.isEmpty()
        if (firstRun) {
            // Nothing to watch yet: say what this screen is for, and that TV follows by itself.
            SectionTitle("Welcome to $AppName")
            BasicText(
                "Add the channels your provider gave you. TV starts playing as soon as they have loaded.",
                modifier = Modifier.formWidth(0.8f),
                style = TextStyle(color = FluxMuted, fontSize = 18.sp)
            )
        } else {
            SectionTitle("Playlists")
            if (settings.activePlaylist == null) {
                BasicText("No playlist yet. Add one to start watching.", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(
                "What did your provider give you?",
                style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            if (touch) {
                TouchAddTiles(onLink = onAddByTyping, onLogin = onSignIn)
                BothHint()
                PhoneRow(onAddByPhone)
            } else {
                TvAddTiles(first, onPhone = onAddByPhone, onLink = onAddByTyping, onLogin = onSignIn)
                BothHint()
            }
            // No provider yet: the sample channels, in one press, so there is something to watch now.
            // A small link on a phone; with a remote a button, which shows when it has the focus.
            if (firstRun) {
                val tryDemo = { vm.addTypedPlaylist(BuildConfig.SAMPLE_PLAYLIST_URL, BuildConfig.SAMPLE_PLAYLIST_NAME, "url") }
                if (touch) SmallTextButton("No provider yet? Try the demo channels", rememberVectorPainter(Icons.Filled.PlayArrow), onClick = tryDemo)
                else FluxButton("No provider yet? Try the demo channels", icon = rememberVectorPainter(Icons.Filled.PlayArrow), onClick = tryDemo)
            }
            // What became of a playlist still being added (the demo, or one a phone sent before Done).
            AddStatusCard(state, vm)
        }
        if (settings.playlists.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BasicText(
                    "Saved playlists",
                    style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                )
                Column(Modifier.formWidth(0.7f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    settings.playlists.forEach { playlist ->
                        val inUse = playlist.id == settings.activePlaylistId
                        SavedPlaylistRow(
                            playlist = playlist,
                            inUse = inUse,
                            channels = state.channels.size.takeIf { inUse },
                            nowMs = now,
                            updated = if (inUse && state.lastUpdatedMs > 0) {
                                updatedText(
                                    state.lastUpdatedMs,
                                    System.currentTimeMillis(),
                                    state.refreshProblem?.takeIf { it.playlistId == playlist.id }
                                )
                            } else {
                                null
                            },
                            refreshing = inUse && state.isRefreshing,
                            onOpen = { onOpen(playlist.id) },
                            onRefresh = if (inUse) vm::refreshNow else null,
                            onUse = if (inUse) null else {
                                { switchingId = playlist.id; vm.usePlaylist(playlist.id) }
                            },
                            switching = state.isRefreshing && switchingId == playlist.id
                        )
                    }
                }
            }
            SwitchedCard(state, vm)
            // Off unless chosen: the Viewer then sees the names given here, so they should say what
            // each one is ("Sports", "Family").
            if (settings.playlists.size >= 2) {
                FluxToggleRow(
                    "Let viewers switch playlists",
                    settings.viewerSwitching,
                    Modifier.formWidth(0.7f)
                ) { vm.setViewerSwitching(it) }
                BasicText(
                    if (settings.viewerSwitching) {
                        if (touch) "The channel list starts with Playlists: a tap shows these playlists by their names, to choose from."
                        else "The channel list has Playlists at its left, under Settings: it shows these playlists by their names, to choose from."
                    } else {
                        "Off: playlists are chosen here only. On: the channel list offers them too, by these names."
                    },
                    modifier = Modifier.formWidth(0.8f),
                    style = TextStyle(color = FluxMuted, fontSize = 16.sp)
                )
            }
            BasicText(
                if (touch) "Use this playlist puts it on TV. Tap a playlist to rename it, change it or delete it. TV shows one playlist at a time."
                else "Use this playlist puts it on TV. Choose a playlist to refresh it, rename it, change it or delete it. TV shows one playlist at a time.",
                style = TextStyle(color = FluxMuted, fontSize = 16.sp)
            )
        }
        PlaylistMessages(state)
    }
}

// ---- the ways to add a playlist ----

/**
 * A link and a login, side by side, each with an example of what the provider sends. When the
 * phone's text is too large for two (Settings → Display → Font size), they go one above the other,
 * as rows the whole width of the screen.
 */
@Composable
private fun TouchAddTiles(onLink: () -> Unit, onLogin: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    val link = painterResource(R.drawable.ic_link)
    val key = painterResource(R.drawable.ic_key)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // A tile needs about 140 dp at the normal text size, and more as the text grows.
        val stacked = (maxWidth - 12.dp) / 2 / fontScale < 140.dp
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WideAddTile(link, "A link", "M3U", LINK_GIVES, accent = false, sample = "http://…/list.m3u", onClick = onLink)
                WideAddTile(key, "A login", "XTREAM", LOGIN_GIVES, accent = true, sample = "server · user · pass", onClick = onLogin)
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AddTile(
                    link, "A link", "M3U", LINK_GIVES, painterResource(R.drawable.ic_live_tv), accent = false,
                    sample = "http://…/list.m3u", modifier = Modifier.weight(1f).fillMaxHeight(), onClick = onLink
                )
                AddTile(
                    key, "A login", "XTREAM", LOGIN_GIVES, painterResource(R.drawable.ic_movies), accent = true,
                    sample = "server:8080\nuser: ••••\npass: ••••", modifier = Modifier.weight(1f).fillMaxHeight(), onClick = onLogin
                )
            }
        }
    }
}

private const val LINK_GIVES = "Live TV"
private const val LOGIN_GIVES = "Live TV, films and series"

/**
 * One way to add a playlist, as a tile half the width of a phone. Its word ("M3U") is in the corner
 * beside its icon rather than beside its title, which it would push onto a line of its own in a
 * narrow tile; the tiles' equal height is measured before that line exists.
 */
@Composable
private fun AddTile(
    icon: Painter,
    title: String,
    tag: String,
    gives: String,
    givesIcon: Painter,
    accent: Boolean,
    sample: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(FluxSurfaceVariant)
            .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            IconTile(icon, size = 56.dp, iconSize = 34.dp)
            Spacer(Modifier.weight(1f))
            Tag(tag)
        }
        BasicText(title, style = TextStyle(color = FluxOnSurface, fontSize = 21.sp, fontWeight = FontWeight.Bold))
        Row {
            Image(
                givesIcon,
                contentDescription = null,
                modifier = Modifier.padding(top = 1.dp).size(16.dp),
                colorFilter = ColorFilter.tint(if (accent) FluxAccent else FluxMuted)
            )
            Spacer(Modifier.width(6.dp))
            BasicText(gives, style = givesStyle(accent, 14.sp))
        }
        Spacer(Modifier.weight(1f))
        SampleBox(sample, Modifier.fillMaxWidth())
    }
}

/** One way to add a playlist, as a row the width of the screen, for a phone with large text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WideAddTile(icon: Painter, title: String, tag: String, gives: String, accent: Boolean, sample: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(FluxSurfaceVariant)
            .padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(icon, size = 56.dp, iconSize = 32.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(title, style = TextStyle(color = FluxOnSurface, fontSize = 21.sp, fontWeight = FontWeight.Bold))
                Tag(tag, Modifier.align(Alignment.CenterVertically))
            }
            BasicText(gives, style = givesStyle(accent, 15.sp))
            // The text is large here: the example wraps rather than losing its end.
            SampleBox(sample, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.width(8.dp))
        Chevron(FluxMuted)
    }
}

/** What a way of adding brings, in the accent for the one that brings the most. */
private fun givesStyle(accent: Boolean, size: TextUnit) = TextStyle(
    color = if (accent) FluxAccent else FluxMuted,
    fontSize = size,
    fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Normal
)

/** The phone, a link typed with the remote, and a login, as three tiles across the TV. */
@Composable
private fun TvAddTiles(first: FocusRequester, onPhone: () -> Unit, onLink: () -> Unit, onLogin: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val tile = Modifier.weight(1f).fillMaxHeight()
        TvAddTile(
            painterResource(R.drawable.ic_qr_code), "Use your phone", "EASIEST",
            "A link or a login: scan the code, then paste or type it on the phone", accent = false, sample = null,
            modifier = tile, focusRequester = first, onClick = onPhone
        )
        TvAddTile(
            painterResource(R.drawable.ic_link), "A link", "M3U", "Live TV · type it with the remote", accent = false,
            sample = "http://…/list.m3u", modifier = tile, onClick = onLink
        )
        TvAddTile(
            painterResource(R.drawable.ic_key), "A login", "XTREAM", LOGIN_GIVES, accent = true,
            sample = "server · user · pass", modifier = tile, onClick = onLogin
        )
    }
}

/**
 * One way to add a playlist on a TV: filled with the accent, and outlined, while it has the focus. Its
 * word is in the corner beside its icon, as on a phone, so a larger text size cannot push it under
 * the title.
 */
@Composable
private fun TvAddTile(
    icon: Painter,
    title: String,
    tag: String,
    text: String,
    accent: Boolean,
    sample: String?,
    modifier: Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (focused) FluxAccent else FluxSurfaceVariant)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            IconTile(icon, size = 48.dp, iconSize = 28.dp, onAccent = focused)
            Spacer(Modifier.weight(1f))
            Tag(tag, onAccent = focused, size = 13.sp)
        }
        BasicText(
            title,
            style = TextStyle(color = if (focused) FluxOnAccent else FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(
            text,
            style = if (focused) TextStyle(color = FluxOnAccent, fontSize = 17.sp, fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Normal)
            else givesStyle(accent, 17.sp)
        )
        if (sample != null) {
            Spacer(Modifier.weight(1f))
            SampleBox(sample, Modifier.fillMaxWidth(), singleLine = true, size = 14.sp, onAccent = focused)
        }
    }
}

/** Someone with both a link and a login does better with the login, which the link alone does not say. */
@Composable
private fun BothHint() {
    Row {
        Image(
            rememberVectorPainter(Icons.Filled.Info),
            contentDescription = null,
            modifier = Modifier.padding(top = 1.dp).size(18.dp),
            colorFilter = ColorFilter.tint(FluxMuted)
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            buildAnnotatedString {
                append("Got both? Choose ")
                withStyle(SpanStyle(color = FluxOnSurface, fontWeight = FontWeight.SemiBold)) { append("A login") }
                append(": it also brings films and series.")
            },
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
    }
}

/** On a phone: another phone sends the link or the login, by this one's QR code. */
@Composable
private fun PhoneRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .background(FluxSurface)
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(painterResource(R.drawable.ic_qr_code), size = 40.dp, iconSize = 22.dp)
        Spacer(Modifier.width(12.dp))
        BasicText(
            "Send it from another phone",
            modifier = Modifier.weight(1f),
            style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        )
        Chevron(FluxMuted)
    }
}

// ---- the saved playlists ----

/**
 * One saved playlist: its name, what it is, and for a login how its subscription stands, from what the
 * provider last said (a warning, in the warning colour and in words, when it ends within a week or has
 * stopped). The one in use is outlined and says so; on a phone it also says when it was last loaded,
 * with Refresh beside it. On a TV that line joins the others, and Refresh is on the playlist's screen.
 */
@Composable
private fun SavedPlaylistRow(
    playlist: SavedPlaylist,
    inUse: Boolean,
    channels: Int?,
    nowMs: Long,
    updated: String?,
    refreshing: Boolean,
    onOpen: () -> Unit,
    onRefresh: (() -> Unit)?,
    onUse: (() -> Unit)? = null,
    switching: Boolean = false
) {
    val touch = LocalTouchUi.current
    var focused by remember { mutableStateOf(false) }
    val kind = playlistKind(playlist)
    val account = playlist.account?.takeIf { kind == PlaylistKind.LOGIN }?.let { accountLine(it, nowMs) }
    val shape = RoundedCornerShape(14.dp)
    val text = if (focused) FluxOnAccent else FluxOnSurface
    val muted = if (focused) FluxOnAccent else FluxMuted
    val kindIcon = when (kind) {
        PlaylistKind.LOGIN -> painterResource(R.drawable.ic_key)
        PlaylistKind.LINK -> painterResource(R.drawable.ic_link)
        PlaylistKind.FILE -> painterResource(R.drawable.ic_folder)
    }
    var about = kindText(kind, channels)
    if (!touch && updated != null) about += " · " + updated.replaceFirstChar { it.lowercase() }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FluxSurface)
            .border(2.dp, if (inUse) FluxAccent.copy(alpha = 0.6f) else Color.Transparent, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .clip(shape)
                .clickable(role = Role.Button, onClick = onOpen)
                .background(if (focused) FluxAccent else Color.Transparent)
                .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
                .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(
                kindIcon,
                size = 42.dp,
                iconSize = 22.dp,
                onAccent = focused,
                tint = FluxOnSurface,
                background = FluxSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        playlist.name,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = text,
                            fontSize = 20.sp,
                            fontWeight = if (inUse) FontWeight.Bold else FontWeight.Medium
                        )
                    )
                    if (inUse) {
                        Spacer(Modifier.width(8.dp))
                        InUseTag(onAccent = focused)
                    }
                }
                BasicText(about, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(color = muted, fontSize = 14.sp))
                if (account != null) StatusLine(account, onAccent = focused)
            }
            Spacer(Modifier.width(8.dp))
            Chevron(muted)
        }
        if (touch && onRefresh != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 66.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    if (refreshing) "Updating the channels…" else updated ?: "Not loaded yet",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = if (refreshing) FluxAccent else FluxMuted, fontSize = 14.sp)
                )
                SmallTextButton(
                    "Refresh",
                    rememberVectorPainter(Icons.Filled.Refresh),
                    enabled = !refreshing,
                    onClick = onRefresh
                )
            }
        }
        // Not in use: put in use from the list itself, without opening it first. With a remote, ▼
        // from the playlist reaches it.
        if (!inUse && onUse != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 66.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    if (switching) "Loading the channels…" else "Not in use",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = if (switching) FluxAccent else FluxMuted, fontSize = 14.sp)
                )
                UseButton(busy = switching, onClick = onUse)
            }
        }
    }
}

/**
 * "Use this playlist" under a saved playlist. Filled when it has the focus, as any button with a
 * remote; it stays focusable while the playlist loads, so the focus does not jump away.
 */
@Composable
private fun UseButton(busy: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val color = when {
        focused -> FluxOnAccent
        busy -> FluxMuted
        else -> FluxAccent
    }
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button) { if (!busy) onClick() }
            .background(if (focused) FluxAccent else Color.Transparent)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            rememberVectorPainter(Icons.Filled.PlayArrow),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(color)
        )
        Spacer(Modifier.width(6.dp))
        BasicText("Use this playlist", style = TextStyle(color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
    }
}

/** How a login's subscription stands, with an icon, so that it is not told by its colour alone. */
@Composable
private fun StatusLine(line: AccountLine, onAccent: Boolean) {
    val color = when {
        onAccent -> FluxOnAccent
        line.warning -> FluxWarning
        else -> FluxMuted
    }
    // The icon stays beside the first line when the text wraps.
    Row {
        Image(
            rememberVectorPainter(if (line.warning) Icons.Filled.Warning else Icons.Filled.CheckCircle),
            contentDescription = null,
            modifier = Modifier.padding(top = 2.dp).size(15.dp),
            colorFilter = ColorFilter.tint(color)
        )
        Spacer(Modifier.width(5.dp))
        BasicText(
            line.text,
            style = TextStyle(
                color = color,
                fontSize = 14.sp,
                fontWeight = if (line.warning) FontWeight.SemiBold else FontWeight.Normal
            )
        )
    }
}

/** "✓ IN USE", beside the name of the playlist TV shows. */
@Composable
private fun InUseTag(onAccent: Boolean) {
    val color = if (onAccent) FluxOnAccent else FluxAccent
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (onAccent) FluxOnAccent.copy(alpha = 0.14f) else AccentFaint)
            .padding(start = 6.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            rememberVectorPainter(Icons.Filled.Check),
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            colorFilter = ColorFilter.tint(color)
        )
        Spacer(Modifier.width(4.dp))
        BasicText(
            "IN USE",
            maxLines = 1,
            softWrap = false,
            style = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        )
    }
}

// ---- adding: the title of a form, pasting, and how it went ----

/** The title of a way of adding, with its icon and the word providers use for it ("M3U"). */
@Composable
internal fun FormTitle(icon: Painter, title: String, tag: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, size = 52.dp, iconSize = 30.dp)
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionTitle(title)
            Tag(tag)
        }
    }
}

/**
 * The box to paste a provider's whole message into the sign-in, on a phone: one tap, and the server,
 * user name and password are found in it and filled in (see [com.fluxtv.app.data.xtream.ProviderMessage]).
 */
@Composable
internal fun PasteBox(onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 86.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(FluxAccent.copy(alpha = 0.06f))
            .drawBehind {
                val stroke = 2.dp.toPx()
                drawRoundRect(
                    color = FluxAccent.copy(alpha = 0.7f),
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx())))
                )
            }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(painterResource(R.drawable.ic_paste), size = 48.dp, iconSize = 26.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                "Paste what your provider sent",
                style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            )
            BasicText(
                "Copy their whole message, then tap here. The boxes below fill in by themselves.",
                style = TextStyle(color = FluxMuted, fontSize = 14.sp)
            )
        }
    }
}

/** "or type them", between the paste box and the fields. */
@Composable
internal fun OrTypeThem() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(Color.White.copy(alpha = 0.14f)))
        BasicText("or type them", Modifier.padding(horizontal = 12.dp), style = TextStyle(color = FluxMuted, fontSize = 14.sp))
        Box(Modifier.weight(1f).height(1.dp).background(Color.White.copy(alpha = 0.14f)))
    }
}

/**
 * What a paste filled in ([text]), above the fields, with Undo, which puts back what they held. [all]:
 * all three were found; else the text says what is left to type.
 */
@Composable
internal fun PastedBanner(text: String, all: Boolean, onUndo: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FluxAccent.copy(alpha = 0.10f))
            .border(BorderStroke(2.dp, FluxAccent.copy(alpha = 0.6f)), shape)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            rememberVectorPainter(if (all) Icons.Filled.CheckCircle else Icons.Filled.Info),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(FluxAccent)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(text, style = TextStyle(color = FluxOnSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            if (all) BasicText("Check them, then sign in.", style = TextStyle(color = FluxMuted, fontSize = 14.sp))
        }
        SmallTextButton("Undo", icon = null, onClick = onUndo)
    }
}

/** Why a paste filled nothing in, in the warning colour, with its icon. */
@Composable
internal fun PasteProblem(text: String) {
    Row {
        Image(
            rememberVectorPainter(Icons.Filled.Warning),
            contentDescription = null,
            modifier = Modifier.padding(top = 1.dp).size(18.dp),
            colorFilter = ColorFilter.tint(FluxWarning)
        )
        Spacer(Modifier.width(8.dp))
        BasicText(text, style = TextStyle(color = FluxWarning, fontSize = 15.sp))
    }
}

/** A field's Paste button, inside it on the right. */
@Composable
internal fun PasteButton(onClick: () -> Unit) {
    SmallTextButton("Paste", painterResource(R.drawable.ic_paste), onClick = onClick)
}

/** The eye inside the password field on a phone, which shows the password or hides it again. */
@Composable
internal fun EyeButton(shown: Boolean, onToggle: (Boolean) -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button) { onToggle(!shown) },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painterResource(if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
            contentDescription = if (shown) "Hide the password" else "Show the password",
            modifier = Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(FluxAccent)
        )
    }
}

/** A line under a link field: a login's link brings films and series too, which a plain link does not. */
@Composable
internal fun LinkKindHint(isLogin: Boolean) {
    if (isLogin) {
        Row {
            Image(
                painterResource(R.drawable.ic_key),
                contentDescription = null,
                modifier = Modifier.padding(top = 1.dp).size(18.dp),
                colorFilter = ColorFilter.tint(FluxAccent)
            )
            Spacer(Modifier.width(8.dp))
            BasicText(
                "This link is a provider login: films and series come with it.",
                style = TextStyle(color = FluxAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            )
        }
    } else {
        BasicText(
            "A provider login's link (…/get.php?username=…) works too, and also brings films and series.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
    }
}

/**
 * How adding a playlist went. A new playlist is not put in use by itself while another one is (only
 * the first is): "Use this playlist" is the administrator's explicit choice to replace it. [checking]:
 * what is said while it is checked. [onNotNow]: leaves the new playlist saved and not in use, and goes
 * back (null where the screen has its own way back, as the phone's QR code has Done).
 */
@Composable
internal fun AddStatusCard(
    state: UiState,
    vm: AppViewModel,
    checking: String = "Checking the playlist…",
    onNotNow: (() -> Unit)? = null
) {
    when (val status = state.addStatus) {
        null -> Unit
        // Shown at once: the press that started it must be seen to have done something.
        AddStatus.Checking -> LoadProgressLine(state.loadProgress, fallback = checking, appearAfterMs = 0)
        is AddStatus.Added -> AddedCard(state, vm, status, onNotNow)
        is AddStatus.AlreadySaved -> NoticeCard(
            Icons.Filled.Info,
            "Already saved",
            "This playlist is saved already, as “${status.name}”.",
            warning = false
        )
        is AddStatus.Failed -> NoticeCard(Icons.Filled.Warning, "Not added", "${status.message} Nothing was changed.", warning = true)
    }
}

/**
 * Added: what the new playlist brings (its channels, and for a login films and series), and what to do
 * next. With a remote, the focus goes to that, so OK does it. The first playlist is in use at once,
 * and so is one put in use from here with Use this playlist: TV then starts by itself after a moment
 * ([rememberAutoStart]).
 */
@Composable
private fun AddedCard(state: UiState, vm: AppViewModel, status: AddStatus.Added, onNotNow: (() -> Unit)?) {
    val touch = LocalTouchUi.current
    val inUse = status.playlistId == state.settings.activePlaylistId
    val saved = state.settings.playlists.firstOrNull { it.id == status.playlistId }
    val login = saved != null && playlistKind(saved) == PlaylistKind.LOGIN
    val next = remember { FocusRequester() }
    LaunchedEffect(status.playlistId) { if (!touch) runCatching { next.requestFocus() } }
    // Read each time: the settings that put it in use can arrive just after the status does.
    val switchedHere = state.switched?.playlistId == status.playlistId
    val auto = rememberAutoStart(
        key = status.playlistId to switchedHere,
        eligible = inUse && status.count > 0 && (status.inUse || switchedHere),
        onStart = vm::exitAdmin
    )
    ResultCard(
        title = "Added “${status.name}”",
        subtitle = when {
            auto.active -> "Your channels are ready."
            inUse -> "In use: TV shows it when you leave Settings."
            else -> "Saved. It is not in use yet."
        },
        count = status.count,
        login = login
    ) {
        if (auto.active) StartingSoon(remainingMs = auto.remainingMs, remote = !touch)
        ButtonRow {
            // One button whose job follows the playlist, so the focus stays on it once it is in use.
            WatchButton(
                text = when {
                    auto.active -> "Watch now"
                    inUse -> "Watch TV"
                    else -> "Use this playlist"
                },
                focusRequester = next,
                onLeave = auto.stay
            ) {
                if (inUse) vm.exitAdmin() else vm.usePlaylist(status.playlistId)
            }
            if (inUse) LibraryButtons(state, vm, login)
            if (auto.active && touch) FluxButton("Stay in Settings") { auto.stay() }
            if (!inUse && onNotNow != null) FluxButton("Not now") { onNotNow() }
        }
        if (!inUse) {
            state.settings.activePlaylist?.let {
                BasicText(
                    "TV keeps showing “${it.name}” until you choose Use this playlist.",
                    style = TextStyle(color = FluxMuted, fontSize = 15.sp)
                )
            }
        }
        PlaylistMessages(state)
    }
}

/**
 * Use this playlist has loaded a saved playlist and put it in use: what it brings, and TV in a moment,
 * as after adding the first playlist, rather than a line saying so and three presses of Back. Not where
 * the card of the playlist just added says it already.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SwitchedCard(state: UiState, vm: AppViewModel) {
    val switched = state.switched ?: return
    if (switched.playlistId != state.settings.activePlaylistId) return
    if ((state.addStatus as? AddStatus.Added)?.playlistId == switched.playlistId) return
    val touch = LocalTouchUi.current
    val saved = state.settings.playlists.firstOrNull { it.id == switched.playlistId }
    val login = saved != null && playlistKind(saved) == PlaylistKind.LOGIN
    val watch = remember { FocusRequester() }
    val sight = remember { BringIntoViewRequester() }
    LaunchedEffect(switched) {
        // With a remote, the focus scrolls it into sight; on a phone it is brought there.
        if (!touch) runCatching { watch.requestFocus() } else runCatching { sight.bringIntoView() }
    }
    val auto = rememberAutoStart(key = switched, eligible = switched.count > 0, onStart = vm::exitAdmin)
    ResultCard(
        title = "Now using “${switched.name}”",
        subtitle = if (auto.active) "Your channels are ready." else "TV shows it when you leave Settings.",
        count = switched.count,
        login = login,
        modifier = Modifier.bringIntoViewRequester(sight)
    ) {
        if (auto.active) StartingSoon(remainingMs = auto.remainingMs, remote = !touch)
        ButtonRow {
            WatchButton(if (auto.active) "Watch now" else "Watch TV", focusRequester = watch, onLeave = auto.stay) {
                vm.exitAdmin()
            }
            LibraryButtons(state, vm, login)
            if (auto.active && touch) FluxButton("Stay in Settings") { auto.stay() }
        }
    }
}

/** The card a playlist's result is said in: a tick, a title and a line, then what it brings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(
    title: String,
    subtitle: String,
    count: Int,
    login: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .formWidth(0.7f)
            .clip(shape)
            .background(FluxSurface)
            .border(2.dp, FluxAccent.copy(alpha = 0.5f), shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(AccentFaint), contentAlignment = Alignment.Center) {
                Image(
                    rememberVectorPainter(Icons.Filled.CheckCircle),
                    contentDescription = null,
                    modifier = Modifier.size(34.dp),
                    colorFilter = ColorFilter.tint(FluxAccent)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(title, style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold))
                BasicText(subtitle, style = TextStyle(color = FluxMuted, fontSize = 16.sp))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WhatChip(painterResource(R.drawable.ic_live_tv), if (count == 1) "1 channel" else "$count channels")
            if (login) {
                WhatChip(painterResource(R.drawable.ic_movies), "Films")
                WhatChip(painterResource(R.drawable.ic_series), "Series")
            }
        }
        content()
    }
}

/**
 * The card's main button. With a remote, moving off it is taking over, so [onLeave] stops TV from
 * starting by itself.
 */
@Composable
private fun WatchButton(text: String, focusRequester: FocusRequester, onLeave: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    FluxButton(
        text,
        modifier = Modifier.onFocusChanged {
            if (focused && !it.isFocused) onLeave()
            focused = it.isFocused
        },
        focusRequester = focusRequester,
        icon = rememberVectorPainter(Icons.Filled.PlayArrow),
        primary = true,
        onClick = onClick
    )
}

/** A login brings films and series too: straight to them, from the card. */
@Composable
private fun LibraryButtons(state: UiState, vm: AppViewModel, login: Boolean) {
    if (!login || !state.libraryAvailable) return
    FluxButton("Films", icon = painterResource(R.drawable.ic_movies)) { vm.openLibrary(LibraryKind.MOVIES) }
    FluxButton("Series", icon = painterResource(R.drawable.ic_series)) { vm.openLibrary(LibraryKind.SERIES) }
}

/** Whether TV is about to start by itself, how long is left, and how to stay in Settings instead. */
internal class AutoStart(val active: Boolean, val remainingMs: Long, val stay: () -> Unit)

/**
 * Counts [AUTO_START_MS] while [eligible], then [onStart]s TV, unless [AutoStart.stay] was called
 * (Stay in Settings, or moving off Watch now). Starts again from nothing for a new [key]. Back leaves
 * the screen, which ends the count with it.
 */
@Composable
internal fun rememberAutoStart(key: Any, eligible: Boolean, onStart: () -> Unit): AutoStart {
    var stayed by remember(key) { mutableStateOf(false) }
    var waitedMs by remember(key) { mutableLongStateOf(0L) }
    val active = eligible && !stayed
    val start by rememberUpdatedState(onStart)
    LaunchedEffect(key, active) {
        if (!active) return@LaunchedEffect
        while (waitedMs < AUTO_START_MS) {
            delay(AUTO_START_TICK_MS)
            waitedMs += AUTO_START_TICK_MS
        }
        start()
    }
    return AutoStart(active, AUTO_START_MS - waitedMs, stay = { stayed = true })
}

/** One thing a new playlist brings ("28 channels", "Films"). */
@Composable
private fun WhatChip(icon: Painter, text: String) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(FluxSurfaceVariant)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(icon, contentDescription = null, modifier = Modifier.size(18.dp), colorFilter = ColorFilter.tint(FluxAccent))
        Spacer(Modifier.width(6.dp))
        BasicText(text, style = TextStyle(color = FluxOnSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
    }
}

/**
 * "TV starts in 3 s", over a bar that fills as the moment comes, so it is plain that nothing more is
 * needed and how long is left to stay in Settings instead. With a [remote], how to stay is said, as
 * there is no button for it.
 */
@Composable
internal fun StartingSoon(remainingMs: Long, remote: Boolean) {
    val seconds = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L).toInt()
    val fraction = (1f - remainingMs.toFloat() / AUTO_START_MS).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            if (seconds <= 0) "Starting TV…" else "TV starts in $seconds s",
            style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(FluxSurfaceVariant)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(FluxAccent)
            )
        }
        if (remote) BasicText("To stay in Settings, press Back.", style = TextStyle(color = FluxMuted, fontSize = 15.sp))
    }
}

/**
 * How long the first playlist's card waits before TV starts by itself, and how often it counts. Long
 * enough to read what was added, and for a phone that sent it to see "Done" (its page asks every 2 s)
 * before leaving Settings ends the phone setup.
 */
private const val AUTO_START_MS = 5_000L
private const val AUTO_START_TICK_MS = 100L

/** Not added, or saved already: a title in words beside its icon, and what happened. */
@Composable
private fun NoticeCard(icon: ImageVector, title: String, text: String, warning: Boolean) {
    val color = if (warning) FluxWarning else FluxAccent
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .formWidth(0.7f)
            .clip(shape)
            .background(FluxSurface)
            .border(2.dp, color.copy(alpha = 0.7f), shape)
            .padding(18.dp)
    ) {
        Image(rememberVectorPainter(icon), contentDescription = null, modifier = Modifier.size(28.dp), colorFilter = ColorFilter.tint(color))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                title,
                style = TextStyle(color = if (warning) FluxWarning else FluxOnSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(text, style = TextStyle(color = FluxOnSurface, fontSize = 18.sp))
        }
    }
}

// ---- small pieces ----

/** An icon on a rounded square of its colour, faint: what a tile, a row or a form is about. */
@Composable
private fun IconTile(
    icon: Painter,
    size: Dp,
    iconSize: Dp,
    onAccent: Boolean = false,
    tint: Color = FluxAccent,
    background: Color = AccentFaint
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(if (onAccent) FluxOnAccent.copy(alpha = 0.14f) else background),
        contentAlignment = Alignment.Center
    ) {
        Image(
            icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            colorFilter = ColorFilter.tint(if (onAccent) FluxOnAccent else tint)
        )
    }
}

/** A word providers use, in small capitals: "M3U", "XTREAM". */
@Composable
private fun Tag(text: String, modifier: Modifier = Modifier, onAccent: Boolean = false, size: TextUnit = 12.sp) {
    BasicText(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (onAccent) FluxOnAccent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.1f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        maxLines = 1,
        softWrap = false,
        style = TextStyle(
            color = if (onAccent) FluxOnAccent else TagText,
            fontSize = size,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        )
    )
}

/** An example of what a provider sends, as it looks in their message. */
@Composable
private fun SampleBox(
    text: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    size: TextUnit = 12.sp,
    onAccent: Boolean = false
) {
    BasicText(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (onAccent) FluxOnAccent.copy(alpha = 0.12f) else SampleBackground)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = if (onAccent) FluxOnAccent else FluxMuted, fontSize = size, fontFamily = FontFamily.Monospace)
    )
}

/** The arrow at the end of a row that opens something. */
@Composable
private fun Chevron(tint: Color) {
    Image(
        rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight),
        contentDescription = null,
        modifier = Modifier.size(26.dp),
        colorFilter = ColorFilter.tint(tint)
    )
}

/** A small button in the accent's colour, with no fill: Refresh, Undo, Paste. */
@Composable
private fun SmallTextButton(text: String, icon: Painter?, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) FluxAccent else FluxMuted
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(20.dp), colorFilter = ColorFilter.tint(color))
            Spacer(Modifier.width(6.dp))
        }
        BasicText(text, style = TextStyle(color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
    }
}
