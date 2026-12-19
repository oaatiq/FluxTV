package com.fluxtv.app.ui.library

import android.graphics.Color as AndroidColor
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.fluxtv.app.AppName
import com.fluxtv.app.playback.ErrorMapper
import com.fluxtv.app.playback.NetworkStatus
import com.fluxtv.app.playback.PlaybackProblem
import com.fluxtv.app.playback.VodLoadErrorPolicy
import com.fluxtv.app.playback.VodPlayerFactory
import com.fluxtv.app.playback.VodRecovery
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.TouchBackButton
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.easymode.ConnectionBadge
import com.fluxtv.app.ui.easymode.ConnectionNotice
import com.fluxtv.app.ui.easymode.StreamNotice
import com.fluxtv.app.ui.easymode.StreamNoticeCard
import com.fluxtv.app.ui.easymode.WaitingDots
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.Locale

/** How often the place reached is saved while a film plays, besides on pause, on leaving and at the end. */
private const val SAVE_EVERY_MS = 10_000L

/**
 * Paused this long, the film lets go of its connection to the provider (see [VodPlayer]). A shorter
 * pause keeps it, and the film goes on at once from what it holds.
 */
private const val RELEASE_WHEN_PAUSED_MS = 60_000L

/** How often where it has got to is noted, to tell an end from one cut off ([VodRecovery.endedEarly]). */
private const val REACHED_EVERY_MS = 500L

/**
 * Plays a film, or episodes one after the other, with FluxTV's own controls ([FilmControls]): play and
 * pause, the time bar, 10 s back and 30 s forward, the previous and next episode, and the choice of
 * sound and subtitles, large and named, as the rest of the TV's screens are. They answer the remote
 * (any arrow or OK shows them; ◀ ▶ on the time bar move 10 s) and touch alike. Back leaves, back to
 * the film's or series' page. In an episode's last seconds, a card says which one comes next and when
 * ([UpNextCard]).
 *
 * The place reached is saved every few seconds, on pause and on leaving, for Resume and Continue
 * watching; an episode played to its end counts as watched, and the next one starts. One that stops
 * well before its length was cut off by the provider ([VodRecovery.endedEarly]): it is not counted as
 * watched, and starts again where it stopped, as after a lost connection. On a phone, the screen turns
 * sideways while it plays.
 *
 * A paused film still holds a connection to the provider: Media3 fills its buffer, then keeps the
 * connection open until it reads on. An account that allows one screen then refused every other one,
 * for as long as the film stayed paused. So FluxTV leaving the screen (Home, standby) stops the film
 * where it is, which closes it, and coming back shows it again, paused there; a pause of more than
 * [RELEASE_WHEN_PAUSED_MS] closes it too, the picture kept on screen. Play (or the remote's play key)
 * opens it again and goes on from the same place.
 *
 * A panel may send a film's .mp4 address on to an HLS stream; a film that does not read as a file is
 * opened once more as HLS before it fails.
 *
 * A film that stops because the connection or the provider's server failed starts again by itself
 * where it stopped ([VodRecovery]): after a pause, at once when the network comes back, and only while
 * FluxTV is on screen. "Reconnecting…" shows meanwhile; the error screen only once the tries are up,
 * and even then the film goes on trying in the background, as live TV's channels do, for whatever
 * passes by itself (the connection, the server, a provider still counting the screen the Wi-Fi
 * dropped): the error screen goes as soon as it plays. A film that stops to load says why after a few
 * seconds, with live TV's icons and moving dots, and one that does not fill up any more is
 * reconnected; Android reporting no network is said in a corner while the film plays on from what it
 * has loaded.
 */
@Composable
fun VodPlayer(
    request: PlayRequest,
    model: LibraryModel,
    httpClient: () -> OkHttpClient,
    userAgent: String,
    maxVideoHeight: Int,
    networkStatus: StateFlow<NetworkStatus>,
    /** Goes up each time the network comes back, or another takes over (NetworkMonitor.returns). */
    networkReturns: StateFlow<Int>,
    onFullscreen: (Boolean) -> Unit,
    /** Leaves the film at once for live TV, as [AppViewModel.closeLibrary] does from the grid. */
    onLiveTv: () -> Unit
) {
    val context = LocalContext.current
    val touch = LocalTouchUi.current
    val player = remember(request.token) {
        VodPlayerFactory.create(context, httpClient, userAgent, maxVideoHeight, pauseOnNoisyAudio = touch)
    }
    var index by remember(request.token) { mutableIntStateOf(request.startIndex) }
    var error by remember(request.token) { mutableStateOf<String?>(null) }
    // The error screen's problem passes by itself, and the film is tried again in the background.
    var healing by remember(request.token) { mutableStateOf(false) }
    // Said while the player waits to start again by itself; null otherwise.
    var reconnecting by remember(request.token) { mutableStateOf<String?>(null) }
    // The film has stopped to load for a while, on screen: said, with why.
    var stalled by remember(request.token) { mutableStateOf(false) }
    // Android has reported no network for a moment.
    var networkLost by remember { mutableStateOf(false) }
    // The player's state and whether it is to play, as the screen-on rule looks at them.
    var screenPlayerState by remember(request.token) { mutableIntStateOf(Player.STATE_IDLE) }
    var screenPlayWhenReady by remember(request.token) { mutableStateOf(true) }
    val recovery = remember(request.token) { RecoveryJobs() }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var controlsShown by remember { mutableStateOf(true) }
    val retryFocus = remember { FocusRequester() }
    // The film's controls take the remote's keys from here while they are away (FilmControls).
    val controlsFocus = remember { FocusRequester() }
    val fullscreen by rememberUpdatedState(onFullscreen)

    // The place reached in what plays now, with its length once known.
    fun save(position: Long = player.currentPosition, duration: Long = player.duration) {
        val playable = request.queue.getOrNull(player.currentMediaItemIndex) ?: return
        model.recordProgress(playable, position, if (duration == C.TIME_UNSET) 0 else duration)
    }

    // Set to [watchStall] just below. The recovery jobs ask for a fresh look at the stall after their
    // prepare(), which can have begun one that no later change of state would answer; the look needs
    // [reconnectStall], which needs the jobs, so it is reached through here.
    var recheckStall: () -> Unit = {}
    // Set once [reconnectStall] is declared: the stall's own look reaches it through here, for it in
    // turn needs the recovery jobs above it.
    var doReconnectStall: (String, Boolean) -> Unit = { _, _ -> }

    // A film stopped to load, on screen and with nothing else said: after a moment the screen says why
    // ([stalled]), and one that fills up no further is reconnected. Looked at again at every change of
    // the player's state — and asked again after a recovery's prepare() ([recheckStall]) — the look
    // ends with the stall.
    fun watchStall() {
        val stalling = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady &&
            error == null && recovery.retry?.isActive != true
        if (!stalling) {
            recovery.stall?.cancel()
            recovery.stall = null
            stalled = false
            return
        }
        if (recovery.stall?.isActive == true) return
        recovery.stall = scope.launch {
            var buffered = player.totalBufferedDuration
            var stuckMs = 0L
            var windowMs = VodRecovery.STALL_NOTICE_MS
            while (true) {
                delay(windowMs)
                if (!stalled) {
                    stalled = true
                    request.queue.getOrNull(player.currentMediaItemIndex)
                        ?.let { model.logPlaybackEvent(it, "stopped to load for ${windowMs / 1000} s: said on screen") }
                }
                val now = player.totalBufferedDuration
                stuckMs = VodRecovery.stuckAfter(stuckMs, now - buffered, windowMs)
                buffered = now
                if (stuckMs >= VodRecovery.STALL_RECONNECT_MS) {
                    doReconnectStall("stopped to load for ${stuckMs / 1000} s without filling up", true)
                    return@launch
                }
                windowMs = VodRecovery.STALL_CHECK_MS
            }
        }
    }

    // Starts again where it stopped, once the pause is over or the network is back, and FluxTV is on
    // screen: a try while it is not would open a connection to the provider for nobody.
    fun recoverLater(playable: Playable, reason: String) {
        // Where to start again; null for where the player stopped (after an error, it keeps its place).
        val resumeAt = recovery.resumeAt
        // Taken now, so that a network back while the film was failing counts.
        val returnsBefore = networkReturns.value
        recovery.retry?.cancel()
        recovery.retry = scope.launch {
            val offline = networkStatus.value != NetworkStatus.AVAILABLE
            // Without a network, the tries are not used up: it waits for it.
            val waitMs = if (offline) VodRecovery.OFFLINE_RETRY_MS else recovery.policy.nextDelayMs()
            reconnecting = if (offline) NO_NETWORK_MESSAGE else "The connection to the provider was lost. Reconnecting…"
            model.logPlaybackEvent(
                playable,
                if (offline) "lost ($reason); no network: trying again once it is back"
                else "lost ($reason); trying again in ${waitMs / 1000} s (try ${recovery.policy.attempt} of ${VodRecovery.MAX_ATTEMPTS})"
            )
            val networkBack = withTimeoutOrNull(waitMs) { networkReturns.first { it != returnsBefore } }
            if (networkBack != null) delay(VodRecovery.NETWORK_SETTLE_MS)
            lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            // Where it stopped, in the episode it stopped in.
            resumeAt?.let { (i, at) -> player.seekTo(i, at) }
            player.prepare()
            // What prepare() told before this job ended: it can have started to buffer at once, and
            // with no further change of state after it no listener says so (watchStall's look at the
            // stall would then never start).
            recheckStall()
        }
    }

    // The quick tries are used up, or the provider refuses the account for now: the error screen
    // stays, saying that the film keeps trying, and it is tried again every [roundMs] and at once
    // when the network is back, while FluxTV is on screen, until it plays, Try again or Back.
    fun healLater(playable: Playable, reason: String, roundMs: Long) {
        val resumeAt = recovery.resumeAt
        val returnsBefore = networkReturns.value
        if (!healing) model.logPlaybackEvent(playable, "lost ($reason); trying again by itself every ${roundMs / 1000} s")
        healing = true
        reconnecting = null
        recovery.retry?.cancel()
        recovery.retry = scope.launch {
            val networkBack = withTimeoutOrNull(roundMs) { networkReturns.first { it != returnsBefore } }
            if (networkBack != null) delay(VodRecovery.NETWORK_SETTLE_MS)
            lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            recovery.healRounds++
            // The first tries and then every tenth, so a long outage does not fill the history.
            if (recovery.healRounds <= 3 || recovery.healRounds % 10 == 0) {
                model.logPlaybackEvent(playable, "background try ${recovery.healRounds}${if (networkBack != null) " (network back)" else ""}")
            }
            resumeAt?.let { (i, at) -> player.seekTo(i, at) }
            player.prepare()
            // What prepare() told before this job ended, as recoverLater above: a stall that began
            // with it is watched for, with no further change of state needed.
            recheckStall()
        }
    }

    // Stopped where it is and started again from there: [usesATry] for a stall that would not fill
    // up, which counts as a try; not for the network coming back during one, a fresh start the stall
    // only waited for.
    fun reconnectStall(reason: String, usesATry: Boolean) {
        val i = player.currentMediaItemIndex
        val playable = request.queue.getOrNull(i) ?: return
        val at = player.currentPosition
        save()
        player.stop()
        player.seekTo(i, at)
        recovery.resumeAt = i to at
        when {
            !usesATry -> {
                model.logPlaybackEvent(playable, "$reason: reconnecting at once")
                player.prepare()
            }
            recovery.policy.canRetry(PlaybackProblem.CONNECTION) -> recoverLater(playable, reason)
            else -> {
                error = "The connection to the provider was lost. $AppName keeps trying by itself."
                healLater(playable, reason, VodRecovery.HEAL_ROUND_MS)
            }
        }
    }

    // Set here to [watchStall]: the recovery jobs ask for a fresh look at the stall after their
    // prepare(), and this is the first place it can be set after the look's whole path exists.
    recheckStall = { watchStall() }
    doReconnectStall = { reason, usesATry -> reconnectStall(reason, usesATry) }

    DisposableEffect(player) {
        // Films found to be HLS behind an address that does not say so, opened that way from then on.
        val triedAsHls = HashSet<String>()

        // The queue, each film opened as HLS or as a file ([triedAsHls]), at item [i], [atMs] into it.
        fun setQueue(i: Int, atMs: Long) =
            player.setMediaItems(request.queue.map { mediaItemOf(it, asHls = it.id in triedAsHls) }, i, atMs)

        // Paused a while: the connection to the provider is let go, the place and the picture kept.
        fun releaseWhilePaused() {
            val state = player.playbackState
            val paused = !player.playWhenReady && (state == Player.STATE_READY || state == Player.STATE_BUFFERING)
            if (!paused) {
                recovery.release?.cancel()
                recovery.release = null
                return
            }
            if (recovery.release?.isActive == true) return
            recovery.release = scope.launch {
                delay(RELEASE_WHEN_PAUSED_MS)
                if (player.playWhenReady) return@launch
                save()
                request.queue.getOrNull(player.currentMediaItemIndex)
                    ?.let { model.logPlaybackEvent(it, "paused for a while: connection to the provider closed until Play") }
                player.stop()
            }
        }

        // Item [i]'s length as the player knows it, or 0.
        fun durationOf(i: Int): Long {
            val timeline = player.currentTimeline
            if (i !in 0 until timeline.windowCount) return 0
            return timeline.getWindow(i, Timeline.Window()).durationMs.takeIf { it != C.TIME_UNSET } ?: 0
        }

        // Item [i] came to its end, at [reportedMs] as the player says: watched, or cut off and started
        // again from where it stopped. [last]: the end of the whole queue, which leaves the player when
        // it is a true end.
        fun ended(i: Int, reportedMs: Long, last: Boolean) {
            val playable = request.queue.getOrNull(i) ?: return
            val duration = durationOf(i)
            // Moving on to the next episode, Media3 gives the one before as played to its length,
            // wherever it stopped: where it was last seen playing says.
            val positionMs = VodRecovery.endPosition(reportedMs, recovery.reached[i], REACHED_EVERY_MS)
            if (!VodRecovery.endedEarly(positionMs, duration, recovery.earlyEnds[i])) {
                recovery.earlyEnds.remove(i)
                if (duration > 0) model.recordProgress(playable, duration, duration)
                if (last) model.closePlayer()
                return
            }
            recovery.earlyEnds[i] = positionMs
            // Not the next episode, nor any connection, while it waits to start again; back on the one
            // cut off, where it stopped (a seek while stopped loads nothing), for saving and the title.
            player.stop()
            player.seekTo(i, positionMs)
            model.recordProgress(playable, positionMs, duration)
            recovery.resumeAt = i to positionMs
            val reason = "the provider stopped sending it at ${clock(positionMs)} of ${clock(duration)}"
            if (recovery.policy.canRetry(PlaybackProblem.CONNECTION)) {
                recoverLater(playable, reason)
            } else {
                reconnecting = null
                error = "The provider stopped sending this before its end. $AppName keeps trying by itself."
                healLater(playable, reason, VodRecovery.HEAL_ROUND_MS)
            }
        }
        setQueue(request.startIndex, request.startPositionMs)
        player.prepare()
        player.playWhenReady = true
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                // The episode before came to its end, and the next one starts.
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    ended(oldPosition.mediaItemIndex, oldPosition.positionMs, last = false)
                }
                // Before the end a seek can lead to, which tells it by where the item has got to.
                if (VodRecovery.movesReached(reason)) {
                    recovery.reached[newPosition.mediaItemIndex] = newPosition.positionMs
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                screenPlayWhenReady = playWhenReady
                releaseWhilePaused()
                watchStall()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                screenPlayerState = playbackState
                releaseWhilePaused()
                watchStall()
                when (playbackState) {
                    Player.STATE_READY -> {
                        error = null
                        recovery.resumeAt = null
                        if (reconnecting != null || healing) {
                            val rounds = recovery.healRounds
                            reconnecting = null
                            healing = false
                            recovery.healRounds = 0
                            request.queue.getOrNull(player.currentMediaItemIndex)?.let {
                                model.logPlaybackEvent(
                                    it,
                                    when (rounds) {
                                        0 -> "playing again"
                                        1 -> "playing again after 1 background try"
                                        else -> "playing again after $rounds background tries"
                                    }
                                )
                            }
                        }
                        // Known or not (0): an episode that does not say its rate does not keep the
                        // TV in the mode matched for the one before.
                        model.reportFrameRate(player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f)
                    }
                    Player.STATE_ENDED -> ended(player.currentMediaItemIndex, player.currentPosition, last = true)
                    else -> Unit
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                val playable = request.queue.getOrNull(player.currentMediaItemIndex) ?: return
                if (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED && triedAsHls.add(playable.id)) {
                    // HLS behind a film address that does not say so (".mp4"), as some panels send it on.
                    // The queue is set again rather than the one item replaced: replaceMediaItem keeps the
                    // source it has for an unchanged address (Media3 1.5 compares the address, not the
                    // type), so the film was opened as a file once more and failed the same way.
                    model.logPlaybackEvent(playable, "not a film file: opening it as HLS")
                    setQueue(player.currentMediaItemIndex, player.currentPosition)
                    player.prepare()
                    return
                }
                save()
                if ((e.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                        e.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED) &&
                    triedAsHls.remove(playable.id)
                ) {
                    // Not an HLS playlist either, such as a provider's error page sent in place of the film:
                    // said below, and Try again opens it as a file again, as its address says.
                    setQueue(player.currentMediaItemIndex, player.currentPosition)
                }
                val reason = ErrorMapper.technicalText(e)
                val status = ErrorMapper.httpStatus(e)
                if (VodRecovery.recoversFrom(e.errorCode, status) && recovery.policy.canRetry(PlaybackProblem.CONNECTION)) {
                    recoverLater(playable, reason)
                    return
                }
                reconnecting = null
                if (VodRecovery.healsFrom(e.errorCode, status)) {
                    error = healingMessageFor(e, offline = networkStatus.value != NetworkStatus.AVAILABLE)
                    healLater(playable, reason, VodRecovery.healRoundMs(status))
                    return
                }
                healing = false
                model.logPlaybackProblem(playable, reason)
                error = messageFor(e)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Playing on for a while gives back every try.
                recovery.stable?.cancel()
                if (isPlaying) {
                    recovery.stable = scope.launch {
                        delay(VodRecovery.STABLE_MS)
                        recovery.policy.reset()
                    }
                }
            }
        }
        player.addListener(listener)
        // What prepare() told before the listener was there.
        screenPlayerState = player.playbackState
        screenPlayWhenReady = player.playWhenReady
        // prepare() can have started to buffer at once, before any listener could see the change of
        // state: ask the stall watch whether one is already under way (the buffered bytes may keep
        // coming without the film getting further, and no other event ever starts this).
        watchStall()
        onDispose {
            recovery.cancel()
            save()
            model.reportFrameRate(0f)
            player.removeListener(listener)
            player.release()
        }
    }

    // Android reporting no network for a moment is said in a corner, while the film plays on from what
    // it has loaded; a Wi-Fi that drops for a second as it reconnects is not worth a word.
    LaunchedEffect(networkStatus) {
        networkStatus.collectLatest { status ->
            if (status == NetworkStatus.AVAILABLE) {
                networkLost = false
            } else {
                delay(NETWORK_LOSS_GRACE_MS)
                networkLost = true
            }
        }
    }

    // The network back, or another one in place of it, during a stall that is said on screen: the film
    // starts again at once, on new connections, rather than wait for loads still hanging on the old
    // network to time out.
    LaunchedEffect(player) {
        var seen = networkReturns.value
        networkReturns.collect { returns ->
            if (returns == seen) return@collect
            seen = returns
            delay(VodRecovery.NETWORK_SETTLE_MS)
            if (stalled && error == null && recovery.retry?.isActive != true && player.playbackState == Player.STATE_BUFFERING) {
                reconnectStall("the network came back", usesATry = false)
            }
        }
    }

    // Where each item has got to, for telling an end from a cut-off one (see ended above).
    LaunchedEffect(player) {
        while (isActive) {
            val state = player.playbackState
            if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) {
                recovery.reached[player.currentMediaItemIndex] = player.currentPosition
            }
            delay(REACHED_EVERY_MS)
        }
    }

    // Saved every few seconds while it plays: a power cut loses little.
    LaunchedEffect(player) {
        while (isActive) {
            delay(SAVE_EVERY_MS)
            if (player.isPlaying) save()
        }
    }

    // FluxTV leaving the screen (Home, standby) stops it where it is, saved, which lets go of the
    // connection to the provider and of the decoder; coming back shows it again, paused there.
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    player.pause()
                    save()
                    player.stop()
                    recovery.stoppedOffScreen = true
                }
                Lifecycle.Event.ON_START -> if (recovery.stoppedOffScreen) {
                    recovery.stoppedOffScreen = false
                    // Not over an error, nor ahead of a try to start again, which prepares by itself.
                    if (error == null && recovery.retry?.isActive != true) player.prepare()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A phone turns sideways for the film, and back upright after it.
    DisposableEffect(Unit) {
        fullscreen(true)
        onDispose { fullscreen(false) }
    }

    LaunchedEffect(error) {
        if (error != null && !touch) {
            delay(60)
            runCatching { retryFocus.requestFocus() }
        }
    }

    val playable = request.queue.getOrNull(index)
    // What the middle of the picture says while the film waits, in live TV's way: why (its icon), the
    // moving dots and the words. Not over the error screen, which says it itself.
    val waitingMessage = when {
        error != null -> null
        reconnecting != null -> reconnecting
        stalled -> if (networkLost) NO_NETWORK_MESSAGE else "Waiting for the provider…"
        else -> null
    }
    val waitingProblem = if (networkLost || waitingMessage == NO_NETWORK_MESSAGE) PlaybackProblem.NO_NETWORK else PlaybackProblem.CONNECTION
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(AndroidColor.BLACK)
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    // The paused picture stays when the film lets go of its connection (see above).
                    setKeepContentOnPlayerReset(true)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    // The picture, its subtitles and its spinner only: the controls are FluxTV's own
                    // (FilmControls), which take the remote's keys and the touches.
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    isFocusable = false
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                // The notice's dots say it while one shows: not the player's spinner as well.
                view.setShowBuffering(if (waitingMessage != null) PlayerView.SHOW_BUFFERING_NEVER else PlayerView.SHOW_BUFFERING_ALWAYS)
                // A phone paused, at the end or on the error screen sleeps as it does anywhere else.
                view.keepScreenOn =
                    VodRecovery.keepsScreenOn(screenPlayerState, screenPlayWhenReady, reconnecting != null, error != null)
            },
            onRelease = { view -> view.player = null }
        )

        FilmControls(
            player = player,
            shown = controlsShown,
            onShownChange = { controlsShown = it },
            active = error == null,
            rootFocus = controlsFocus,
            hasQueue = request.queue.size > 1,
            onLiveTv = onLiveTv
        )

        if (playable != null && (controlsShown || error != null)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = if (touch) 24.dp else 48.dp, vertical = if (touch) 16.dp else 27.dp)
            ) {
                // By touch, the way out to live TV sits above the film's name, as the pages' chips do; with
                // a remote, the controls' Live TV button carries it instead.
                if (touch) {
                    TouchBackButton("Live TV", onClick = onLiveTv)
                    Spacer(Modifier.height(6.dp))
                }
                BasicText(
                    playable.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 20.sp else 28.sp, fontWeight = FontWeight.Bold)
                )
                playable.subtitle?.let {
                    BasicText(
                        it,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = FluxMuted, fontSize = if (touch) 15.sp else 20.sp)
                    )
                }
            }
        }

        UpNextCard(
            player = player,
            queue = request.queue,
            hidden = controlsShown || error != null || waitingMessage != null
        )

        waitingMessage?.let { message ->
            // In the middle, as live TV's; above the middle while the controls show, as they do for as
            // long as the film waits stopped, so their buttons are not under it.
            val place = if (controlsShown) BiasAlignment(0f, -0.45f) else Alignment.Center
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = place) {
                StreamNoticeCard(StreamNotice.Retrying(message, waitingProblem), compact = touch)
            }
        }

        // No network, while the film plays on from what it has loaded: said in a corner, as live TV does.
        if (networkLost && error == null && waitingMessage == null) {
            Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.TopEnd) {
                ConnectionBadge(ConnectionNotice.NO_NETWORK, compact = touch)
            }
        }

        error?.let { message ->
            Column(
                Modifier.fillMaxSize().background(Color(0xD9000000)).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Being tried again in the background: the moving dots say it is a wait.
                if (healing) {
                    WaitingDots(if (touch) 9.dp else 14.dp)
                    Spacer(Modifier.height(if (touch) 16.dp else 24.dp))
                }
                BasicText(
                    message,
                    modifier = Modifier.widthIn(max = 640.dp),
                    style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 18.sp else 24.sp, textAlign = TextAlign.Center)
                )
                Row(Modifier.padding(top = 24.dp)) {
                    ButtonRow {
                        FluxButton("Try again", focusRequester = retryFocus) {
                            error = null
                            healing = false
                            recovery.healRounds = 0
                            recovery.cancel()
                            recovery.policy.reset()
                            recovery.resumeAt?.let { (i, at) -> player.seekTo(i, at) }
                            player.prepare()
                            player.play()
                        }
                        FluxButton("Back") { model.closePlayer() }
                    }
                }
            }
        }
    }
}

/** "1:02:03", or "4:05" under an hour. */
internal fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
    else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

private fun mediaItemOf(playable: Playable, asHls: Boolean): MediaItem = MediaItem.Builder()
    .setUri(playable.url)
    .setMediaId(playable.id)
    .apply { if (asHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
    .build()

/** Said while the film waits for the network to come back. */
private const val NO_NETWORK_MESSAGE = "No network connection. The film goes on once it is back."

/** How long Android has to report no network before the screen says so, as for live TV. */
private const val NETWORK_LOSS_GRACE_MS = 3_000L

/**
 * What the error screen says while the film keeps trying in the background ([VodRecovery.healsFrom]):
 * what went wrong, and that nothing needs doing. [offline]: Android reports no network.
 */
private fun healingMessageFor(e: PlaybackException, offline: Boolean): String {
    val status = ErrorMapper.httpStatus(e)
    val trying = "$AppName keeps trying by itself."
    return when {
        offline && status == null -> NO_NETWORK_MESSAGE
        status != null && status in VodLoadErrorPolicy.BUSY_STATUSES ->
            "The provider is not letting this play right now. Another screen may be using this subscription. $trying"
        status != null -> "The provider's server could not send it (error $status). $trying"
        else -> "The connection to the provider was lost. $trying"
    }
}

/** What went wrong, for whoever watches: the provider's answer, the connection, or the device. */
private fun messageFor(e: PlaybackException): String {
    val status = ErrorMapper.httpStatus(e)
    return when {
        status != null && status in ErrorMapper.GONE_STATUSES ->
            "The provider does not have this right now."
        // A screen limit only when the provider's answer names it: a refusal alone does not say why.
        status != null && status in ErrorMapper.REFUSED_STATUSES && ErrorMapper.limitReported(e) ->
            "The provider says the subscription's screen limit is reached. Try again once another screen has stopped."
        status != null && status in ErrorMapper.REFUSED_STATUSES ->
            "The provider refused to play it, without saying why: the subscription, this title or this network may be " +
                "the cause. Try again in a moment."
        status != null ->
            "The provider's server could not send it (error $status). Try again in a moment."
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            e.errorCode == PlaybackException.ERROR_CODE_TIMEOUT ->
            "The connection to the provider was lost. Check the connection, then try again."
        e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
            e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "This device cannot play this format."
        else -> "This could not be played. Try again in a moment."
    }
}

/** The film player's own tries to start again ([VodRecovery]), for as long as one film or queue plays. */
private class RecoveryJobs {
    val policy = VodRecovery.newPolicy()

    /** The pause before the next try, quick or in the background. */
    var retry: Job? = null

    /** Background tries since the error screen showed, for the history. */
    var healRounds = 0

    /** The look at a stall under way. */
    var stall: Job? = null

    /** The wait after which playing on gives back every try. */
    var stable: Job? = null

    /** Where to start again (item, position) after one was cut off; null after an error. */
    var resumeAt: Pair<Int, Long>? = null

    /** Where each item (by its place in the queue) was last cut off. */
    val earlyEnds = HashMap<Int, Long>()

    /** Where each item was last seen playing. */
    val reached = HashMap<Int, Long>()

    /** The wait after which a paused film lets go of its connection. */
    var release: Job? = null

    /** Stopped as FluxTV left the screen: shown again, paused, when it comes back. */
    var stoppedOffScreen = false

    fun cancel() {
        retry?.cancel()
        stable?.cancel()
        release?.cancel()
        stall?.cancel()
    }
}
