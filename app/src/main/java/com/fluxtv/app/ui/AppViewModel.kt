package com.fluxtv.app.ui

import android.app.ActivityManager
import android.app.Application
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fluxtv.app.AppContainer
import com.fluxtv.app.AppName
import com.fluxtv.app.thisDevice
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.FluxTvApplication
import com.fluxtv.app.ScreenOffPlaybackService
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.guide.GuideOutcome
import com.fluxtv.app.data.guide.GuideRepository
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.model.DiagnosticsEvent
import com.fluxtv.app.data.remote.LoadStep
import com.fluxtv.app.data.repository.MAX_CHANNEL_DIGITS
import com.fluxtv.app.data.repository.RefreshOutcome
import com.fluxtv.app.data.repository.RefreshProblem
import com.fluxtv.app.data.repository.accountNote
import com.fluxtv.app.data.settings.AccountNote
import com.fluxtv.app.data.settings.DEFAULT_PLAYLIST_NAME
import com.fluxtv.app.data.settings.FluxSettings
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.settings.newPlaylistId
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.SignIn
import com.fluxtv.app.data.xtream.XtreamClient
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.playback.BootSteps
import com.fluxtv.app.playback.BootTimeline
import com.fluxtv.app.playback.FluxPlayerController
import com.fluxtv.app.playback.NetworkStatus
import com.fluxtv.app.playback.PlaybackPhase
import com.fluxtv.app.playback.PlaybackStatus
import com.fluxtv.app.playback.PlayerFactory
import com.fluxtv.app.playback.streamRequestFor
import com.fluxtv.app.ui.easymode.ChannelSearchIndex
import com.fluxtv.app.ui.library.GridOrder
import com.fluxtv.app.ui.library.LibraryModel
import com.fluxtv.app.setup.AddStatus
import com.fluxtv.app.setup.PhoneSetupServer
import com.fluxtv.app.setup.localNetworkAddress
import com.fluxtv.app.setup.tvDisplayName
import com.fluxtv.app.update.InstallRoute
import com.fluxtv.app.update.UpdateStatus
import com.fluxtv.app.work.PlaylistRefreshWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * [LIBRARY]: Movies or Series, a provider account's films and series, with live TV stopped meanwhile.
 * [WELCOME]: MotionTV's quick setup, on its first run, before there is a playlist (see
 * [AppViewModel.welcomeFits] and ui/welcome/WelcomeScreen.kt).
 */
enum class AppMode { STARTING, WELCOME, EASY, ADMIN, LIBRARY }
/** [PLAYLISTS]: the Viewer's choice of playlist ([UiState.switchablePlaylists]), when Settings allows it. */
enum class EasyOverlay { NONE, CHANNEL_LIST, NUMBER_ENTRY, PLAYLISTS }

/** Where the Viewer's choice of another playlist is: loading it, or it could not be loaded. */
sealed interface PlaylistSwitch {
    val playlistId: String

    data class Loading(override val playlistId: String) : PlaylistSwitch

    data class Failed(override val playlistId: String, val message: String) : PlaylistSwitch
}
/**
 * Which column of the channel list has the D-pad focus: the channels, their categories, or the
 * Settings button at the far left (◀ from the categories).
 */
enum class BrowsePane { SETTINGS, CATEGORIES, CHANNELS }

/** Keys of the two built-in entries at the top of the category column; real categories use their own name. */
const val BROWSE_FAVORITES = "\u0000favorites"
const val BROWSE_ALL = "\u0000all"

/**
 * The real categories (playlist groups) of [sorted], in the order they first appear, each with its
 * channels. Worked out once per playlist change, off the main thread, rather than by the channel
 * list each time it opens.
 */
private fun groupsOf(sorted: List<Channel>): Map<String, List<Channel>> =
    sorted.filter { !it.group.isNullOrBlank() }.groupBy { it.group!! }

/**
 * The channels Easy Mode steps through: the favorites in favorites-only mode, unless the playlist in
 * use has none. Favorites belong to their playlist, and a playlist just put in use with none of its
 * own would otherwise leave nothing on screen at all.
 */
private fun lineupOf(channels: List<Channel>, favorites: Set<String>, favoritesOnly: Boolean): List<Channel> =
    if (!favoritesOnly) channels else channels.filter { it.stableId in favorites }.ifEmpty { channels }

/**
 * [lineupOf] for [UiState.lineup], kept from one state to the next while the playlist and the
 * favorites are the same lists. In favorites-only mode the lineup is read at each step through the
 * channels, on the main thread, and each read went through the whole playlist again, tens of
 * thousands of channels on some. The playlist and the favorites are held weakly, and so is a
 * lineup that is the whole playlist (none of its channels a favorite): a playlist a refresh replaced
 * is not kept in memory for it.
 */
internal object Lineups {
    private class Last(channels: List<Channel>, favorites: Set<String>, lineup: List<Channel>) {
        val channels = WeakReference(channels)
        val favorites = WeakReference(favorites)
        /** Null: the whole playlist. */
        val lineup: List<Channel>? = lineup.takeUnless { it === channels }
    }

    @Volatile
    private var last: Last? = null

    fun of(channels: List<Channel>, favorites: Set<String>, favoritesOnly: Boolean): List<Channel> {
        if (!favoritesOnly) return channels
        val kept = last
        if (kept != null && kept.channels.get() === channels && kept.favorites.get() === favorites) {
            return kept.lineup ?: channels
        }
        return lineupOf(channels, favorites, favoritesOnly = true).also { last = Last(channels, favorites, it) }
    }
}

/**
 * The programme guides to load ([sources]: none, for no guide), the playlist they are for, and its
 * [channels]: compared by identity, as a playlist refresh hands over a new list.
 */
private class GuideRequest(val sources: List<String>, val playlistId: String?, val channels: List<Channel>) {
    fun sameAs(other: GuideRequest): Boolean =
        sources == other.sources && playlistId == other.playlistId && channels === other.channels
}

/**
 * The phone setup session, while Settings shows its QR code. [address] is what the code holds: null
 * while it starts, and when the TV has no network address or no port. [typedAddress] is what the
 * screen says to type without a camera: the TV's address and port alone (`192.168.1.20:8790`), whose
 * page asks for [tvCode]. [ended]: the session is over (time ran out, FluxTV left the screen, or too
 * many wrong codes were typed) and the phone page no longer answers.
 */
data class PhoneSetup(
    val address: String? = null,
    val typedAddress: String? = null,
    val tvName: String,
    val tvCode: String,
    val starting: Boolean = true,
    val ended: Boolean = false
)

/**
 * "Use this playlist" has loaded [name] ([count] channels) and put it in use: Settings offers to watch
 * it, and starts TV by itself after a moment, as for the first playlist.
 */
data class Switched(val playlistId: String, val name: String, val count: Int)

data class UiState(
    val mode: AppMode = AppMode.STARTING,
    val overlay: EasyOverlay = EasyOverlay.NONE,
    val channels: List<Channel> = emptyList(),
    /** The playlist's categories in first-appearance order, each with its channels (see [groupsOf]). */
    val groups: Map<String, List<Channel>> = emptyMap(),
    /** [channels] ready to be searched by name or number, in the background (see [ChannelSearchIndex]). */
    val searchIndex: ChannelSearchIndex = ChannelSearchIndex.EMPTY,
    val favorites: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    val currentChannel: Channel? = null,
    /**
     * The channel watched before [currentChannel], where the remote's last-channel key (and in
     * FluxTV ◀) go ([AppViewModel.previousChannel]); null until a channel has been changed. Possibly gone from
     * [channels] since, after a refresh or another playlist put in use: look it up there.
     */
    val previousChannelId: String? = null,
    val playback: PlaybackStatus = PlaybackStatus(),
    val showInfoBanner: Boolean = false,
    /**
     * The banner is of a key held down that steps faster than Now and Next can be read: it shows the
     * channel's number, logo and name only, and the channel the hold stops on comes with them again.
     */
    val briefBanner: Boolean = false,
    val numberEntry: String = "",
    val transientMessage: String? = null,
    val browsePane: BrowsePane = BrowsePane.CHANNELS,
    val settings: FluxSettings = FluxSettings(),
    val startupMessage: String = "Starting television…",
    val lastUpdatedMs: Long = 0L,
    /**
     * The last refresh of the playlist in use, when it put no list in use (it could not load, or the
     * list it brought was held back), for Settings → Playlists to say beside "Updated"; null after
     * one that did.
     */
    val refreshProblem: RefreshProblem? = null,
    val isRefreshing: Boolean = false,
    /**
     * Where the playlist load a screen waits on is (Settings, the first start, Easy Mode with no
     * channels yet): null while none is, or before it has begun. Background refreshes leave it alone.
     */
    val loadProgress: LoadStep? = null,
    val lastRefreshMessage: String? = null,
    /** A playlist is set but none could be loaded, and none was saved before: FluxTV keeps trying. */
    val firstLoadFailed: Boolean = false,
    /** How adding the last playlist went (Settings, and the phone page). */
    val addStatus: AddStatus? = null,
    /** The playlist "Use this playlist" last put in use, while Settings is still open on it. */
    val switched: Switched? = null,
    /** The Viewer's choice of another playlist, while it loads or after it failed. */
    val playlistSwitch: PlaylistSwitch? = null,
    /** How the account of the playlist open in Settings stands, for an account with a provider. */
    val accountCheck: AccountCheck? = null,
    val phoneSetup: PhoneSetup? = null,
    /**
     * The picture is in its picture-in-picture window, over other apps (MotionTV on a phone or tablet,
     * see PictureInPicture): Easy Mode shows the picture alone.
     */
    val pictureInPicture: Boolean = false,
    /**
     * The phone's picture is small, in the bottom corner over the channel list, which takes the
     * screen (MotionTV on a phone or tablet, see TouchEasyModeScreen): Back on the picture put it
     * there, and a tap on it brings it back. The channel plays on in it; only the layout changes.
     */
    val miniPlayer: Boolean = false,
    /**
     * The small player was closed with its ×: the channel is stopped, and stays stopped until one is
     * chosen, which then plays in the small player again. Only ever with [miniPlayer].
     */
    val playerClosed: Boolean = false
) {
    /**
     * The account the playlist in use signs in to, when it is one with a provider (an Xtream Codes
     * panel): Movies and Series are offered for it. Null for any other playlist.
     */
    val libraryLogin: XtreamLogin? by lazy {
        settings.activePlaylist?.takeIf { it.type != "file" }?.let { XtreamLogin.fromLink(it.url) }
    }

    val libraryAvailable: Boolean get() = libraryLogin != null

    /**
     * The playlists the Viewer may choose between in Easy Mode: all of them, once Settings → Playlists
     * allows it and there are two or more; otherwise none, and Easy Mode names no playlist.
     */
    val switchablePlaylists: List<SavedPlaylist>
        get() = if (settings.viewerSwitching && settings.playlists.size >= 2) settings.playlists else emptyList()

    /** Channels the Viewer may reach in Easy Mode (favorites-only aware), ordered by number. */
    val lineup: List<Channel>
        get() = Lineups.of(channels, favorites, favoritesOnly)

    /** Category (playlist group) of the channel being watched, if it has one. */
    val currentGroup: String?
        get() = currentChannel?.group?.takeIf { it.isNotBlank() }

    /**
     * Category the channel list opens on: Favorites in favorites-only mode (if this playlist has any),
     * else the watched channel's.
     */
    val browseStartKey: String
        get() = if (favoritesOnly && channels.any { it.stableId in favorites }) BROWSE_FAVORITES
        else currentGroup ?: BROWSE_ALL

    /**
     * The channel a number typed with the remote tunes to (REQ-REM-005): one the Viewer can reach
     * first, else any channel with that number. Number entry shows it as the digits come, and OK goes
     * to it, so what is shown is where OK goes.
     */
    fun channelNumbered(number: Int): Channel? =
        lineup.firstOrNull { it.number == number } ?: channels.firstOrNull { it.number == number }

    /**
     * Whether the digits typed so far can only mean one channel, so number entry need not wait for
     * more: a channel has that number and no longer number starts with them (with 1, 10 and 25, "25"
     * is decided, "1" is not). Checked against every channel, as [channelNumbered] reaches any of
     * them. A leading 0 always waits, and so does a number no channel has. At the last digit
     * [MAX_CHANNEL_DIGITS] allows, a longer number can no longer follow, so any channel named is
     * decided (MTV-018): "1234" waits while 12345 exists, "12345" tunes without waiting for a sixth.
     */
    fun numberEntryDecided(entry: String): Boolean {
        if (entry.isEmpty() || entry[0] == '0') return false
        val typed = entry.toIntOrNull() ?: return false
        var exists = false
        for (channel in channels) {
            var n = channel.number
            if (n == typed) {
                exists = true
                continue
            }
            if (entry.length >= MAX_CHANNEL_DIGITS) continue
            while (n > typed) n /= 10
            if (n == typed && channel.number > typed) return false
        }
        return exists
    }
}

/**
 * The most digits number entry takes (MTV-018): [MAX_CHANNEL_DIGITS], the widest number the channel
 * allocator hands out. A further digit is no longer a longer number, so the last one taken ends it.
 */
const val NUMBER_ENTRY_DIGITS = MAX_CHANNEL_DIGITS

/**
 * Single source of UI truth and the Easy Mode state machine (§25).
 *
 * STARTING -> restore last channel -> WATCHING; OK or Back opens the two-pane CHANNEL LIST on the
 * current channel's category; recovery returns to WATCHING. Everything the Viewer can do routes
 * through here so each remote button maps to one consistent action (REQ-REM-001/002).
 */
class AppViewModel(
    application: Application,
    private val container: AppContainer
) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _state.asStateFlow()

    val controller: FluxPlayerController get() = container.playerController

    /**
     * The programme guide, for the banner's Now / Next. Like the diagnostics, it is not copied into
     * [UiState]: the banner and Settings collect it themselves.
     */
    val guide: StateFlow<Guide> get() = container.guideRepository.guide

    /**
     * [guide], made for the lineup on TV, not for the playlist still in Settings: during a switch the
     * new channels can be on TV before the settings hold them, and the guide there is belongs to the
     * old playlist until the new one's arrives. Every Now / Next on TV reads it; while another
     * playlist's guide stands, it has none, and the banner, list rows and More show placeholders.
     */
    val displayedGuide: StateFlow<Guide> get() = container.displayedGuide

    /** The playlist the channels on TV are from, which during a switch can be ahead of Settings. */
    val displayedPlaylistId: String? get() = container.channelRepository.playlistId
    val guideLoading: StateFlow<Boolean> get() = container.guideRepository.loading
    val guideProblem: StateFlow<String?> get() = container.guideRepository.problem

    /** The programme guides the playlist in use names, for Settings to say whether it names any. */
    val playlistGuideUrls: StateFlow<List<String>> get() = container.channelRepository.guideUrls

    /**
     * Whether FluxTV is on screen: from the activity's resume to its stop (standby, Home, another app).
     * What heals by itself in the background (Movies and Series' reads) only tries while it is.
     */
    private val onScreen = MutableStateFlow(false)

    /**
     * The live channel FluxTV shows: on screen (its picture-in-picture window included), in Easy Mode,
     * and not stopped with the small player's ×. Null in Settings, Movies and Series, and off screen.
     * Where ⏭ ⏮ from outside the screen change the channel (ChannelKeySession).
     */
    val liveChannelOnScreen: Flow<Channel?> = combine(_state, onScreen) { st, on ->
        if (on && st.mode == AppMode.EASY && !st.playerClosed) st.currentChannel else null
    }.distinctUntilChanged()

    /** Movies and Series (AppMode.LIBRARY). */
    val library = LibraryModel(
        container.xtreamLibrary,
        container.catalogueStore,
        container.watchProgress,
        viewModelScope,
        lowMemory = (application.getSystemService(ActivityManager::class.java)?.memoryClass ?: 0) in 1..PlayerFactory.LOW_MEMORY_HEAP_MB,
        network = container.networkMonitor.status,
        networkReturns = container.networkMonitor.returns,
        onScreen = onScreen
    ) { message ->
        container.diagnosticsStore.append(DiagnosticsEvent(System.currentTimeMillis(), null, "library", message))
    }

    /**
     * The frame rate of what is on screen, for the TV's refresh-rate matching: a film's while Movies
     * or Series plays one, else the channel's, said by its stream or measured from its frames. Nothing
     * (0: none plays, or its rate could not be found) puts the TV back in its own mode.
     */
    val videoFrameRate: Flow<Float> = combine(
        container.playerController.videoFrameRate,
        library.videoFrameRate,
        _state.map { it.mode == AppMode.LIBRARY }.distinctUntilChanged()
    ) { live, film, inLibrary -> if (inLibrary) film else live }

    /** Whether Android reports a network, for the film player to start again once it is back. */
    val networkStatus: StateFlow<NetworkStatus> get() = container.networkMonitor.status

    /**
     * Goes up each time the network comes back, or another takes over: posters and logos that could
     * not be loaded meanwhile are asked for again, and the film player reconnects a stall at once.
     */
    val networkReturns: StateFlow<Int> get() = container.networkMonitor.returns

    /** The app's HTTP client, for the film player: the same connections and timeouts as the channels. */
    val httpClient: okhttp3.OkHttpClient get() = container.httpClient

    /** FluxTV's own updates, for Settings → Updates and the "Updating FluxTV…" screen. */
    val updates: StateFlow<UpdateStatus> get() = container.updateManager.status

    /** The FluxTV running now: "1.1.64 (build 64)". */
    val installedVersion: String get() = container.updateManager.installedLabel

    private var bannerJob: Job? = null
    private var guideJob: Job? = null
    private var firstLoadJob: Job? = null
    private var lastChannelJob: Job? = null
    private var numberJob: Job? = null
    private var transientJob: Job? = null

    /** The tune of the channel a quick run of steps stopped on, waiting for the run to end ([step]). */
    private var runTuneJob: Job? = null
    private val stepRun = StepRun(QUICK_STEP_MS)
    private var currentChannelId: String? = null
    private var previousChannelId: String? = null
    private var started = false

    /** FluxTV is on screen to be watched: resumed, or showing the channel in its picture-in-picture window. */
    private var resumed = false
    private var videoSurfaceReady = false
    private var retuneWhenOnScreen = false

    /** FluxTV has left the screen (stopped), until it is back (resumed). */
    private var leftScreen = false

    /**
     * Coming back on screen is FluxTV opening, for Preferences → When MotionTV opens: it left the screen
     * because the TV went into standby ([onActivityStop]), or its icon or the TV turning on brought it
     * back ([onOpenedAgain]). Then it comes back on the chosen channel ([channelToResume]) rather than
     * the one left. Coming back from anywhere else (Back, the recent apps, Settings) goes on with the
     * channel left.
     */
    private var opensAgain = false

    /** Set while a channel chosen without a video surface waits for one (see [tuneTo]). */
    private var tuneAwaitsSurface = false
    private var surfaceWatchJob: Job? = null

    /**
     * Bumped to have Easy Mode throw its video view away and build a new one, which comes with a
     * new surface: see [watchForSurface].
     */
    private val _surfaceGeneration = MutableStateFlow(0)
    val surfaceGeneration: StateFlow<Int> = _surfaceGeneration.asStateFlow()

    /** Asks the activity to recreate itself, the last resort when no video surface comes back. */
    private val _recreateWanted = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val recreateWanted: SharedFlow<Unit> = _recreateWanted.asSharedFlow()

    /** Set while a playlist is being added, so a phone cannot send a second one meanwhile. */
    private val adding = AtomicBoolean(false)

    /** The load whose steps [UiState.loadProgress] shows: the last one to report (see [withLoadProgress]). */
    @Volatile
    private var loadProgressOwner: Any? = null
    private var phoneServer: PhoneSetupServer? = null
    private var phoneSessionJob: Job? = null
    private var accountJob: Job? = null

    init {
        container.networkMonitor.start()
        viewModelScope.launch {
            container.channelRepository.channels
                // Sorting and grouping tens of thousands of channels is kept off the main thread.
                .map { chs -> chs.sortedBy { c -> c.number }.let { sorted -> sorted to groupsOf(sorted) } }
                .flowOn(Dispatchers.Default)
                .collect { (sorted, groups) ->
                    // The channel on screen keeps up with the playlist: a refresh can move it to a new
                    // address, which retries and re-tunes should then use.
                    val current = _state.value.currentChannel?.let { cur -> sorted.firstOrNull { it.stableId == cur.stableId } }
                    _state.update {
                        it.copy(
                            channels = sorted,
                            groups = groups,
                            searchIndex = ChannelSearchIndex(sorted),
                            currentChannel = current ?: it.currentChannel
                        )
                    }
                    current?.let { container.playerController.updateChannel(it) }
                }
        }
        viewModelScope.launch {
            container.channelRepository.lastUpdatedMs.collect { t -> _state.update { it.copy(lastUpdatedMs = t) } }
        }
        viewModelScope.launch {
            container.channelRepository.lastProblem.collect { p -> _state.update { it.copy(refreshProblem = p) } }
        }
        viewModelScope.launch {
            container.settingsRepository.settings.collect { s ->
                _state.update { it.copy(settings = s, favorites = s.favorites, favoritesOnly = s.favoritesOnly) }
                container.playerController.setMaxVideoHeight(s.maxVideoHeight)
                container.playerController.setUserAgent(s.effectiveUserAgent)
                container.playerController.setEvenVolume(s.evenVolume)
                library.setHiddenLanguages(s.hiddenLanguages)
            }
        }
        viewModelScope.launch {
            container.playerController.status.collect { st -> _state.update { it.copy(playback = st) } }
        }
        viewModelScope.launch {
            container.playerController.playlistReloadWanted.collect { reloadPlaylistForRecovery() }
        }
        viewModelScope.launch {
            container.playerController.noPictureOnScreen.collect {
                // The view's surface is gone or was never given back: a new view, and the channel is
                // tuned again once its surface is in place.
                if (!resumed || _state.value.mode != AppMode.EASY || _state.value.currentChannel == null) return@collect
                retuneWhenOnScreen = true
                videoSurfaceReady = false
                container.playerController.onPause()
                _surfaceGeneration.update { it + 1 }
                watchForSurface()
            }
        }
        viewModelScope.launch {
            container.playerController.decoderSurfaceRebuildWanted.collect {
                // The FFmpeg renderer has drawn to the view's surface, and no decoder can start on
                // that surface again: a new view, and the channel is tuned again once its surface is
                // in place (see FluxPlayerController.decoderSurfaceRebuildWanted).
                if (!resumed || _state.value.mode != AppMode.EASY || _state.value.currentChannel == null) return@collect
                retuneWhenOnScreen = true
                videoSurfaceReady = false
                container.playerController.onPause()
                _surfaceGeneration.update { it + 1 }
                watchForSurface()
            }
        }
        viewModelScope.launch {
            container.updateManager.status.map { it.updatingOnScreen }.distinctUntilChanged().collect { covering ->
                if (!covering) return@collect
                // "Updating FluxTV…" has taken the screen and Android is about to close FluxTV: the
                // channel stops now instead of playing on unseen. Should the update fail, the
                // channel is tuned again once the picture is back, as after Settings.
                numberJob?.cancel()
                _state.update { it.copy(overlay = EasyOverlay.NONE, numberEntry = "") }
                if (_state.value.currentChannel != null && !_state.value.playerClosed) retuneWhenOnScreen = true
                container.playerController.onStop()
            }
        }
        // The diagnostics figures and history are not copied in here: they change many times per
        // channel change, and every change would hand Easy Mode a new state for data only the
        // Diagnostics screen shows. That screen collects them from the player itself.
        start()
    }

    // ---------- startup (§4) ----------

    private fun start() {
        if (started) return
        started = true
        viewModelScope.launch {
            // A FluxTV update downloaded earlier goes in first, behind "Updating FluxTV…": the TV has
            // just been turned on, and FluxTV comes back by itself on the new version. This returns
            // at once when there is none to install now, or when it could not be installed, and TV
            // starts as usual (UpdateManager.installAtStart).
            container.updateManager.installAtStart()
            // The next look for updates, once the first channel has had its time.
            container.updateManager.onAppStarted()
            val s = container.settingsRepository.settings.first()
            BootSteps.mark(BootTimeline.Phase.SETTINGS)
            _state.update {
                it.copy(
                    settings = s,
                    favorites = s.favorites,
                    favoritesOnly = s.favoritesOnly,
                    startupMessage = "Starting television…"
                )
            }
            withContext(Dispatchers.IO) { container.channelRepository.loadFromCache(s.activePlaylistId) }
            BootSteps.mark(BootTimeline.Phase.CACHE_READ)
            // The saved guide is read alongside: the banner of the first channel can do without it.
            launch { container.guideRepository.loadFromCache(s.activePlaylistId) }
            keepGuideCurrent()

            val playlist = s.activePlaylist?.takeIf { s.isConfigured }
            if (playlist == null) {
                // First run: an administrator must add a playlist before there is anything to watch.
                // MotionTV opens on its quick setup for that; otherwise Settings opens where one is added.
                _state.update { it.copy(mode = if (welcomeFits(s)) AppMode.WELCOME else AppMode.ADMIN) }
                return@launch
            }

            val startedFromCache = container.channelRepository.channels.value.isNotEmpty()
            var firstLoad: RefreshOutcome? = null
            if (!startedFromCache) {
                _state.update { it.copy(startupMessage = "Preparing television…") }
                // A first download can take minutes over a slow line. It is waited for a bounded time
                // only (REQ-START-006/007); then Easy Mode opens, with Settings reachable, while it
                // carries on, and the channel is tuned when it lands. Awaiting it, rather than the
                // download itself, is what lets the wait end on time: the download cannot be cut short.
                val loading = async {
                    withLoadProgress { onProgress -> container.channelRepository.refresh(playlist, s.effectiveUserAgent, onProgress) }
                }
                firstLoad = withTimeoutOrNull(FIRST_LOAD_WAIT_MS) { loading.await() }
                if (firstLoad == null) {
                    _state.update { it.copy(mode = AppMode.EASY, isRefreshing = true) }
                    firstLoad = loading.await()
                    _state.update { it.copy(isRefreshing = false) }
                }
            }

            val sorted = withContext(Dispatchers.Default) { container.channelRepository.channels.value.sortedBy { it.number } }
            BootSteps.mark(BootTimeline.Phase.SORTED)

            // Settings may have been opened during a long first load; it is left open.
            _state.update { if (it.mode == AppMode.STARTING) it.copy(mode = AppMode.EASY) else it }
            if (sorted.isEmpty()) {
                // Nothing saved from before, and the download failed. Settings says why.
                firstLoad?.let { outcome -> _state.update { it.copy(lastRefreshMessage = describe(outcome)) } }
                recoverFirstLoad()
                return@launch
            }
            tuneStartChannel(s, sorted)

            // Started from the cache: pick up provider updates in the background. After a first load
            // the playlist has just been fetched, and is not fetched twice.
            if (startedFromCache) launch { refreshAfterStart(s.refreshIntervalHours) }
        }
    }

    /**
     * Tunes the channel FluxTV starts on: the one last watched in the playlist in use, else the first
     * of the lineup. Each playlist remembers its own. [opening]: FluxTV is opening, rather than
     * putting another playlist in use, so the channel chosen in Preferences → When MotionTV opens
     * comes first, where there is one (see StartChannel.kt).
     */
    private fun tuneStartChannel(s: FluxSettings, sorted: List<Channel>, opening: Boolean = true) {
        val lineup = lineupOf(sorted, s.favorites, s.favoritesOnly)
        val chosen = if (opening) chosenStartChannelId(s) else null
        val target = startChannelOf(lineup, s.lastChannelStableId, chosen) ?: return
        if (opening) BootSteps.mark(BootTimeline.Phase.START_CHANNEL)
        if (resumed && _state.value.mode == AppMode.EASY) tuneTo(target) else tuneWhenBack(target)
    }

    /** The channel chosen to open on, while Preferences → When MotionTV opens says A chosen channel. */
    private fun chosenStartChannelId(s: FluxSettings): String? =
        if (BuildConfig.CHOSEN_START_CHANNEL && s.openOnChosenChannel) s.startChannelStableId else null

    /**
     * A playlist is set, but none could be loaded and none was saved before: typically the TV started
     * FluxTV before its network was up. Easy Mode used to say "add your playlist", though one was set,
     * and nothing tried again until the periodic job, hours later. Now it says FluxTV is trying, tries
     * again as soon as the network is back and at growing intervals meanwhile, and tunes in once a
     * playlist has loaded, whichever way it came (these tries, the periodic job, or Settings).
     */
    private fun recoverFirstLoad() {
        if (firstLoadJob?.isActive == true) return
        firstLoadJob = viewModelScope.launch {
            _state.update { it.copy(firstLoadFailed = true) }
            val retries = launch {
                var waitMs = FIRST_LOAD_RETRY_MS
                var returnsBefore = container.networkMonitor.returns.value
                while (true) {
                    awaitRetry(waitMs, returnsBefore)
                    waitMs = (waitMs * 2).coerceAtMost(FIRST_LOAD_RETRY_MAX_MS)
                    // The playlist in use, then: never another one in its place (REQ-NET, Easy Mode
                    // protection), however long this lasts.
                    val s = container.settingsRepository.settings.first()
                    // Taken before the try, so that a network back while it was failing counts.
                    returnsBefore = container.networkMonitor.returns.value
                    if (s.isConfigured) s.activePlaylist?.let { container.channelRepository.refresh(it, s.effectiveUserAgent) }
                }
            }
            val loaded = _state.first { it.channels.isNotEmpty() }.channels
            retries.cancel()
            _state.update {
                it.copy(
                    firstLoadFailed = false,
                    // The failure Settings has been showing is over, whichever way the playlist came.
                    lastRefreshMessage = if (it.isRefreshing) it.lastRefreshMessage
                    else describe(RefreshOutcome.Success(loaded.size))
                )
            }
            // Leaving Settings tunes a channel itself if the playlist came in while it was open.
            if (_state.value.currentChannel == null) {
                tuneStartChannel(container.settingsRepository.settings.first(), loaded)
            }
        }
    }

    /**
     * Waits [ms] before the next try, or less if the network comes back meanwhile, or another takes
     * over: since [returnsBefore], the count of returns when the last try started.
     */
    private suspend fun awaitRetry(ms: Long, returnsBefore: Int) {
        val cameBack = withTimeoutOrNull(ms) { container.networkMonitor.returns.first { it != returnsBefore } }
        // A network that has only just connected can need a moment more before addresses resolve.
        if (cameBack != null) delay(NETWORK_SETTLE_MS)
    }

    /**
     * The start-up refresh. It no longer runs the moment the first channel is tuned: the download and
     * the parse took the network and the CPU from that channel's start on a weak box. A cache younger
     * than the refresh interval is left to the periodic job; an older one is refreshed once the
     * channel plays (or has had a minute to), and a little after.
     */
    private suspend fun refreshAfterStart(intervalHours: Int) {
        val ageMs = System.currentTimeMillis() - container.channelRepository.lastUpdatedMs.value
        // A TV's clock can be wrong until it has synced after power-on: an age below zero is unknown.
        if (ageMs in 0 until intervalHours * HOUR_MS) return
        withTimeoutOrNull(FIRST_PLAY_WAIT_MS) {
            container.playerController.status.first { it.phase == PlaybackPhase.PLAYING }
        }
        delay(STARTUP_REFRESH_DELAY_MS)
        // Read again: Settings may have changed the playlist's link meanwhile, or put another in use.
        val settings = container.settingsRepository.settings.first()
        val playlist = settings.activePlaylist ?: return
        container.channelRepository.refresh(playlist, settings.effectiveUserAgent, inBackground = true) {
            val current = container.settingsRepository.settings.first().activePlaylist
            current?.id == playlist.id && current.url == playlist.url && current.type == playlist.type
        }
    }

    /**
     * The channel on screen keeps being refused or not found, and the player asks for the playlist
     * again (FluxPlayerController.playlistReloadWanted): the provider may have moved the channel or
     * renewed the token in its address. A new entry reaches the player through the channels'
     * collector in init. The outcome goes to the Diagnostics history, without the link, which can
     * hold credentials.
     */
    private suspend fun reloadPlaylistForRecovery() {
        val settings = container.settingsRepository.settings.first()
        val playlist = settings.activePlaylist ?: return
        val outcome = container.channelRepository.refresh(playlist, settings.effectiveUserAgent) {
            val current = container.settingsRepository.settings.first().activePlaylist
            current?.id == playlist.id && current.url == playlist.url && current.type == playlist.type
        }
        val result = when (outcome) {
            is RefreshOutcome.Success -> "Playlist reloaded: ${channelsText(outcome.count)}" +
                (outcome.account?.let { " (${XtreamClient.describe(it)})" } ?: "")
            is RefreshOutcome.Failed -> outcome.heldBack?.let { held ->
                "Playlist reload held back: the new list has only ${held.kept} of the " +
                    "${channelsText(held.before)} there are; keeping them"
            } ?: ("Playlist reload failed" +
                (outcome.httpCode?.let { " (HTTP $it)" } ?: "") +
                (outcome.account?.let { " (${XtreamClient.describe(it)})" } ?: "") +
                if (outcome.keptExisting) ": keeping the channels there are" else "")
        }
        // What the sign-in said of the account tells the refusal screen why, where the channel's own
        // answer (403, mostly) could not.
        container.playerController.logPlaylistReload(result, refusalHint(outcome))
    }

    // ---------- programme guide ----------

    /**
     * Keeps the programme guide of the playlist in use loaded: the one Settings sets for it, else the
     * ones the playlist names. It starts once the first channel plays (or has had a minute to), so a
     * large guide does not hold up the picture, loads the guide when it is missing, made for another
     * playlist or link, or half a day old, and looks again every hour. A guide that would not load is
     * tried again then too.
     *
     * A playlist switch hands over its channels and its guide links one after the other, so for a
     * moment the new playlist looks as if it had the old one's guide. A change is only acted on once
     * nothing else has changed for a moment; should a download still be running then, stopping it
     * leaves neither a half-read guide nor a late one in place of the guide there is.
     */
    private fun keepGuideCurrent() {
        if (guideJob != null) return
        guideJob = viewModelScope.launch {
            withTimeoutOrNull(FIRST_PLAY_WAIT_MS) {
                container.playerController.status.first { it.phase == PlaybackPhase.PLAYING }
            }
            delay(GUIDE_START_DELAY_MS)
            val repository = container.channelRepository
            combine(repository.guideUrls, repository.channels, container.settingsRepository.settings) { fromPlaylist, channels, s ->
                // The playlist the channels are from, which during a switch can be ahead of Settings.
                val id = repository.playlistId
                val set = s.playlists.firstOrNull { it.id == id }?.guideUrl.orEmpty()
                GuideRequest(if (set.isNotBlank()) listOf(set) else fromPlaylist, id, channels)
            }
                .distinctUntilChanged { old, new -> old.sameAs(new) }
                .collectLatest { request ->
                    delay(GUIDE_SETTLE_MS)
                    while (true) {
                        // Taken before the download, so that a network back while it was failing counts.
                        val returnsBefore = container.networkMonitor.returns.value
                        if (updateGuide(request)) {
                            delay(GUIDE_CHECK_MS)
                        } else {
                            // One that failed is tried again at the hourly look, or as soon as the
                            // network is back: a TV that started before its Wi-Fi, or lost it for a
                            // moment, had no Now / Next for up to an hour after it came back.
                            val back = withTimeoutOrNull(GUIDE_CHECK_MS) {
                                container.networkMonitor.returns.first { it != returnsBefore }
                            }
                            if (back != null) delay(NETWORK_SETTLE_MS)
                        }
                    }
                }
        }
    }

    /** False when the guide was to be downloaded and could not be. */
    private suspend fun updateGuide(request: GuideRequest): Boolean {
        val guides = container.guideRepository
        if (request.sources.isEmpty()) {
            if (guides.guide.value.updatedAtMs != 0L) guides.clear()
            return true
        }
        val channels = request.channels
        if (channels.isEmpty()) return true
        if (guides.isCurrent(request.sources, request.playlistId, GuideRepository.MAX_AGE_MS)) {
            // Channels the playlist gained since the guide was fetched have no programmes in it. A
            // guide fetched within the hour is left as it is, so that a playlist that keeps changing
            // does not have the guide fetched over and over; the hourly look comes back to it.
            val age = System.currentTimeMillis() - guides.guide.value.updatedAtMs
            if (age < GUIDE_CHECK_MS || guides.covers(channels)) return true
        }
        val outcome = guides.refresh(request.sources, request.playlistId, channels, _state.value.settings.effectiveUserAgent)
        // Links are not logged: a guide's link can carry the provider's user name and password.
        val message = when (outcome) {
            is GuideOutcome.Loaded ->
                "Programme guide loaded: ${channelsText(outcome.channelCount)}" +
                    (if (outcome.brokenOff) " (the guide broke off part-way)" else "") +
                    (if (outcome.truncated) " (more entries were left out than the TV keeps)" else "")
            is GuideOutcome.Failed -> "Could not load the programme guide: ${outcome.reason}"
        }
        container.diagnosticsStore.append(DiagnosticsEvent(System.currentTimeMillis(), null, "guide", message))
        return outcome is GuideOutcome.Loaded
    }

    // ---------- tuning ----------

    /**
     * A tune the Viewer chose now: it is a fresh selection, so overlays and a half-typed number give
     * way to it, as does a step still waiting to tune (MTV-019). The delayed commit of a step's own
     * channel goes through [commitStepTune] instead, which keeps newer input.
     */
    fun tuneTo(channel: Channel) {
        runTuneJob?.cancel()
        runTuneJob = null
        if (currentChannelId != null && currentChannelId != channel.stableId) previousChannelId = currentChannelId
        currentChannelId = channel.stableId
        numberJob?.cancel()
        _state.update {
            it.copy(
                currentChannel = channel,
                previousChannelId = previousChannelId,
                overlay = EasyOverlay.NONE,
                numberEntry = "",
                transientMessage = null,
                // A channel chosen after the small player was closed plays in it again.
                playerClosed = false
            )
        }
        if (!videoSurfaceReady) {
            // Nowhere to show the picture yet: playing now would run the decoder with sound under a
            // black screen. The channel is tuned once the surface is in place ([retuneIfReturning]),
            // and a surface that does not come is rebuilt ([watchForSurface]). The dots show meanwhile.
            retuneWhenOnScreen = true
            tuneAwaitsSurface = true
            container.playerController.showWaitingForPicture(channel)
            if (resumed && _state.value.mode == AppMode.EASY) watchForSurface()
            saveLastChannel(LAST_CHANNEL_SAVE_DELAY_MS)
            showBanner(channel)
            return
        }
        container.playerController.playChannel(channel)
        saveLastChannel(LAST_CHANNEL_SAVE_DELAY_MS)
        showBanner(channel)
    }

    /**
     * The delayed tune of a channel a step run already selected (the last of CH+ CH−, a key held
     * down): the Viewer chose it when stepping, so it goes to the picture whatever has opened since,
     * but it is not a fresh selection and must not undo what the Viewer did after stepping — a
     * channel list or a number being typed stays on screen (MTV-019). A tune of another channel
     * meanwhile has superseded it ([tuneTo] cancelled this job), and a smaller player × stopped
     * everything for good ([closePlayer]); then nothing plays.
     */
    private fun commitStepTune(channel: Channel) {
        if (currentChannelId != channel.stableId) return
        if (!videoSurfaceReady) {
            // Nowhere to show the picture: as tuneTo, the channel is tuned once the surface is in
            // place ([retuneIfReturning]), a surface that does not come is rebuilt ([watchForSurface]).
            retuneWhenOnScreen = true
            tuneAwaitsSurface = true
            container.playerController.showWaitingForPicture(channel)
            if (resumed && _state.value.mode == AppMode.EASY) watchForSurface()
            saveLastChannel(LAST_CHANNEL_SAVE_DELAY_MS)
            return
        }
        container.playerController.playChannel(channel)
        saveLastChannel(LAST_CHANNEL_SAVE_DELAY_MS)
    }

    /**
     * The channel banner, for a while: longer when it has the guide's Now / Next to read, which takes
     * longer than a channel's name. Whether it has them is asked when it would go, not when it comes:
     * just after start-up the saved guide can arrive while the first banner is on screen.
     */
    private fun showBanner(channel: Channel, brief: Boolean = false) {
        _state.update { it.copy(showInfoBanner = true, briefBanner = brief) }
        bannerJob?.cancel()
        bannerJob = viewModelScope.launch {
            delay(BANNER_MS)
            // Only the guide of the lineup on TV: another playlist's, still there during a switch,
            // must not read as this channel's Now / Next, nor keep the banner on screen longer.
            val hasGuide = container.displayedGuide.value.nowAndNext(channel, System.currentTimeMillis()) != null
            if (hasGuide) delay(BANNER_WITH_GUIDE_MS - BANNER_MS)
            _state.update { it.copy(showInfoBanner = false) }
        }
    }

    /**
     * The remote's Info or Guide key: the banner of the channel on screen, with what is on now and
     * next; pressed again while it shows, it goes.
     */
    fun toggleChannelInfo() {
        val st = _state.value
        val channel = st.currentChannel ?: return
        if (st.overlay != EasyOverlay.NONE) return
        if (st.showInfoBanner) {
            bannerJob?.cancel()
            _state.update { it.copy(showInfoBanner = false) }
        } else {
            showBanner(channel)
        }
    }

    /**
     * The banner of the channel on screen, without hiding it if it shows already: ◀ on the picture
     * (in FluxTV while there is no channel to go back to), so that the key is still seen to answer.
     */
    fun showChannelInfo() {
        val st = _state.value
        val channel = st.currentChannel ?: return
        if (st.overlay != EasyOverlay.NONE) return
        showBanner(channel)
    }

    private val _okHeldSince = MutableStateFlow(0L)

    /**
     * When OK went down on the TV's picture ([android.os.SystemClock.elapsedRealtime]), while it is
     * held down; 0 otherwise. Let go after [HOLD_FOR_SETTINGS_MS], it opens Settings (`MainActivity`).
     * Easy Mode fills a ring meanwhile, so that holding is seen to do something.
     */
    val okHeldSince: StateFlow<Long> = _okHeldSince.asStateFlow()

    fun setOkHeldSince(at: Long) {
        _okHeldSince.value = at
    }

    /**
     * Remembers the current channel for the next start, after [delayMs]. Saved straight away on every
     * zap, each step through the channels rewrote (and synced) the settings file and sent the
     * settings round the app again; a channel only zapped past is not worth either.
     */
    private fun saveLastChannel(delayMs: Long) {
        val id = currentChannelId ?: return
        // Kept with the playlist the channel is from, even if another is put in use meanwhile.
        val playlistId = container.channelRepository.playlistId ?: return
        lastChannelJob?.cancel()
        lastChannelJob = viewModelScope.launch {
            delay(delayMs)
            // A channel that cannot be remembered does not disturb the Viewer; it is just not saved.
            saved("the last channel") { container.settingsRepository.setLastChannel(playlistId, id) }
        }
    }

    /**
     * Picked in the channel list: the channel already on screen just closes the list instead of
     * restarting, and plays on if something had paused it (e.g. another app taking the sound). In the
     * phone's small player, it is also made big again, as a tap on the small player does; any other
     * channel plays in the small player.
     */
    fun selectChannel(channel: Channel) {
        val phase = _state.value.playback.phase
        val showing = phase == PlaybackPhase.PLAYING || phase == PlaybackPhase.BUFFERING || phase == PlaybackPhase.PREPARING
        if (channel.stableId == currentChannelId && showing) {
            closeOverlay()
            expandPlayer()
            container.playerController.onResume()
            // Choosing the channel already on screen is a way to see what is on it.
            showBanner(channel)
        } else {
            tuneTo(channel)
        }
    }

    fun channelUp() = step(1, held = false)
    fun channelDown() = step(-1, held = false)

    /**
     * CH+ or CH− held down: a step, at the pace the hold has reached (HeldZapPace), of which only the
     * last is tuned ([step]). [fast]: too fast to read what is on, which the banner leaves out.
     */
    fun channelStepHeld(upward: Boolean, fast: Boolean = false) = step(if (upward) 1 else -1, held = true, brief = fast)

    /**
     * The remote's last-channel key, and in FluxTV ◀ on the picture: back to the channel watched before, and
     * pressed again, back to the one left. False when there is none to go back to (nothing has been
     * changed yet, or that channel is gone from the playlist).
     */
    fun previousChannel(): Boolean {
        val id = previousChannelId ?: return false
        val channel = _state.value.channels.firstOrNull { it.stableId == id } ?: return false
        tuneTo(channel)
        return true
    }

    /**
     * One channel on or back. A lone step tunes at once. A quick run of steps (see [StepRun]) shows
     * each channel's banner as it comes, and tunes only the one it stops on, once no step has come
     * for [QUICK_STEP_MS] ([HELD_STEP_WAIT_MS] for a key held down, which steps every half second).
     * Each tune opens a connection to the provider, and an account that allows one at a time could
     * be refused while the provider is still closing the last; five presses to go five on opened five.
     */
    private fun step(direction: Int, held: Boolean, brief: Boolean = false) {
        val channel = stepFrom(_state.value.lineup, currentChannelId, direction) ?: return
        if (!stepRun.step(SystemClock.elapsedRealtime(), held)) {
            tuneTo(channel)
            return
        }
        // As tuneTo does, without the tune: the channel is the current one, its banner on screen.
        if (currentChannelId != null && currentChannelId != channel.stableId) previousChannelId = currentChannelId
        currentChannelId = channel.stableId
        numberJob?.cancel()
        _state.update {
            it.copy(
                currentChannel = channel,
                previousChannelId = previousChannelId,
                overlay = EasyOverlay.NONE,
                numberEntry = "",
                transientMessage = null
            )
        }
        showBanner(channel, brief)
        runTuneJob?.cancel()
        // Off screen or in Settings when the run ends, the channel is tuned on the way back. Movies or
        // Series opened meanwhile cancels it, so that it does not open a second connection to the
        // provider under the film; the channel still starts by itself on the way back, being the
        // current one (openLibrary, then closeLibrary's retuneIfReturning). The small player's ×
        // cancels it for good, as it stops any channel.
        runTuneJob = viewModelScope.launch {
            delay(if (held) HELD_STEP_WAIT_MS else QUICK_STEP_MS)
            runTuneJob = null
            // The commit keeps newer overlays and number entry, and a newer tune cancels this job
            // (its channel differs, or [tuneTo] itself cancelled it): the explicit selection wins.
            if (resumed && _state.value.mode == AppMode.EASY) commitStepTune(channel) else tuneWhenBack(channel)
        }
    }

    // ---------- overlays ----------

    /** OK or Back while watching: the two-pane list, on the watched channel's category, focus on its channels. */
    fun openChannelList() {
        if (_state.value.channels.isEmpty()) return
        _state.update { it.copy(overlay = EasyOverlay.CHANNEL_LIST, browsePane = BrowsePane.CHANNELS) }
    }

    fun setBrowsePane(pane: BrowsePane) = _state.update { it.copy(browsePane = pane) }

    fun closeOverlay() {
        numberJob?.cancel()
        // A playlist still loading carries on, and is said when it is on; a failure is said once only.
        _state.update {
            it.copy(overlay = EasyOverlay.NONE, numberEntry = "", playlistSwitch = it.playlistSwitch as? PlaylistSwitch.Loading)
        }
    }

    // ---------- the Viewer's choice of playlist ----------

    /** The channel list's Playlists: the saved playlists to choose from, when Settings allows it. */
    fun openPlaylists() {
        if (_state.value.switchablePlaylists.isEmpty()) return
        numberJob?.cancel()
        _state.update {
            it.copy(overlay = EasyOverlay.PLAYLISTS, numberEntry = "", playlistSwitch = it.playlistSwitch as? PlaylistSwitch.Loading)
        }
    }

    /**
     * The Viewer chose a playlist. As Use this playlist in Settings: it is loaded first, and replaces
     * the one on TV only once it has loaded, so one that will not load leaves TV as it was. Then TV
     * goes on with that playlist's own last channel, and says which playlist is on.
     */
    fun watchPlaylist(id: String) {
        val st = _state.value
        val s = st.settings
        val playlist = st.switchablePlaylists.firstOrNull { it.id == id } ?: return
        if (id == s.activePlaylistId) {
            closeOverlay()
            return
        }
        // Busy, here, before anything is launched: OK pressed twice must not switch twice.
        if (st.isRefreshing) return
        _state.update { it.copy(isRefreshing = true, playlistSwitch = PlaylistSwitch.Loading(id)) }
        viewModelScope.launch {
            // A switch whose settings would not hold is told of apart: the playlist itself loaded.
            val outcome = try {
                switchTo(playlist, s)
            } catch (e: SettingNotSaved) {
                null
            }
            when (outcome) {
                is RefreshOutcome.Success -> {
                    _state.update {
                        it.copy(
                            isRefreshing = false,
                            playlistSwitch = null,
                            overlay = if (it.overlay == EasyOverlay.PLAYLISTS) EasyOverlay.NONE else it.overlay
                        )
                    }
                    showTransient("Now watching “${playlist.name}”")
                }
                is RefreshOutcome.Failed -> {
                    // The Viewer is told plainly; why is in Diagnostics, for whoever looks after the TV.
                    val still = s.activePlaylist?.let { " Still watching “${it.name}”." } ?: ""
                    val message = "“${playlist.name}” could not be loaded just now.$still"
                    // In the panel while it is open; closed meanwhile, for a moment over the picture.
                    val failed = PlaylistSwitch.Failed(id, message)
                    _state.update {
                        it.copy(isRefreshing = false, playlistSwitch = failed.takeIf { _ -> it.overlay == EasyOverlay.PLAYLISTS })
                    }
                    if (_state.value.overlay != EasyOverlay.PLAYLISTS) showTransient(message)
                }
                null -> {
                    val still = s.activePlaylist?.let { " Still watching “${it.name}”." } ?: ""
                    val message = "“${playlist.name}” is on, but could not be saved on this TV. Try again.$still"
                    val failed = PlaylistSwitch.Failed(id, message)
                    _state.update {
                        it.copy(isRefreshing = false, playlistSwitch = failed.takeIf { _ -> it.overlay == EasyOverlay.PLAYLISTS })
                    }
                    if (_state.value.overlay != EasyOverlay.PLAYLISTS) showTransient(message)
                }
            }
        }
    }

    // ---------- the phone's small player (MotionTV) ----------

    /** Whether there is a small player: MotionTV on a phone or tablet, never on a TV. */
    private val miniPlayerAvailable: Boolean
        get() = BuildConfig.MINI_PLAYER && !container.isTelevision

    /**
     * Back on the phone's picture: it goes small, into the bottom corner, and the channel list takes
     * the screen. The channel plays on as it is: the same player and video view, only drawn smaller.
     */
    fun minimizePlayer() {
        val st = _state.value
        if (!miniPlayerAvailable || st.miniPlayer || st.mode != AppMode.EASY || st.currentChannel == null) return
        numberJob?.cancel()
        _state.update { it.copy(miniPlayer = true, overlay = EasyOverlay.NONE, numberEntry = "") }
    }

    /** A tap on the small player: the picture big again, the channel playing on in it. */
    fun expandPlayer() {
        val st = _state.value
        if (!st.miniPlayer || st.playerClosed) return
        _state.update { it.copy(miniPlayer = false) }
    }

    /**
     * The small player's ×: it goes, and the channel stops. Nothing starts it again by itself, neither
     * a return to the app nor one from Settings: it stays stopped while the list is browsed, until a
     * channel is chosen, which then plays in the small player again ([tuneTo]).
     */
    fun closePlayer() {
        val st = _state.value
        if (!st.miniPlayer || st.playerClosed) return
        bannerJob?.cancel()
        runTuneJob?.cancel()
        surfaceWatchJob?.cancel()
        retuneWhenOnScreen = false
        tuneAwaitsSurface = false
        _state.update { it.copy(playerClosed = true, showInfoBanner = false) }
        container.playerController.stopByViewer()
    }

    // ---------- number entry (REQ-REM-005) ----------

    fun onDigit(digit: Int) {
        val current = _state.value
        val base = if (current.overlay == EasyOverlay.NUMBER_ENTRY) current.numberEntry else ""
        // The most digits the allocator hands out: a longer entry cannot mean a longer number, so
        // the extra digit is not swallowed silently — the last allowed digit simply ends it (MTV-018).
        val entry = (base + digit.toString()).take(MAX_CHANNEL_DIGITS)
        _state.update { it.copy(overlay = EasyOverlay.NUMBER_ENTRY, numberEntry = entry, showInfoBanner = false) }
        numberJob?.cancel()
        // No longer number starts with these digits: tune now rather than wait for ones that cannot come.
        if (_state.value.numberEntryDecided(entry)) {
            confirmNumberEntry()
            return
        }
        numberJob = viewModelScope.launch {
            delay(2500)
            confirmNumberEntry()
        }
    }

    fun confirmNumberEntry() {
        numberJob?.cancel()
        val number = _state.value.numberEntry.toIntOrNull()
        if (number == null) {
            closeOverlay()
            return
        }
        val target = _state.value.channelNumbered(number)
        if (target != null) {
            tuneTo(target)
        } else {
            _state.update { it.copy(overlay = EasyOverlay.NONE, numberEntry = "") }
            showTransient("No channel $number")
        }
    }

    private fun showTransient(message: String) {
        _state.update { it.copy(transientMessage = message) }
        transientJob?.cancel()
        transientJob = viewModelScope.launch {
            delay(2500)
            _state.update { it.copy(transientMessage = null) }
        }
    }

    // ---------- favorites ----------

    /**
     * Favorites belong to the playlist the channel is from. [announce]: say what changed, in words,
     * after a long press, which changes it with little else to show it happened: nothing at all on a
     * touch screen, and on the TV only the ★ at the end of the row in focus.
     */
    fun toggleFavorite(channel: Channel, announce: Boolean = false) {
        val playlistId = container.channelRepository.playlistId ?: return
        if (announce) {
            val was = channel.stableId in _state.value.favorites
            // The name set apart, so that an Arabic one does not carry the words after it to its side.
            val name = "\u2068${channel.name}\u2069"
            showTransient(if (was) "$name removed from Favorites" else "$name added to Favorites")
        }
        viewModelScope.launch {
            if (!saved("a favorite") { container.settingsRepository.toggleFavorite(playlistId, channel.stableId) })
                settingNotSaved("Could not save Favorites just now. Try again.")
        }
    }

    // ---------- recovery (REQ-REC-005) ----------

    fun retryCurrent() = container.playerController.retryNow()

    /** Play on, after the Viewer or Android paused the channel (headphones unplugged, another app's sound). */
    fun resumePlayback() = container.playerController.resumeLive()

    /** The phone's Pause button: pause the channel, or play it on. */
    fun togglePause() = container.playerController.togglePause()

    // ---------- admin ----------

    // ---------- Movies and Series ----------

    /**
     * Opens Movies or Series for the account in use. Live TV is stopped, not paused, so that its
     * connection to the provider is closed before a film opens one (an account may allow one screen),
     * and it is tuned again on the way back, as after Settings.
     */
    fun openLibrary(kind: LibraryKind) {
        val st = _state.value
        val login = st.libraryLogin ?: return
        val playlist = st.settings.activePlaylist ?: return
        numberJob?.cancel()
        runTuneJob?.cancel()
        if (st.currentChannel != null && !st.playerClosed) retuneWhenOnScreen = true
        container.playerController.stopForOtherPlayback(if (kind == LibraryKind.MOVIES) "Movies" else "Series")
        _state.update { it.copy(mode = AppMode.LIBRARY, overlay = EasyOverlay.NONE, numberEntry = "", switched = null) }
        library.open(login, playlist.id, kind, st.settings.effectiveUserAgent)
    }

    /** Back in Movies or Series: one step back there, or back to live TV from its grid. */
    fun libraryBack() {
        if (!library.back()) closeLibrary()
    }

    fun closeLibrary() {
        if (_state.value.mode != AppMode.LIBRARY) return
        library.close()
        _state.update { it.copy(mode = AppMode.EASY) }
        // The channel comes back once the picture's new surface is in place (retuneIfReturning).
        if (retuneIfReturning()) return
        // The surface may not have come back yet, and the activity was never left for it to arrive
        // through onActivityResume: watch for it here too, as onActivityResume does.
        if (retuneWhenOnScreen && !videoSurfaceReady && resumed) watchForSurface()
        if (_state.value.currentChannel == null) {
            val lineup = _state.value.lineup
            if (lineup.isNotEmpty()) tuneTo(lineup.first())
        }
    }

    fun requestAdmin() {
        numberJob?.cancel()
        _state.update { it.copy(mode = AppMode.ADMIN, overlay = EasyOverlay.NONE, switched = null) }
        container.playerController.onPause()
    }

    /**
     * Leaves Settings for TV. With still no playlist and no channels, MotionTV goes back to its quick
     * setup instead, which is where a first playlist is added: TV would have nothing to show.
     */
    fun exitAdmin() {
        if (welcomeFits(_state.value.settings) && container.channelRepository.channels.value.isEmpty()) {
            stopPhoneSetup()
            _state.update { it.copy(mode = AppMode.WELCOME, switched = null) }
            return
        }
        startWatching()
    }

    /**
     * The quick setup has added the first playlist: TV starts on it, as it does when Settings is left.
     * Not asked of [welcomeFits], whose settings can arrive just after the playlist does.
     */
    fun finishWelcome() = startWatching()

    /**
     * Opens Settings from the quick setup, for what it leaves out (a playlist file, a name, the player
     * name a provider wants, the PIN). Settings opens where a playlist is added, and Back from its menu
     * comes back to the quick setup while there is still none ([exitAdmin]).
     */
    fun openSettingsFromWelcome() {
        stopPhoneSetup()
        requestAdmin()
    }

    /**
     * MotionTV's quick setup (AppMode.WELCOME) takes the place of Settings on a first run: there is no
     * playlist yet to protect, and no PIN. Once a PIN is set, Settings and its PIN come first, as before.
     */
    private fun welcomeFits(s: FluxSettings): Boolean =
        BuildConfig.QUICK_SETUP && s.playlists.isEmpty() && s.adminPin.isBlank()

    private fun startWatching() {
        stopPhoneSetup()
        _state.update { it.copy(mode = AppMode.EASY, switched = null) }
        if (retuneIfReturning()) return
        // Settings took the video surface away, so the channel is re-tuned once the new one is in
        // place; resuming the paused stream before that only played a moment of stale sound.
        if (!retuneWhenOnScreen) container.playerController.onResume()
        // Should that new surface never come, watch for it here too: the activity was never left,
        // so onActivityResume will not arm the watchdog on the way back from Settings.
        if (retuneWhenOnScreen && !videoSurfaceReady && resumed) watchForSurface()
        if (_state.value.currentChannel == null) {
            val lineup = _state.value.lineup
            if (lineup.isNotEmpty()) tuneTo(lineup.first())
        }
    }

    // ---------- playlists (Settings → Playlists) ----------

    /** A screen of Settings → Playlists has opened: what the last one said is not carried over. */
    fun clearPlaylistMessages() = _state.update { st ->
        st.copy(lastRefreshMessage = null, addStatus = st.addStatus.takeIf { it == AddStatus.Checking }, switched = null)
    }

    /** A link (or a file path) typed on the TV. */
    fun addTypedPlaylist(link: String, name: String, type: String) {
        startAdd(link.trim(), name, type, fromPhone = false)
    }

    /**
     * An account with a provider, signed in to with the server, user name and password the provider
     * gave. It is saved as the account's playlist link (see [XtreamLogin.link]), so from then on it is
     * a playlist like any other.
     */
    fun addSignIn(server: String, username: String, password: String, name: String) {
        if (adding.get()) return
        val login = XtreamLogin.fromParts(server, username, password)
        if (login == null) {
            _state.update { it.copy(addStatus = AddStatus.Failed(signInFormProblem(server, username, password))) }
            return
        }
        startAdd(login.link(), name, "url", fromPhone = false)
    }

    /**
     * Checks [link] and saves it as a new playlist. Called on the phone page's thread too: false when
     * another link is still being checked. The result goes to [UiState.addStatus], which the phone
     * reads, and [AddStatus.Checking] is there before this returns, for the phone's next request.
     */
    private fun startAdd(link: String, name: String, type: String, fromPhone: Boolean): Boolean {
        if (!adding.compareAndSet(false, true)) return false
        _state.update { it.copy(addStatus = AddStatus.Checking) }
        viewModelScope.launch {
            try {
                val result = addPlaylist(link, name, type, fromPhone)
                _state.update { it.copy(addStatus = result) }
            } catch (e: IOException) {
                log("Could not add a playlist: ${e.javaClass.simpleName}")
                _state.update { it.copy(addStatus = AddStatus.Failed("Could not save the playlist on this TV just now. Try again.")) }
            } finally {
                adding.set(false)
            }
        }
        return true
    }

    /**
     * A playlist is saved only once it has loaded, so a link that does not work changes nothing. It is
     * not put in use either, unless it is the first: then there is nothing it could replace, and TV
     * starts on it. Replacing a playlist in use takes "Use this playlist".
     */
    private suspend fun addPlaylist(link: String, name: String, type: String, fromPhone: Boolean): AddStatus {
        if (link.isEmpty()) return AddStatus.Failed("Enter the playlist link first.")
        linkProblem(link, type, fromPhone)?.let { return AddStatus.Failed(it) }
        val s = container.settingsRepository.settings.first()
        s.playlists.firstOrNull { sameLink(it, link, type) }?.let { return AddStatus.AlreadySaved(it.id, it.name) }

        val playlist = SavedPlaylist(
            id = newPlaylistId(),
            name = name.trim().ifBlank { defaultName(link, s.playlists) },
            url = link,
            type = type
        )
        val first = s.activePlaylist == null
        val outcome = withLoadProgress { onProgress ->
            if (first) container.channelRepository.activate(playlist, userAgent = s.effectiveUserAgent, onProgress = onProgress, stageCache = true)
            else container.channelRepository.check(link, type, s.effectiveUserAgent, onProgress)
        }
        if (outcome !is RefreshOutcome.Success) {
            val problem = describeProblem(outcome as RefreshOutcome.Failed, isAccountLink(link, type))
            log("Could not add “${playlist.name}”${if (fromPhone) " from a phone" else ""}: ${outcome.reason}")
            return AddStatus.Failed(problem)
        }
        // With what the provider said about the account, for Settings → Playlists. If this TV's
        // storage would not take it, the loaded channels still play, and the Viewer is told to save
        // again; nothing is assumed saved that was not. Only once the settings hold the playlist may
        // its channels be written for the next start, so a save that fails leaves the cache with what
        // the settings still name.
        val kept = saved("“${playlist.name}”") {
            container.settingsRepository.addPlaylist(playlist.copy(account = outcome.accountNote()), activate = first)
        }
        if (first) container.channelRepository.settleStagedCache(kept)
        if (!kept) {
            log("Loaded “${playlist.name}”, but could not save it")
            return AddStatus.Failed("“${playlist.name}” loaded, but could not be saved on this TV. Try again.")
        }
        log(
            "Added “${playlist.name}”${if (fromPhone) " from a phone" else ""} (${channelsText(outcome.count)})" +
                if (first) ", now in use" else ""
        )
        if (first) {
            _state.update { it.copy(firstLoadFailed = false, lastRefreshMessage = null) }
            tuneActivePlaylist()
        }
        // With the provider's sign-in (direct method), its films and series are read while the
        // Viewer watches TV: Movies and Series then open on their categories at once.
        if (isAccountLink(link, type)) {
            val login = XtreamLogin.fromLink(link)
            if (login != null) library.prefetchAll(login, playlist.id, s.effectiveUserAgent)
        }
        return AddStatus.Added(playlist.id, playlist.name, outcome.count, inUse = first)
    }

    /** The provider's address ("provider.tv"), which tells playlists apart better than a number. */
    private fun defaultName(link: String, saved: List<SavedPlaylist>): String {
        val host = runCatching { Uri.parse(link).host }.getOrNull()?.removePrefix("www.")
        val base = host?.takeIf { it.isNotBlank() } ?: DEFAULT_PLAYLIST_NAME
        if (saved.none { it.name == base }) return base
        var n = 2
        while (saved.any { it.name == "$base ($n)" }) n++
        return "$base ($n)"
    }

    /**
     * "Use this playlist": it is loaded first, and only once it has loaded does it replace the one in
     * use, so a playlist that will not load leaves TV as it was. Back in Easy Mode, TV resumes this
     * playlist's own last channel, else its first.
     */
    fun usePlaylist(id: String) {
        val s = _state.value.settings
        val playlist = s.playlists.firstOrNull { it.id == id } ?: return
        // Busy, here, before anything is launched: OK pressed twice must not switch twice.
        if (_state.value.isRefreshing || playlist.id == s.activePlaylistId) return
        _state.update { it.copy(isRefreshing = true, lastRefreshMessage = null, switched = null) }
        viewModelScope.launch {
            // A switch whose settings would not hold is told of apart: the playlist itself loaded.
            val outcome = try {
                switchTo(playlist, s)
            } catch (e: SettingNotSaved) {
                null
            }
            when (outcome) {
                is RefreshOutcome.Success -> {
                    // Said by the card that offers to watch it (SwitchedCard), rather than in a line.
                    val done = Switched(playlist.id, playlist.name, outcome.count)
                    _state.update { it.copy(isRefreshing = false, switched = done) }
                }
                is RefreshOutcome.Failed -> {
                    val message = describeProblem(outcome, isAccountLink(playlist.url, playlist.type)) +
                        (s.activePlaylist?.let { " Still using “${it.name}”." } ?: "")
                    _state.update { it.copy(isRefreshing = false, lastRefreshMessage = message) }
                }
                null -> _state.update {
                    it.copy(isRefreshing = false, lastRefreshMessage = "“${playlist.name}” loaded, but could not be put in use on this TV. Try again.")
                }
            }
        }
    }

    /**
     * Loads [playlist] and, once it has loaded, puts it in use in place of the one on TV, and tunes its
     * own last channel (at once in Easy Mode, else once Settings is left). Nothing changes if it fails.
     */
    private suspend fun switchTo(playlist: SavedPlaylist, s: FluxSettings): RefreshOutcome {
        val outcome = withLoadProgress { onProgress ->
            container.channelRepository.activate(playlist, userAgent = s.effectiveUserAgent, onProgress = onProgress, stageCache = true)
        }
        when (outcome) {
            is RefreshOutcome.Success -> {
                // The channels are already on TV and keep playing; only this TV's record of which
                // playlist is in use is at risk. If it will not hold, the Viewer is told to save
                // again rather than the choice quietly vanishing on the next start — and its cache
                // keeps the playlist the settings still name, so the next start shows that one.
                val kept = saved("“${playlist.name}” as the playlist in use") {
                    container.settingsRepository.setActivePlaylist(playlist.id)
                }
                container.channelRepository.settleStagedCache(kept)
                container.playerController.playlistChanged()
                if (kept) log("Now using “${playlist.name}” (${channelsText(outcome.count)})")
                tuneActivePlaylist()
                if (!kept) throw SettingNotSaved()
            }
            is RefreshOutcome.Failed -> log("Could not switch to “${playlist.name}”: ${outcome.reason}")
        }
        return outcome
    }

    /**
     * Chooses the channel to resume once Settings is left: the one last watched in the playlist in use.
     * Another playlist is not FluxTV opening, so not its chosen channel either.
     */
    private suspend fun tuneActivePlaylist() {
        // The switch has already put its channels on the repository; a settings read that will not
        // come must not end the switch as a crash. The last channel known to the state is tuned.
        val s = try {
            container.settingsRepository.settings.first()
        } catch (e: IOException) {
            log("Could not read the settings for tuning: ${e.javaClass.simpleName}")
            null
        } ?: return
        val sorted = withContext(Dispatchers.Default) { container.channelRepository.channels.value.sortedBy { it.number } }
        tuneStartChannel(s, sorted, opening = false)
    }

    fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            if (!saved("a new name") { container.settingsRepository.renamePlaylist(id, clean) })
                _state.update { it.copy(lastRefreshMessage = "Could not save the new name just now. Try again.") }
        }
    }

    /**
     * A new link for a saved playlist, kept only once it has loaded. For the playlist in use, its
     * channels are replaced there and then; another one is only checked.
     */
    fun editPlaylistLink(id: String, link: String, type: String) {
        val newLink = link.trim()
        val s = _state.value.settings
        val playlist = s.playlists.firstOrNull { it.id == id } ?: return
        if (newLink.isEmpty() || _state.value.isRefreshing) return
        if (newLink == playlist.url && type == playlist.type) return
        s.playlists.firstOrNull { it.id != id && sameLink(it, newLink, type) }?.let { other ->
            val what = if (isAccountLink(newLink, type)) "This account" else "This link"
            _state.update { it.copy(lastRefreshMessage = "$what is already saved, as “${other.name}”.") }
            return
        }
        _state.update { it.copy(isRefreshing = true, lastRefreshMessage = null) }
        viewModelScope.launch {
            try {
                val inUse = id == s.activePlaylistId
                val edited = playlist.copy(url = newLink, type = type)
                // The same provider's list at a new link: its channels keep their numbers.
                val outcome = withLoadProgress { onProgress ->
                    if (inUse) container.channelRepository.activate(edited, keepNumbers = true, userAgent = s.effectiveUserAgent, onProgress = onProgress, stageCache = true)
                    else container.channelRepository.check(newLink, type, s.effectiveUserAgent, onProgress)
                }
                val message = when (outcome) {
                    is RefreshOutcome.Success -> {
                        // The new channels are already in use if it was the one on TV; the save that
                        // keeps them for the next start is told of if this TV would not take it —
                        // and its cache then keeps the link the settings still name.
                        val kept = saved("the new link") {
                            container.settingsRepository.setPlaylistLink(id, newLink, type, outcome.accountNote())
                        }
                        if (inUse) container.channelRepository.settleStagedCache(kept)
                        if (inUse) container.playerController.playlistChanged()
                        log("New link for “${playlist.name}” (${channelsText(outcome.count)})")
                        when {
                            !kept && isAccountLink(newLink, type) -> "The new sign-in loaded, but could not be saved on this TV. Try again."
                            !kept -> "The new link loaded, but could not be saved on this TV. Try again."
                            isAccountLink(newLink, type) -> "Sign-in saved: ${channelsText(outcome.count)}."
                            else -> "Link saved: ${channelsText(outcome.count)}."
                        }
                    }
                    is RefreshOutcome.Failed ->
                        if (isAccountLink(newLink, type)) describeProblem(outcome, signIn = true) + " The sign-in was not changed."
                        else describeProblem(outcome) + " The link was not changed."
                }
                _state.update { it.copy(isRefreshing = false, lastRefreshMessage = message) }
            } finally {
                // However this ends, the line under the form cannot stay busy.
                if (_state.value.isRefreshing) _state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    /**
     * A new server, user name or password for a saved account, kept only once its channels have
     * loaded, like a new link (see [editPlaylistLink]). The stream format its link asked for stays.
     */
    fun editSignIn(id: String, server: String, username: String, password: String) {
        val playlist = _state.value.settings.playlists.firstOrNull { it.id == id } ?: return
        val typed = XtreamLogin.fromParts(server, username, password)
        if (typed == null) {
            _state.update { it.copy(lastRefreshMessage = signInFormProblem(server, username, password)) }
            return
        }
        val login = XtreamLogin.fromLink(playlist.url)?.withSignIn(typed.server, typed.username, typed.password) ?: typed
        editPlaylistLink(id, login.link(), "url")
    }

    /**
     * Asks the provider how the account of playlist [id] stands, for its screen in Settings: whether
     * the subscription is active, until when, and on how many screens at once. Nothing is asked for a
     * playlist that is not an account.
     */
    fun checkAccount(id: String) {
        accountJob?.cancel()
        val s = _state.value.settings
        val playlist = s.playlists.firstOrNull { it.id == id }
        val login = playlist?.takeIf { it.type != "file" }?.let { XtreamLogin.fromLink(it.url) }
        if (login == null) {
            _state.update { it.copy(accountCheck = null) }
            return
        }
        _state.update { it.copy(accountCheck = AccountCheck.Checking(id)) }
        accountJob = viewModelScope.launch {
            val signIn = withContext(Dispatchers.IO) { container.xtreamClient.signIn(login, s.effectiveUserAgent) }
            // Kept with the playlist too, for the line under it in Settings → Playlists. A note that
            // cannot be written is only a note: what the provider said is still shown here.
            AccountNote.of(signIn, System.currentTimeMillis())?.let { note ->
                try { container.settingsRepository.noteAccount(id, note) } catch (_: IOException) { }
            }
            val check = when (signIn) {
                is SignIn.Accepted -> AccountCheck.Known(id, accountText(signIn.account), ok = true)
                is SignIn.Refused -> AccountCheck.Known(id, accountProblemText(signIn.problem), ok = false)
                is SignIn.Unreachable -> AccountCheck.Known(id, accountProblemText(AccountProblem.Unreachable), ok = false)
                // Some servers only offer the playlist: its channels can still load.
                is SignIn.NoInterface -> AccountCheck.Known(id, "The provider's server does not say how the account stands.", ok = true)
            }
            _state.update { it.copy(accountCheck = check) }
        }
    }

    /** What is missing from a sign-in typed or sent from a phone, in plain words. */
    private fun signInFormProblem(server: String, username: String, password: String): String = when {
        server.isBlank() -> "Enter the server address your provider gave you."
        XtreamLogin.parseServer(server) == null ->
            "That is not a server address. It looks like provider.example:8080, sometimes with http:// in front."
        username.isBlank() || password.isBlank() -> "Enter the user name and password your provider gave you."
        else -> "Check the server address, user name and password."
    }

    /**
     * Whether [playlist] is [link] already: the same link, or the same account with a provider (the same
     * server and user name), however its link is written.
     */
    private fun sameLink(playlist: SavedPlaylist, link: String, type: String): Boolean {
        if (playlist.url == link) return true
        if (playlist.type == "file" || type == "file") return false
        val saved = XtreamLogin.fromLink(playlist.url) ?: return false
        val other = XtreamLogin.fromLink(link) ?: return false
        return saved.sameAccount(other)
    }

    /** Deletes a saved playlist; the one in use cannot be, until another is put in use. */
    fun deletePlaylist(id: String) {
        viewModelScope.launch {
            val name = try {
                container.settingsRepository.settings.first().playlists.firstOrNull { it.id == id }?.name
            } catch (e: IOException) {
                log("Could not read the playlists: ${e.javaClass.simpleName}")
                null
            }
            // The delete and the forgetting below are one act for the Viewer: if the storage would not
            // take the delete, nothing after it happens either.
            val deleted = try {
                container.settingsRepository.deletePlaylist(id)
            } catch (e: IOException) {
                log("Could not delete “${name ?: "the playlist"}”: ${e.javaClass.simpleName}")
                false
            }
            if (deleted) {
                // What was watched of its films and series goes with it, and what was kept of them.
                container.watchProgress.forgetPlaylist(id)
                val playlist = name?.let { n -> _state.value.settings.playlists.firstOrNull { it.name == n && it.id == id } }
                playlist?.url?.let(XtreamLogin::fromLink)?.let { login ->
                    withContext(Dispatchers.IO) { container.catalogueStore.forget(login) }
                }
                log("Deleted “$name”")
                _state.update { it.copy(lastRefreshMessage = "Deleted “$name”.") }
            } else {
                _state.update { it.copy(lastRefreshMessage = "Could not delete “${name ?: "the playlist"}” just now. Try again.") }
            }
        }
    }

    fun refreshNow() {
        val playlist = _state.value.settings.activePlaylist ?: return
        if (_state.value.isRefreshing) return
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true, lastRefreshMessage = null) }
            val outcome = withLoadProgress { onProgress ->
                // Asked for here, with the result on screen: a list lacking most of the channels is put
                // in use at once, rather than held back as one nobody waits for is.
                container.channelRepository.refresh(playlist, _state.value.settings.effectiveUserAgent, onProgress, manual = true)
            }
            _state.update { it.copy(isRefreshing = false, lastRefreshMessage = describe(outcome)) }
            // Whatever the refresh found, the account line follows it.
            if (isAccountLink(playlist.url, playlist.type)) checkAccount(playlist.id)
            recoverIfNothingLoaded(outcome)
        }
    }

    // ---------- phone setup ----------

    /**
     * Opens the setup session behind the QR code: the phone page answers until [stopPhoneSetup], for
     * at most [PHONE_SETUP_MS], and while FluxTV stays on screen.
     */
    fun startPhoneSetup() {
        stopPhoneSetup()
        val app = getApplication<Application>()
        val tvName = tvDisplayName(app)
        val server = PhoneSetupServer(
            tvName = tvName,
            device = if (container.isTelevision) "TV" else "device",
            status = { _state.value.addStatus },
            submit = { link, name -> startAdd(link, name, "url", fromPhone = true) },
            signInProblem = { server, username, password -> signInFormProblem(server, username, password) },
            // MotionTV's phone page also offers one box for whatever the provider sent.
            offerPaste = BuildConfig.QUICK_SETUP,
            // Someone on the network trying codes: this session ends, and the TV says so.
            onTooManyCodes = { ended -> viewModelScope.launch { if (phoneServer === ended) endPhoneSetup() } }
        )
        phoneServer = server
        _state.update {
            it.copy(
                phoneSetup = PhoneSetup(tvName = tvName, tvCode = server.tvCode),
                addStatus = it.addStatus.takeIf { status -> status == AddStatus.Checking }
            )
        }
        phoneSessionJob = viewModelScope.launch {
            val typed = withContext(Dispatchers.IO) {
                val host = localNetworkAddress(app)
                val port = if (host != null) server.start() else null
                if (host != null && port != null) "$host:$port" else null
            }
            val address = typed?.let { "http://$it/${server.token}" }
            _state.update {
                it.copy(phoneSetup = it.phoneSetup?.copy(address = address, typedAddress = typed, starting = false))
            }
            if (address == null) {
                server.stop()
                phoneServer = null
                return@launch
            }
            log("Phone setup started")
            delay(PHONE_SETUP_MS)
            endPhoneSetup()
        }
    }

    /** The session is over, but its screen stays, saying so, with a way to start a new one. */
    private fun endPhoneSetup() {
        val server = phoneServer ?: return
        phoneSessionJob?.cancel()
        server.stop()
        phoneServer = null
        _state.update { it.copy(phoneSetup = it.phoneSetup?.copy(ended = true)) }
        log("Phone setup ended")
    }

    /** The QR screen has been left: the phone page stops answering. */
    fun stopPhoneSetup() {
        phoneSessionJob?.cancel()
        phoneSessionJob = null
        phoneServer?.stop()
        phoneServer = null
        _state.update { it.copy(phoneSetup = null) }
    }

    private fun log(message: String) {
        // Playlist names only: a link can hold the provider's user name and password.
        container.diagnosticsStore.append(DiagnosticsEvent(System.currentTimeMillis(), null, "playlist", message))
    }

    /**
     * A setting written to this TV's storage: false, logged, if the storage would not take it. The
     * Viewer keeps what works and is told what did not, instead of the app going down.
     */
    private suspend fun saved(what: String, block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: IOException) {
            log("Could not save $what: ${e.javaClass.simpleName}")
            false
        }

    /** A setting changed from Settings, which is told when the TV could not keep it. */
    private fun save(what: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (!saved(what, block)) settingNotSaved("Could not save the setting just now. Try again.")
        }
    }

    /** A save that failed, wherever a line is read: Settings and, over the picture, Easy Mode. */
    private fun settingNotSaved(text: String) {
        _state.update { it.copy(lastRefreshMessage = text) }
        showTransient(text)
    }

    /** [PlaylistRepository.activate] had loaded the channels, but the settings would not take them. */
    private class SettingNotSaved : Exception()

    /**
     * Runs a playlist load that someone waits on, with its steps in [UiState.loadProgress] while it
     * runs: [block] passes the listener to the repository. Two such loads can be asked for at once (a
     * refresh, and a playlist added from the phone); they take turns, and the one that ends clears
     * the steps only if they are still its own.
     */
    private suspend fun <T> withLoadProgress(block: suspend (onProgress: (LoadStep) -> Unit) -> T): T {
        val owner = Any()
        val onProgress: (LoadStep) -> Unit = { step ->
            loadProgressOwner = owner
            _state.update { it.copy(loadProgress = step) }
        }
        try {
            return block(onProgress)
        } finally {
            if (loadProgressOwner === owner) {
                loadProgressOwner = null
                _state.update { it.copy(loadProgress = null) }
            }
        }
    }

    /** A playlist entered in Settings that would not load, with no channels to fall back on, is retried. */
    private fun recoverIfNothingLoaded(outcome: RefreshOutcome) {
        if (outcome is RefreshOutcome.Failed && container.channelRepository.channels.value.isEmpty()) {
            recoverFirstLoad()
        }
    }

    fun setFavoritesOnly(value: Boolean) {
        save("Favorites only") { container.settingsRepository.setFavoritesOnly(value) }
    }

    fun setMaxVideoHeight(height: Int) {
        save("the picture quality") { container.settingsRepository.setMaxVideoHeight(height) }
    }

    fun setAdminPin(pin: String) {
        save("the PIN") { container.settingsRepository.setAdminPin(pin.trim()) }
    }

    fun setRefreshHours(hours: Int) {
        viewModelScope.launch {
            if (saved("the refresh hours") { container.settingsRepository.setRefreshHours(hours) })
                PlaylistRefreshWorker.schedule(getApplication(), hours)
        }
    }

    fun setFrameRateMatching(value: Boolean) {
        save("frame-rate matching") { container.settingsRepository.setFrameRateMatching(value) }
    }

    fun setStartOnBoot(value: Boolean) {
        save("starting when the TV turns on") { container.settingsRepository.setStartOnBoot(value) }
    }

    /**
     * Preferences → When MotionTV opens: on a chosen channel ([on]), or on the last one watched. A
     * chosen channel is never without one: with none chosen that the lineup still has, it starts with
     * the channel on now ([firstChoiceOf]), which OK in Settings can change. One chosen before is kept
     * when the last channel is picked instead, so that going back finds it.
     */
    fun setOpenOnChosenChannel(on: Boolean) {
        val st = _state.value
        val repo = container.settingsRepository
        val playlistId = container.channelRepository.playlistId
        val lineup = st.lineup
        val kept = st.settings.startChannelStableId?.takeIf { id -> lineup.any { it.stableId == id } }
        val first = if (on && kept == null && playlistId != null) {
            firstChoiceOf(lineup, st.currentChannel?.stableId, st.settings.lastChannelStableId)
        } else {
            null
        }
        viewModelScope.launch {
            val kept = saved("where MotionTV opens") {
                if (first != null && playlistId != null) repo.chooseStartChannel(playlistId, first.stableId)
                else repo.setOpenOnChosenChannel(on)
            }
            if (!kept) settingNotSaved("Could not save the setting just now. Try again.")
        }
    }

    /** Preferences → When MotionTV opens, a channel chosen in its list: MotionTV opens on [channel]. */
    fun chooseStartChannel(channel: Channel) {
        val playlistId = container.channelRepository.playlistId ?: return
        save("the chosen channel") { container.settingsRepository.chooseStartChannel(playlistId, channel.stableId) }
    }

    /** The player name sent to the provider; blank goes back to FluxTV's own. */
    fun setUserAgent(value: String) {
        save("the player name") { container.settingsRepository.setUserAgent(value) }
    }

    fun setTextSize(percent: Int) {
        save("the text size") { container.settingsRepository.setTextSize(percent) }
    }

    fun setEvenVolume(value: Boolean) {
        save("even volume") { container.settingsRepository.setEvenVolume(value) }
    }

    /** Phone or tablet only: the sound plays on when the screen goes off. */
    fun setPlayWithScreenOff(value: Boolean) {
        save("playing with the screen off") { container.settingsRepository.setPlayWithScreenOff(value) }
    }

    fun setProgrammeInList(value: Boolean) {
        save("the programme list") { container.settingsRepository.setProgrammeInList(value) }
    }

    fun setTidyNames(value: Boolean) {
        save("tidy names") { container.settingsRepository.setTidyNames(value) }
    }

    fun setViewerSwitching(value: Boolean) {
        save("switching by the Viewer") { container.settingsRepository.setViewerSwitching(value) }
    }

    /** Movies and Series: the languages left out (see LanguageTags). */
    fun setHiddenLanguages(languages: Set<String>) {
        library.setHiddenLanguages(languages)
        save("the hidden languages") { container.settingsRepository.setHiddenLanguages(languages) }
    }

    /** Movies and Series: the order of a category's posters (a GridOrder). */
    fun setGridOrder(order: GridOrder) {
        save("the poster order") { container.settingsRepository.setGridOrder(order.name) }
    }

    /** A programme guide link for a saved playlist; blank goes back to the ones the playlist names. */
    fun setGuideUrl(id: String, url: String) {
        save("the guide link") { container.settingsRepository.setGuideUrl(id, url) }
    }

    // ---------- updates (Settings → Updates) ----------

    /** How this TV installs updates now; it changes as the administrator allows things. */
    fun updateRoute(): InstallRoute = container.updateManager.route()

    /** Whether FluxTV, closed by its own update while on screen, can come back by itself. */
    fun canRelaunchAfterUpdate(): Boolean = container.updateManager.canRelaunch()

    fun checkForUpdates() = container.updateManager.checkNow()

    fun installUpdateNow() = container.updateManager.installNow()

    fun setAutoUpdate(value: Boolean) {
        save("update checking") { container.settingsRepository.setAutoUpdate(value) }
    }

    /** Blank goes back to the address FluxTV was built with. */
    fun setUpdateUrl(value: String) {
        save("the update address") { container.settingsRepository.setUpdateUrl(value) }
    }

    fun refreshDiagnostics() = container.playerController.refreshDiagnostics()

    fun clearDiagnostics() = container.playerController.clearDiagnostics()

    /** Asks for [channel] the way the player does: same address, player name and headers. */
    suspend fun checkReachable(channel: Channel): Boolean = withContext(Dispatchers.IO) {
        try {
            val client = container.httpClient.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .build()
            val stream = streamRequestFor(channel, _state.value.settings.effectiveUserAgent)
            val request = Request.Builder()
                .url(stream.address)
                .apply { stream.headers.forEach { (name, value) -> header(name, value) } }
                .header("User-Agent", stream.userAgent)
                .header("Range", "bytes=0-1")
                .build()
            client.newCall(request).execute().use { it.code < 400 }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Why a playlist would not load, in plain words, for Settings and the phone page alike. [signIn]:
     * the playlist is an account with a provider, signed in to rather than given as a link.
     */
    private fun describeProblem(outcome: RefreshOutcome.Failed, signIn: Boolean = false): String = when {
        signIn || outcome.account != null -> signInProblemText(outcome)
        outcome.tooLarge -> "The playlist is too large for this $thisDevice's memory."
        outcome.noChannels -> "The link opened, but there are no channels in it. Check that it is an M3U playlist link."
        outcome.httpCode == 401 || outcome.httpCode == 403 ->
            "The provider refused the link. Check the user name and password in it, and that the subscription is active."
        outcome.httpCode == 404 || outcome.httpCode == 410 ->
            "The provider has no playlist at this link. Check that the link is complete."
        outcome.httpCode != null ->
            "The provider's server did not send the playlist (error ${outcome.httpCode}). Try again later."
        else -> "The $thisDevice could not open the link. Check that it is complete, and that the $thisDevice is connected " +
            "to the internet."
    }

    /**
     * What a refresh changed, said after "Loaded N channels.": " 3 new, 2 gone.". Nothing for a list
     * with nothing new or gone, nor for a first load, all of whose channels are new.
     */
    private fun changesText(outcome: RefreshOutcome.Success): String = when {
        outcome.added == 0 && outcome.removed == 0 -> ""
        outcome.added == outcome.count && outcome.removed == 0 -> ""
        else -> " ${outcome.added} new, ${outcome.removed} gone."
    }

    private fun describe(outcome: RefreshOutcome): String = when (outcome) {
        is RefreshOutcome.Success -> "Loaded ${channelsText(outcome.count)}." + changesText(outcome)
        is RefreshOutcome.Failed -> when {
            outcome.heldBack != null ->
                "The new list has only ${outcome.heldBack.kept} of the ${channelsText(outcome.heldBack.before)} there are. " +
                    "Keeping them until a later update finds the same list."
            // The provider said why: an ended subscription, a changed password…
            outcome.account != null ->
                accountProblemText(outcome.account) + if (outcome.keptExisting) " Keeping the existing channels." else ""
            outcome.tooLarge ->
                "The playlist is too large for this $thisDevice's memory." +
                    if (outcome.keptExisting) " Keeping the existing channels." else ""
            outcome.keptExisting -> "Could not update. Keeping the existing channels."
            else -> "Could not load the playlist. Check the address and your connection."
        }
    }

    // ---------- lifecycle ----------

    fun onActivityResume() {
        resumed = true
        onScreen.value = true
        leftScreen = false
        if (retuneIfReturning()) return
        // Nothing to put back on screen: an opening is over before it began. (With Settings open, the
        // channel waits until Settings is left, and so does the opening.)
        if (!retuneWhenOnScreen) opensAgain = false
        if (retuneWhenOnScreen && !videoSurfaceReady && _state.value.mode == AppMode.EASY) watchForSurface()
        if (_state.value.mode == AppMode.EASY) container.playerController.onResume()
    }

    /**
     * The activity is paused. [toPictureInPicture]: it is going into its picture-in-picture window (a
     * phone, MotionTV), where the channel plays on, so FluxTV is still on screen and nothing changes:
     * the window going (closed, or the phone's screen off) is onActivityStop, as leaving always is.
     */
    fun onActivityPause(toPictureInPicture: Boolean = false) {
        if (toPictureInPicture) return
        resumed = false
        surfaceWatchJob?.cancel()
        // The phone's screen is going off and the sound is to play on: no pause on the way, which
        // would be a gap in it. onActivityStop takes it from here.
        if (soundGoesOnWithScreenOff()) return
        // On a TV, paused is not off screen. A system prompt ("Start recording or casting?",
        // "Allow USB debugging?") or another app's see-through screen opened over FluxTV pauses the
        // activity and leaves the picture showing. Paused there, the picture froze and the sound
        // stopped for as long as that screen stayed up: a moment for the screen-share helper that
        // opens and closes itself, minutes for a prompt nobody at the TV answered. Live TV plays on
        // under it. Leaving the screen for real (standby, Home, another app) always goes on to
        // onActivityStop, which stops the channel as before.
        if (container.isTelevision) return
        container.playerController.onPause()
    }

    /**
     * FluxTV has left the screen: the TV went into standby, or another app took over. Playback is
     * stopped (not just paused) because the video surface goes away with it, and the channel is
     * re-tuned on the way back instead of resumed, rather than handing the decoder that was playing
     * a surface built after the standby — see [FluxPlayerController.onStop].
     */
    fun onActivityStop() {
        resumed = false
        onScreen.value = false
        surfaceWatchJob?.cancel()
        // A setup session lasts only while its screen is on the TV.
        endPhoneSetup()
        // A channel the small player's × stopped stays stopped on the way back.
        if (_state.value.currentChannel != null && !_state.value.playerClosed) retuneWhenOnScreen = true
        if (!(soundGoesOnWithScreenOff() && playOnWithScreenOff())) container.playerController.onStop()
        // Standby can be followed by the power going off: a channel still waiting to be saved is
        // saved now.
        if (lastChannelJob?.isActive == true) saveLastChannel(0)
        leftScreen = true
        // The TV going into standby (its screen off as FluxTV leaves it). Not a phone, whose screen
        // goes off all day long.
        if (container.isTelevision && !screenIsOn()) {
            // Waking it is FluxTV opening, for Preferences → When MotionTV opens.
            if (BuildConfig.CHOSEN_START_CHANNEL) opensAgain = true
            closeSettingsForStandby()
        }
    }

    /**
     * FluxTV, off screen, was opened again: from its icon on the home screen, or by the TV turning on
     * or waking ([tvTurnedOn], [com.fluxtv.app.launchFluxTv]), from behind another app as well. That is
     * opening, for Preferences → When MotionTV opens; coming back by Back or the recent apps is not.
     */
    fun onOpenedAgain(tvTurnedOn: Boolean) {
        if (!leftScreen) return
        if (BuildConfig.CHOSEN_START_CHANNEL) opensAgain = true
        // Settings left open behind another app, the TV put into standby from there.
        if (tvTurnedOn) closeSettingsForStandby()
    }

    /**
     * The TV went into standby with Settings open, or turns on or wakes with Settings left open
     * behind another app: Settings closes, so that the TV comes back on a channel (REQ-SEN-003), not
     * on a screen whoever turns it on may not know how to leave. Its PIN, if it has one, is asked again
     * next time. Settings stays while there is nothing to watch, as it is where channels are added; so
     * does the quick setup, which closes the same way once its first playlist has loaded.
     * MotionTV's ([BuildConfig.CLOSE_SETTINGS_ON_STANDBY]): FluxTV wakes where it was left.
     */
    private fun closeSettingsForStandby() {
        if (!BuildConfig.CLOSE_SETTINGS_ON_STANDBY || !container.isTelevision) return
        val st = _state.value
        if ((st.mode != AppMode.ADMIN && st.mode != AppMode.WELCOME) || st.lineup.isEmpty()) return
        stopPhoneSetup()
        _state.update { it.copy(mode = AppMode.EASY, switched = null) }
        // Settings was open before any channel played: the one to open on is tuned on the way back.
        if (st.currentChannel == null) {
            startChannelOf(st.lineup, st.settings.lastChannelStableId, chosenStartChannelId(st.settings))
                ?.let { tuneWhenBack(it) }
        }
        container.diagnosticsStore.append(
            DiagnosticsEvent(
                System.currentTimeMillis(), null, "standby", "Settings closed: the TV comes back on a channel"
            )
        )
    }

    private fun screenIsOn(): Boolean =
        getApplication<Application>().getSystemService(PowerManager::class.java)?.isInteractive ?: true

    /**
     * The picture-in-picture window went up ([on]) or away (PictureInPicture, a phone with MotionTV).
     * Easy Mode shows the picture alone in it; for playback, the window is FluxTV on screen. A small
     * player that went into the window comes back from it big, as the window is made full screen.
     */
    fun onPictureInPictureChanged(on: Boolean) {
        if (_state.value.pictureInPicture == on) return
        _state.update { it.copy(pictureInPicture = on, miniPlayer = it.miniPlayer && (!on || it.playerClosed)) }
        val channel = _state.value.currentChannel?.name
        logStandby(
            if (!on) "$AppName left its small window"
            else if (channel != null) "$AppName went into a small window over other apps: $channel plays on"
            else "$AppName went into a small window over other apps"
        )
    }

    /**
     * The picture-in-picture window is on screen again after it was hidden: the phone's screen went
     * off and came back. FluxTV is back on screen as after any return, so the channel is tuned
     * again in the window once its video surface is back.
     */
    fun onPictureInPictureShown() = onActivityResume()

    /**
     * Whether FluxTV leaving the screen now is a phone's screen going off with a channel playing, and
     * "Keep playing with the screen off" is on: then the sound plays on. Never on a TV (a TV box can
     * have its screen "off" while its HDMI output is still shown), never for a channel that is not
     * playing (waiting for its picture, given up on, or paused by Android), and never behind
     * "Updating FluxTV…". Another app taking the screen stops the channel as before.
     */
    private fun soundGoesOnWithScreenOff(): Boolean {
        if (container.isTelevision) return false
        val st = _state.value
        if (!st.settings.playWithScreenOff || st.mode != AppMode.EASY) return false
        val channel = st.currentChannel ?: return false
        if (tuneAwaitsSurface) return false
        val controller = container.playerController
        val playback = controller.status.value
        if (playback.channel?.stableId != channel.stableId) return false
        if (playback.phase == PlaybackPhase.IDLE || playback.phase == PlaybackPhase.FAILED) return false
        if (controller.pausedBySystem.value || controller.pausedByViewer.value) return false
        if (container.updateManager.status.value.updatingOnScreen) return false
        val power = getApplication<Application>().getSystemService(PowerManager::class.java) ?: return false
        return !power.isInteractive
    }

    /**
     * Plays the channel on, sound only, with the phone's screen off, under a media foreground service
     * that keeps FluxTV running and puts Stop on the lock screen. False if Android refused the
     * service, in which case the channel stops as it always did.
     */
    private fun playOnWithScreenOff(): Boolean {
        val controller = container.playerController
        if (!controller.continueWithScreenOff()) return false
        if (ScreenOffPlaybackService.start(getApplication())) return true
        controller.endScreenOffPlayback("Android did not let ${AppName} play on with the screen off")
        return false
    }

    /** The video surface has been (re)created, so the player has somewhere to put the picture. */
    fun onVideoSurfaceReady() {
        BootSteps.mark(BootTimeline.Phase.SURFACE)
        videoSurfaceReady = true
        surfaceWatchJob?.cancel()
        retuneIfReturning()
    }

    /**
     * FluxTV is on screen with a channel to tune, waiting for its video surface. Android normally
     * hands one over within a moment of a wake; on Android 9, FluxTV opened and closed again while
     * the TV slept could be left with none at all, the picture frozen or black for good. When none
     * comes, the video view is thrown away and built again, which brings a new surface and with it
     * the usual re-tune; should that not help either, the activity is recreated.
     */
    private fun watchForSurface() {
        if (surfaceWatchJob?.isActive == true) return
        surfaceWatchJob = viewModelScope.launch {
            delay(SURFACE_WAIT_MS)
            if (!stillWaitingForSurface()) return@launch
            logStandby("No video surface came back: rebuilding the video view")
            _surfaceGeneration.update { it + 1 }
            delay(SURFACE_WAIT_MS)
            if (!stillWaitingForSurface()) return@launch
            logStandby("Still no video surface: reopening the ${AppName} screen")
            _recreateWanted.tryEmit(Unit)
        }
    }

    private fun stillWaitingForSurface(): Boolean =
        resumed && !videoSurfaceReady && retuneWhenOnScreen && _state.value.mode == AppMode.EASY

    private fun logStandby(message: String) {
        container.diagnosticsStore.append(DiagnosticsEvent(System.currentTimeMillis(), null, "standby", message))
    }

    /** The video surface has gone: standby, or Easy Mode making way for the Settings screen. */
    fun onVideoSurfaceLost() {
        videoSurfaceReady = false
        // The decoder in use was built around this surface and cannot be handed the replacement, so
        // the channel is re-tuned rather than resumed once a new surface arrives (not one the small
        // player's × stopped).
        if (_state.value.currentChannel != null && !_state.value.playerClosed) retuneWhenOnScreen = true
    }

    /**
     * Re-tunes after FluxTV comes back, but only once it is both resumed and holding a live video
     * surface: tuning any earlier would build the decoder around the surface that is on its way out,
     * which is exactly the black picture this avoids. Either event can be the last to arrive, so
     * both call in here, as does leaving Settings — the surface is new on the way back from there too.
     */
    private fun retuneIfReturning(): Boolean {
        if (!retuneWhenOnScreen || !resumed || !videoSurfaceReady) return false
        if (_state.value.mode != AppMode.EASY) return false
        val channel = channelToResume() ?: return false
        retuneWhenOnScreen = false
        opensAgain = false
        // A channel that only waited for its first surface is not coming back from anywhere.
        if (!tuneAwaitsSurface) container.playerController.logReturnToScreen(channel)
        tuneAwaitsSurface = false
        tuneTo(channel)
        return true
    }

    /**
     * The channel to put back on screen: the current one as the playlist now has it, or the first of
     * the lineup when the playlist no longer has it at all (another provider was loaded in Settings).
     * Back from standby ([opensAgain]), the channel chosen in Preferences → When MotionTV opens
     * comes first, as at a start.
     */
    private fun channelToResume(): Channel? {
        val st = _state.value
        if (opensAgain) {
            chosenStartChannelId(st.settings)
                ?.let { id -> st.lineup.firstOrNull { it.stableId == id } }
                ?.let { return it }
        }
        val current = st.currentChannel ?: return null
        if (st.channels.isEmpty() || st.channels.any { it.stableId == current.stableId }) return current
        return st.lineup.firstOrNull() ?: current
    }

    /**
     * Chooses [channel] without playing it yet, because FluxTV is not on screen (covered or left while
     * it was still starting) or Settings is open. [retuneIfReturning] tunes it once FluxTV is back in
     * Easy Mode with a video surface. Playing it now would put the sound behind another app, and the
     * picture would come back on a decoder that never had a surface: the black-picture case.
     */
    private fun tuneWhenBack(channel: Channel) {
        runTuneJob?.cancel()
        runTuneJob = null
        currentChannelId = channel.stableId
        _state.update { it.copy(currentChannel = channel) }
        retuneWhenOnScreen = true
    }

    override fun onCleared() {
        super.onCleared()
        stopPhoneSetup()
        bannerJob?.cancel()
        guideJob?.cancel()
        numberJob?.cancel()
        transientJob?.cancel()
        surfaceWatchJob?.cancel()
        container.networkMonitor.stop()
        container.playerController.release()
    }

    companion object {
        /** How long a first playlist download holds the start-up screen before Easy Mode opens. */
        private const val FIRST_LOAD_WAIT_MS = 20_000L

        /** After a failed first load: the gap before the first retry, doubled each time up to the max. */
        private const val FIRST_LOAD_RETRY_MS = 15_000L
        private const val FIRST_LOAD_RETRY_MAX_MS = 15 * 60_000L

        /** How long a network that has just come back gets before the playlist is tried again. */
        private const val NETWORK_SETTLE_MS = 3_000L

        /** The start-up refresh waits this long for the first channel to play, then this much more. */
        private const val FIRST_PLAY_WAIT_MS = 60_000L
        private const val STARTUP_REFRESH_DELAY_MS = 30_000L

        private const val HOUR_MS = 3_600_000L

        /** How long the channel banner shows after a channel change, and with the guide's Now / Next. */
        private const val BANNER_MS = 4_500L
        private const val BANNER_WITH_GUIDE_MS = 7_000L

        /** The guide is first looked at this long after the first channel plays, then every hour. */
        private const val GUIDE_START_DELAY_MS = 20_000L
        private const val GUIDE_CHECK_MS = HOUR_MS

        /** How long the playlist and the guide link have to stay as they are before a guide is fetched. */
        private const val GUIDE_SETTLE_MS = 2_000L

        /** How long a channel has to stay on before it is remembered for the next start. */
        private const val LAST_CHANNEL_SAVE_DELAY_MS = 3_000L

        /**
         * Channel steps this close together are a quick run, whose last channel alone is tuned, this
         * long after the run's last step: a lone step still tunes at once ([step]).
         */
        private const val QUICK_STEP_MS = 400L

        /** After a held CH+ or CH−'s last step (they come every 500 ms), the wait before it is tuned. */
        private const val HELD_STEP_WAIT_MS = 700L

        /** How long FluxTV on screen waits for its video surface before rebuilding the view. */
        private const val SURFACE_WAIT_MS = 3_000L

        /** How long the phone page answers after the QR code is shown. */
        private const val PHONE_SETUP_MS = 15 * 60_000L

        /** How long OK is held on the TV's picture for Settings to open when it is let go. */
        const val HOLD_FOR_SETTINGS_MS = 2_000L

        fun factory(app: FluxTvApplication) = viewModelFactory {
            initializer { AppViewModel(app, app.container) }
        }
    }
}
