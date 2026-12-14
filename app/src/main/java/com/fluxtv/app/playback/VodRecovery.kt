package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import kotlin.math.abs

/**
 * When a film's or an episode's player (Movies, Series) starts again by itself after it failed,
 * as live TV's does ([RecoveryPolicy]): a Wi-Fi that drops for a minute, or a provider's server that
 * fails for a moment, used to stop the film on its error screen until Try again was pressed.
 *
 * It starts again where it stopped, after pauses that grow ([newPolicy]), and at once when the
 * network comes back. While Android reports no network, it waits for it without using up its tries.
 * A film the provider does not have or will not give, or one this device cannot play, is not tried
 * again: the error screen says so.
 *
 * Once those tries are used up, the error screen shows, and the film goes on trying in the background,
 * once every [HEAL_ROUND_MS] and at once when the network is back, for as long as it is on screen
 * ([healsFrom]), as live TV's channels do: a router that lost the internet for a few minutes left the
 * film on its error screen for good, and so did a provider still counting the connection the Wi-Fi
 * had dropped, which refuses a one-screen account the film's new one until it lets the old one go.
 *
 * A film that stops to load says why after [STALL_NOTICE_MS], rather than a spinner with no words for
 * as long as the loads take to fail, which can be minutes without the internet; one that has filled
 * no further for [STALL_RECONNECT_MS] is reconnected, as a try ([stuckAfter]).
 *
 * A film that comes to its end well before its length ([endedEarly]) was cut off: a panel that sends
 * it without saying its size, then closes the connection, makes the player see the end of the file.
 * It is started again where it stopped, the same way, rather than counted as watched and left.
 */
object VodRecovery {

    /** Tries before the error screen: after about 1 min of pauses, besides each try's own requests. */
    const val MAX_ATTEMPTS = 6

    /** Playing this long without failing gives back every try. */
    const val STABLE_MS = 30_000L

    /** Without a network, how long between tries when it does not say it is back. */
    const val OFFLINE_RETRY_MS = 30_000L

    /** A network that has only just connected can need a moment more before addresses resolve. */
    const val NETWORK_SETTLE_MS = 2_000L

    /** A film that ends no further than this before its length came to its end. */
    const val END_TOLERANCE_MS = 10_000L

    /** A film that ends again within this of where it ended before ends there: its length is wrong. */
    const val SAME_END_MS = 3_000L

    /** The pause between background tries once the error screen shows, as live TV's healing rounds. */
    const val HEAL_ROUND_MS = 30_000L

    /**
     * The pause between background tries for a provider that refuses the account for now: each try
     * costs the film's request and the ones [VodLoadErrorPolicy] adds to it, and a panel counting
     * connections takes many in a row for one more screen.
     */
    const val REFUSED_HEAL_ROUND_MS = 60_000L

    /** Stopped to load this long, on screen, the film says why. */
    const val STALL_NOTICE_MS = 8_000L

    /** How often a stall is looked at after that, and how much fuller it must be to count as filling. */
    const val STALL_CHECK_MS = 10_000L
    const val STALL_REFILL_MIN_MS = 500L

    /** Stopped to load this long without filling up, the film is reconnected (a try). */
    const val STALL_RECONNECT_MS = 28_000L

    /** 2, 4, 8, 15, 15 and 15 s. */
    fun newPolicy() = RecoveryPolicy(maxAttempts = MAX_ATTEMPTS, baseDelayMs = 2_000L, maxDelayMs = 15_000L)

    /**
     * Whether a film that failed with [errorCode] (and HTTP [httpStatus], when the server answered
     * one) may play again in a moment: the connection, or the server failing, not the film.
     */
    fun recoversFrom(errorCode: Int, httpStatus: Int?): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT -> true
        // A server error, or one that timed out on its side. Not a refusal: VodLoadErrorPolicy has
        // already asked again, and the error screen says another screen may be using the account.
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            httpStatus == 408 || (httpStatus != null && httpStatus >= 500 && httpStatus !in ErrorMapper.REFUSED_STATUSES)
        else -> false
    }

    /**
     * Whether a film that failed with [errorCode] (and HTTP [httpStatus]) once the quick tries are
     * used up, or at once for a refusal, is tried again in the background: what passes by itself.
     * The connection or the server failing ([recoversFrom]), and a provider busy with the account
     * ([VodLoadErrorPolicy.BUSY_STATUSES]: one screen still counted, too many requests). Not a film
     * the provider does not have (404, 410), an account it will not serve (401, 402), nor anything
     * this device cannot play.
     */
    fun healsFrom(errorCode: Int, httpStatus: Int?): Boolean =
        recoversFrom(errorCode, httpStatus) ||
            (errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && httpStatus in VodLoadErrorPolicy.BUSY_STATUSES)

    /** The pause before the next background try after HTTP [httpStatus] (null: none). */
    fun healRoundMs(httpStatus: Int?): Long =
        if (httpStatus in VodLoadErrorPolicy.BUSY_STATUSES) REFUSED_HEAL_ROUND_MS else HEAL_ROUND_MS

    /**
     * How long a stall has gone without filling up, at a look [windowMs] after the one before, in which
     * the buffer grew by [filledMs]; [stuckBeforeMs] at that one. Back to 0 while it fills: the line is
     * only slow, and the film is waited for. At [STALL_RECONNECT_MS] it is reconnected.
     */
    fun stuckAfter(stuckBeforeMs: Long, filledMs: Long, windowMs: Long): Long =
        if (filledMs >= STALL_REFILL_MIN_MS) 0L else stuckBeforeMs + windowMs

    /**
     * Whether a film or an episode that came to its end at [positionMs] stopped before it: more than
     * [END_TOLERANCE_MS] short of its length, [durationMs] (0 or less: not known, and then it cannot
     * tell). [previousEndMs]: where the same one ended early before, if it did. Ending there again
     * means the file does end there, its length being wrong (a length worked out from the bitrate, as
     * for MPEG-TS): it is not tried again.
     */
    fun endedEarly(positionMs: Long, durationMs: Long, previousEndMs: Long?): Boolean =
        durationMs > 0 && positionMs < durationMs - END_TOLERANCE_MS &&
            (previousEndMs == null || abs(positionMs - previousEndMs) > SAME_END_MS)

    /**
     * Where an item that came to its end ended, for [endedEarly]. Moving on to the next episode,
     * Media3 gives the one before as played to its length wherever it stopped ([reportedMs]), so no
     * further than a little past where it was last seen ([reachedMs], looked at every [sampleEveryMs]).
     */
    fun endPosition(reportedMs: Long, reachedMs: Long?, sampleEveryMs: Long): Long =
        reachedMs?.let { minOf(reportedMs, it + sampleEveryMs * 2) } ?: reportedMs

    /**
     * Whether a jump of the position for [reason] is where the item has got to now: a seek, +30 s near
     * the end included, which the player stops at the end. Not noted, the end it led to was taken as
     * the film stopping at the place before the seek, cut off, and it was started again there.
     */
    fun movesReached(reason: Int): Boolean =
        reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT

    /**
     * Whether a film keeps a phone's screen on: while it plays, loads to play or waits to start again
     * by itself ([reconnecting]); not paused, at its end, nor on the error screen ([failed]), where a
     * phone left alone goes to sleep as it does anywhere else. A TV's screen stays on in any case.
     */
    fun keepsScreenOn(playbackState: Int, playWhenReady: Boolean, reconnecting: Boolean, failed: Boolean): Boolean =
        playWhenReady && !failed &&
            (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING || reconnecting)
}
