package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException

/**
 * When a film's or an episode's player (Movies, Series) starts again by itself after it failed,
 * as live TV's does ([RecoveryPolicy]): a Wi-Fi that drops for a minute, or a provider's server that
 * fails for a moment, used to stop the film on its error screen until Try again was pressed.
 *
 * It starts again where it stopped, after pauses that grow ([newPolicy]), and at once when the
 * network comes back. While Android reports no network, it waits for it without using up its tries.
 * A film the provider does not have or will not give, or one this device cannot play, is not tried
 * again: the error screen says so.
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
}
