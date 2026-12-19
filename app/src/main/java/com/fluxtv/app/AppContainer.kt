package com.fluxtv.app

import android.content.Context
import com.fluxtv.app.data.cache.DiagnosticsStore
import com.fluxtv.app.data.cache.PlaylistCache
import com.fluxtv.app.data.guide.GuideRepository
import com.fluxtv.app.data.model.DiagnosticsEvent
import com.fluxtv.app.data.remote.PlaylistFetcher
import com.fluxtv.app.data.remote.newHttpClient
import com.fluxtv.app.data.repository.ChannelRepository
import com.fluxtv.app.data.settings.SettingsRepository
import com.fluxtv.app.data.library.WatchProgressStore
import com.fluxtv.app.data.xtream.CatalogueStore
import com.fluxtv.app.data.xtream.XtreamClient
import com.fluxtv.app.data.xtream.XtreamLibrary
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.playback.FluxPlayerController
import com.fluxtv.app.playback.NetworkMonitor
import com.fluxtv.app.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import okhttp3.OkHttpClient
import java.io.File

/**
 * Tiny manual dependency container held by the Application. Avoids an annotation-processing DI
 * framework to keep the build simple and robust. All members are process-scoped singletons.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository = SettingsRepository(appContext)
    val playlistCache = PlaylistCache(appContext)
    val diagnosticsStore = DiagnosticsStore(appContext)

    /**
     * The HTTP client the playlist downloads and the channels share. Built on first use, which is a
     * download on a background thread: built with the container, it set up TLS on the main thread
     * in Application.onCreate, at every start, before FluxTV showed anything.
     */
    private val httpClientHolder = lazy { newHttpClient() }
    val httpClient: OkHttpClient by httpClientHolder

    /**
     * The HTTP client pictures load with (channels' logos, films' posters: FluxTvApplication's image
     * loader). Built as [httpClient] is, IPv4 first, but with connections and threads of its own: a
     * client lets five requests to one server run at once, shared by everything it asks of that
     * server, and Media3 asks the channel's pieces through that limit. Logos often come from the
     * provider's own server, and a screenful of them asked on [httpClient] could hold up the
     * channel's next piece of video.
     */
    private val imageHttpClientHolder = lazy { newHttpClient() }
    val imageHttpClient: OkHttpClient by imageHttpClientHolder

    /** Provider accounts (server, user name and password): their channels, and how the account stands. */
    val xtreamClient = XtreamClient { httpClient }

    /** A provider account's films and series (Movies, Series), and how far each was watched. */
    val xtreamLibrary = XtreamLibrary { httpClient }
    val watchProgress = WatchProgressStore(appContext)

    /** The films and series read, kept on the box for search and to show at once next time. */
    val catalogueStore = CatalogueStore(File(appContext.cacheDir, "catalogue"))

    private val playlistFetcher = PlaylistFetcher(appContext, { httpClient }, xtreamClient)
    // How each account's subscription stands, as its provider says at each load, kept with its playlist.
    // Each refresh, whoever asked for it, leaves a line in Diagnostics' history.
    val channelRepository = ChannelRepository(
        playlistCache,
        playlistFetcher,
        settingsRepository::noteAccount,
        log = { message -> diagnosticsStore.append(DiagnosticsEvent(System.currentTimeMillis(), null, "playlist", message)) }
    )
    val guideRepository = GuideRepository(appContext) { httpClient }

    /**
     * The guide of the lineup on TV: [GuideRepository.guide] only while it was made for the playlist
     * the channels are from, and none while another playlist's stands — during a switch, the new
     * channels can be on TV before the guide there is has been replaced, and every Now / Next on TV
     * must then wait for the new one's rather than read the old one's.
     *
     * Looked at again when either one changes. The guide, which comes after the channels: read from
     * the box just after them at each start, and downloaded again twice a day with the channels as
     * they were. And the channels, which are put in place with [ChannelRepository.playlistId] under
     * one lock, so that each line-up is told by its own playlist.
     */
    val displayedGuide: StateFlow<Guide> =
        combine(channelRepository.channels, guideRepository.guide) { _, _ ->
            guideRepository.guideFor(channelRepository.playlistId)
        }.stateIn(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            started = SharingStarted.Eagerly,
            initialValue = Guide.EMPTY
        )
    val networkMonitor = NetworkMonitor(appContext).apply {
        // A network that came back, or another one in place of it (a phone's Wi-Fi gone, its mobile
        // data taking over): the idle connections kept for the next request are on the network that
        // went, and a request reusing one waited out the read timeout, 30 s, before it failed. Only
        // those lying idle are closed, never a download or a stream under way. Pictures' too.
        onNetworkChanged = {
            for (holder in listOf(httpClientHolder, imageHttpClientHolder)) {
                if (holder.isInitialized()) runCatching { holder.value.connectionPool.evictAll() }
            }
        }
    }
    /** A TV and its remote, or a phone or tablet worked by touch (see [isTelevision]). */
    val isTelevision: Boolean = isTelevision(appContext)

    val playerController = FluxPlayerController(
        appContext,
        diagnosticsStore,
        networkMonitor,
        pauseOnNoisyAudio = !isTelevision
    ) { httpClient }

    /** FluxTV's own updates (Settings → Updates). Downloads keep to a share of the line the player measures. */
    val updateManager = UpdateManager(
        appContext,
        settingsRepository,
        diagnosticsStore,
        { httpClient },
        isTelevision,
        lineBitsPerSecond = { playerController.diagnostics.value.bandwidthBps },
        playingWithScreenOff = { playerController.playingWithScreenOff.value }
    )
}
