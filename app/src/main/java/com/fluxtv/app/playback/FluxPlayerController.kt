package com.fluxtv.app.playback

import android.content.Context
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.fluxtv.app.AppName
import com.fluxtv.app.thisDevice
import com.fluxtv.app.BootTrace
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.data.cache.DiagnosticsStore
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.model.DiagnosticsEvent
import com.fluxtv.app.data.model.DiagnosticsSnapshot
import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Owns a single, reused ExoPlayer and implements the spec's reliability philosophy:
 * "an IPTV stream may fail; FluxTV itself should not" (§16).
 *
 * Detect -> Recover -> Inform only if necessary (§17): errors and prolonged buffering trigger
 * bounded automatic recovery; the Viewer only sees a prompt once recovery is genuinely exhausted.
 * One ExoPlayer instance is reused across channels so repeated switching never exhausts resources
 * (REQ-REL-005, REQ-REL-007). All callbacks are handled on the main thread.
 */
class FluxPlayerController(
    private val context: Context,
    private val diagnosticsStore: DiagnosticsStore,
    private val networkMonitor: NetworkMonitor,
    /**
     * Pause when the sound loses its output, such as headphones being unplugged: what a phone
     * expects. Never on a TV, where Android counts losing HDMI as the same thing (see PlayerFactory).
     */
    private val pauseOnNoisyAudio: Boolean = false,
    private val httpClient: () -> OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var bundle: PlayerFactory.Bundle? = null
    val player: ExoPlayer? get() = bundle?.player

    private var currentChannel: Channel? = null
    private var maxVideoHeight = 0
    private var defaultUserAgent = DEFAULT_USER_AGENT
    private var evenVolume = true

    /**
     * Whether FluxTV is on screen to be watched: set by tuning and [onResume], cleared by [onPause]
     * and [onStop]. Automatic recovery only starts playback while it is set, so a retry or a network
     * coming back never plays a channel over Settings, another app, or a TV in standby. Also set while
     * a phone plays on with its screen off ([continueWithScreenOff]), which is listened to.
     */
    private var onScreen = false

    /**
     * The video tracks are switched off: a phone plays the channel's sound alone while its screen is
     * off, and decoding a picture nobody sees would only spend the battery. Until the next tune,
     * which builds the picture again on the new surface.
     */
    private var soundOnly = false

    private val recovery = RecoveryPolicy()
    private var lastLiveRejoinMs = -LIVE_REJOIN_MIN_GAP_MS
    private var prepareStartMs = 0L

    /**
     * When the channel being tuned was asked for, until its first picture shows; 0 otherwise. Only in
     * MotionTV ([BuildConfig.PICTURE_TIMING]), which times it ([notePictureShown]).
     */
    private var pictureAskedAtMs = 0L
    private val pictureTimes = PictureTimes()
    private var bufferingEvents = 0
    private var recoveryCount = 0
    private var droppedFramesTotal = 0
    private var lastVideoDecoder: String? = null

    /** The sound's decoder (null while it is passed through) and output, as last written to the history. */
    private var lastAudioDecoder: String? = null
    private var lastSoundOutput: String? = null

    /**
     * The sound's faults Media3 reports and may get over by itself (onAudioSinkError), as episodes
     * written when they start and when they end ([noteSoundFault]); [soundCheckJob] ends one once the
     * sound has played on without it, from [playingSinceMs]: when the player last started playing,
     * 0 while it is not.
     */
    private val soundFaults = SoundFaultEpisodes()
    private var soundCheckJob: Job? = null
    private var playingSinceMs = 0L

    /** Whether this start of the channel has had its one retry after a decoder error. */
    private var decoderRetried = false

    /** Whether the channel is loaded as HLS, whatever its address looks like. */
    private var loadAsHls = false

    /**
     * Whether this start of the channel has opened its address the other way as well, as HLS or as it
     * is, what came not having read the first way ([tryOtherWay]).
     */
    private var otherWayTried = false

    /** Addresses that played as HLS: opened that way from the start, until FluxTV is closed. */
    private val knownHls = RecencyCappedSet(FORMAT_HINTS_MAX)

    /** Addresses that played opened as they are: opened that way from the start, likewise. */
    private val knownPlain = RecencyCappedSet(FORMAT_HINTS_MAX)

    /**
     * What addresses that do not look it turned out to be, kept across starts of FluxTV: a channel's
     * first try at a later start follows it (see [firstTryAsHls]).
     */
    private val streamTypes = StreamTypeStore(context)

    /**
     * The master playlists of the HLS channels played last: going back to one opens it without
     * asking the provider for its master playlist again (see [RememberedPlaylists]).
     */
    private val rememberedPlaylists = RememberedPlaylists()

    /** The address the player was last handed ([load]). */
    private var loadedAddress: String? = null

    /** The request the load at [loadedAddress] is made with (RememberedPlaylists.identityOf). */
    private var loadedIdentity: String = ""

    /** Each start, step by step, for Diagnostics: MotionTV's ([BuildConfig.START_STEPS]). */
    private val startTimeline: StartTimeline? = if (BuildConfig.START_STEPS) StartTimeline() else null

    /** For the start steps: the player was built since the last tune, and why the next load is made. */
    private var playerIsNew = false
    private var nextLoadReason: String? = null

    private var retryJob: Job? = null
    private var bufferingWatchdog: Job? = null
    private var noDataWatch: Job? = null

    /** Whether this start of the channel has already had its one more try for a silent provider. */
    private var silentTries = 0

    /**
     * What had come from the provider when the channel was last handed to the player ([load]), or its
     * next connection lined up ([streamLoadEnded]): its answers and the bytes after them
     * ([PlayerFactory.ReceivedData]), and when. A load that fails with more answers and not one byte
     * more was answered with nothing ([nothingInTheAnswer]).
     */
    private var answersAtLoad = 0
    private var bytesAtLoad = 0L
    private var loadedAtMs = 0L

    /**
     * The next connection of a stream the provider ended, waiting for the picture left to run down
     * before it is lined up ([streamLoadEnded]); and how many this tune has had, for the history.
     */
    private var lineUpJob: Job? = null
    private var lineUps = 0

    /**
     * Channels found not on ([PlaybackProblem.notOn]), by stable id, with when: kept for
     * [NOT_ON_MEMORY_MS] so that the screen of one never offers another as the way out
     * ([PlaybackStatus.notOn]); a channel that plays is taken off at once.
     */
    private val notOnSince = HashMap<String, Long>()
    private var slowRetryJob: Job? = null
    private var stabilityJob: Job? = null
    private var frozenPictureWatch: Job? = null

    /** How often this start of the channel has been restarted for a frozen picture. */
    private var frozenRestarts = 0

    /**
     * The video decoder's counters, and the frames they had put on screen, when the channel was last
     * handed to the player ([load]): the frozen-picture watch counts the frames shown since
     * ([framesSinceLoad]). Media3 gives a decoder started again new counters, which count from 0.
     */
    private var countersAtLoad: DecoderCounters? = null
    private var framesAtLoad = 0

    /**
     * Whether the channel last handed to the player ([load]) has played since (STATE_READY): until
     * then, Media3 does not ask again by itself for an HLS playlist the provider answered with an
     * error status (ChannelLoadErrorPolicy). Read on Media3's loading thread.
     */
    @Volatile
    private var channelStarted = false

    /**
     * Background healing once the quick retries are used up (see [scheduleHealRound]): the rounds
     * this start of the channel has had, and the failure last written to the history, so that one
     * repeated every round is written once.
     */
    private var healRound = 0
    private var lastHealFailure: String? = null

    /** When a playlist reload was last asked for, see [requestPlaylistReload]. */
    private var lastPlaylistReloadMs = -PLAYLIST_RELOAD_MIN_GAP_MS

    /**
     * When Android last reported the network gone, [NO_LOSS] while it reports one; and whether data
     * that came in for the channel since then, over a request made after it, proved that report
     * wrong (see [watchNetwork]).
     */
    private var networkLostAtMs = NO_LOSS
    private var networkLossDisproved = false

    /** When Android last moved to another network while one was up ([networkSwitched]); 0: not yet. */
    private var networkSwitchedAtMs = 0L

    /**
     * When the stall under way started, 0 when there is none; and when the noticeable stalls of the
     * channel on screen happened lately, for [PlaybackStatus.slowConnection] (see [noteStall]).
     */
    private var stallStartedMs = 0L
    private val recentStalls = ArrayDeque<Long>()
    private var slowConnectionJob: Job? = null

    private val _status = MutableStateFlow(PlaybackStatus())
    val status: StateFlow<PlaybackStatus> = _status.asStateFlow()

    private val _diagnostics = MutableStateFlow(DiagnosticsSnapshot())
    val diagnostics: StateFlow<DiagnosticsSnapshot> = _diagnostics.asStateFlow()

    /** The diagnostics history, including the lines the boot and wake receivers add themselves. */
    val events: StateFlow<List<DiagnosticsEvent>> = diagnosticsStore.events

    private val _videoFrameRate = MutableStateFlow(0f)
    val videoFrameRate: StateFlow<Float> = _videoFrameRate.asStateFlow()

    /**
     * Each tune's number, so that a frame rate measured for one channel is not given to the next
     * ([frameRateWatch]); whether the channel's stream said its rate, which then wins over a measured
     * one; and the rate measured for it, 0 for none.
     */
    private var tuneNumber = 0
    private var frameRateSaid = false
    private var measuredFrameRate = 0f
    private val frameRateWatch = FrameRateWatch()

    /**
     * The player the video view shows: none until the first tune, and a new one each time healing
     * rebuilds it ([rebuildPlayer]), which the view then binds to in place of the old one.
     */
    private val _activePlayer = MutableStateFlow<ExoPlayer?>(null)
    val activePlayer: StateFlow<ExoPlayer?> = _activePlayer.asStateFlow()

    /**
     * Emits when the channel on screen keeps being refused or not found. The provider may have moved
     * it to a new address or renewed the access token in it, which only a fresh copy of the playlist
     * has, so the app reloads the playlist in use; [updateChannel] then hands the new entry over.
     */
    private val _playlistReloadWanted = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val playlistReloadWanted: SharedFlow<Unit> = _playlistReloadWanted.asSharedFlow()

    /**
     * Emits when the channel plays its sound but not one frame of its picture has reached the
     * screen: the video view has no surface (Android never gave it one back after a standby), so a
     * new decoder alone cannot help. The app rebuilds the video view, and the channel is tuned again
     * on its new surface. Once per channel until a frame of it shows ([noPictureViewRebuiltFor]), so
     * a picture that cannot be fixed this way never loops.
     */
    private val _noPictureOnScreen = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val noPictureOnScreen: SharedFlow<Unit> = _noPictureOnScreen.asSharedFlow()
    private var noPictureReported = false

    /**
     * The channel (stable id) whose video view was rebuilt for playing its sound with no picture
     * ([noPictureOnScreen]), until a frame of it reaches the screen or another channel is tuned.
     * Rebuilding the view tunes the channel again, and a tune clears [noPictureReported]: the view
     * of a channel whose picture never showed on this TV (a format the decoder takes and does not
     * show, a picture stamped far ahead of its sound) was rebuilt every 15 s or so for as long as it
     * played, the sound cut and the provider asked again each time. Kept across that tune, it lets
     * the view be rebuilt once; the next time, the channel is left playing its sound and the screen
     * says so ([PlaybackProblem.SOUND_ONLY]).
     */
    private var noPictureViewRebuiltFor: String? = null

    /**
     * Emits when the video decoder failed to start after the FFmpeg software renderer had drawn to
     * the video view's surface: its CPU connection to the surface's buffer queue outlives it, and no
     * hardware decoder can be configured on that surface again — only a new video view (a new
     * surface) lets the next decoder start. The app rebuilds the video view, and the channel is
     * tuned again on it. Once per channel until a frame of it shows
     * ([decoderSurfaceRebuiltFor]), so a failure a new view cannot fix never loops.
     */
    private val _decoderSurfaceRebuildWanted = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val decoderSurfaceRebuildWanted: SharedFlow<Unit> = _decoderSurfaceRebuildWanted.asSharedFlow()

    /**
     * The channel (stable id) whose video view was rebuilt for a decoder the FFmpeg renderer had
     * poisoned ([decoderSurfaceRebuildWanted]), until a frame of it reaches the screen or another
     * channel is tuned. A tune clears [noPictureReported] and so on as for [noPictureViewRebuiltFor]:
     * kept across the tune that the rebuild starts, it lets the view be rebuilt once per episode.
     */
    private var decoderSurfaceRebuiltFor: String? = null

    /**
     * Android paused the channel on its own: another app took the sound for good, or, on a phone,
     * the headphones were unplugged. Nothing resumes it by itself, so the phone layout offers Play:
     * retries and healing rounds reconnect the channel paused (see [load]). Cleared as soon as it
     * plays again, including by [onResume], a new channel and Try again.
     */
    private val _pausedBySystem = MutableStateFlow(false)
    val pausedBySystem: StateFlow<Boolean> = _pausedBySystem.asStateFlow()

    /**
     * The Viewer paused the channel with Pause on a phone (a TV has no key free for it). Unlike
     * [pausedBySystem] it is asked for: Play goes on from where it was paused while the provider
     * still has that moment, and from the live picture after [LIVE_PAUSE_MAX_MS] or when it no longer
     * does. A new channel, Try again and a return from standby play live, and clear it.
     */
    private val _pausedByViewer = MutableStateFlow(false)
    val pausedByViewer: StateFlow<Boolean> = _pausedByViewer.asStateFlow()
    private var pausedAtMs = 0L

    /**
     * A phone's screen went off with the channel playing, and the channel plays on, sound only
     * ([continueWithScreenOff]). Never on a TV. Cleared when FluxTV is back on screen, when the sound
     * is stopped ([endScreenOffPlayback]), and when Android pauses it for good.
     */
    private val _playingWithScreenOff = MutableStateFlow(false)
    val playingWithScreenOff: StateFlow<Boolean> = _playingWithScreenOff.asStateFlow()

    init {
        scope.launch { watchNetwork() }
        scope.launch { watchNetworkSwitches() }
    }

    // ---- public control ----

    /** The player name (User-Agent) for channels whose playlist entry names none (Preferences). */
    fun setUserAgent(value: String) {
        defaultUserAgent = value
    }

    /** Preferences → Even out the volume between channels. Takes effect at once, on the channel playing. */
    fun setEvenVolume(value: Boolean) {
        evenVolume = value
        bundle?.evenVolume?.leveler?.enabled = value
    }

    fun setMaxVideoHeight(height: Int) {
        maxVideoHeight = height
        val b = bundle ?: return
        b.trackSelector.setParameters(
            b.trackSelector.buildUponParameters()
                .apply { if (height > 0) setMaxVideoSize(Int.MAX_VALUE, height) else clearVideoSizeConstraints() }
                .build()
        )
    }

    fun playChannel(channel: Channel) {
        ensurePlayer()
        val p = bundle!!.player
        retryJob?.cancel()
        bufferingWatchdog?.cancel()
        noDataWatch?.cancel()
        slowRetryJob?.cancel()
        // The same channel again (Try again on its screen, back from standby) is a restart, which the
        // sound's fault episodes stay open through; another channel ends them, written under the
        // channel they happened on, before it changes.
        if (channel.stableId == currentChannel?.stableId) soundFaults.restarted() else endSoundFaults(SoundFaultEpisodes.End.LEFT)
        playingSinceMs = 0L
        currentChannel = channel
        onScreen = true
        // A tune is FluxTV back on screen: the picture again, from the new decoder.
        _playingWithScreenOff.value = false
        setSoundOnly(p, false)
        recovery.reset()
        silentTries = 0
        decoderRetried = false
        startFormat(channel.url)
        frozenRestarts = 0
        noPictureReported = false
        if (channel.stableId != noPictureViewRebuiltFor) noPictureViewRebuiltFor = null
        if (channel.stableId != decoderSurfaceRebuiltFor) decoderSurfaceRebuiltFor = null
        frozenPictureWatch?.cancel()
        tuneNumber++
        frameRateSaid = false
        measuredFrameRate = 0f
        frameRateWatch.stop()
        healRound = 0
        lastHealFailure = null
        lineUps = 0
        stallStartedMs = 0L
        // Stalls and the picture belong to the channel they happened on; the network does not.
        recentStalls.clear()
        slowConnectionJob?.cancel()
        _status.value = _status.value.copy(slowConnection = false, pictureProblem = null, noSound = null, limitReported = false)
        // Choosing a channel is the Viewer asking for it to play, whatever Android paused before.
        _pausedBySystem.value = false
        _pausedByViewer.value = false
        bufferingEvents = 0
        droppedFramesTotal = 0
        stabilityJob?.cancel()
        prepareStartMs = SystemClock.elapsedRealtime()
        // A channel left before its picture showed is not counted: only the waits seen to their end.
        if (BuildConfig.PICTURE_TIMING) pictureAskedAtMs = prepareStartMs
        startTimeline?.tune(prepareStartMs, newPlayer = playerIsNew)
        // A first channel that played but is left before its picture came is told without it, so
        // that the next channel's picture is not taken for its.
        if (BootSteps.timeline?.told == false) tellBootSteps(needPicture = false)
        BootSteps.markAt(BootTimeline.Phase.TUNE, prepareStartMs)
        playerIsNew = false
        nextLoadReason = null

        // Reported before the player is handed the channel, so that a channel it cannot open at all
        // ends on the failure that load() reports rather than on "preparing".
        _diagnostics.value = DiagnosticsSnapshot(
            channelName = channel.name,
            channelUrl = channel.url,
            // The decoders and the sound output are this channel's, or nothing: a decoder kept from
            // the channel before (no "initialized" follows for it) is said once this channel's format
            // comes in (DecoderReuseEvaluation), a new one once it starts. The page used to show the
            // channel before's until a new decoder replaced it, and a decoder or output no longer in use.
            // What is typical is of the channels before this one, and stays while it is tuned.
            typicalPictureTimeMs = pictureTimes.typical,
            pictureTimesCounted = pictureTimes.count,
            playbackState = "PREPARING"
        )
        updateStatus(PlaybackPhase.PREPARING, message = null, prompt = false)
        logEvent("startup", "Preparing ${channel.name} (${channel.url})")

        bundle!!.channelSwitch.pending = true
        if (load(p, channel)) {
            startBufferingWatchdog(START_TIMEOUT_MS)
            startNoDataWatch()
        }
    }

    /**
     * The playlist was refreshed. If [channel] is the one being played, retries and re-tunes use this
     * entry from now on: a provider can move a channel to a new address. Playback goes on as it is.
     * A channel being healed in the background that now has a new address tries it at once.
     */
    fun updateChannel(channel: Channel) {
        val previous = currentChannel ?: return
        if (previous.stableId != channel.stableId) return
        currentChannel = channel
        if (channel.url != previous.url) {
            // A new address is a new question about its format, as at a tune: what was tried for the
            // old one does not carry over to this source.
            startFormat(channel.url)
            if (slowRetryJob?.isActive == true) {
                logEvent("recovery", "The reloaded playlist has a new address for ${channel.name}: trying it now")
                scheduleHealRound(delayMs = 0)
            }
        }
    }

    /** User pressed "Try again" on the recovery prompt (REQ-REC-005). Resets the budget. */
    fun retryNow() {
        retryJob?.cancel()
        slowRetryJob?.cancel()
        recovery.reset()
        silentTries = 0
        healRound = 0
        lastHealFailure = null
        decoderRetried = false
        currentChannel?.let { startFormat(it.url) }
        _pausedBySystem.value = false
        _pausedByViewer.value = false
        updateStatus(PlaybackPhase.PREPARING, message = null, prompt = false)
        reprepareCurrent("manual retry")
    }

    /** Pause and Play on a phone: pause the channel, or play it on. */
    fun togglePause() {
        if (_pausedByViewer.value || _pausedBySystem.value) resumeLive() else pauseLive()
    }

    /** Pauses the channel where it is. Nothing to pause while it is not playing or being retried. */
    fun pauseLive() {
        val p = bundle?.player ?: return
        val channel = currentChannel ?: return
        if (_status.value.phase != PlaybackPhase.PLAYING && _status.value.phase != PlaybackPhase.BUFFERING) return
        bufferingWatchdog?.cancel()
        noDataWatch?.cancel()
        pausedAtMs = SystemClock.elapsedRealtime()
        p.pause()
        // After the pause, whose listener counts every pause as not Android's.
        _pausedByViewer.value = true
        logEvent("playback", "Paused ${channel.name} by the Viewer")
    }

    /**
     * Plays the paused channel on: from where it was paused, while the provider still has that
     * moment, else from the live picture. A long pause, or a channel the player cannot seek back in,
     * goes back to live, as a stream left that long has dropped its connection anyway.
     */
    fun resumeLive() {
        val p = bundle?.player ?: return
        val channel = currentChannel ?: return
        val wasViewer = _pausedByViewer.value
        _pausedByViewer.value = false
        _pausedBySystem.value = false
        val pausedFor = if (wasViewer) SystemClock.elapsedRealtime() - pausedAtMs else 0L
        if (wasViewer && pausedFor > LIVE_PAUSE_MAX_MS) {
            logEvent("playback", "Playing ${channel.name} on after ${pausedFor / 1000} s paused: back to live")
            reprepareCurrent("resume after a long pause")
            return
        }
        if (wasViewer) logEvent("playback", "Playing ${channel.name} on after ${pausedFor / 1000} s paused")
        p.play()
        if (p.playbackState == Player.STATE_BUFFERING && bufferingWatchdog?.isActive != true) startBufferingWatchdog()
    }

    fun onResume() {
        onScreen = true
        // Back on screen: the sound goes on, and the picture comes back with the re-tune that follows
        // once the new video surface is in place (AppViewModel.retuneIfReturning).
        _playingWithScreenOff.value = false
        val p = bundle?.player ?: return
        if (currentChannel == null) return
        // Paused by the Viewer: back on screen it stays paused, as it was left; Play goes on.
        if (_pausedByViewer.value) return
        p.play()
        // A stall the watchdog let pass while FluxTV was off screen gets its turn now.
        if (p.playbackState == Player.STATE_BUFFERING && bufferingWatchdog?.isActive != true) {
            startBufferingWatchdog()
        }
        // And a start that has had no picture yet, its look at what the provider sends (which a
        // moment off screen, such as Android's own notice over the picture, had ended), counted
        // afresh from now.
        if (p.playbackState == Player.STATE_BUFFERING && prepareStartMs > 0L && noDataWatch?.isActive != true) {
            startNoDataWatch()
        }
    }

    fun onPause() {
        onScreen = false
        bundle?.player?.pause()
    }

    /**
     * FluxTV is no longer on screen: the TV has gone into standby, or another app has taken over.
     * The video surface goes away with it, so playback is stopped rather than paused, which releases
     * the decoder.
     *
     * Keeping the decoder across a standby is what loses the picture on wake: handed the surface
     * the TV built on the way back, plenty of TV decoders accept it and then only ever produce
     * sound, which is the channel playing with a black screen. Which ones do that is device
     * specific — Media3 carries its own blocklist of them — so FluxTV does not rely on the swap
     * anywhere. A live stream is stale after a standby anyway, so the caller re-tunes from the live
     * edge once the new surface is in place, which also builds a fresh decoder for it.
     */
    fun onStop() {
        // A channel the Viewer already stopped ([stopByViewer]) has nothing left to stop or to say.
        val playing = _status.value.phase != PlaybackPhase.IDLE
        if (stopPlayback() && currentChannel != null && playing) logEvent("standby", "${AppName} left the screen: playback stopped")
    }

    /**
     * Live TV makes way for a film or an episode ([what]) that FluxTV plays with a player of its own
     * (Movies, Series). Stopped as off screen ([onStop]), not paused: a paused live stream keeps its
     * connection to the provider open, and an account that allows one screen would then refuse the
     * film. The caller tunes the channel again on the way back, as after Settings.
     */
    fun stopForOtherPlayback(what: String) {
        val playing = _status.value.phase != PlaybackPhase.IDLE
        if (stopPlayback() && currentChannel != null && playing) logEvent("library", "Live TV stopped for $what")
    }

    /**
     * The Viewer stopped the channel: the × of the phone's small player (MotionTV). It stops as off
     * screen ([onStop]), and the status then says that nothing plays ([PlaybackPhase.IDLE]), so the
     * screen shows no wait or problem for it, nothing retries it, and a network coming back does not
     * start it again. The next tune plays as usual.
     */
    fun stopByViewer() {
        val channel = currentChannel
        stopPlayback()
        slowConnectionJob?.cancel()
        recentStalls.clear()
        _pausedBySystem.value = false
        _status.value = _status.value.copy(
            phase = PlaybackPhase.IDLE,
            userMessage = null,
            showRecoveryPrompt = false,
            problem = null,
            slowConnection = false,
            pictureProblem = null,
            noSound = null
        )
        if (channel != null) logEvent("standby", "The small player was closed: ${channel.name} stopped")
    }

    /** Stops the channel off screen; false if there was no player to stop. */
    private fun stopPlayback(): Boolean {
        endSoundFaults(SoundFaultEpisodes.End.LEFT)
        onScreen = false
        _playingWithScreenOff.value = false
        val p = bundle?.player ?: return false
        retryJob?.cancel()
        lineUpJob?.cancel()
        bufferingWatchdog?.cancel()
        noDataWatch?.cancel()
        slowRetryJob?.cancel()
        stabilityJob?.cancel()
        frozenPictureWatch?.cancel()
        stallStartedMs = 0L
        p.stop()
        bundle?.calls?.closeAll()
        setSoundOnly(p, false)
        return true
    }

    /**
     * A phone's screen has gone off with the channel playing, and "Keep playing with the screen off"
     * is on: the channel plays on, sound only, instead of stopping as in [onStop]. Recovery keeps
     * working as on screen, so a channel that drops comes back by itself. FluxTV coming back on
     * screen re-tunes it as usual, with the picture. Only ever called on a phone (AppViewModel);
     * false when there is nothing to play on.
     */
    fun continueWithScreenOff(): Boolean {
        val p = bundle?.player ?: return false
        val channel = currentChannel ?: return false
        onScreen = true
        setSoundOnly(p, true)
        frozenPictureWatch?.cancel()
        _playingWithScreenOff.value = true
        // The activity's pause may have paused it on the way.
        p.play()
        if (p.playbackState == Player.STATE_BUFFERING && bufferingWatchdog?.isActive != true) startBufferingWatchdog()
        logEvent("standby", "The phone's screen went off: ${channel.name} plays on, sound only")
        return true
    }

    /**
     * Ends [continueWithScreenOff]: Stop on the phone's lock screen or notification, the phone unlocked
     * into another app, or Android pausing the sound for good. The channel stops as if FluxTV had
     * left the screen, and is tuned again when FluxTV is next on screen.
     */
    fun endScreenOffPlayback(reason: String) {
        if (!_playingWithScreenOff.value) return
        logEvent("standby", "$reason: playback stopped")
        stopPlayback()
    }

    private fun setSoundOnly(p: ExoPlayer, on: Boolean) {
        if (soundOnly == on) return
        soundOnly = on
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, on)
            .build()
    }

    fun release() {
        _playingWithScreenOff.value = false
        soundOnly = false
        retryJob?.cancel()
        lineUpJob?.cancel()
        bufferingWatchdog?.cancel()
        noDataWatch?.cancel()
        slowRetryJob?.cancel()
        frozenPictureWatch?.cancel()
        slowConnectionJob?.cancel()
        frameRateWatch.stop()
        bundle?.player?.let {
            it.removeListener(playerListener)
            it.removeAnalyticsListener(analyticsListener)
            it.clearVideoFrameMetadataListener(frameRateWatch)
            it.release()
        }
        bundle?.calls?.closeAll()
        stabilityJob?.cancel()
        bundle = null
        _activePlayer.value = null
        // The scope stays alive on purpose: this controller is a process-wide singleton that outlives
        // the activity (Exit closes the activity, the process may be reused), and recovery retries,
        // logging and the network-restore collector all run in it. The next playChannel() builds a
        // fresh player.
    }

    /**
     * [channel] has been chosen but waits for the video surface before it is played (see
     * AppViewModel.tuneTo): the screen shows the moving dots meanwhile, as for any start. Nothing
     * is played, and nothing that would retry the channel before keeps running and says otherwise.
     */
    fun showWaitingForPicture(channel: Channel) {
        retryJob?.cancel()
        bufferingWatchdog?.cancel()
        noDataWatch?.cancel()
        slowRetryJob?.cancel()
        frozenPictureWatch?.cancel()
        _pausedBySystem.value = false
        _status.value = _status.value.copy(
            phase = PlaybackPhase.PREPARING,
            channel = channel,
            userMessage = null,
            showRecoveryPrompt = false,
            problem = null,
            pictureProblem = null,
            noSound = null
        )
    }

    /**
     * Recorded by the UI when FluxTV is back on screen and re-tunes to rebuild the decoder, before it
     * tunes [channel]: the one it was showing, or the one When MotionTV opens chose.
     */
    fun logReturnToScreen(channel: Channel) {
        logEvent("standby", "Back on screen with a new video surface: re-tuning ${channel.name}")
    }

    fun clearDiagnostics() {
        diagnosticsStore.clear()
    }

    /** The channel's sound was stamped [gapUs] from its picture and is now played in step (0: in step again). */
    private fun logSoundRealigned(gapUs: Long) {
        val message = if (gapUs == 0L) {
            "Sound stamped in step with the picture again"
        } else {
            val side = if (gapUs < 0) "behind" else "ahead of"
            "Sound stamped %.1f s %s the picture: played in step with it".format(Locale.ROOT, abs(gapUs) / 1e6, side)
        }
        logEvent("playback", message)
    }

    /**
     * The video decoder ([decoder]) was still emptying after [BackgroundFlushAdapter.SLOW_FLUSH_MS]: let
     * go all the same ([releasedAnyway]), or waited for. Not known to happen: said, so that a TV whose
     * decoder hangs there shows it.
     */
    private fun logSlowFlush(decoder: String, releasedAnyway: Boolean) {
        val seconds = BackgroundFlushAdapter.SLOW_FLUSH_MS / 1000
        logEvent(
            "playback",
            if (releasedAnyway) "The video decoder ($decoder) was still emptying after $seconds s: let go all the same"
            else "The video decoder ($decoder) was still emptying after $seconds s: the channel waits for it"
        )
    }

    // ---- internals ----

    private fun ensurePlayer() {
        if (bundle != null) return
        val created = PlayerFactory.create(
            context, maxVideoHeight, pauseOnNoisyAudio, httpClient, rememberedPlaylists, startTimeline, { channelStarted },
            onSlowFlush = { decoder, releasedAnyway -> scope.launch { logSlowFlush(decoder, releasedAnyway) } }
        ) { gapUs ->
            scope.launch { logSoundRealigned(gapUs) }
        }
        created.evenVolume.leveler.enabled = evenVolume
        created.player.addListener(playerListener)
        created.player.addAnalyticsListener(analyticsListener)
        created.player.setVideoFrameMetadataListener(frameRateWatch)
        // A player rebuilt while a phone plays with its screen off stays sound only.
        if (soundOnly) {
            created.player.trackSelectionParameters = created.player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()
        }
        bundle = created
        playerIsNew = true
        _activePlayer.value = created.player
    }

    /**
     * Lets the player go and builds a new one in its place, which the video view binds to through
     * [activePlayer]. Nothing of the failed attempts carries over: not a decoder still held, nor a
     * player stuck in a call to a TV's media stack (releasing gives up on that after half a second).
     */
    private fun rebuildPlayer() {
        val old = bundle ?: return
        old.player.removeListener(playerListener)
        old.player.removeAnalyticsListener(analyticsListener)
        old.player.clearVideoFrameMetadataListener(frameRateWatch)
        old.player.release()
        old.calls.closeAll()
        bundle = null
        // A released player reports nothing more, not even that it stopped playing.
        playingSinceMs = 0L
        ensurePlayer()
    }

    /**
     * Follows what Android says about the network. A network that comes back restarts a channel that
     * failed meanwhile ([onNetworkRestored]). One that goes is said on screen
     * ([PlaybackStatus.networkLost]) once it has been gone for [NETWORK_LOSS_GRACE_MS] — a Wi-Fi that
     * drops for a moment as it reconnects is not worth a word — and for as long as it stays gone,
     * from before the picture stops: a channel plays on for up to a minute from what it has
     * buffered, and the Viewer then already knows why it stops, and that it is not the TV.
     *
     * A TV can report no network wrongly. A stream load that started after the report and completed
     * proves the network works (an HLS or DASH channel makes one every few seconds), and keeps the
     * notice off until Android reports a new loss (see the analytics listener's onLoadCompleted).
     */
    private suspend fun watchNetwork() {
        networkMonitor.status.collectLatest { status ->
            if (status == NetworkStatus.AVAILABLE) {
                networkLostAtMs = NO_LOSS
                if (_status.value.networkLost) {
                    logEvent("network", "Network connection back")
                    setNetworkLost(false)
                }
                onNetworkRestored()
            } else {
                networkLostAtMs = SystemClock.elapsedRealtime()
                networkLossDisproved = false
                delay(NETWORK_LOSS_GRACE_MS)
                if (!networkLossDisproved) {
                    logEvent("network", "Android reports no network connection: said on screen until it is back")
                    setNetworkLost(true)
                }
            }
        }
    }

    private fun setNetworkLost(lost: Boolean) {
        if (_status.value.networkLost != lost) _status.value = _status.value.copy(networkLost = lost)
    }

    private fun onNetworkRestored() {
        // Off screen (Settings, another app, standby) nobody is watching, and the way back re-tunes or
        // retries anyway; re-preparing here started the channel's sound over whatever was on screen.
        if (!onScreen) return
        if (currentChannel != null && waitingToPlayAgain() && !stillCannotPlay()) connectOnNetwork("network restored")
    }

    /** The channel is waiting for a retry, or failed and is tried again in the background. */
    private fun waitingToPlayAgain(): Boolean =
        _status.value.phase == PlaybackPhase.RECOVERING || _status.value.phase == PlaybackPhase.FAILED

    /**
     * Whether the standing failure is one nothing brings back ([PlaybackProblem.healing] false, e.g.
     * a channel this TV cannot decode, or one that is protected): the network coming back must not
     * reopen it, the Viewer would only wait out another round of the same (MTV-023). Manual retry
     * and tuning another channel stay free to try.
     */
    private fun stillCannotPlay(): Boolean = _status.value.problem?.healing == false

    /**
     * Connects the channel again at once, the network having come back or changed: the failures so far
     * may have been the old network's, so the retries start over.
     */
    private fun connectOnNetwork(reason: String) {
        // The quick retry already waiting goes too: left, it could fire after this try had the
        // channel playing again, and start it over, through another round of buffering.
        retryJob?.cancel()
        slowRetryJob?.cancel()
        recovery.reset()
        healRound = 0
        lastHealFailure = null
        // What came over the old network, a hotel's sign-in page say, is not the channel's format.
        currentChannel?.let { startFormat(it.url) }
        updateStatus(PlaybackPhase.PREPARING, message = null, prompt = false)
        reprepareCurrent(reason)
    }

    private suspend fun watchNetworkSwitches() {
        var seen = networkMonitor.switches.value
        networkMonitor.switches.collect { switches ->
            if (switches == seen) return@collect
            seen = switches
            networkSwitched()
        }
    }

    /**
     * Android moved to another network while one was up ([NetworkMonitor.switches]): on a phone, a
     * Wi-Fi that stopped carrying data and mobile data in its place. Android says there is a network
     * all through, so [watchNetwork] sees nothing. A Wi-Fi that drops out altogether takes its
     * connections with it, and Media3 connects again by itself; one that stays up and carries nothing
     * left the channel's connection hanging on it, and the channel played out what it had, then waited
     * out the stall watchdog ([STALL_TIMEOUT_MS]), or a read's 30 s timeout, before connecting again,
     * on the new network.
     *
     * A channel that is not playing (starting, stopped to load, waiting for a retry, failed) is
     * connected again at once, on the new network. One that plays is left to play: its connection may
     * well go on, and a new one would throw away what it has buffered. Should it stop to load on that
     * connection, it is connected again at once rather than after the watchdog's wait
     * ([stalledOnOldNetwork]).
     */
    private fun networkSwitched() {
        networkSwitchedAtMs = SystemClock.elapsedRealtime()
        logEvent("network", "Android moved to another network (Wi-Fi to mobile data, say)")
        if (!onScreen) return
        val p = bundle?.player ?: return
        if (currentChannel == null) return
        if ((waitingToPlayAgain() && !stillCannotPlay()) || p.playbackState == Player.STATE_BUFFERING)
            connectOnNetwork("another network took over")
    }

    /**
     * The channel stopped to load soon after Android moved to another network ([networkSwitched]),
     * with a request from before the move still open ([PlayerFactory.ChannelCalls.openFromBefore]):
     * that request is most likely stuck on the network that stopped carrying data, so the channel is
     * connected again at once.
     *
     * Soon: within [HANDOFF_STALL_WINDOW_MS]. A request that hung at the move leaves the channel what
     * it had buffered, a minute at most, so its stop comes within that. A later stop, or one with
     * every open request made since the move (an HLS or DASH channel's segments over the new network),
     * is an ordinary one, waited out as any other. The move used to be held against the channel until
     * its next tune, so that a stop an hour later threw the channel's start away and began it again;
     * then, in f0f055d, let go of at the first segment that came in since, which a separate sound
     * track's could be while the picture's request still hung.
     */
    private fun stalledOnOldNetwork(): Boolean {
        val switchedAt = networkSwitchedAtMs
        if (switchedAt == 0L || SystemClock.elapsedRealtime() - switchedAt >= HANDOFF_STALL_WINDOW_MS) return false
        return bundle?.calls?.openFromBefore(switchedAt) == true
    }

    /** [reason] is written to the history; null for a try that has written its own line. */
    private fun reprepareCurrent(reason: String?) {
        val p = bundle?.player ?: return
        val channel = currentChannel ?: return
        recoveryCount++
        soundFaults.restarted()
        prepareStartMs = SystemClock.elapsedRealtime()
        if (reason != null) logEvent("recovery", "Recovery attempt ${recovery.attempt} for ${channel.name}: $reason")
        nextLoadReason = reason
        if (load(p, channel)) {
            startBufferingWatchdog(START_TIMEOUT_MS)
            startNoDataWatch()
        }
    }

    /**
     * Hands [channel] to the player. For a stream type this build has no module for (RTSP, Smooth
     * Streaming), Media3 throws straight out of setMediaItem, which used to close the whole app on a
     * channel change: such a channel is reported as one that cannot be played instead.
     */
    private fun load(p: ExoPlayer, channel: Channel): Boolean = try {
        // What this load replaces, the player's next item included, needs no next connection.
        lineUpJob?.cancel()
        // Set on every load, not only on a tune: a refresh can give the channel being retried new ones.
        val request = streamRequestFor(channel, defaultUserAgent)
        bundle?.httpDataSourceFactory?.apply {
            setUserAgent(request.userAgent)
            setDefaultRequestProperties(request.headers)
        }
        // What is kept in memory is keyed by the request as well as the address (RememberedPlaylists):
        // set before newLoad, so this load's copies are filed, and served, under it.
        val identity = RememberedPlaylists.identityOf(request)
        rememberedPlaylists.newLoad(identity)
        val calls = bundle?.calls
        val thisLoad = calls?.nextLoad()
        bundle?.received?.let { answersAtLoad = it.opened; bytesAtLoad = it.bytes }
        loadedAtMs = SystemClock.elapsedRealtime()
        loadedAddress = request.address
        loadedIdentity = identity
        countersAtLoad = p.videoDecoderCounters
        framesAtLoad = countersAtLoad?.run { ensureUpdated(); renderedOutputBufferCount } ?: 0
        channelStarted = false
        if (thisLoad != null) startTimeline?.begin(thisLoad, loadedAtMs, nextLoadReason, loadAsHls)
        nextLoadReason = null
        p.setMediaItem(
            MediaItem.Builder()
                .setUri(request.address)
                .apply { if (loadAsHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                .setLiveConfiguration(STEADY_LIVE_SPEED)
                .build()
        )
        p.prepare()
        startTimeline?.prepared(SystemClock.elapsedRealtime())
        BootSteps.mark(BootTimeline.Phase.HANDED_OVER)
        // The load this one replaces lets go of the provider now, not when a silent read times out
        // (PlayerFactory.ChannelCalls).
        if (thisLoad != null) calls?.closeOlder(thisLoad)
        // A retry while FluxTV is off screen reconnects, and only plays once FluxTV is back. One
        // while Android has the channel paused (headphones unplugged, another app's sound) stays
        // paused: it used to start the sound again, out of the phone's speaker or over that app.
        p.playWhenReady = onScreen && !_pausedBySystem.value && !_pausedByViewer.value
        true
    } catch (e: RuntimeException) {
        // setMediaItem threw before replacing anything: cannotPlay() stops the previous channel rather
        // than leave it playing under this one's name.
        bundle?.channelSwitch?.pending = false
        cannotPlay("cannot open this stream type: $e")
        false
    }

    /** The channel cannot play on this TV at all: stop it and say so once, without retrying it. */
    private fun cannotPlay(reason: String) {
        retryJob?.cancel()
        bufferingWatchdog?.cancel()
        noDataWatch?.cancel()
        slowRetryJob?.cancel()
        stabilityJob?.cancel()
        frozenPictureWatch?.cancel()
        bundle?.player?.stop()
        logEvent("error", "Cannot play ${currentChannel?.name}: $reason")
        updateStatus(PlaybackPhase.FAILED, ErrorMapper.CANNOT_PLAY, prompt = true, problem = PlaybackProblem.CANNOT_PLAY)
    }

    /**
     * A decoder error gets one more try, a moment later and without a message, before the channel
     * is declared unplayable: a TV's hardware decoder can still be held by whatever used it last
     * (just after a boot or a wake, or a quick zap) and be free again a second later. So can its
     * sound output, while the TV set or an amplifier sets the HDMI sound up again.
     */
    private fun retryDecoderOnce() {
        // A terminal failure (no decoder for the format, a protected stream) does not say the
        // decoder was merely busy: retrying it once more just adds the same wait (MTV-023). A
        // transient decoder fault keeps its bounded retry, and Try again is not routed through
        // this, so it still retries a channel that cannot play.
        if (!retryingTerminal) {
            decoderRetried = true
            updateStatus(PlaybackPhase.RECOVERING, message = null, prompt = false)
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(DECODER_RETRY_DELAY_MS)
                reprepareCurrent("decoder error, trying once more")
            }
        }
    }

    /** Set while retrying a decoder failure the error mapper has classed as terminal. */
    private var retryingTerminal = false

    /**
     * Some IPTV addresses serve an HLS playlist without ".m3u8" in their path. The player then takes
     * the stream for a single file, finds no format it can read in it, and the channel never played,
     * however often it was retried. Such a channel gets a try as HLS ([tryOtherWay]); one that plays
     * that way is loaded as HLS from the start next time, also after FluxTV is closed ([streamTypes]).
     */
    private fun tryAsHls(): Boolean {
        val channel = currentChannel ?: return false
        if (loadAsHls) return false
        // An address that does say what it is (.m3u8, .mpd) was opened as that already.
        if (Util.inferContentType(Uri.parse(streamAddress(channel.url))) != C.CONTENT_TYPE_OTHER) return false
        return tryOtherWay(channel)
    }

    /**
     * Opened as HLS, and the answer is not an HLS playlist: the address gets a try as it is
     * ([tryOtherWay]), and is opened that way from the start next time if it plays.
     */
    private fun tryAsPlain(): Boolean {
        val channel = currentChannel ?: return false
        if (!loadAsHls) return false
        return tryOtherWay(channel)
    }

    /**
     * What came for [channel] did not read the way its address was opened: it is opened the other way,
     * straight away and without using the retry budget, once per start. Whether it was.
     *
     * A provider that is down for a moment can send a web page in the channel's place, as a good
     * answer. That reads neither way and says nothing of the channel, so only a load that plays teaches
     * which way its address goes (STATE_READY), and no failure shuts a way out:
     * - a channel that was playing from this load is tried again as it was: it has not changed, and one
     *   update of its playlist went wrong;
     * - once neither way has read, the retries go the way the channel has played before, and take the
     *   two ways in turn for one that never has;
     * - each background round is a start of its own ([startFormat]).
     * One such page had an HLS channel opened as a plain stream from then on, and it stayed off,
     * however long the provider had been sending it again, until the Viewer tuned it anew (2.1, 2.2).
     *
     * Only for the load actually prepared ([loadedAddress]): a refresh can have replaced the channel's
     * address, with a way of its own, while the old load was still reporting.
     */
    private fun tryOtherWay(channel: Channel): Boolean {
        if (loadedAddress != streamAddress(channel.url) || channelStarted) return false
        if (otherWayTried) {
            loadAsHls = playedAsHls(channel.url) ?: !loadAsHls
            return false
        }
        otherWayTried = true
        loadAsHls = !loadAsHls
        val toldInHistory = healRoundIsTold()
        if (toldInHistory) logEvent(
            "recovery",
            if (loadAsHls) "Stream format of ${channel.name} not recognised: trying it as HLS"
            else "${channel.name} is not an HLS stream: opening its address as it is"
        )
        val reason = if (loadAsHls) "trying the stream as HLS" else "opening the address as it is"
        reprepareCurrent(reason.takeIf { toldInHistory })
        return true
    }

    /**
     * How [url] is opened at a start of its channel: the way it goes as far as is known
     * ([firstTryAsHls]), and the other way after it should what comes not read that way
     * ([tryOtherWay]). A start is a tune, Try again, a new address, the network back, or a round of
     * background healing.
     */
    private fun startFormat(url: String) {
        loadAsHls = firstTryAsHls(url)
        otherWayTried = false
    }

    /**
     * Whether [url]'s first try opens it as HLS: the way it played before, and else as its address
     * looks ([looksLikeHlsList]). A wrong first try costs a failed one, a second or more, before the
     * other way is tried ([tryAsHls], [tryAsPlain]).
     */
    private fun firstTryAsHls(url: String): Boolean = playedAsHls(url) ?: looksLikeHlsList(url)

    /**
     * Whether [url] played as HLS or opened as it is, since FluxTV started or at an earlier start
     * ([streamTypes], which keeps only what an address does not look); null for one not known to have
     * played.
     */
    private fun playedAsHls(url: String): Boolean? = when (url) {
        in knownHls -> true
        in knownPlain -> false
        else -> streamTypes.isHls(url)
    }

    /**
     * Whether [url] ends in ".m3u", the older name of an HLS playlist. Media3 only takes ".m3u8" for HLS
     * and would open ".m3u" as a single file, which fails before [tryAsHls] gets its turn.
     */
    private fun looksLikeHlsList(url: String): Boolean =
        streamAddress(url).substringBefore('?').substringBefore('#').endsWith(".m3u", ignoreCase = true)

    /** The address answered with something that does not read as an HLS playlist at all. */
    private fun isNotHlsPlaylist(error: PlaybackException) =
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED

    /**
     * [problem]: why, for the recovery prompt's heading if this was the last retry. [answered]: the
     * provider said so with an HTTP status, which gets fewer quick retries (RecoveryPolicy.canRetry).
     */
    private fun scheduleRetry(message: String, reason: String, problem: PlaybackProblem, answered: Boolean = false) {
        if (!recovery.canRetry(problem, answered)) {
            failAndKeepTrying(message, reason, problem)
            return
        }
        val delayMs = recovery.nextDelayMs()
        // The problem goes with the message, for its icon: why, recognisable without reading. A
        // provider's answer gets its few seconds of quick retries with the dots alone, or with what
        // is said already: what follows is the picture or the screen saying the channel is not on,
        // and a message in between would only change again a moment later.
        val shown = if (answered && problem.notOn && _status.value.userMessage == null) null else message
        updateStatus(PlaybackPhase.RECOVERING, shown, prompt = false, attempt = recovery.attempt, problem = problem)
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(delayMs)
            reprepareCurrent(reason)
        }
    }

    /**
     * The channel did not come back: the prompt says why (REQ-REC-005), and FluxTV goes on trying in
     * the background without the Viewer pressing anything, however long it takes (REQ-BUF-006,
     * REQ-REC-003). A channel the provider keeps refusing or no longer has gets the playlist
     * reloaded too, in case it moved.
     */
    private fun failAndKeepTrying(message: String, reason: String, problem: PlaybackProblem) {
        // Healing is the active phase from here on: no failure of a round may reopen the quick
        // retries, not even one classed under a problem with a larger allowance (MTV-022). Nor may
        // the timer of a stream that played for a moment and ended: nothing plays from here on.
        recovery.parkForHealing()
        stabilityJob?.cancel()
        updateStatus(PlaybackPhase.FAILED, message, prompt = true, problem = problem)
        if (problem.notOn) markNotOn(currentChannel, notOn = true)
        when {
            healRound == 0 && problem.notOn ->
                logEvent("error", "${currentChannel?.name} is not on: $reason. Checking again every ${HEAL_ROUND_MS / 1000} s")
            healRound == 0 -> logEvent("error", "Recovery exhausted for ${currentChannel?.name}: $reason")
            reason != lastHealFailure ->
                logEvent("error", "Still not playing ${currentChannel?.name} after $healRound background tries: $reason")
        }
        lastHealFailure = reason
        if (problem == PlaybackProblem.REFUSED || problem == PlaybackProblem.GONE) requestPlaylistReload()
        scheduleHealRound()
    }

    /**
     * One round of background healing, [delayMs] from now; a round that fails schedules the next.
     * Each round is one try, not another series of quick retries, so the prompt stays steady rather
     * than coming and going, and a provider that refuses the channel gets one connection every
     * [HEAL_ROUND_MS] (REQ-REC-007): a flood of reconnects can get a subscription blocked.
     *
     * Each round starts the channel afresh: new connections to the provider in place of ones that may
     * have died quietly, a new player ([rebuildPlayer]), and the address opened as at a tune, whatever
     * came for it since ([startFormat]). It tries whatever Android says about the
     * network: a TV that wrongly reports none would otherwise never heal, and a network that is
     * really down costs one failed connection per round. While FluxTV is off screen the round waits
     * for it to come back; leaving the screen for good (onStop) or a new tune cancels it.
     */
    private fun scheduleHealRound(delayMs: Long = HEAL_ROUND_MS) {
        slowRetryJob?.cancel()
        slowRetryJob = scope.launch {
            delay(delayMs)
            while (!onScreen) delay(HEAL_ROUND_MS)
            val channel = currentChannel ?: return@launch
            healRound++
            if (healRoundIsTold()) {
                val network = if (networkMonitor.hasNetwork()) "" else " (Android reports no network: trying anyway)"
                logEvent("recovery", "Background try $healRound for ${channel.name}: new player and connections$network")
            }
            // Only connections lying idle are closed, never a playlist or guide download under way.
            withContext(Dispatchers.IO) { runCatching { httpClient().connectionPool.evictAll() } }
            rebuildPlayer()
            // The video view binds to the new player on its next frame. Started before that, the
            // decoder could get its surface late, which some TV decoders answer with sound and no
            // picture (see onStop); so the round waits for the surface, a moment at most.
            bundle?.player?.let { p -> withTimeoutOrNull(SURFACE_WAIT_MS) { while (p.surfaceSize.width <= 0) delay(20) } }
            currentChannel?.let { startFormat(it.url) }
            reprepareCurrent(reason = null)
        }
    }

    /**
     * Whether the history tells of this background round: of the first few and then of every tenth, so
     * that a long outage does not push everything else out of it. Always true outside the rounds.
     */
    private fun healRoundIsTold(): Boolean = healRound <= 3 || healRound % 10 == 0

    /**
     * Asks the app to reload the playlist ([playlistReloadWanted]), at most once every
     * [PLAYLIST_RELOAD_MIN_GAP_MS]: a large playlist is a heavy download for a TV and the provider.
     */
    private fun requestPlaylistReload() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPlaylistReloadMs < PLAYLIST_RELOAD_MIN_GAP_MS) return
        lastPlaylistReloadMs = now
        logEvent("recovery", "${currentChannel?.name} keeps being refused or not found: reloading the playlist in case it moved")
        _playlistReloadWanted.tryEmit(Unit)
    }

    /**
     * Recorded by the app once the reload [playlistReloadWanted] asked for has finished. [accountHint]:
     * what it found about the account that says why the provider refuses channels (the subscription
     * ended, every screen it allows in use…), for the reconnecting screen ([PlaybackStatus.accountHint]);
     * null for nothing more than the refusal says. It stands for every channel refused until one
     * plays: the reload is not done again for half an hour ([PLAYLIST_RELOAD_MIN_GAP_MS]), and what
     * it found is about the account, not the channel.
     */
    fun logPlaylistReload(result: String, accountHint: String? = null) {
        logEvent("recovery", result)
        _status.value = _status.value.copy(accountHint = accountHint)
    }

    /**
     * Another playlist is in use, or the one in use has a new link (another account, say): what the
     * last reload found about the account no longer holds, and a refusal from the new one has the
     * playlist reloaded at once rather than up to half an hour later.
     */
    fun playlistChanged() {
        lastPlaylistReloadMs = -PLAYLIST_RELOAD_MIN_GAP_MS
        if (_status.value.accountHint != null) _status.value = _status.value.copy(accountHint = null)
    }

    /**
     * A provider that answers for a channel and then sends nothing: many IPTV panels do that for a
     * channel whose source is down, and keep the connection open. Such a channel used to show the
     * moving dots for 15 s, then be retried six times, each with as long a wait: about two and a
     * half minutes of "wait" before the screen said anything else.
     *
     * Armed by every start of a channel. If, [NO_DATA_MS] later, the channel is still not playing,
     * the provider has answered and next to nothing has come since ([FirstSeconds]), the channel is
     * started once more on a new connection: a panel starting a channel's source for its first
     * viewer can be slow. If that one brings nothing either in [NO_DATA_AGAIN_MS], the screen says
     * the channel is not on ([PlaybackProblem.UNAVAILABLE]), about 14 s after the tune, and FluxTV
     * keeps checking in the background, as for any failure, a round of [NO_DATA_AGAIN_MS] at a time.
     * A provider that sends, if slowly, is waited for as before: the channel is on its way. One that
     * has not answered at all is left to the connection's own timeouts and to the watchdog
     * ([startBufferingWatchdog]), which waits for the answer to a request the provider took: some
     * hold it while they start the channel, others to answer at last with nothing in it
     * ([nothingInTheAnswer]). So is one still holding a request of the channel when the time is up,
     * its other requests answered: an HLS channel's playlists come at once, a few hundred bytes, and
     * its first piece of video from a server that can take longer. Counted as silence, such a channel
     * was started over at 6 s while that answer was on its way, and said not to be on at 14 s.
     */
    private fun startNoDataWatch() {
        noDataWatch?.cancel()
        val b = bundle ?: return
        val answers = b.received.opened
        val bytes = b.received.bytes
        val windowMs = if (silentTries == 0 && healRound == 0) NO_DATA_MS else NO_DATA_AGAIN_MS
        noDataWatch = scope.launch {
            delay(windowMs)
            if (bundle !== b || !onScreen || b.player.playbackState != Player.STATE_BUFFERING) return@launch
            val seen = FirstSeconds.of(
                answers = b.received.opened - answers,
                bytes = b.received.bytes - bytes,
                awaiting = b.calls.unansweredForMs() != null
            )
            if (seen != FirstSeconds.SILENT) return@launch
            val reason = "the provider answered but sent nothing in ${windowMs / 1000} s"
            bufferingWatchdog?.cancel()
            if (healRound == 0 && silentTries == 0) {
                silentTries = 1
                logEvent("recovery", "${currentChannel?.name}: $reason; trying once more on a new connection")
                reprepareCurrent(reason = null)
            } else {
                retryJob?.cancel()
                // The connection held open for nothing is let go: a provider that counts this
                // subscription's connections would count it as a TV watching.
                b.player.stop()
                b.calls.closeAll()
                failAndKeepTrying(ErrorMapper.CHANNEL_UNAVAILABLE, reason, PlaybackProblem.UNAVAILABLE)
            }
        }
    }

    /**
     * The provider answered the channel's request with nothing in it ([FirstSeconds.answeredWithNothing]):
     * an IPTV panel saying a channel whose source is down is not on. One seen did it after holding
     * the request for 20 s, so the channel used to be reconnected for over two minutes under
     * "Connection interrupted", then tried as HLS, before the screen said it was not on.
     *
     * An answer that came as late as [startNoDataWatch] waits for silence in all is said at once: the
     * channel is not on, and FluxTV keeps checking in the background. A quicker one gets the one more
     * try on a new connection that silence gets, a panel starting a channel's source being slow at
     * times; and a background round says it at once, as silence does.
     */
    private fun nothingInTheAnswer() {
        val reason = "the provider answered with nothing in it"
        val answeredAfterMs = SystemClock.elapsedRealtime() - loadedAtMs
        if (healRound == 0 && silentTries == 0 && answeredAfterMs < NO_DATA_MS + NO_DATA_AGAIN_MS) {
            silentTries = 1
            logEvent("recovery", "${currentChannel?.name}: $reason; trying once more on a new connection")
            reprepareCurrent(reason = null)
            return
        }
        failAndKeepTrying(ErrorMapper.CHANNEL_UNAVAILABLE, reason, PlaybackProblem.UNAVAILABLE)
    }

    /**
     * A load of the channel completed ([media]). For a live channel read as one plain stream
     * (MPEG-TS), that is the provider ending the stream, while the player plays on from what it
     * holds, a few seconds. The player used to notice only once that ran out (STATE_ENDED): measured
     * on the Galaxy A33, the picture then stopped for over a second under "Connection interrupted",
     * at every end.
     *
     * The same channel is lined up as the player's next item instead, so that it connects again while
     * the picture plays on, and goes on into the new connection where the old one ends: Media3 loads
     * the next item once the one playing is wholly loaded and its length known, which the end of the
     * stream gives it. A connection starts with the last seconds the provider sent, its head start
     * (about 4 s), so one made at once would show again what is left to play of the old one. Lined up
     * with [LINE_UP_LEAD_MS] of picture left, it repeats at most that, less the time it takes to
     * connect, and a quick connection leaves no stop. A provider that restarted the channel sends it
     * on a new clock, with nothing repeated.
     *
     * A stream that ends within [LINE_UP_MIN_PLAY_MS] of its connection is not lined up: STATE_ENDED's
     * retries, with their pauses, keep a provider that ends every connection at once from being asked
     * again and again ([streamEnded]). Nor is HLS: a live playlist does not end, and one that does
     * gets STATE_ENDED.
     */
    private fun streamLoadEnded(eventTime: AnalyticsListener.EventTime, media: MediaLoadData) {
        val plainStream = media.trackFormat == null &&
            (media.dataType == C.DATA_TYPE_MEDIA || media.dataType == C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE)
        val p = bundle?.player ?: return
        val channel = currentChannel ?: return
        if (!plainStream || loadAsHls || p.mediaItemCount != 1 || eventTime.windowIndex != p.currentMediaItemIndex ||
            !p.isCurrentMediaItemLive || SystemClock.elapsedRealtime() - loadedAtMs < LINE_UP_MIN_PLAY_MS
        ) return
        lineUpJob?.cancel()
        lineUpJob = scope.launch {
            while (p.totalBufferedDuration > LINE_UP_LEAD_MS) delay(LINE_UP_POLL_MS)
            val item = p.currentMediaItem
            if (bundle?.player !== p || item == null || p.mediaItemCount != 1 ||
                p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED
            ) return@launch
            lineUps++
            // The first few and then every tenth, so that a provider ending every connection does
            // not push everything else out of the history.
            if (lineUps <= 3 || lineUps % 10 == 0) {
                val times = if (lineUps > 1) " (the ${ordinal(lineUps)} time since it was tuned)" else ""
                logEvent("recovery", "The provider ended the stream of ${channel.name}$times: connecting again while the picture plays on")
            }
            // The new connection is a load of its own, for an answer with nothing in it (nothingInTheAnswer).
            bundle?.received?.let { answersAtLoad = it.opened; bytesAtLoad = it.bytes }
            loadedAtMs = SystemClock.elapsedRealtime()
            p.addMediaItem(item)
        }
    }

    /**
     * The stream ended with nothing lined up to go on into ([streamLoadEnded]): one that played too
     * short a while for that, an HLS stream that ended, or a next connection that failed. The first
     * end since the channel last played steadily is reconnected at once, under the dots alone
     * (REQ-BUF-003): the 1 s pause and the "Connection interrupted" it used to get made most of the
     * picture's stop. One that keeps ending gets the usual retries, with their pauses and message.
     */
    private fun streamEnded() {
        lineUpJob?.cancel()
        if (recovery.attempt > 0 || healRound > 0) {
            scheduleRetry(ErrorMapper.CONNECTION_INTERRUPTED, "stream ended", PlaybackProblem.CONNECTION)
            return
        }
        recovery.countImmediate()
        retryJob?.cancel()
        updateStatus(PlaybackPhase.RECOVERING, message = null, prompt = false)
        reprepareCurrent("stream ended")
    }

    private fun ordinal(n: Int): String = n.toString() + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }

    /** Marks [channel] not on, or on again, in what the screen is told ([PlaybackStatus.notOn]). */
    private fun markNotOn(channel: Channel?, notOn: Boolean) {
        val id = channel?.stableId ?: return
        val now = SystemClock.elapsedRealtime()
        if (notOn) {
            notOnSince[id] = now
        } else if (notOnSince.remove(id) == null) {
            return
        }
        notOnSince.values.removeAll { now - it > NOT_ON_MEMORY_MS }
        _status.value = _status.value.copy(notOn = notOnSince.keys.toSet())
    }

    /**
     * Re-prepares a channel that is still buffering after [timeoutMs]. Every prepare arms it, not only
     * the player reporting that it started buffering: Media3 reports no change when a channel is
     * loaded while the player is already buffering (zapping on before the last channel started, or
     * this watchdog's own retry), which left a channel that never started with no recovery at all.
     *
     * A stall of playback that had begun, and that is filling up again when its time runs out, is
     * waited out instead, a window at a time and for [STALL_MAX_WAIT_MS] at most: the data is coming
     * in, only not yet the [PlayerFactory.BUFFER_AFTER_STALL_MS] it goes on with. A channel the
     * server sends at the live rate fills no faster than it plays, so a dropout of a few seconds
     * outlasted the timeout while it refilled, and the reconnect threw that refill away and started
     * over with a thinner buffer than the one it had nearly rebuilt, which the next dropout emptied
     * again: one stall after another. A stall that stopped filling is not a matter of waiting, and
     * is reconnected as before.
     *
     * Nor is one that has more than it needs to play on and still does not ([StallReading]): the
     * data came, and what came does not play. That is reconnected too, a fresh start being what a
     * stream that changed its make-up mid-way needs, but said as itself ([PlaybackProblem.STREAM]),
     * not as a failing connection, and not counted towards a slow one. Either way the history says
     * how much was loaded, what came in during the wait, and what the decoders made of it.
     */
    private fun startBufferingWatchdog(timeoutMs: Long = STALL_TIMEOUT_MS) {
        bufferingWatchdog?.cancel()
        // A start (or a restart) has no playback to resume yet, and keeps its one deadline, unless
        // the provider is holding its request (below).
        val waitOutRefill = timeoutMs == STALL_TIMEOUT_MS
        bufferingWatchdog = scope.launch {
            var bufferedMs = bundle?.player?.totalBufferedDuration ?: 0L
            val received = bundle?.received
            val bytesAtStart = received?.bytes ?: 0L
            var waitedMs = 0L
            var answerAwaited = false
            while (true) {
                delay(timeoutMs)
                waitedMs += timeoutMs
                val p = bundle?.player ?: return@launch
                // Off screen nobody is watching; onResume() arms it again if the stall is still there.
                if (p.playbackState != Player.STATE_BUFFERING || !onScreen) return@launch
                val nowBufferedMs = p.totalBufferedDuration
                val refilling = nowBufferedMs - bufferedMs >= STALL_REFILL_MIN_MS &&
                    nowBufferedMs < PlayerFactory.BUFFER_AFTER_STALL_MS
                bufferedMs = nowBufferedMs
                if (waitOutRefill && refilling && waitedMs < STALL_MAX_WAIT_MS) continue
                // A request the provider took and has not answered is waited for, [ANSWER_WAIT_MS]
                // more at most: a panel starting the channel's source for its first viewer answers
                // once it has it, and a new request would start that wait over; one whose source is
                // down answers at last with nothing in it, which says the channel is not on
                // (nothingInTheAnswer). Cut short at 15 s, such a channel was asked for again and
                // again under "Connection interrupted" and never got as far as that answer.
                val unansweredMs = bundle?.calls?.unansweredForMs()
                if (unansweredMs != null && waitedMs < timeoutMs + ANSWER_WAIT_MS) {
                    if (!answerAwaited && healRound == 0) {
                        logEvent(
                            "buffering",
                            "${currentChannel?.name}: the provider has not answered in ${unansweredMs / 1000} s; " +
                                "waiting for its answer rather than asking again"
                        )
                    }
                    answerAwaited = true
                    continue
                }
                val reading = StallReading(
                    waitedMs = waitedMs,
                    bufferedMs = nowBufferedMs,
                    receivedBytes = ((received?.bytes ?: 0L) - bytesAtStart).coerceAtLeast(0L),
                    picturesShown = p.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount },
                    soundBuffers = p.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount }
                )
                if (reading.dataDoesNotPlay) {
                    stallStartedMs = 0L
                    logEvent("buffering", "${currentChannel?.name} does not play with plenty loaded: ${reading.describe()}")
                    scheduleRetry(ErrorMapper.NOT_PLAYING, "loaded but not playing", PlaybackProblem.STREAM)
                    return@launch
                }
                if (stallStartedMs > 0L) {
                    stallStartedMs = 0L
                    noteStall()
                }
                logEvent("buffering", "Prolonged buffering on ${currentChannel?.name}: ${reading.describe()}")
                scheduleRetry(ErrorMapper.CONNECTION_INTERRUPTED, "prolonged buffering", PlaybackProblem.CONNECTION)
                return@launch
            }
        }
    }

    /**
     * A stall the Viewer noticed (it lasted [NOTICEABLE_STALL_MS] or more). [SLOW_STALLS] of them
     * within [SLOW_WINDOW_MS] are said on screen ([PlaybackStatus.slowConnection]): the connection is
     * too slow for this channel, which is why it keeps stopping, and not the TV. The adaptive
     * quality goes on lowering the picture by itself meanwhile (REQ-ADP). The notice goes once the
     * channel has played for a whole window without a noticeable stall.
     */
    private fun noteStall() {
        val now = SystemClock.elapsedRealtime()
        recentStalls.addLast(now)
        while (now - recentStalls.first() > SLOW_WINDOW_MS) recentStalls.removeFirst()
        if (recentStalls.size >= SLOW_STALLS && !_status.value.slowConnection) {
            logEvent(
                "buffering",
                "${currentChannel?.name} stopped to load ${recentStalls.size} times in ${SLOW_WINDOW_MS / 60_000} min: " +
                    "slow connection said on screen"
            )
            _status.value = _status.value.copy(slowConnection = true)
        }
        if (!_status.value.slowConnection) return
        slowConnectionJob?.cancel()
        slowConnectionJob = scope.launch {
            delay(SLOW_WINDOW_MS)
            recentStalls.clear()
            _status.value = _status.value.copy(slowConnection = false)
        }
    }

    /** [problem] said in the middle of the picture, or null; [only]: change it only from this one. */
    private fun setPictureProblem(problem: PlaybackProblem?, only: PlaybackProblem? = null) {
        val current = _status.value.pictureProblem
        if (current == problem || (only != null && current != only)) return
        _status.value = _status.value.copy(pictureProblem = problem)
    }

    /**
     * A stall that recovered must not count against the next one: once playback has run without
     * interruption for a while the retry budget is restored (any stall or error cancels the timer),
     * so a long session never ends on the failure prompt after a series of recovered stalls.
     */
    private fun startStabilityTimer() {
        stabilityJob?.cancel()
        stabilityJob = scope.launch {
            delay(STABLE_PLAYBACK_MS)
            decoderRetried = false
            if (recovery.attempt > 0) {
                recovery.reset()
                updateStatus(
                    _status.value.phase,
                    _status.value.userMessage,
                    _status.value.showRecoveryPrompt,
                    problem = _status.value.problem
                )
                logEvent("recovery", "Playback stable for ${STABLE_PLAYBACK_MS / 1000} s: recovery budget restored")
            }
        }
    }

    /**
     * Some TV decoders stop putting out pictures while the sound plays on: the picture freezes and
     * nothing reports an error. While a channel plays on screen with its picture, this checks every
     * few seconds that new frames keep coming, and [PictureStandstill] says what a picture standing
     * still calls for. A frozen one gets its decoder let go and the channel prepared again, which
     * builds a new one: straight away the first [MAX_FROZEN_RESTARTS] times per tune. After those,
     * the picture that stops again is said on screen ([PlaybackProblem.FROZEN]) and restarted once it
     * has stayed stopped for [HEAL_ROUND_MS], as background healing does, so a decoder that always
     * freezes can neither loop nor be left frozen for good. Pictures that start coming again by
     * themselves take the notice away.
     *
     * A decoder that is still handing over frames the renderer then drops for arriving too late to
     * show is left alone ([PictureStandstill.Verdict.BEHIND]): that is a box with no power to spare,
     * not a stuck decoder, and restarting it would only cost it its progress and add the load of a
     * fresh start — the stutter's opposite cure.
     *
     * Started again at every STATE_READY, after a stall too; the frames shown count from the load
     * ([framesSinceLoad]), not from this start, so a picture that stops soon after it begins or
     * comes back is caught like any other.
     */
    private fun startFrozenPictureWatch() {
        frozenPictureWatch?.cancel()
        frozenPictureWatch = scope.launch {
            var lastFrames = -1
            var lastFrameAtMs = 0L
            var positionAtLastFrame = 0L
            var droppedAtLastFrame = 0
            var droppingForLatenessLogged = false
            while (true) {
                delay(FROZEN_CHECK_MS)
                val p = bundle?.player ?: return@launch
                val counters = p.videoDecoderCounters
                if (!onScreen || !p.isPlaying || counters == null || !p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                    lastFrames = -1 // paused, buffering, sound only: start counting again afterwards
                    // Whatever stopped playback now says so itself (the dots of a stall, say).
                    setPictureProblem(null, only = PlaybackProblem.FROZEN)
                    continue
                }
                counters.ensureUpdated()
                val frames = counters.renderedOutputBufferCount
                val now = SystemClock.elapsedRealtime()
                if (lastFrames < 0 || frames != lastFrames) {
                    if (lastFrames in 0 until frames) setPictureProblem(null, only = PlaybackProblem.FROZEN) // moving again
                    if (framesSinceLoad(counters) > 0) pictureReachedScreen()
                    lastFrames = frames
                    lastFrameAtMs = now
                    positionAtLastFrame = p.currentPosition
                    droppedAtLastFrame = counters.droppedBufferCount
                    droppingForLatenessLogged = false
                    continue
                }
                val standstill = PictureStandstill(
                    framesShown = framesSinceLoad(counters),
                    stillForMs = now - lastFrameAtMs,
                    playedOnMs = p.currentPosition - positionAtLastFrame,
                    droppedMeanwhile = counters.droppedBufferCount - droppedAtLastFrame
                )
                when (standstill.verdict) {
                    PictureStandstill.Verdict.WAIT -> continue

                    PictureStandstill.Verdict.NO_PICTURE -> {
                        if (noPictureReported) continue
                        noPictureReported = true
                        val channel = currentChannel
                        if (channel != null && channel.stableId == noPictureViewRebuiltFor) {
                            logEvent(
                                "decoder",
                                "${channel.name} still plays its sound with no picture, on a rebuilt video view: " +
                                    "left playing its sound"
                            )
                            setPictureProblem(PlaybackProblem.SOUND_ONLY)
                            // The watch goes on: a picture that comes after all (one stamped far ahead
                            // of its sound, say) takes the notice away as its first frame shows
                            // (pictureReachedScreen), and is watched for a freeze like any other. It
                            // used to stop here, leaving "Sound only." over the picture.
                            continue
                        }
                        noPictureViewRebuiltFor = channel?.stableId
                        logEvent(
                            "decoder",
                            "${currentChannel?.name} plays its sound, but no picture has reached the screen: " +
                                "rebuilding the video view"
                        )
                        _noPictureOnScreen.tryEmit(Unit)
                        // On too: the tune that follows the rebuild starts a new watch, and should the
                        // app not rebuild the view (FluxTV not on its Easy screen), this one goes on.
                        continue
                    }

                    // The decoder is alive, only behind: a Raspberry Pi 5 decoding in software while
                    // something else, such as a screen share, takes the cores. A restart frees a stuck
                    // decoder, but throws away a busy one's progress and adds the load of building a
                    // fresh decoder, making the stutter worse. Leave it to catch up (the dropped-frame
                    // count is in Diagnostics), and measure the next window afresh so a real freeze
                    // after this is still caught.
                    PictureStandstill.Verdict.BEHIND -> {
                        if (!droppingForLatenessLogged) {
                            droppingForLatenessLogged = true
                            logEvent(
                                "decoder",
                                "${currentChannel?.name}: the picture is behind and frames are being dropped " +
                                    "(this box is busy), not frozen — the decoder is left to catch up"
                            )
                        }
                        setPictureProblem(null, only = PlaybackProblem.FROZEN)
                        lastFrameAtMs = now
                        positionAtLastFrame = p.currentPosition
                        droppedAtLastFrame = counters.droppedBufferCount
                    }

                    PictureStandstill.Verdict.FROZEN -> {
                        if (frozenRestarts < MAX_FROZEN_RESTARTS ||
                            standstill.stillForMs >= PictureStandstill.FROZEN_PICTURE_MS + HEAL_ROUND_MS
                        ) {
                            restartFrozenPicture()
                            return@launch
                        }
                        if (_status.value.pictureProblem != PlaybackProblem.FROZEN) {
                            if (frozenRestarts == MAX_FROZEN_RESTARTS) {
                                logEvent(
                                    "decoder",
                                    "The picture of ${currentChannel?.name} keeps freezing on this TV: said on screen, " +
                                        "and restarted every ${HEAL_ROUND_MS / 1000} s while it stays stopped"
                                )
                            }
                            setPictureProblem(PlaybackProblem.FROZEN)
                        }
                    }
                }
            }
        }
    }

    /**
     * A frame of the channel reached the screen: a video view rebuilt for it worked, or the picture
     * came by itself, and is no longer said to be missing.
     */
    private fun pictureReachedScreen() {
        noPictureViewRebuiltFor = null
        decoderSurfaceRebuiltFor = null
        // A frame of this load really showed: the no-picture episode is over. The next one — after an
        // automatic reprepare, say — is a new episode, and gets its own fresh verdict (one rebuilt
        // view, then said on screen), not this episode's silence. When no frame ever arrives this is
        // never called, and the episode stays bounded as it is.
        noPictureReported = false
        if (_status.value.pictureProblem == PlaybackProblem.SOUND_ONLY &&
            bundle?.player?.currentTracks?.isTypeSupported(C.TRACK_TYPE_VIDEO, /* allowExceedsCapabilities = */ true) == true
        ) setPictureProblem(null)
    }

    /**
     * The frames [counters] have put on screen since the channel was last handed to the player
     * ([load]): all of theirs if the decoder has been started again since, and so counts from 0.
     */
    private fun framesSinceLoad(counters: DecoderCounters): Int =
        if (counters === countersAtLoad) counters.renderedOutputBufferCount - framesAtLoad
        else counters.renderedOutputBufferCount

    private fun restartFrozenPicture() {
        val p = bundle?.player ?: return
        val channel = currentChannel ?: return
        frozenRestarts++
        val quick = frozenRestarts <= MAX_FROZEN_RESTARTS
        if (quick) logEvent("decoder", "The picture of ${channel.name} froze while the sound played on: restarting its decoder")
        setPictureProblem(null, only = PlaybackProblem.FROZEN)
        // The moving dots while it restarts, as for any wait; nor does it count as a stall.
        updateStatus(PlaybackPhase.RECOVERING, message = null, prompt = false)
        p.stop() // lets the decoder go: prepared again, the channel gets a new one
        // The later restarts were announced once, when they began (see startFrozenPictureWatch).
        reprepareCurrent(if (quick) "picture froze" else null)
    }

    /**
     * A live stream the player fell behind (the TV was busy, or playback stalled for a long time) is
     * not a failure: jump back to the live edge. It shows no message and uses no retry budget. If it
     * happens again straight away it is treated as a normal error instead, so this can never loop.
     */
    private fun rejoinLive(): Boolean {
        val p = bundle?.player ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastLiveRejoinMs < LIVE_REJOIN_MIN_GAP_MS) return false
        lastLiveRejoinMs = now
        logEvent("recovery", "Fell behind the live stream; rejoining the live edge")
        p.seekToDefaultPosition()
        p.prepare()
        startBufferingWatchdog(START_TIMEOUT_MS)
        return true
    }

    private fun updateStatus(
        phase: PlaybackPhase,
        message: String?,
        prompt: Boolean,
        attempt: Int = recovery.attempt,
        problem: PlaybackProblem? = null
    ) {
        _status.value = _status.value.copy(
            phase = phase,
            channel = currentChannel,
            userMessage = message,
            showRecoveryPrompt = prompt,
            recoveryAttempt = attempt,
            problem = problem
        )
    }

    /**
     * A fault of the sound from [source] that Media3 reported and may get over. Written when it
     * starts an episode (SoundFaultEpisodes): the first, or the first again once the sound has played
     * on without one, or on another channel. How the episode ends is written when it does.
     */
    private fun noteSoundFault(source: String, error: Exception) {
        val kind = error.javaClass.simpleName.ifEmpty { error.javaClass.name }
        if (soundFaults.fault(source, kind, SystemClock.elapsedRealtime())) {
            val message = error.message?.trim().orEmpty()
            logEvent("decoder", "$source fault: " + if (message.isEmpty()) kind else "$kind: $message")
        }
        scheduleSoundCheck()
    }

    /** Ends the sound's fault episodes the sound has played on from, when the first of them may be. */
    private fun scheduleSoundCheck() {
        soundCheckJob?.cancel()
        soundCheckJob = null
        val at = soundFaults.nextCheckMs(playingSinceMs) ?: return
        soundCheckJob = scope.launch {
            delay((at - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            soundCheckJob = null
            writeSoundFaults(soundFaults.recovered(SystemClock.elapsedRealtime(), playingSinceMs))
            scheduleSoundCheck()
        }
    }

    private fun endSoundFaults(end: SoundFaultEpisodes.End) {
        soundCheckJob?.cancel()
        soundCheckJob = null
        writeSoundFaults(soundFaults.endAll(end))
    }

    private fun writeSoundFaults(ended: List<SoundFaultEpisodes.Ended>) {
        for (episode in ended) logEvent("decoder", episode.describe(AppName))
    }

    private fun logEvent(category: String, message: String) {
        diagnosticsStore.append(DiagnosticsEvent(System.currentTimeMillis(), currentChannel?.name, category, message))
    }

    /**
     * The channel's first picture is on screen (MotionTV, [BuildConfig.PICTURE_TIMING]): how long that
     * took since it was asked for, in the history ("Picture in …") and on the Diagnostics page with
     * what is typical of the last channels. Not the same as "Ready in …": the first picture usually
     * shows, still, a little before the player has enough to play on (on the phone emulator, 40 to
     * 90 ms before), and a decoder slow to start can draw it after. The two together say which.
     */
    private fun notePictureShown() {
        val ms = SystemClock.elapsedRealtime() - pictureAskedAtMs
        pictureAskedAtMs = 0L
        pictureTimes.add(ms)
        _diagnostics.value = _diagnostics.value.copy(
            pictureTimeMs = ms,
            typicalPictureTimeMs = pictureTimes.typical,
            pictureTimesCounted = pictureTimes.count
        )
        logEvent("startup", "Picture in $ms ms" + fromMemoryNote())
    }

    /**
     * The last start, step by step, on the Diagnostics page once the channel plays, and in the history
     * once its picture is in too (at once for a channel with no picture). Once per load.
     */
    private fun tellStartSteps() {
        val timeline = startTimeline ?: return
        if (timeline.told) return
        val steps = timeline.steps(playlistFromMemory()) ?: return
        _diagnostics.value = _diagnostics.value.copy(startSteps = steps.rows())
        val video = bundle?.player?.currentTracks?.isTypeSelected(C.TRACK_TYPE_VIDEO) == true
        if (steps.pictureMs == null && video) return
        timeline.markTold()
        val line = steps.historyLine()
        logEvent("startup", line)
        // For a TV on adb: `adb logcat -s FluxTV:I | findstr startsteps`. The line has no address in it.
        Log.i("FluxTV", "[startsteps] $line")
    }

    /**
     * The app's own cold start, phase by phase ([BootSteps]), once its first channel plays and its
     * picture is in (at once for a channel with no picture, or when [needPicture] is false: the
     * channel is being left before its picture came). Once per process; the player is only looked at
     * while the start is still to be told, so builds without start steps do nothing here.
     */
    private fun tellBootSteps(needPicture: Boolean? = null) {
        val timeline = BootSteps.timeline ?: return
        if (timeline.told) return
        val line = timeline.takeLine(
            needPicture ?: (bundle?.player?.currentTracks?.isTypeSelected(C.TRACK_TYPE_VIDEO) == true)
        ) ?: return
        logEvent("startup", line)
        Log.i("FluxTV", "[startsteps] $line")
    }

    /** Whether the current load's master playlist was answered from memory ([rememberedPlaylists]). */
    private fun playlistFromMemory(): Boolean = loadedAddress?.let(rememberedPlaylists::servedThisLoad) == true

    /** Said after a start's times in the history when its master playlist came from memory. */
    private fun fromMemoryNote(): String = if (playlistFromMemory()) " (playlist kept from last time)" else ""

    /** The key a copy of [address] for [identity] is filed under, as RememberedPlaylists keys it. */
    private fun keyOf(address: String, identity: String): String =
        if (identity.isEmpty()) address else identity + RememberedPlaylists.KEY_SEPARATION + address

    /** Re-reads the live figures (buffer, bandwidth, state); the Diagnostics page calls this once a second. */
    fun refreshDiagnostics() {
        val p = bundle?.player ?: return
        _diagnostics.value = _diagnostics.value.copy(
            channelName = currentChannel?.name,
            channelUrl = currentChannel?.url,
            bufferedMs = p.totalBufferedDuration,
            bandwidthBps = bundle?.bandwidthMeter?.bitrateEstimate ?: 0L,
            bufferingEvents = bufferingEvents,
            recoveryCount = recoveryCount,
            droppedFrames = droppedFramesTotal,
            volumeLevelling = levellingLabel(),
            playbackState = stateName(p.playbackState)
        )
    }

    private fun levellingLabel(): String {
        val processor = bundle?.evenVolume ?: return "—"
        return when {
            !evenVolume -> "Off"
            // Sound passed through undecoded, to the TV set or an amplifier, cannot be levelled.
            !processor.isActive -> "Not possible for this sound"
            else -> String.format(Locale.US, "%+.1f dB", processor.leveler.gainDb)
        }
    }

    private fun stateName(state: Int): String = when (state) {
        Player.STATE_IDLE -> "IDLE"
        Player.STATE_BUFFERING -> "BUFFERING"
        Player.STATE_READY -> "READY"
        Player.STATE_ENDED -> "ENDED"
        else -> "UNKNOWN"
    }

    /**
     * Heuristic classification of a MediaCodec decoder name. Android software video decoders are
     * named "OMX.google.*" (legacy) or "c2.android.*" (Codec2); everything else is a
     * vendor/hardware decoder (e.g. "c2.amlogic.*", "OMX.amlogic.*" on TV boxes). FFmpeg decoders
     * are software even where the ROM lists them as hardware-accelerated ("c2.ffmpeg.*" on the
     * Raspberry Pi 5 does, for H.264 too, which that board has no hardware for); the exception is
     * HEVC there, which the FFmpeg component hands to the board's V4L2 HEVC block. (REQ-HW-006)
     */
    private fun isSoftwareDecoderName(name: String): Boolean {
        val n = name.lowercase()
        return n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("omx.ffmpeg.") ||
            (n.startsWith("c2.ffmpeg.") && !n.startsWith("c2.ffmpeg.hevc."))
    }

    /** The codec a decoder name is for, or null when the name does not say, to tell a fallback from a zap. */
    private fun decoderCodec(name: String): String? {
        val n = name.lowercase()
        return when {
            "avc" in n || "h264" in n -> "avc"
            "hevc" in n || "h265" in n -> "hevc"
            "mpeg2" in n -> "mpeg2"
            "mpeg4" in n -> "mpeg4"
            "vp8" in n -> "vp8"
            "vp9" in n -> "vp9"
            "av1" in n || "av01" in n -> "av1"
            else -> null
        }
    }

    private val playerListener = object : Player.Listener {
        /**
         * The player went on into the connection lined up as the stream ended ([streamLoadEnded]):
         * the item it finished is taken off, so that the channel is one item again, ready for the
         * next end.
         */
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val p = bundle?.player ?: return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && p.currentMediaItemIndex > 0) {
                p.removeMediaItems(0, p.currentMediaItemIndex)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playingSinceMs = if (isPlaying) SystemClock.elapsedRealtime() else 0L
            scheduleSoundCheck()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _pausedBySystem.value = !playWhenReady && (
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                )
            // With the screen off there is no Play to press: headphones unplugged or another app's
            // sound ends the listening, rather than leave the phone holding a paused channel.
            if (_pausedBySystem.value && _playingWithScreenOff.value) {
                endScreenOffPlayback(
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) "Headphones unplugged with the screen off"
                    else "Another app took the sound with the screen off"
                )
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    bufferingEvents++
                    stabilityJob?.cancel()
                    startBufferingWatchdog()
                    if (_status.value.phase == PlaybackPhase.PLAYING) {
                        // Short transient disturbances don't get an intrusive message (REQ-BUF-003):
                        // the screen shows only the moving dots, once it has lasted a moment.
                        updateStatus(PlaybackPhase.BUFFERING, message = null, prompt = false)
                        if (onScreen) stallStartedMs = SystemClock.elapsedRealtime()
                        if (onScreen && stalledOnOldNetwork()) {
                            stallStartedMs = 0L
                            connectOnNetwork("stopped to load on a connection from before the network changed")
                        }
                    }
                }

                Player.STATE_READY -> {
                    bundle?.channelSwitch?.pending = false
                    bufferingWatchdog?.cancel()
                    noDataWatch?.cancel()
                    silentTries = 0
                    markNotOn(currentChannel, notOn = false)
                    slowRetryJob?.cancel()
                    // A quick retry still waiting goes too. Only the watchdog's can find the channel
                    // playing (an error stops the player): it gave up on a load that went on loading
                    // through the retry's pause, and has the channel playing after all. Left, the retry
                    // threw that away and started the channel over, through another round of buffering;
                    // a channel whose first connection came in late could be started over every time.
                    if (retryJob?.isActive == true) {
                        retryJob?.cancel()
                        logEvent("recovery", "${currentChannel?.name} plays again by itself: the retry waiting for it is dropped")
                    }
                    if (stallStartedMs > 0L) {
                        if (SystemClock.elapsedRealtime() - stallStartedMs >= NOTICEABLE_STALL_MS) noteStall()
                        stallStartedMs = 0L
                    }
                    // What learned this is the load the player prepared, not whichever channel is
                    // current now: a refresh can have replaced the channel before the old load
                    // reported. Only a load of the channel now current teaches its format.
                    currentChannel?.let {
                        if (loadedAddress == streamAddress(it.url)) {
                            (if (loadAsHls) knownHls else knownPlain).add(it.url)
                            (if (loadAsHls) knownPlain else knownHls).remove(it.url)
                            streamTypes.played(it.url, hls = loadAsHls, asAddressLooks = looksLikeHlsList(it.url))
                        }
                    }
                    // Should it stop and what comes next not read, that is a new question.
                    otherWayTried = false
                    if (healRound > 0) {
                        val tries = if (healRound == 1) "1 background try" else "$healRound background tries"
                        logEvent("recovery", "${currentChannel?.name} is playing again after $tries")
                        healRound = 0
                        lastHealFailure = null
                        recovery.healed()
                    }
                    // A kept master playlist that got the channel this far worked.
                    rememberedPlaylists.started()
                    channelStarted = true
                    if (prepareStartMs > 0L) {
                        val startup = SystemClock.elapsedRealtime() - prepareStartMs
                        prepareStartMs = 0L
                        _diagnostics.value = _diagnostics.value.copy(startupTimeMs = startup)
                        logEvent("startup", "Ready in $startup ms" + fromMemoryNote())
                        startTimeline?.playing(SystemClock.elapsedRealtime())
                        tellStartSteps()
                        BootSteps.mark(BootTimeline.Phase.PLAYING)
                        tellBootSteps()
                    }
                    if (BootTrace.awaitingFirstPlay) {
                        BootTrace.awaitingFirstPlay = false
                        logEvent("boot", BootTrace.stamp("Picture playing"))
                    }
                    startStabilityTimer()
                    startFrozenPictureWatch()
                    // The account lets channels play after all: what the last reload found no longer holds.
                    if (_status.value.accountHint != null || _status.value.limitReported) {
                        _status.value = _status.value.copy(accountHint = null, limitReported = false)
                    }
                    updateStatus(PlaybackPhase.PLAYING, message = null, prompt = false)
                }

                Player.STATE_ENDED -> streamEnded()

                Player.STATE_IDLE -> { }
            }
            refreshDiagnostics()
        }

        override fun onRenderedFirstFrame() {
            // A last picture of the channel left, drawn just as this one was asked for, comes while
            // none of this one's tracks are known yet: it is not this channel's.
            if (bundle?.player?.currentTracks?.isEmpty != false) return
            if (pictureAskedAtMs > 0L) notePictureShown()
            startTimeline?.let {
                it.picture(SystemClock.elapsedRealtime())
                tellStartSteps()
            }
            BootSteps.mark(BootTimeline.Phase.PICTURE)
            tellBootSteps()
        }

        override fun onPlayerError(error: PlaybackException) {
            // A retry on its way, the watchdog's say, would start the channel a second time over
            // what this error starts now (a try as HLS was started and replaced 3 s later), or
            // start it under the screen saying it is not on: what follows is this error's to say.
            retryJob?.cancel()
            bufferingWatchdog?.cancel()
            noDataWatch?.cancel()
            stabilityJob?.cancel()
            stallStartedMs = 0L // an error is not a stall: it is said as itself
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && rejoinLive()) return
            // The master playlist came from memory and the channel failed before it started: what it
            // lists may have run out. The provider is asked for it again at once; the channel's next
            // copies are kept for less time, or none at all (RememberedPlaylists.failed). A fault once
            // the channel plays (prepareStartMs is cleared then) is the network's.
            if (error.errorCode in LOAD_FAULTS && prepareStartMs > 0L && playlistFromMemory()) {
                loadedAddress?.let { rememberedPlaylists.failed(keyOf(it, loadedIdentity), error.errorCode) }
                logEvent(
                    "recovery",
                    "${currentChannel?.name}: the playlist kept from last time did not work " +
                        "(${error.errorCodeName}): asking the provider for it again"
                )
                reprepareCurrent(null)
                return
            }
            val received = bundle?.received
            if (received != null && FirstSeconds.answeredWithNothing(
                    error.errorCode,
                    answers = received.opened - answersAtLoad,
                    bytes = received.bytes - bytesAtLoad
                )
            ) {
                nothingInTheAnswer()
                return
            }
            if (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED && tryAsHls()) return
            if (isNotHlsPlaylist(error) && tryAsPlain()) return
            val hasNetwork = networkMonitor.hasNetwork()
            val mapped = ErrorMapper.map(error, hasNetwork)
            // A background round that fails as the last one did is not written again (see failAndKeepTrying).
            if (healRound == 0 || mapped.technical != lastHealFailure) logEvent("error", mapped.technical)
            // A refusal is said as the provider's screen limit only when its answer says so.
            val limit = mapped.problem == PlaybackProblem.REFUSED && ErrorMapper.limitReported(error)
            if (limit != _status.value.limitReported) {
                if (limit) logEvent("error", "The provider's answer says its screen limit is reached")
                _status.value = _status.value.copy(limitReported = limit)
            }
            // Media3 did not get over a fault of the sound it had reported: it stopped with it. The
            // episode stays open: the retry below may bring the sound back, which ends it as recovered.
            if (mapped.kind == ErrorKind.SOUND_OUTPUT || mapped.problem == PlaybackProblem.SOUND_DECODER) {
                soundFaults.stoppedByError()
            }
            when {
                mapped.recoverable -> scheduleRetry(mapped.userMessage, mapped.technical, mapped.problem, mapped.answered)
                (mapped.kind == ErrorKind.DECODER || mapped.kind == ErrorKind.SOUND_OUTPUT) && !decoderRetried -> {
                    // The FFmpeg renderer draws to the video view's surface, and its connection to it
                    // outlives it: the next hardware decoder cannot be configured on that surface, and
                    // fails however often it is started again on it. Only a new video view helps, so
                    // the app rebuilds it and the channel is tuned again once — else this fault, once
                    // the sound of an MPEG-2 channel has played through the software renderer, would
                    // end every later channel's picture (H.264, say) for good.
                    val poisonedSurface = mapped.kind == ErrorKind.DECODER && !ErrorMapper.fromSound(error) &&
                        lastVideoDecoder?.startsWith("ffmpegMpeg2") == true
                    val channel = currentChannel
                    if (poisonedSurface && channel != null && channel.stableId != decoderSurfaceRebuiltFor) {
                        decoderSurfaceRebuiltFor = channel.stableId
                        logEvent(
                            "decoder",
                            "${channel.name}: the software decoder used the video view's surface, so the next " +
                                "decoder cannot start on it — rebuilding the video view"
                        )
                        _decoderSurfaceRebuildWanted.tryEmit(Unit)
                    }
                    // A CANNOT_PLAY decoder failure (nothing this TV has decodes the format) gets no
                    // further try: the failure stands at once (MTV-023).
                    retryingTerminal = mapped.problem == PlaybackProblem.CANNOT_PLAY
                    retryDecoderOnce()
                    retryingTerminal = false
                }
                mapped.keepTrying -> failAndKeepTrying(mapped.userMessage, mapped.technical, mapped.problem)
                else -> updateStatus(PlaybackPhase.FAILED, mapped.userMessage, prompt = true, problem = mapped.problem)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            // What this says of the picture and the sound is written under the channel now current:
            // kept to the load that answers it, as tryAsHls, tryAsPlain and STATE_READY are. A late
            // report of a load the Viewer has zapped away from would tag the new channel with
            // "found no sound track" (or sound only) while its own sound plays.
            val channel = currentChannel
            val answersCurrentLoad = channel != null && loadedAddress == streamAddress(channel.url)
            if (answersCurrentLoad && tracks.isEmpty) return
            startTimeline?.tracks(SystemClock.elapsedRealtime())
            if (!answersCurrentLoad) return
            val video = tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, /* allowExceedsCapabilities = */ true)
            val audio = tracks.isTypeSupported(C.TRACK_TYPE_AUDIO, /* allowExceedsCapabilities = */ true)
            if (!video && !audio) {
                // DRM-protected (FluxTV has no DRM) or only in formats this TV cannot decode. The
                // player need not raise an error for that and may just show nothing, so FluxTV says it.
                cannotPlay("nothing in this stream that this TV can play (DRM-protected, or unsupported formats)")
            } else if (!video && tracks.containsType(C.TRACK_TYPE_VIDEO)) {
                // A black screen with sound looks broken: it is said in the middle of the picture.
                if (_status.value.pictureProblem != PlaybackProblem.SOUND_ONLY) {
                    logEvent("decoder", "This $thisDevice cannot decode the picture of ${channel.name}: sound only")
                }
                setPictureProblem(PlaybackProblem.SOUND_ONLY)
            } else {
                setPictureProblem(null, only = PlaybackProblem.SOUND_ONLY)
            }
            // The mirror of sound only: a picture without sound, which looked like the TV's volume
            // turned down. Said in a corner, where it does not cover the picture, for as long as it
            // lasts, and why: no sound track found (which says what FluxTV found, not what the provider
            // sent), or a format this device cannot decode (FFmpeg decodes most that Android cannot).
            // A sound decoder or output that fails is neither: it stops the channel, and
            // onPlayerError says so.
            val noSound = when {
                !video -> null // nothing to play, or sound only: said above
                !tracks.containsType(C.TRACK_TYPE_AUDIO) -> NoSound.NO_TRACK
                !audio -> NoSound.UNSUPPORTED
                else -> null
            }
            if (noSound != _status.value.noSound) {
                when (noSound) {
                    NoSound.NO_TRACK -> logEvent(
                        "decoder",
                        "Found no sound track in ${channel?.name}: picture only. The stream may have none, or " +
                            "one Media3 does not recognise (a stream table it does not read, a sound type it does not know)"
                    )
                    NoSound.UNSUPPORTED -> {
                        val formats = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                            .flatMap { group -> (0 until group.length).map { group.getTrackFormat(it) } }
                            .mapNotNull { it.codecs ?: it.sampleMimeType }
                            .distinct()
                            .joinToString(", ")
                        logEvent("decoder", "This $thisDevice cannot decode the sound of ${channel?.name} ($formats): picture only")
                    }
                    null -> {}
                }
                _status.value = _status.value.copy(noSound = noSound)
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _diagnostics.value = _diagnostics.value.copy(
                videoWidth = videoSize.width,
                videoHeight = videoSize.height
            )
        }
    }

    /**
     * [fps] measured from the frames of tune [tune] (see [FrameRateWatch]), 0 when they kept no steady
     * rate, which puts the TV back in its own mode. Dropped when another channel has been tuned since,
     * or the stream said its rate after all.
     */
    private fun onFrameRateMeasured(tune: Int, fps: Float) {
        if (tune != tuneNumber || frameRateSaid) return
        measuredFrameRate = fps
        _videoFrameRate.value = fps
        _diagnostics.value = _diagnostics.value.copy(frameRate = fps, frameRateMeasured = fps > 0f)
    }

    /**
     * Measures the frame rate of a channel whose stream does not say it, from the frames shown (see
     * [FrameRateEstimator]), once per tune. Media3 reports each frame on the player's own thread, as
     * it is about to be shown; the rate is handed to the main thread ([onFrameRateMeasured]). Once it
     * is in, or while nothing is measured, a frame costs one read of [measuring].
     */
    private inner class FrameRateWatch : VideoFrameMetadataListener {
        /** The tune being measured, 0 for none: set on the main thread, read on the player's. */
        private val measuring = AtomicInteger(0)
        private val estimator = FrameRateEstimator()
        private var fedTune = 0

        fun start(tune: Int) = measuring.set(tune)

        fun stop() = measuring.set(0)

        override fun onVideoFrameAboutToBeRendered(
            presentationTimeUs: Long,
            releaseTimeNs: Long,
            format: Format,
            mediaFormat: MediaFormat?
        ) {
            val tune = measuring.get()
            if (tune == 0) return
            // Locked: a player rebuilt mid-measure ([rebuildPlayer]) can report from two threads at once.
            val fps = synchronized(estimator) {
                if (tune != fedTune) {
                    estimator.reset()
                    fedTune = tune
                }
                estimator.onFrame(presentationTimeUs)
            } ?: return
            if (measuring.compareAndSet(tune, 0)) scope.launch { onFrameRateMeasured(tune, fps) }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        /**
         * A load of the stream (an HLS or DASH segment or playlist) that started after Android
         * reported the network gone, and completed: the network works, whatever Android says, so
         * it is not said on screen (see [watchNetwork]).
         */
        override fun onLoadCompleted(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData
        ) {
            streamLoadEnded(eventTime, mediaLoadData)
            if (networkLostAtMs == NO_LOSS || networkLossDisproved) return
            if (loadEventInfo.elapsedRealtimeMs - loadEventInfo.loadDurationMs <= networkLostAtMs) return
            networkLossDisproved = true
            logEvent("network", "Android reports no network, but the channel's data still comes in: not said on screen")
            setNetworkLost(false)
        }

        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long
        ) {
            droppedFramesTotal += droppedFrames
            _diagnostics.value = _diagnostics.value.copy(droppedFrames = droppedFramesTotal)
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            // A decoder kept from the channel before plays this one too, and says no "initialized".
            decoderReuseEvaluation?.takeIf { it.result != DecoderReuseEvaluation.REUSE_RESULT_NO }?.let { kept ->
                _diagnostics.value = _diagnostics.value.copy(
                    videoDecoder = kept.decoderName,
                    hardwareDecoding = !isSoftwareDecoderName(kept.decoderName),
                    videoDecoderKept = true
                )
                startTimeline?.decoderKept(kept.decoderName, !isSoftwareDecoderName(kept.decoderName), SystemClock.elapsedRealtime())
            }
            val fps = if (format.frameRate > 0f) format.frameRate else 0f
            if (fps > 0f) {
                frameRateSaid = true
                frameRateWatch.stop()
                _videoFrameRate.value = fps
            } else if (bundle?.channelSwitch?.pending == true && !frameRateSaid) {
                // A new channel whose stream does not say its rate (plain MPEG-TS never does) is
                // measured from its first frames ([onFrameRateMeasured]). It used to keep the channel
                // before's, and the TV its 50 Hz for a 24 or 30 fps picture. Until the rate is in, the
                // one before stays: going to the TV's own mode meanwhile could switch it twice.
                frameRateWatch.start(tuneNumber)
            }
            _diagnostics.value = _diagnostics.value.copy(
                frameRate = if (fps > 0f) fps else measuredFrameRate,
                frameRateMeasured = fps <= 0f && measuredFrameRate > 0f,
                videoBitrate = if (format.bitrate != Format.NO_VALUE) format.bitrate else _diagnostics.value.videoBitrate,
                videoCodec = format.codecs ?: format.sampleMimeType,
                videoWidth = if (format.width != Format.NO_VALUE) format.width else _diagnostics.value.videoWidth,
                videoHeight = if (format.height != Format.NO_VALUE) format.height else _diagnostics.value.videoHeight
            )
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            // As for the picture: a sound decoder kept from the channel before says no "initialized".
            // The report names the codec Media3 has open (its MediaCodecInfo), not one the format suggests.
            val kept = decoderReuseEvaluation?.takeIf { it.result != DecoderReuseEvaluation.REUSE_RESULT_NO }?.decoderName
            _diagnostics.value = _diagnostics.value.copy(
                audioCodec = format.codecs ?: format.sampleMimeType,
                audioDecoder = kept ?: _diagnostics.value.audioDecoder,
                audioDecoderKept = kept != null || _diagnostics.value.audioDecoderKept
            )
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long
        ) {
            _diagnostics.value = _diagnostics.value.copy(bandwidthBps = bitrateEstimate)
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            val hardware = !isSoftwareDecoderName(decoderName)
            startTimeline?.decoderCreated(decoderName, hardware, initializationDurationMs, SystemClock.elapsedRealtime())
            val previous = lastVideoDecoder
            lastVideoDecoder = decoderName
            _diagnostics.value = _diagnostics.value.copy(
                videoDecoder = decoderName,
                hardwareDecoding = hardware,
                videoDecoderKept = false
            )
            // Record decoder selection, and flag a hardware -> software fallback explicitly (REQ-HW-006).
            // A channel in another codec that only has a software decoder is not a fallback.
            if (previous != null && previous != decoderName && !isSoftwareDecoderName(previous) && !hardware &&
                decoderCodec(previous) == decoderCodec(decoderName)
            ) {
                logEvent("decoder", "Fell back to software decoder: $decoderName")
            } else {
                logEvent("decoder", "Video decoder: $decoderName (${if (hardware) "hardware" else "software"})")
            }
        }

        // The sound's side, which the history said nothing of: which decoder, how the sound leaves
        // the TV, and the faults of either that Media3 reports and may get over by itself. The
        // decoder and output are written when they change rather than for every channel, as most
        // channels of a playlist are alike; the Diagnostics page shows the channel's own.

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            _diagnostics.value = _diagnostics.value.copy(audioDecoder = decoderName, audioDecoderKept = false)
            if (decoderName != lastAudioDecoder) logEvent("decoder", "Sound decoder: $decoderName")
            lastAudioDecoder = decoderName
        }

        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, config: AudioSink.AudioTrackConfig) {
            val output = SoundOutput.describe(config.encoding, config.sampleRate, config.channelConfig, config.offload, config.tunneling)
            // Sound passed through has no decoder here: Media3 lets go of the one it had.
            val passedThrough = SoundOutput.passedThrough(config.encoding, config.offload)
            if (passedThrough) lastAudioDecoder = null
            _diagnostics.value = _diagnostics.value.copy(
                audioDecoder = if (passedThrough) null else _diagnostics.value.audioDecoder,
                audioDecoderKept = !passedThrough && _diagnostics.value.audioDecoderKept,
                soundOutput = output,
                soundPassedThrough = passedThrough
            )
            if (output != lastSoundOutput) logEvent("decoder", "Sound output: $output")
            lastSoundOutput = output
            // Sound is reaching the TV: proof against a "found no sound track" said of this start.
            // Said before its tracks were read (a stream table read late), or of the load before in
            // the instant before its guard came in, it goes; UNSUPPORTED stays, as this says the
            // sound plays, not that this TV reads its format.
            if (_status.value.noSound == NoSound.NO_TRACK) {
                logEvent("decoder", "Sound plays after all: the no-sound notice was wrong")
                _status.value = _status.value.copy(noSound = null)
            }
        }

        /**
         * A fault of the sound output Media3 reports as it tries to get over it: an output that would
         * not open at first, a write that failed, or sound whose time stamps jumped (packets lost from
         * the stream), which it puts back in step. One it does not get over ends in onPlayerError;
         * whether it did is written when the episode ends ([noteSoundFault]). A channel whose sound
         * breaks up or drifts from the picture shows here what happened to it.
         */
        override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
            noteSoundFault("Sound output", audioSinkError)
        }

        /** A fault of the sound's decoder Media3 may get over; one it does not ends in onPlayerError. */
        override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) {
            noteSoundFault("Sound decoder", audioCodecError)
        }
    }

    private companion object {
        /**
         * How many "plays as HLS" / "plays as it is" hints are kept at most, the most recently used:
         * the stream in play and the channels returned to stay, addresses no longer asked about make
         * room (MTV-030). One squeezed out costs only its next start's first try.
         */
        private const val FORMAT_HINTS_MAX = 256

        /**
         * Live channels play at their own pace, never faster or slower. Left to itself, Media3 keeps
         * a live DASH channel (and an HLS one whose playlist sets a hold-back) at a set distance
         * behind live by playing it up to 3% fast or slow, retuned every second. The sound was
         * stretched to match, which wavers audibly, and each retune drained and restarted the sound
         * path, a small break in it each time, which also set the volume levelling off at its
         * fast pace again. The picture's frames came at 3% off the rate the TV had been switched to
         * for them, so some were shown twice or not at all: a regular stutter. A channel that falls
         * too far behind live is brought back to it by [rejoinLive] instead. The media item's
         * setting wins over anything a manifest asks for.
         */
        val STEADY_LIVE_SPEED: MediaItem.LiveConfiguration =
            MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build()

        /** Uninterrupted playback after which the retry budget is restored. */
        const val STABLE_PLAYBACK_MS = 20_000L

        /** Minimum gap between silent live-edge rejoins before an error is treated as a real one. */
        const val LIVE_REJOIN_MIN_GAP_MS = 10_000L

        /**
         * A pause longer than this plays on from the live picture: providers drop a connection left
         * idle long before, and few keep more than this of a channel to go back in.
         */
        const val LIVE_PAUSE_MAX_MS = 30 * 60_000L

        /**
         * How long a channel may take from a prepare to its first picture before it is prepared
         * again. Longer than a stall: a slow server or a TV just out of boot needs a few seconds more
         * to start, and restarting it then only throws that start away.
         */
        const val START_TIMEOUT_MS = 15_000L

        /**
         * Errors loading a stream: the network, the provider's answer (2000s) or what it sent (3000s).
         * One of these after a master playlist answered from memory has it fetched again.
         */
        private val LOAD_FAULTS = 2000 until 4000

        /**
         * How much longer than its window the watchdog waits for a request the provider took and has
         * not answered ([startBufferingWatchdog]): 30 s in all for a start, as long as the connection
         * waits for an answer before it gives up (newHttpClient's read timeout).
         */
        const val ANSWER_WAIT_MS = 15_000L

        /** How long playback that had started may stay buffering before it is prepared again (REQ-BUF-003). */
        const val STALL_TIMEOUT_MS = 8_000L

        /**
         * How long after Android moves to another network a stop with a request from before it still
         * open is taken for that request stuck on the old network ([stalledOnOldNetwork]): the player
         * holds at most a minute ahead (PlayerFactory's maxBufferMs), so one that hung at the move
         * runs dry within it.
         */
        const val HANDOFF_STALL_WINDOW_MS = 60_000L

        /**
         * A stall whose buffer grew by this much over its last [STALL_TIMEOUT_MS] is filling up again,
         * and is given another window rather than reconnected; up to [STALL_MAX_WAIT_MS] in all.
         */
        const val STALL_REFILL_MIN_MS = 500L
        const val STALL_MAX_WAIT_MS = 30_000L

        /** The pause before the one retry a decoder error gets, for the decoder to be let go. */
        const val DECODER_RETRY_DELAY_MS = 1_500L

        /** How often the frozen-picture watch looks; how long a picture may stand still is [PictureStandstill]'s. */
        const val FROZEN_CHECK_MS = 2_000L

        /**
         * Restarts for a frozen picture straight away, per tune; after them, one at most every
         * [HEAL_ROUND_MS], so a decoder that always freezes cannot loop.
         */
        const val MAX_FROZEN_RESTARTS = 3

        /** The pause between background healing rounds, see [scheduleHealRound]. */
        const val HEAL_ROUND_MS = 30_000L

        /**
         * How long a channel's start may bring nothing from a provider that answered before it is
         * started once more ([NO_DATA_MS]), and the once more, or a background round, before the
         * screen says it is not on ([NO_DATA_AGAIN_MS]); see [startNoDataWatch]. The channels of a
         * working provider show their picture in about a second, the slowest seen in 4 s.
         */
        const val NO_DATA_MS = 6_000L
        const val NO_DATA_AGAIN_MS = 8_000L

        /**
         * A stream the provider ended gets its next connection lined up when this much of its picture
         * is left to play, and only when it had played at least [LINE_UP_MIN_PLAY_MS] since its
         * connection ([streamLoadEnded]); what is left is looked at every [LINE_UP_POLL_MS].
         */
        const val LINE_UP_LEAD_MS = 1_500L
        const val LINE_UP_MIN_PLAY_MS = 10_000L
        const val LINE_UP_POLL_MS = 200L

        /** How long a channel found not on is kept from being offered as the way out of another. */
        const val NOT_ON_MEMORY_MS = 10 * 60_000L

        /** How long a healing round waits for the video view to take the new player. */
        const val SURFACE_WAIT_MS = 2_000L

        /** The least time between two playlist reloads asked for by healing. */
        const val PLAYLIST_RELOAD_MIN_GAP_MS = 30 * 60_000L

        /** [networkLostAtMs] while Android reports a network. */
        const val NO_LOSS = Long.MAX_VALUE

        /** How long the network has to be gone before the screen says so, see [watchNetwork]. */
        const val NETWORK_LOSS_GRACE_MS = 3_000L

        /** A stall at least this long is one the Viewer saw, and counts towards a slow connection. */
        const val NOTICEABLE_STALL_MS = 1_000L

        /** This many noticeable stalls within the window are said on screen as a slow connection. */
        const val SLOW_STALLS = 3
        const val SLOW_WINDOW_MS = 2 * 60_000L
    }
}
