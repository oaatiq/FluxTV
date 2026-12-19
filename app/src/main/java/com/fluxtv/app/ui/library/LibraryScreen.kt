package com.fluxtv.app.ui.library

import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.imageLoader
import coil.request.Disposable
import com.fluxtv.app.data.library.WatchEntry
import com.fluxtv.app.data.library.WatchRules
import com.fluxtv.app.data.xtream.Episode
import com.fluxtv.app.data.xtream.LanguageTags
import com.fluxtv.app.data.xtream.LibraryCategory
import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.MovieDetails
import com.fluxtv.app.data.xtream.SeriesDetails
import com.fluxtv.app.data.xtream.TaggedName
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.CategoryRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.FluxChip
import com.fluxtv.app.ui.components.FluxToggleRow
import com.fluxtv.app.ui.components.NetworkImage
import com.fluxtv.app.ui.components.TagBadge
import com.fluxtv.app.ui.components.TouchBackButton
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.easymode.InstantScroll
import com.fluxtv.app.ui.easymode.SearchField
import com.fluxtv.app.ui.easymode.TouchCategoryRow
import com.fluxtv.app.ui.easymode.TouchCategorySwitcher
import com.fluxtv.app.ui.easymode.TouchSize
import com.fluxtv.app.ui.easymode.WaitingDots
import com.fluxtv.app.ui.easymode.foldForSearch
import com.fluxtv.app.ui.easymode.neighborKeys
import com.fluxtv.app.ui.easymode.withoutSharedStart
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxPage
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.LocalTouchUi
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How long the remote rests on a category before the grid shows it, as the channel list previews. */
private const val PREVIEW_DELAY_MS = 300L

/** How long the remote rests on a poster before its page is read, for OK to open it without waiting. */
private const val PREFETCH_DELAY_MS = 400L

/**
 * The size a film's or series' page decodes its background at. It is shown faint, behind a dark
 * shade, so half the screen's width is plenty; at the picture's own size it could take up to 15 MB of
 * a TV box's memory on each page.
 */
private const val BACKDROP_WIDTH_PX = 960
private const val BACKDROP_HEIGHT_PX = 540

/** The TV grid's title under each poster: one line, the focused card's whole title being in the line below the grid. */
private val TV_TITLE_SIZE = 17.sp
private val TV_TITLE_GAP = 4.dp
private val TV_ROW_GAP = 14.dp
private val TV_COLUMN_GAP = 14.dp
private val TV_GRID_PADDING = 8.dp
private val TV_GRID_SIDE_PADDING = 6.dp

/**
 * How long the posters of a category shown have the line to themselves before those of the categories
 * above and below it are read ahead.
 */
private const val NEIGHBOUR_POSTERS_DELAY_MS = 700L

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
    val hiddenLanguages = state.settings.hiddenLanguages
    val gridOrder = state.settings.gridOrder
    val prefs = remember(hiddenLanguages, gridOrder) {
        BrowsePrefs(hiddenLanguages, GridOrder.named(gridOrder), vm::setHiddenLanguages, vm::setGridOrder)
    }
    when {
        playing != null -> VodPlayer(
            request = playing,
            model = model,
            httpClient = { vm.httpClient },
            userAgent = state.settings.effectiveUserAgent,
            maxVideoHeight = state.settings.maxVideoHeight,
            networkStatus = vm.networkStatus,
            networkReturns = vm.networkReturns,
            onLiveTv = vm::closeLibrary,
            onFullscreen = onFullscreen
        )
        detail is LibraryDetail.Movie -> MoviePage(detail, model, watched, lib.playlistId.orEmpty(), onBack = vm::libraryBack)
        detail is LibraryDetail.Series -> SeriesPage(detail, model, watched, lib.playlistId.orEmpty(), onBack = vm::libraryBack)
        else -> Browse(lib, model, watched, memory, prefs, onBack = vm::libraryBack)
    }
}

/** What the viewer chose for the grid, kept in the settings: languages left out, and the posters' order. */
private class BrowsePrefs(
    val hiddenLanguages: Set<String>,
    val order: GridOrder,
    val setHiddenLanguages: (Set<String>) -> Unit,
    val setOrder: (GridOrder) -> Unit
)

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

    /** The card the focus was on last in the grid, or null when it was on the categories. */
    var lastCardKey: String? = null
    /** Where the category's grid was when a search took its place: back there once it is cleared. */
    var beforeSearch: BeforeSearch? = null

    /** The list of languages was just closed: the focus goes back to its button. */
    var refocusLanguages = false

    /**
     * The phone's list of categories is open, in the grid's place: kept here so that Languages, opened
     * from it, comes back to it rather than to the grid.
     */
    var pickingCategory by mutableStateOf(false)

    /** The TV grid's posters, once it has been laid out: for reading the next categories' posters ahead. */
    var posterLayout: PosterLayout? = null

    /** The cards of a list too large to make at once ([MADE_AT_ONCE]), made away from the main thread. */
    var cards by mutableStateOf<MadeCards?>(null)
}

private class BeforeSearch(val listKey: String?, val cardKey: String?, val index: Int, val offset: Int)

/** How wide the TV grid's posters are decoded, in pixels, and how many show before it is scrolled. */
private data class PosterLayout(val widthPx: Int, val perScreen: Int)

// =====================================================================================================
// The grid
// =====================================================================================================

/** A card of the grid: a film or series of the provider's, or one from Continue watching. */
private class Card(
    val key: String,
    /** A series' id, for the mark of one with no episodes; null for a film. */
    val seriesId: String?,
    /** Under the poster: without the language label, and without the start a category's names share. */
    val title: String,
    /** The whole name without its label, for the line under the TV grid. */
    val fullTitle: String,
    /** The language label, when the heading above the grid does not already say it. */
    val badge: String?,
    val posterUrl: String?,
    val caption: String?,
    val progress: Float?,
    /** Reads its page ahead, the remote resting on it ([LibraryModel.prefetch]). */
    val prefetch: () -> Unit,
    val open: () -> Unit,
    /** Holding OK (a long press): Continue watching's way to the page rather than playing on. */
    val hold: (() -> Unit)? = null,
    /** What holding OK opens, for the hint under the grid. */
    val holdLabel: String? = null
)

@Composable
private fun Browse(lib: LibraryUiState, model: LibraryModel, watched: List<WatchEntry>, memory: BrowseMemory, prefs: BrowsePrefs, onBack: () -> Unit) {
    val touch = LocalTouchUi.current
    val kind = lib.kind
    val hidden = prefs.hiddenLanguages
    val allCategories = (lib.categories as? Load.Done)?.value.orEmpty()
    val categories = remember(allCategories, hidden) { allCategories.filterNot { LanguageTags.isHidden(it.name, hidden) } }
    val continueEntries = remember(watched, lib.playlistId, kind) {
        WatchRules.continueWatching(watched, lib.playlistId.orEmpty(), kind)
    }
    val entries = remember(categories, continueEntries.size) {
        buildList {
            if (continueEntries.isNotEmpty()) add(CategoryEntry(CONTINUE_KEY, "Continue watching", null, continueEntries.size))
            categories.forEach {
                val name = LanguageTags.split(it.name)
                add(CategoryEntry(it.id, name.rest, name.tag?.let(LanguageTags::badge), null))
            }
        }
    }
    // The languages there are to hide, the most used first, and those hidden already.
    val languages = remember(allCategories, hidden) {
        val found = LanguageTags.languagesIn(allCategories.map { it.name })
        found + hidden.filter { code -> found.none { it.first == code } }.sorted().map { it to 0 }
    }
    val searching = lib.results != null
    val shownKey = lib.categoryKey
    val shownCategory = categories.firstOrNull { it.id == shownKey }
    val heading = when {
        // No name has what was typed in it: those shown are close to it, which the heading says.
        searching && lib.resultsAreClose && lib.results is Load.Done -> TaggedName(null, "Close to “${lib.query.trim()}”")
        searching -> TaggedName(null, "Results for “${lib.query.trim()}”")
        shownKey == CONTINUE_KEY -> TaggedName(null, "Continue watching")
        shownCategory != null -> LanguageTags.split(shownCategory.name)
        else -> TaggedName(null, LibraryModel.noun(kind).replaceFirstChar { it.uppercase() })
    }
    val order = prefs.order

    // How far each film was watched, looked up once per change rather than once per card.
    val movieProgress = remember(watched, lib.playlistId) {
        watched.filter { it.playlistId == lib.playlistId && it.kind == WatchEntry.KIND_MOVIE }.associateBy { it.id }
    }
    val listKey = "${lib.kind}|${lib.results != null}|${lib.query.trim()}|$shownKey|$order"
    // What the grid shows: search results, Continue watching, or the category. Its cards are made once
    // when one of these changes, not again at every redraw of the screen. A category can hold
    // thousands of films, and making their cards (each name taken apart, put in order) held a TV box's
    // main thread for a moment at each category shown and on the way back from each page, while the
    // remote did nothing: those are made away from it, and kept with the grid's place while a page or
    // the player is over it, to be there at once on the way back ([BrowseMemory.cards]).
    val from = CardsFrom(lib.results, shownKey, continueEntries, lib.categories, lib.items, movieProgress, hidden, order, heading)
    val atOnce = remember(from, listKey) {
        if (from.unmade == null && from.count <= MADE_AT_ONCE) MadeCards(listKey, from, Load.Done(cardsFrom(from, model))) else null
    }
    val load: Load<List<Card>> = from.unmade ?: atOnce?.load ?: memory.cards
        // Being made again for the same list (a film watched since, the category updated): its cards
        // as they were meanwhile, rather than "Loading…" in their place and the focus lost.
        ?.takeIf { it.listKey == listKey }?.load ?: Load.Loading
    LaunchedEffect(from, listKey) {
        when {
            from.unmade != null || atOnce != null -> memory.cards = null
            memory.cards?.let { it.from == from && it.listKey == listKey } != true -> {
                val cards = withContext(Dispatchers.Default) { cardsFrom(from, model) { ensureActive() } }
                memory.cards = MadeCards(listKey, from, Load.Done(cards))
            }
        }
    }
    val emptySeries = model.emptySeries.collectAsStateWithLifecycle()

    // The first search of an account waits for its whole list to be read, once: say so, and how far.
    val loadingText = lib.indexing[kind]?.takeIf { searching }?.let { count ->
        "Reading the whole list of ${LibraryModel.noun(kind)} for search, once" + (if (count > 0) ": $count so far…" else "…")
    } ?: "Loading…"
    // The order applies to a category, not to what a search found (best first) or Continue watching.
    val orderShown = !searching && shownKey != CONTINUE_KEY && shownKey != null
    var languagesOpen by remember { mutableStateOf(false) }
    if (languagesOpen) {
        // In the grid's place rather than over it, where the remote's arrows would reach what is behind.
        LanguagesPanel(languages, hidden, prefs.setHiddenLanguages) {
            languagesOpen = false
            memory.refocusLanguages = true
        }
        return
    }
    val view = BrowseView(entries, heading, load, listKey, loadingText, orderShown, emptySeries)
    if (touch) {
        TouchBrowse(lib, model, view, memory, prefs, { languagesOpen = true }, onBack)
    } else {
        // The grid and lists jump to the focused card, as the channel list does: an animated scroll
        // trails behind the remote on a slow TV box.
        InstantScroll { TvBrowse(lib, model, view, memory, prefs) { languagesOpen = true } }
    }
}

/** What [Browse] works out for the TV's and the phone's layouts alike. */
private class BrowseView(
    val entries: List<CategoryEntry>,
    val heading: TaggedName,
    val load: Load<List<Card>>,
    val listKey: String,
    val loadingText: String,
    val orderShown: Boolean,
    val emptySeries: State<Set<String>>
)

private class CategoryEntry(val key: String, val name: String, val badge: String?, val count: Int?)

/**
 * How many cards are made there and then, as the screen is drawn: a search's (300 at most), Continue
 * watching, a small category. Made away from the main thread, they would show "Loading…" for a moment
 * in between, which only flickers; a larger list is worth the moment.
 */
private const val MADE_AT_ONCE = 300

/** What the grid's cards are made from: they are made again when one of these changes, and only then. */
private data class CardsFrom(
    val results: Load<List<LibraryItem>>?,
    val shownKey: String?,
    val continueEntries: List<WatchEntry>,
    val categories: Load<List<LibraryCategory>>,
    val items: Load<List<LibraryItem>>,
    val movieProgress: Map<String, WatchEntry>,
    val hidden: Set<String>,
    val order: GridOrder,
    val heading: TaggedName
) {
    /** What the grid shows when there are no cards to make: the list on its way, or what went wrong. */
    val unmade: Load<List<Card>>?
        get() {
            val source: Load<Any> = when {
                results != null -> results
                shownKey == CONTINUE_KEY -> return null
                categories is Load.Failed -> categories
                else -> items
            }
            return when (source) {
                is Load.Done -> null
                is Load.Failed -> source
                Load.Loading -> Load.Loading
            }
        }

    /** How many cards there are to make. */
    val count: Int
        get() = when {
            results != null -> (results as? Load.Done)?.value?.size ?: 0
            shownKey == CONTINUE_KEY -> continueEntries.size
            else -> (items as? Load.Done)?.value?.size ?: 0
        }
}

/** The cards made [from] what is shown, for the list [listKey] ([Browse]). */
private class MadeCards(val listKey: String, val from: CardsFrom, val load: Load.Done<List<Card>>)

/**
 * The grid's cards, once [from] has them to make ([CardsFrom.unmade] is null). [check]: between its
 * steps, to stop making a category's cards once another is shown.
 */
private fun cardsFrom(from: CardsFrom, model: LibraryModel, check: () -> Unit = {}): List<Card> {
    from.results?.let { return cardsOf((it as Load.Done).value, null, from.movieProgress, model) }
    if (from.shownKey == CONTINUE_KEY) return from.continueEntries.map { cardOf(it, model) }
    val shown = (from.items as Load.Done).value.filterNot { LanguageTags.isHidden(it.name, from.hidden) }
    check()
    val sorted = from.order.sort(shown)
    check()
    return cardsOf(sorted, from.heading, from.movieProgress, model)
}

/**
 * The cards of [items]. Under a category's [heading], the language label the heading already says is
 * not repeated on each poster, and the start all its names share with the heading goes, as in the
 * channel list ([withoutSharedStart]): "WWE Raw" and "WWE SmackDown" under "WWE" are "Raw" and "SmackDown".
 */
private fun cardsOf(items: List<LibraryItem>, heading: TaggedName?, movieProgress: Map<String, WatchEntry>, model: LibraryModel): List<Card> {
    val names = items.map { LanguageTags.split(it.name) }
    val rests = names.map { it.rest }
    val titles = if (heading == null) rests else withoutSharedStart(rests, heading.rest)
    return items.mapIndexed { i, item -> cardOf(item, names[i], titles[i], heading?.tag, movieProgress, model) }
}

private fun cardOf(
    item: LibraryItem,
    name: TaggedName,
    title: String,
    headingTag: String?,
    movieProgress: Map<String, WatchEntry>,
    model: LibraryModel
): Card {
    val entry = if (item.kind == LibraryKind.MOVIES) movieProgress[item.id] else null
    val caption = listOfNotNull(item.year?.toString(), item.rating?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) })
        .joinToString("  ·  ").ifEmpty { null }
    val badge = name.tag?.takeUnless { headingTag != null && it.equals(headingTag, ignoreCase = true) }?.let(LanguageTags::badge)
    return Card(
        key = "${item.kind}|${item.id}",
        seriesId = item.id.takeIf { item.kind == LibraryKind.SERIES },
        title = title,
        fullTitle = name.rest,
        badge = badge,
        posterUrl = item.posterUrl,
        caption = caption,
        progress = WatchRules.fraction(entry),
        prefetch = { model.prefetch(item) },
        open = { model.openItem(item) }
    )
}

/** A Continue watching card: OK plays on, holding OK opens the page. */
private fun cardOf(entry: WatchEntry, model: LibraryModel): Card {
    val name = LanguageTags.split(entry.title)
    val caption = if (entry.isEpisode) {
        val episodeName = entry.episodeTitle?.let { EpisodeTitles.shown(it, entry.title, entry.episode ?: 0) }
        "S${entry.season ?: 1} E${entry.episode ?: 0}" + (episodeName?.let { " · $it" } ?: "")
    } else {
        "Stopped at ${formatClock(entry.positionMs)}"
    }
    return Card(
        key = "w|${entry.kind}|${entry.id}",
        seriesId = entry.seriesId.takeIf { entry.isEpisode },
        title = name.rest,
        fullTitle = name.rest,
        badge = name.tag?.let(LanguageTags::badge),
        posterUrl = entry.posterUrl,
        caption = caption,
        progress = WatchRules.fraction(entry),
        prefetch = { model.prefetchWatched(entry) },
        open = { model.resumeWatched(entry) },
        hold = { model.openWatched(entry) },
        holdLabel = if (entry.isEpisode) "series page" else "film page"
    )
}

@Composable
private fun TvBrowse(
    lib: LibraryUiState,
    model: LibraryModel,
    view: BrowseView,
    memory: BrowseMemory,
    prefs: BrowsePrefs,
    openLanguages: () -> Unit
) {
    val entries = view.entries
    val load = view.load
    val categoryFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    val languagesFocus = remember { FocusRequester() }
    val jump = remember { PageJump() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    // The card the focus is on, for the line under the grid; null while it is elsewhere.
    var focusedCard by remember { mutableStateOf<Card?>(null) }
    // The keyboard's Search key was pressed: the focus goes to what is found, once it is there.
    var awaitingResults by remember { mutableStateOf(false) }
    val searching = lib.results != null

    // The category the remote rests on is shown, after a moment, as the channel list previews; not
    // while search results are shown, which passing over the categories must not replace (OK does).
    LaunchedEffect(focusedKey) {
        val key = focusedKey ?: return@LaunchedEffect
        if (lib.results != null || key == lib.categoryKey) return@LaunchedEffect
        delay(PREVIEW_DELAY_MS)
        model.selectCategory(key)
    }
    // The first posters of the categories below and above the one shown are read ahead, once its own
    // have had the line for a moment ([NEIGHBOUR_POSTERS_DELAY_MS]): moving to one of them then shows
    // its posters at once, rather than one after another. Those still on their way stop when another
    // category is shown, whose cards then read their own.
    val context = LocalContext.current
    val shownReady = load is Load.Done && !searching
    LaunchedEffect(lib.categoryKey, shownReady, entries, prefs) {
        val key = lib.categoryKey
        if (!shownReady || key == null) return@LaunchedEffect
        delay(NEIGHBOUR_POSTERS_DELAY_MS)
        val layout = memory.posterLayout ?: return@LaunchedEffect
        val at = entries.indexOfFirst { it.key == key }
        if (at < 0) return@LaunchedEffect
        val loader = context.imageLoader
        val reading = ArrayList<Disposable>()
        try {
            for (entry in listOfNotNull(entries.getOrNull(at + 1), entries.getOrNull(at - 1))) {
                val items = model.peekCategory(entry.key) ?: continue
                val urls = withContext(Dispatchers.Default) {
                    prefs.order.sort(items.filterNot { LanguageTags.isHidden(it.name, prefs.hiddenLanguages) })
                        .asSequence()
                        .mapNotNull { item -> item.posterUrl?.takeIf { it.isNotBlank() } }
                        .take(layout.perScreen)
                        .toList()
                }
                urls.forEach { reading += loader.enqueue(posterRequest(context, it, layout.widthPx)) }
            }
            awaitCancellation()
        } finally {
            reading.forEach { it.dispose() }
        }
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
    // After the Search key: the first of what was found, rather than the categories, where ▶ was
    // needed to reach them. Nothing found: the focus stays in the field, to type again.
    LaunchedEffect(awaitingResults, load) {
        if (!awaitingResults || !searching || load !is Load.Done) return@LaunchedEffect
        // Cleared only once done: clearing it first ended this effect at its first wait.
        if (load.value.isNotEmpty()) {
            repeat(10) {
                delay(50)
                if (runCatching { gridFocus.requestFocus() }.isSuccess) {
                    awaitingResults = false
                    return@LaunchedEffect
                }
            }
        }
        awaitingResults = false
    }
    // A search takes the grid's place, and Back (or emptying the field) gives it back: the focus goes
    // back where it was, the card in the grid or the category, rather than to the Movies tab, where
    // OK switched to films.
    val currentLoad by rememberUpdatedState(load)
    LaunchedEffect(searching) {
        if (searching) {
            if (memory.beforeSearch == null) {
                memory.beforeSearch = BeforeSearch(
                    memory.listKey, memory.lastCardKey, memory.grid.firstVisibleItemIndex, memory.grid.firstVisibleItemScrollOffset
                )
            }
            return@LaunchedEffect
        }
        val before = memory.beforeSearch ?: return@LaunchedEffect
        try {
            // The category's cards, once they are there; the grid scrolls back to where it was
            // ([TvPosterGrid]), then the card is sent the focus as a page jump's is.
            val cards = withTimeoutOrNull(3_000) { snapshotFlow { (currentLoad as? Load.Done)?.value }.filterNotNull().first() }
            delay(80)
            val index = cards?.indexOfFirst { it.key == before.cardKey } ?: -1
            if (index >= 0 && memory.grid.layoutInfo.visibleItemsInfo.any { it.index == index }) {
                jump.target.intValue = index
            } else {
                runCatching { categoryFocus.requestFocus() }
            }
        } finally {
            if (memory.beforeSearch === before) memory.beforeSearch = null
        }
    }
    LaunchedEffect(Unit) {
        if (!memory.refocusLanguages) return@LaunchedEffect
        memory.refocusLanguages = false
        delay(80)
        runCatching { languagesFocus.requestFocus() }
    }

    Column(Modifier.fillMaxSize().background(FluxPage).overscan()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindTabs(lib.kind, model, tabFocus)
            Spacer(Modifier.width(24.dp))
            LibrarySearchField(lib.query, LibraryModel.noun(lib.kind), model, Modifier.width(320.dp), onSubmitted = { awaitingResults = true })
            Spacer(Modifier.width(16.dp))
            LanguagesChip(prefs.hiddenLanguages, Modifier.focusRequester(languagesFocus), openLanguages)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // As wide as the channel list's on TV and more: a provider's long names ("RAMADANK
            // MAGHREBI 2026 رمضانك مغربي") go on to a second line rather than being cut.
            LazyColumn(
                state = memory.categories,
                modifier = Modifier.width(270.dp).fillMaxHeight().onPreviewKeyEvent { event ->
                    // ▶ lands on the first card of the top row, not on the one level with the category.
                    if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                    if ((load as? Load.Done)?.value.isNullOrEmpty()) return@onPreviewKeyEvent false
                    jump.target.intValue = firstOfTopRow(memory.grid)
                    true
                }
            ) {
                items(entries, key = { it.key }) { entry ->
                    val selected = entry.key == lib.categoryKey && lib.results == null
                    CategoryRow(
                        name = entry.name,
                        count = entry.count,
                        selected = selected,
                        badge = entry.badge,
                        maxLines = 2,
                        modifier = (if (selected || (lib.categoryKey == null && entry === entries.first())) Modifier.focusRequester(categoryFocus) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focusedKey = entry.key
                                    memory.lastCardKey = null
                                }
                            },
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
                GridHeading(view.heading, load, lib.updated && !searching) {
                    if (view.orderShown) OrderChip(prefs.order) { prefs.setOrder(prefs.order.next) }
                }
                Spacer(Modifier.height(6.dp))
                TvPosterGrid(
                    load = load,
                    model = model,
                    modifier = Modifier.weight(1f).onFocusChanged { if (!it.hasFocus) focusedCard = null },
                    firstFocus = gridFocus,
                    restoreFocus = restoreFocus,
                    emptyText = emptyText(lib),
                    memory = memory,
                    listKey = view.listKey,
                    loadingText = view.loadingText,
                    emptySeries = view.emptySeries,
                    jump = jump,
                    onFocused = { focusedCard = it }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        FocusLine(focusedCard)
    }
}

/**
 * Under the TV grid: the whole title of the card the focus is on, its label, year and rating, which
 * the one line under each poster has no room for; else what the keys do.
 */
@Composable
private fun FocusLine(card: Card?) {
    val hint = TextStyle(color = FluxMuted, fontSize = 18.sp)
    // At least as tall as before, and taller with the text: Large and Extra large cut it at 30 dp.
    Row(Modifier.fillMaxWidth().heightIn(min = 30.dp), verticalAlignment = Alignment.CenterVertically) {
        if (card == null) {
            BasicText("OK: open  •  ◀ ▶ ▲ ▼: move  •  Back: live TV", style = TextStyle(color = FluxMuted, fontSize = 20.sp))
            return@Row
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            card.badge?.let {
                TagBadge(it, fontSize = 15.sp)
                Spacer(Modifier.width(10.dp))
            }
            BasicText(
                card.fullTitle,
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxOnSurface, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            card.caption?.let {
                Spacer(Modifier.width(14.dp))
                BasicText(it, maxLines = 1, softWrap = false, style = hint)
            }
        }
        Spacer(Modifier.width(16.dp))
        BasicText(
            if (card.holdLabel != null) "OK: play on  •  Hold OK: ${card.holdLabel}" else "CH+ CH−: page",
            maxLines = 1,
            softWrap = false,
            style = hint
        )
    }
}

@Composable
private fun TouchBrowse(
    lib: LibraryUiState,
    model: LibraryModel,
    view: BrowseView,
    memory: BrowseMemory,
    prefs: BrowsePrefs,
    openLanguages: () -> Unit,
    onBack: () -> Unit
) {
    val entries = view.entries
    val key = lib.categoryKey
    if (memory.pickingCategory) {
        TouchCategoryPicker(
            entries = entries,
            current = key,
            backLabel = kindLabel(lib.kind),
            hiddenLanguages = prefs.hiddenLanguages.size,
            openLanguages = openLanguages,
            onPick = {
                memory.pickingCategory = false
                if (it != key) model.selectCategory(it)
            },
            onClose = { memory.pickingCategory = false }
        )
        return
    }
    val focusManager = LocalFocusManager.current
    // The category browsed, between the arrows to the one before and after it; tapping its name opens
    // the list of them all, with a search. Not while a search shows what it found instead. Also when
    // every category is hidden by its language: the list is where Languages is, to show them again.
    val switcher = lib.results == null && (entries.isNotEmpty() || prefs.hiddenLanguages.isNotEmpty())
    Column(Modifier.fillMaxSize().background(FluxPage).overscan()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TouchBackButton("Live TV", onClick = onBack)
            Spacer(Modifier.weight(1f))
            KindTabs(lib.kind, model, null)
        }
        Spacer(Modifier.height(10.dp))
        LibrarySearchField(lib.query, LibraryModel.noun(lib.kind), model, Modifier.fillMaxWidth())
        if (switcher) {
            Spacer(Modifier.height(10.dp))
            val current = entries.firstOrNull { it.key == key }
            val neighbors = remember(entries, key) {
                if (key == null) null to entries.firstOrNull()?.key else neighborKeys(entries.map { it.key }, key)
            }
            val nameOf = { other: String? -> entries.firstOrNull { it.key == other }?.let(::spokenName) }
            TouchCategorySwitcher(
                name = current?.name ?: "Choose a category",
                badge = current?.badge,
                // How many there are is on the line under it, once they are read.
                count = null,
                previous = nameOf(neighbors.first),
                next = nameOf(neighbors.second),
                onPrevious = { neighbors.first?.let(model::selectCategory) },
                onNext = { neighbors.second?.let(model::selectCategory) },
                onChoose = {
                    focusManager.clearFocus()
                    memory.pickingCategory = true
                }
            )
        }
        Spacer(Modifier.height(12.dp))
        GridHeading(
            // The switcher says the category already: under it, only how many it holds.
            title = if (switcher) null else view.heading,
            load = view.load,
            updated = lib.updated && lib.results == null,
            countWords = { countOf(it, lib.kind) }
        ) {
            if (view.orderShown) TouchChip(prefs.order.label, false) { prefs.setOrder(prefs.order.next) }
        }
        Spacer(Modifier.height(8.dp))
        TouchPosterGrid(view.load, model, Modifier.weight(1f), emptyText(lib), memory, view.listKey, view.loadingText, view.emptySeries)
    }
}

/**
 * The phone's list of the categories of films or series, in the grid's place: a search through their
 * names at its top, as the channels' list of categories has, and Languages first, to show or hide
 * those of a language. A provider can have hundreds of categories, which a row of chips to swipe
 * through hid but for the first few. Tapping one shows what it holds; Back, or the arrow at the top,
 * goes back to the grid as it was.
 */
@Composable
private fun TouchCategoryPicker(
    entries: List<CategoryEntry>,
    current: String?,
    backLabel: String,
    hiddenLanguages: Int,
    openLanguages: () -> Unit,
    onPick: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)
    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val wanted = query.trim()
    // Each name folded for search once, not again at each letter typed.
    val folded = remember(entries) { entries.map { foldForSearch(spokenName(it)) } }
    val shown = remember(entries, folded, wanted) {
        if (wanted.isEmpty()) entries else foldForSearch(wanted).let { q -> entries.filterIndexed { i, _ -> folded[i].contains(q) } }
    }
    val unfiltered = wanted.isEmpty()
    // Opened at the category browsed, with the one before it above it (Languages, before the first).
    val listState = remember(unfiltered) {
        LazyListState(if (unfiltered) entries.indexOfFirst { it.key == current }.coerceAtLeast(0) else 0)
    }
    Column(Modifier.fillMaxSize().background(FluxPage).overscan()) {
        TouchBackButton(backLabel, onClick = onClose)
        Spacer(Modifier.height(8.dp))
        BasicText("Categories", style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(10.dp))
        SearchField(
            value = query,
            onValueChange = { query = it },
            onFocusChange = {},
            modifier = Modifier.fillMaxWidth(),
            height = TouchSize.search,
            textSize = TouchSize.searchText,
            iconSize = TouchSize.searchIcon,
            placeholder = "Search categories"
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 4.dp)
        ) {
            if (unfiltered) {
                item(key = "\u0000languages") {
                    Box(Modifier.padding(vertical = 4.dp)) {
                        TouchChip(if (hiddenLanguages == 0) "Languages" else "Languages · $hiddenLanguages hidden", false) {
                            focusManager.clearFocus()
                            openLanguages()
                        }
                    }
                }
            }
            items(shown, key = { it.key }) { entry ->
                TouchCategoryRow(entry.name, entry.badge, entry.count, isCurrent = entry.key == current) {
                    focusManager.clearFocus()
                    onPick(entry.key)
                }
            }
            if (shown.isEmpty()) {
                item(key = "\u0000none") {
                    BasicText(
                        when {
                            !unfiltered -> "No category matches “$wanted”"
                            hiddenLanguages > 0 -> "Every category is of a language hidden: Languages shows them again."
                            else -> "No categories"
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = TextStyle(color = FluxMuted, fontSize = 16.sp)
                    )
                }
            }
        }
    }
}

/** A category's name as it is read out and searched: with its language label first, "FR · Action". */
private fun spokenName(entry: CategoryEntry): String = entry.badge?.let { "$it · ${entry.name}" } ?: entry.name

/** Movies or Series, as their tabs say. */
private fun kindLabel(kind: LibraryKind): String = if (kind == LibraryKind.MOVIES) "Movies" else "Series"

/** How many films or series, in words: "1 film", "120 films", "8 series". */
private fun countOf(count: Int, kind: LibraryKind): String =
    if (kind == LibraryKind.MOVIES && count == 1) "1 film" else "$count ${LibraryModel.noun(kind)}"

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

/** Opens the list of languages to show or hide; says how many are hidden. */
@Composable
private fun LanguagesChip(hidden: Set<String>, modifier: Modifier, onClick: () -> Unit) {
    FluxChip(if (hidden.isEmpty()) "Languages" else "Languages · ${hidden.size} hidden", selected = false, modifier = modifier, onClick = onClick)
}

/** The order of a category's posters: each press goes on to the next one. */
@Composable
private fun OrderChip(order: GridOrder, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (focused) FluxAccent else FluxSurfaceVariant)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
            .padding(horizontal = 16.dp, vertical = 5.dp)
    ) {
        BasicText(
            "Order: ${order.label}",
            maxLines = 1,
            softWrap = false,
            style = TextStyle(color = if (focused) FluxOnAccent else FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/**
 * The grid's title and how many it shows; [updated]: what a category held before was just replaced by
 * what the provider says it holds now, which differs (see [LibraryUiState.updated]). [end]: at the
 * right of the line (the order). With no [title] (the phone's category switcher above says it), only
 * how many, in words ([countWords]).
 */
@Composable
private fun GridHeading(
    title: TaggedName?,
    load: Load<List<Card>>,
    updated: Boolean,
    countWords: (Int) -> String = { it.toString() },
    end: @Composable () -> Unit = {}
) {
    val touch = LocalTouchUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (title != null) {
                title.tag?.let {
                    TagBadge(LanguageTags.badge(it), fontSize = if (touch) 13.sp else 16.sp)
                    Spacer(Modifier.width(10.dp))
                }
                BasicText(
                    title.rest,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 20.sp else 24.sp, fontWeight = FontWeight.Bold)
                )
            }
            (load as? Load.Done)?.value?.size?.let { count ->
                if (title != null) {
                    Spacer(Modifier.width(12.dp))
                    BasicText(count.toString(), style = TextStyle(color = FluxMuted, fontSize = if (touch) 14.sp else 20.sp))
                } else {
                    BasicText(
                        countWords(count),
                        style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 16.sp else 20.sp, fontWeight = FontWeight.SemiBold)
                    )
                }
            }
            if (updated) {
                Spacer(Modifier.width(12.dp))
                BasicText(
                    "Updated",
                    style = TextStyle(color = FluxAccent, fontSize = if (touch) 14.sp else 20.sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        end()
    }
}

/** Where a page jump is to put the focus, once the card is in the grid; -1 for none. */
/** A card the focus is sent to once it is composed: a page away (CH+ CH−), or the top row's first. */
private class PageJump {
    val target = mutableIntStateOf(-1)
    val focus = FocusRequester()
}

/** The first card of the first row shown whole. */
private fun firstOfTopRow(grid: LazyGridState): Int =
    grid.layoutInfo.visibleItemsInfo.firstOrNull { it.column == 0 && it.offset.y >= 0 }?.index ?: grid.firstVisibleItemIndex

/**
 * Scrolls the TV grid a whole row at a time, so the rows shown are always whole: Compose's own way
 * brought the card's edge to the grid's, past the padding, which cut the focused title and showed a
 * strip of the row before. It goes by the card's middle, which the focus's zoom does not move.
 */
@OptIn(ExperimentalFoundationApi::class)
private class RowScroll(private val paddingPx: Float, private val cardPx: Float) : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = snap()

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val middle = offset + size / 2
        val highest = paddingPx + cardPx / 2
        val lowest = containerSize - paddingPx - cardPx / 2
        return when {
            middle < highest - 1 -> middle - highest
            middle > lowest + 1 -> middle - lowest
            else -> 0f
        }
    }
}

/**
 * The TV's grid: posters sized so that two rows show whole, whatever the screen (the MiTV's 961 by
 * 541 dp showed one row of three, so a category of 769 series took some 257 presses of ▼). CH+ and
 * CH− (Page up and Page down) jump a page. The focus is drawn without composing the card again
 * ([TvPosterCard]), and a poster is decoded at the size it is shown at: on a slow box each ▼
 * composed a row in the frame it scrolled in, and more than half the frames came late.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvPosterGrid(
    load: Load<List<Card>>,
    model: LibraryModel,
    modifier: Modifier,
    firstFocus: FocusRequester,
    restoreFocus: FocusRequester,
    emptyText: String,
    memory: BrowseMemory,
    listKey: String,
    loadingText: String,
    emptySeries: State<Set<String>>,
    jump: PageJump,
    onFocused: (Card) -> Unit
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
            // Another list starts at its top; the same one, back from a page, where it was; the
            // category a search took the place of, where it was then.
            LaunchedEffect(listKey) {
                if (memory.listKey != listKey) {
                    val before = memory.listKey
                    memory.listKey = listKey
                    val saved = memory.beforeSearch?.takeIf { it.listKey == listKey }
                    when {
                        saved != null -> memory.grid.scrollToItem(saved.index, saved.offset)
                        before != null -> memory.grid.scrollToItem(0)
                    }
                }
            }
            val scope = rememberCoroutineScope()
            val focusedIndex = remember { intArrayOf(0) }
            val measurer = rememberTextMeasurer(cacheSize = 1)
            BoxWithConstraints(modifier.fillMaxWidth()) {
                // Worked out in pixels, so that two rows fill the height exactly and scroll whole.
                val density = LocalDensity.current
                val sizes = remember(constraints.maxHeight, density) {
                    with(density) {
                        val title = measurer.measure("Ag", TextStyle(fontSize = TV_TITLE_SIZE, fontWeight = FontWeight.SemiBold), maxLines = 1).size.height
                        val padding = TV_GRID_PADDING.roundToPx()
                        val poster = ((constraints.maxHeight - padding * 2 - TV_ROW_GAP.roundToPx() - (TV_TITLE_GAP.roundToPx() + title) * 2) / 2)
                            .coerceIn(120.dp.roundToPx(), 300.dp.roundToPx())
                        GridSizes(poster.toDp(), poster * 2 / 3, title.toDp(), RowScroll(padding.toFloat(), (poster + TV_TITLE_GAP.roundToPx() + title).toFloat()))
                    }
                }
                val posterWidth = with(density) { sizes.posterWidthPx.toDp() }
                // As many columns as GridCells.FixedSize fits, two rows of them on screen.
                val layout = remember(constraints.maxWidth, sizes, density) {
                    with(density) {
                        val gap = TV_COLUMN_GAP.roundToPx()
                        val columns = (constraints.maxWidth - (TV_GRID_SIDE_PADDING * 2).roundToPx() + gap) / (sizes.posterWidthPx + gap)
                        PosterLayout(sizes.posterWidthPx, columns.coerceAtLeast(1) * 2)
                    }
                }
                SideEffect { memory.posterLayout = layout }
                CompositionLocalProvider(LocalBringIntoViewSpec provides sizes.scroll) {
                    LazyVerticalGrid(
                        columns = GridCells.FixedSize(posterWidth),
                        state = memory.grid,
                        modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val down = when (event.key) {
                                Key.ChannelDown, Key.PageDown -> true
                                Key.ChannelUp, Key.PageUp -> false
                                else -> return@onPreviewKeyEvent false
                            }
                            val info = memory.grid.layoutInfo
                            val columns = (info.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1
                            val rowHeight = (info.visibleItemsInfo.firstOrNull()?.size?.height ?: 1) + info.mainAxisItemSpacing
                            val rows = ((info.viewportEndOffset - info.viewportStartOffset) / rowHeight.coerceAtLeast(1)).coerceAtLeast(1)
                            val target = pageJumpTarget(focusedIndex[0], cards.size, columns, rows, down)
                            if (target != focusedIndex[0]) {
                                jump.target.intValue = target
                                scope.launch { memory.grid.scrollToItem(target - target % columns) }
                            }
                            true
                        },
                        contentPadding = PaddingValues(vertical = TV_GRID_PADDING, horizontal = TV_GRID_SIDE_PADDING),
                        horizontalArrangement = Arrangement.spacedBy(TV_COLUMN_GAP),
                        verticalArrangement = Arrangement.spacedBy(TV_ROW_GAP)
                    ) {
                        itemsIndexed(cards, key = { _, card -> card.key }) { index, card ->
                            val isJumpTarget by remember(index) { derivedStateOf { jump.target.intValue == index } }
                            if (isJumpTarget) {
                                LaunchedEffect(Unit) {
                                    runCatching { jump.focus.requestFocus() }
                                    jump.target.intValue = -1
                                }
                            }
                            TvPosterCard(
                                card,
                                scope = scope,
                                empty = emptySeries,
                                posterHeight = sizes.posterHeight,
                                posterPx = sizes.posterWidthPx,
                                titleHeight = sizes.titleHeight,
                                modifier = Modifier
                                    .then(if (card === cards.first()) Modifier.focusRequester(firstFocus) else Modifier)
                                    .then(if (card.key == memory.openedKey) Modifier.focusRequester(restoreFocus) else Modifier)
                                    .then(if (isJumpTarget) Modifier.focusRequester(jump.focus) else Modifier),
                                onFocused = {
                                    focusedIndex[0] = index
                                    memory.lastCardKey = card.key
                                    onFocused(card)
                                },
                                onOpen = { memory.openedKey = card.key }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private class GridSizes(val posterHeight: Dp, val posterWidthPx: Int, val titleHeight: Dp, val scroll: BringIntoViewSpec)

/** Whether a card has the focus, the read of its page waiting for the remote to rest on it, and OK held on it. */
private class CardFocus {
    val focused = mutableStateOf(false)
    var prefetch: Job? = null
    private var okDownAt = 0L

    /**
     * OK on a card that has a second action (Continue watching): let go at once, [open]; held, [hold].
     * Compose 1.7's combinedClickable knows a held key from a tap only on a touch screen. Both act on
     * letting go, so the page that opens does not get the rest of the hold (its repeats and its
     * release pressed the episode the page puts the focus on).
     */
    fun onOk(event: KeyEvent, open: () -> Unit, hold: () -> Unit): Boolean {
        if (event.key !in OK_KEYS) return false
        when (event.type) {
            KeyEventType.KeyDown -> if (event.nativeKeyEvent.repeatCount == 0) okDownAt = SystemClock.uptimeMillis()
            KeyEventType.KeyUp -> {
                val since = okDownAt
                okDownAt = 0L
                // A release whose press this card never saw (the OK that opened the list) does nothing.
                if (since != 0L) {
                    if (SystemClock.uptimeMillis() - since >= ViewConfiguration.getLongPressTimeout()) hold() else open()
                }
            }
        }
        return true
    }
}

private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA)

/**
 * A poster on the TV, with its language badge, its bar, and one line of title under it. The focus
 * (scale, frame, title colour) is read only where it is drawn, so moving it draws the two cards again
 * without composing them; the page is read ahead the same way, without an effect per card, in the
 * grid's [scope] rather than one of each card's own. A read ahead still waiting when the focus leaves
 * is cancelled then.
 */
@Composable
private fun TvPosterCard(
    card: Card,
    scope: CoroutineScope,
    empty: State<Set<String>>,
    posterHeight: Dp,
    posterPx: Int,
    titleHeight: Dp,
    modifier: Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit
) {
    val state = remember { CardFocus() }
    val isEmpty by remember(card.seriesId) { derivedStateOf { card.seriesId != null && card.seriesId in empty.value } }
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .onFocusChanged { f ->
                if (f.isFocused == state.focused.value) return@onFocusChanged
                state.focused.value = f.isFocused
                state.prefetch?.cancel()
                if (f.isFocused) {
                    onFocused()
                    state.prefetch = scope.launch {
                        delay(PREFETCH_DELAY_MS)
                        card.prefetch()
                    }
                }
            }
            .graphicsLayer {
                val scale = if (state.focused.value) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            .then(
                card.hold?.let { hold ->
                    Modifier.onPreviewKeyEvent { event -> state.onOk(event, { onOpen(); card.open() }, { onOpen(); hold() }) }
                } ?: Modifier
            )
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = {
                    onOpen()
                    card.open()
                }
            )
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(posterHeight)
                .clip(shape)
                .background(FluxSurfaceVariant)
                .drawWithContent {
                    drawContent()
                    if (state.focused.value) {
                        val stroke = 3.dp.toPx()
                        drawRoundRect(
                            FluxFocus,
                            topLeft = Offset(stroke / 2, stroke / 2),
                            size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = CornerRadius(8.dp.toPx() - stroke / 2),
                            style = Stroke(stroke)
                        )
                    }
                }
        ) {
            if (card.posterUrl.isNullOrBlank()) {
                BasicText(
                    card.title,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                )
            } else {
                Poster(card.posterUrl, Modifier.fillMaxSize().then(if (isEmpty) Modifier.graphicsLayer { alpha = 0.35f } else Modifier), widthPx = posterPx)
            }
            card.badge?.let { TagBadge(it, Modifier.align(Alignment.TopStart).padding(5.dp), fontSize = 12.sp) }
            if (isEmpty) NoEpisodesMark(Modifier.align(Alignment.BottomCenter).padding(6.dp))
            card.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter).padding(5.dp)) }
        }
        Spacer(Modifier.height(TV_TITLE_GAP))
        BasicText(
            card.title,
            modifier = Modifier.height(titleHeight),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontSize = TV_TITLE_SIZE, fontWeight = FontWeight.SemiBold),
            color = { if (state.focused.value) FluxAccent else FluxOnSurface }
        )
    }
}

/** Over the poster of a series the provider lists no episodes for, learnt as its page was read. */
@Composable
private fun NoEpisodesMark(modifier: Modifier) {
    BasicText(
        "No episodes",
        modifier = modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xE60B1220)).padding(horizontal = 6.dp, vertical = 2.dp),
        maxLines = 1,
        softWrap = false,
        style = TextStyle(color = FluxOnSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    )
}

/** The phone's grid: posters with two lines of title and the year and rating under them. */
@Composable
private fun TouchPosterGrid(
    load: Load<List<Card>>,
    model: LibraryModel,
    modifier: Modifier,
    emptyText: String,
    memory: BrowseMemory,
    listKey: String,
    loadingText: String,
    emptySeries: State<Set<String>>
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
            // Another list starts at its top; the same one, back from a page, where it was.
            LaunchedEffect(listKey) {
                if (memory.listKey != listKey) {
                    val before = memory.listKey
                    memory.listKey = listKey
                    if (before != null) memory.grid.scrollToItem(0)
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(116.dp),
                state = memory.grid,
                modifier = modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 16.dp, top = 6.dp, start = 6.dp, end = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(cards, key = { it.key }) { card ->
                    TouchPosterCard(card, emptySeries, onOpen = { memory.openedKey = card.key })
                }
            }
        }
    }
}

/** A poster on a phone, its title on up to two lines and the year and rating under it. Holding it opens Continue watching's page. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TouchPosterCard(card: Card, empty: State<Set<String>>, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val isEmpty by remember(card.seriesId) { derivedStateOf { card.seriesId != null && card.seriesId in empty.value } }
    Column(
        Modifier
            .clip(shape)
            .combinedClickable(
                role = Role.Button,
                onLongClick = card.hold?.let { hold -> { onOpen(); hold() } },
                onLongClickLabel = card.holdLabel?.let { "Open the $it" },
                onClick = {
                    onOpen()
                    card.open()
                }
            )
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(FluxSurfaceVariant)) {
            if (card.posterUrl.isNullOrBlank()) {
                BasicText(
                    card.title,
                    modifier = Modifier.align(Alignment.Center).padding(10.dp),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                )
            } else {
                Poster(card.posterUrl, Modifier.fillMaxSize().then(if (isEmpty) Modifier.graphicsLayer { alpha = 0.35f } else Modifier))
            }
            card.badge?.let { TagBadge(it, Modifier.align(Alignment.TopStart).padding(5.dp), fontSize = 11.sp) }
            if (isEmpty) NoEpisodesMark(Modifier.align(Alignment.BottomCenter).padding(6.dp))
            card.progress?.let { ProgressBar(it, Modifier.align(Alignment.BottomCenter).padding(6.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            card.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        )
        card.caption?.let {
            BasicText(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = FluxMuted, fontSize = 13.sp))
        }
    }
}

/** A poster or a picture, decoded at the size it is shown at rather than the provider's full size ([posterRequest]). */
@Composable
private fun Poster(
    url: String?,
    modifier: Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    widthPx: Int = 360,
    heightPx: Int = widthPx * 3 / 2
) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val request = remember(url, widthPx, heightPx) { posterRequest(context, url, widthPx, heightPx) }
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
            style = TextStyle(color = if (selected) FluxOnAccent else FluxOnSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/**
 * The languages providers label their films, series and categories with, each shown or hidden: a
 * provider lists the same series once per language ("|IT| The Crown", "|FR| The Crown"), and the
 * ones not wanted crowded the grid and the search. Kept in the settings; Back closes it.
 */
@Composable
private fun LanguagesPanel(languages: List<Pair<String, Int>>, hidden: Set<String>, setHidden: (Set<String>) -> Unit, onClose: () -> Unit) {
    val touch = LocalTouchUi.current
    val first = remember { FocusRequester() }
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        if (!touch) {
            delay(80)
            runCatching { first.requestFocus() }
        }
    }
    Box(Modifier.fillMaxSize().background(FluxPage), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .then(if (touch) Modifier.fillMaxSize() else Modifier.width(680.dp).fillMaxHeight())
                .overscan()
        ) {
            if (touch) {
                TouchBackButton("Done", onClick = onClose)
                Spacer(Modifier.height(8.dp))
            }
            BasicText("Languages", style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 22.sp else 28.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(6.dp))
            BasicText(
                "The films, series and categories of a language turned off are left out, in the lists and in search.",
                style = TextStyle(color = FluxMuted, fontSize = if (touch) 15.sp else 18.sp)
            )
            Spacer(Modifier.height(14.dp))
            if (languages.isEmpty()) {
                BasicText(
                    "This provider does not label its categories with languages.",
                    style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 16.sp else 20.sp)
                )
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(languages, key = { _, it -> it.first }) { index, (code, count) ->
                    FluxToggleRow(
                        label = languageLabel(code) + if (count > 0) "  ·  $count ${if (count == 1) "category" else "categories"}" else "",
                        checked = code !in hidden,
                        focusRequester = if (index == 0) first else null,
                        onToggle = { on -> setHidden(if (on) hidden - code else hidden + code) }
                    )
                }
            }
            if (!touch) {
                Spacer(Modifier.height(8.dp))
                BasicText("OK: show or hide  •  Back: done", style = TextStyle(color = FluxMuted, fontSize = 18.sp))
            }
        }
    }
}

/** The language a label stands for, named when it is a well-known language's code: "French (FR)". */
private fun languageLabel(code: String): String {
    if (code == "MULTI") return "Several languages (MULTI)"
    if (code !in KNOWN_LANGUAGES) return code
    val name = Locale(code.lowercase(Locale.ROOT)).getDisplayLanguage(Locale.ENGLISH)
    return if (name.isBlank() || name.equals(code, ignoreCase = true)) code else "$name ($code)"
}

/**
 * Codes that are a language's whatever the provider meant: "UK", "US", "IN" or "LAT" (a country or a
 * region) stay as they are written rather than be named wrongly.
 */
private val KNOWN_LANGUAGES = setOf(
    "AR", "BG", "CS", "DA", "DE", "EL", "EN", "ES", "FA", "FI", "FR", "HE", "HI", "HR", "HU", "IT", "JA", "KO",
    "KU", "NL", "NO", "PL", "PT", "RO", "RU", "SK", "SQ", "SR", "SV", "TH", "TR", "UR", "VI", "ZH"
)

/**
 * Search through the whole catalogue: typing pauses, or the keyboard's Search key, and it searches.
 * On a remote, ▲ ▼ leave the field, as Settings' fields do; after the Search key, [onSubmitted] (the
 * focus goes to what is found).
 */
@Composable
private fun LibrarySearchField(query: String, noun: String, model: LibraryModel, modifier: Modifier, onSubmitted: () -> Unit = {}) {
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
            // A phone puts the keyboard away; a remote moves on to what is found, once it is there.
            if (touch) focusManager.clearFocus() else onSubmitted()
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
                    ClearSearchButton { model.setQuery("") }
                }
            }
        }
    )
}

/**
 * The ✕ that empties the search, at the end of its field. When a remote's arrows land on it, it is
 * filled and outlined as every focused control is (REQ-SEN-015): before, the focus on it hardly
 * showed, and OK there seemed to do nothing.
 */
@Composable
private fun ClearSearchButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(36.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (focused) FluxAccent else Color.Transparent)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            Icons.Filled.Close,
            contentDescription = "Clear the search",
            modifier = Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(if (focused) FluxOnAccent else FluxMuted)
        )
    }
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
    Box(Modifier.fillMaxSize().background(FluxPage)) {
        Poster(backdropUrl ?: posterUrl, Modifier.fillMaxSize().graphicsLayer { alpha = 0.25f }, widthPx = BACKDROP_WIDTH_PX, heightPx = BACKDROP_HEIGHT_PX)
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

    Box(Modifier.fillMaxSize().background(FluxPage)) {
        Poster(details?.backdropUrl ?: poster, Modifier.fillMaxSize().graphicsLayer { alpha = 0.2f }, widthPx = BACKDROP_WIDTH_PX, heightPx = BACKDROP_HEIGHT_PX)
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
            val numberStyle = TextStyle(color = if (focused) FluxOnAccent else FluxAccent, fontSize = if (touch) 15.sp else 19.sp, fontWeight = FontWeight.Bold)
            if (name == null) {
                BasicText("Episode ${episode.number}", modifier = Modifier.weight(1f), maxLines = 1, style = numberStyle)
            } else {
                BasicText("E${episode.number}", modifier = Modifier.width(if (touch) 44.dp else 60.dp), style = numberStyle)
                BasicText(
                    name,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = if (focused) FluxOnAccent else FluxOnSurface, fontSize = if (touch) 15.sp else 20.sp)
                )
            }
            val note = when {
                entry?.finished == true -> "Watched"
                resumeAt > 0 -> "Resume ${formatClock(resumeAt)}"
                else -> episode.durationSec?.let(::formatLength)
            }
            note?.let {
                Spacer(Modifier.width(12.dp))
                BasicText(it, style = TextStyle(color = if (focused) FluxOnAccent else FluxMuted, fontSize = if (touch) 13.sp else 18.sp))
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
