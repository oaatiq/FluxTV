package com.fluxtv.app.ui.library

import com.fluxtv.app.AppName
import com.fluxtv.app.data.library.WatchEntry
import com.fluxtv.app.data.library.WatchProgressStore
import com.fluxtv.app.data.library.WatchRules
import com.fluxtv.app.data.xtream.CallCanceller
import com.fluxtv.app.data.xtream.Episode
import com.fluxtv.app.data.xtream.LibraryCategory
import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.LibraryProblem
import com.fluxtv.app.data.xtream.LibraryResult
import com.fluxtv.app.data.xtream.MovieDetails
import com.fluxtv.app.data.xtream.SeriesDetails
import com.fluxtv.app.data.xtream.XtreamLibrary
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.playback.NetworkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    val detail: LibraryDetail? = null,
    val playing: PlayRequest? = null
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
 */
class LibraryModel(
    private val library: XtreamLibrary,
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

    private var login: XtreamLogin? = null
    private var userAgent: String = ""
    private var categoriesJob: Job? = null
    private var itemsJob: Job? = null
    private var searchJob: Job? = null
    private var detailJob: Job? = null

    /** The last search that found everything there was, for narrowing it down without the provider. */
    private var completeSearch: CompleteSearch? = null

    private val cache = CatalogueCache(
        maxEntries = CACHE_SIZE,
        maxItems = if (lowMemory) CACHE_ITEMS_LOW_MEMORY else CACHE_ITEMS,
        maxAgeMs = CACHE_MS
    )

    fun open(login: XtreamLogin, playlistId: String, kind: LibraryKind, userAgent: String) {
        if (this.login?.let { it.sameAccount(login) && it.password == login.password } != true) {
            cache.clear()
            completeSearch = null
        }
        this.login = login
        this.userAgent = userAgent
        _state.value = LibraryUiState(kind = kind, playlistId = playlistId)
        scope.launch(Dispatchers.IO) { progress.load() }
        loadCategories()
    }

    /** Leaving Movies or Series: nothing goes on loading. */
    fun close() {
        listOf(categoriesJob, itemsJob, searchJob, detailJob).forEach { it?.cancel() }
        _state.update { it.copy(playing = null, detail = null) }
    }

    fun switchKind(kind: LibraryKind) {
        val st = _state.value
        if (st.kind == kind) return
        detailJob?.cancel()
        searchJob?.cancel()
        itemsJob?.cancel()
        _state.value = LibraryUiState(kind = kind, playlistId = st.playlistId)
        loadCategories()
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
                _state.update { it.copy(detail = null) }
            }
            st.query.isNotEmpty() || st.results != null -> setQuery("")
            else -> return false
        }
        return true
    }

    // ---- the grid ----

    private fun loadCategories() {
        val kind = _state.value.kind
        val account = login ?: return
        categoriesJob?.cancel()
        itemsJob?.cancel()
        _state.update { it.copy(categories = Load.Loading, items = Load.Loading) }
        categoriesJob = scope.launch {
            val result = healing(
                "the ${noun(kind)} categories",
                failing = { failed ->
                    if (_state.value.kind == kind) _state.update { it.copy(categories = failed, items = failed) }
                }
            ) { cached("cat|${kind.name}", keep = true) { calls -> library.categories(account, kind, userAgent, calls) } }
            if (_state.value.kind != kind) return@launch
            when (result) {
                is LibraryResult.Ok -> {
                    _state.update { it.copy(categories = Load.Done(result.value)) }
                    // Continue watching first when there is something in it, else the first category.
                    withContext(Dispatchers.IO) { progress.load() }
                    val st = _state.value
                    val resume = WatchRules.continueWatching(progress.entries.value, st.playlistId.orEmpty(), kind).isNotEmpty()
                    selectCategory(if (resume) CONTINUE_KEY else result.value.firstOrNull()?.id ?: CONTINUE_KEY)
                }
                is LibraryResult.Failed -> {
                    log("Could not read the ${noun(kind)} categories: ${result.reason}")
                    val message = describe(result.problem, kind)
                    _state.update { it.copy(categories = Load.Failed(message), items = Load.Failed(message)) }
                }
            }
        }
    }

    fun selectCategory(key: String) {
        val kind = _state.value.kind
        val account = login ?: return
        itemsJob?.cancel()
        if (key == CONTINUE_KEY) {
            // Continue watching comes from what was watched here, not from the provider.
            _state.update { it.copy(categoryKey = key, items = Load.Done(emptyList())) }
            return
        }
        _state.update { it.copy(categoryKey = key, items = Load.Loading) }
        itemsJob = scope.launch {
            val result = healing(
                "a ${noun(kind)} category",
                failing = { failed ->
                    if (_state.value.kind == kind && _state.value.categoryKey == key) _state.update { it.copy(items = failed) }
                }
            ) { cached("items|${kind.name}|$key") { calls -> library.items(account, kind, key, userAgent, calls) } }
            if (_state.value.kind != kind || _state.value.categoryKey != key) return@launch
            _state.update {
                it.copy(
                    items = when (result) {
                        is LibraryResult.Ok -> Load.Done(result.value)
                        is LibraryResult.Failed -> {
                            log("Could not read a ${noun(kind)} category: ${result.reason}")
                            Load.Failed(describe(result.problem, kind))
                        }
                    }
                )
            }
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

    /** What is typed: searched for once typing pauses. */
    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(results = null) }
            return
        }
        searchJob = scope.launch {
            delay(SEARCH_PAUSE_MS)
            runSearch(query)
        }
    }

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
                results = when (result) {
                    is LibraryResult.Ok -> Load.Done(result.value)
                    is LibraryResult.Failed -> {
                        log("Could not search the ${noun(kind)}: ${result.reason}")
                        Load.Failed(describe(result.problem, kind))
                    }
                }
            )
        }
    }

    // ---- a film's or a series' page ----

    /** Opens [item]'s page; a series on the season of [focusEpisodeId] when given. */
    fun openItem(item: LibraryItem, focusEpisodeId: String? = null) {
        val account = login ?: return
        detailJob?.cancel()
        when (item.kind) {
            LibraryKind.MOVIES -> {
                _state.update { it.copy(detail = LibraryDetail.Movie(item, Load.Loading)) }
                detailJob = scope.launch {
                    val result = healing(
                        "a film's details",
                        failing = { failed ->
                            _state.update { st ->
                                val shown = st.detail as? LibraryDetail.Movie
                                if (shown?.item?.id != item.id) st else st.copy(detail = shown.copy(details = failed))
                            }
                        }
                    ) { cached("movie|${item.id}") { calls -> library.movieDetails(account, item.id, userAgent, calls) } }
                    _state.update { st ->
                        val shown = st.detail as? LibraryDetail.Movie
                        if (shown?.item?.id != item.id) return@update st
                        st.copy(detail = shown.copy(details = result.toLoad(LibraryKind.MOVIES, "film")))
                    }
                }
            }
            LibraryKind.SERIES -> {
                _state.update { it.copy(detail = LibraryDetail.Series(item, Load.Loading, focusEpisodeId = focusEpisodeId)) }
                detailJob = scope.launch {
                    val result = healing(
                        "a series' episodes",
                        failing = { failed ->
                            _state.update { st ->
                                val shown = st.detail as? LibraryDetail.Series
                                if (shown?.item?.id != item.id) st else st.copy(detail = shown.copy(details = failed))
                            }
                        }
                    ) { cached("series|${item.id}") { calls -> library.seriesDetails(account, item.id, userAgent, calls) } }
                    _state.update { st ->
                        val shown = st.detail as? LibraryDetail.Series
                        if (shown?.item?.id != item.id) return@update st
                        val details = result.toLoad(LibraryKind.SERIES, "series")
                        val seasons = (details as? Load.Done)?.value?.seasons.orEmpty()
                        val next = (details as? Load.Done)?.value?.let { nextEpisode(item.id, it, focusEpisodeId) }
                        st.copy(
                            detail = shown.copy(
                                details = details,
                                season = next?.season ?: seasons.firstOrNull()?.number,
                                focusEpisodeId = next?.id
                            )
                        )
                    }
                }
            }
        }
    }

    /** Opens what a Continue watching card stands for: the film's page, or the series on its next episode. */
    fun openWatched(entry: WatchEntry) {
        if (entry.isEpisode) {
            openItem(LibraryItem(LibraryKind.SERIES, entry.seriesId ?: return, entry.title, entry.posterUrl, null, null, null, null, 0), entry.id)
        } else {
            openItem(LibraryItem(LibraryKind.MOVIES, entry.id, entry.title, entry.posterUrl, null, null, null, entry.extension, 0))
        }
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
        makeRoomForPlayback()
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
                subtitle = "S${e.season} E${e.number} · ${e.title}",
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
        makeRoomForPlayback()
        _state.update { it.copy(playing = PlayRequest(queue, 0, start)) }
    }

    /**
     * On a low-memory box, the catalogue kept lets go of all but the categories as a film starts: the
     * film's buffer needs the room. What is on screen (the category, the page) stays, being shown; a
     * category opened after the film is read again.
     */
    private fun makeRoomForPlayback() {
        if (lowMemory) cache.trim()
    }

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
        val fullKey = "${login?.serverLabel}|${login?.username}|$key"
        val now = System.currentTimeMillis()
        cache.get(fullKey, now)?.let { return LibraryResult.Ok(it as T) }
        val result = fetch(read)
        if (result is LibraryResult.Ok) cache.put(fullKey, result.value as Any, now, keep)
        return result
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
        }
    }
}
