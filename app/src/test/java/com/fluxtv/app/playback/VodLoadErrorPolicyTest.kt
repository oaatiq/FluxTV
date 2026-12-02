package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VodLoadErrorPolicyTest {

    private val policy = VodLoadErrorPolicy()

    /** No value, where Media3 wants a request's DataSpec or address (see ChannelLoadErrorPolicyTest). */
    @Suppress("UNCHECKED_CAST")
    private fun <T> none(): T = null as T

    private fun failure(status: Int?, dataType: Int, trackFormat: Format?, errorCount: Int = 1): LoadErrorInfo {
        val error = if (status == null) IOException("connection reset")
        else HttpDataSource.InvalidResponseCodeException(status, null, null, emptyMap(), none<DataSpec>(), ByteArray(0))
        val media = MediaLoadData(dataType, C.TRACK_TYPE_UNKNOWN, trackFormat, C.SELECTION_REASON_UNKNOWN, null, 0, C.TIME_UNSET)
        val event = LoadEventInfo(1, none<DataSpec>(), none(), emptyMap(), 0, 0, 0)
        return LoadErrorInfo(event, media, error, errorCount)
    }

    private val segmentFormat = Format.Builder().setSampleMimeType("video/mp2t").build()

    @Test
    fun aFilmTheProviderIsBusyWithIsAskedForAgainWithGrowingPauses() {
        // The live channel just stopped, or the film's own connection before a seek, still counted.
        for (status in listOf(403, 429, 458, 509)) {
            val delays = (1..4).map { policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MEDIA, null, errorCount = it)) }
            assertEquals("HTTP $status", listOf(1_500L, 3_000L, 5_000L, 8_000L), delays)
        }
    }

    @Test
    fun aBusyProviderIsNeverAskedAgainAtOnce() {
        for (status in VodLoadErrorPolicy.BUSY_STATUSES) {
            assertTrue(policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MEDIA, null)) >= 1_000L)
            // HLS too (a film whose address leads to one).
            assertTrue(policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MEDIA, segmentFormat)) >= 1_000L)
            assertTrue(policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MANIFEST, null)) >= 1_000L)
        }
    }

    @Test
    fun aProviderStillBusyAfterTheLastPauseFailsTheFilm() {
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(403, C.DATA_TYPE_MEDIA, null, errorCount = 5)))
    }

    @Test
    fun theErrorWaitsForEveryPause() {
        // Media3 reports a load's error once it has failed more often than this: not before the last try.
        assertTrue(policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA) >= VodLoadErrorPolicy.BUSY_RETRY_DELAYS_MS.size)
        assertTrue(policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MANIFEST) >= VodLoadErrorPolicy.BUSY_RETRY_DELAYS_MS.size)
    }

    @Test
    fun aFilmTheProviderDoesNotHaveOrWillNotGiveIsNotAskedForAgain() {
        for (status in listOf(401, 402, 404, 410)) {
            assertEquals("HTTP $status", C.TIME_UNSET, policy.getRetryDelayMsFor(failure(status, C.DATA_TYPE_MEDIA, null)))
        }
    }

    @Test
    fun anythingElseKeepsMedia3sOwnHandling() {
        assertEquals(0L, policy.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MEDIA, null)))
        assertEquals(1_000L, policy.getRetryDelayMsFor(failure(null, C.DATA_TYPE_MEDIA, null, errorCount = 2)))
        assertEquals(0L, policy.getRetryDelayMsFor(failure(503, C.DATA_TYPE_MEDIA, null)))
        // An HLS segment missing for a moment is waited out.
        assertNotEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(failure(404, C.DATA_TYPE_MEDIA, segmentFormat)))
    }
}
