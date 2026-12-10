package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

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
 * HLS and DASH keep Media3's handling: there, one segment or playlist update can be missing for a
 * moment while the channel plays on, and Media3 skips it or waits it out.
 */
internal class ChannelLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val status = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val media = loadErrorInfo.mediaLoadData
        if (!asksAgainAtOnce(media.dataType, hasTrackFormat = media.trackFormat != null, status)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    companion object {
        /**
         * Whether Media3 may ask for a load again by itself after the provider answered [httpStatus]
         * (null: no answer, or not an HTTP one). Not for a plain stream the provider answered with an
         * error status. A plain stream's loads are media with no track format; an HLS or DASH
         * segment has the format of its track, and a playlist or manifest is not media.
         */
        fun asksAgainAtOnce(dataType: Int, hasTrackFormat: Boolean, httpStatus: Int?): Boolean {
            if (httpStatus == null) return true
            val plainStream = !hasTrackFormat &&
                (dataType == C.DATA_TYPE_MEDIA || dataType == C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE)
            return !plainStream
        }
    }
}
