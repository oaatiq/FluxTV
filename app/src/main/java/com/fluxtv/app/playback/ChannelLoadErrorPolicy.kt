package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackOptions
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.FallbackSelection

/**
 * Media3's own handling of a load that failed, except that a channel read as one plain stream
 * (MPEG-TS, as IPTV panels send it: /live/user/password/id.ts) is not asked for again at once when
 * the provider answered with an error status: that it does not have it (404, 410), will not give it
 * (401, 402, 403, 429, 458, 509), or cannot send it now (503 and the rest).
 *
 * Media3 asks again straight away, then after 1 s and 2 s, before it reports the error, and
 * [FluxPlayerController] then starts the channel again, with growing pauses: each start went through
 * those four requests again, so a channel the provider no longer has was asked for 24 times in under
 * a minute, the first two at the same moment, and one it answered 503 for, 28 times before the
 * screen said anything but "wait". The provider's answer does not change that quickly, and
 * connection after connection is what gets an account blocked by a provider that counts them. Those
 * answers now go to the controller at once, which tries again with its own pauses and, for an answer
 * that stays the same, says so within seconds (RecoveryPolicy). A load that got no answer at all (a
 * connection that failed or timed out) is still asked for again by Media3.
 *
 * HLS and DASH keep Media3's handling once the channel plays ([channelStarted]): there, one segment
 * or playlist update can be missing for a moment while the channel plays on from what it has, and
 * Media3 skips it or waits it out. Before that, a playlist or manifest the provider answers with an
 * error status is not asked for again by Media3 either: there is nothing playing to wait it out
 * for, and each of the controller's tries went through four requests, as a plain stream's did, so
 * an HLS channel the provider refused was asked for about 24 times in its first minute. Nor, when
 * the answer refuses this TV ([ErrorMapper.REFUSED_STATUSES]), is another quality the playlist lists
 * tried: the provider refuses the account, not one quality. Segments keep Media3's handling: the
 * first one of a live playlist can be gone by the time it is asked for, and the next one is there.
 *
 * The same goes, whatever the status, for a playlist answered while [copyOnTrial]: the channel was
 * opened from a master playlist kept from last time and has not started yet (RememberedPlaylists).
 * A playlist the provider then refuses is most likely one the copy lists and that has run out; it is
 * reported at once, with no other quality tried, and the controller asks the provider for the master
 * playlist again. Asked again by Media3 first, as before, it cost 3 s on a stand-in provider before
 * the controller had its turn.
 *
 * [channelStarted] and [copyOnTrial] are asked on Media3's loading thread.
 */
internal class ChannelLoadErrorPolicy(
    private val copyOnTrial: () -> Boolean = { false },
    private val channelStarted: () -> Boolean = { true }
) : DefaultLoadErrorHandlingPolicy() {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val media = loadErrorInfo.mediaLoadData
        val asksAgain = asksAgainAtOnce(media.dataType, hasTrackFormat = media.trackFormat != null, status, channelStarted())
        if (!asksAgain) return C.TIME_UNSET
        if (copysFault(media.dataType, status)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    override fun getFallbackSelectionFor(
        fallbackOptions: FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): FallbackSelection? {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val dataType = loadErrorInfo.mediaLoadData.dataType
        if (copysFault(dataType, status)) return null
        if (!triesAnotherQuality(dataType, status, channelStarted())) return null
        return super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
    }

    /** A playlist the provider answered with an error status while a kept master playlist is on trial. */
    private fun copysFault(dataType: Int, httpStatus: Int?): Boolean =
        httpStatus != null && dataType == C.DATA_TYPE_MANIFEST && copyOnTrial()

    companion object {
        /**
         * Whether Media3 may ask for a load again by itself after the provider answered [httpStatus]
         * (null: no answer, or not an HTTP one). Not for a plain stream the provider answered with an
         * error status, nor for a playlist or manifest before the channel [started]. A plain stream's
         * loads are media with no track format; an HLS or DASH segment has the format of its track,
         * and a playlist or manifest is not media.
         */
        fun asksAgainAtOnce(dataType: Int, hasTrackFormat: Boolean, httpStatus: Int?, started: Boolean = true): Boolean {
            if (httpStatus == null) return true
            val plainStream = !hasTrackFormat &&
                (dataType == C.DATA_TYPE_MEDIA || dataType == C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE)
            if (plainStream) return false
            return started || dataType != C.DATA_TYPE_MANIFEST
        }

        /**
         * Whether Media3 may try another quality of an HLS channel after the provider answered a
         * playlist with [httpStatus]. Not when the answer refused this TV before the channel [started].
         */
        fun triesAnotherQuality(dataType: Int, httpStatus: Int?, started: Boolean): Boolean =
            started || dataType != C.DATA_TYPE_MANIFEST || httpStatus !in ErrorMapper.REFUSED_STATUSES
    }
}
