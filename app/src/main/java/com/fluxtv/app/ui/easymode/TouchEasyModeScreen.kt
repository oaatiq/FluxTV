package com.fluxtv.app.ui.easymode

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxtv.app.AppName
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.R
import com.fluxtv.app.turnsScreenItself
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.playback.PlaybackProblem
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.BROWSE_ALL
import com.fluxtv.app.ui.BROWSE_FAVORITES
import com.fluxtv.app.ui.EasyOverlay
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.InTextDirection
import com.fluxtv.app.ui.components.LoadProgressBlock
import com.fluxtv.app.ui.components.NetworkImage
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.components.TagBadge
import com.fluxtv.app.ui.components.isolatedText
import com.fluxtv.app.ui.components.slidesWhenCut
import com.fluxtv.app.ui.stepFrom
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTextScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How long the controls stay on the full-screen picture after the last touch: long enough to read
 * them and reach for the right button without hurrying.
 */
private const val CONTROLS_MS = 8_000L

/** How far a finger travels up or down the picture to change channel. */
private val SWIPE_DISTANCE = 56.dp

/**
 * How long after the card above the channel list comes or goes a tap on what moved is not taken
 * (MotionTV, [ChannelPanel]): longer than a double tap, even a slow one.
 */
private const val SETTLE_MS = 500L

/** How long the picture takes to go into the small player and out again (MotionTV), as a video app's does. */
private const val MINI_MS = 250

private val MiniMotion = tween<Float>(MINI_MS, easing = FastOutSlowInEasing)
private val MiniEnter = fadeIn(tween(MINI_MS)) + expandVertically(tween(MINI_MS, easing = FastOutSlowInEasing))
private val MiniExit = fadeOut(tween(MINI_MS)) + shrinkVertically(tween(MINI_MS, easing = FastOutSlowInEasing))

/** The small player's rounded corners, and the thin line around it that sets it off from the list. */
private val MiniCorner = 12.dp
private val MiniOutline = Color(0x40FFFFFF)

private val Scrim = Color(0xCC0A0F18)
private val PanelBackground = Color(0xF2080C14)
private val OnAccent = Color(0xFF00131C)

/**
 * The sizes of the controls on a phone or tablet. MotionTV's are larger
 * ([BuildConfig.LARGE_TOUCH_CONTROLS]), for fingers and eyes less sure of themselves: Previous and Next
 * half as tall again, with the ★ beside the channel's name rather than beside them, so that a finger
 * aiming at Next cannot land on it; and taller channel and category rows, with larger text. FluxTV's
 * are as they were. Text size in Preferences enlarges the text of either, as before.
 */
private object TouchSize {
    val large = BuildConfig.LARGE_TOUCH_CONTROLS
    // The ★ of the channel playing, beside its name (upright, MotionTV).
    val favorite = if (large) 56.dp else 48.dp
    // A row of the channel list.
    val row = if (large) 72.dp else 56.dp
    val rowPadding = if (large) 8.dp else 6.dp
    val rowMarker = if (large) 16.sp else 12.sp
    val rowMarkerSlot = if (large) 20.sp else 16.sp
    val rowNumber = if (large) 21.sp else 17.sp
    val rowNumberDigit = if (large) 13 else 11
    val rowNumberGap = if (large) 12 else 10
    val rowLogo = if (large) 44.dp else 36.dp
    val rowBadge = if (large) 13.sp else 12.sp
    val rowName = if (large) 22.sp else 18.sp
    val rowProgramme = if (large) 17.sp else 15.sp
    val rowStar = if (large) 22.sp else 18.sp
    // The Playlists, Movies and Series chips, and the text of the category switcher.
    val chip = if (large) 56.dp else 48.dp
    val chipText = if (large) 19.sp else 17.sp
    val chipCount = if (large) 17.sp else 15.sp
    val chipBadge = if (large) 12.sp else 11.sp
    val chipIcon = if (large) 22.dp else 20.dp
    // The search field.
    val search = if (large) 56.dp else 48.dp
    val searchText = if (large) 19.sp else 17.sp
    val searchIcon = if (large) 24.dp else 22.dp
    val foundText = if (large) 16.sp else 14.sp
    // Sideways, the controls over the picture.
    val sideChannelButton = if (large) 80.dp else 64.dp
    val sideChannelGlyph = if (large) 48.dp else 40.dp
    val sidePauseGlyph = if (large) 44.dp else 36.dp
    val sideChannels = if (large) 64.dp else 48.dp
    val sideChannelsText = if (large) 20f else PILL_TEXT_SP
    val sideChannelsIcon = if (large) 28.dp else 24.dp
    val sideFavorite = if (large) 64.dp else 48.dp
}

/**
 * What the channel list shows, kept above the layouts so that turning the phone, going full screen
 * or shrinking the picture keeps it. [key]: the category browsed, or null for the one of the channel
 * playing (as on the TV). [picking]: the list of all the categories is shown instead of a category's
 * channels, with [categoryQuery] typed in its search. [query]: the search within the category
 * browsed, its field opened by the search button ([searchOpen]) and kept open while something is
 * typed in it. [searching]: a search field has the keyboard, so the upright layout gives the list
 * the room the card had.
 */
@Stable
private class BrowseState {
    var key by mutableStateOf<String?>(null)
    var picking by mutableStateOf(false)
    var categoryQuery by mutableStateOf("")
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var searchOpen by mutableStateOf(false)

    /** How many channel lists are on screen ([ChannelBrowser]): Back steps through them only in sight. */
    var listsShown by mutableIntStateOf(0)

    /**
     * Where each list was left, unfiltered, keyed by playlist and category (or the list of all the
     * categories): coming back to one opens it there again. Not state: read only as a list opens.
     */
    val positions = HashMap<String, ListPosition>()

    /** Another category: its own list, with no search carried over into it. */
    fun browse(category: String) {
        key = category
        picking = false
        categoryQuery = ""
        query = ""
        searchOpen = false
    }

    /** Back to the list of all the categories, the search in the category left behind. */
    fun pickCategory() {
        picking = true
        categoryQuery = ""
        query = ""
        searchOpen = false
    }
}

/** Where a list was scrolled to: its first row in sight and how far that row is scrolled past. */
private class ListPosition(val index: Int, val offset: Int)

/**
 * Easy Mode on a phone or tablet: the same channels, favorites and programmes as on the TV, worked by
 * touch instead of a remote, with nothing new to learn about playlists or streams.
 *
 * Held upright, the picture is at the top, the channel playing with its favorite star, and the
 * channel list below that, always there: one tap on a channel watches it. Sideways, the picture
 * and its controls stay on the left while the category and channel browser stays on the right. Full
 * screen hides the browser; Channels returns to the same category and position. Either way, swiping
 * up or down on the picture goes to the next or previous channel
 * (▲ / ▼ on the remote), and pressing on a channel for a moment adds it to the favorites or takes it
 * out. [onFullscreen] turns the screen sideways (true) or back upright (false).
 *
 * In the picture-in-picture window (MotionTV, [UiState.pictureInPicture]) the picture fills the
 * window with nothing over it but the dots of a wait, the reason the channel is not playing, and the
 * channel's name after a change; the window's own buttons do the rest. [onPictureBounds] hears where
 * the picture is on the full screen, which the window grows out of.
 *
 * MotionTV also has a small player ([UiState.miniPlayer]): Back on the picture, or its ⌄ button as in
 * a phone's video app, shrinks it into a bottom corner, and the channel list takes the whole screen,
 * with more channels in sight. The channel plays on: it is the same video view, laid out as before and
 * only drawn smaller ([pictureTransform]), so nothing re-tunes, buffers or goes black. Over the small
 * player, a tap makes the picture big again, a swipe up or down changes channel as on the big
 * picture, a drag sideways takes it to the other bottom corner, and × closes it, which stops the
 * channel. Swiping down never closes it: that is the previous channel. A channel tapped in the list
 * plays in the small player.
 */
@Composable
fun TouchEasyModeScreen(
    state: UiState,
    vm: AppViewModel,
    onFullscreen: (Boolean) -> Unit,
    onPictureBounds: ((Rect) -> Unit)? = null
) {
    val player by vm.controller.activePlayer.collectAsStateWithLifecycle()
    val pausedByAndroid by vm.controller.pausedBySystem.collectAsStateWithLifecycle()
    val pausedByViewer by vm.controller.pausedByViewer.collectAsStateWithLifecycle()
    // Paused either way, the phone shows the same Play button, and Play goes on from there.
    val pausedBySystem = pausedByAndroid || pausedByViewer
    val surfaceGeneration by vm.surfaceGeneration.collectAsStateWithLifecycle()
    val guide by vm.guide.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    val browse = remember { BrowseState() }
    var controlsShown by remember { mutableStateOf(false) }
    var fullSideways by rememberSaveable { mutableStateOf(false) }
    var fullFromPortrait by rememberSaveable { mutableStateOf(false) }
    var swipeHintDismissed by rememberSaveable { mutableStateOf(false) }
    // Bumped by every touch on the controls, so they stay while they are being used.
    var controlsTouches by remember { mutableIntStateOf(0) }
    LaunchedEffect(controlsShown, controlsTouches) {
        if (controlsShown) {
            delay(CONTROLS_MS)
            controlsShown = false
        }
    }
    val touched = { controlsTouches++ }
    // Out of full screen sideways, whichever way (its button, Channels or Back): back upright when that
    // is where it was asked for, since with the rotation locked nothing else turns the screen back;
    // otherwise to the split, beside the channels.
    val leaveFullSideways = {
        controlsShown = false
        fullSideways = false
        if (fullFromPortrait) {
            fullFromPortrait = false
            onFullscreen(false)
        }
    }

    val channel = state.currentChannel
    val isFavorite = channel != null && channel.stableId in state.favorites
    // MotionTV: the channel watched before, which a button on the picture goes back to.
    val backChannel = if (BuildConfig.BACK_TO_LAST_CHANNEL) rememberBackChannel(state) else null
    val recovery = state.playback.showRecoveryPrompt
    // Android's pause gets the Play button below rather than a notice.
    val notice = rememberStreamNotice(state.playback, pausedBySystem = false)
    val select: (Channel) -> Unit = {
        focusManager.clearFocus()
        vm.selectChannel(it)
    }
    val toggleFavorite: (Channel) -> Unit = { vm.toggleFavorite(it, announce = true) }
    // The channel list's Playlists chip, when Settings lets the Viewer choose another playlist.
    val openPlaylists: (() -> Unit)? = if (state.switchablePlaylists.isEmpty()) null else {
        {
            focusManager.clearFocus()
            browse.searching = false
            vm.openPlaylists()
        }
    }

    val pip = state.pictureInPicture
    // Into the small window: nothing of the full screen is left open behind it, the keyboard least.
    LaunchedEffect(pip) {
        if (pip) {
            controlsShown = false
            browse.searching = false
            focusManager.clearFocus()
            if (vm.uiState.value.overlay == EasyOverlay.PLAYLISTS) vm.closeOverlay()
        }
    }

    // The small player (MotionTV): never in the picture-in-picture window, which is small already.
    val mini = BuildConfig.MINI_PLAYER && state.miniPlayer && !pip
    val closed = mini && state.playerClosed
    // How far the picture is on its way into the small player (0: full size, 1: in it), and whether
    // the small player is in place (1) or has slid down out of the screen, closed (0). Both are read
    // only while laying out and drawing, so the move does not recompose the screen at every frame.
    val shrink = remember { Animatable(if (mini) 1f else 0f) }
    val presence = remember { Animatable(if (closed) 0f else 1f) }
    LaunchedEffect(mini, pip) {
        if (pip) shrink.snapTo(0f) else shrink.animateTo(if (mini) 1f else 0f, MiniMotion)
    }
    LaunchedEffect(closed) { presence.animateTo(if (closed) 0f else 1f, MiniMotion) }
    val inCorner by remember { derivedStateOf { shrink.value >= 1f && presence.value >= 1f } }
    val shrunk by remember { derivedStateOf { shrink.value > 0f } }
    LaunchedEffect(mini) { if (mini) controlsShown = false }
    // MotionTV's ⌄ on the big picture, which does what Back does there: there is a channel to shrink.
    val canMinimize = BuildConfig.MINI_PLAYER && channel != null && state.channels.isNotEmpty()

    // The small player's corner: the one at the end of the reading direction (the right) at first,
    // or the other once it is dragged there, kept when the phone turns. [slide]: how far it is from
    // that corner sideways, in px, while a finger drags it and on its way into a corner once let go;
    // read only while laying out and drawing, like [shrink].
    var miniAtEnd by rememberSaveable { mutableStateOf(true) }
    var slide by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // The small window holds the picture alone, whatever its shape.
        val portrait = !pip && maxHeight > maxWidth
        // A tablet is not turned sideways for full screen: there, it is the sideways layout's button.
        val turnsItself = turnsScreenItself(LocalConfiguration.current)
        val screenWidth = maxWidth
        val screenHeight = constraints.maxHeight
        val screenWidthPx = constraints.maxWidth
        val landscapeSplit = !portrait && !pip && !mini && !fullSideways && state.channels.isNotEmpty()
        val browserWidth = maxOf(maxWidth * 0.4f, 280.dp * LocalTextScale.current).coerceAtMost(maxWidth * 0.5f)
        val splitPictureWidth = maxWidth - browserWidth
        LaunchedEffect(portrait, mini, swipeHintDismissed, channel != null, state.playerClosed) {
            if (portrait && !mini && channel != null && !state.playerClosed && !swipeHintDismissed) {
                delay(5_000)
                swipeHintDismissed = true
            }
        }
        // Upright, the channels are always on screen, so a list opened sideways has nowhere to be.
        LaunchedEffect(portrait) {
            controlsShown = false
            if (portrait) {
                fullSideways = false
                fullFromPortrait = false
                if (vm.uiState.value.overlay == EasyOverlay.CHANNEL_LIST) vm.closeOverlay()
            }
        }
        val reportBounds = onPictureBounds?.takeIf { !pip }
        // Upright, the picture is under the status bar and clear of a cut-out at the side.
        val pictureInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        val layoutDirection = LocalLayoutDirection.current
        // The two bottom corners the small player can sit in, and the one it is in ([miniAtEnd]); null
        // where there is none (FluxTV).
        val docks = if (BuildConfig.MINI_PLAYER) rememberMiniPlayerDocks(constraints, portrait) else null
        val miniBounds = docks?.let { if (miniAtEnd) it.end else it.start }
        // Turning the phone puts it straight into its corner.
        LaunchedEffect(portrait) {
            settling?.cancel()
            slide = 0f
        }

        // The picture is this one view in every layout, in the small player and in PiP: it is never
        // removed or rebuilt as the phone turns, or the picture changes size. That holds only while it
        // stays the first child of the one column below: moved into another parent, its video surface
        // would be destroyed, and the channel re-tuned on the new one (AppViewModel.onVideoSurfaceLost).
        val collapse = if (miniBounds == null) Modifier else Modifier.collapsing { 1f - shrink.value }
        val pictureArea = if (portrait) {
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(pictureInsets)
                .then(collapse)
                .aspectRatio(16f / 9f)
        } else {
            collapse.fillMaxSize()
        }
        val reportPicture = reportBounds?.takeIf { !mini }
        val pictureModifier =
            (if (miniBounds == null) Modifier else Modifier.zIndex(1f))
                .then(if (landscapeSplit) Modifier.fillMaxSize() else pictureArea)
                .then(if (reportPicture == null) Modifier else Modifier.onGloballyPositioned { reportPicture(it.boundsInWindow()) })
                .then(
                    if (miniBounds == null) Modifier
                    else Modifier.graphicsLayer {
                        if (size.width.isNaN() || size.width <= 0f) return@graphicsLayer
                        val progress = if (pip) 0f else shrink.value
                        val frame = PixelRect(
                            left = if (portrait) pictureInsets.getLeft(this, layoutDirection) else 0,
                            top = if (portrait) pictureInsets.getTop(this) else 0,
                            width = size.width.roundToInt(),
                            height = size.height.roundToInt()
                        )
                        val move = pictureTransform(
                            frame,
                            miniBounds,
                            progress,
                            away = if (pip) 0f else 1f - presence.value,
                            screenHeight = screenHeight
                        )
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = move.scale
                        scaleY = move.scale
                        translationX = move.translationX + slide * progress
                        translationY = move.translationY
                        shape = PictureClip(
                            move.clipLeft,
                            move.clipTop,
                            move.clipRight,
                            move.clipBottom,
                            radius = MiniCorner.toPx() * progress / move.scale
                        )
                        clip = true
                    }
                )
        val pictureContent: @Composable BoxScope.() -> Unit = {
                PlayerSurface(
                    player = player,
                    onSurfaceReady = vm::onVideoSurfaceReady,
                    onSurfaceLost = vm::onVideoSurfaceLost,
                    generation = surfaceGeneration,
                    modifier = Modifier.fillMaxSize()
                )
                if (pip) {
                    // Over other apps: the picture alone, and the little it needs to say.
                    SmallPictureOverlay(state, pausedBySystem)
                } else if (!mini) {
                    // (In the small player, the picture alone: its controls are over it, at its size.)
                    Box(
                        Modifier.fillMaxSize().videoGestures(
                            onTap = {
                                focusManager.clearFocus()
                                if (!portrait && fullSideways) {
                                    if (controlsShown) controlsShown = false else { controlsShown = true; touched() }
                                }
                            },
                            onSwipe = { up ->
                                if (controlsShown) touched()
                                if (up) vm.channelUp() else vm.channelDown()
                            }
                        )
                    )

                    if (portrait && channel != null && !state.playerClosed && !swipeHintDismissed) {
                        Row(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp)
                                .widthIn(max = screenWidth - 24.dp)
                                .padding(bottom = 56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Scrim)
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                "Swipe up or down to change channel",
                                modifier = Modifier.padding(start = 2.dp),
                                maxLines = 1,
                                style = TextStyle(color = FluxOnSurface, fontSize = 13.sp)
                            )
                            Spacer(Modifier.width(6.dp))
                            RoundButton(
                                "Dismiss swipe hint",
                                onClick = { swipeHintDismissed = true },
                                size = 32.dp,
                                background = FluxSurfaceVariant
                            ) { Glyph(Icons.Filled.Close, FluxOnSurface, 18.dp) }
                        }
                    }

                    if (!portrait && state.channels.isEmpty()) {
                        NoChannels(state, onSettings = vm::requestAdmin, Modifier.fillMaxSize().background(Scrim).overscan())
                    }

                    val problem = state.playback.problem ?: PlaybackProblem.UNAVAILABLE
                    val listOpen = state.overlay != EasyOverlay.NONE
                    val wayOut = rememberNotOnWayOut(state)
                    when {
                        recovery && portrait -> CompactRecovery(problem, wayOut, onWayOut = select, onRetry = vm::retryCurrent)
                        recovery && !listOpen -> RecoveryCard(
                            channel = state.playback.channel ?: channel,
                            problem = problem,
                            hint = state.playback.hint(problem),
                            wayOut = wayOut,
                            onWayOut = select,
                            onRetry = vm::retryCurrent,
                            onPrevious = vm::channelDown,
                            onNext = vm::channelUp,
                            onChannels = {
                                if (!portrait && fullSideways) {
                                    leaveFullSideways()
                                } else if (!landscapeSplit) {
                                    vm.openChannelList()
                                }
                            }
                        )
                        pausedBySystem && channel != null -> RoundButton(
                            "Play",
                            onClick = vm::resumePlayback,
                            modifier = Modifier.align(Alignment.Center),
                            size = 72.dp
                        ) { Glyph(Icons.Filled.PlayArrow, FluxOnSurface, 44.dp) }
                        notice != null && !listOpen -> StreamNoticeCard(
                            notice,
                            compact = true,
                            modifier = Modifier.align(Alignment.Center).padding(12.dp)
                        )
                    }

                    // Upright, MotionTV's ⌄ in the top left corner of the picture.
                    val minimizeShown = portrait && canMinimize

                    // A lost or slow connection, at the top left of the picture while it lasts (beside
                    // the ⌄). Not with a retry or the reconnecting screen, which show its icon
                    // themselves, nor under the sideways controls, which take that corner for a moment.
                    val connection = state.playback.connectionNotice()
                    if (connection != null && !recovery && notice !is StreamNotice.Retrying && (portrait || !controlsShown)) {
                        Box(
                            Modifier.fillMaxSize().padding(start = if (minimizeShown) 48.dp else 0.dp).overscan(),
                            contentAlignment = Alignment.TopStart
                        ) {
                            ConnectionBadge(connection, compact = true)
                        }
                    }

                    if (!portrait && fullSideways && !listOpen && !recovery) {
                        if (controlsShown) {
                            LandscapeControls(
                                channel = channel,
                                guide = guide,
                                isFavorite = isFavorite,
                                onPrevious = { touched(); vm.channelDown() },
                                onNext = { touched(); vm.channelUp() },
                                onChannels = leaveFullSideways,
                                onFavorite = { touched(); channel?.let(toggleFavorite) },
                                onSettings = vm::requestAdmin,
                                onLeaveFullscreen = leaveFullSideways,
                                onMinimize = if (canMinimize) vm::minimizePlayer else null,
                                // Paused, the Play button in the middle takes its place.
                                onPause = if (pausedBySystem || channel == null) null else ({ controlsShown = false; vm.togglePause() }),
                                steps = rememberChannelSteps(state),
                                back = backChannel,
                                onBack = { touched(); vm.previousChannel() }
                            )
                        } else if (state.showInfoBanner && channel != null) {
                            LandscapeBanner(channel, guide, isFavorite)
                        }
                    }

                    if (minimizeShown) {
                        RoundButton(
                            "Make the picture small",
                            onClick = {
                                focusManager.clearFocus()
                                vm.minimizePlayer()
                            },
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                            size = 44.dp
                        ) { Glyph(Icons.Filled.KeyboardArrowDown, FluxOnSurface, 30.dp) }
                    }

                    // Upright, Settings in the picture's top right corner, where it is sideways too.
                    if (portrait && state.channels.isNotEmpty()) {
                        RoundButton(
                            "Settings",
                            onClick = {
                                focusManager.clearFocus()
                                vm.requestAdmin()
                            },
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                            size = 44.dp,
                            background = Scrim
                        ) { Glyph(Icons.Filled.Settings, FluxOnSurface, 24.dp) }
                    }

                    if (portrait && channel != null && turnsItself) {
                        RoundButton(
                            "Full screen",
                            onClick = {
                                fullFromPortrait = true
                                fullSideways = true
                                onFullscreen(true)
                            },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                            size = 44.dp
                        ) { FullscreenGlyph(leave = false, color = FluxOnSurface, modifier = Modifier.size(20.dp)) }
                    }

                    // MotionTV, upright: back to the channel watched before, in the corner the others
                    // leave, short of the full-screen button.
                    if (portrait && channel != null && backChannel != null) {
                        BackToButton(
                            backChannel,
                            onClick = {
                                focusManager.clearFocus()
                                vm.previousChannel()
                            },
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .fillMaxWidth(0.7f)
                                .wrapContentWidth(Alignment.Start)
                        )
                    }

                    if (!portrait && !landscapeSplit && state.overlay == EasyOverlay.CHANNEL_LIST) {
                        LandscapeChannelPanel(
                            screenWidth = screenWidth,
                            state = state,
                            guide = guide,
                            browse = browse,
                            onSelect = select,
                            onToggleFavorite = toggleFavorite,
                            onClose = {
                                focusManager.clearFocus()
                                vm.closeOverlay()
                            },
                            onLibrary = if (state.libraryAvailable) vm::openLibrary else null,
                            onPlaylists = openPlaylists
                        )
                    }

                    state.transientMessage?.let {
                        Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.TopCenter) { StatusPill(it) }
                    }
                }
            }

        // Sideways, split: the browser at the end, beside the column of the picture and its strip. Laid
        // down before that column, so that the picture, on its way to or from the small player's corner,
        // is drawn over it.
        if (landscapeSplit) {
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .width(browserWidth)
                    .fillMaxHeight()
                    .background(PanelBackground)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
            ) {
                ChannelBrowser(
                    state = state,
                    guide = guide,
                    browse = browse,
                    onSelect = select,
                    onToggleFavorite = toggleFavorite,
                    modifier = Modifier.fillMaxSize(),
                    onSettings = vm::requestAdmin,
                    onLibrary = if (state.libraryAvailable) vm::openLibrary else null,
                    onPlaylists = openPlaylists
                )
            }
        }
        Column(Modifier.fillMaxSize()) {
            // Split, the picture has the height the strip leaves, beside the browser; the video view
            // letterboxes the channel in it.
            val splitArea = if (landscapeSplit) Modifier.weight(1f).width(splitPictureWidth) else Modifier
            Box(splitArea.then(pictureModifier), content = pictureContent)
            if (landscapeSplit) {
                LandscapePlayerStrip(
                    channel = channel,
                    isFavorite = isFavorite,
                    paused = pausedBySystem,
                    onPrevious = vm::channelDown,
                    onPlayPause = if (pausedBySystem) vm::resumePlayback else vm::togglePause,
                    onNext = vm::channelUp,
                    onFavorite = { channel?.let(toggleFavorite) },
                    onFullscreen = {
                        fullSideways = true
                        fullFromPortrait = false
                        controlsShown = false
                    },
                    modifier = Modifier.width(splitPictureWidth)
                )
            }
            // Upright under the picture; with the small player, on the whole screen, either way up.
            if (!pip && !landscapeSplit && (portrait || shrunk)) {
                ChannelPanel(
                    state = state,
                    guide = guide,
                    browse = browse,
                    isFavorite = isFavorite,
                    vm = vm,
                    onSelect = select,
                    onToggleFavorite = toggleFavorite,
                    details = portrait && !mini,
                    settingsAtTop = mini,
                    compact = !portrait,
                    onPlaylists = openPlaylists,
                    insets = if (portrait) {
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    } else {
                        WindowInsets.safeDrawing
                    },
                    keepClear = if (miniBounds == null) {
                        Modifier
                    } else {
                        val gap = with(density) { (MINI_PLAYER_MARGIN_DP.dp + 8.dp).roundToPx() }
                        val room = (if (portrait) miniBounds.height else miniBounds.width) + gap
                        Modifier.keepingClear(
                            amount = { (room * shrink.value * presence.value).roundToInt() },
                            bottom = portrait,
                            atRight = miniBounds.left + miniBounds.width / 2 > screenWidthPx / 2
                        )
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }

        if (docks != null && miniBounds != null && mini && !closed && inCorner) {
            // From one bottom corner to the other, and no further.
            val leftmost = minOf(docks.start.left, docks.end.left)
            val rightmost = maxOf(docks.start.left, docks.end.left)
            val rtl = layoutDirection == LayoutDirection.Rtl
            // Into the corner [atEnd] from wherever the small player is now, as fast as it shrinks.
            val settleInto = { atEnd: Boolean ->
                val left = miniBounds.left + slide
                if (atEnd != miniAtEnd) {
                    // The other corner: the same place on the screen, now measured from there.
                    slide = left - (if (atEnd) docks.end.left else docks.start.left)
                    miniAtEnd = atEnd
                }
                settling?.cancel()
                settling = scope.launch {
                    animate(slide, 0f, animationSpec = MiniMotion) { value, _ -> slide = value }
                }
            }
            MiniPlayerControls(
                state = state,
                pausedBySystem = pausedBySystem,
                bounds = miniBounds,
                slide = { slide },
                onExpand = {
                    focusManager.clearFocus()
                    vm.expandPlayer()
                },
                onSwipe = { up -> if (up) vm.channelUp() else vm.channelDown() },
                onDrag = { dx ->
                    settling?.cancel()
                    slide = (slide + dx).coerceIn((leftmost - miniBounds.left).toFloat(), (rightmost - miniBounds.left).toFloat())
                },
                onDragEnd = { velocityX ->
                    settleInto(dockAtEnd(miniBounds.left + slide, leftmost, rightmost, velocityX, density.density, rtl))
                },
                onOtherCorner = { settleInto(!miniAtEnd) },
                onClose = vm::closePlayer,
                onPlay = vm::resumePlayback,
                onBounds = reportBounds,
                modifier = Modifier.align(AbsoluteAlignment.TopLeft)
            )
        }
        // A favorite added or taken out with the picture small: said over the list.
        if (mini) {
            state.transientMessage?.let {
                StatusPill(
                    it,
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                )
            }
        }
        // The Viewer's choice of playlist, over everything, either way up.
        if (!pip && state.overlay == EasyOverlay.PLAYLISTS) {
            PlaylistChooser(
                playlists = state.switchablePlaylists,
                activeId = state.settings.activePlaylistId,
                switch = state.playlistSwitch,
                onPick = vm::watchPlaylist,
                onClose = vm::closeOverlay
            )
        }
    }

    // Back closes what is open; with nothing open it leaves FluxTV, as Back does in any phone app.
    // In the channel list it first goes up a step: the search closed, then from a category's channels
    // to the list of all the categories. None of it changes the channel. MotionTV then shrinks the
    // picture into the small player, as a phone's video app does; Back from there leaves.
    val canShrink = canMinimize && !mini
    val listShown = browse.listsShown > 0
    val searchShown = listShown && (browse.searchOpen || browse.query.isNotEmpty())
    val categoryFilter = listShown && browse.picking && browse.categoryQuery.isNotEmpty()
    val canPick = listShown && !browse.picking
    val stepBack = searchShown || categoryFilter || canPick
    BackHandler(enabled = !pip && (state.overlay != EasyOverlay.NONE || controlsShown || browse.searching || stepBack || fullSideways || canShrink)) {
        when {
            state.overlay == EasyOverlay.PLAYLISTS -> vm.closeOverlay()
            browse.searching -> focusManager.clearFocus()
            searchShown -> {
                browse.query = ""
                browse.searchOpen = false
            }
            categoryFilter -> browse.categoryQuery = ""
            fullSideways -> leaveFullSideways()
            controlsShown -> controlsShown = false
            canPick -> browse.pickCategory()
            state.overlay != EasyOverlay.NONE -> vm.closeOverlay()
            else -> vm.minimizePlayer()
        }
    }
}

/**
 * Keeps [amount] px (read as it is laid out) clear of the content: under it ([bottom]), or beside it,
 * on its right or its left ([atRight]). None while the keyboard is up: it covers the small player.
 */
private fun Modifier.keepingClear(amount: () -> Int, bottom: Boolean, atRight: Boolean): Modifier = composed {
    val ime = WindowInsets.ime
    layout { measurable, constraints ->
        val room = if (ime.getBottom(this) > 0) 0 else amount().coerceAtLeast(0)
        val below = if (bottom) room.coerceAtMost(constraints.maxHeight) else 0
        val beside = if (bottom) 0 else room.coerceAtMost(constraints.maxWidth)
        val placeable = measurable.measure(constraints.offset(-beside, -below))
        val width = (placeable.width + beside).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (placeable.height + below).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) { placeable.place(if (atRight) 0 else beside, 0) }
    }
}

/**
 * The two bottom corners the small player can sit in on a screen, in px ([miniPlayerBounds]): [end],
 * at the end of the reading direction (the right), where it starts out, and [start], the other.
 */
private class MiniDocks(val start: PixelRect, val end: PixelRect)

/** Where the small player can sit on this screen ([MiniDocks]). */
@Composable
private fun rememberMiniPlayerDocks(constraints: Constraints, portrait: Boolean): MiniDocks {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // The system bars and the camera cut-out, not the keyboard, which covers the small player while up.
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val left = bars.getLeft(density, layoutDirection)
    val top = bars.getTop(density)
    val right = bars.getRight(density, layoutDirection)
    val bottom = bars.getBottom(density)
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    return remember(width, height, left, top, right, bottom, density.density, portrait, layoutDirection) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        MiniDocks(
            start = miniPlayerBounds(width, height, left, top, right, bottom, density.density, portrait, rtl, atEnd = false),
            end = miniPlayerBounds(width, height, left, top, right, bottom, density.density, portrait, rtl, atEnd = true)
        )
    }
}

/**
 * Lays the picture out at its full size, but takes only [share] (1 to 0) of its height in the column,
 * so that the channel list under it moves up into the room it leaves as it goes small.
 */
private fun Modifier.collapsing(share: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height * share().coerceIn(0f, 1f)).roundToInt()) {
        placeable.place(0, 0)
    }
}

/** The part of the picture drawn ([left] to [bottom], in its own px), its corners rounded by [radius] px. */
private data class PictureClip(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val radius: Float
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        if (radius <= 0f) Outline.Rectangle(Rect(left, top, right, bottom))
        else Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(radius)))
}

/**
 * Over the small player, at its size (the picture under it is the big one, drawn smaller): a tap
 * makes the picture big again, a swipe up or down changes channel as on the big picture, a drag
 * sideways moves it with the finger ([onDrag], px) and lets it go into a corner ([onDragEnd], with how
 * fast it was moving, px a second), and × closes it, which stops the channel. It sits at [bounds],
 * [slide] px to the side. On the picture: the dots while a channel starts, the icon of what keeps it
 * from playing, and the channel's number and name for a moment after a change; Play once Android
 * paused the channel for another app's sound. [onOtherCorner]: the same move, for a screen reader.
 */
@Composable
private fun MiniPlayerControls(
    state: UiState,
    pausedBySystem: Boolean,
    bounds: PixelRect,
    slide: () -> Float,
    onExpand: () -> Unit,
    onSwipe: (up: Boolean) -> Unit,
    onDrag: (dx: Float) -> Unit,
    onDragEnd: (velocityX: Float) -> Unit,
    onOtherCorner: () -> Unit,
    onClose: () -> Unit,
    onPlay: () -> Unit,
    onBounds: ((Rect) -> Unit)?,
    modifier: Modifier
) {
    val shape = RoundedCornerShape(MiniCorner)
    val channel = state.currentChannel
    Box(
        modifier
            .absoluteOffset { IntOffset(bounds.left + slide().roundToInt(), bounds.top) }
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(bounds.width, bounds.height))
                layout(bounds.width, bounds.height) { placeable.place(0, 0) }
            }
            .then(if (onBounds == null) Modifier else Modifier.onGloballyPositioned { onBounds(it.boundsInWindow()) })
            .clip(shape)
            .border(1.dp, MiniOutline, shape)
            .semantics {
                contentDescription = channel?.let { "${it.number} ${it.name}, small picture" } ?: "Small picture"
                onClick(label = "Make the picture big") {
                    onExpand()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction("Next channel") { onSwipe(true); true },
                    CustomAccessibilityAction("Previous channel") { onSwipe(false); true },
                    CustomAccessibilityAction("Move to the other corner") { onOtherCorner(); true }
                )
            }
            .videoGestures(onTap = onExpand, onSwipe = onSwipe)
            .sidewaysDrag(onDrag = onDrag, onDragEnd = onDragEnd)
    ) {
        // Android's pause gets the Play button rather than its icon, as on the big picture.
        SmallPictureOverlay(state, pausedBySystem = false)
        if (pausedBySystem && channel != null) {
            RoundButton("Play", onClick = onPlay, modifier = Modifier.align(Alignment.Center), size = 48.dp) {
                Glyph(Icons.Filled.PlayArrow, FluxOnSurface, 30.dp)
            }
        }
        RoundButton(
            "Close the small picture",
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
            size = 36.dp,
            background = Scrim
        ) { Glyph(Icons.Filled.Close, FluxOnSurface, 20.dp) }
    }
}

/**
 * Taps and up/down swipes on the picture. A swipe up goes to the next channel and a swipe down to the
 * previous one, like ▲ and ▼ on the remote.
 */
private fun Modifier.videoGestures(onTap: () -> Unit, onSwipe: (up: Boolean) -> Unit): Modifier = composed {
    val tap by rememberUpdatedState(onTap)
    val swipe by rememberUpdatedState(onSwipe)
    val threshold = with(LocalDensity.current) { SWIPE_DISTANCE.toPx() }
    this
        .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
        .pointerInput(threshold) {
            var travelled = 0f
            detectVerticalDragGestures(
                onDragStart = { travelled = 0f },
                onDragEnd = { if (abs(travelled) >= threshold) swipe(travelled < 0f) },
                onDragCancel = { travelled = 0f },
                onVerticalDrag = { change, dy ->
                    change.consume()
                    travelled += dy
                }
            )
        }
}

/**
 * A drag sideways (the small player's): [onDrag] hears each move, in px, to the right when positive,
 * and [onDragEnd] how fast the finger was moving when it let go, in px a second. A swipe up or down is
 * not one: whichever way the finger first goes far enough decides, and up or down is [videoGestures]'s.
 */
private fun Modifier.sidewaysDrag(onDrag: (dx: Float) -> Unit, onDragEnd: (velocityX: Float) -> Unit): Modifier = composed {
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    pointerInput(Unit) {
        val tracker = VelocityTracker()
        // Where the finger is, measured from where the drag began: what it drags moves along under it.
        var travelled = 0f
        detectHorizontalDragGestures(
            onDragStart = {
                tracker.resetTracking()
                travelled = 0f
            },
            onDragEnd = { end(tracker.calculateVelocity().x) },
            onDragCancel = { end(0f) },
            onHorizontalDrag = { change, dx ->
                change.consume()
                travelled += dx
                tracker.addPosition(change.uptimeMillis, Offset(travelled, 0f))
                drag(dx)
            }
        )
    }
}

/**
 * Over a picture too small for sentences, in the picture-in-picture window or the small player: in
 * the middle, the moving dots while the channel starts or reconnects and the icon of what keeps it
 * from playing (the provider, a picture problem, Android's pause, a channel given up on); in the
 * corner, the icon of a lost or slow connection; and at the bottom, the channel's number and name for
 * a moment after a change (the window's Previous / Next, a swipe). Nothing to touch here: the
 * window's own buttons, or the small player's, are the controls.
 */
@Composable
private fun SmallPictureOverlay(state: UiState, pausedBySystem: Boolean) {
    val playback = state.playback
    val notice = rememberStreamNotice(playback, pausedBySystem)
    val problem = when {
        playback.showRecoveryPrompt -> playback.problem ?: PlaybackProblem.UNAVAILABLE
        notice is StreamNotice.Retrying -> notice.problem
        notice is StreamNotice.Picture -> notice.problem
        notice == StreamNotice.Paused -> PlaybackProblem.PAUSED
        else -> null
    }
    val working = notice == StreamNotice.Busy || notice is StreamNotice.Retrying ||
        (notice is StreamNotice.Picture && notice.problem.healing)
    val connection = playback.connectionNotice()
    val channel = state.currentChannel
    Box(Modifier.fillMaxSize()) {
        if (problem != null || working) {
            Row(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Scrim)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (problem != null) ProblemIcon(problem, 18.dp, FluxOnSurface)
                if (problem != null && working) Spacer(Modifier.width(8.dp))
                if (working) WaitingDots(5.dp)
            }
        } else if (connection != null) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Scrim)
                    .padding(4.dp)
            ) { ProblemIcon(connection.problem, 14.dp, FluxOnSurface) }
        }
        if (state.showInfoBanner && channel != null) {
            val shown = rememberShownName(channel.name, channel.group)
            BasicText(
                // The name set apart, so that an Arabic one leaves the number before it, at the left.
                "${channel.number}  ${isolatedText(shown.text)}",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Scrim)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxOnSurface, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

/**
 * The channel list and what goes above it. Upright under the picture ([details]): the channel playing,
 * Previous / Next, ★ and Settings. With the small player (MotionTV), on the whole screen, a Settings
 * button on the list's top line ([settingsAtTop]); sideways ([compact]) too. [keepClear]: the room the
 * small player takes, kept out of the list so that it never covers a channel. They change over as the
 * picture goes small, and back as it grows again.
 */
@Composable
private fun ChannelPanel(
    state: UiState,
    guide: Guide,
    browse: BrowseState,
    isFavorite: Boolean,
    vm: AppViewModel,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    details: Boolean,
    settingsAtTop: Boolean,
    compact: Boolean,
    onPlaylists: (() -> Unit)?,
    insets: WindowInsets,
    keepClear: Modifier,
    modifier: Modifier
) {
    val channel = state.currentChannel
    // The card above the list goes while the search has the keyboard and comes back after it, which
    // moves what is under the finger. In MotionTV the second tap of a double tap, on Find or on the
    // search's ✕, does nothing to what has just come under it: a channel, or the ★.
    val cardShown = details && !browse.searching
    val movedAt = remember { mutableLongStateOf(0L) }
    LaunchedEffect(cardShown) { movedAt.longValue = SystemClock.uptimeMillis() }
    val settled = { !TouchSize.large || SystemClock.uptimeMillis() - movedAt.longValue > SETTLE_MS }
    val select: (Channel) -> Unit = { if (settled()) onSelect(it) }
    Column(modifier.windowInsetsPadding(insets).then(keepClear)) {
        if (state.channels.isEmpty()) {
            NoChannels(state, onSettings = vm::requestAdmin, Modifier.fillMaxSize().padding(24.dp))
        } else {
            AnimatedVisibility(visible = details, enter = MiniEnter, exit = MiniExit) {
                if (!browse.searching) {
                    Column {
                        if (channel != null) {
                            val nowPlaying = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
                            // Portrait keeps Favorite beside the channel identity; channel stepping
                            // remains on the video gestures and in landscape controls only.
                            Row(nowPlaying, verticalAlignment = Alignment.CenterVertically) {
                                NowPlaying(
                                    channel,
                                    guide,
                                    isFavorite,
                                    Modifier.weight(1f),
                                    showFavoriteIndicator = false
                                )
                                Spacer(Modifier.width(12.dp))
                                FavoriteButton(isFavorite, size = TouchSize.favorite) {
                                    if (settled()) onToggleFavorite(channel)
                                }
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                }
            }
            ChannelBrowser(
                state,
                guide,
                browse,
                select,
                onToggleFavorite,
                Modifier.weight(1f).fillMaxWidth(),
                onSettings = if (compact || settingsAtTop) vm::requestAdmin else null,
                onLibrary = if (state.libraryAvailable) vm::openLibrary else null,
                onPlaylists = onPlaylists
            )
        }
    }
}

/** Sideways: the channel list over the left of the picture; a tap beside it closes it. */
@Composable
private fun LandscapeChannelPanel(
    screenWidth: Dp,
    state: UiState,
    guide: Guide,
    browse: BrowseState,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onClose: () -> Unit,
    onLibrary: ((LibraryKind) -> Unit)? = null,
    onPlaylists: (() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    // Wider with larger text, so names keep their length; the picture always keeps a strip to tap.
    val width = maxOf(screenWidth * 0.55f, 380.dp * LocalTextScale.current).coerceAtMost(screenWidth * 0.85f)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x66000000))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
        )
        Column(
            Modifier
                .fillMaxHeight()
                .width(width)
                .background(PanelBackground)
                // Taps between the rows only put the keyboard away; they must not reach the picture.
                .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                .padding(top = 8.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "Channels",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                )
                ClockPill()
                Spacer(Modifier.width(8.dp))
                RoundButton("Close", onClick = onClose, size = 44.dp) { Glyph(Icons.Filled.Close, FluxOnSurface, 24.dp) }
            }
            Spacer(Modifier.height(8.dp))
            ChannelBrowser(
                state,
                guide,
                browse,
                onSelect,
                onToggleFavorite,
                Modifier.weight(1f).fillMaxWidth(),
                onLibrary = onLibrary,
                onPlaylists = onPlaylists
            )
        }
    }
}

/**
 * The channel list: a category's channels, under "All categories" and the category's name between
 * the arrows to the one before and after it, in the order of the list of all the categories
 * (Favorites and All channels first, as on the TV); or, from "All categories", that list itself, a
 * full-width row each, with a search through their names. A search among the channels looks through
 * the category browsed (through all of them in All channels), by name or number, and is left behind
 * with it. None of it changes the channel playing: only a tap on a channel does. [onSettings]: a
 * Settings button at the end of the top line, where the picture's own is not in sight.
 */
@Composable
private fun ChannelBrowser(
    state: UiState,
    guide: Guide,
    browse: BrowseState,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier,
    onSettings: (() -> Unit)? = null,
    onLibrary: ((LibraryKind) -> Unit)? = null,
    onPlaylists: (() -> Unit)? = null
) {
    val all = state.channels
    val favorites = state.favorites
    val favoriteCount = remember(all, favorites) { all.count { it.stableId in favorites } }
    val entries = remember(state.groups, all.size, favoriteCount) {
        buildList {
            add(CategoryEntry(BROWSE_FAVORITES, "Favorites", favoriteCount))
            add(CategoryEntry(BROWSE_ALL, "All channels", all.size))
            state.groups.forEach { (name, list) -> add(CategoryEntry(name, name, list.size)) }
        }
    }
    val requested = browse.key ?: state.browseStartKey
    val key = if (entries.any { it.key == requested }) requested else BROWSE_ALL
    // The names are folded as soon as a field is touched, before the first letter is typed.
    LaunchedEffect(browse.searching, state.searchIndex) {
        if (browse.searching) withContext(Dispatchers.Default) { state.searchIndex.prepare() }
    }
    // Back closes the search only while a list shows it. One left open with nothing typed in it as the
    // list goes (closed, the phone turned) is closed.
    DisposableEffect(browse) {
        browse.listsShown++
        onDispose {
            browse.listsShown--
            if (browse.listsShown == 0 && browse.query.isEmpty()) browse.searchOpen = false
        }
    }
    // Where the lists were left belongs to the playlist they list.
    val playlist = state.settings.activePlaylistId.orEmpty()
    if (browse.picking) {
        CategoryPicker(entries, key, browse, "$playlist|\u0000categories", modifier, onSettings, onLibrary, onPlaylists)
    } else {
        CategoryChannels(state, guide, entries, key, browse, "$playlist|$key", onSelect, onToggleFavorite, modifier, onSettings)
    }
}

/**
 * All the categories, a row each, the one browsed marked, with a search through their names; the
 * Playlists, Movies and Series chips lead them. The list opens where it was left ([savedAt]), or on
 * the category browsed. A tap opens that category's channels.
 */
@Composable
private fun CategoryPicker(
    entries: List<CategoryEntry>,
    current: String,
    browse: BrowseState,
    savedAt: String,
    modifier: Modifier,
    onSettings: (() -> Unit)?,
    onLibrary: ((LibraryKind) -> Unit)?,
    onPlaylists: (() -> Unit)?
) {
    val focusManager = LocalFocusManager.current
    val query = browse.categoryQuery.trim()
    val unfiltered = query.isEmpty()
    val shown = remember(entries, query) {
        if (query.isEmpty()) entries else foldForSearch(query).let { q -> entries.filter { foldForSearch(it.name).contains(q) } }
    }
    val leading = unfiltered && (onLibrary != null || onPlaylists != null)
    val listState = remember(unfiltered) {
        val saved = if (unfiltered) browse.positions[savedAt] else null
        val start = if (unfiltered) entries.indexOfFirst { it.key == current } + (if (leading) 1 else 0) - 1 else 0
        if (saved != null) LazyListState(saved.index, saved.offset) else LazyListState(start.coerceAtLeast(0))
    }
    DisposableEffect(listState) {
        onDispose {
            if (unfiltered) browse.positions[savedAt] = ListPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    val shower = rememberNameShower(null)
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                "Categories",
                modifier = Modifier.weight(1f),
                style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            if (onSettings != null) {
                RoundButton("Settings", onClick = onSettings, size = 44.dp) { Glyph(Icons.Filled.Settings, FluxOnSurface, 24.dp) }
            }
        }
        SearchField(
            value = browse.categoryQuery,
            onValueChange = { browse.categoryQuery = it },
            onFocusChange = { browse.searching = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            height = TouchSize.search,
            textSize = TouchSize.searchText,
            iconSize = TouchSize.searchIcon,
            placeholder = "Search categories"
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 4.dp)
        ) {
            if (leading) {
                item(key = "\u0000library") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onPlaylists != null) {
                            LibraryChip("Playlists", rememberVectorPainter(Icons.AutoMirrored.Filled.List), onClick = onPlaylists)
                        }
                        if (onLibrary != null) {
                            LibraryChip("Movies", painterResource(R.drawable.ic_movies)) { onLibrary(LibraryKind.MOVIES) }
                            LibraryChip("Series", painterResource(R.drawable.ic_series)) { onLibrary(LibraryKind.SERIES) }
                        }
                    }
                }
            }
            items(shown, key = { it.key }) { entry ->
                val name = remember(entry.name, shower) { shower.show(entry.name) }
                CategoryRow(name.text, name.badge, entry.count, isCurrent = entry.key == current) {
                    focusManager.clearFocus()
                    browse.browse(entry.key)
                }
            }
            if (shown.isEmpty()) {
                item(key = "\u0000none") {
                    BasicText(
                        "No categories found",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = TextStyle(color = FluxMuted, fontSize = 16.sp)
                    )
                }
            }
        }
    }
}

/** A category in the list of them: its name and how many channels; the one browsed is ticked. */
@Composable
private fun CategoryRow(name: String, badge: String?, count: Int, isCurrent: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TouchSize.row)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isCurrent) FluxSurfaceVariant else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = TouchSize.rowPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(32.dp), contentAlignment = Alignment.CenterStart) {
            if (isCurrent) Glyph(Icons.Filled.Check, FluxAccent, 22.dp)
        }
        if (badge != null) {
            TagBadge(badge, fontSize = TouchSize.rowBadge)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            InTextDirection(name) {
                BasicText(
                    name,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = FluxOnSurface,
                        fontSize = TouchSize.rowName,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                    )
                )
            }
            if (isCurrent) {
                BasicText("Currently browsing", style = TextStyle(color = FluxAccent, fontSize = 14.sp))
            }
        }
        Spacer(Modifier.width(8.dp))
        BasicText(count.toString(), style = TextStyle(color = FluxMuted, fontSize = TouchSize.chipCount))
        Glyph(Icons.AutoMirrored.Filled.KeyboardArrowRight, FluxMuted, 24.dp)
    }
}

/**
 * A category's channels, under "All categories" (back to the list of them), the search button and
 * the category's name between the arrows to the one before and after it. The list opens where it was
 * last left unfiltered ([savedAt]), or on the channel playing; a search looks in this category only.
 */
@Composable
private fun CategoryChannels(
    state: UiState,
    guide: Guide,
    entries: List<CategoryEntry>,
    key: String,
    browse: BrowseState,
    savedAt: String,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier,
    onSettings: (() -> Unit)?
) {
    val all = state.channels
    val favorites = state.favorites
    val focusManager = LocalFocusManager.current
    val query = browse.query.trim()
    // Looked for in the background: with tens of thousands of channels, searching on the main thread
    // held the list still at each letter (see ChannelSearchIndex). What was found for the letters
    // before stays listed until the next answer comes, a moment later.
    val found = rememberChannelSearch(state.searchIndex, query)
    val searching = query.isNotEmpty() && found?.query != query
    val browsed = remember(key, all, favorites, state.groups) {
        when (key) {
            BROWSE_ALL -> all
            BROWSE_FAVORITES -> all.filter { it.stableId in favorites }
            else -> state.groups[key].orEmpty()
        }
    }
    val foundHere = remember(found, browsed, key) {
        val channels = found?.channels.orEmpty()
        if (key == BROWSE_ALL) channels else browsed.mapTo(HashSet()) { it.stableId }.let { ids -> channels.filter { it.stableId in ids } }
    }
    val shown = if (query.isNotEmpty()) foundHere else browsed
    val searchShown = browse.searchOpen || browse.query.isNotEmpty()
    val searchFocus = remember { FocusRequester() }
    val entry = entries.firstOrNull { it.key == key }
    val neighbors = remember(entries, key) { neighborKeys(entries.map { it.key }, key) }
    val nameOf = { other: String? -> entries.firstOrNull { it.key == other }?.name }
    val go = { other: String? ->
        if (other != null) {
            focusManager.clearFocus()
            browse.browse(other)
        }
    }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) {
                        focusManager.clearFocus()
                        browse.pickCategory()
                    }
                    .padding(start = 4.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Glyph(Icons.AutoMirrored.Filled.KeyboardArrowLeft, FluxAccent, 24.dp)
                BasicText("All categories", style = TextStyle(color = FluxAccent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.weight(1f))
            RoundButton(
                if (searchShown) "Close the search" else "Search channels",
                onClick = {
                    if (searchShown) {
                        focusManager.clearFocus()
                        browse.query = ""
                        browse.searchOpen = false
                    } else {
                        browse.searchOpen = true
                    }
                },
                size = 44.dp,
                background = if (searchShown) FluxAccent else FluxSurfaceVariant
            ) {
                Glyph(if (searchShown) Icons.Filled.Close else Icons.Filled.Search, if (searchShown) OnAccent else FluxOnSurface, 24.dp)
            }
            if (onSettings != null) {
                Spacer(Modifier.width(8.dp))
                RoundButton("Settings", onClick = onSettings, size = 44.dp) { Glyph(Icons.Filled.Settings, FluxOnSurface, 24.dp) }
            }
        }
        if (entry != null) {
            CategorySwitcher(
                entry,
                previous = nameOf(neighbors.first),
                next = nameOf(neighbors.second),
                onPrevious = { go(neighbors.first) },
                onNext = { go(neighbors.second) },
                onChooseCategory = {
                    focusManager.clearFocus()
                    browse.pickCategory()
                }
            )
        }
        if (searchShown) {
            SearchField(
                value = browse.query,
                onValueChange = { browse.query = it },
                onFocusChange = { browse.searching = it },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
                height = TouchSize.search,
                textSize = TouchSize.searchText,
                iconSize = TouchSize.searchIcon,
                focusRequester = searchFocus,
                placeholder = "Search channels"
            )
            // Opened by the search button: the keyboard comes with it.
            LaunchedEffect(Unit) { if (browse.query.isEmpty()) searchFocus.requestFocus() }
        }
        if (query.isNotEmpty()) FoundCount(shown.size, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (shown.isEmpty()) {
            BasicText(
                when {
                    searching -> "Looking for “$query”…"
                    query.isNotEmpty() -> "No matching channels"
                    key == BROWSE_FAVORITES -> "No favorite channels yet.\nPress and hold a channel to add it."
                    else -> "No channels in this category"
                },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = TextStyle(color = FluxMuted, fontSize = 16.sp)
            )
        } else {
            ChannelColumn(
                channels = shown,
                all = all,
                // A search's list starts afresh once its channels have come, not at the letter typed.
                listKey = if (query.isEmpty()) key else "\u0000search\u0000$key\u0000${found?.query}",
                savedAt = savedAt.takeIf { query.isEmpty() },
                positions = browse.positions,
                heading = key.takeIf { query.isEmpty() && it != BROWSE_ALL && it != BROWSE_FAVORITES },
                currentId = state.currentChannel?.stableId,
                playing = !state.playerClosed,
                favorites = favorites,
                guide = guide.takeIf { state.settings.programmeInList },
                onSelect = onSelect,
                onToggleFavorite = onToggleFavorite,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        }
    }
}

/**
 * The category browsed, between the arrows to the one before and the one after it in the list of all
 * of them: a card of its own, apart from the picture's Previous and Next, which change the channel.
 * An arrow with no category on its side is greyed out: the ends do not wrap around.
 */
@Composable
private fun CategorySwitcher(
    entry: CategoryEntry,
    previous: String?,
    next: String?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChooseCategory: () -> Unit
) {
    val shower = rememberNameShower(null)
    val shown = remember(entry.name, shower) { shower.show(entry.name) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(shape)
            .background(FluxSurface)
            .border(1.dp, FluxSurfaceVariant, shape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, previous?.let { "Previous category: $it" } ?: "Previous category", previous != null, onPrevious)
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onChooseCategory)
                .semantics { contentDescription = "Choose category: ${shown.text}" }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "CATEGORY",
                    style = TextStyle(color = FluxMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                )
                Glyph(Icons.Filled.KeyboardArrowDown, FluxMuted, 16.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (shown.badge != null) {
                    TagBadge(shown.badge, fontSize = TouchSize.chipBadge)
                    Spacer(Modifier.width(6.dp))
                }
                BasicText(
                    shown.text,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxOnSurface, fontSize = TouchSize.chipText, fontWeight = FontWeight.Bold)
                )
                Spacer(Modifier.width(6.dp))
                BasicText(entry.count.toString(), style = TextStyle(color = FluxMuted, fontSize = TouchSize.chipCount))
            }
        }
        CategoryArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, next?.let { "Next category: $it" } ?: "Next category", next != null, onNext)
    }
}

/** An arrow of [CategorySwitcher]: faint, and not to be pressed, at either end of the categories. */
@Composable
private fun CategoryArrow(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .clip(RoundedCornerShape(12.dp))
            .background(FluxSurfaceVariant)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { Glyph(icon, FluxAccent, 28.dp) }
}

/** How many channels a search found. */
@Composable
private fun FoundCount(count: Int, modifier: Modifier) {
    BasicText(
        if (count == 1) "1 channel found" else "$count channels found",
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = FluxMuted, fontSize = TouchSize.foundText)
    )
}

/**
 * The channels, opening where the list was last left unfiltered ([savedAt], kept in [positions] as it
 * goes), or else on the channel playing (at the top, when it is not in it). A channel changed by a
 * swipe is scrolled into view. [heading]: the category shown, whose name the channels' names do not
 * repeat ([withoutSharedStart]), nor the provider's label it says ([NameShower]). [playing]: the
 * channel playing is said to be, on its row (not with the small player closed).
 */
@Composable
private fun ChannelColumn(
    channels: List<Channel>,
    all: List<Channel>,
    listKey: String,
    savedAt: String?,
    positions: MutableMap<String, ListPosition>,
    heading: String?,
    currentId: String?,
    playing: Boolean,
    favorites: Set<String>,
    guide: Guide?,
    onSelect: (Channel) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    modifier: Modifier
) {
    val listState = remember(listKey, all) {
        val saved = savedAt?.let { positions[it] }
        if (saved != null) {
            LazyListState(saved.index, saved.offset)
        } else {
            LazyListState((channels.indexOfFirst { it.stableId == currentId } - 1).coerceAtLeast(0))
        }
    }
    DisposableEffect(listState, savedAt) {
        onDispose {
            if (savedAt != null) positions[savedAt] = ListPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    val latest by rememberUpdatedState(channels)
    var followed by remember { mutableStateOf(currentId) }
    LaunchedEffect(currentId) {
        if (currentId == followed) return@LaunchedEffect
        followed = currentId
        val index = latest.indexOfFirst { it.stableId == currentId }
        if (index >= 0 && !listState.inSight(index)) {
            listState.animateScrollToItem((index - 1).coerceAtLeast(0))
        }
    }

    // Only ticks while there is a guide to read: without one the list never recomposes for the time.
    val now = if (guide != null && guide.channelCount > 0) rememberMinuteClock() else 0L
    val digits = remember(all) { (all.maxOfOrNull { it.number } ?: 0).toString().length }
    val names = remember(channels, heading) { withoutSharedStart(channels.map { it.name }, heading) }
    val shower = rememberNameShower(heading)

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(start = 8.dp, top = 4.dp, end = 8.dp, bottom = 4.dp)
    ) {
        itemsIndexed(channels, key = { _, channel -> channel.stableId }) { index, channel ->
            val programme = remember(guide, channel, now) {
                if (now == 0L) null else guide?.nowAndNext(channel, now)?.now?.title
            }
            val name = names.getOrElse(index) { channel.name }
            val shown = remember(name, shower) { shower.show(name) }
            TouchChannelRow(
                channel = channel,
                name = shown.text,
                badge = shown.badge,
                isCurrent = channel.stableId == currentId,
                playing = playing,
                isFavorite = channel.stableId in favorites,
                programme = programme,
                digits = digits,
                onClick = { onSelect(channel) },
                onLongClick = { onToggleFavorite(channel) }
            )
        }
    }
}

/**
 * Whether row [index] is on screen, before the list's trailing content padding.
 */
private fun LazyListState.inSight(index: Int): Boolean {
    val info = layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return row.offset < info.viewportEndOffset - info.afterContentPadding
}

/**
 * One channel: number, logo and name, with what is on now under the name when the guide has it. The
 * selected channel has a lighter background; the playing channel says "Playing"; a favorite has ★.
 * A tap watches it; pressing on it for a moment adds it to the favorites or takes it out.
 * [name]: the channel's name as the list shows it, without what its category's name already says;
 * [badge]: the provider's label
 * before it ("MA"), when the category does not say it. A long name goes on to a second line rather
 * than being cut: what tells "Quraan Mahir Al Muaiqly" from "Quraan Saad Al Ghamdi" is at its end.
 * Nothing in the list slides: the channel playing's whole name is in the heading above it, and a
 * line moving at the edge of the eye while watching draws it away from the picture.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TouchChannelRow(
    channel: Channel,
    name: String,
    badge: String?,
    isCurrent: Boolean,
    playing: Boolean,
    isFavorite: Boolean,
    programme: String?,
    digits: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val density = LocalDensity.current
    val logo = channel.logoUrl
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TouchSize.row)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isCurrent) FluxSurfaceVariant else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (isFavorite) "Remove from favorites" else "Add to favorites"
            )
            .padding(horizontal = 8.dp, vertical = TouchSize.rowPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Every row keeps the slot, so the numbers line up. U+FE0E: the plain sign, never an emoji.
        Box(Modifier.width(with(density) { TouchSize.rowMarkerSlot.toDp() }), contentAlignment = Alignment.CenterStart) {
            if (isCurrent) {
                BasicText("▶︎", style = TextStyle(color = FluxAccent, fontSize = TouchSize.rowMarker))
            }
        }
        BasicText(
            channel.number.toString(),
            modifier = Modifier.width(with(density) { (digits * TouchSize.rowNumberDigit + TouchSize.rowNumberGap).sp.toDp() }),
            maxLines = 1,
            style = TextStyle(
                color = if (isCurrent) FluxAccent else FluxOnSurface,
                fontSize = TouchSize.rowNumber,
                fontWeight = FontWeight.Bold
            )
        )
        if (!logo.isNullOrBlank()) {
            NetworkImage(model = logo, modifier = Modifier.size(TouchSize.rowLogo))
            Spacer(Modifier.width(10.dp))
        }
        if (badge != null) {
            TagBadge(badge, fontSize = TouchSize.rowBadge)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            InTextDirection(name) {
                BasicText(
                    name,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = FluxOnSurface,
                        fontSize = TouchSize.rowName,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                    )
                )
            }
            if (!programme.isNullOrBlank()) {
                InTextDirection(programme) {
                    BasicText(
                        programme,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = FluxMuted, fontSize = TouchSize.rowProgramme)
                    )
                }
            }
        }
        if (isCurrent && playing) {
            Spacer(Modifier.width(8.dp))
            BasicText(
                "Playing",
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(FluxAccent)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                maxLines = 1,
                style = TextStyle(color = OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            )
        }
        if (isFavorite) {
            Spacer(Modifier.width(8.dp))
            BasicText("★", style = TextStyle(color = FluxWarning, fontSize = TouchSize.rowStar))
        }
    }
}

/** Playlists, Movies or Series, leading the list of the categories: outlined in the accent colour, with its icon. */
@Composable
private fun LibraryChip(label: String, icon: Painter, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(TouchSize.chip / 2)
    Row(
        modifier
            .heightIn(min = TouchSize.chip)
            .clip(shape)
            .border(2.dp, FluxAccent, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(icon, contentDescription = null, modifier = Modifier.size(TouchSize.chipIcon), colorFilter = ColorFilter.tint(FluxAccent))
        Spacer(Modifier.width(6.dp))
        BasicText(label, style = TextStyle(color = FluxOnSurface, fontSize = TouchSize.chipText, fontWeight = FontWeight.SemiBold))
    }
}

/**
 * **Find a channel**, with ✕ to empty it once something is typed. [onClose]: a field the Find chip
 * opened (MotionTV), whose ✕ is always there and closes it. [height], [textSize], [iconSize]: as the
 * chips beside or under it ([TouchSize]); [focusRequester]: to give it the keyboard as it opens.
 */
@Composable
internal fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier,
    height: Dp = 48.dp,
    textSize: TextUnit = 17.sp,
    iconSize: Dp = 22.dp,
    focusRequester: FocusRequester? = null,
    onClose: (() -> Unit)? = null,
    placeholder: String = "Find a channel"
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(height / 2)
    // A field that goes while it has the keyboard (the phone turned, the list closed) may never hear
    // that it lost the focus; left set, "searching" would keep the card hidden and Back busy.
    val focusChange by rememberUpdatedState(onFocusChange)
    DisposableEffect(Unit) { onDispose { focusChange(false) } }
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.take(40)) },
        singleLine = true,
        textStyle = TextStyle(color = FluxOnSurface, fontSize = textSize),
        cursorBrush = SolidColor(FluxAccent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = modifier
            .then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester))
            .onFocusChanged {
                focused = it.isFocused
                onFocusChange(it.isFocused)
            }
            .clip(shape)
            .background(FluxSurface)
            .border(2.dp, if (focused) FluxAccent else FluxSurfaceVariant, shape),
        decorationBox = { field ->
            Row(
                Modifier.heightIn(min = height).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Glyph(Icons.Filled.Search, FluxMuted, iconSize)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        BasicText(placeholder, style = TextStyle(color = FluxMuted, fontSize = textSize))
                    }
                    field()
                }
                if (onClose != null) {
                    // Back to the categories, with nothing left typed.
                    RoundButton("Close the search", onClick = onClose, size = height - 8.dp, background = Color.Transparent) {
                        Glyph(Icons.Filled.Close, FluxOnSurface, iconSize)
                    }
                } else if (value.isNotEmpty()) {
                    RoundButton("Clear", onClick = { onValueChange("") }, size = 40.dp, background = Color.Transparent) {
                        Glyph(Icons.Filled.Close, FluxMuted, 20.dp)
                    }
                }
            }
        }
    )
}

/**
 * The channel playing: number, logo, name, and what is on now and next when the programme guide has
 * it, with a thin bar under Now for how much of it has gone. Without a guide, its category.
 *
 * The name is what is read first, the largest and brightest; it goes on to a second line rather than
 * being cut, without what its category already says ("|MA|" under "ARAB| MOROCCO"). The number, for
 * zapping, is smaller beside it. The programme on now, when too long for its line, slides to show
 * its end ([slidesWhenCut]): the list under the heading keeps still. [showFavoriteIndicator] hides
 * the decorative star when an adjacent Favorite button already provides that state and action.
 */
@Composable
private fun NowPlaying(
    channel: Channel,
    guide: Guide,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    showFavoriteIndicator: Boolean = true
) {
    val now = rememberMinuteClock()
    val nowNext = remember(guide, channel, now) { guide.nowAndNext(channel, now) }
    val timeFormat = rememberTimeFormat()
    val logo = channel.logoUrl
    val group = channel.group
    val name = rememberShownName(channel.name, group)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            channel.number.toString(),
            style = TextStyle(color = FluxAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        )
        Spacer(Modifier.width(12.dp))
        if (!logo.isNullOrBlank()) {
            NetworkImage(model = logo, modifier = Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (name.badge != null) {
                    TagBadge(name.badge, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                }
                InTextDirection(name.text, Modifier.weight(1f, fill = false)) {
                    BasicText(
                        name.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
                    )
                }
                if (showFavoriteIndicator && isFavorite) {
                    Spacer(Modifier.width(6.dp))
                    BasicText("★", style = TextStyle(color = FluxWarning, fontSize = 18.sp))
                }
            }
            val on = nowNext?.now
            val next = nowNext?.next
            if (on == null && next == null && !group.isNullOrBlank()) {
                CategoryLine(group)
            }
            if (on != null) {
                ProgrammeRow("Now", on.title, "${timeFormat.format(Date(on.startMs))} – ${timeFormat.format(Date(on.endMs))}", current = true)
                val length = (on.endMs - on.startMs).coerceAtLeast(1L)
                ProgrammeBar(((now - on.startMs).toFloat() / length).coerceIn(0f, 1f))
            }
            if (next != null) {
                ProgrammeRow("Next", next.title, timeFormat.format(Date(next.startMs)), current = false)
            }
        }
    }
}

private val ProgrammeLabelWidth = 48.sp

@Composable
private fun ProgrammeRow(label: String, title: String, time: String, current: Boolean) {
    val density = LocalDensity.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            label,
            modifier = Modifier.width(with(density) { ProgrammeLabelWidth.toDp() }),
            style = TextStyle(color = if (current) FluxAccent else FluxMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(
            title,
            // What is on now, too long for its line, slides to its end: the list under it keeps still.
            modifier = Modifier.weight(1f, fill = false).slidesWhenCut(current),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = 16.sp, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
        )
        Spacer(Modifier.width(8.dp))
        BasicText(time, maxLines = 1, style = TextStyle(color = FluxMuted, fontSize = 14.sp))
    }
}

/**
 * The category of the channel playing, under its name when the guide has nothing: the provider's
 * label on a badge ("ARAB"), then the rest of it ("Morocco المغرب").
 */
@Composable
private fun CategoryLine(group: String) {
    val shown = rememberShownName(group, null)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (shown.badge != null) {
            TagBadge(shown.badge, fontSize = 11.sp)
            Spacer(Modifier.width(6.dp))
        }
        BasicText(shown.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = FluxMuted, fontSize = 15.sp))
    }
}

@Composable
private fun ProgrammeBar(fraction: Float) {
    val density = LocalDensity.current
    Box(
        Modifier
            .padding(start = with(density) { ProgrammeLabelWidth.toDp() }, top = 3.dp, bottom = 4.dp)
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0x33FFFFFF))
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(FluxAccent))
    }
}

/** Sideways, after a channel change: the channel playing at the bottom, the time at the top right. */
@Composable
private fun LandscapeBanner(channel: Channel, guide: Guide, isFavorite: Boolean) {
    Box(Modifier.fillMaxSize().overscan()) {
        ClockPill(Modifier.align(Alignment.TopEnd))
        NowPlaying(
            channel,
            guide,
            isFavorite,
            Modifier
                .align(Alignment.BottomStart)
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Scrim)
                .padding(horizontal = 18.dp, vertical = 12.dp)
        )
    }
}

/** Sideways split view: the playing channel and player-only controls, below the picture. */
@Composable
private fun LandscapePlayerStrip(
    channel: Channel?,
    isFavorite: Boolean,
    paused: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onFavorite: () -> Unit,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shown = channel?.let { rememberShownName(it.name, it.group) }
    Row(
        modifier
            .heightIn(min = 72.dp * LocalTextScale.current)
            .background(PanelBackground)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Column(Modifier.weight(1f).padding(end = 4.dp)) {
            BasicText("Now playing", style = TextStyle(color = FluxMuted, fontSize = 12.sp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channel != null) {
                    BasicText(
                        channel.number.toString(),
                        style = TextStyle(color = FluxAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                if (shown?.badge != null) {
                    TagBadge(shown.badge, fontSize = 11.sp)
                    Spacer(Modifier.width(6.dp))
                }
                BasicText(
                    shown?.text ?: "No channel",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxOnSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                )
            }
            if (!channel?.group.isNullOrBlank()) {
                BasicText(
                    channel?.group.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxMuted, fontSize = 11.sp)
                )
            }
        }
        RoundButton("Previous channel", onClick = onPrevious, size = 40.dp) {
            Glyph(Icons.AutoMirrored.Filled.KeyboardArrowLeft, FluxOnSurface, 26.dp)
        }
        RoundButton(if (paused) "Play" else "Pause", onClick = onPlayPause, size = 44.dp) {
            if (paused) {
                Glyph(Icons.Filled.PlayArrow, FluxOnSurface, 28.dp)
            } else {
                Canvas(Modifier.size(24.dp)) { drawPause(FluxOnSurface, centerY = 0.5f, height = 0.7f) }
            }
        }
        RoundButton("Next channel", onClick = onNext, size = 40.dp) {
            Glyph(Icons.AutoMirrored.Filled.KeyboardArrowRight, FluxOnSurface, 26.dp)
        }
        FavoriteButton(isFavorite, size = 40.dp, onClick = onFavorite)
        RoundButton("Full screen", onClick = onFullscreen, size = 40.dp) {
            FullscreenGlyph(leave = false, color = FluxOnSurface, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * Sideways, after a tap on the picture: Previous, Channels and Next in the middle, the channel
 * playing at the bottom with its favorite star, and Settings and leaving full screen at the top,
 * after MotionTV's ⌄, which makes the picture small ([onMinimize]; null where there is none).
 * [onPause]: Pause, between Previous and Channels, while the channel plays.
 * MotionTV names under Previous and Next the channel each goes to ([steps]), and offers the channel
 * watched before ([back]) beside the clock.
 * A tap on the picture, or a few seconds untouched, hides them.
 */
@Composable
private fun LandscapeControls(
    channel: Channel?,
    guide: Guide,
    isFavorite: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit,
    onFavorite: () -> Unit,
    onSettings: () -> Unit,
    onLeaveFullscreen: () -> Unit,
    onMinimize: (() -> Unit)?,
    onPause: (() -> Unit)? = null,
    steps: ChannelSteps = ChannelSteps.NONE,
    back: Channel? = null,
    onBack: () -> Unit = {}
) {
    val previousName = shownNameOf(steps.previous)
    val nextName = shownNameOf(steps.next)
    // No touch handling of its own: a tap between the buttons reaches the picture, which hides them.
    Box(Modifier.fillMaxSize().background(Color(0x8C000000)).overscan()) {
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onMinimize != null) {
                RoundButton("Make the picture small", onClick = onMinimize) {
                    Glyph(Icons.Filled.KeyboardArrowDown, FluxOnSurface, 32.dp)
                }
                Spacer(Modifier.width(12.dp))
            }
            RoundButton("Leave full screen", onClick = onLeaveFullscreen) {
                FullscreenGlyph(leave = true, color = FluxOnSurface, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            if (back != null) {
                BackToButton(back, onClick = onBack, modifier = Modifier.widthIn(max = 280.dp))
                Spacer(Modifier.width(12.dp))
            }
            ClockPill()
            Spacer(Modifier.width(12.dp))
            RoundButton("Settings", onClick = onSettings) { Glyph(Icons.Filled.Settings, FluxOnSurface, 24.dp) }
        }
        // MotionTV: the channel Previous and Next go to, under each, with room kept under the others.
        val captions = BuildConfig.NAMED_CHANNEL_BUTTONS
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Captioned(captions, previousName) {
                RoundButton(
                    previousName?.let { "Previous channel, $it" } ?: "Previous channel",
                    onClick = onPrevious,
                    size = TouchSize.sideChannelButton
                ) {
                    Glyph(Icons.AutoMirrored.Filled.KeyboardArrowLeft, FluxOnSurface, TouchSize.sideChannelGlyph)
                }
            }
            if (onPause != null) {
                Captioned(captions, null) {
                    RoundButton("Pause", onClick = onPause, size = TouchSize.sideChannelButton) {
                        Canvas(Modifier.size(TouchSize.sidePauseGlyph)) { drawPause(FluxOnSurface, centerY = 0.5f, height = 0.7f) }
                    }
                }
            }
            Captioned(captions, null) {
                PillButton(
                    "Channels",
                    Icons.AutoMirrored.Filled.List,
                    primary = true,
                    height = TouchSize.sideChannels,
                    textSize = TouchSize.sideChannelsText,
                    iconSize = TouchSize.sideChannelsIcon,
                    onClick = onChannels
                )
            }
            Captioned(captions, nextName) {
                RoundButton(
                    nextName?.let { "Next channel, $it" } ?: "Next channel",
                    onClick = onNext,
                    size = TouchSize.sideChannelButton
                ) {
                    Glyph(Icons.AutoMirrored.Filled.KeyboardArrowRight, FluxOnSurface, TouchSize.sideChannelGlyph)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channel != null) {
                    NowPlaying(
                        channel,
                        guide,
                        isFavorite,
                        Modifier.weight(1f, fill = false).widthIn(max = 560.dp),
                        showFavoriteIndicator = false
                    )
                    Spacer(Modifier.width(16.dp))
                    FavoriteButton(isFavorite, size = TouchSize.sideFavorite, onClick = onFavorite)
                }
            }
            Spacer(Modifier.height(6.dp))
            BasicText(
                "Swipe up or down on the picture to change channel",
                style = TextStyle(color = FluxMuted, fontSize = 15.sp)
            )
        }
    }
}

/**
 * Upright, when the channel could not be brought back: the reconnecting screen in small, and Try
 * again. The channel is marked in the list right below, which is also where another is chosen. A
 * channel that is not on offers its way out first ([NotOnWayOut]).
 */
@Composable
private fun CompactRecovery(
    problem: PlaybackProblem,
    wayOut: NotOnWayOut?,
    onWayOut: (Channel) -> Unit,
    onRetry: () -> Unit
) {
    ReconnectingScreen(
        channel = null,
        problem = problem,
        compact = true,
        actions = {
            if (wayOut != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WayOutButton(wayOut, onWayOut)
                    PillButton("Try again", Icons.Filled.Refresh, onClick = onRetry)
                }
            } else {
                PillButton("Try again", Icons.Filled.Refresh, primary = true, onClick = onRetry)
            }
        }
    )
}

/** The way out of a channel that is not on, as a button: "Watch" or "Back to", the channel under it. */
@Composable
private fun WayOutButton(wayOut: NotOnWayOut, onWayOut: (Channel) -> Unit) {
    val name = rememberShownName(wayOut.channel.name, wayOut.channel.group).text
    PillButton(
        wayOut.verb,
        if (wayOut.kind == NotOnWayOut.Kind.BACK) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.Filled.PlayArrow,
        primary = true,
        details = listOf("${wayOut.channel.number} · ${isolatedText(name)}", isolatedText(name)),
        onClick = { onWayOut(wayOut.channel) }
    )
}

/**
 * Sideways, when the channel could not be brought back (REQ-REC-005): the reconnecting screen,
 * with buttons under it, as a touch screen has no remote keys to try again or change channel with.
 */
@Composable
private fun RecoveryCard(
    channel: Channel?,
    problem: PlaybackProblem,
    hint: String,
    wayOut: NotOnWayOut?,
    onWayOut: (Channel) -> Unit,
    onRetry: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChannels: () -> Unit
) {
    ReconnectingScreen(
        channel = channel,
        problem = problem,
        hint = hint,
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (wayOut != null) {
                    // A channel that is not on: its one way out first, and fewer buttons beside it.
                    WayOutButton(wayOut, onWayOut)
                    PillButton("Try again", Icons.Filled.Refresh, onClick = onRetry)
                } else {
                    PillButton("Try again", Icons.Filled.Refresh, primary = true, onClick = onRetry)
                    PillButton("Previous", Icons.AutoMirrored.Filled.KeyboardArrowLeft, onClick = onPrevious)
                    PillButton("Next", Icons.AutoMirrored.Filled.KeyboardArrowRight, iconAtEnd = true, onClick = onNext)
                }
                PillButton("Channels", Icons.AutoMirrored.Filled.List, onClick = onChannels)
            }
        }
    )
}

/** No channels to show yet: why, in words, and the way to Settings, where a playlist is added. */
@Composable
private fun NoChannels(state: UiState, onSettings: () -> Unit, modifier: Modifier) {
    if (state.isRefreshing) {
        Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            LoadProgressBlock(state.loadProgress, fallback = "Loading channels…", titleSize = 24.sp, countSize = 18.sp, dotSize = 9.dp)
            Spacer(Modifier.height(10.dp))
            BasicText(
                "The first time can take a few minutes. TV starts on its own when they arrive.",
                style = TextStyle(color = FluxMuted, fontSize = 16.sp, textAlign = TextAlign.Center)
            )
            Spacer(Modifier.height(18.dp))
            PillButton("Settings", Icons.Filled.Settings, primary = true, onClick = onSettings)
        }
        return
    }
    val (title, detail) = when {
        state.firstLoadFailed -> "Can't load the channels" to
            "${AppName} keeps trying, and TV starts on its own when they arrive. If this lasts, check the " +
            "internet connection and the playlist address in Settings."
        else -> "No channels yet" to "Open Settings to add your playlist."
    }
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            title,
            style = TextStyle(color = FluxOnSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        )
        Spacer(Modifier.height(10.dp))
        BasicText(detail, style = TextStyle(color = FluxMuted, fontSize = 16.sp, textAlign = TextAlign.Center))
        Spacer(Modifier.height(18.dp))
        PillButton("Settings", Icons.Filled.Settings, primary = true, onClick = onSettings)
    }
}

/**
 * A short message at the top, such as a favorite added. No moving dots: those mean "wait", and these
 * messages are done when they show (the stream's notices are [StreamNoticeCard]).
 */
@Composable
private fun StatusPill(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Scrim)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        BasicText(message, style = TextStyle(color = FluxOnSurface, fontSize = 16.sp, textAlign = TextAlign.Center))
    }
}

@Composable
private fun ClockPill(modifier: Modifier = Modifier) {
    val now = rememberMinuteClock()
    val timeFormat = rememberTimeFormat()
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Scrim).padding(horizontal = 14.dp, vertical = 6.dp)) {
        BasicText(
            timeFormat.format(Date(now)),
            style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        )
    }
}

/** The star of the channel playing: gold when it is a favorite. What changed is also said in words. */
@Composable
private fun FavoriteButton(isFavorite: Boolean, size: Dp = 48.dp, onClick: () -> Unit) {
    RoundButton(if (isFavorite) "Remove from favorites" else "Add to favorites", onClick = onClick, size = size) {
        Glyph(Icons.Filled.Star, if (isFavorite) FluxWarning else FluxMuted, 26.dp * (size / 48.dp))
    }
}

@Composable
private fun RoundButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    background: Color = FluxSurfaceVariant,
    content: @Composable () -> Unit
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { content() }
}

/**
 * A button with a label and an optional icon before or after it ([iconAtEnd]). [height], [textSize]
 * and [iconSize] can be adjusted for the larger phone controls ([TouchSize]); [details], when set,
 * shows a smaller second line under the label.
 */
@Composable
private fun PillButton(
    label: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    iconAtEnd: Boolean = false,
    primary: Boolean = false,
    height: Dp = 48.dp,
    textSize: Float = PILL_TEXT_SP,
    iconSize: Dp = 24.dp,
    details: List<String> = emptyList(),
    onClick: () -> Unit
) {
    val color = if (primary) OnAccent else FluxOnSurface
    val style = TextStyle(color = color, fontSize = textSize.sp, fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    // With a line under the label, the text has a little more of the width: the arrow's own margin
    // is gap enough beside it.
    val named = details.isNotEmpty()
    val gap = if (named) 0.dp else 6.dp
    BoxWithConstraints(
        modifier
            .heightIn(min = height)
            .clip(RoundedCornerShape(height / 2))
            .background(if (primary) FluxAccent else FluxSurfaceVariant)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = if (named) 12.dp else 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        // On a narrow phone, or with the phone's text set large, a label that would not fit whole
        // ("Previo…") is drawn smaller until it does. Never below PILL_MIN_TEXT_SP at normal text
        // size, though: past that it is cut short after all. Measured step by step, as Android 14
        // and later enlarge small text more than large text.
        val bounded = constraints.hasBoundedWidth
        val room = constraints.maxWidth - if (icon != null) with(density) { (iconSize + gap).roundToPx() } else 0
        val fontSize = remember(label, measurer, room, textSize) {
            val smallest = PILL_MIN_TEXT_SP / density.fontScale
            fun width(sp: Float) = measurer.measure(label, style.copy(fontSize = sp.sp), maxLines = 1, softWrap = false).size.width
            var sp = textSize
            while (bounded && sp > smallest && width(sp) > room) sp = maxOf(smallest, sp * 0.95f)
            sp
        }
        val detailStyle = TextStyle(color = if (primary) OnAccent else FluxMuted, fontSize = PILL_DETAIL_SP.sp)
        val detail: Pair<String, Float>? = remember(details, measurer, room) {
            val smallest = PILL_MIN_DETAIL_SP / density.fontScale
            fun fits(text: String, sp: Float) = !bounded ||
                measurer.measure(text, detailStyle.copy(fontSize = sp.sp), maxLines = 1, softWrap = false).size.width <= room
            // Larger text before the longer form: the number goes before the line gets smaller.
            fun fitted(): Pair<String, Float> {
                var sp = PILL_DETAIL_SP
                while (sp > smallest) {
                    details.firstOrNull { fits(it, sp) }?.let { return it to sp }
                    sp = maxOf(smallest, sp * 0.95f)
                }
                return (details.firstOrNull { fits(it, smallest) } ?: details.last()) to smallest
            }
            if (details.isEmpty()) null else fitted()
        }
        val textWidth = if (bounded) Modifier.widthIn(max = with(density) { room.coerceAtLeast(0).toDp() }) else Modifier
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null && !iconAtEnd) {
                Glyph(icon, color, iconSize)
                Spacer(Modifier.width(gap))
            }
            if (detail == null) {
                BasicText(
                    label,
                    textWidth,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = style.copy(fontSize = fontSize.sp)
                )
            } else {
                Column(textWidth, horizontalAlignment = if (iconAtEnd) Alignment.End else Alignment.Start) {
                    BasicText(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style.copy(fontSize = fontSize.sp))
                    BasicText(
                        detail.first,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = detailStyle.copy(fontSize = detail.second.sp)
                    )
                }
            }
            if (icon != null && iconAtEnd) {
                Spacer(Modifier.width(gap))
                Glyph(icon, color, iconSize)
            }
        }
    }
}

/** A pill button's label size, and the smallest it is made to fit its button (at normal text size). */
private const val PILL_TEXT_SP = 17f
private const val PILL_MIN_TEXT_SP = 13f

/** The size of the line under a pill button's label ([PillButton]'s details), and the smallest it is made. */
private const val PILL_DETAIL_SP = 15f
private const val PILL_MIN_DETAIL_SP = 13f

@Composable
private fun Glyph(icon: ImageVector, tint: Color, size: Dp) {
    Image(icon, contentDescription = null, modifier = Modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

/** Where Previous and Next go from the channel playing ([stepFrom]), for their buttons to name. */
@Stable
private class ChannelSteps(val previous: Channel?, val next: Channel?) {
    companion object {
        val NONE = ChannelSteps(null, null)
    }
}

/**
 * The channels Previous and Next go to (MotionTV, [BuildConfig.NAMED_CHANNEL_BUTTONS]); none in
 * FluxTV, or with no other channel to go to. Worked out again only when the lineup or the channel
 * playing changes, not as the playback status does.
 */
@Composable
private fun rememberChannelSteps(state: UiState): ChannelSteps {
    if (!BuildConfig.NAMED_CHANNEL_BUTTONS) return ChannelSteps.NONE
    val currentId = state.currentChannel?.stableId
    return remember(state.channels, state.favorites, state.favoritesOnly, currentId) {
        val lineup = state.lineup
        if (lineup.size < 2) ChannelSteps.NONE
        else ChannelSteps(stepFrom(lineup, currentId, -1), stepFrom(lineup, currentId, 1))
    }
}

/** [channel]'s name as the list shows it (its provider's label left out, capitals tidied); null for none. */
@Composable
private fun shownNameOf(channel: Channel?): String? =
    channel?.let { rememberShownName(it.name, it.group).text }

/**
 * Sideways, a control of the middle row with [caption] under it (MotionTV names there the channel
 * Previous and Next go to); the others get the same room under them, empty, so that all the buttons
 * stay in line. As it was, with no caption, where [captions] is false (FluxTV). The caption is not
 * read out apart: the button's own description says it.
 */
@Composable
private fun Captioned(captions: Boolean, caption: String?, content: @Composable () -> Unit) {
    if (!captions) {
        content()
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(TouchSize.sideChannelButton), contentAlignment = Alignment.Center) { content() }
        Spacer(Modifier.height(6.dp))
        BasicText(
            caption?.let(::isolatedText).orEmpty(),
            modifier = Modifier.widthIn(max = 132.dp).clearAndSetSemantics { },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = FluxOnSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                shadow = Shadow(Color.Black, blurRadius = 6f)
            )
        )
    }
}

/**
 * MotionTV, on the picture: back to the channel watched before ([channel]), as ◀ and the remote's
 * last-channel key do on a TV ([AppViewModel.previousChannel], [BuildConfig.BACK_TO_LAST_CHANNEL]).
 * Once there it offers the channel just left, so that two taps go between two channels.
 */
@Composable
private fun BackToButton(channel: Channel, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = rememberShownName(channel.name, channel.group)
    Row(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Scrim)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Glyph(BackToGlyph, FluxOnSurface, 22.dp)
        Spacer(Modifier.width(6.dp))
        BasicText(
            "Back to ${isolatedText(name.text)}",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/**
 * A curved arrow turning back ([BackToButton]): Material's Undo, which the small icon set FluxTV uses
 * lacks. It turns the other way where text runs from right to left, as the arrows of Previous do.
 */
private val BackToGlyph: ImageVector by lazy {
    ImageVector.Builder("BackTo", 24.dp, 24.dp, 24f, 24f, autoMirror = true)
        .path(fill = SolidColor(Color.Black)) {
            moveTo(12.5f, 8f)
            curveToRelative(-2.65f, 0f, -5.05f, 0.99f, -6.9f, 2.6f)
            lineTo(2f, 7f)
            verticalLineToRelative(9f)
            horizontalLineToRelative(9f)
            lineToRelative(-3.62f, -3.62f)
            curveToRelative(1.39f, -1.16f, 3.16f, -1.88f, 5.12f, -1.88f)
            curveToRelative(3.54f, 0f, 6.55f, 2.31f, 7.6f, 5.5f)
            lineToRelative(2.37f, -0.78f)
            curveTo(21.08f, 11.03f, 17.15f, 8f, 12.5f, 8f)
            close()
        }
        .build()
}

/**
 * The full-screen sign, four corners: pointing out to go full screen, in to leave it. Drawn here, as
 * the small icon set FluxTV uses has none.
 */
@Composable
private fun FullscreenGlyph(leave: Boolean, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val side = size.minDimension
        val stroke = side * 0.13f
        val edge = stroke / 2f
        fun corner(x: Float, y: Float, dx: Float, dy: Float, arm: Float) {
            drawLine(color, Offset(x, y), Offset(x + dx * arm, y), stroke, StrokeCap.Square)
            drawLine(color, Offset(x, y), Offset(x, y + dy * arm), stroke, StrokeCap.Square)
        }
        if (!leave) {
            val arm = side * 0.36f
            corner(edge, edge, 1f, 1f, arm)
            corner(side - edge, edge, -1f, 1f, arm)
            corner(edge, side - edge, 1f, -1f, arm)
            corner(side - edge, side - edge, -1f, -1f, arm)
        } else {
            // Shorter arms, with the corners kept apart in the middle: with the arms above, they met
            // there and the sign read as a plus, as if the button added something.
            val arm = side * 0.22f
            val inner = side * 0.28f
            corner(inner, inner, -1f, -1f, arm)
            corner(side - inner, inner, 1f, -1f, arm)
            corner(inner, side - inner, -1f, 1f, arm)
            corner(side - inner, side - inner, 1f, 1f, arm)
        }
    }
}
