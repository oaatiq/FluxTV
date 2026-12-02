package com.fluxtv.app.ui.library

import android.graphics.Color as AndroidColor
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import com.fluxtv.app.playback.ErrorMapper
import com.fluxtv.app.playback.NetworkStatus
import com.fluxtv.app.playback.PlaybackProblem
import com.fluxtv.app.playback.VodPlayerFactory
import com.fluxtv.app.playback.VodRecovery
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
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
 * Plays a film, or episodes one after the other, with Media3's own controls: play and pause, the
 * time bar, 10 s back and 30 s forward, the previous and next episode, and the choice of sound and
 * subtitles. They answer the remote (any arrow or OK shows them; ◀ ▶ on the time bar seek) and touch
 * alike. Back leaves, back to the film's or series' page.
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
 * FluxTV is on screen. "Reconnecting…" shows meanwhile; the error screen only once the tries are up.
 */
@Composable
fun VodPlayer(
    request: PlayRequest,
    model: LibraryModel,
    httpClient: () -> OkHttpClient,
    userAgent: String,
    maxVideoHeight: Int,
    networkStatus: StateFlow<NetworkStatus>,
    onFullscreen: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val touch = LocalTouchUi.current
    val player = remember(request.token) {
        VodPlayerFactory.create(context, httpClient, userAgent, maxVideoHeight, pauseOnNoisyAudio = touch)
    }
    var index by remember(request.token) { mutableIntStateOf(request.startIndex) }
    var error by remember(request.token) { mutableStateOf<String?>(null) }
    // Said while the player waits to start again by itself; null otherwise.
    var reconnecting by remember(request.token) { mutableStateOf<String?>(null) }
    val recovery = remember(request.token) { RecoveryJobs() }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var controlsShown by remember { mutableStateOf(true) }
    val retryFocus = remember { FocusRequester() }
    val fullscreen by rememberUpdatedState(onFullscreen)

    // The place reached in what plays now, with its length once known.
    fun save(position: Long = player.currentPosition, duration: Long = player.duration) {
        val playable = request.queue.getOrNull(player.currentMediaItemIndex) ?: return
        model.recordProgress(playable, position, if (duration == C.TIME_UNSET) 0 else duration)
    }

    // Starts again where it stopped, once the pause is over or the network is back, and FluxTV is on
    // screen: a try while it is not would open a connection to the provider for nobody.
    fun recoverLater(playable: Playable, reason: String) {
        // Where to start again; null for where the player stopped (after an error, it keeps its place).
        val resumeAt = recovery.resumeAt
        recovery.retry?.cancel()
        recovery.retry = scope.launch {
            val offline = networkStatus.value != NetworkStatus.AVAILABLE
            // Without a network, the tries are not used up: it waits for it.
            val waitMs = if (offline) VodRecovery.OFFLINE_RETRY_MS else recovery.policy.nextDelayMs()
            reconnecting = if (offline) "No network connection. The film goes on once it is back."
            else "The connection to the provider was lost. Reconnecting…"
            model.logPlaybackEvent(
                playable,
                if (offline) "lost ($reason); no network: trying again once it is back"
                else "lost ($reason); trying again in ${waitMs / 1000} s (try ${recovery.policy.attempt} of ${VodRecovery.MAX_ATTEMPTS})"
            )
            val networkBack = withTimeoutOrNull(waitMs) {
                if (!offline) networkStatus.first { it != NetworkStatus.AVAILABLE }
                networkStatus.first { it == NetworkStatus.AVAILABLE }
            }
            if (networkBack != null) delay(VodRecovery.NETWORK_SETTLE_MS)
            lifecycleOwner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            // Where it stopped, in the episode it stopped in.
            resumeAt?.let { (i, at) -> player.seekTo(i, at) }
            player.prepare()
        }
    }

    DisposableEffect(player) {
        val triedAsHls = HashSet<String>()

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
            val positionMs = recovery.reached[i]?.let { minOf(reportedMs, it + REACHED_EVERY_MS * 2) } ?: reportedMs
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
                model.logPlaybackProblem(playable, reason)
                error = "The provider stopped sending this before its end. Try again in a moment."
            }
        }
        player.setMediaItems(request.queue.map { mediaItemOf(it, asHls = false) }, request.startIndex, request.startPositionMs)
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
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = releaseWhilePaused()

            override fun onPlaybackStateChanged(playbackState: Int) {
                releaseWhilePaused()
                when (playbackState) {
                    Player.STATE_READY -> {
                        error = null
                        recovery.resumeAt = null
                        if (reconnecting != null) {
                            reconnecting = null
                            request.queue.getOrNull(player.currentMediaItemIndex)
                                ?.let { model.logPlaybackEvent(it, "playing again") }
                        }
                        player.videoFormat?.frameRate?.takeIf { it > 0f }?.let(model::reportFrameRate)
                    }
                    Player.STATE_ENDED -> ended(player.currentMediaItemIndex, player.currentPosition, last = true)
                    else -> Unit
                }
            }

            override fun onPlayerError(e: PlaybackException) {
                val playable = request.queue.getOrNull(player.currentMediaItemIndex) ?: return
                if (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED && triedAsHls.add(playable.id)) {
                    val at = player.currentPosition
                    val i = player.currentMediaItemIndex
                    player.replaceMediaItem(i, mediaItemOf(playable, asHls = true))
                    player.seekTo(i, at)
                    player.prepare()
                    return
                }
                save()
                val reason = ErrorMapper.technicalText(e)
                if (VodRecovery.recoversFrom(e.errorCode, ErrorMapper.httpStatus(e)) &&
                    recovery.policy.canRetry(PlaybackProblem.CONNECTION)
                ) {
                    recoverLater(playable, reason)
                    return
                }
                reconnecting = null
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
        onDispose {
            recovery.cancel()
            save()
            model.reportFrameRate(0f)
            player.removeListener(listener)
            player.release()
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
                    useController = true
                    controllerAutoShow = true
                    controllerShowTimeoutMs = 4_000
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    setShowNextButton(request.queue.size > 1)
                    setShowPreviousButton(request.queue.size > 1)
                    setShowSubtitleButton(true)
                    keepScreenOn = true
                    // ◀ ▶ on the time bar: 10 s at a time, as the buttons go back.
                    findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)
                        ?.setKeyTimeIncrement(VodPlayerFactory.SEEK_BACK_MS)
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility -> controlsShown = visibility == View.VISIBLE }
                    )
                    // The remote's keys go to the player: an arrow or OK shows the controls.
                    isFocusable = true
                    isFocusableInTouchMode = !touch
                    this.player = player
                    post { requestFocus() }
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                if (error == null && !view.hasFocus()) view.post { view.requestFocus() }
            },
            onRelease = { view -> view.player = null }
        )

        if (playable != null && (controlsShown || error != null)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = if (touch) 24.dp else 48.dp, vertical = if (touch) 16.dp else 27.dp)
            ) {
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

        reconnecting?.takeIf { error == null }?.let { message ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(
                    message,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .background(Color(0xB3000000))
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 16.sp else 22.sp, textAlign = TextAlign.Center)
                )
            }
        }

        error?.let { message ->
            Column(
                Modifier.fillMaxSize().background(Color(0xD9000000)).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                BasicText(
                    message,
                    modifier = Modifier.widthIn(max = 640.dp),
                    style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 18.sp else 24.sp, textAlign = TextAlign.Center)
                )
                Row(Modifier.padding(top = 24.dp)) {
                    ButtonRow {
                        FluxButton("Try again", focusRequester = retryFocus) {
                            error = null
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
private fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
    else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

private fun mediaItemOf(playable: Playable, asHls: Boolean): MediaItem = MediaItem.Builder()
    .setUri(playable.url)
    .setMediaId(playable.id)
    .apply { if (asHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
    .build()

/** What went wrong, for whoever watches: the provider's answer, the connection, or the device. */
private fun messageFor(e: PlaybackException): String {
    val status = ErrorMapper.httpStatus(e)
    return when {
        status != null && status in ErrorMapper.GONE_STATUSES ->
            "The provider does not have this right now."
        status != null && status in ErrorMapper.REFUSED_STATUSES ->
            "The provider refused to play it. Another screen may be using this subscription: try again once it has stopped."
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

    /** The pause before the next try. */
    var retry: Job? = null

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
    }
}
