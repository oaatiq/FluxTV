package com.fluxtv.app

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import com.fluxtv.app.playback.PlaybackPhase
import com.fluxtv.app.ui.AppMode
import com.fluxtv.app.ui.AppViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Rect as ComposeRect

/**
 * Picture-in-picture, on a phone or tablet with MotionTV: leaving it while a channel plays (Home, the
 * recent apps, another app) shrinks the picture into a small window over the other apps, where the
 * channel plays on. The window has Previous and Next for the channels, and Play once Android has
 * paused the channel for another app's sound. A tap on it brings MotionTV back; closing it stops the
 * channel, as leaving always did.
 *
 * MotionTV only (BuildConfig.PICTURE_IN_PICTURE: its manifest declares the window), never on a TV,
 * and on Android 8 and newer where the device has the window (Android Go devices may not, and the
 * person can turn it off for the app in Android's settings): [create] returns null everywhere else,
 * and leaving stops the channel as before. Android 12 and newer go into the window by themselves as
 * the person leaves, the picture shrinking from where it was (auto-enter); Android 8 to 11 are asked
 * to, from [onUserLeaveHint].
 *
 * Only a channel that plays, starts or reconnects goes into the window: not Settings, not a channel
 * given up on or paused by Android. The window takes the picture's shape. For playback, the window
 * is FluxTV on screen (AppViewModel.onActivityPause, onPictureInPictureShown).
 */
class PictureInPicture private constructor(
    private val activity: ComponentActivity,
    private val viewModel: AppViewModel
) {

    /** What the window is made of: whether leaving now goes into it, its shape, and its buttons. */
    private data class Window(
        val wanted: Boolean,
        val aspect: Rational,
        val sourceHint: Rect?,
        val zapping: Boolean,
        val play: Boolean,
        val title: String?
    )

    /** What the window needs to know of Easy Mode and of the channel. */
    private data class Watching(val wanted: Boolean, val zapping: Boolean, val play: Boolean, val title: String?)

    /**
     * Where the picture is in the activity's window, as Easy Mode last laid it out on the full screen:
     * Android shrinks the window from there.
     */
    private val pictureBounds = MutableStateFlow<Rect?>(null)

    /** The window as Android last accepted it, and whether leaving now goes into it. */
    private var params: PictureInPictureParams? = null
    private var wanted = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Only from the window's own buttons, while it is up.
            if (intent.action != ACTION_CONTROL || !activity.isInPictureInPictureMode) return
            when (intent.getIntExtra(EXTRA_CONTROL, 0)) {
                CONTROL_PREVIOUS -> viewModel.channelDown()
                CONTROL_NEXT -> viewModel.channelUp()
                CONTROL_PLAY -> viewModel.resumePlayback()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun start() {
        // The window's buttons reach only MotionTV itself (package-scoped intents, not exported).
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(ACTION_CONTROL), ContextCompat.RECEIVER_NOT_EXPORTED)
        activity.addOnPictureInPictureModeChangedListener { info ->
            viewModel.onPictureInPictureChanged(info.isInPictureInPictureMode)
        }
        activity.lifecycleScope.launch {
            val watching = combine(
                viewModel.uiState,
                // Paused by Android or by the Viewer: nothing playing to keep in sight.
                combine(viewModel.controller.pausedBySystem, viewModel.controller.pausedByViewer) { a, b -> a || b },
                viewModel.updates
            ) { state, paused, updates ->
                val channel = state.currentChannel
                val phase = state.playback.phase
                Watching(
                    wanted = state.mode == AppMode.EASY && channel != null && !paused &&
                        !updates.updatingOnScreen && phase in GOES_SMALL,
                    zapping = state.channels.size > 1,
                    play = paused && channel != null,
                    title = channel?.name
                )
            }.distinctUntilChanged()
            combine(watching, videoAspect(), pictureBounds) { w, aspect, bounds ->
                val ratio = rationalOf(aspect)
                Window(w.wanted, ratio, hintFor(bounds, ratio), w.zapping, w.play, w.title)
            }.distinctUntilChanged().collect { update(it) }
        }
    }

    /** Easy Mode's picture, laid out at [bounds] in the activity's window (full screen only). */
    fun setPictureBounds(bounds: ComposeRect) {
        pictureBounds.value = Rect(
            bounds.left.roundToInt(),
            bounds.top.roundToInt(),
            bounds.right.roundToInt(),
            bounds.bottom.roundToInt()
        )
    }

    /**
     * The person is leaving MotionTV. Android 12 and newer go into the window by themselves when it
     * is wanted (auto-enter, set with the window); Android 8 to 11 are asked to here.
     */
    fun onUserLeaveHint() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        val window = params ?: return
        if (!wanted) return
        try {
            activity.enterPictureInPictureMode(window)
        } catch (e: IllegalStateException) {
            // Not resumed any more, or Android has no window for MotionTV after all: it leaves as before.
        } catch (e: IllegalArgumentException) {
        }
    }

    fun release() {
        runCatching { activity.unregisterReceiver(receiver) }
    }

    /**
     * Hands Android the window as it stands, so that leaving goes straight into it. A shape this
     * device does not take falls back to 16:9, which every device takes.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    private fun update(window: Window) {
        wanted = window.wanted
        params = null
        for (candidate in listOf(window, window.copy(aspect = WIDE, sourceHint = null))) {
            val built = paramsOf(candidate)
            try {
                activity.setPictureInPictureParams(built)
                params = built
                return
            } catch (e: IllegalArgumentException) {
                // A shape out of this device's range: try the usual one.
            } catch (e: IllegalStateException) {
                // Android has no window for MotionTV (any more): leaving stops the channel as before.
                return
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun paramsOf(window: Window): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(window.aspect)
            .setSourceRectHint(window.sourceHint)
            .setActions(actionsOf(window))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(window.wanted)
            // A picture: scaled as the window is resized, not cross-faded.
            builder.setSeamlessResizeEnabled(false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) builder.setTitle(window.title)
        return builder.build()
    }

    /** Previous, Play (only once Android paused the channel) and Next; Android shows them on the window. */
    @RequiresApi(Build.VERSION_CODES.O)
    private fun actionsOf(window: Window): List<RemoteAction> = buildList {
        if (window.zapping) add(action(CONTROL_PREVIOUS, R.drawable.ic_pip_previous, "Previous channel"))
        if (window.play) add(action(CONTROL_PLAY, R.drawable.ic_pip_play, "Play"))
        if (window.zapping) add(action(CONTROL_NEXT, R.drawable.ic_pip_next, "Next channel"))
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun action(control: Int, icon: Int, title: String): RemoteAction = RemoteAction(
        Icon.createWithResource(activity, icon),
        title,
        title,
        PendingIntent.getBroadcast(
            activity,
            control,
            Intent(ACTION_CONTROL).setPackage(activity.packageName).putExtra(EXTRA_CONTROL, control),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    )

    /**
     * The shape of the picture as shown (an anamorphic SD channel is wider than its pixels), kept
     * from one channel to the next while a new one has no picture yet, and 16:9 before any.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun videoAspect(): Flow<Float> = viewModel.controller.activePlayer
        .flatMapLatest { player -> if (player == null) flowOf(0f) else aspectOf(player) }
        .filter { it > 0f }
        .onStart { emit(16f / 9f) }
        .distinctUntilChanged()

    private fun aspectOf(player: Player): Flow<Float> = callbackFlow {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                trySend(aspectOf(videoSize))
            }
        }
        trySend(aspectOf(player.videoSize))
        player.addListener(listener)
        awaitClose { player.removeListener(listener) }
    }

    private fun aspectOf(size: VideoSize): Float =
        if (size.width <= 0 || size.height <= 0) 0f else size.width * size.pixelWidthHeightRatio / size.height

    companion object {
        private const val ACTION_CONTROL = "com.fluxtv.app.action.PICTURE_IN_PICTURE_CONTROL"
        private const val EXTRA_CONTROL = "control"
        private const val CONTROL_PREVIOUS = 1
        private const val CONTROL_NEXT = 2
        private const val CONTROL_PLAY = 3

        /** The phases of a channel that is worth a window: playing, starting, or reconnecting by itself. */
        private val GOES_SMALL = setOf(
            PlaybackPhase.PREPARING,
            PlaybackPhase.PLAYING,
            PlaybackPhase.BUFFERING,
            PlaybackPhase.RECOVERING
        )

        /** Android takes windows up to 2.39:1 wide or tall; a picture outside that is fitted into this. */
        private const val MAX_ASPECT = 2.38f
        private const val MIN_ASPECT = 0.42f
        private val WIDE = Rational(16, 9)

        /**
         * The window for [activity], or null where there is none: FluxTV, a TV ([touchUi] false),
         * Android 7, or a device without picture-in-picture.
         */
        fun create(activity: ComponentActivity, viewModel: AppViewModel, touchUi: Boolean): PictureInPicture? {
            if (!BuildConfig.PICTURE_IN_PICTURE || !touchUi) return null
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
            if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return null
            return PictureInPicture(activity, viewModel).also { it.start() }
        }

        private fun rationalOf(aspect: Float): Rational =
            Rational((aspect.coerceIn(MIN_ASPECT, MAX_ASPECT) * 1000).roundToInt(), 1000)

        /**
         * Where the picture is inside [bounds]: fitted in at [aspect] and centred, as the video view
         * shows it. Android shrinks the window from this part of the screen, so that the picture
         * itself goes into the window, not the bars around it. Null before Easy Mode is laid out.
         */
        private fun hintFor(bounds: Rect?, aspect: Rational): Rect? {
            if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return null
            val ratio = aspect.toFloat()
            return if (bounds.width() > bounds.height() * ratio) {
                val width = (bounds.height() * ratio).roundToInt()
                val left = bounds.left + (bounds.width() - width) / 2
                Rect(left, bounds.top, left + width, bounds.bottom)
            } else {
                val height = (bounds.width() / ratio).roundToInt()
                val top = bounds.top + (bounds.height() - height) / 2
                Rect(bounds.left, top, bounds.right, top + height)
            }
        }
    }
}
