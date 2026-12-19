package com.fluxtv.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import com.fluxtv.app.R
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxPanel
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** How long the controls stay after the last key or touch while the film plays. */
private const val HIDE_AFTER_MS = 5_000L

/**
 * How long ◀ ▶ on the time bar wait for another press before the film goes to the place shown: each
 * press moves the place by 10 s, and only the last one asks the provider for the film from there.
 */
private const val SCRUB_SETTLE_MS = 700L

/** The keys that only bring the controls up while they are not in use. */
private val NAVIGATION_KEYS = setOf(
    Key.DirectionUp,
    Key.DirectionDown,
    Key.DirectionLeft,
    Key.DirectionRight,
    Key.DirectionCenter,
    Key.Enter,
    Key.NumPadEnter
)

/**
 * The film player's controls, drawn in MotionTV's own look rather than Media3's, which were made for a
 * phone in the hand: small signs and small times, out of keeping with every other screen on the TV.
 * Large round buttons, each named under it: the previous episode, 10 s back, Play or Pause (the
 * largest), 30 s forward, the next episode, and the choice of sound and subtitles when the film has
 * one. Over them, the time reached, a time bar and the film's length, in large figures.
 *
 * With a remote: any arrow or OK brings them up, with the focus on Play / Pause, and does nothing
 * else; ◀ ▶ move from button to button, ▲ goes to the time bar, where ◀ ▶ move the place by 10 s (the
 * film goes there once the presses stop, so a long move asks the provider once), and ▼ comes back. The
 * remote's play, pause, rewind, fast-forward, previous and next keys work whether they show or not,
 * and so does Back, which leaves the film (or closes the sound and subtitles) at the first press.
 * By touch: a tap on the picture brings them up or takes them away; the time bar is tapped or
 * dragged.
 *
 * They go after [HIDE_AFTER_MS] without a key or a touch while the film plays, and stay while it is
 * paused, stopped or at its end, as Media3's did. Play is Media3's own play action, so a film that let
 * go of its connection during a long pause (see [VodPlayer]) is opened again from the same place.
 *
 * [shown] is kept by [VodPlayer], which places its notices by it. [active]: false while the error
 * screen is over the film, whose buttons have the focus then. [rootFocus]: the focus while the controls
 * are away, so that the remote's keys still come here. [hasQueue]: episodes, one after another, which
 * have the previous and next buttons. [onLiveTv]: back to live TV, the row's last button; by touch it
 * is the chip above the film's name instead, which [VodPlayer] shows itself.
 */
@Composable
internal fun FilmControls(
    player: Player,
    shown: Boolean,
    onShownChange: (Boolean) -> Unit,
    active: Boolean,
    rootFocus: FocusRequester,
    hasQueue: Boolean,
    /** Goes back to live TV at once, as the library's own back handlers do. */
    onLiveTv: () -> Unit,
    modifier: Modifier = Modifier
) {
    val touch = LocalTouchUi.current
    val scope = rememberCoroutineScope()
    val setShown by rememberUpdatedState(onShownChange)

    // What the controls show of the player, read again at each of its events.
    var showPlay by remember(player) { mutableStateOf(Util.shouldShowPlayButton(player)) }
    var hasPrevious by remember(player) { mutableStateOf(player.hasPreviousMediaItem()) }
    var hasNext by remember(player) { mutableStateOf(player.hasNextMediaItem()) }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                showPlay = Util.shouldShowPlayButton(p)
                hasPrevious = p.hasPreviousMediaItem()
                hasNext = p.hasNextMediaItem()
                tracks = p.currentTracks
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val choices = remember(tracks) { trackChoices(tracks) }

    // Where the film is, read twice a second while the controls show. Read only by the time line
    // ([FilmTimeLine]), so that each read composes the times and the bar again, not the buttons.
    val progress = remember(player) { FilmProgress(player) }
    LaunchedEffect(player, shown) {
        if (!shown) return@LaunchedEffect
        while (true) {
            progress.read(player)
            delay(500)
        }
    }

    // The place ◀ ▶ or a finger on the time bar move to, shown before the film goes there.
    var scrubTo by remember(player) { mutableStateOf<Long?>(null) }
    var scrubJob by remember { mutableStateOf<Job?>(null) }
    val seekTo = { target: Long ->
        scrubJob?.cancel()
        player.seekTo(target)
        progress.position.longValue = target
        scrubTo = null
    }
    val scrubBy = { forward: Boolean ->
        val length = progress.length
        if (length > 0) {
            val step = if (forward) VOD_STEP_MS else -VOD_STEP_MS
            val target = ((scrubTo ?: player.currentPosition) + step).coerceIn(0L, length)
            scrubTo = target
            scrubJob?.cancel()
            scrubJob = scope.launch {
                delay(SCRUB_SETTLE_MS)
                seekTo(target)
            }
        }
    }

    // Each key or touch keeps the controls a while longer.
    var touches by remember { mutableIntStateOf(0) }
    var panelOpen by remember { mutableStateOf(false) }
    val scrubbing = scrubTo != null
    LaunchedEffect(shown, touches, showPlay, panelOpen, scrubbing) {
        if (shown && !showPlay && !panelOpen && !scrubbing) {
            delay(HIDE_AFTER_MS)
            setShown(false)
        }
    }
    // Paused, stopped or at the end: they come, and stay.
    LaunchedEffect(showPlay) { if (showPlay) setShown(true) }

    // With a remote, the focus is on Play / Pause while they show (or back on the button that opened
    // the sound and subtitles), and on [rootFocus] while they are away.
    val playFocus = remember { FocusRequester() }
    val tracksFocus = remember { FocusRequester() }
    var controlsHaveFocus by remember { mutableStateOf(false) }
    var backToTracks by remember { mutableStateOf(false) }
    LaunchedEffect(shown, active, panelOpen) {
        if (touch || !active || panelOpen) return@LaunchedEffect
        delay(60)
        if (!shown) {
            runCatching { rootFocus.requestFocus() }
        } else if (backToTracks) {
            backToTracks = false
            runCatching { tracksFocus.requestFocus() }
        } else if (!controlsHaveFocus) {
            runCatching { playFocus.requestFocus() }
        }
    }

    // Back goes straight to the back handlers, on its way up as Android's own Back does: the sound and
    // subtitles' while they are open, or the one that leaves the film. Left to Compose, Back on a
    // button first moves the focus out of it, to this Box (FocusDirection.Exit), so that it took two
    // presses to leave the film while the controls showed, the first only taking the focus off them.
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher

    // A key this took on its way down: its way up is taken too, or the button that has the focus by
    // then would take it for a press of its own.
    var swallowUp by remember { mutableStateOf<Key?>(null) }
    val onKey = onKey@{ event: KeyEvent ->
        if (event.type == KeyEventType.KeyUp) {
            if (event.key == swallowUp) {
                swallowUp = null
                if (event.key == Key.Back || event.key == Key.Escape) backDispatcher?.onBackPressed()
                return@onKey true
            }
            return@onKey false
        }
        if (event.type != KeyEventType.KeyDown) return@onKey false
        val key = event.key
        val media = when (key) {
            Key.MediaPlayPause -> Util.handlePlayPauseButtonAction(player).let { true }
            Key.MediaPlay -> Util.handlePlayButtonAction(player).let { true }
            Key.MediaPause -> Util.handlePauseButtonAction(player).let { true }
            Key.MediaFastForward -> player.seekForward().let { true }
            Key.MediaRewind -> player.seekBack().let { true }
            Key.MediaNext -> { if (player.hasNextMediaItem()) player.seekToNextMediaItem(); true }
            Key.MediaPrevious -> { if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem(); true }
            else -> false
        }
        if (media) {
            touches++
            setShown(true)
            swallowUp = key
            return@onKey true
        }
        // Back leaves the film, or closes the sound and subtitles (their own handlers), once it is let go.
        if (key == Key.Back || key == Key.Escape) {
            if (backDispatcher == null) return@onKey false
            swallowUp = key
            return@onKey true
        }
        touches++
        if (panelOpen || key !in NAVIGATION_KEYS) return@onKey false
        if (shown && controlsHaveFocus) return@onKey false
        // Away, or up without the focus on them: this press brings them, and does nothing else.
        if (!shown) setShown(true) else runCatching { playFocus.requestFocus() }
        swallowUp = key
        true
    }

    Box(
        modifier
            .fillMaxSize()
            .onPreviewKeyEvent(onKey)
            .then(if (touch) Modifier else Modifier.focusRequester(rootFocus).focusable())
    ) {
        // The picture: a tap brings the controls, or takes them away.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(shown) {
                    detectTapGestures {
                        touches++
                        setShown(!shown)
                    }
                }
        )

        if (shown) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                    .padding(
                        start = if (touch) 16.dp else 48.dp,
                        end = if (touch) 16.dp else 48.dp,
                        top = if (touch) 28.dp else 56.dp,
                        bottom = if (touch) 12.dp else 27.dp
                    )
                    .onFocusChanged { controlsHaveFocus = it.hasFocus },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FilmTimeLine(
                    progress = progress,
                    scrubTo = scrubTo,
                    onStep = { forward -> touches++; scrubBy(forward) },
                    onScrubTo = { at -> touches++; scrubJob?.cancel(); scrubTo = at },
                    onScrubEnd = { scrubTo?.let(seekTo) },
                    onSeekTo = { at -> touches++; seekTo(at) }
                )
                Spacer(Modifier.height(if (touch) 8.dp else 16.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (touch) 6.dp else 20.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    if (hasQueue) {
                        ControlButton(painterResource(R.drawable.ic_pip_previous), "Previous", enabled = hasPrevious) {
                            touches++
                            player.seekToPreviousMediaItem()
                        }
                    }
                    ControlButton(painterResource(R.drawable.ic_replay), "Back 10 s") {
                        touches++
                        player.seekBack()
                    }
                    ControlButton(
                        painterResource(if (showPlay) R.drawable.ic_pip_play else R.drawable.ic_pause),
                        if (showPlay) "Play" else "Pause",
                        big = true,
                        focusRequester = playFocus
                    ) {
                        touches++
                        Util.handlePlayPauseButtonAction(player)
                    }
                    ControlButton(painterResource(R.drawable.ic_forward), "Forward 30 s") {
                        touches++
                        player.seekForward()
                    }
                    if (hasQueue) {
                        ControlButton(painterResource(R.drawable.ic_pip_next), "Next", enabled = hasNext) {
                            touches++
                            player.seekToNextMediaItem()
                        }
                    }
                    if (choices.any) {
                        ControlButton(painterResource(R.drawable.ic_subtitles), choices.title, focusRequester = tracksFocus) {
                            touches++
                            panelOpen = true
                        }
                    }
                    // By touch the chip above the film's name carries it, so the row stays as it was.
                    if (!touch) {
                        ControlButton(painterResource(R.drawable.ic_live_tv), "Live TV") {
                            touches++
                            onLiveTv()
                        }
                    }
                }
            }
        }

        if (panelOpen) {
            TrackPanel(
                choices = choices,
                onChoose = { choice ->
                    choice.choose(player)
                    backToTracks = true
                    panelOpen = false
                },
                onClose = {
                    backToTracks = true
                    panelOpen = false
                }
            )
        }
    }

    // Before Back that leaves the film (LibraryScreen's), registered after it so it comes first.
    BackHandler(enabled = panelOpen) {
        backToTracks = true
        panelOpen = false
    }
}

/** Where the film is, how much is loaded and how long it is, as last read from the player. */
@Stable
private class FilmProgress(player: Player) {
    val position = mutableLongStateOf(player.currentPosition)
    val buffered = mutableLongStateOf(player.bufferedPosition)
    val duration = mutableLongStateOf(player.duration)

    /** The film's length, or 0 while it is not known. */
    val length: Long get() = duration.longValue.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L

    fun read(player: Player) {
        position.longValue = player.currentPosition
        buffered.longValue = player.bufferedPosition
        duration.longValue = player.duration
    }
}

/**
 * The time reached ([scrubTo] while ◀ ▶ or a finger move the place), the time bar and the film's
 * length: the one part of the controls that changes as the film plays.
 */
@Composable
private fun FilmTimeLine(
    progress: FilmProgress,
    scrubTo: Long?,
    onStep: (forward: Boolean) -> Unit,
    onScrubTo: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onSeekTo: (Long) -> Unit
) {
    val touch = LocalTouchUi.current
    val length = progress.length
    val shownAt = scrubTo ?: progress.position.longValue
    Row(verticalAlignment = Alignment.CenterVertically) {
        TimeText(clock(shownAt), highlighted = scrubTo != null)
        TimeBar(
            position = shownAt,
            buffered = progress.buffered.longValue,
            duration = length,
            onStep = onStep,
            onScrubTo = onScrubTo,
            onScrubEnd = onScrubEnd,
            onSeekTo = onSeekTo,
            modifier = Modifier.weight(1f).padding(horizontal = if (touch) 12.dp else 20.dp)
        )
        TimeText(if (length > 0) clock(length) else "", highlighted = false)
    }
}

/** 10 s, as the time bar moves with ◀ ▶ and the back button goes. */
private const val VOD_STEP_MS = 10_000L

/** A time at either end of the time bar, the one being moved to in the accent colour. */
@Composable
private fun TimeText(text: String, highlighted: Boolean) {
    val touch = LocalTouchUi.current
    BasicText(
        text,
        modifier = Modifier.widthIn(min = if (touch) 56.dp else 104.dp),
        maxLines = 1,
        style = TextStyle(
            color = if (highlighted) FluxAccent else FluxOnSurface,
            fontSize = if (touch) 15.sp else 24.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    )
}

/**
 * How far the film has got, and how much of what follows is loaded, along a bar: in focus (a remote),
 * thicker, with a white knob where the film is, and ◀ ▶ move that place by 10 s ([onStep]). By touch,
 * a tap goes to the place tapped ([onSeekTo]); a drag moves the place ([onScrubTo]) and the film goes
 * there when the finger is lifted ([onScrubEnd]). [duration] 0: not known, and the bar only shows.
 */
@Composable
private fun TimeBar(
    position: Long,
    buffered: Long,
    duration: Long,
    onStep: (forward: Boolean) -> Unit,
    onScrubTo: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier
) {
    val touch = LocalTouchUi.current
    var focused by remember { mutableStateOf(false) }
    val known = duration > 0
    val played = if (known) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val loaded = if (known) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val gestures = if (touch && known) {
        Modifier
            .pointerInput(duration) {
                detectTapGestures { offset -> onSeekTo((offset.x / size.width * duration).toLong().coerceIn(0L, duration)) }
            }
            .pointerInput(duration) {
                detectHorizontalDragGestures(onDragEnd = onScrubEnd, onDragCancel = onScrubEnd) { change, _ ->
                    change.consume()
                    onScrubTo(((change.position.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                }
            }
    } else {
        Modifier
    }
    Box(
        modifier
            .height(if (touch) 40.dp else 36.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { onStep(false); true }
                    Key.DirectionRight -> { onStep(true); true }
                    else -> false
                }
            }
            .focusProperties { canFocus = known && !touch }
            .focusable()
            .then(gestures)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val thickness = (if (focused) 10.dp else 6.dp).toPx()
            val y = size.height / 2
            val start = Offset(0f, y)
            drawLine(Color(0x40FFFFFF), start, Offset(size.width, y), strokeWidth = thickness, cap = StrokeCap.Round)
            if (known) {
                drawLine(Color(0x66FFFFFF), start, Offset(size.width * loaded, y), strokeWidth = thickness, cap = StrokeCap.Round)
                drawLine(FluxAccent, start, Offset(size.width * played, y), strokeWidth = thickness, cap = StrokeCap.Round)
                val knob = when {
                    focused -> 12.dp.toPx()
                    touch -> 8.dp.toPx()
                    else -> 0f
                }
                if (knob > 0f) drawCircle(FluxFocus, knob, Offset(size.width * played, y))
            }
        }
    }
}

/**
 * A round button of the controls, named under it so that it says what it does. Filled in the accent
 * colour, with the white border, when the remote is on it (REQ-SEN-015). [big]: Play / Pause. Not
 * [enabled] (the previous episode of the first one): faint, and passed over by the remote.
 */
@Composable
private fun ControlButton(
    icon: Painter,
    label: String,
    big: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val touch = LocalTouchUi.current
    var focused by remember { mutableStateOf(false) }
    val size = when {
        touch && big -> 60.dp
        touch -> 48.dp
        big -> 84.dp
        else -> 66.dp
    }
    // Every button as wide as the others, whatever its name: a long one goes onto two lines.
    Column(
        Modifier.width(if (touch) 80.dp else 112.dp).alpha(if (enabled) 1f else 0.35f),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(size)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .focusProperties { canFocus = enabled }
                .onFocusChanged { focused = it.isFocused }
                .clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .background(if (focused) FluxAccent else Color(0xB31E2A3A))
                .border(3.dp, if (focused) FluxFocus else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                icon,
                contentDescription = label,
                modifier = Modifier.size(size * 0.5f),
                colorFilter = ColorFilter.tint(if (focused) FluxOnAccent else FluxOnSurface)
            )
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (focused) FluxOnSurface else FluxMuted,
                fontSize = if (touch) 13.sp else 18.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center
            )
        )
    }
}

/** One sound or subtitles to choose, and how to choose it. */
private class TrackChoice(val key: String, val label: String, val selected: Boolean, val choose: (Player) -> Unit)

/**
 * The film's sounds and its subtitles (with Off first), as the controls offer them: each only when
 * there is a choice to make (two sounds or more, any subtitles).
 */
private class TrackChoices(val sound: List<TrackChoice>, val subtitles: List<TrackChoice>) {
    val showSound get() = sound.size > 1
    val showSubtitles get() = subtitles.size > 1
    val any get() = showSound || showSubtitles

    /** What the button that opens them says. */
    val title: String
        get() = when {
            showSound && showSubtitles -> "Sound & subtitles"
            showSound -> "Sound"
            else -> "Subtitles"
        }
}

private fun trackChoices(tracks: Tracks): TrackChoices {
    val sound = ArrayList<TrackChoice>()
    val text = ArrayList<TrackChoice>()
    var textSelected = false
    tracks.groups.forEachIndexed { g, group ->
        val type = group.type
        if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) return@forEachIndexed
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val selected = group.isTrackSelected(i)
            val override = TrackSelectionOverride(group.mediaTrackGroup, i)
            if (type == C.TRACK_TYPE_AUDIO) {
                sound += TrackChoice("a$g.$i", trackLabel(group.getTrackFormat(i), sound.size + 1), selected) { p ->
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                        .setOverrideForType(override)
                        .build()
                }
            } else {
                if (selected) textSelected = true
                text += TrackChoice("t$g.$i", trackLabel(group.getTrackFormat(i), text.size + 1), selected) { p ->
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(override)
                        .build()
                }
            }
        }
    }
    val subtitles = if (text.isEmpty()) {
        emptyList()
    } else {
        val off = TrackChoice("t-off", "Off", !textSelected) { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
        listOf(off) + text
    }
    return TrackChoices(sound, subtitles)
}

/**
 * A sound or subtitles by its language, in the device's own language ("French"), then the name the
 * film gives it when it has another; "Track 2" when it says neither.
 */
private fun trackLabel(format: Format, number: Int): String {
    val code = format.language?.takeUnless { it.isBlank() || it == C.LANGUAGE_UNDETERMINED }
    val language = code?.let {
        val name = Locale.forLanguageTag(it).getDisplayName(Locale.getDefault())
        if (name.isBlank() || name.equals(it, ignoreCase = true)) it
        else name.replaceFirstChar { c -> c.titlecase(Locale.getDefault()) }
    }
    val label = format.label?.takeIf { it.isNotBlank() && !it.equals(language, ignoreCase = true) }
    return listOfNotNull(language, label).joinToString(" · ").ifEmpty { "Track $number" }
}

/**
 * The film's sounds and subtitles to choose from: at the right on a TV, in the middle on a phone. The
 * remote starts on the one in use; OK or a tap chooses, which closes it, as Back or a tap beside it
 * does.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TrackPanel(choices: TrackChoices, onChoose: (TrackChoice) -> Unit, onClose: () -> Unit) {
    val touch = LocalTouchUi.current
    val firstFocus = remember { FocusRequester() }
    val sections = buildList {
        if (choices.showSound) add("Sound" to choices.sound)
        if (choices.showSubtitles) add("Subtitles" to choices.subtitles)
    }
    val focusKey = sections.firstOrNull()?.second?.let { list -> (list.firstOrNull { it.selected } ?: list.first()).key }
    LaunchedEffect(Unit) {
        if (!touch) {
            delay(60)
            runCatching { firstFocus.requestFocus() }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = if (touch) Alignment.Center else Alignment.CenterEnd
    ) {
        Column(
            (
                if (touch) Modifier.padding(16.dp).widthIn(max = 440.dp).fillMaxWidth()
                else Modifier.width(480.dp).fillMaxHeight()
                )
                // A tap on the panel itself is not one beside it.
                .pointerInput(Unit) { detectTapGestures { } }
                // ◀ ▲ ▼ at its edges stay in it: the controls under it took the focus, out of sight.
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .clip(RoundedCornerShape(if (touch) 16.dp else 0.dp))
                .background(FluxPanel)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (touch) 20.dp else 36.dp, vertical = if (touch) 18.dp else 32.dp)
        ) {
            BasicText(
                choices.title,
                style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 20.sp else 28.sp, fontWeight = FontWeight.Bold)
            )
            sections.forEach { (heading, list) ->
                Spacer(Modifier.height(if (touch) 14.dp else 22.dp))
                BasicText(heading, style = TextStyle(color = FluxMuted, fontSize = if (touch) 15.sp else 20.sp))
                Spacer(Modifier.height(6.dp))
                list.forEach { choice ->
                    ChoiceRow(choice, if (choice.key == focusKey) firstFocus else null) { onChoose(choice) }
                }
            }
            Spacer(Modifier.height(if (touch) 14.dp else 22.dp))
            BasicText(
                if (touch) "Tap beside this to close it." else "OK: choose   •   Back: close",
                style = TextStyle(color = FluxMuted, fontSize = if (touch) 13.sp else 20.sp)
            )
        }
    }
}

/** One sound or subtitles in [TrackPanel]: ✓ before the one in use. */
@Composable
private fun ChoiceRow(choice: TrackChoice, focusRequester: FocusRequester?, onClick: () -> Unit) {
    val touch = LocalTouchUi.current
    var focused by remember { mutableStateOf(false) }
    val text = if (focused) FluxOnAccent else FluxOnSurface
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .selectable(selected = choice.selected, role = Role.RadioButton, onClick = onClick)
            .background(if (focused) FluxAccent else Color.Transparent)
            // The white border of every focused control on a TV (REQ-SEN-015).
            .border(3.dp, if (focused && !touch) FluxFocus else Color.Transparent, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = if (touch) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            if (choice.selected) "✓" else "",
            modifier = Modifier.width(if (touch) 24.dp else 32.dp),
            style = TextStyle(color = if (focused) FluxOnAccent else FluxAccent, fontSize = if (touch) 17.sp else 22.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(
            choice.label,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = text,
                fontSize = if (touch) 17.sp else 22.sp,
                fontWeight = if (choice.selected) FontWeight.Bold else FontWeight.Normal
            )
        )
    }
}

/** How long before an episode's end the next one is announced. */
private const val UP_NEXT_MS = 15_000L

/**
 * In the last [UP_NEXT_MS] of an episode that has another after it, while it plays: which one comes
 * next ("S1 E4 · The episode"), and in how many seconds, so that the next one does not start without a
 * word. It asks nothing: the next one starts by itself at the end, as it always did, Next on the
 * controls starts it at once, and Back (on a TV, said here) stops before it. [hidden]: the controls,
 * an error or a notice are on screen, which say enough.
 */
@Composable
internal fun UpNextCard(player: Player, queue: List<Playable>, hidden: Boolean, modifier: Modifier = Modifier) {
    val touch = LocalTouchUi.current
    var next by remember(player) { mutableStateOf<Playable?>(null) }
    var leftMs by remember(player) { mutableLongStateOf(0L) }
    LaunchedEffect(player, queue) {
        while (true) {
            val nextIndex = player.nextMediaItemIndex
            val duration = player.duration
            val playing = player.playWhenReady &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            val left = if (duration == C.TIME_UNSET || duration <= 0) -1L else duration - player.currentPosition
            val announce = playing && nextIndex != C.INDEX_UNSET && left in 1..UP_NEXT_MS
            next = if (announce) queue.getOrNull(nextIndex) else null
            leftMs = if (announce) left else 0L
            delay(250)
        }
    }
    val upNext = next ?: return
    if (hidden) return
    val seconds = ((leftMs + 999) / 1000).coerceAtLeast(1)
    Box(modifier.fillMaxSize().padding(horizontal = if (touch) 16.dp else 48.dp, vertical = if (touch) 16.dp else 27.dp), contentAlignment = Alignment.BottomEnd) {
        Column(
            Modifier
                .widthIn(max = if (touch) 280.dp else 440.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xE60A0F18))
                .padding(horizontal = if (touch) 16.dp else 28.dp, vertical = if (touch) 12.dp else 20.dp)
        ) {
            BasicText("Up next", style = TextStyle(color = FluxMuted, fontSize = if (touch) 13.sp else 20.sp))
            Spacer(Modifier.height(4.dp))
            BasicText(
                upNext.subtitle ?: upNext.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 16.sp else 26.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (seconds == 1L) "Starts in 1 second" else "Starts in $seconds seconds",
                style = TextStyle(color = FluxAccent, fontSize = if (touch) 14.sp else 22.sp, fontWeight = FontWeight.SemiBold)
            )
            if (!touch) {
                Spacer(Modifier.height(6.dp))
                BasicText("Back: stop here", style = TextStyle(color = FluxMuted, fontSize = 20.sp))
            }
        }
    }
}
