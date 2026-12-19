package com.fluxtv.app.ui.library

import com.fluxtv.app.AppName
import com.fluxtv.app.data.library.WatchEntry
import com.fluxtv.app.data.library.WatchProgressStore
import com.fluxtv.app.data.library.WatchRules
import com.fluxtv.app.data.xtream.CallCanceller
import com.fluxtv.app.data.xtream.CatalogueIndex
import com.fluxtv.app.data.xtream.CatalogueStore
import com.fluxtv.app.data.xtream.Episode
import com.fluxtv.app.data.xtream.LanguageTags
import com.fluxtv.app.data.xtream.LibraryCategory
import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.LibraryProblem
import com.fluxtv.app.data.xtream.LibraryResult
import com.fluxtv.app.data.xtream.MovieDetails
import com.fluxtv.app.data.xtream.Saved
import com.fluxtv.app.data.xtream.SeriesDetails
import com.fluxtv.app.data.xtream.XtreamLibrary
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.playback.NetworkStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

/** Something read from the provider: still on its way, there, or not to be had, with why. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
    /**
     * [healing]: what failed passes by itself (no connection, the provider's server busy), and it is
     * being tried again without anyone pressing anything; it shows the moment it comes.
     */
    data class Failed(val message: String, val healing: Boolean = false) : Load<Nothing>
}

/**
 * A search that found everything there was to find: fewer than [XtreamLibrary.SEARCH_LIMIT] films or
 * series, so the whole catalogue was read. A search for more of the same words is in [items].
 */
data class CompleteSearch(val kind: LibraryKind, val key: String, val items: List<LibraryItem>)

/** The category key of Continue watching, ahead of the provider's own categories. */
const val CONTINUE_KEY = "\u0000continue"

/** The page of a film or a series, over the grid. */
sealed interface LibraryDetail {
    val item: LibraryItem

    data class Movie(override val item: LibraryItem, val details: Load<MovieDetails>) : LibraryDetail

    /**
     * [season]: the season shown. [focusEpisodeId]: the episode to put the focus on, the one to watch
     * next when the series was opened from Continue watching.
     */
    data class Series(
        override val item: LibraryItem,
        val details: Load<SeriesDetails>,
        val season: Int? = null,
        val focusEpisodeId: String? = null
    ) : LibraryDetail
}

/**
 * One film or episode to play: its address and what the player and Continue watching say about it.
 * An episode knows its series, for Continue watching to open the series on it.
 */
data class Playable(
    val kind: String,
    val id: String,
    val url: String,
    val title: String,
    /** Under the title: "S1 E2 · The episode", or nothing for a film. */
    val subtitle: String?,
    val posterUrl: String?,
    val extension: String?,
    val seriesId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null
)

/** What the player plays: [queue] from [startIndex], the first at [startPositionMs]. */
data class PlayRequest(val queue: List<Playable>, val startIndex: Int, val startPositionMs: Long) {
    /** Told apart from the same queue asked for again, so the player starts over. */
    val token: Long = System.nanoTime()
}

data class LibraryUiState(
    val kind: LibraryKind = LibraryKind.MOVIES,
    val playlistId: String? = null,
    val categories: Load<List<LibraryCategory>> = Load.Loading,
    /** The category shown: [CONTINUE_KEY] or one of [categories]' ids. */
    val categoryKey: String? = null,
    val items: Load<List<LibraryItem>> = Load.Loading,
    /** What is typed in the search field. */
    val query: String = "",
    /** What a search found: null while nothing is searched for. */
    val results: Load<List<LibraryItem>>? = null,
    /**
     * [results] holds no name with [query] in it, only names close to it, as for a word typed with a
     * letter wrong ([CatalogueIndex.searchClose]): said above them.
     */
    val resultsAreClose: Boolean = false,
    val detail: LibraryDetail? = null,
    val playing: PlayRequest? = null,
    /**
     * The category shown was just replaced by what the provider answers for it now, which differs
     * from the copy kept from before that was shown meanwhile: said for a few seconds.
     */
    val updated: Boolean = false,
    /**
     * Films or series whose whole list is being read for search ([CatalogueIndex]), with how many so
     * far: a search waits for it the first time.
     */
    val indexing: Map<LibraryKind, Int> = emptyMap()
)

/**
 * Movies and Series: the provider's catalogue, a film's or a series' page, and what plays. Lives as
 * long as the app's view model; the catalogue read is kept for a while, so going back and forth
 * between categories, or leaving Movies and coming back, does not ask the provider again.
 *
 * A read nobody wants any more (another category or search asked for, Back, Movies left) stops its
 * requests at once ([CallCanceller]). A search that only adds to the words of one that found
 * everything there was is looked for in what that one found, without the provider: typing a title
 * letter by letter read the whole catalogue again at each pause.
 *
 * A read that fails for a reason that passes (no connection, the Wi-Fi gone for a moment, the
 * provider's server busy) is tried again by itself, as live TV's channels are ([healing]): a Wi-Fi
 * that dropped used to leave "could not be reached" on screen, and a series' page with no episodes
 * and nothing to press, until someone went back and in again.
 *
 * A large provider is slow: on an account with thousands of series, a search took over 20 seconds
 * (it read the whole list each time), a category 8 to 12, a series' episodes 10 to 16. So, with a
 * [CatalogueStore]:
 * - the whole list is read once a day into an index on the box ([CatalogueIndex]), and searched there
 *   as the viewer types; until there is one, the provider is searched as before;
 * - the categories, what each holds and the pages read are kept on the box: shown at once the next
 *   time, from that copy (or from the index, for a category not opened before), while the provider is
 *   asked again in the background; what changed is shown when it answers ([LibraryUiState.updated]);
 * - the page of the poster the remote rests on is read before OK is pressed ([prefetch]);
 * - after a first sign-in, with nothing asked for yet, the categories of films and series are read
 *   in the background ([prefetchAll]), so Movies and Series open on them at once, and search finds
 *   them straight away.
 */
class LibraryModel(
    private val library: XtreamLibrary,
    /** Keeps the catalogue on the box between sessions; none in tests. */
    private val store: CatalogueStore? = null,
    private val progress: WatchProgressStore,
    private val scope: CoroutineScope,
    /** Apps get 192 MB of heap or less here: the catalogue kept is smaller, and let go as a film starts. */
    private val lowMemory: Boolean = false,
    /** Whether Android reports a network ([com.fluxtv.app.playback.NetworkMonitor.status]). */
    private val network: StateFlow<NetworkStatus>,
    /** Goes up each time the network comes back ([com.fluxtv.app.playback.NetworkMonitor.returns]). */
    private val networkReturns: StateFlow<Int>,
    /** Whether FluxTV is on screen: a read that failed is only tried again while it is. */
    private val onScreen: StateFlow<Boolean>,
    private val log: (String) -> Unit
) {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    /**
     * The frame rate of the film playing (0 while none plays), for the TV's refresh-rate matching, as
     * live TV's: a 24 fps film on a TV left at 50 or 60 Hz judders.
     */
    private val _videoFrameRate = MutableStateFlow(0f)
    val videoFrameRate: StateFlow<Float> = _videoFrameRate.asStateFlow()

    fun reportFrameRate(fps: Float) {
        _videoFrameRate.value = fps
    }

    /** How far each film and episode was watched, for the bars, Resume and Continue watching. */
    val watched: StateFlow<List<WatchEntry>> get() = progress.entries

    /**
     * The series of this account the provider was seen to list no episodes for, as their pages were
     * read (the page of the poster the remote rests on is read ahead, [prefetch]): marked on their
     * posters. One used to be found empty only on its page, after waiting 8 to 10 seconds for it.
     */
    private val _emptySeries = MutableStateFlow<Set<String>>(emptySet())
    val emptySeries: StateFlow<Set<String>> = _emptySeries.asStateFlow()
    private var emptySeriesSave: Job? = null

    /** The languages left out (Settings), which a search leaves out too: see [LanguageTags]. */
    private var hiddenLanguages: Set<String> = emptySet()

    /** A series to play on as soon as its page is read: OK on its Continue watching card ([resumeWatched]). */
    private var resumeSeriesId: String? = null
    private var resumeJob: Job? = null

    private var login: XtreamLogin? = null
    private var userAgent: String = ""
    private var categoriesJob: Job? = null
    private var itemsJob: Job? = null
    private var searchJob: Job? = null
    private var detailJob: Job? = null

    /** Reads in [prefetchAll] still running, by kind. */
    private val prefetchJobs = HashMap<LibraryKind, Job>()

    /** The last search that found everything there was, for narrowing it down without the provider. */
    private var completeSearch: CompleteSearch? = null

    /** The account's index of films and of series, once opened or built (read on the main thread only). */
    private val indexes = HashMap<LibraryKind, CatalogueIndex>()
    private val indexBuilds = HashMap<LibraryKind, Deferred<CatalogueIndex?>>()
    private val indexFailedAt = HashMap<LibraryKind, Long>()

    /** Bumped by [makeRoom]; a build started before it does not put back what trimming let go of. */
    @Volatile
    private var trimGeneration = 0

    /** Pages being read from the provider, by [detailKey]: a page opened while its prefetch runs waits for it. */
    private val detailReads = HashMap<String, Deferred<LibraryResult<Saved<Any>>>>()
    private var prefetchJob: Job? = null
    private var prefetchKey: String? = null
    private var updatedJob: Job? = null
    private var pruned = false

    private val cache = CatalogueCache(
        maxEntries = CACHE_SIZE,
        maxItems = if (lowMemory) CACHE_ITEMS_LOW_MEMORY else CACHE_ITEMS,
        maxAgeMs = CACHE_MS
    )

    fun open(login: XtreamLogin, playlistId: String, kind: LibraryKind, userAgent: String) {
        if (this.login?.let { it.sameAccount(login) && it.password == login.password } != true) {
            cache.clear()
            completeSearch = null
            indexes.clear()
            indexFailedAt.clear()
            indexBuilds.values.forEach { it.cancel() }
            indexBuilds.clear()
            _emptySeries.value = emptySet()
            store?.let { store ->
                scope.launch {
                    val empty = withContext(Dispatchers.IO) { store.emptySeries(login) }
                    if (this@LibraryModel.login?.sameAccount(login) == true) _emptySeries.update { it + empty }
                }
            }
        }
        this.login = login
        this.userAgent = userAgent
        _state.value = LibraryUiState(kind = kind, playlistId = playlistId)
        scope.launch(Dispatchers.IO) { progress.load() }
        loadCategories()
        ensureIndex(kind)
        if (!pruned && store != null) {
            pruned = true
            scope.launch(Dispatchers.IO) { runCatching { store.prune() } }
        }
    }

    /**
     * Leaving Movies or Series: nothing goes on loading, and what was shown (the categories, a
     * category's films, a search's) is let go, [open] starting afresh anyway. On a low-memory box the
     * catalogue kept goes too, as when a film starts ([makeRoom]): live TV's buffer needs the room as
     * much, and for as long as it plays. Elsewhere it stays, for Movies and Series to open at once.
     */
    fun close() {
        listOf(categoriesJob, itemsJob, searchJob, detailJob, prefetchJob, updatedJob, resumeJob).forEach { it?.cancel() }
        prefetchJobs.values.forEach { it.cancel() }
        prefetchJobs.clear()
        resumeSeriesId = null
        indexBuilds.values.forEach { it.cancel() }
        indexBuilds.clear()
        detailReads.values.forEach { it.cancel() }
        detailReads.clear()
        _state.update { LibraryUiState(kind = it.kind, playlistId = it.playlistId) }
        makeRoom()
    }

    /**
     * Reads the categories of films and of series into the box's copy, when there is none fresh
     * ([REVALIDATE_MS]), for the account of [playlistId]: called after a first sign-in, while the
     * Viewer watches TV, so that Movies and Series open on their categories at once instead of
     * waiting for the provider (8 to 12 seconds the first time). On the copy read, each kind's index
     * is built for search ([ensureIndex]) — the categories are small, the whole list is read once a
     * day regardless.
     *
     * The account in use takes precedence: when the Viewer is already in Movies or Series ([open]
     * ran, which reads these itself), or has switched there before the read arrives, this keeps off.
     * The screen is never touched, and a read that fails is left to the next opening ([loadCategories]
     * reads again then; [healing]'s retries wait for FluxTV to be on screen in this model, which a
     * background prefetch is not).
     */
    fun prefetchAll(account: XtreamLogin, playlistId: String, userAgent: String) {
        if (_state.value.playlistId != null || login != null) return
        if (prefetchJobs.isNotEmpty()) return
        this.login = account
        this.userAgent = userAgent
        for (kind in LibraryKind.entries) {
            val job = scope.launch(Dispatchers.IO) {
                val saved = store?.categories(account, kind)
                if (saved != null && now() - saved.savedAtMs < REVALIDATE_MS) {
                    cache.put(fullKey("cat|${kind.name}"), saved.value, now(), keep = true)
                    ensureIndex(kind)
                    return@launch
                }
                val result = fetch { calls -> library.categories(account, kind, userAgent, calls) }
                if (login?.sameAccount(account) != true) return@launch
                if (result is LibraryResult.Ok) {
                    cache.put(fullKey("cat|${kind.name}"), result.value, now(), keep = true)
                    store?.let { withContext(Dispatchers.IO) { it.saveCategories(account, kind, result.value) } }
                    if (_state.value.playlistId == playlistId) ensureIndex(kind)
                } else if (result is LibraryResult.Failed) {
                    log("Could not read the ${noun(kind)} categories early: ${result.reason}")
                }
            }
            prefetchJobs[kind] = job
            job.invokeOnCompletion { prefetchJobs.remove(kind, job) }
        }
    }

    fun switchKind(kind: LibraryKind) {
        val st = _state.value
        if (st.kind == kind) return
        detailJob?.cancel()
        searchJob?.cancel()
        itemsJob?.cancel()
        _state.value = LibraryUiState(kind = kind, playlistId = st.playlistId, indexing = st.indexing)
        loadCategories()
        ensureIndex(kind)
    }

    /**
     * Back, one step: from the player to the page, from the page or a search to the grid. False when
     * there is no step left: Movies or Series is to close.
     */
    fun back(): Boolean {
        val st = _state.value
        when {
            st.playing != null -> closePlayer()
            st.detail != null -> {
                detailJob?.cancel()
                resumeSeriesId = null
                _state.update { it.copy(detail = null) }
            }
            st.query.isNotEmpty() || st.results != null -> setQuery("")
            else -> return false
        }
        return true
    }

    // ---- the grid ----

    /**
     * The categories: the copy kept from before shown at once, and the provider asked again in the
     * background unless that copy is recent ([REVALIDATE_MS]); its answer replaces the copy if it
     * differs. With no copy, as before: "Loading…" until the provider answers.
     */
    private fun loadCategories() {
        val kind = _state.value.kind
        val account = login ?: return
        categoriesJob?.cancel()
        itemsJob?.cancel()
        _state.update { it.copy(categories = Load.Loading, items = Load.Loading) }
        val memoryKey = fullKey("cat|${kind.name}")
        categoriesJob = scope.launch {
            @Suppress("UNCHECKED_CAST")
            val inMemory = cache.get(memoryKey, now()) as? List<LibraryCategory>
            if (inMemory != null) {
                showCategories(kind, inMemory)
                return@launch
            }
            val saved = store?.let { withContext(Dispatchers.IO) { it.categories(account, kind) } }
            if (_state.value.kind != kind) return@launch
            if (saved != null) {
                showCategories(kind, saved.value)
                if (now() - saved.savedAtMs < REVALIDATE_MS) {
                    cache.put(memoryKey, saved.value, now(), keep = true)
                    return@launch
                }
            }
            val result = healing(
                "the ${noun(kind)} categories",
                failing = { failed ->
                    if (saved == null && _state.value.kind == kind) _state.update { it.copy(categories = failed, items = failed) }
                }
            ) { fetch { calls -> library.categories(account, kind, userAgent, calls) } }
            if (result is LibraryResult.Ok) {
                cache.put(memoryKey, result.value, now(), keep = true)
                store?.let { withContext(Dispatchers.IO) { it.saveCategories(account, kind, result.value) } }
            }
            if (_state.value.kind != kind) return@launch
            when (result) {
                is LibraryResult.Ok -> when {
                    saved == null -> showCategories(kind, result.value)
                    saved.value != result.value -> {
                        _state.update { it.copy(categories = Load.Done(result.value)) }
                        val shown = _state.value.categoryKey
                        if (shown != CONTINUE_KEY && result.value.none { it.id == shown }) {
                            selectCategory(firstShown(result.value)?.id ?: CONTINUE_KEY)
                        }
                    }
                }
                is LibraryResult.Failed -> {
                    log("Could not read the ${noun(kind)} categories: ${result.reason}")
                    if (saved == null) {
                        val message = describe(result.problem, kind)
                        _state.update { it.copy(categories = Load.Failed(message), items = Load.Failed(message)) }
                    }
                }
            }
        }
    }

    /** Shows [categories], on Continue watching when there is something in it, else on the first one. */
    private suspend fun showCategories(kind: LibraryKind, categories: List<LibraryCategory>) {
        _state.update { it.copy(categories = Load.Done(categories)) }
        withContext(Dispatchers.IO) { progress.load() }
        val st = _state.value
        if (st.kind != kind) return
        val resume = WatchRules.continueWatching(progress.entries.value, st.playlistId.orEmpty(), kind).isNotEmpty()
        selectCategory(if (resume) CONTINUE_KEY else firstShown(categories)?.id ?: CONTINUE_KEY)
    }

    /** The first of [categories] not in a hidden language. */
    private fun firstShown(categories: List<LibraryCategory>): LibraryCategory? =
        categories.firstOrNull { !LanguageTags.isHidden(it.name, hiddenLanguages) }

    /**
     * Shows what [key] holds: from memory when it was read a moment ago; else what was kept of it from
     * before, or what the index says it holds, at once, while the provider is asked; its answer then
     * takes their place, with [LibraryUiState.updated] said when it differs from what was shown.
     */
    fun selectCategory(key: String) {
        val kind = _state.value.kind
        val account = login ?: return
        itemsJob?.cancel()
        updatedJob?.cancel()
        if (key == CONTINUE_KEY) {
            // Continue watching comes from what was watched here, not from the provider.
            _state.update { it.copy(categoryKey = key, items = Load.Done(emptyList()), updated = false) }
            return
        }
        val memoryKey = fullKey("items|${kind.name}|$key")
        @Suppress("UNCHECKED_CAST")
        val inMemory = cache.get(memoryKey, now()) as? List<LibraryItem>
        if (inMemory != null) {
            _state.update { it.copy(categoryKey = key, items = Load.Done(inMemory), updated = false) }
            return
        }
        _state.update { it.copy(categoryKey = key, items = Load.Loading, updated = false) }
        val index = indexes[kind]
        itemsJob = scope.launch {
            fun shown() = _state.value.kind == kind && _state.value.categoryKey == key
            val saved: Saved<List<LibraryItem>>? = withContext(Dispatchers.IO) {
                store?.items(account, kind, key) ?: index?.category(key, stop = { !isActive })?.let { Saved(it, index.builtAtMs) }
            }
            if (saved != null) {
                if (shown()) _state.update { it.copy(items = Load.Done(saved.value)) }
                if (saved.savedAtMs > 0 && now() - saved.savedAtMs < REVALIDATE_MS) {
                    cache.put(memoryKey, saved.value, now())
                    return@launch
                }
            }
            val result = healing(
                "a ${noun(kind)} category",
                failing = { failed -> if (saved == null && shown()) _state.update { it.copy(items = failed) } }
            ) { fetch { calls -> library.items(account, kind, key, userAgent, calls) } }
            if (result is LibraryResult.Ok) {
                cache.put(memoryKey, result.value, now())
                store?.let { withContext(Dispatchers.IO) { it.saveItems(account, kind, key, result.value) } }
            }
            if (!shown()) return@launch
            when (result) {
                is LibraryResult.Ok -> {
                    val before = (_state.value.items as? Load.Done)?.value
                    if (before != result.value) {
                        val changed = saved != null
                        _state.update { it.copy(items = Load.Done(result.value), updated = changed) }
                        if (changed) {
                            updatedJob = scope.launch {
                                delay(UPDATED_HINT_MS)
                                _state.update { it.copy(updated = false) }
                            }
                        }
                    }
                }
                is LibraryResult.Failed -> {
                    log("Could not read a ${noun(kind)} category: ${result.reason}")
                    if (saved == null) _state.update { it.copy(items = Load.Failed(describe(result.problem, kind))) }
                }
            }
        }
    }

    /**
     * What [key] holds as far as the box knows (read a moment ago, kept from before, or in the index),
     * without asking the provider: for its posters to be read ahead, before it is opened. Null when
     * the box has nothing of it, or only an index that would have to be read through for it.
     */
    suspend fun peekCategory(key: String): List<LibraryItem>? {
        if (key == CONTINUE_KEY) return null
        val account = login ?: return null
        val kind = _state.value.kind
        @Suppress("UNCHECKED_CAST")
        (cache.get(fullKey("items|${kind.name}|$key"), now()) as? List<LibraryItem>)?.let { return it }
        val index = indexes[kind]?.takeIf { it.knowsCategories }
        return withContext(Dispatchers.IO) {
            store?.items(account, kind, key)?.value ?: index?.category(key)
        }
    }

    /** Reloads what failed: the categories, the category shown, the search, or the page. */
    fun retry() {
        val st = _state.value
        cache.clear()
        completeSearch = null
        when {
            st.detail != null -> st.detail.let { openItem(it.item, (it as? LibraryDetail.Series)?.focusEpisodeId) }
            st.results is Load.Failed -> {
                searchJob?.cancel()
                searchJob = scope.launch { runSearch(st.query) }
            }
            st.categories is Load.Failed -> loadCategories()
            else -> st.categoryKey?.let(::selectCategory)
        }
    }

    // ---- search ----

    /**
     * What is typed: searched for once typing pauses, which is a moment only when the index is there
     * to look in: it is searched as the viewer types.
     */
    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(results = null) }
            return
        }
        val pause = if (indexes[_state.value.kind] != null) INDEXED_SEARCH_PAUSE_MS else SEARCH_PAUSE_MS
        searchJob = scope.launch {
            delay(pause)
            runSearch(query)
        }
    }

    /**
     * The languages to leave out: a search shown is made again without them. Categories and what they
     * hold are left out where they are shown ([LanguageTags.isHidden]).
     */
    fun setHiddenLanguages(languages: Set<String>) {
        if (languages == hiddenLanguages) return
        hiddenLanguages = languages
        val st = _state.value
        if (st.results != null) submitQuery()
        // The category shown just went: the first one left takes its place.
        val categories = (st.categories as? Load.Done)?.value
        val shown = categories?.firstOrNull { it.id == st.categoryKey }
        if (categories != null && shown != null && LanguageTags.isHidden(shown.name, languages)) {
            selectCategory(firstShown(categories)?.id ?: CONTINUE_KEY)
        }
    }

    /** [items] without those in a hidden language. */
    private fun visible(items: List<LibraryItem>): List<LibraryItem> =
        if (hiddenLanguages.isEmpty()) items else items.filterNot { LanguageTags.isHidden(it.name, hiddenLanguages) }

    /** Searches at once (the keyboard's Search key). */
    fun submitQuery() {
        val query = _state.value.query
        if (query.isBlank()) return
        searchJob?.cancel()
        searchJob = scope.launch { runSearch(query) }
    }

    private suspend fun runSearch(query: String) {
        val kind = _state.value.kind
        val account = login ?: return
        // What was found for what was typed before stays until this is found, when the index is
        // there: a moment, and "Loading…" in between would only flicker.
        if (indexes[kind] == null) _state.update { it.copy(results = Load.Loading) }
        val indexed = searchIndex(account, kind, query)
        if (indexed != null) {
            if (_state.value.query == query && _state.value.kind == kind) {
                _state.update { it.copy(results = Load.Done(visible(indexed.items)), resultsAreClose = indexed.close) }
            }
            return
        }
        _state.update { it.copy(results = Load.Loading) }
        val key = XtreamLibrary.searchKey(query)
        val result = narrowSearch(completeSearch, kind, key)?.let { LibraryResult.Ok(it) }
            ?: healing(
                "a search of the ${noun(kind)}",
                failing = { failed ->
                    if (_state.value.query == query && _state.value.kind == kind) _state.update { it.copy(results = failed) }
                }
            ) { cached("search|${kind.name}|$key") { calls -> library.search(account, kind, query, userAgent = userAgent, calls = calls) } }
        if (result is LibraryResult.Ok && result.value.size < XtreamLibrary.SEARCH_LIMIT) {
            completeSearch = CompleteSearch(kind, key, result.value)
        }
        if (_state.value.query != query || _state.value.kind != kind) return
        _state.update {
            it.copy(
                resultsAreClose = false,
                results = when (result) {
                    is LibraryResult.Ok -> Load.Done(visible(result.value))
                    is LibraryResult.Failed -> {
                        log("Could not search the ${noun(kind)}: ${result.reason}")
                        Load.Failed(describe(result.problem, kind))
                    }
                }
            )
        }
    }

    /**
     * What [query] finds in the index of [kind]: the one in memory, else the one on the box, else the
     * one being read, waited for (a search would read the same list). When no name holds [query], the
     * names close to it ([CatalogueIndex.searchClose]): "the crownd" finds "The Crown". Null when there
     * is no index, and the provider is to be searched.
     */
    private suspend fun searchIndex(account: XtreamLogin, kind: LibraryKind, query: String): Found? {
        var index = indexes[kind]
        if (index == null) {
            val build = indexBuilds[kind]?.takeIf { it.isActive }
            index = if (build != null) {
                try {
                    build.await()
                } catch (e: CancellationException) {
                    coroutineContext.ensureActive()
                    null
                }
            } else {
                store?.let { withContext(Dispatchers.IO) { it.index(account, kind) } }
                    ?.also { if (login?.sameAccount(account) == true) indexes[kind] = it }
            }
        }
        if (index == null) return null
        // With languages left out, more are looked for, so that as many are left to show.
        val hidden = hiddenLanguages
        val limit = if (hidden.isEmpty()) XtreamLibrary.SEARCH_LIMIT else XtreamLibrary.SEARCH_LIMIT * 3
        val found = withContext(Dispatchers.Default) {
            fun shown(items: List<LibraryItem>) = items.filterNot { LanguageTags.isHidden(it.name, hidden) }.take(XtreamLibrary.SEARCH_LIMIT)
            val exact = index.search(query, limit) ?: return@withContext null
            if (exact.isNotEmpty()) return@withContext Found(shown(exact), close = false)
            // A letter typed since makes this worthless: it gives way to the next search.
            val job = coroutineContext.job
            val close = index.searchClose(query, limit) { !job.isActive } ?: return@withContext null
            Found(shown(close), close = close.isNotEmpty())
        }
        if (found == null && indexes[kind] === index) indexes.remove(kind)
        return found
    }

    /** What a search of the index found; [close]: names close to what was typed, none with it in. */
    private class Found(val items: List<LibraryItem>, val close: Boolean)

    // ---- the index ----

    /**
     * Opens the index of [kind] kept on the box, and reads the provider's whole list into a new one
     * when there is none, it is over a day old ([INDEX_MAX_AGE_MS]), or it does not say what each
     * category holds (written by an earlier FluxTV: [CatalogueIndex.knowsCategories]); the old one is
     * searched meanwhile. A read that failed is not tried again for [INDEX_RETRY_MS].
     */
    private fun ensureIndex(kind: LibraryKind) {
        val account = login ?: return
        val store = store ?: return
        if (indexBuilds[kind]?.isActive == true) return
        val generation = trimGeneration
        scope.launch {
            val index = indexes[kind] ?: withContext(Dispatchers.IO) { store.index(account, kind) }
            if (login?.sameAccount(account) != true) return@launch
            if (index != null && indexes[kind] == null && trimGeneration == generation) indexes[kind] = index
            val stale = index == null || now() - index.builtAtMs > INDEX_MAX_AGE_MS || !index.knowsCategories
            val failedAt = indexFailedAt[kind]
            if (stale && (failedAt == null || now() - failedAt > INDEX_RETRY_MS)) buildIndex(account, kind, index?.size ?: 0)
        }
    }

    private fun buildIndex(account: XtreamLogin, kind: LibraryKind, previousSize: Int) {
        val store = store ?: return
        if (indexBuilds[kind]?.isActive == true) return
        val generation = trimGeneration
        // Only when the grid is showing (open ran) may the build say "reading films" on screen; a
        // background build's progress is otherwise invisible but its work the same.
        if (_state.value.playlistId != null) _state.update { it.copy(indexing = it.indexing + (kind to 0)) }
        val build = scope.async {
            val started = now()
            try {
                val result = fetch { calls ->
                    store.buildIndex(library, account, kind, userAgent, calls, previousSize) { count ->
                        _state.update { st -> if (kind in st.indexing) st.copy(indexing = st.indexing + (kind to count)) else st }
                    }
                }
                if (login?.sameAccount(account) != true) return@async null
                when (result) {
                    is LibraryResult.Ok -> {
                        if (trimGeneration == generation) indexes[kind] = result.value
                        indexFailedAt.remove(kind)
                        log("Read the ${result.value.size} ${noun(kind)} for search in ${(now() - started) / 100 / 10.0} s")
                        result.value
                    }
                    is LibraryResult.Failed -> {
                        indexFailedAt[kind] = now()
                        log("Could not read the whole list of ${noun(kind)} for search: ${result.reason}")
                        null
                    }
                }
            } finally {
                _state.update { it.copy(indexing = it.indexing - kind) }
            }
        }
        indexBuilds[kind] = build
        // The coordination map keeps only jobs still running: a finished one would hold its whole catalogue.
        build.invokeOnCompletion { indexBuilds.remove(kind, build) }
    }

    // ---- a film's or a series' page ----

    /**
     * Opens [item]'s page; a series on the season of [focusEpisodeId] when given. What was read of it
     * before (a moment ago, in an earlier session, or by [prefetch] while the remote rested on its
     * poster) shows at once, and is read again in the background when it is older than
     * [DETAILS_FRESH_MS]. Else it waits for the provider, or for the read [prefetch] started.
     */
    fun openItem(item: LibraryItem, focusEpisodeId: String? = null) {
        val account = login ?: return
        detailJob?.cancel()
        resumeJob?.cancel()
        resumeSeriesId = null
        val inMemory = savedInMemory(item)
        when (item.kind) {
            LibraryKind.MOVIES -> _state.update {
                it.copy(detail = LibraryDetail.Movie(item, inMemory?.let { saved -> Load.Done(saved.value as MovieDetails) } ?: Load.Loading))
            }
            LibraryKind.SERIES -> _state.update {
                it.copy(detail = seriesPage(item, inMemory?.let { saved -> Load.Done(saved.value as SeriesDetails) } ?: Load.Loading, focusEpisodeId))
            }
        }
        detailJob = scope.launch {
            val saved = inMemory ?: savedDetails(account, item)
            if (saved != null) {
                if (inMemory == null) showDetails(item, LibraryResult.Ok(saved.value), focusEpisodeId)
                if (now() - saved.savedAtMs < DETAILS_FRESH_MS) return@launch
                // Shown already: what the provider says now replaces it if it differs (a new episode).
                val fresh = readDetails(account, item)
                if (fresh is LibraryResult.Ok && fresh.value.value != saved.value) {
                    showDetails(item, LibraryResult.Ok(fresh.value.value), focusEpisodeId, refreshed = true)
                }
                return@launch
            }
            val what = if (item.kind == LibraryKind.MOVIES) "a film's details" else "a series' episodes"
            val result = healing(
                what,
                failing = { failed ->
                    _state.update { st ->
                        when (val shown = st.detail) {
                            is LibraryDetail.Movie -> if (shown.item.id != item.id) st else st.copy(detail = shown.copy(details = failed))
                            is LibraryDetail.Series -> if (shown.item.id != item.id) st else st.copy(detail = shown.copy(details = failed))
                            null -> st
                        }
                    }
                }
            ) { readDetails(account, item) }
            showDetails(item, result.map { it.value }, focusEpisodeId)
        }
    }

    /** A series' page with [details], on the episode to watch next. */
    private fun seriesPage(item: LibraryItem, details: Load<SeriesDetails>, focusEpisodeId: String?): LibraryDetail.Series {
        val value = (details as? Load.Done)?.value ?: return LibraryDetail.Series(item, details, focusEpisodeId = focusEpisodeId)
        val next = nextEpisode(item.id, value, focusEpisodeId)
        return LibraryDetail.Series(item, details, season = next?.season ?: value.seasons.firstOrNull()?.number, focusEpisodeId = next?.id)
    }

    /**
     * Puts what was read of [item] on its page, if it is still the one shown. [refreshed]: the page
     * showed an older copy, and keeps the season and episode chosen on it.
     */
    private fun showDetails(item: LibraryItem, result: LibraryResult<Any>, focusEpisodeId: String?, refreshed: Boolean = false) {
        _state.update { st ->
            when (val shown = st.detail) {
                is LibraryDetail.Movie -> {
                    if (shown.item.id != item.id || item.kind != LibraryKind.MOVIES) return@update st
                    @Suppress("UNCHECKED_CAST")
                    st.copy(detail = shown.copy(details = (result as LibraryResult<MovieDetails>).toLoad(LibraryKind.MOVIES, "film")))
                }
                is LibraryDetail.Series -> {
                    if (shown.item.id != item.id || item.kind != LibraryKind.SERIES) return@update st
                    @Suppress("UNCHECKED_CAST")
                    val details = (result as LibraryResult<SeriesDetails>).toLoad(LibraryKind.SERIES, "series")
                    val seasons = (details as? Load.Done)?.value?.seasons.orEmpty()
                    if (refreshed && seasons.any { it.number == shown.season }) {
                        st.copy(detail = shown.copy(details = details))
                    } else {
                        st.copy(detail = seriesPage(item, details, focusEpisodeId))
                    }
                }
                null -> st
            }
        }
        // Opened from Continue watching with OK: plays on, now that its episodes are known.
        val details = (result as? LibraryResult.Ok)?.value as? SeriesDetails
        if (item.kind == LibraryKind.SERIES && item.id == resumeSeriesId && details != null) {
            resumeSeriesId = null
            if (_state.value.detail?.item?.id == item.id && _state.value.playing == null) {
                nextEpisode(item.id, details, focusEpisodeId)?.let { playEpisode(item, details, it) }
            }
        }
    }

    /**
     * Reads [item]'s page before it is opened, the remote having rested on its poster: OK then opens
     * it at once, or sooner. One at a time: the read of a poster the remote has moved on from stops,
     * unless its page was opened. Nothing is read again that was read less than [DETAILS_FRESH_MS] ago.
     */
    fun prefetch(item: LibraryItem) {
        val account = login ?: return
        val key = detailKey(item)
        if (key == prefetchKey && prefetchJob?.isActive == true) return
        val previous = prefetchKey
        prefetchJob?.cancel()
        if (previous != null && previous != key && _state.value.detail?.item?.let { detailKey(it) } != previous) {
            detailReads.remove(previous)?.cancel()
        }
        prefetchKey = key
        prefetchJob = scope.launch {
            val saved = savedDetails(account, item)
            if (saved != null && now() - saved.savedAtMs < DETAILS_FRESH_MS) return@launch
            startDetailRead(account, item)
        }
    }

    /** [prefetch] for a Continue watching card: the film's page, or the series'. */
    fun prefetchWatched(entry: WatchEntry) {
        prefetch(watchedItem(entry) ?: return)
    }

    private fun detailKey(item: LibraryItem) = (if (item.kind == LibraryKind.MOVIES) "movie|" else "series|") + item.id

    @Suppress("UNCHECKED_CAST")
    private fun savedInMemory(item: LibraryItem): Saved<Any>? = cache.get(fullKey(detailKey(item)), now()) as? Saved<Any>

    /** What was read of [item]'s page before: in memory, else on the box (then kept in memory too). */
    private suspend fun savedDetails(account: XtreamLogin, item: LibraryItem): Saved<Any>? {
        savedInMemory(item)?.let { return it }
        val store = store ?: return null
        val saved: Saved<Any>? = withContext(Dispatchers.IO) {
            if (item.kind == LibraryKind.MOVIES) store.movie(account, item.id) else store.series(account, item.id)
        }
        if (saved != null && login?.sameAccount(account) == true) {
            cache.put(fullKey(detailKey(item)), saved, now())
            (saved.value as? SeriesDetails)?.let { noteEpisodes(account, item.id, it) }
        }
        return saved
    }

    /** [item]'s page from the provider: the read under way for it (a [prefetch]), else a new one. */
    private suspend fun readDetails(account: XtreamLogin, item: LibraryItem): LibraryResult<Saved<Any>> {
        val running = detailReads[detailKey(item)]?.takeIf { it.isActive }
        if (running != null) {
            try {
                // A failure too: [healing] tries again, in its own time.
                return running.await()
            } catch (e: CancellationException) {
                // Stopped for another poster: this page reads it itself.
                coroutineContext.ensureActive()
            }
        }
        return startDetailRead(account, item).await()
    }

    /**
     * Reads [item]'s page from the provider, once: kept in memory and on the box when it comes. Runs
     * on its own, so that the page and [prefetch] can both wait for it.
     */
    private fun startDetailRead(account: XtreamLogin, item: LibraryItem): Deferred<LibraryResult<Saved<Any>>> {
        val key = detailKey(item)
        detailReads[key]?.takeIf { it.isActive }?.let { return it }
        val read = scope.async {
            try {
                val result: LibraryResult<Any> = fetch { calls ->
                    if (item.kind == LibraryKind.MOVIES) library.movieDetails(account, item.id, userAgent, calls)
                    else library.seriesDetails(account, item.id, userAgent, calls)
                }
                result.map { value ->
                    val saved = Saved(value, now())
                    if (login?.sameAccount(account) == true) {
                        cache.put(fullKey(key), saved, now())
                        store?.let { store ->
                            withContext(Dispatchers.IO) {
                                when (value) {
                                    is MovieDetails -> store.saveMovie(account, item.id, value)
                                    is SeriesDetails -> store.saveSeries(account, item.id, value)
                                }
                            }
                        }
                        if (value is SeriesDetails) noteEpisodes(account, item.id, value)
                    }
                    saved
                }
            } finally {
                if (detailReads[key] === coroutineContext[Job]) detailReads.remove(key)
            }
        }
        detailReads[key] = read
        return read
    }

    /** Opens what a Continue watching card stands for: the film's page, or the series on its next episode. */
    fun openWatched(entry: WatchEntry) {
        openItem(watchedItem(entry) ?: return, if (entry.isEpisode) entry.id else null)
    }

    /**
     * OK on a Continue watching card: plays on at once, a film from where it was stopped, a series from
     * the episode to watch next (the one stopped in, or the one after it once finished). It used to open
     * the page, where a second OK played. A series whose page is not kept on the box opens on its page,
     * and plays as soon as the page is read. Holding OK opens the page ([openWatched]).
     */
    fun resumeWatched(entry: WatchEntry) {
        val account = login ?: return
        val item = watchedItem(entry) ?: return
        if (!entry.isEpisode) {
            playMovie(item, null, fromStart = false)
            return
        }
        resumeJob?.cancel()
        resumeJob = scope.launch {
            val details = savedDetails(account, item)?.value as? SeriesDetails
            val next = details?.let { nextEpisode(item.id, it, entry.id) }
            if (details != null && next != null) {
                playEpisode(item, details, next)
            } else {
                // Ends here: the page takes over (openItem stops a resume still waiting).
                resumeJob = null
                openItem(item, entry.id)
                resumeSeriesId = item.id
            }
        }
    }

    /**
     * What a series' page just said about its episodes: whether the provider lists none, kept for its
     * poster's mark ([emptySeries]) and on the box. Saved a moment later, once for several.
     */
    private fun noteEpisodes(account: XtreamLogin, seriesId: String, details: SeriesDetails) {
        if (login?.sameAccount(account) != true) return
        val before = _emptySeries.value
        val after = if (details.seasons.isEmpty()) before + seriesId else before - seriesId
        if (after.size == before.size) return
        _emptySeries.value = after
        val store = store ?: return
        emptySeriesSave?.cancel()
        emptySeriesSave = scope.launch {
            delay(EMPTY_SERIES_SAVE_MS)
            val ids = _emptySeries.value
            withContext(Dispatchers.IO) { store.saveEmptySeries(account, ids) }
        }
    }

    private fun watchedItem(entry: WatchEntry): LibraryItem? {
        if (!entry.isEpisode) return LibraryItem(LibraryKind.MOVIES, entry.id, entry.title, entry.posterUrl, null, null, null, entry.extension, 0)
        val seriesId = entry.seriesId ?: return null
        return LibraryItem(LibraryKind.SERIES, seriesId, entry.title, entry.posterUrl, null, null, null, null, 0)
    }

    fun selectSeason(number: Int) {
        _state.update { st ->
            val shown = st.detail as? LibraryDetail.Series ?: return@update st
            st.copy(detail = shown.copy(season = number))
        }
    }

    /**
     * The episode to offer first: the one watched last if it is not finished, the one after it if it
     * is, else the first.
     */
    private fun nextEpisode(seriesId: String, details: SeriesDetails, focusEpisodeId: String?): Episode? {
        val all = details.seasons.flatMap { it.episodes }
        if (all.isEmpty()) return null
        val playlistId = _state.value.playlistId.orEmpty()
        val last = progress.entries.value
            .filter { it.playlistId == playlistId && it.isEpisode && it.seriesId == seriesId }
            .maxByOrNull { it.updatedAtMs }
        val anchorId = last?.id ?: focusEpisodeId ?: return all.first()
        val index = all.indexOfFirst { it.id == anchorId }.takeIf { it >= 0 } ?: return all.first()
        val anchor = progress.entry(playlistId, WatchEntry.KIND_EPISODE, anchorId)
        return if (anchor?.finished == true) all.getOrNull(index + 1) ?: all[index] else all[index]
    }

    // ---- playing ----

    fun playMovie(item: LibraryItem, details: MovieDetails?, fromStart: Boolean) {
        val account = login ?: return
        val extension = details?.extension ?: item.extension
        val playable = Playable(
            kind = WatchEntry.KIND_MOVIE,
            id = item.id,
            url = account.movieUrl(item.id, extension),
            title = details?.name?.takeIf { it.isNotBlank() } ?: item.name,
            subtitle = null,
            posterUrl = item.posterUrl ?: details?.posterUrl,
            extension = extension
        )
        val start = if (fromStart) 0 else WatchRules.resumeAtMs(watchedEntry(playable))
        makeRoom()
        _state.update { it.copy(playing = PlayRequest(listOf(playable), 0, start)) }
    }

    /**
     * Plays [episode] of [series], then the episodes after it, into the next seasons, as a series is
     * watched.
     */
    fun playEpisode(series: LibraryItem, details: SeriesDetails, episode: Episode, fromStart: Boolean = false) {
        val account = login ?: return
        val name = details.name.takeIf { it.isNotBlank() } ?: series.name
        val all = details.seasons.flatMap { it.episodes }
        val startIndex = all.indexOfFirst { it.id == episode.id }.coerceAtLeast(0)
        val queue = all.drop(startIndex).take(MAX_QUEUE).map { e ->
            Playable(
                kind = WatchEntry.KIND_EPISODE,
                id = e.id,
                url = account.episodeUrl(e.id, e.extension),
                title = name,
                subtitle = "S${e.season} E${e.number}" + (EpisodeTitles.shown(e.title, name, e.number)?.let { " · $it" } ?: ""),
                posterUrl = series.posterUrl ?: details.posterUrl,
                extension = e.extension,
                seriesId = series.id,
                season = e.season,
                episode = e.number,
                episodeTitle = e.title
            )
        }
        if (queue.isEmpty()) return
        val start = if (fromStart) 0 else WatchRules.resumeAtMs(watchedEntry(queue.first()))
        makeRoom()
        _state.update { it.copy(playing = PlayRequest(queue, 0, start)) }
    }

    /**
     * On a low-memory box, the catalogue kept lets go of all but the categories as a film starts, or
     * as live TV comes back ([close]): the player's buffer needs the room. What is on screen (the
     * category, the page) stays, being shown; a category opened after the film is read again (from
     * the box, at once). So do the indexes' names, opened again for the next search.
     */
    private fun makeRoom() {
        if (lowMemory) {
            trimGeneration++
            cache.trim()
            indexes.clear()
        }
    }

    /** Builds still registered in the coordination map; for tests of the low-memory path. */
    internal fun pendingIndexBuilds(): Int = indexBuilds.size

    /** Whether the index of [kind] is in memory; for tests of the low-memory path. */
    internal fun hasIndex(kind: LibraryKind): Boolean = indexes.containsKey(kind)

    /**
     * Back from the player. A series' page then has the focus on the episode just watched, or on the
     * next one when that one was finished, rather than where the page first opened.
     */
    fun closePlayer() {
        val played = lastPlayed
        _state.update { st ->
            val series = st.detail as? LibraryDetail.Series
            val details = (series?.details as? Load.Done)?.value
            if (series == null || details == null || played?.seriesId != series.item.id) return@update st.copy(playing = null)
            val next = nextEpisode(series.item.id, details, played.id)
            st.copy(
                playing = null,
                detail = series.copy(season = next?.season ?: series.season, focusEpisodeId = next?.id ?: series.focusEpisodeId)
            )
        }
    }

    /** What played last, for [closePlayer]. */
    private var lastPlayed: Playable? = null

    /** The player says how far [playable] has got. */
    fun recordProgress(playable: Playable, positionMs: Long, durationMs: Long) {
        val playlistId = _state.value.playlistId ?: return
        if (positionMs <= 0) return
        lastPlayed = playable
        progress.record(
            WatchEntry(
                playlistId = playlistId,
                kind = playable.kind,
                id = playable.id,
                title = playable.title,
                posterUrl = playable.posterUrl,
                extension = playable.extension,
                seriesId = playable.seriesId,
                season = playable.season,
                episode = playable.episode,
                episodeTitle = playable.episodeTitle,
                positionMs = positionMs,
                durationMs = durationMs.coerceAtLeast(0),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    /** Takes a film or a series off Continue watching. */
    fun forget(entry: WatchEntry) = progress.forget(entry.playlistId, entry.kind, entry.id)

    fun watchedEntry(playable: Playable): WatchEntry? =
        progress.entry(_state.value.playlistId.orEmpty(), playable.kind, playable.id)

    /** The player could not play [playable]: for the Diagnostics history, without the address. */
    fun logPlaybackProblem(playable: Playable, reason: String) {
        log("Could not play ${quoted(playable)}: $reason")
    }

    /** What happened to [playable] as it played (lost, playing again): for the Diagnostics history. */
    fun logPlaybackEvent(playable: Playable, message: String) {
        log("${quoted(playable)}: $message")
    }

    private fun quoted(playable: Playable) = "“${playable.title}${playable.subtitle?.let { " $it" } ?: ""}”"

    // ---- helpers ----

    /**
     * [read], tried again by itself for as long as it fails for a reason that passes ([heals]), as
     * live TV's channels are: [QUICK_RETRY_MS] apart at first, unseen (a Wi-Fi that drops for a moment
     * shows nothing but "Loading…"), then once every [HEAL_ROUND_MS], and as soon as the network is
     * back. Only while FluxTV is on screen; cancelling the job that waits for it ends it.
     *
     * [failing] gets each failure the screen is to show: the ones after the quick tries, or every one
     * while Android reports no network, which is said at once, with why. Anything else [read] gives
     * (what was read, or a failure no retry helps) is returned. [what] is for the history, which says
     * once that it failed and once that it was read after all, not at every try.
     */
    private suspend fun <T> healing(
        what: String,
        failing: (Load.Failed) -> Unit,
        read: suspend () -> LibraryResult<T>
    ): LibraryResult<T> {
        var failures = 0
        while (true) {
            // Taken before the read, so that a network back while it was failing counts.
            val returnsBefore = networkReturns.value
            val result = read()
            if (result !is LibraryResult.Failed || !heals(result.problem)) {
                if (failures > 0 && result is LibraryResult.Ok) {
                    log("Read $what after ${if (failures == 1) "1 failed try" else "$failures failed tries"}")
                }
                return result
            }
            failures++
            val offline = network.value != NetworkStatus.AVAILABLE
            if (failures == 1) log("Could not read $what: ${result.reason}; trying again by itself")
            if (offline || failures > QUICK_RETRY_MS.size) {
                failing(Load.Failed(healingMessage(result.problem, offline), healing = true))
            }
            val back = withTimeoutOrNull(retryDelayMs(failures)) { networkReturns.first { it != returnsBefore } }
            // A network that has only just connected can need a moment more before addresses resolve.
            if (back != null) delay(NETWORK_SETTLE_MS)
            onScreen.first { it }
        }
    }

    /**
     * [read] on a background thread, or what it gave less than [CACHE_MS] ago. Failures are not kept.
     * [keep]: kept as a film starts on a low-memory box (the categories, which are few).
     */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> cached(key: String, keep: Boolean = false, read: (CallCanceller) -> LibraryResult<T>): LibraryResult<T> {
        val fullKey = fullKey(key)
        val now = now()
        cache.get(fullKey, now)?.let { return LibraryResult.Ok(it as T) }
        val result = fetch(read)
        if (result is LibraryResult.Ok) cache.put(fullKey, result.value as Any, now, keep)
        return result
    }

    /** [key] in the memory cache, for the account in use. */
    private fun fullKey(key: String) = "${login?.serverLabel}|${login?.username}|$key"

    private fun now() = System.currentTimeMillis()

    private inline fun <T, R> LibraryResult<T>.map(f: (T) -> R): LibraryResult<R> = when (this) {
        is LibraryResult.Ok -> LibraryResult.Ok(f(value))
        is LibraryResult.Failed -> this
    }

    /**
     * [read] on a background thread, its requests cancelled as soon as the coroutine that waits for
     * it is: the read is blocking, and would otherwise go on to its end for nothing.
     */
    private suspend fun <T> fetch(read: (CallCanceller) -> T): T = withContext(Dispatchers.IO) {
        val calls = CallCanceller()
        // Started at once, so that a cancellation however early reaches its finally.
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                calls.cancelAll()
            }
        }
        try {
            read(calls)
        } finally {
            watch.cancel()
        }
    }

    private fun <T> LibraryResult<T>.toLoad(kind: LibraryKind, what: String): Load<T> = when (this) {
        is LibraryResult.Ok -> Load.Done(value)
        is LibraryResult.Failed -> {
            log("Could not read a $what's details: $reason")
            Load.Failed(if (problem == LibraryProblem.NOT_FOUND) "The provider no longer has this $what." else describe(problem, kind))
        }
    }

    companion object {
        private const val CACHE_SIZE = 40

        /** Films, series and episodes kept in all: a few megabytes (see [CatalogueCache]). */
        private const val CACHE_ITEMS = 20_000
        private const val CACHE_ITEMS_LOW_MEMORY = 5_000
        private const val CACHE_MS = 3 * 60 * 60 * 1000L
        private const val SEARCH_PAUSE_MS = 600L

        /** Typing pauses this long before the index is searched: a search there takes milliseconds. */
        private const val INDEXED_SEARCH_PAUSE_MS = 150L

        /** A category list kept on the box younger than this is shown without asking the provider again. */
        const val REVALIDATE_MS = 10 * 60 * 1000L

        /** How long "updated" shows once a category kept from before was replaced by a newer one that differs. */
        private const val UPDATED_HINT_MS = 5_000L

        /** The whole list is read again for search once a day. */
        const val INDEX_MAX_AGE_MS = 24 * 60 * 60 * 1000L
        private const val INDEX_RETRY_MS = 15 * 60 * 1000L

        /** A page read less long ago is not read again; an older one shows at once and is read again. */
        const val DETAILS_FRESH_MS = 6 * 60 * 60 * 1000L

        /** How long a series found to have no episodes waits before the list of them is saved, for the next ones. */
        private const val EMPTY_SERIES_SAVE_MS = 2_000L

        /** Enough for any season and a few after it, without a soap's thousands of episodes at once. */
        private const val MAX_QUEUE = 200

        fun noun(kind: LibraryKind) = if (kind == LibraryKind.MOVIES) "films" else "series"

        /**
         * What a search for [key] (a [XtreamLibrary.searchKey]) finds, from [previous] alone: when it
         * looks for more of [previous]' words in the same [kind], whatever it finds is among what
         * [previous] found, which was everything there was. Null when the provider has to be asked.
         */
        fun narrowSearch(previous: CompleteSearch?, kind: LibraryKind, key: String): List<LibraryItem>? {
            if (previous == null || previous.kind != kind || previous.key.isEmpty() || !key.contains(previous.key)) return null
            return previous.items.filter { XtreamLibrary.matches(it, key) }
        }

        /** Failures that pass by themselves, which [healing] keeps trying. */
        fun heals(problem: LibraryProblem): Boolean =
            problem == LibraryProblem.UNREACHABLE || problem == LibraryProblem.BUSY

        /** The unseen quick tries, then [HEAL_ROUND_MS] between tries, as live TV's background ones. */
        val QUICK_RETRY_MS = listOf(2_000L, 5_000L)
        const val HEAL_ROUND_MS = 30_000L
        private const val NETWORK_SETTLE_MS = 2_000L

        /** The pause before the try after the [failures]th failure in a row (1 for the first). */
        fun retryDelayMs(failures: Int): Long = QUICK_RETRY_MS.getOrNull(failures - 1) ?: HEAL_ROUND_MS

        /** What the screen says while [healing] keeps trying after [problem]; [offline]: Android reports no network. */
        fun healingMessage(problem: LibraryProblem, offline: Boolean): String = when {
            offline -> "No network connection. $AppName carries on by itself once it is back."
            problem == LibraryProblem.BUSY -> "The provider's server is not answering right now. $AppName keeps trying by itself."
            else -> "The provider's server could not be reached. $AppName keeps trying by itself."
        }

        fun describe(problem: LibraryProblem, kind: LibraryKind): String = when (problem) {
            LibraryProblem.UNREACHABLE ->
                "The provider's server could not be reached. Check the connection, then try again."
            LibraryProblem.BUSY ->
                "The provider's server is not answering right now. Try again in a moment."
            LibraryProblem.NOT_OFFERED ->
                "This provider does not offer ${noun(kind)} to apps such as $AppName."
            LibraryProblem.REFUSED ->
                "The provider did not accept the user name and password. Check them in Settings → Playlists."
            LibraryProblem.NOT_FOUND ->
                "The provider no longer has this."
            LibraryProblem.TOO_LARGE ->
                "Too large for the memory this TV has free right now. Try again in a moment."
        }
    }
}
