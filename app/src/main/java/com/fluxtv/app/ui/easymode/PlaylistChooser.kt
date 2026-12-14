package com.fluxtv.app.ui.easymode

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.ui.PlaylistSwitch
import com.fluxtv.app.ui.admin.PlaylistKind
import com.fluxtv.app.ui.admin.playlistKind
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTouchUi

/**
 * The Viewer's choice of playlist, over the picture, on a TV and on a phone: the saved playlists by the
 * names given in Settings, the one on TV marked *Watching now*, each with what it brings in plain
 * words (never a link, a server or "M3U"). Choosing one loads it, said on its row, and TV goes on with
 * it once it has loaded; one that cannot be loaded is said here, and TV stays as it was.
 *
 * With a remote, the focus starts on the playlist on TV: ▲ ▼ and OK, Back closes. On a phone, a tap
 * on a playlist, Close, or a tap beside the panel. Shown only once Settings → Playlists lets the
 * Viewer choose ([com.fluxtv.app.ui.UiState.switchablePlaylists]).
 */
@Composable
fun PlaylistChooser(
    playlists: List<SavedPlaylist>,
    activeId: String?,
    switch: PlaylistSwitch?,
    onPick: (String) -> Unit,
    onClose: () -> Unit
) {
    val touch = LocalTouchUi.current
    val activeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!touch) runCatching { activeFocus.requestFocus() } }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .overscan(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .padding(horizontal = if (touch) 16.dp else 0.dp)
                .clip(shape)
                .background(FluxSurface)
                // A tap on the panel is not a tap beside it.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText("Playlists", style = TextStyle(color = FluxOnSurface, fontSize = 28.sp, fontWeight = FontWeight.Bold))
            BasicText("Choose what to watch.", style = TextStyle(color = FluxMuted, fontSize = 20.sp))
            playlists.forEach { playlist ->
                val active = playlist.id == activeId
                PlaylistChoice(
                    name = playlist.name,
                    brings = if (playlistKind(playlist) == PlaylistKind.LOGIN) "Live TV, films and series" else "Live TV",
                    active = active,
                    loading = (switch as? PlaylistSwitch.Loading)?.playlistId == playlist.id,
                    modifier = if (active) Modifier.focusRequester(activeFocus) else Modifier,
                    onClick = { onPick(playlist.id) }
                )
            }
            (switch as? PlaylistSwitch.Failed)?.let {
                BasicText(it.message, style = TextStyle(color = FluxWarning, fontSize = 20.sp))
            }
            if (touch) {
                FluxButton("Close", onClick = onClose)
            } else {
                BasicText("OK: watch  •  Back: close", style = TextStyle(color = FluxMuted, fontSize = 20.sp))
            }
        }
    }
}

/** One playlist to choose: its name, what it brings, and whether it is on TV or loading. */
@Composable
private fun PlaylistChoice(
    name: String,
    brings: String,
    active: Boolean,
    loading: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val text = if (focused) FluxOnAccent else FluxOnSurface
    val muted = if (focused) FluxOnAccent else FluxMuted
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (focused) FluxAccent else FluxSurfaceVariant)
            .border(
                width = 3.dp,
                color = when {
                    focused -> FluxFocus
                    active -> FluxAccent.copy(alpha = 0.6f)
                    else -> Color.Transparent
                },
                shape = shape
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = text, fontSize = 22.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold)
            )
            BasicText(brings, maxLines = 1, style = TextStyle(color = muted, fontSize = 18.sp))
        }
        val tag = when {
            loading -> "Loading…"
            active -> "Watching now"
            else -> null
        }
        if (tag != null) {
            Spacer(Modifier.width(12.dp))
            BasicText(
                tag,
                maxLines = 1,
                style = TextStyle(
                    color = if (focused) FluxOnAccent else FluxAccent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}
