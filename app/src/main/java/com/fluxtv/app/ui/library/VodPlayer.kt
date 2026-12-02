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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import com.fluxtv.app.playback.ErrorMapper
import com.fluxtv.app.playback.VodPlayerFactory
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import okhttp3.OkHttpClient

/** How often the place reached is saved while a film plays, besides on pause, on leaving and at the end. */
private const val SAVE_EVERY_MS = 10_000L

/**
 * Plays a film, or episodes one after the other, with Media3's own controls: play and pause, the
 * time bar, 10 s back and 30 s forward, the previous and next episode, and the choice of sound and
 * subtitles. They answer the remote (any arrow or OK shows them; ◀ ▶ on the time bar seek) and touch
 * alike. Back leaves, back to the film's or series' page.
 *
 * The place reached is saved every few seconds, on pause and on leaving, for Resume and Continue
 * watching; an episode played to its end counts as watched, and the next one starts. FluxTV leaving
 * the screen pauses it. On a phone, the screen turns sideways while it plays.
 *
 * A panel may send a film's .mp4 address on to an HLS stream; a film that does not read as a file is
 * opened once more as HLS before it fails.
 */
@Composable
fun VodPlayer(
    request: PlayRequest,
    model: LibraryModel,
    httpClient: () -> OkHttpClient,
    userAgent: String,
    maxVideoHeight: Int,
    onFullscreen: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val touch = LocalTouchUi.current
    val player = remember(request.token) {
        VodPlayerFactory.create(context, httpClient, userAgent, maxVideoHeight, pauseOnNoisyAudio = touch)
    }
    var index by remember(request.token) { mutableIntStateOf(request.startIndex) }
    var error by remember(request.token) { mutableStateOf<String?>(null) }
    var controlsShown by remember { mutableStateOf(true) }
    val retryFocus = remember { FocusRequester() }
    val fullscreen by rememberUpdatedState(onFullscreen)

    // The place reached in what plays now, with its length once known.
    fun save(position: Long = player.currentPosition, duration: Long = player.duration) {
        val playable = request.queue.getOrNull(player.currentMediaItemIndex) ?: return
        model.recordProgress(playable, position, if (duration == C.TIME_UNSET) 0 else duration)
    }

    DisposableEffect(player) {
        val triedAsHls = HashSet<String>()
        var lastDuration = 0L
        player.setMediaItems(request.queue.map { mediaItemOf(it, asHls = false) }, request.startIndex, request.startPositionMs)
        player.prepare()
        player.playWhenReady = true
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val previous = request.queue.getOrNull(index)
                // The episode before played to its end: watched.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && previous != null && lastDuration > 0) {
                    model.recordProgress(previous, lastDuration, lastDuration)
                }
                index = player.currentMediaItemIndex
                lastDuration = 0
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        error = null
                        player.duration.takeIf { it != C.TIME_UNSET }?.let { lastDuration = it }
                        player.videoFormat?.frameRate?.takeIf { it > 0f }?.let(model::reportFrameRate)
                    }
                    Player.STATE_ENDED -> {
                        if (lastDuration > 0) save(lastDuration, lastDuration)
                        model.closePlayer()
                    }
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
                model.logPlaybackProblem(playable, ErrorMapper.technicalText(e))
                error = messageFor(e)
            }
        }
        player.addListener(listener)
        onDispose {
            save()
            model.reportFrameRate(0f)
            player.removeListener(listener)
            player.release()
        }
    }

    // Saved every few seconds while it plays: a power cut loses little.
    LaunchedEffect(player) {
        while (isActive) {
            delay(SAVE_EVERY_MS)
            if (player.isPlaying) save()
        }
    }

    // FluxTV leaving the screen (Home, standby) pauses it, saved.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.pause()
                save()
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
