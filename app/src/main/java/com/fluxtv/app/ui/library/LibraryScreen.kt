package com.fluxtv.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.request.ImageRequest
import com.fluxtv.app.data.library.WatchEntry
import com.fluxtv.app.data.library.WatchRules
import com.fluxtv.app.data.xtream.Episode
import com.fluxtv.app.data.xtream.LibraryCategory
import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.MovieDetails
import com.fluxtv.app.data.xtream.SeriesDetails
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.CategoryRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.FluxChip
import com.fluxtv.app.ui.components.NetworkImage
import com.fluxtv.app.ui.components.TouchBackButton
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.easymode.InstantScroll
import com.fluxtv.app.ui.easymode.WaitingDots
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.max

/** How long the remote rests on a category before the grid shows it, as the channel list previews. */
private const val PREVIEW_DELAY_MS = 300L

/** How long the remote rests on a poster before its page is read, for OK to open it without waiting. */
private const val PREFETCH_DELAY_MS = 400L

private val OnAccent = Color(0xFF00131C)

/**
 * Movies and Series: the provider's films and series in a poster grid by category, with Continue
 * watching first and a search through the whole catalogue; a film's page (Play, Resume) and a
 * series' page (its seasons and episodes); and the player. Worked with a remote on a TV and by touch
 * on a phone, as the rest of FluxTV. Back goes one step back, and from the grid back to live TV.
 */
@Composable
fun LibraryScreen(state: UiState, vm: AppViewModel, onFullscreen: (Boolean) -> Unit) {
    val model = vm.library
    val lib by model.state.collectAsStateWithLifecycle()
    val watched by model.watched.collectAsStateWithLifecycle()
    BackHandler(enabled = true) { vm.libraryBack() }

    val playing = lib.playing
    val detail = lib.detail
    // The grid's place, kept while a page or the player is over it (per Movies or Series).
    val memory = remember(lib.kind) { BrowseMemory() }
    when {
        playing != null -> VodPlayer(
            request = playing,
            model = model,
            httpClient = { vm.httpClient },
            userAgent = state.settings.effectiveUserAgent,
            maxVideoHeight = state.settings.maxVideoHeight,
            networkStatus = vm.networkStatus,
            networkReturns = vm.networkReturns,
            onFullscreen = onFullscreen
        )
        detail is LibraryDetail.Movie -> MoviePage(detail, model, watched, lib.playlistId.orEmpty(), onBack = vm::libraryBack)
        detail is LibraryDetail.Series -> SeriesPage(detail, model, watched, lib.playlistId.orEmpty(), onBack = vm::libraryBack)
        else -> Browse(lib, model, watched, memory, onBack = vm::libraryBack)
    }
}

/**
 * What the grid keeps while a film's or a series' page, or the player, is over it: where it was
 * scrolled to, and the card that was opened, which has the focus again on the way back. Without it,
 * Back from a page put a long category back at its top.
 */
private class BrowseMemory {
    val grid = LazyGridState()
    val categories = LazyListState()
    /** Which list the grid shows: a new one starts at its top, the same one where it was. */
    var listKey: String? = null
    var openedKey: String? = null
    var focusedOnce = false
}

// =====================================================================================================
// The grid
// =====================================================================================================

/** A card of the grid: a film or series of the provider's, or one from Continue watching. */
private class Card(
    val key: String,
    val title: String,
    val posterUrl: String?,
    val caption: String?,
    val progress: Float?,
    /** Reads its page ahead, the remote resting on it ([LibraryModel.prefetch]). */
    val prefetch: () -> Unit,
    val open: () -> Unit
)

@Composable
private fun Browse(lib: LibraryUiState, model: LibraryModel, watched: List<WatchEntry>, memory: BrowseMemory, onBack: () -> Unit) {
    val touch = LocalTouchUi.current
    val kind = lib.kind
    val categories = (lib.categories as? Load.Done)?.value.orEmpty()
    val continueEntries = remember(watched, lib.playlistId, kind) {
        WatchRules.continueWatching(watched, lib.playlistId.orEmpty(), kind)
    }
    val entries = remember(categories, continueEntries.size) {
        buildList {
            if (continueEntries.isNotEmpty()) add(CategoryEntry(CONTINUE_KEY, "Continue watching", continueEntries.size))
            categories.forEach { add(CategoryEntry(it.id, it.name, null)) }
        }
    }
    val searching = lib.results != null
    val shownKey = lib.categoryKey
    val title = when {
        searching -> "Results for “${lib.query.trim()}”"
        shownKey == CONTINUE_KEY -> "Continue watching"
        else -> categories.firstOrNull { it.id == shownKey }?.name ?: LibraryModel.noun(kind).replaceFirstChar { it.uppercase() }
    }

    // How far each film was watched, looked up once per change rather than once per card.
    val movieProgress = remember(watched, lib.playlistId) {
        watched.filter { it.playlistId == lib.playlistId && it.kind == WatchEntry.KIND_MOVIE }.associateBy { it.id }
    }
    // What the grid shows: search results, Continue watching, or the category. A category can hold
    // thousands; its cards are made once when it changes, not again at every redraw of the screen.
    val load: Load<List<Card>> = remember(searching, lib.results, shownKey, continueEntries, lib.categories, lib.items, movieProgress) {
        when {
            searching -> lib.results!!.mapCards { items -> items.map { cardOf(it, movieProgress, model) } }
            shownKey == CONTINUE_KEY -> Load.Done(continueEntries.map { cardOf(it, model) })
            lib.categories is Load.Failed -> lib.categories
            else -> lib.items.mapCards { items -> items.map { cardOf(it, movieProgress, model) } }
        }
    }

    val listKey = "${lib.kind}|${lib.results != null}|${lib.query.trim()}|$shownKey"
    // The first search of an account waits for its whole list to be read, once: say so, and how far.
    val loadingText = lib.indexing[kind]?.takeIf { searching }?.let { count ->
        "Reading the whole list of ${LibraryModel.noun(kind)} for search, once" + (if (count > 0) ": $count so far…" else "…")
    } ?: "Loading…"
    if (touch) {
        TouchBrowse(lib, model, entries, title, load, memory, listKey, loadingText, onBack)
    } else {
        // The grid and lists jump to the focused card, as the channel list does: an animated scroll
        // trails behind the remote on a slow TV box.
        InstantScroll { TvBrowse(lib, model, entries, title, load, memory, listKey, loadingText) }
    }
}

private class CategoryEntry(val key: String, val name: String, val count: Int?)

private inline fun <T> Load<T>.mapCards(f: (T) -> List<Card>): Load<List<Card>> = when (this) {
    is Load.Done -> Load.Done(f(value))
    is Load.Failed -> this
    Load.Loading -> Load.Loading
}

private fun cardOf(item: LibraryItem, movieProgress: Map<String, WatchEntry>, model: LibraryModel): Card {
    val entry = if (item.kind == LibraryKind.MOVIES) movieProgress[item.id] else null
    val caption = listOfNotNull(item.year?.toString(), item.rating?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) })
        .joinToString("  ·  ").ifEmpty { null }
    return Card("${item.kind}|${item.id}", item.name, item.posterUrl, caption, WatchRules.fraction(entry), { model.prefetch(item) }) {
        model.openItem(item)
    }
}

private fun cardOf(entry: WatchEntry, model: LibraryModel): Card {
    val caption = if (entry.isEpisode) "S${entry.season ?: 1} E${entry.episode ?: 0}" + (entry.episodeTitle?.let { " · $it" } ?: "")
    else formatClock(entry.positionMs).let { "Stopped at $it" }
    return Card("w|${entry.kind}|${entry.id}", entry.title, entry.posterUrl, caption, WatchRules.fraction(entry), { model.prefetchWatched(entry) }) {
        model.openWatched(entry)
    }
}

@Composable
private fun TvBrowse(
    lib: LibraryUiState,
    model: LibraryModel,
    entries: List<CategoryEntry>,
    title: String,
    load: Load<List<Card>>,
    memory: BrowseMemory,
    listKey: String,
    loadingText: String
) {
    val categoryFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    var focusedKey by remember { mutableStateOf<String?>(null) }

    // The category the remote rests on is shown, after a moment, as the channel list previews; not
    // while search results are shown, which passing over the categories must not replace (OK does).
    LaunchedEffect(focusedKey) {
        val key = focusedKey ?: return@LaunchedEffect
        if (lib.results != null || key == lib.categoryKey) return@LaunchedEffect
        delay(PREVIEW_DELAY_MS)
        model.selectCategory(key)
    }
    // On opening: the focus on the category shown, or on the tabs when there is nothing yet. Back
    // from a page: on the card that was opened.
    LaunchedEffect(lib.kind, entries.isNotEmpty(), lib.categories is Load.Failed, load is Load.Done) {
        delay(80)
        if (memory.focusedOnce) {
            if (memory.openedKey != null && load is Load.Done && runCatching { restoreFocus.requestFocus() }.isSuccess) {
                memory.openedKey = null
            }
            return@LaunchedEffect
        }
        val target = if (entries.isNotEmpty()) categoryFocus else tabFocus
        if (runCatching { target.requestFocus() }.isSuccess && entries.isNotEmpty()) memory.focusedOnce = true
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF080C14)).overscan()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindTabs(lib.kind, model, tabFocus)
            Spacer(Modifier.width(24.dp))
            LibrarySearchField(lib.query, LibraryModel.noun(lib.kind), model, Modifier.width(360.dp))
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(state = memory.categories, modifier = Modifier.width(220.dp).fillMaxHeight()) {
                items(entries, key = { it.key }) { entry ->
                    val selected = entry.key == lib.categoryKey && lib.results == null
                    CategoryRow(
                        name = entry.name,
                        count = entry.count,
                        selected = selected,
                        modifier = (if (selected || (lib.categoryKey == null && entry === entries.first())) Modifier.focusRequester(categoryFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) focusedKey = entry.key },
                        onClick = {
                            if (entry.key != lib.categoryKey || lib.results != null) {
                                if (lib.query.isNotEmpty()) model.setQuery("")
                                model.selectCategory(entry.key)
                            }
                            runCatching { gridFocus.requestFocus() }
                        }
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Spacer(Modifier.width(2.dp).fillMaxHeight().background(Color(0x1AFFFFFF)))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                GridHeading(title, load, lib.updated && !searching(lib))
                Spacer(Modifier.height(12.dp))
                PosterGrid(load, model, Modifier.weight(1f), GridCells.Adaptive(140.dp), gridFocus, emptyText(lib), memory, listKey, restoreFocus, loadingText)
            }
        }
        Spacer(Modifier.height(8.dp))
        BasicText(
            "OK: open  •  ◀ ▶ ▲ ▼: move  •  Back: live TV",
            style = TextStyle(color = FluxMuted, fontSize = 20.sp)
        )
    }
}

@Composable
private fun TouchBrowse(
    lib: LibraryUiState,
    model: LibraryModel,
    entries: List<CategoryEntry>,
    title: String,
    load: Load<List<Card>>,
    memory: BrowseMemory,
    listKey: String,
    loadingText: String,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(Color(0xFF080C14)).overscan()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TouchBackButton("Live TV", onClick = onBack)
            Spacer(Modifier.weight(1f))
            KindTabs(lib.kind, model, null)
        }
        Spacer(Modifier.height(10.dp))
        LibrarySearchField(lib.query, LibraryModel.noun(lib.kind), model, Modifier.fillMaxWidth())
        if (lib.results == null && entries.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val start = remember(entries) { entries.indexOfFirst { it.key == lib.categoryKey }.coerceAtLeast(0) }
            val rowState = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
            LazyRow(state = rowState, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries, key = { it.key }) { entry ->
                    TouchChip(entry.name, entry.key == lib.categoryKey) { model.selectCategory(entry.key) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GridHeading(title, load, lib.updated && !searching(lib))
        Spacer(Modifier.height(8.dp))
        PosterGrid(load, model, Modifier.weight(1f), GridCells.Adaptive(116.dp), null, emptyText(lib), memory, listKey, null, loadingText)
    }
}

private fun searching(lib: LibraryUiState) = lib.results != null

private fun emptyText(lib: LibraryUiState): String = when {
    lib.results != null -> "Nothing matches “${lib.query.trim()}”."
    lib.categoryKey == CONTINUE_KEY -> "Nothing started yet."
    else -> "This category is empty."
}

/** Movies and Series, side by side: one press switches between them. */
@Composable
private fun KindTabs(kind: LibraryKind, model: LibraryModel, focusRequester: FocusRequester?) {
    val touch = LocalTouchUi.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (touch) {
            TouchChip("Movies", kind == LibraryKind.MOVIES) { model.switchKind(LibraryKind.MOVIES) }
            TouchChip("Series", kind == LibraryKind.SERIES) { model.switchKind(LibraryKind.SERIES) }
        } else {
            FluxChip("Movies", kind == LibraryKind.MOVIES, focusRequester = if (kind == LibraryKind.MOVIES) focusRequester else null) {
                model.switchKind(LibraryKind.MOVIES)
            }
            FluxChip("Series", kind == LibraryKind.SERIES, focusRequester = if (kind == LibraryKind.SERIES) focusRequester else null) {
                model.switchKind(LibraryKind.SERIES)
            }
        }
    }
}

/**
 * The grid's title and how many it shows; [updated]: what a category held before was just replaced by
 * what the provider says it holds now, which differs (see [LibraryUiState.updated]).
 */
@Composable
private fun GridHeading(title: String, load: Load<List<Card>>, updated: Boolean) {
    val touch = LocalTouchUi.current
    Row(verticalAlignment = Alignment.Bottom) {
        BasicText(
            title,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 20.sp else 26.sp, fontWeight = FontWeight.Bold)
        )
        (load as? Load.Done)?.value?.size?.let { count ->
            Spacer(Modifier.width(12.dp))
            BasicText(
                count.toString(),
                modifier = Modifier.padding(bottom = 3.dp),
                style = TextStyle(color = FluxMuted, fontSize = if (touch) 14.sp else 20.sp)
            )
        }
        if (updated) {
            Spacer(Modifier.width(12.dp))
            BasicText(
                "Updated",
                modifier = Modifier.padding(bottom = 3.dp),
                style = TextStyle(color = FluxAccent, fontSize = if (touch) 14.sp else 20.sp, fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
private fun PosterGrid(
    load: Load<List<Card>>,
    model: LibraryModel,
    modifier: Modifier,
    columns: GridCells,
    focusRequester: FocusRequester?,
    emptyText: String,
    memory: BrowseMemory,
    listKey: String,
    restoreFocus: FocusRequester?,
    loadingText: String
) {
    when (load) {
        Load.Loading -> Message(loadingText, modifier)
        is Load.Failed -> Problem(load, model, modifier)
        is Load.Done -> {
            val cards = load.value
            if (cards.isEmpty()) {
                Message(emptyText, modifier)
                return
            }
            val touch = LocalTouchUi.current
            // Another list starts at its top; the same one, back from a page, where it was.
            LaunchedEffect(listKey) {
                if (memory.listKey != listKey) {
                    val before = memory.listKey
                    memory.listKey = listKey
                    if (before != null) memory.grid.scrollToItem(0)
                }
            }
            LazyVerticalGrid(
                columns = columns,
                state = memory.grid,
                modifier = modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp, top = 6.dp, start = 6.dp, end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(if (touch) 10.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 20.dp)
            ) {
                items(cards, key = { it.key }) { card ->
                    PosterCard(
                        card,
                        Modifier
                            .then(if (focusRequester != null && card === cards.first()) Modifier.focusRequester(focusRequester) else Modifier)
                            .then(if (restoreFocus != null && card.key == memory.openedKey) Modifier.focusRequester(restoreFocus) else Modifier),
                        onOpen = { memory.openedKey = card.key }
                    )
                }
            }
        }
    }
}

/**
 * A poster with its title under it, and a bar for how much has been watched. The remote resting on it
 * reads its page ahead, so that OK opens it without waiting for the provider.
 */
@Composable
private fun PosterCard(card: Card, modifier: Modifier, onOpen: () -> Unit) {
    val touch = LocalTouchUi.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    LaunchedEffect(focused) {
        if (!focused || touch) return@LaunchedEffect
        delay(PREFETCH_DELAY_MS)
        card.prefetch()
    }
    Column(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                val scale = if (focused && !touch) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .clickable(role = Role.Button) {
                onOpen()
                card.open()
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(FluxSurfaceVariant)
                .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
        ) {
            BasicText(
                card.title,
                modifier = Modifier.align(Alignment.Center).padding(10.dp),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxMuted, fontSize = if (touch) 14.sp else 17.sp, fontWeight = FontWeight.SemiBold)
            )
            Poster(card.posterUrl, Modifier.fillMaxSize())
            card.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter).padding(6.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            card.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (focused) FluxAccent else FluxOnSurface,
                fontSize = if (touch) 15.sp else 20.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold
            )
        )
        card.caption?.let {
            BasicText(
                it,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxMuted, fontSize = if (touch) 13.sp else 17.sp)
            )
        }
    }
}

/** A poster or a picture, decoded at the size it is shown at rather than the provider's full size. */
@Composable
private fun Poster(url: String?, modifier: Modifier, contentScale: ContentScale = ContentScale.Crop, widthPx: Int = 360) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val request = remember(url, widthPx) {
        ImageRequest.Builder(context).data(url).size(widthPx, widthPx * 3 / 2).build()
    }
    NetworkImage(model = request, modifier = modifier, contentScale = contentScale)
}

@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x99000000))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(FluxAccent))
    }
}

@Composable
private fun Message(text: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 24.dp)) {
        BasicText(text, style = TextStyle(color = FluxMuted, fontSize = if (LocalTouchUi.current) 16.sp else 20.sp))
    }
}

/**
 * Why the grid is empty. While [LibraryModel] keeps trying by itself ([Load.Failed.healing]), the
 * moving dots of live TV's notices say so before the words: it is a wait, not a dead end. Try again
 * tries at once.
 */
@Composable
private fun Problem(failed: Load.Failed, model: LibraryModel, modifier: Modifier) {
    val touch = LocalTouchUi.current
    val retry = remember { FocusRequester() }
    LaunchedEffect(failed.message) {
        if (!touch) {
            delay(80)
            runCatching { retry.requestFocus() }
        }
    }
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        FailedText(failed, fontSize = if (touch) 16.sp else 20.sp, color = FluxOnSurface)
        Spacer(Modifier.height(16.dp))
        FluxButton("Try again", focusRequester = retry) { model.retry() }
    }
}

/** [failed]'s words, after the moving dots while it is being tried again by itself. */
@Composable
private fun FailedText(failed: Load.Failed, fontSize: TextUnit, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (failed.healing) {
            WaitingDots(if (LocalTouchUi.current) 7.dp else 9.dp)
            Spacer(Modifier.width(14.dp))
        }
        BasicText(failed.message, modifier = Modifier.widthIn(max = 640.dp), style = TextStyle(color = color, fontSize = fontSize))
    }
}

/** A tappable chip of the phone's rows: selected in the accent colour. */
@Composable
private fun TouchChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) FluxAccent else FluxSurfaceVariant)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text,
            modifier = Modifier.widthIn(max = 220.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = if (selected) OnAccent else FluxOnSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/**
 * Search through the whole catalogue: typing pauses, or the keyboard's Search key, and it searches.
 * On a remote, ▲ ▼ leave the field, as Settings' fields do.
 */
@Composable
private fun LibrarySearchField(query: String, noun: String, model: LibraryModel, modifier: Modifier) {
    val touch = LocalTouchUi.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    BasicTextField(
        value = query,
        onValueChange = { model.setQuery(it.take(60)) },
        singleLine = true,
        textStyle = TextStyle(color = FluxOnSurface, fontSize = if (touch) 17.sp else 20.sp),
        cursorBrush = SolidColor(FluxAccent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            model.submitQuery()
            // A phone puts the keyboard away; a remote moves on to what was found, rather than
            // being left with nothing in focus.
            if (touch) focusManager.clearFocus() else focusManager.moveFocus(FocusDirection.Down)
        }),
        modifier = modifier
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionUp -> FocusDirection.Up
                    else -> null
                }
                direction != null && event.type == KeyEventType.KeyDown && focusManager.moveFocus(direction)
            }
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(FluxSurface)
            .border(if (touch) 2.dp else 3.dp, if (focused) FluxAccent else FluxSurfaceVariant, shape),
        decorationBox = { field ->
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        BasicText("Search all $noun", style = TextStyle(color = FluxMuted, fontSize = if (touch) 17.sp else 20.sp))
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        "✕",
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { model.setQuery("") }.padding(8.dp),
                        style = TextStyle(color = FluxMuted, fontSize = 18.sp)
                    )
                }
            }
        }
    )
}

// =====================================================================================================
// A film's page
// =====================================================================================================

@Composable
private fun MoviePage(
    detail: LibraryDetail.Movie,
    model: LibraryModel,
    watched: List<WatchEntry>,
    playlistId: String,
    onBack: () -> Unit
) {
    val touch = LocalTouchUi.current
    val item = detail.item
    val details = (detail.details as? Load.Done)?.value
    val entry = watched.firstOrNull { it.playlistId == playlistId && it.kind == WatchEntry.KIND_MOVIE && it.id == item.id }
    val resumeAt = WatchRules.resumeAtMs(entry)
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(item.id) {
        if (!touch) {
            delay(80)
            runCatching { playFocus.requestFocus() }
        }
    }
    val meta = listOfNotNull(
        details?.releaseDate?.take(4) ?: item.year?.toString(),
        details?.durationSec?.let(::formatLength),
        (details?.rating ?: item.rating)?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) },
        details?.genre
    ).filter { it.isNotBlank() }

    val buttons: @Composable () -> Unit = {
        ButtonRow {
            if (resumeAt > 0) {
                FluxButton("Resume from ${formatClock(resumeAt)}", focusRequester = playFocus) { model.playMovie(item, details, fromStart = false) }
                FluxButton("Play from the start") { model.playMovie(item, details, fromStart = true) }
            } else {
                FluxButton("Play", focusRequester = playFocus) { model.playMovie(item, details, fromStart = true) }
            }
            if (entry != null && !entry.finished) FluxButton("Remove from Continue watching") { model.forget(entry) }
        }
    }
    val text: @Composable () -> Unit = {
        when (val load = detail.details) {
            Load.Loading -> BasicText("Loading…", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
            is Load.Failed -> FailedText(load, fontSize = 18.sp, color = FluxMuted)
            is Load.Done -> AboutText(load.value.plot, load.value.director, load.value.cast)
        }
    }
    DetailLayout(
        title = details?.name?.takeIf { it.isNotBlank() } ?: item.name,
        meta = meta,
        posterUrl = item.posterUrl ?: details?.posterUrl,
        backdropUrl = details?.backdropUrl,
        onBack = onBack,
        buttons = buttons,
        body = text
    )
}

@Composable
private fun AboutText(plot: String?, director: String?, cast: String?) {
    val touch = LocalTouchUi.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        plot?.let {
            BasicText(
                it,
                maxLines = if (touch) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 15.sp else 19.sp, lineHeight = if (touch) 21.sp else 27.sp)
            )
        }
        director?.let { Credit("Director", it) }
        cast?.let { Credit("Cast", it) }
    }
}

@Composable
private fun Credit(label: String, value: String) {
    val touch = LocalTouchUi.current
    BasicText(
        "$label: $value",
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = FluxMuted, fontSize = if (touch) 13.sp else 18.sp)
    )
}

/**
 * A page's layout: on a TV, the poster at the left and the rest beside it, over the backdrop; on a
 * phone, one column that scrolls, with "← Back" at the top.
 */
@Composable
private fun DetailLayout(
    title: String,
    meta: List<String>,
    posterUrl: String?,
    backdropUrl: String?,
    onBack: () -> Unit,
    buttons: @Composable () -> Unit,
    body: @Composable () -> Unit
) {
    val touch = LocalTouchUi.current
    Box(Modifier.fillMaxSize().background(Color(0xFF080C14))) {
        Poster(backdropUrl ?: posterUrl, Modifier.fillMaxSize().graphicsLayer { alpha = 0.25f }, widthPx = 960)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF2080C14), Color(0x99080C14)))))
        if (touch) {
            Column(Modifier.fillMaxSize().overscan().verticalScroll(rememberScrollState())) {
                TouchBackButton("Back", onClick = onBack)
                Spacer(Modifier.height(8.dp))
                Row {
                    PosterBox(posterUrl, Modifier.width(120.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Title(title)
                        Spacer(Modifier.height(6.dp))
                        FactsLine(meta, fontSize = 14.sp, gap = 8.dp)
                    }
                }
                Spacer(Modifier.height(16.dp))
                buttons()
                Spacer(Modifier.height(16.dp))
                body()
            }
        } else {
            Row(Modifier.fillMaxSize().overscan()) {
                PosterBox(posterUrl, Modifier.width(240.dp))
                Spacer(Modifier.width(36.dp))
                Column(Modifier.weight(1f)) {
                    Title(title)
                    Spacer(Modifier.height(8.dp))
                    FactsLine(meta, fontSize = 20.sp, gap = 12.dp)
                    Spacer(Modifier.height(24.dp))
                    buttons()
                    Spacer(Modifier.height(24.dp))
                    body()
                }
            }
        }
    }
}

/**
 * The facts under a title (year, length, rating, genre), with a dot between those on the same line.
 * A fact that does not fit goes to the next line whole, with no dot before it, so a narrow screen
 * never leaves a dot hanging at the end of a line. A fact longer than a whole line (a long genre)
 * wraps by itself.
 */
@Composable
private fun FactsLine(facts: List<String>, fontSize: TextUnit, gap: Dp) {
    if (facts.isEmpty()) return
    val style = TextStyle(color = FluxMuted, fontSize = fontSize)
    Layout(content = {
        facts.forEach { BasicText(it, style = style) }
        repeat(facts.size - 1) {
            BasicText("·", Modifier.padding(horizontal = gap).clearAndSetSemantics {}, style = style)
        }
    }) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val texts = measurables.take(facts.size).map { it.measure(loose) }
        val dots = measurables.drop(facts.size).map { it.measure(loose) }
        // The facts on each line: one goes to the next line when it does not fit after a dot.
        val lines = mutableListOf<MutableList<Int>>()
        var x = 0
        texts.forEachIndexed { i, text ->
            if (i > 0 && x + dots[i - 1].width + text.width <= constraints.maxWidth) {
                lines.last().add(i)
                x += dots[i - 1].width + text.width
            } else {
                lines.add(mutableListOf(i))
                x = text.width
            }
        }
        // A line's pieces (its facts, and a dot before each but the first) share one baseline: the
        // rating's ★ comes from a taller font than the digits beside it.
        fun Placeable.baseline() = this[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: height
        val placed = mutableListOf<Pair<Placeable, IntOffset>>()
        var top = 0
        var width = 0
        for (line in lines) {
            val pieces = line.flatMap { i -> if (i == line.first()) listOf(texts[i]) else listOf(dots[i - 1], texts[i]) }
            val baseline = pieces.maxOf { it.baseline() }
            var left = 0
            var bottom = top
            for (piece in pieces) {
                val y = top + baseline - piece.baseline()
                placed.add(piece to IntOffset(left, y))
                left += piece.width
                bottom = max(bottom, y + piece.height)
            }
            width = max(width, left)
            top = bottom
        }
        layout(
            width.coerceIn(constraints.minWidth, constraints.maxWidth),
            top.coerceIn(constraints.minHeight, constraints.maxHeight)
        ) {
            placed.forEach { (piece, at) -> piece.placeRelative(at) }
        }
    }
}

@Composable
private fun Title(text: String) {
    BasicText(
        text,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = FluxOnSurface, fontSize = if (LocalTouchUi.current) 22.sp else 34.sp, fontWeight = FontWeight.Bold)
    )
}

@Composable
private fun PosterBox(url: String?, modifier: Modifier) {
    Box(modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(FluxSurfaceVariant)) {
        Poster(url, Modifier.fillMaxSize(), widthPx = 480)
    }
}

// =====================================================================================================
// A series' page
// =====================================================================================================

@Composable
private fun SeriesPage(
    detail: LibraryDetail.Series,
    model: LibraryModel,
    watched: List<WatchEntry>,
    playlistId: String,
    onBack: () -> Unit
) {
    val touch = LocalTouchUi.current
    val item = detail.item
    val details = (detail.details as? Load.Done)?.value
    val seasons = details?.seasons.orEmpty()
    val season = seasons.firstOrNull { it.number == detail.season } ?: seasons.firstOrNull()
    val progressOf = remember(watched, playlistId) {
        watched.filter { it.playlistId == playlistId && it.isEpisode }.associateBy { it.id }
    }
    val meta = listOfNotNull(
        details?.releaseDate?.take(4) ?: item.year?.toString(),
        if (seasons.isNotEmpty()) (if (seasons.size == 1) "1 season" else "${seasons.size} seasons") else null,
        (details?.rating ?: item.rating)?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) },
        details?.genre
    ).filter { it.isNotBlank() }
    val title = details?.name?.takeIf { it.isNotBlank() } ?: item.name
    val poster = item.posterUrl ?: details?.posterUrl

    val episodeFocus = remember { FocusRequester() }
    LaunchedEffect(item.id, details != null, detail.season) {
        if (!touch && details != null) {
            delay(80)
            runCatching { episodeFocus.requestFocus() }
        }
    }

    val seasonRow: @Composable () -> Unit = {
        if (seasons.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(seasons, key = { it.number }) { s ->
                    if (touch) TouchChip(s.name, s.number == season?.number) { model.selectSeason(s.number) }
                    else FluxChip(s.name, s.number == season?.number) { model.selectSeason(s.number) }
                }
            }
        }
    }
    val focusId = detail.focusEpisodeId?.takeIf { id -> season?.episodes?.any { it.id == id } == true }
        ?: season?.episodes?.firstOrNull()?.id

    Box(Modifier.fillMaxSize().background(Color(0xFF080C14))) {
        Poster(details?.backdropUrl ?: poster, Modifier.fillMaxSize().graphicsLayer { alpha = 0.2f }, widthPx = 960)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF2080C14), Color(0xB3080C14)))))
        if (touch) {
            LazyColumn(Modifier.fillMaxSize().overscan(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { TouchBackButton("Back", onClick = onBack) }
                item {
                    Row(Modifier.padding(top = 8.dp)) {
                        PosterBox(poster, Modifier.width(110.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Title(title)
                            Spacer(Modifier.height(6.dp))
                            FactsLine(meta, fontSize = 14.sp, gap = 8.dp)
                        }
                    }
                }
                item {
                    Box(Modifier.padding(vertical = 10.dp)) {
                        SeriesStatus(detail, details) { AboutText(it.plot, it.director, it.cast) }
                    }
                }
                item { seasonRow() }
                season?.let { s ->
                    items(s.episodes, key = { it.id }) { e ->
                        EpisodeRow(e, details?.name ?: item.name, progressOf[e.id], Modifier) { model.playEpisode(item, details!!, e) }
                    }
                }
            }
        } else InstantScroll {
            Row(Modifier.fillMaxSize().overscan()) {
                Column(Modifier.width(300.dp)) {
                    PosterBox(poster, Modifier.width(170.dp))
                    Spacer(Modifier.height(14.dp))
                    Title(title)
                    Spacer(Modifier.height(6.dp))
                    FactsLine(meta, fontSize = 19.sp, gap = 12.dp)
                    Spacer(Modifier.height(12.dp))
                    SeriesStatus(detail, details) { d ->
                        d.plot?.let {
                            BasicText(
                                it,
                                maxLines = 7,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, lineHeight = 26.sp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(32.dp))
                Column(Modifier.weight(1f)) {
                    seasonRow()
                    if (seasons.size > 1) Spacer(Modifier.height(16.dp))
                    season?.let { s ->
                        val start = remember(s.number, focusId) { s.episodes.indexOfFirst { it.id == focusId }.coerceAtLeast(0) }
                        val listState = rememberLazyListState(initialFirstVisibleItemIndex = start)
                        LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(s.episodes, key = { _, e -> e.id }) { _, e ->
                                EpisodeRow(
                                    e,
                                    details?.name ?: item.name,
                                    progressOf[e.id],
                                    if (e.id == focusId) Modifier.focusRequester(episodeFocus) else Modifier
                                ) { model.playEpisode(item, details!!, e) }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    BasicText("OK: play  •  Back: all series", style = TextStyle(color = FluxMuted, fontSize = 20.sp))
                }
            }
        }
    }
}

/** While the series loads, or why it would not: else [content] with its details. */
@Composable
private fun SeriesStatus(detail: LibraryDetail.Series, details: SeriesDetails?, content: @Composable (SeriesDetails) -> Unit) {
    when (val load = detail.details) {
        Load.Loading -> BasicText("Loading the episodes…", style = TextStyle(color = FluxMuted, fontSize = 17.sp))
        is Load.Failed -> FailedText(load, fontSize = 17.sp, color = FluxOnSurface)
        is Load.Done -> if (load.value.seasons.isEmpty()) {
            BasicText("The provider lists no episodes for this series.", style = TextStyle(color = FluxMuted, fontSize = 17.sp))
        } else {
            details?.let { content(it) }
        }
    }
}

/** One episode: its number, title and length, and a bar for how much of it has been watched. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(episode: Episode, seriesName: String, entry: WatchEntry?, modifier: Modifier, onClick: () -> Unit) {
    val touch = LocalTouchUi.current
    var focused by remember { mutableStateOf(false) }
    val fraction = WatchRules.fraction(entry)
    val resumeAt = WatchRules.resumeAtMs(entry)
    Column(
        modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (focused) FluxAccent else FluxSurface.copy(alpha = 0.7f))
            .padding(horizontal = 16.dp, vertical = if (touch) 12.dp else 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A name that only repeats the series and numbers is left out: just "Episode N".
            val name = remember(episode.title, seriesName) { EpisodeTitles.shown(episode.title, seriesName, episode.number) }
            val numberStyle = TextStyle(color = if (focused) OnAccent else FluxAccent, fontSize = if (touch) 15.sp else 19.sp, fontWeight = FontWeight.Bold)
            if (name == null) {
                BasicText("Episode ${episode.number}", modifier = Modifier.weight(1f), maxLines = 1, style = numberStyle)
            } else {
                BasicText("E${episode.number}", modifier = Modifier.width(if (touch) 44.dp else 60.dp), style = numberStyle)
                BasicText(
                    name,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = if (focused) OnAccent else FluxOnSurface, fontSize = if (touch) 15.sp else 20.sp)
                )
            }
            val note = when {
                entry?.finished == true -> "Watched"
                resumeAt > 0 -> "Resume ${formatClock(resumeAt)}"
                else -> episode.durationSec?.let(::formatLength)
            }
            note?.let {
                Spacer(Modifier.width(12.dp))
                BasicText(it, style = TextStyle(color = if (focused) OnAccent else FluxMuted, fontSize = if (touch) 13.sp else 18.sp))
            }
        }
        if (fraction != null && entry?.finished != true) {
            Spacer(Modifier.height(8.dp))
            ProgressBar(fraction, Modifier)
        }
    }
}

// =====================================================================================================

/** 5 400 s as "1 h 30 min"; under an hour, "42 min". */
internal fun formatLength(seconds: Int): String {
    val minutes = (seconds + 30) / 60
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}

/** A place in a film: "1:02:05", or "12:34" under an hour. */
internal fun formatClock(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}
