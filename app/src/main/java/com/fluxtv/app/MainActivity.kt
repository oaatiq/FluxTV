package com.fluxtv.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.ui.geometry.Rect
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.fluxtv.app.data.model.DiagnosticsEvent
import com.fluxtv.app.playback.BootSteps
import com.fluxtv.app.playback.BootTimeline
import com.fluxtv.app.playback.FrameRateController
import com.fluxtv.app.playback.keepsPhoneScreenOn
import com.fluxtv.app.ui.AppMode
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.EasyOverlay
import com.fluxtv.app.ui.easymode.TvTextEntry
import com.fluxtv.app.ui.easymode.notOnWayOut
import com.fluxtv.app.ui.FluxApp
import com.fluxtv.app.ui.HeldZapPace
import com.fluxtv.app.ui.components.HeldArrowGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Single activity. It hosts Compose and owns the central remote-control handler so that each
 * physical button maps to one consistent action regardless of what is focused (§7, REQ-REM-001).
 * Volume and Home are never intercepted; a long-press of OK (or the MENU button) is the deliberate,
 * non-obvious gesture into the administrator area (REQ-CFG-001). A TV's own remote through HDMI-CEC
 * often sends neither (the TV keeps MENU for itself, and a hold can arrive as several short presses),
 * so Settings is also reached with the arrows and OK alone: ⚙ at the left of the channel list, and
 * OK on the screen shown while there are no channels.
 *
 * On a phone or tablet, Easy Mode is worked by touch instead: the screen turns with the phone (and
 * goes sideways with the full-screen button), the status bar shows while it is upright, and the
 * remote's handler keeps only the keys that mean nothing else, so a keyboard types into the search.
 * MotionTV there plays on in a picture-in-picture window when left ([PictureInPicture]).
 */
class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels {
        AppViewModel.factory(application as FluxTvApplication)
    }

    private lateinit var frameRateController: FrameRateController
    private var okDownTime = 0L

    /** A phone or tablet, worked by touch, rather than a TV and its remote. */
    private val touchUi: Boolean by lazy { !(application as FluxTvApplication).container.isTelevision }

    /** After the full-screen button, gives the turning back to the phone once it is held that way. */
    private var orientationRelease: OrientationEventListener? = null

    /**
     * The picture-in-picture window MotionTV plays on in when left on a phone or tablet; null wherever
     * there is none (FluxTV, a TV, Android 7, a device without it).
     */
    private var pictureInPicture: PictureInPicture? = null

    /**
     * In the picture-in-picture window now. Only asked where there is one: FluxTV and TVs never are,
     * and on Android 7 to 9 asking is a call to the system.
     */
    private val inPictureInPicture: Boolean
        get() = pictureInPicture != null && isInPictureInPictureMode

    /**
     * ⏭ ⏮ that reach a phone, a tablet or a car's Android computer through Android's media buttons
     * rather than as a key press on the screen (a car's steering wheel, headphones); none on a TV.
     */
    private var channelKeys: ChannelKeySession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BootSteps.mark(BootTimeline.Phase.ACTIVITY)
        // Drawn under the system bars, which are see-through with light icons over the black of the
        // screens (the layouts keep their buttons clear of them and of a camera cut-out). Android's
        // own way, on every version: Android 15 no longer takes bar colours from an app, and Google
        // Play warns of an app that still sets them.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        // A TV keeps its screen on while MotionTV is in front; a phone only while a channel plays
        // (keepsPhoneScreenOn, below).
        if (!touchUi) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (touchUi) {
            // Upright or sideways, as the phone is held (and as its rotation lock allows).
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            // The theme's full-screen flag would keep the status bar away upright, and stops the
            // window from making room for the keyboard on older Android versions.
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        applySystemBars()
        frameRateController = FrameRateController(this)
        if (intent?.getBooleanExtra(BootTrace.EXTRA_FROM_BOOT, false) == true) BootTrace.markLaunchedByBoot()
        if (savedInstanceState == null) noteStartedByWakeHelper(intent)

        val pip = PictureInPicture.create(this, viewModel, touchUi)
        pictureInPicture = pip
        val onPictureBounds: ((Rect) -> Unit)? = pip?.let { window -> { bounds: Rect -> window.setPictureBounds(bounds) } }
        setContent {
            FluxApp(
                viewModel,
                touchUi,
                onExit = ::finishAndRemoveTask,
                onFullscreen = ::setFullscreen,
                onPictureBounds = onPictureBounds
            )
        }
        BootSteps.markFirstDraw(window.decorView)

        // The last resort when Android gives the video view no surface back after a wake, even
        // once the view has been rebuilt: a new activity, whose window comes with a new one.
        lifecycleScope.launch {
            viewModel.recreateWanted.collect { recreate() }
        }

        // A phone's screen stays on while a channel plays, and otherwise goes off as the phone's own
        // timeout says (keepsPhoneScreenOn). A film keeps it on itself (VodPlayer's keepScreenOn).
        if (touchUi) {
            lifecycleScope.launch {
                val controller = viewModel.controller
                combine(
                    viewModel.uiState.map { it.playback.phase },
                    controller.pausedByViewer,
                    controller.pausedBySystem
                ) { phase, byViewer, bySystem -> keepsPhoneScreenOn(phase, paused = byViewer || bySystem) }
                    .distinctUntilChanged()
                    .collect { on ->
                        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
            }

            // ⏭ ⏮ from outside the screen, handled as the same keys pressed on it, while a live
            // channel is on screen (ChannelKeySession). A TV has no need of it: its remote's keys
            // come to the screen.
            val store = (application as FluxTvApplication).container.diagnosticsStore
            val keys = ChannelKeySession(applicationContext, ::handleRemoteKey) { message ->
                store.append(DiagnosticsEvent(System.currentTimeMillis(), null, "remote", message))
            }
            channelKeys = keys
            lifecycleScope.launch {
                viewModel.liveChannelOnScreen.collect { channel -> keys.show(channel?.name) }
            }
        }

        // A phone's screen modes are its own business (and a faster one only costs battery), so the
        // frame rate is matched on a TV only.
        if (touchUi) return

        // Match the display mode to the source frame rate when enabled (§14), once the frame rate has
        // held for a moment: many TVs go black for a second or more on each mode switch, and zapping
        // between 25/50 and 30/60 fps channels used to switch the mode at every step. Switching the
        // option off puts the TV back in its own mode straight away (it used to stay in the last
        // matched one until FluxTV closed); switching it on matches the channel already playing.
        lifecycleScope.launch {
            combine(
                viewModel.videoFrameRate,
                viewModel.uiState.map { it.settings.frameRateMatching }.distinctUntilChanged()
            ) { fps, matching -> fps to matching }
                .collectLatest { (fps, matching) ->
                    if (!matching) {
                        frameRateController.reset()
                        return@collectLatest
                    }
                    delay(FRAME_RATE_SETTLE_MS)
                    frameRateController.apply(fps)
                }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Turned sideways by the full-screen button on a folded foldable, then unfolded: the large
        // screen turns as it is held again (turnsScreenItself).
        if (touchUi && !turnsScreenItself(newConfig) &&
            requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        ) {
            orientationRelease?.disable()
            orientationRelease = null
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
        applySystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A dialog or the keyboard can bring the bars back; they go again once FluxTV has the focus.
        if (hasFocus) applySystemBars() else forgetOkHold()
    }

    /**
     * OK may be let go where FluxTV no longer hears it (another window took the keys): its hold is not
     * left running, with the ring on the picture filled and waiting for a release that will not come.
     */
    private fun forgetOkHold() {
        okDownTime = 0L
        viewModel.setOkHeldSince(0L)
    }

    /**
     * The system bars: hidden on a TV, and on a phone held sideways, where the picture takes the whole
     * screen; shown on a phone held upright, as in any phone app. A swipe from the edge shows them for
     * a moment while they are hidden.
     */
    private fun applySystemBars() {
        // The picture-in-picture window has no bars of its own; they are set again on the way out.
        if (inPictureInPicture) return
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            val upright = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            if (touchUi && upright) show(WindowInsetsCompat.Type.systemBars())
            else hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /**
     * The phone's full-screen button: sideways for the picture alone ([on]), or back upright for the
     * channel list. The screen turns at once, whichever way the phone is held. With auto-rotate on,
     * the phone takes over again once it is held the new way, so turning it keeps working as usual;
     * with the rotation locked, the screen stays as the button left it.
     *
     * A tablet is never turned (turnsScreenItself): it shows the screen as it is held, which Android
     * 16 does whatever an app asks, and Google Play asks apps not to lock it.
     */
    private fun setFullscreen(on: Boolean) {
        if (!touchUi) return
        orientationRelease?.disable()
        orientationRelease = null
        if (!turnsScreenItself(resources.configuration)) return
        val autoRotate = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        if (!on && !autoRotate) {
            // Back to the way the rotation lock holds the screen: upright, for most.
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            return
        }
        requestedOrientation =
            if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        if (!autoRotate) return
        val listener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val heldSideways = degrees in 60..120 || degrees in 240..300
                val heldUpright = degrees <= 30 || degrees >= 330 || degrees in 150..210
                if (if (on) heldSideways else heldUpright) {
                    disable()
                    if (orientationRelease === this) orientationRelease = null
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                }
            }
        }
        if (listener.canDetectOrientation()) {
            listener.enable()
            orientationRelease = listener
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(BootTrace.EXTRA_FROM_BOOT, false)) BootTrace.markLaunchedByBoot()
        // Brought back by its icon, or by the TV turning on or waking: that is opening, for When
        // MotionTV opens, and the TV turning on closes Settings left open. (A new activity needs no
        // telling: its start is an opening, and a recreated one is not.)
        val tvTurnedOn = intent.getBooleanExtra(EXTRA_TV_TURNED_ON, false)
        if (tvTurnedOn || intent.isFromHomeScreen()) viewModel.onOpenedAgain(tvTurnedOn)
        noteStartedByWakeHelper(intent)
    }

    // The Shizuku helper starts FluxTV when the TV wakes and FluxTV has no process, and after an
    // update it installed while FluxTV was on screen; the Diagnostics history is where an
    // administrator checks that it did.
    private fun noteStartedByWakeHelper(intent: Intent?) {
        val event = when {
            intent?.getBooleanExtra(WakeDaemon.EXTRA_STARTED_BY_HELPER, false) == true -> DiagnosticsEvent(
                System.currentTimeMillis(), null, "wake",
                "The TV woke while ${AppName} was not running: the Shizuku helper started it"
            )
            intent?.getBooleanExtra(WakeDaemon.EXTRA_RELAUNCHED_AFTER_UPDATE, false) == true -> DiagnosticsEvent(
                System.currentTimeMillis(), null, "update",
                "The Shizuku helper started ${AppName} again on the new version"
            )
            else -> return
        }
        val store = (application as FluxTvApplication).container.diagnosticsStore
        lifecycleScope.launch(Dispatchers.IO) { store.append(event) }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onActivityResume()
        if (BootTrace.awaitingOnScreen) {
            BootTrace.awaitingOnScreen = false
            val store = (application as FluxTvApplication).container.diagnosticsStore
            val event = BootTrace.event("${AppName} on screen")
            lifecycleScope.launch(Dispatchers.IO) { store.append(event) }
        }
    }

    override fun onStart() {
        super.onStart()
        // The picture-in-picture window back on screen after the phone's screen was off: the channel
        // comes back in it. (onResume, which brings it back on every other return, does not come
        // while the window is small.)
        if (inPictureInPicture) viewModel.onPictureInPictureShown()
    }

    override fun onPause() {
        super.onPause()
        // Going into the picture-in-picture window, the channel plays on.
        viewModel.onActivityPause(toPictureInPicture = inPictureInPicture)
    }

    // Home, the recent apps, another app: MotionTV on a phone plays on in a small window (PictureInPicture).
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pictureInPicture?.onUserLeaveHint()
    }

    // The TV has gone into standby, or another app is on screen: the video surface goes away with
    // the window, so playback stops here and the channel is re-tuned when FluxTV comes back.
    override fun onStop() {
        super.onStop()
        forgetOkHold()
        viewModel.onActivityStop()
        // Off screen is when an update that was waiting can go in without anyone seeing it; not while
        // a phone plays on with its screen off, whose end is that moment instead (ScreenOffPlaybackService).
        if (!viewModel.controller.playingWithScreenOff.value) {
            (application as FluxTvApplication).container.updateManager.onLeftScreen()
        }
        // The sensor is not kept running off screen; the screen stays as the button left it.
        orientationRelease?.disable()
        orientationRelease = null
    }

    override fun onDestroy() {
        channelKeys?.close()
        channelKeys = null
        pictureInPicture?.release()
        pictureInPicture = null
        orientationRelease?.disable()
        if (!touchUi) frameRateController.reset()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!touchUi && event.action == KeyEvent.ACTION_DOWN && event.keyCode in ARROW_KEYS) {
            // A held arrow moves once per frame drawn at most (HeldArrowGate): through 20 000 channels
            // on a slow TV, its repeats otherwise queued up and the list ran on after it was let go.
            if (!heldArrows.down(event.repeatCount)) return true
            val choreographer = Choreographer.getInstance()
            choreographer.removeFrameCallback(arrowStepDrawn)
            choreographer.postFrameCallback(arrowStepDrawn)
        }
        return handleRemoteKey(event) || super.dispatchKeyEvent(event)
    }

    private val heldArrows = HeldArrowGate()
    private val arrowStepDrawn = Choreographer.FrameCallback { heldArrows.drawn() }

    private val heldPace = HeldZapPace()

    // Tap = one channel. Held past 2 s it steps on, two channels a second, then five from 4 s and ten
    // from 6 s (HeldZapPace). Some remotes report downTime == eventTime on every repeat, so the hold
    // is timed here.
    private fun zap(event: KeyEvent, upward: Boolean) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        val now = SystemClock.elapsedRealtime()
        if (event.repeatCount == 0) {
            heldPace.pressed(now)
            if (upward) viewModel.channelUp() else viewModel.channelDown()
            return
        }
        if (!heldPace.repeat(now)) return
        // Shown as it goes; the channel the hold stops on is the one tuned.
        viewModel.channelStepHeld(upward, fast = heldPace.fast(now))
    }

    private fun handleRemoteKey(event: KeyEvent): Boolean {
        val state = viewModel.uiState.value
        val code = event.keyCode
        // OK let go, wherever FluxTV is by then: the ring of a hold on the picture goes with it.
        if (event.action == KeyEvent.ACTION_UP && code in OK_KEYS) viewModel.setOkHeldSince(0L)
        // "Updating FluxTV…": FluxTV closes and comes back by itself in a moment. A key now would only
        // tune a channel behind that screen, or Back leave FluxTV; the volume still works.
        if (viewModel.updates.value.updatingOnScreen) {
            return code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN &&
                code != KeyEvent.KEYCODE_VOLUME_MUTE
        }
        // In STARTING / ADMIN, let Compose handle focus navigation and Back.
        if (state.mode != AppMode.EASY) return false

        val firstDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        val up = event.action == KeyEvent.ACTION_UP

        // Never intercept volume or Home (REQ-REM-004, standard remote behaviour).
        when (code) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_HOME -> return false
        }

        // On a phone, the screen is the remote. Digits, arrows and Enter from a keyboard (or one
        // that sends keys) belong to the channel search; only keys that mean nothing else are kept.
        if (touchUi && code !in TOUCH_KEYS) return false

        when (code) {
            // ⏭ ⏮ (next and previous track) are CH+ and CH−: a car's steering wheel sends them, as do
            // headphones and the remotes that have them. Films keep their own (FilmControls, Movies
            // and Series not being Easy Mode).
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                zap(event, true)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                zap(event, false)
                return true
            }
            // Remotes that have it: back to the channel watched before (the banner while there is
            // none), as ◀ on the picture does in FluxTV.
            KeyEvent.KEYCODE_LAST_CHANNEL -> {
                if (firstDown && !viewModel.previousChannel()) viewModel.showChannelInfo()
                return true
            }

            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                // Typed into the channel list's search ("TF1"), not a channel number.
                if (TvTextEntry.focused) return false
                if (firstDown) viewModel.onDigit(code - KeyEvent.KEYCODE_0)
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (state.overlay == EasyOverlay.NONE) {
                    zap(event, true)
                    return true
                }
                return false
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (state.overlay == EasyOverlay.NONE) {
                    zap(event, false)
                    return true
                }
                return false
            }
            // ◀ ▶ on the picture do what the last-channel and Info keys do, which most remotes lack.
            // ◀: back to the channel watched before; while there is none, the banner, so that the
            // key is never seen to do nothing. In MotionTV only the banner: ◀ is pressed by the way
            // (it closes More and steps out of the list), so it never changes the channel.
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (state.overlay == EasyOverlay.NONE) {
                    if (firstDown && !(BuildConfig.LEFT_TO_LAST_CHANNEL && viewModel.previousChannel())) {
                        viewModel.showChannelInfo()
                    }
                    return true
                }
                return false
            }
            // ▶: what is on, without changing channel; again to hide it.
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (state.overlay == EasyOverlay.NONE) {
                    if (firstDown) viewModel.toggleChannelInfo()
                    return true
                }
                return false
            }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A -> {
                when (state.overlay) {
                    EasyOverlay.NONE -> {
                        if (firstDown) {
                            okDownTime = SystemClock.elapsedRealtime()
                            viewModel.setOkHeldSince(okDownTime)
                        }
                        if (up) {
                            val start = okDownTime
                            okDownTime = 0L
                            // A release whose press this screen never saw: the OK that confirmed a
                            // channel number, or one pressed on the start-up screen. Acted on, it
                            // opened the channel list (or Settings) over the channel just tuned.
                            if (start == 0L) return true
                            val held = SystemClock.elapsedRealtime() - start
                            when {
                                // On letting go, not as the time is reached: Settings would get the
                                // rest of the hold, its repeats pressing whatever has the focus there.
                                held >= AppViewModel.HOLD_FOR_SETTINGS_MS -> viewModel.requestAdmin()
                                // A channel that is not on: OK takes the way out the screen shows
                                // (NotOnKeys), with none, tries again.
                                state.playback.showRecoveryPrompt -> {
                                    val wayOut = state.notOnWayOut()
                                    if (wayOut != null) viewModel.selectChannel(wayOut.channel) else viewModel.retryCurrent()
                                }
                                // Paused for another app's sound: the screen shows OK as "Play".
                                viewModel.controller.pausedBySystem.value && state.currentChannel != null ->
                                    viewModel.resumePlayback()
                                // No channels yet, or none could load: no list to open, and Settings
                                // is where that is fixed. The screen shows OK as "Open Settings".
                                state.channels.isEmpty() -> viewModel.requestAdmin()
                                else -> viewModel.openChannelList()
                            }
                        }
                        return true
                    }
                    EasyOverlay.NUMBER_ENTRY -> {
                        // An OK held since before the digits is not a press on the picture any more.
                        okDownTime = 0L
                        viewModel.setOkHeldSince(0L)
                        if (firstDown) viewModel.confirmNumberEntry()
                        return true
                    }
                    EasyOverlay.CHANNEL_LIST, EasyOverlay.PLAYLISTS -> return false // Compose list handles selection
                }
            }

            // Remotes that have one: the channel banner, with what is on now and next.
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_GUIDE -> {
                if (firstDown) viewModel.toggleChannelInfo()
                return true
            }

            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS,
            KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                if (firstDown) viewModel.requestAdmin()
                return true
            }
        }
        return false
    }

    private companion object {
        /** How long a new frame rate has to hold before the display mode follows it. */
        const val FRAME_RATE_SETTLE_MS = 3_000L

        /** The remote's arrows, whose repeats [heldArrows] keeps to the pace of the screen. */
        val ARROW_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT
        )

        /** The keys that are OK on one remote or another. */
        val OK_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A
        )

        /**
         * The keys still handled here on a phone, from a remote paired with it, from headphones, or from
         * a car's steering wheel on the Android computer in the car: none of them types text.
         */
        val TOUCH_KEYS = setOf(
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_LAST_CHANNEL,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_GUIDE
        )
    }
}

/** The intent of FluxTV's icon on the home screen, a TV's or a phone's, rather than of the recent apps. */
private fun Intent.isFromHomeScreen(): Boolean =
    action == Intent.ACTION_MAIN &&
        (hasCategory(Intent.CATEGORY_LAUNCHER) || hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER))
