package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * How a film's or an episode's player (Movies, Series) treats a load that failed. It is not live TV's
 * [ChannelLoadErrorPolicy], which leaves a refused channel to [FluxPlayerController] to try again:
 * nothing stands behind a film's player that would, and a refusal became the error screen at once.
 *
 * A provider that is busy with this account (403, 429, and 458 and 509, which some IPTV panels send
 * for "maximum connections reached") is asked again a few times, with pauses that grow, before the
 * error is shown. A panel takes a few seconds to count a closed connection off: the live channel
 * stopped as a film opens, or the film's own connection before a seek that has to fetch from a new
 * place. On an account that allows one screen, the film's first request, or the seek's, was refused
 * for the connection just closed. It is never asked again at once, which a panel counting
 * connections takes as one more.
 *
 * A film the provider does not have (404, 410) or will not give this account (401, 402) is not asked
 * for again: the answer does not change in a few seconds. Anything else (no answer, a server error)
 * keeps Media3's own handling, and HLS segments a missing one, which Media3 waits out.
 */
internal class VodLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val media = loadErrorInfo.mediaLoadData
        val plainFile = media.trackFormat == null && media.dataType == C.DATA_TYPE_MEDIA
        return retryDelayMs(status, loadErrorInfo.errorCount, plainFile) ?: super.getRetryDelayMsFor(loadErrorInfo)
    }

    /** Enough tries for every pause after a busy answer, before the error reaches the player. */
    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        maxOf(super.getMinimumLoadableRetryCount(dataType), BUSY_RETRY_DELAYS_MS.size)

    companion object {
        /** The answers of a provider busy with this account, for a moment. */
        val BUSY_STATUSES = setOf(403, 429, 458, 509)

        /** The pauses before each new request after a busy answer: about 17 s in all. */
        val BUSY_RETRY_DELAYS_MS = listOf(1_500L, 3_000L, 5_000L, 8_000L)

        /**
         * The pause before asking again after the [errorCount]th failure (1 for the first) with HTTP
         * [httpStatus] (null: no answer, or not an HTTP one); [C.TIME_UNSET] for not asking again; null
         * for Media3's own handling. [plainFile]: a film read as one file (MP4, MKV, TS), not an HLS
         * playlist or segment.
         */
        fun retryDelayMs(httpStatus: Int?, errorCount: Int, plainFile: Boolean): Long? = when {
            httpStatus == null -> null
            httpStatus in BUSY_STATUSES -> BUSY_RETRY_DELAYS_MS.getOrNull(errorCount - 1) ?: C.TIME_UNSET
            plainFile && (httpStatus in ErrorMapper.GONE_STATUSES || httpStatus in ErrorMapper.REFUSED_STATUSES) -> C.TIME_UNSET
            else -> null
        }
    }
}
