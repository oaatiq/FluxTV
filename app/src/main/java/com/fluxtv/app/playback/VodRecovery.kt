package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException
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
     * Whether a film or an episode that came to its end at [positionMs] stopped before it: more than
     * [END_TOLERANCE_MS] short of its length, [durationMs] (0 or less: not known, and then it cannot
     * tell). [previousEndMs]: where the same one ended early before, if it did. Ending there again
     * means the file does end there, its length being wrong (a length worked out from the bitrate, as
     * for MPEG-TS): it is not tried again.
     */
    fun endedEarly(positionMs: Long, durationMs: Long, previousEndMs: Long?): Boolean =
        durationMs > 0 && positionMs < durationMs - END_TOLERANCE_MS &&
            (previousEndMs == null || abs(positionMs - previousEndMs) > SAME_END_MS)
}
