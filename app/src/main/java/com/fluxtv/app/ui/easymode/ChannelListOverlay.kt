package com.fluxtv.app.ui.easymode

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.R
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.ui.BROWSE_ALL
import com.fluxtv.app.ui.BROWSE_FAVORITES
import com.fluxtv.app.ui.BrowsePane
import com.fluxtv.app.ui.channelsText
import com.fluxtv.app.ui.components.CategoryRow
import com.fluxtv.app.ui.components.ChannelRow
import com.fluxtv.app.ui.components.SectionTitle
import com.fluxtv.app.ui.components.TagBadge
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxPanel
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.LocalTextScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Makes the lists inside [content] jump straight to the focused row instead of Compose's default
 * spring animation. D-pad scrolling is a series of one-row steps, and on the MiTV the animation trails
 * behind the focus and costs extra frames, so the list feels sluggish; moving instantly feels snappy.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InstantScroll(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides InstantBringIntoViewSpec, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
private object InstantBringIntoViewSpec : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = snap()

    // Same distance as the default (bring the row just into view); only the animation is dropped.
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leading = offset
        val trailing = offset + size
        return when {
            leading >= 0 && trailing <= containerSize -> 0f
            leading < 0 && trailing > containerSize -> 0f
            abs(leading) < abs(trailing - containerSize) -> leading
            else -> trailing - containerSize
        }
    }
}

/** One category of the channel list, on the TV and on a phone: its key, its name and its channel count. */
internal class CategoryEntry(val key: String, val name: String, val count: Int)

/** The channels column's key while it lists what the search field found. */
private const val SEARCH_KEY = "\u0000search"

/** How long the D-pad rests on a category before its channels replace the ones on the right. */
private const val PREVIEW_DELAY_MS = 140L

/**
 * Two-pane channel list (§8): categories on the left, the channels of the highlighted category on the
 * right, both visible at once. A left panel keeps the picture visible behind it so opening the list
 * does not interrupt viewing (REQ-CH-003). It opens on the watched channel's category with the focus on
 * that channel. ◀ (or Back) moves to the categories; moving through them previews each category's
 * channels once the focus rests there, and OK or ▶ goes into the channels. Favorites and All channels are
 * the first two categories. The time is at the top right. With larger text (Preferences → Text size)
 * the panel and its columns grow with it, so names keep as much of their length as they can.
 *
 * At the far left, ◀ from the categories reaches a Settings button ([onOpenSettings]): Settings with
 * nothing but the arrows and OK, for the remotes that send no MENU key and no long press of OK (a
 * TV's own remote through HDMI-CEC, an LG or Samsung one among them). It is the same Settings as
 * hold OK and MENU, behind the same PIN. Under it, Playlists ([onOpenPlaylists]) when Settings lets the
 * Viewer choose another playlist, and for a playlist that is an account with a provider, Movies and
 * Series ([onOpenLibrary]): its films and series. ▲ ▼ go from one rail button to another.
 *
 * [guide]: when given, each row has two lines: the channel's name, then what is on now with the time
 * left ("15 min left"), and a bar under its logo for how much has gone (EPG-06); null when Preferences
 * turns that off, and the rows have one line. Only the rows on screen look it up, once a minute.
 *
 * **Find a channel**, above the categories (▲ from the first one), searches all the channels by name
 * (case and accents ignored) or number, as on a phone; the channels column lists what it finds as
 * letters are typed, and ▶ or the keyboard's Search key goes into them. A letter typed on a keyboard
 * anywhere in the list starts a search. Back clears the search before it does anything else.
 *
 * [connection]: a lost or slow connection, said under the title while it lasts: it is why channels
 * picked now may not start, and the panel covers the corner of the screen where it is said otherwise.
 *
 * **More** ([moreGuide], when given): ▶ on a channel opens, where the rail and the categories were,
 * what is on it now and next ([ChannelMorePanel]); the channels keep their place and their width.
 * Browsing is not watching: ▲ ▼ go on through the channels and More follows the one in focus, while
 * the one playing goes on playing; OK watches the one in focus, as without More. ◀ or Back closes it
 * ([moreOpen] is kept by the caller, whose Back handler closes it first), with the focus where it was.
 * [guideReadiness]: where the guide stands, for what More says when a channel has no programme now.
 */
@Composable
fun ChannelListOverlay(
    allChannels: List<Channel>,
    byGroup: Map<String, List<Channel>>,
    searchIndex: ChannelSearchIndex,
    favorites: Set<String>,
    currentId: String?,
    startKey: String,
    pane: BrowsePane,
    onPaneChange: (BrowsePane) -> Unit,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onOpenSettings: () -> Unit,
    guide: Guide? = null,
    connection: ConnectionNotice? = null,
    onOpenLibrary: ((LibraryKind) -> Unit)? = null,
    onOpenPlaylists: (() -> Unit)? = null,
    moreGuide: Guide? = null,
    /** The playlist [moreGuide] is looked up for (the channels' own): More's gap messages follow it. */
    guidePlaylistId: String? = null,
    guideReadiness: GuideReadiness = GuideReadiness.LOADING,
    moreOpen: Boolean = false,
    onMoreOpenChange: (Boolean) -> Unit = {}
) {
    // byGroup: the real categories in first-appearance order, grouped by the view model when the
    // playlist changes rather than here, on the main thread, every time the list opens.
    val favoriteCount = remember(allChannels, favorites) { allChannels.count { it.stableId in favorites } }
    val entries = remember(byGroup, allChannels.size, favoriteCount) {
        buildList {
            add(CategoryEntry(BROWSE_FAVORITES, "Favorites", favoriteCount))
            add(CategoryEntry(BROWSE_ALL, "All channels", allChannels.size))
            byGroup.forEach { (name, list) -> add(CategoryEntry(name, name, list.size)) }
        }
    }

    val firstKey = if (entries.any { it.key == startKey }) startKey else BROWSE_ALL
    var shownKey by remember { mutableStateOf(firstKey) }      // category whose channels are listed
    var focusedKey by remember { mutableStateOf(firstKey) }    // category the D-pad is on
    var query by remember { mutableStateOf("") }
    var searchFocused by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    // Looked for in the background: with tens of thousands of channels, searching on the main thread
    // held the screen still at each letter (see ChannelSearchIndex). What was found for the letters
    // before stays listed until the next answer comes, a moment later.
    val searchQuery = if (shownKey == SEARCH_KEY) query else ""
    val found = rememberChannelSearch(searchIndex, searchQuery)
    val searching = shownKey == SEARCH_KEY && found?.query != searchQuery
    // The names are folded as soon as the field has the focus, before the first letter is typed.
    LaunchedEffect(searchFocused, searchIndex) {
        if (searchFocused) withContext(Dispatchers.Default) { searchIndex.prepare() }
    }
    val channels = remember(shownKey, found, allChannels, favorites) {
        when (shownKey) {
            SEARCH_KEY -> found?.channels.orEmpty()
            BROWSE_ALL -> allChannels
            BROWSE_FAVORITES -> allChannels.filter { it.stableId in favorites }
            else -> byGroup[shownKey].orEmpty()
        }
    }
    // Under a category's own name, its channels' names without the start they all share with it
    // ("|FR| DISNEYPLUS EVENTS 01" is "01"), so that what tells them apart is not what gets cut off.
    // Without a heading (All channels, Favorites, a search) the names are the channels' own, and no
    // list of them is made: All channels can be tens of thousands, on the main thread.
    val heading = shownKey.takeUnless { it == BROWSE_ALL || it == BROWSE_FAVORITES || it == SEARCH_KEY }
    val names = remember(channels, heading) {
        if (heading == null) emptyList() else withoutSharedStart(channels.map { it.name }, heading)
    }
    // The provider's label on a badge ("MA"), gone where the category says it; capitals tidied.
    val shower = rememberNameShower(heading)
    val categoryShower = rememberNameShower(null)

    // What is typed shows at once; an emptied search gives the column back to All channels.
    LaunchedEffect(query) {
        if (query.isNotBlank()) {
            focusedKey = SEARCH_KEY
            shownKey = SEARCH_KEY
        } else if (shownKey == SEARCH_KEY) {
            focusedKey = BROWSE_ALL
            shownKey = BROWSE_ALL
        }
    }
    DisposableEffect(Unit) { onDispose { TvTextEntry.focused = false } }

    LaunchedEffect(focusedKey) {
        if (focusedKey != shownKey) {
            delay(PREVIEW_DELAY_MS)
            shownKey = focusedKey
        }
    }

    // Open on the watched channel; a freshly shown category starts at its top. Worked out once per
    // list, not at every recomposition: it goes through all of them.
    val focusChannelId = remember(channels, currentId) {
        currentId?.takeIf { id -> channels.any { it.stableId == id } } ?: channels.firstOrNull()?.stableId
    }
    val categoryState = remember { LazyListState(firstVisibleItemIndex = entries.indexOfFirst { it.key == firstKey }.coerceAtLeast(0)) }
    // A search's list starts afresh once its channels have come, not at the letter typed.
    val channelState = remember(shownKey, found?.query) {
        LazyListState(firstVisibleItemIndex = channels.indexOfFirst { it.stableId == focusChannelId }.coerceAtLeast(0))
    }
    val categoryFocus = remember { FocusRequester() }
    // Each channel row's own focus target, while the row is laid out, so the focus can go back to
    // any of them; and the channel last in focus in the list shown, where ▶ from the categories
    // brings it back. Neither is state: read when the focus moves in, not as the rows are drawn.
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    val place = remember { ListPlace() }
    val listKey = if (shownKey == SEARCH_KEY) "$SEARCH_KEY\u0000${found?.query}" else shownKey
    // The rail's buttons: Settings, then Playlists when the Viewer may choose one, then Movies and
    // Series for an account with a provider.
    val moviesPainter = painterResource(R.drawable.ic_movies)
    val seriesPainter = painterResource(R.drawable.ic_series)
    val settingsPainter = rememberVectorPainter(Icons.Filled.Settings)
    val playlistsPainter = rememberVectorPainter(Icons.AutoMirrored.Filled.List)
    val rail = buildList {
        add(RailEntry("Settings", settingsPainter, onOpenSettings))
        if (onOpenPlaylists != null) add(RailEntry("Playlists", playlistsPainter, onOpenPlaylists))
        if (onOpenLibrary != null) {
            add(RailEntry("Movies", moviesPainter) { onOpenLibrary(LibraryKind.MOVIES) })
            add(RailEntry("Series", seriesPainter) { onOpenLibrary(LibraryKind.SERIES) })
        }
    }
    val railFocus = remember { List(4) { FocusRequester() } }
    val railCount = rail.size
    var railIndex by remember { mutableStateOf(0) }

    // In the channels, again once a search's channels come in (a new list, so a new state): ▶ or
    // Search pressed before the search had its answer goes into them as soon as they are there.
    LaunchedEffect(pane, channelState.takeIf { pane == BrowsePane.CHANNELS && channels.isNotEmpty() }) {
        when (pane) {
            BrowsePane.SETTINGS -> {
                delay(60)
                runCatching { railFocus[railIndex.coerceIn(0, railCount - 1)].requestFocus() }
            }
            BrowsePane.CATEGORIES -> {
                if (shownKey == SEARCH_KEY) {
                    delay(60)
                    runCatching { searchFocus.requestFocus() }
                } else {
                    categoryState.scrollToItem(entries.indexOfFirst { it.key == shownKey }.coerceAtLeast(0))
                    delay(60)
                    runCatching { categoryFocus.requestFocus() }
                }
            }
            // Back on the channel last in focus in this list, else the one playing, else the first,
            // its row brought into view first: the focus asked of a row scrolled away found none,
            // and stayed in the categories while the keys worked the channels.
            BrowsePane.CHANNELS -> if (channels.isNotEmpty()) {
                val back = place.id?.takeIf { id -> place.list == listKey && channels.any { it.stableId == id } }
                val index = channels.indexOfFirst { it.stableId == (back ?: focusChannelId) }.coerceAtLeast(0)
                if (channelState.layoutInfo.visibleItemsInfo.none { it.index == index }) channelState.scrollToItem(index)
                delay(60)
                runCatching { rowFocus[channels[index].stableId]?.requestFocus() }
            }
        }
    }

    // The channel in focus, for More: read only inside it, so ▲ ▼ redraw More and not the whole list.
    val focusedChannel = remember { mutableStateOf<Channel?>(null) }
    val focusManager = LocalFocusManager.current
    // The press of ◀ that closed More: held on, it does not run on into the categories.
    var moreClosedBy by remember { mutableStateOf(-1L) }
    val showMore = moreOpen && moreGuide != null && pane == BrowsePane.CHANNELS && channels.isNotEmpty()
    // Out of the channels (a typed letter starts a search), or none left to describe: More closes.
    LaunchedEffect(moreOpen, showMore) {
        if (moreOpen && !showMore) onMoreOpenChange(false)
    }

    val openCategory = { key: String ->
        shownKey = key
        onPaneChange(BrowsePane.CHANNELS)
    }

    // Back clears a search first, and leaves the focus on the field to type another; with More open,
    // it closes More first (the caller's Back does).
    BackHandler(enabled = !moreOpen && query.isNotEmpty() && (shownKey == SEARCH_KEY || searchFocused)) {
        query = ""
        onPaneChange(BrowsePane.CATEGORIES)
        runCatching { searchFocus.requestFocus() }
    }

    // Only ticks while there is a guide to read: without one the list never recomposes for the time.
    val now = if (guide != null && guide.channelCount > 0) rememberMinuteClock() else 0L

    val textScale = LocalTextScale.current
    // The rail grows with the text so its widest label ("Playlists") keeps fitting under the button. The panel
    // is as wide as before plus the rail; at the largest text it can reach the edge of the screen,
    // where the width gives way and the channels column takes what is left. The categories column is
    // wide enough for most of a provider's long names ("ARAB| BEIN SPORTS") beside their counts; the
    // panel grew with it, so the channels kept their width, and at normal text it still leaves the
    // picture in sight at the right.
    val railWidth = 80.dp * textScale
    val panelWidth = 750.dp + 320.dp * (textScale - 1f) + railWidth + RAIL_GAP
    val categoryWidth = 250.dp + 120.dp * (textScale - 1f)

    Row(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(panelWidth)
                .background(FluxPanel)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.DirectionLeft -> {
                                val press = event.nativeKeyEvent.downTime
                                when (pane) {
                                    BrowsePane.CHANNELS -> when {
                                        showMore -> {
                                            moreClosedBy = press
                                            onMoreOpenChange(false)
                                        }
                                        press != moreClosedBy -> onPaneChange(BrowsePane.CATEGORIES)
                                    }
                                    // A fresh press only: a ◀ held down to reach the categories does
                                    // not run on into Settings.
                                    BrowsePane.CATEGORIES ->
                                        if (event.nativeKeyEvent.repeatCount == 0) onPaneChange(BrowsePane.SETTINGS)
                                    BrowsePane.SETTINGS -> Unit
                                }
                                true
                            }
                            Key.DirectionRight -> {
                                when (pane) {
                                    BrowsePane.SETTINGS -> onPaneChange(BrowsePane.CATEGORIES)
                                    BrowsePane.CATEGORIES ->
                                        if (!(searchFocused && query.isBlank())) openCategory(focusedKey)
                                    // More about the channel in focus; nothing changes what plays. A fresh
                                    // press only: a ▶ held to open a category does not run on into More.
                                    BrowsePane.CHANNELS ->
                                        if (moreGuide != null && !moreOpen && channels.isNotEmpty() && focusedChannel.value != null &&
                                            event.nativeKeyEvent.repeatCount == 0
                                        ) {
                                            onMoreOpenChange(true)
                                        }
                                }
                                true
                            }
                            // ▲ ▼ go from button to button of the rail, and never wander into the categories.
                            Key.DirectionUp, Key.DirectionDown -> {
                                if (pane != BrowsePane.SETTINGS) return@onPreviewKeyEvent false
                                val next = (railIndex + if (event.key == Key.DirectionUp) -1 else 1).coerceIn(0, railCount - 1)
                                if (next != railIndex) {
                                    railIndex = next
                                    runCatching { railFocus[next].requestFocus() }
                                }
                                true
                            }
                            // A letter from a keyboard, anywhere in the list but the field, starts a search.
                            else -> {
                                val typed = event.nativeKeyEvent.unicodeChar
                                if (searchFocused || typed <= 0 || !Character.isLetter(typed)) return@onPreviewKeyEvent false
                                if (moreOpen) onMoreOpenChange(false)
                                query = (query + String(Character.toChars(typed))).take(SEARCH_MAX)
                                if (pane != BrowsePane.CATEGORIES) onPaneChange(BrowsePane.CATEGORIES)
                                runCatching { searchFocus.requestFocus() }
                                true
                            }
                        }
                    } else {
                        false
                    }
                }
                .overscan()
        ) {
            // The clock is measured first, so a long category name cannot push it off the panel.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                    val title = remember(shownKey, query, entries, categoryShower) {
                        if (shownKey == SEARCH_KEY) ShownName(null, "Find “${query.trim()}”")
                        else entries.firstOrNull { it.key == shownKey }?.let { categoryShower.show(it.name) } ?: ShownName(null, "Channels")
                    }
                    if (title.badge != null) {
                        TagBadge(title.badge, Modifier.padding(bottom = 8.dp), fontSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                    }
                    SectionTitle(title.text, Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(16.dp))
                    BasicText(
                        channelsText(channels.size),
                        modifier = Modifier.padding(bottom = 4.dp),
                        style = TextStyle(color = FluxMuted, fontSize = 20.sp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                ClockText()
            }
            if (connection != null) {
                Spacer(Modifier.height(12.dp))
                ConnectionBadge(connection, background = FluxSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // Before the channels and apart from them, so that the channels' column stays the same
                // one, with its focus and its scroll, as More opens and closes.
                if (!showMore) {
                    Column(Modifier.width(railWidth), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        rail.forEachIndexed { index, entry ->
                            RailButton(
                                painter = entry.painter,
                                label = entry.label,
                                focusRequester = railFocus[index],
                                onFocused = { railIndex = index },
                                onClick = entry.onClick
                            )
                        }
                    }
                    Spacer(Modifier.width(RAIL_GAP))
                    Column(Modifier.width(categoryWidth).fillMaxHeight()) {
                        ChannelSearchField(
                            query = query,
                            onQueryChange = { query = it.take(SEARCH_MAX) },
                            focusRequester = searchFocus,
                            onFocusChange = { focused ->
                                searchFocused = focused
                                TvTextEntry.focused = focused
                                if (focused && query.isNotBlank()) focusedKey = SEARCH_KEY
                            },
                            onSubmit = { if (query.isNotBlank()) openCategory(SEARCH_KEY) }
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(state = categoryState, modifier = Modifier.fillMaxWidth().weight(1f)) {
                            itemsIndexed(entries, key = { _, entry -> entry.key }) { _, entry ->
                                val shown = remember(entry.name, categoryShower) { categoryShower.show(entry.name) }
                                CategoryRow(
                                    name = shown.text,
                                    badge = shown.badge,
                                    count = entry.count,
                                    selected = entry.key == shownKey,
                                    modifier = (if (entry.key == shownKey) Modifier.focusRequester(categoryFocus) else Modifier)
                                        .onFocusChanged { if (it.isFocused) focusedKey = entry.key },
                                    onClick = { openCategory(entry.key) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Spacer(Modifier.width(2.dp).fillMaxHeight().background(Color(0x1AFFFFFF)))
                    Spacer(Modifier.width(14.dp))
                }
                if (channels.isEmpty()) {
                    BasicText(
                        when (shownKey) {
                            BROWSE_FAVORITES -> "No favorite channels yet."
                            SEARCH_KEY ->
                                if (searching) "Looking for “${query.trim()}”…"
                                else "No channel matches “${query.trim()}”."
                            else -> "No channels."
                        },
                        style = TextStyle(color = FluxMuted, fontSize = 20.sp)
                    )
                } else {
                    LazyColumn(state = channelState, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        itemsIndexed(channels, key = { _, channel -> channel.stableId }) { index, channel ->
                            val programme = remember(guide, channel, now) {
                                if (now == 0L) null else guide?.nowAndNext(channel, now)?.now
                            }
                            val name = names.getOrElse(index) { channel.name }
                            val shown = remember(name, shower) { shower.show(name) }
                            val rowRequester = remember { FocusRequester() }
                            DisposableEffect(channel.stableId, rowRequester) {
                                rowFocus[channel.stableId] = rowRequester
                                onDispose { if (rowFocus[channel.stableId] === rowRequester) rowFocus.remove(channel.stableId) }
                            }
                            ChannelRow(
                                number = channel.number,
                                name = shown.text,
                                badge = shown.badge,
                                logoUrl = channel.logoUrl,
                                isCurrent = channel.stableId == currentId,
                                isFavorite = channel.stableId in favorites,
                                modifier = Modifier
                                    .focusRequester(rowRequester)
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            focusedChannel.value = channel
                                            place.list = listKey
                                            place.id = channel.stableId
                                        }
                                    },
                                onClick = { onSelect(channel) },
                                onLongClick = {
                                    // Hold OK in Favorites takes the channel out of the list: the focus
                                    // goes first to the one that takes its place (the one before, for the
                                    // last), or with none left to Favorites in the categories. Left on the
                                    // row as it went, it fell to Settings, where the next OK opened it.
                                    val leaving = shownKey == BROWSE_FAVORITES && channel.stableId in favorites &&
                                        focusedChannel.value?.stableId == channel.stableId
                                    if (leaving) {
                                        val moved = when {
                                            index < channels.lastIndex -> focusManager.moveFocus(FocusDirection.Down)
                                            index > 0 -> focusManager.moveFocus(FocusDirection.Up)
                                            else -> false
                                        }
                                        if (!moved) onPaneChange(BrowsePane.CATEGORIES)
                                    }
                                    onToggleFavorite(channel)
                                },
                                numberWidth = 58.dp * textScale,
                                programme = programme?.title,
                                // With the guide's programmes in the list (Preferences), the TV's rows
                                // have two lines: the name, then what is on and the time left.
                                twoLines = guide != null,
                                programmeLeft = programme?.let { timeLeftText(it.endMs, now) },
                                progress = programme?.let { programmeProgress(it, now) },
                                moreHint = moreGuide != null && !showMore
                            )
                        }
                    }
                }
                if (showMore) {
                    Spacer(Modifier.width(14.dp))
                    Spacer(Modifier.width(2.dp).fillMaxHeight().background(Color(0x1AFFFFFF)))
                    Spacer(Modifier.width(14.dp))
                    // Where the rail and the categories were, as wide: the channels do not move.
                    FocusedChannelMore(
                        channel = focusedChannel,
                        guide = moreGuide,
                        playlistId = guidePlaylistId,
                        readiness = guideReadiness,
                        modifier = Modifier.width(railWidth + RAIL_GAP + categoryWidth).fillMaxHeight()
                    )
                }
            }
            // The keys, on a strip of their own under the lists: a list's last row never goes under it.
            Spacer(Modifier.height(8.dp))
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
            Spacer(Modifier.height(8.dp))
            BasicText(
                when (pane) {
                    BrowsePane.CHANNELS -> when {
                        showMore -> "OK: watch  •  Hold OK: favorite  •  ▲ ▼: browse channels  •  ◀ / Back: close"
                        shownKey == SEARCH_KEY ->
                            if (moreGuide != null) "OK: watch  •  Hold OK: favorite  •  ▶: more  •  ◀: search  •  Back: clear search"
                            else "OK: watch  •  Hold OK: favorite  •  ◀: search  •  Back: clear search"
                        moreGuide != null -> "OK: watch  •  Hold OK: favorite  •  ▶: more  •  ◀: categories  •  Back: exit"
                        else -> "OK: watch  •  Hold OK: favorite  •  ◀: categories  •  Back: exit"
                    }
                    BrowsePane.CATEGORIES ->
                        if (searchFocused) {
                            if (query.isBlank()) "OK: type a name or number  •  ▼: categories  •  Back: exit"
                            else "▶: found channels  •  ▼: categories  •  Back: clear search"
                        } else {
                            "OK / ▶: open  •  ▲: find a channel  •  ◀: Settings  •  Back: exit"
                        }
                    // The rail's buttons are named under them: the hint need not list them again.
                    BrowsePane.SETTINGS ->
                        if (rail.size > 1) "OK: open  •  ▲ ▼: move  •  ▶: categories  •  Back: exit"
                        else "OK: open Settings  •  ▶: categories  •  Back: exit"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxMuted, fontSize = 20.sp)
            )
        }
    }
}

/** The channel last in focus ([id]) and the list it was in ([list]: a category, or a search). */
private class ListPlace {
    var list: String? = null
    var id: String? = null
}

/** More, for the channel [channel] holds: read here, so a move of the focus redraws only More. */
@Composable
private fun FocusedChannelMore(channel: State<Channel?>, guide: Guide, playlistId: String?, readiness: GuideReadiness, modifier: Modifier) {
    val shown = channel.value ?: return
    ChannelMorePanel(shown, guide, playlistId, readiness, modifier)
}

/** The longest search kept: longer than any channel name worth typing. */
private const val SEARCH_MAX = 40

/**
 * **Find a channel**, above the categories: the remote's OK opens the TV's keyboard on it, and a
 * keyboard types straight into it. ▲ ▼ leave it, as Settings' fields do (a single-line field would
 * otherwise keep them); the keyboard's Search key goes to what is found ([onSubmit]).
 */
@Composable
private fun ChannelSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    onFocusChange: (Boolean) -> Unit,
    onSubmit: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = TextStyle(color = FluxOnSurface, fontSize = 20.sp),
        cursorBrush = SolidColor(FluxAccent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionUp -> FocusDirection.Up
                    else -> null
                }
                direction != null && event.type == KeyEventType.KeyDown && focusManager.moveFocus(direction)
            }
            .onFocusChanged {
                focused = it.isFocused
                onFocusChange(it.isFocused)
            }
            .clip(shape)
            .background(FluxSurface)
            .border(3.dp, if (focused) FluxFocus else FluxSurfaceVariant, shape),
        decorationBox = { field ->
            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                // A drawn magnifier, not the emoji: in the text's colour, and the same on every TV's fonts.
                Image(
                    Icons.Filled.Search,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp * LocalTextScale.current),
                    colorFilter = ColorFilter.tint(if (focused) FluxOnSurface else FluxMuted)
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        BasicText(
                            "Find a channel",
                            maxLines = 1,
                            style = TextStyle(color = if (focused) FluxOnSurface else FluxMuted, fontSize = 20.sp)
                        )
                    }
                    field()
                }
            }
        }
    )
}

/** A button of the rail: what it says under it, its sign, and what it opens. */
private class RailEntry(val label: String, val painter: Painter, val onClick: () -> Unit)

/** Between the Settings rail and the categories column. */
private val RAIL_GAP = 14.dp

/**
 * A button of the rail at the far left of the channel list (Settings, Movies, Series), with its name
 * under it so it reads as what it is to whoever sets up the TV. Muted until the D-pad reaches it, then
 * the accent fill and white border of every focused control (REQ-SEN-015).
 */
@Composable
private fun RailButton(
    painter: Painter,
    label: String,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .focusRequester(focusRequester)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .clip(shape)
                .clickable(role = Role.Button, onClick = onClick)
                .background(if (focused) FluxAccent else FluxSurfaceVariant)
                .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter,
                contentDescription = label,
                modifier = Modifier.size(26.dp),
                colorFilter = ColorFilter.tint(if (focused) FluxOnAccent else FluxMuted)
            )
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            label,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                color = if (focused) FluxOnSurface else FluxMuted,
                fontSize = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal
            )
        )
    }
}
