package com.fluxtv.app

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

/**
 * ⏭ ⏮ (next and previous track) that do not come as a key press on the screen, as CH+ and CH−: a
 * car's steering wheel on the Android computer in the car (a CarPlay box, a car stereo), headphones,
 * another app's controls. Phones, tablets and those car computers only; a TV's remote reaches the
 * screen itself.
 *
 * Android gives a key first to the app on screen (MainActivity.handleRemoteKey). What does not come
 * that way goes to a media session: a CarPlay box hands the wheel's buttons to Android from a service
 * of its own, as Bluetooth headphones do, and Android passes them to the session of the app that
 * played sound last, or drops them where it has none. This is the app's, there while a live channel
 * is on screen ([show]): it says the channel plays and that it can go to the next or the previous
 * one, nothing else (no Pause, which the screen has). A key that comes through it is handed to
 * [onKey], the remote's own handler, so that a held button speeds up as CH+ does and quick presses
 * tune only the channel they stop on.
 *
 * Released as soon as no channel is on screen, not kept inactive: Android could still choose a
 * session it keeps for its buttons, which would then be lost here. The phone playing on with its
 * screen off has a session of its own (ScreenOffPlaybackService), with Stop and no channel change,
 * which is there only while this one is not.
 */
class ChannelKeySession(
    private val context: Context,
    private val onKey: (KeyEvent) -> Boolean,
    private val log: (String) -> Unit
) {
    private var session: MediaSession? = null
    private var shown: String? = null
    private var closed = false

    private val callback = object : MediaSession.Callback() {
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            if (session == null) return false
            val event = mediaButtonIntent.keyEvent() ?: return false
            val upward = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> true
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> false
                // Play, Pause and the rest do nothing here. (Android's own handling would also take a
                // double press of a headset's button for ⏭.)
                else -> return false
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                log(if (upward) "⏭ from a media button (a car's steering wheel, headphones): next channel"
                    else "⏮ from a media button (a car's steering wheel, headphones): previous channel")
            }
            return onKey(event)
        }

        // Another app's controls: the car's, or the CarPlay box's own. One step, as a press would.
        override fun onSkipToNext() = skip(upward = true)
        override fun onSkipToPrevious() = skip(upward = false)
    }

    private fun skip(upward: Boolean) {
        if (session == null) return
        log(if (upward) "Another app asked for the next track: next channel" else "Another app asked for the previous track: previous channel")
        val now = SystemClock.uptimeMillis()
        val code = if (upward) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
        onKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
    }

    /** The live channel on screen ([channelName]), or none (null), which releases the session. */
    fun show(channelName: String?) {
        if (channelName == null || closed) {
            release()
            return
        }
        if (session != null && channelName == shown) return
        val s = session ?: MediaSession(context, "$AppName channels").also { created ->
            @Suppress("DEPRECATION") // Set by Android itself from Android 8; Android 7 needs them asked for.
            created.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            created.setCallback(callback, Handler(Looper.getMainLooper()))
            session = created
        }
        shown = channelName
        // The channel's name, which a car's screen may show as what is playing.
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, channelName)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, AppName)
                .build()
        )
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build()
        )
        if (!s.isActive) s.isActive = true
    }

    /**
     * For good: the activity is going. A channel shown after this (a last update on its way) brings
     * no session back, which nothing would then release.
     */
    fun close() {
        closed = true
        release()
    }

    private fun release() {
        val s = session ?: return
        session = null
        shown = null
        s.isActive = false
        s.release()
    }

    private fun Intent.keyEvent(): KeyEvent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        else @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_KEY_EVENT)
}
