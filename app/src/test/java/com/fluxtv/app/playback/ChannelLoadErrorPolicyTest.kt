package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChannelLoadErrorPolicyTest {

    private val policy = ChannelLoadErrorPolicy()

    /**
     * No value, where Media3 wants a request's DataSpec or address: Android's Uri cannot be made in a
     * unit test, and the policy reads neither. The exception and the load's record only keep them.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T> none(): T = null as T

    /** A failed load, as Media3 hands it to the policy: [status] from the server, or no answer. */
    private fun failure(status: Int?, dataType: Int, trackFormat: Format?, errorCount: Int = 1): LoadErrorInfo {
        val error = if (status == null) IOException("connection reset")
        else HttpDataSource.InvalidResponseCodeException(status, null, null, emptyMap(), none<DataSpec>(), ByteArray(0))
        val media = MediaLoadData(dataType, C.TRACK_TYPE_UNKNOWN, trackFormat, C.SELECTION_REASON_UNKNOWN, null, 0, C.TIME_UNSET)
        val event = LoadEventInfo(1, none<DataSpec>(), none(), emptyMap(), 0, 0, 0)
        return LoadErrorInfo(event, media, error, errorCount)
    }

    private val segmentFormat = Format.Builder().setSampleMimeType("video/mp2t").build()

    @Test
    fun aPlainStreamTheProviderDoesNotHaveIsNotAskedForAgainAtOnce() {
        // What ProgressiveMediaPeriod reports: media, with no track format.
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MEDIA, null)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(410, C.DATA_TYPE_MEDIA, null)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MEDIA_PROGRESSIVE_LIVE, null)))
    }

    @Test
    fun aPlainStreamTheProviderRefusesIsNotAskedForAgainAtOnce() {
        for (status in listOf(401, 402, 403, 429, 458, 509)) {
            assertEquals("HTTP $status", C.TIME_UNSET, policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MEDIA, null)))
        }
    }

    @Test
    fun aPlainStreamTheProviderCannotSendNowIsNotAskedForAgainAtOnce() {
        // 503 and the rest: the controller tries again with its own pauses, and says so within seconds.
        for (status in listOf(500, 502, 503, 504, 512)) {
            assertEquals("HTTP $status", C.TIME_UNSET, policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MEDIA, null)))
        }
    }

    @Test
    fun aPlainStreamWithNoAnswerIsStillAskedForAgain() {
        // A connection that failed or broke: Media3's own quick retries, as before.
        assertEquals(0L, policy.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MEDIA, null)))
        assertEquals(1_000L, policy.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MEDIA, null, errorCount = 2)))
    }

    @Test
    fun hlsAndDashKeepTheirOwnRetries() {
        // A segment (it has its track's format) or a playlist missing for a moment, while the channel
        // plays on: Media3 waits it out or skips it, as before.
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MEDIA, segmentFormat)))
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MANIFEST, null)))
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(403, C.DATA_TYPE_MEDIA_INITIALIZATION, segmentFormat)))
    }

    @Test
    fun aPlaylistRefusedWhileAKeptCopyIsOnTrialIsReportedAtOnce() {
        var onTrial = true
        val trial = ChannelLoadErrorPolicy(copyOnTrial = { onTrial })
        val fallback = LoadErrorHandlingPolicy.FallbackOptions(1, 0, 3, 0)
        // The playlist a kept master playlist lists has run out: no retry, no other quality.
        assertEquals(C.TIME_UNSET, trial.getRetryDelayMsFor(failure(403, C.DATA_TYPE_MANIFEST, null)))
        assertNull(trial.getFallbackSelectionFor(fallback, failure(403, C.DATA_TYPE_MANIFEST, null)))
        // No answer at all is the network's, and segments are not the copy's: Media3's own handling.
        assertNotEquals(C.TIME_UNSET, trial.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MANIFEST, null)))
        assertNotEquals(C.TIME_UNSET, trial.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MEDIA, segmentFormat)))
        // Once the channel plays, a playlist missing for a moment is waited out again.
        onTrial = false
        assertNotEquals(C.TIME_UNSET, trial.getRetryDelayMsFor(failure(403, C.DATA_TYPE_MANIFEST, null)))
        assertNotNull(trial.getFallbackSelectionFor(fallback, failure(403, C.DATA_TYPE_MANIFEST, null)))
    }

    @Test
    fun anHlsPlaylistAnsweredWithAnErrorBeforeTheChannelPlaysIsReportedAtOnce() {
        var started = false
        val policy = ChannelLoadErrorPolicy(channelStarted = { started })
        val fallback = LoadErrorHandlingPolicy.FallbackOptions(1, 0, 3, 0)
        // Refused, gone or not now: the controller's tries, with their pauses, are the only ones.
        for (status in listOf(401, 403, 404, 429, 458, 503, 509)) {
            assertEquals("HTTP $status", C.TIME_UNSET, policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MANIFEST, null)))
        }
        // A refusal is the account's: no other quality is tried. A quality that is missing may be
        // the only one missing.
        for (status in listOf(401, 403, 429, 458, 509)) {
            assertNull("HTTP $status", policy.getFallbackSelectionFor(fallback, failure(status, C.DATA_TYPE_MANIFEST, null)))
        }
        assertNotNull(policy.getFallbackSelectionFor(fallback, failure(404, C.DATA_TYPE_MANIFEST, null)))
        // No answer at all is the network's; a segment can be gone by the time it is asked for.
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MANIFEST, null)))
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MEDIA, segmentFormat)))
        // Once the channel plays, a playlist update missing for a moment is waited out, as before.
        started = true
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(403, C.DATA_TYPE_MANIFEST, null)))
        assertNotNull(policy.getFallbackSelectionFor(fallback, failure(403, C.DATA_TYPE_MANIFEST, null)))
    }

    @Test
    fun aPlainStreamIsTheSameBeforeAndAfterItPlays() {
        val starting = ChannelLoadErrorPolicy(channelStarted = { false })
        assertEquals(C.TIME_UNSET, starting.getRetryDelayMsFor(failure(403, C.DATA_TYPE_MEDIA, null)))
        assertEquals(0L, starting.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MEDIA, null)))
    }

    @Test
    fun theRuleOnItsOwn() {
        assertFalse(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MEDIA, hasTrackFormat = false, httpStatus = 404))
        assertTrue(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MEDIA, hasTrackFormat = true, httpStatus = 404))
        assertTrue(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MEDIA, hasTrackFormat = false, httpStatus = null))
        assertFalse(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MEDIA, hasTrackFormat = false, httpStatus = 500))
        assertTrue(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MANIFEST, hasTrackFormat = false, httpStatus = 503))
        assertFalse(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MANIFEST, hasTrackFormat = false, httpStatus = 503, started = false))
        assertTrue(ChannelLoadErrorPolicy.asksAgainAtOnce(C.DATA_TYPE_MEDIA, hasTrackFormat = true, httpStatus = 404, started = false))
        assertFalse(ChannelLoadErrorPolicy.triesAnotherQuality(C.DATA_TYPE_MANIFEST, httpStatus = 403, started = false))
        assertTrue(ChannelLoadErrorPolicy.triesAnotherQuality(C.DATA_TYPE_MANIFEST, httpStatus = 404, started = false))
        assertTrue(ChannelLoadErrorPolicy.triesAnotherQuality(C.DATA_TYPE_MANIFEST, httpStatus = 403, started = true))
    }
}
