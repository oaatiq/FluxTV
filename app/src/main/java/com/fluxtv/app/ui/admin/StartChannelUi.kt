package com.fluxtv.app.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.AppName
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.repository.MAX_CHANNEL_DIGITS
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.StartChannelState
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.channelAtNumber
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.ChannelRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.FluxChip
import com.fluxtv.app.ui.components.SectionTitle
import com.fluxtv.app.ui.components.formWidth
import com.fluxtv.app.ui.easymode.ChannelSearchIndex
import com.fluxtv.app.ui.easymode.NameShower
import com.fluxtv.app.ui.easymode.SearchField
import com.fluxtv.app.ui.easymode.rememberChannelSearch
import com.fluxtv.app.ui.easymode.rememberNameShower
import com.fluxtv.app.ui.firstChoiceOf
import com.fluxtv.app.ui.startChannelState
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.delay

/*
 * Preferences → When MotionTV opens (BuildConfig.CHOSEN_START_CHANNEL), on the TV and on a phone: Last
 * channel, as always, or A chosen channel, and the list of channels to choose it from. See
 * StartChannel.kt for what opening is and which channel it gives.
 */

/** The key of When MotionTV opens in Preferences on a TV, where the focus comes back from its channels. */
internal const val OPENS_ON_KEY = "opensOn"

/** [channel] as the channel list shows it: "2  Big Buck Bunny". */
internal fun channelLabel(channel: Channel, tidyNames: Boolean): String =
    "${channel.number}  ${NameShower(null, tidyNames).show(channel.name).text}"

/**
 * The channel When MotionTV opens gives now, for Settings to name: the one chosen, while the channels
 * TV shows have it; null for the last channel (also while the one chosen cannot be opened on).
 */
internal fun openingChannel(state: UiState): Channel? {
    val settings = state.settings
    if (!BuildConfig.CHOSEN_START_CHANNEL || !settings.openOnChosenChannel) return null
    val id = settings.startChannelStableId ?: return null
    return state.lineup.firstOrNull { it.stableId == id }
}

/** When MotionTV opens in a few words, for the Settings menu: "Last channel", or the channel chosen. */
internal fun opensOnSummary(state: UiState): String {
    val settings = state.settings
    if (!settings.openOnChosenChannel) return "Last channel"
    val chosen = settings.startChannelStableId?.let { id -> state.channels.firstOrNull { it.stableId == id } }
    return chosen?.let { channelLabel(it, settings.tidyNames) } ?: "A chosen channel"
}

/**
 * Where When MotionTV opens stands for the playlist in use. [chosen]: the channel chosen for it, as
 * the playlist has it now (null for none, or one gone from it), shown as [chosenName]. [lineup]: the
 * channels TV shows, which a channel is chosen from.
 */
@Immutable
internal class StartChannelInfo(
    val openOnChosen: Boolean,
    val chosen: Channel?,
    val chosenName: String?,
    val state: StartChannelState,
    val lineup: List<Channel>
) {
    /** The chosen channel as the channel list shows it: "2  Big Buck Bunny". */
    val chosenLabel: String? = chosen?.let { "${it.number}  ${chosenName ?: it.name}" }
}

@Composable
internal fun rememberStartChannelInfo(state: UiState): StartChannelInfo {
    val settings = state.settings
    val lineup = remember(state.channels, state.favorites, state.favoritesOnly) { state.lineup }
    val chosenId = settings.startChannelStableId
    return remember(settings.openOnChosenChannel, chosenId, state.channels, lineup, settings.tidyNames) {
        val chosen = chosenId?.let { id -> state.channels.firstOrNull { it.stableId == id } }
        StartChannelInfo(
            openOnChosen = settings.openOnChosenChannel,
            chosen = chosen,
            chosenName = chosen?.let { NameShower(null, settings.tidyNames).show(it.name).text },
            state = startChannelState(settings.openOnChosenChannel, chosenId, state.channels, lineup),
            lineup = lineup
        )
    }
}

/**
 * What stands in the way of opening on the chosen channel, said in full, for under the setting; null
 * while nothing does. [touch]: said for a phone, where the list is opened with Change.
 */
internal fun startChannelWarning(info: StartChannelInfo, touch: Boolean): String? = when (info.state) {
    StartChannelState.NONE_CHOSEN ->
        "No channel is chosen for this playlist yet, so $AppName opens on the last channel. " +
            if (touch) "Tap Choose to choose one." else "Press OK to choose one."
    StartChannelState.NOT_SHOWN ->
        "${info.chosenLabel} is not among the favorites $AppName shows, so it opens on the last channel. " +
            "Choose another, or make it a favorite in Channels & favorites."
    StartChannelState.GONE ->
        "The channel chosen is no longer in the playlist, so $AppName opens on the last channel. Choose another."
    StartChannelState.CHOSEN, StartChannelState.LAST_CHANNEL -> null
}

/** The same, in a few words, for under the setting's name in the TV's list. */
private fun shortWarning(state: StartChannelState): String? = when (state) {
    StartChannelState.NONE_CHOSEN -> "None chosen yet"
    StartChannelState.NOT_SHOWN -> "Not a favorite"
    StartChannelState.GONE -> "Not in the playlist"
    StartChannelState.CHOSEN, StartChannelState.LAST_CHANNEL -> null
}

/**
 * When MotionTV opens in Preferences on a TV: ◀ ▶ between Last channel and A chosen channel, which
 * starts with the channel on now; OK opens the list of channels to choose another ([onChoose]). The
 * line shows the channel chosen, so that it can be read without opening anything.
 */
internal fun tvOpensOnItem(info: StartChannelInfo, vm: AppViewModel, onChoose: () -> Unit): TvSettingItem {
    val warning = startChannelWarning(info, touch = false)
    return TvSettingItem(
        key = OPENS_ON_KEY,
        label = "Opens on",
        title = "When $AppName opens",
        description = "The channel $AppName shows each time it opens: from the TV's home screen, and when " +
            "the TV turns on or wakes.",
        kind = TvSettingKind.Choice(
            options = listOf("Last channel", "A chosen channel"),
            selected = if (info.openOnChosen) 1 else 0,
            notes = listOf(
                "The one watched last",
                info.chosenLabel?.takeIf { info.state == StartChannelState.CHOSEN }?.let { "Always $it" }
                    ?: "The same one every time"
            ),
            shown = listOf("Last channel", info.chosenLabel ?: "A chosen channel")
        ) { vm.setOpenOnChosenChannel(it == 1) },
        note = shortWarning(info.state),
        onOk = onChoose,
        okHint = "choose",
        panel = {
            Spacer(Modifier.height(4.dp))
            TvPanelText(
                if (info.openOnChosen) "OK: choose another channel, from the list of channels."
                else "OK: choose the channel from the list, to open on it every time."
            )
            if (warning != null) {
                Spacer(Modifier.height(12.dp))
                BasicText(warning, style = TextStyle(color = FluxWarning, fontSize = 18.sp, lineHeight = 25.sp))
            }
        }
    )
}

/**
 * When MotionTV opens in Preferences on a phone: Last channel or A chosen channel, and for the second
 * the channel chosen, with Change to choose another from the list ([onChoose]).
 */
@Composable
internal fun TouchOpensOn(info: StartChannelInfo, vm: AppViewModel, onChoose: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText("When $AppName opens", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        ButtonRow(spacing = 12.dp) {
            FluxChip("Last channel", !info.openOnChosen) { vm.setOpenOnChosenChannel(false) }
            FluxChip("A chosen channel", info.openOnChosen) { vm.setOpenOnChosenChannel(true) }
        }
        if (info.openOnChosen) {
            Row(
                Modifier
                    .formWidth(0.7f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FluxSurface)
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    info.chosenLabel ?: "None chosen yet",
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxOnSurface, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                )
                Spacer(Modifier.width(8.dp))
                FluxButton(if (info.chosen == null) "Choose" else "Change", onClick = onChoose)
            }
        }
        BasicText(
            if (info.openOnChosen) "$AppName plays this channel each time you open it."
            else "$AppName opens on the channel watched last.",
            style = TextStyle(color = FluxMuted, fontSize = 15.sp)
        )
        startChannelWarning(info, touch = true)?.let { warning ->
            BasicText(warning, style = TextStyle(color = FluxWarning, fontSize = 15.sp))
        }
    }
}

/**
 * The channels to choose the one MotionTV opens on from: those TV shows, in their order, the one
 * chosen marked ✓ (and the one on now ▶ as everywhere). Choosing one goes back to Preferences
 * ([onDone]), as Back does without choosing.
 */
@Composable
internal fun StartChannelSection(state: UiState, vm: AppViewModel, onDone: () -> Unit) {
    val info = rememberStartChannelInfo(state)
    val choose: (Channel) -> Unit = { channel ->
        vm.chooseStartChannel(channel)
        onDone()
    }
    if (LocalTouchUi.current) TouchStartChannelList(state, info, choose) else TvStartChannelList(state, info, choose)
}

/** The channel the list starts on: the one chosen, else the one A chosen channel would take. */
private fun firstInList(state: UiState, info: StartChannelInfo): String? =
    info.chosen?.stableId?.takeIf { id -> info.lineup.any { it.stableId == id } }
        ?: firstChoiceOf(info.lineup, state.currentChannel?.stableId, state.settings.lastChannelStableId)?.stableId

/**
 * The list on a TV. The focus starts on the channel chosen; ▲ ▼ go through the channels, and a
 * number typed on the remote goes to that channel (or the next one there is), so that a long
 * playlist is not gone through one by one.
 */
@Composable
private fun TvStartChannelList(state: UiState, info: StartChannelInfo, choose: (Channel) -> Unit) {
    val lineup = info.lineup
    val shower = rememberNameShower(null)
    val startId = remember(lineup) { firstInList(state, info) }
    // The channel the focus is sent to: the first, then the one a number typed leads to. [jumps]
    // sends it again when the number leads to the same channel as before.
    var target by remember { mutableStateOf(startId) }
    var jumps by remember { mutableIntStateOf(0) }
    var typed by remember { mutableStateOf("") }
    val listState = remember(lineup) {
        LazyListState(firstVisibleItemIndex = (lineup.indexOfFirst { it.stableId == startId } - 2).coerceAtLeast(0))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(lineup, jumps) {
        val index = lineup.indexOfFirst { it.stableId == target }
        if (index < 0) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.scrollToItem((index - 2).coerceAtLeast(0))
        }
        delay(60)
        runCatching { focus.requestFocus() }
    }
    // The number typed goes after a moment, as on the picture, and the next digit starts another.
    LaunchedEffect(typed) {
        if (typed.isEmpty()) return@LaunchedEffect
        delay(NUMBER_KEPT_MS)
        typed = ""
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Choose the channel $AppName opens on", Modifier.weight(1f))
            if (typed.isNotEmpty()) {
                Spacer(Modifier.width(16.dp))
                BasicText(
                    typed,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(FluxSurface)
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    style = TextStyle(color = FluxAccent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        TvPanelText("Each time $AppName opens, from the TV's home screen or when the TV turns on or wakes, it shows this channel.")
        Spacer(Modifier.height(12.dp))
        if (lineup.isEmpty()) {
            BasicText("No channels yet. Add a playlist first.", style = TextStyle(color = FluxMuted, fontSize = 22.sp))
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .formWidth(0.8f)
                    .weight(1f)
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val digit = DIGIT_KEYS[event.key] ?: return@onPreviewKeyEvent false
                        // One shared number policy with number entry (MTV-018): digits beyond the
                        // widest number the allocator hands out cannot start a longer one, so the
                        // last taken stays shown and keeps leading to its channel.
                        typed = (typed + digit).takeLast(MAX_CHANNEL_DIGITS)
                        channelAtNumber(lineup, typed)?.let {
                            target = it.stableId
                            jumps++
                        }
                        true
                    }
            ) {
                items(lineup, key = { it.stableId }) { channel ->
                    val shown = remember(channel.name, shower) { shower.show(channel.name) }
                    ChannelRow(
                        number = channel.number,
                        name = shown.text,
                        badge = shown.badge,
                        logoUrl = channel.logoUrl,
                        isCurrent = channel.stableId == state.currentChannel?.stableId,
                        isFavorite = channel.stableId in state.favorites,
                        checked = info.openOnChosen && channel.stableId == info.chosen?.stableId,
                        modifier = if (channel.stableId == target) Modifier.focusRequester(focus) else Modifier,
                        onClick = { choose(channel) }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        TvKeyHint(
            if (lineup.isEmpty()) "Back: Preferences"
            else "OK: open on this channel   •   0–9: go to a channel number   •   Back: Preferences"
        )
    }
}

/** The list on a phone: the channels, with Find a channel above them for a long playlist. */
@Composable
private fun TouchStartChannelList(state: UiState, info: StartChannelInfo, choose: (Channel) -> Unit) {
    val lineup = info.lineup
    val shower = rememberNameShower(null)
    var query by remember { mutableStateOf("") }
    val index = remember(lineup) { ChannelSearchIndex(lineup) }
    val found = rememberChannelSearch(index, query)
    val channels = if (query.isBlank()) lineup else found?.channels ?: lineup
    // A search's list starts at its top; the whole list, at the channel chosen. The channel is
    // resolved once, before the look through the lineup: asking for it again for each channel
    // would go through the lineup once for every channel of it.
    val startIndex = remember(lineup) {
        val startId = firstInList(state, info)
        lineup.indexOfFirst { it.stableId == startId }.coerceAtLeast(0)
    }
    val listState = remember(lineup, found?.query, query.isBlank()) {
        LazyListState(firstVisibleItemIndex = if (query.isBlank()) (startIndex - 1).coerceAtLeast(0) else 0)
    }

    Column(Modifier.fillMaxSize()) {
        SectionTitle("Choose the channel")
        Spacer(Modifier.height(6.dp))
        BasicText("$AppName plays it each time you open it.", style = TextStyle(color = FluxMuted, fontSize = 16.sp))
        Spacer(Modifier.height(12.dp))
        if (lineup.isEmpty()) {
            BasicText("No channels yet. Add a playlist first.", style = TextStyle(color = FluxMuted, fontSize = 20.sp))
        } else {
            SearchField(query, onValueChange = { query = it }, onFocusChange = {}, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            if (query.isNotBlank() && found != null && found.channels.isEmpty()) {
                BasicText("No channel matches “${query.trim()}”.", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
            }
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
                items(channels, key = { it.stableId }) { channel ->
                    val shown = remember(channel.name, shower) { shower.show(channel.name) }
                    ChannelRow(
                        number = channel.number,
                        name = shown.text,
                        badge = shown.badge,
                        logoUrl = channel.logoUrl,
                        isCurrent = channel.stableId == state.currentChannel?.stableId,
                        isFavorite = channel.stableId in state.favorites,
                        checked = info.openOnChosen && channel.stableId == info.chosen?.stableId,
                        onClick = { choose(channel) }
                    )
                }
            }
        }
    }
}

/** How long a number typed in the TV's list stays, for the next digit to add to it. */
private const val NUMBER_KEPT_MS = 1_500L

private val DIGIT_KEYS = mapOf(
    Key.Zero to '0', Key.One to '1', Key.Two to '2', Key.Three to '3', Key.Four to '4',
    Key.Five to '5', Key.Six to '6', Key.Seven to '7', Key.Eight to '8', Key.Nine to '9',
    Key.NumPad0 to '0', Key.NumPad1 to '1', Key.NumPad2 to '2', Key.NumPad3 to '3', Key.NumPad4 to '4',
    Key.NumPad5 to '5', Key.NumPad6 to '6', Key.NumPad7 to '7', Key.NumPad8 to '8', Key.NumPad9 to '9'
)
