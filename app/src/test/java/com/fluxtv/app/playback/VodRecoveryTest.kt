package com.fluxtv.app.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VodRecoveryTest {

    @Test
    fun aLostConnectionIsTriedAgain() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT
        )) {
            assertTrue("$code", VodRecovery.recoversFrom(code, null))
        }
    }

    @Test
    fun aServerFailingForAMomentIsTriedAgain() {
        for (status in listOf(408, 500, 502, 503, 504, 520)) {
            assertTrue("HTTP $status", VodRecovery.recoversFrom(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
    }

    @Test
    fun aRefusalOrAMissingFilmIsSaidOnScreen() {
        // 509 is a refusal ("maximum connections reached"), though a 5xx: the load policy has asked again.
        for (status in listOf(401, 402, 403, 404, 410, 429, 458, 509)) {
            assertFalse("HTTP $status", VodRecovery.recoversFrom(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
    }

    @Test
    fun whatTheDeviceCannotPlayIsSaidOnScreen() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        )) {
            assertFalse("$code", VodRecovery.recoversFrom(code, null))
        }
    }

    @Test
    fun theTriesGrowThenRunOut() {
        val policy = VodRecovery.newPolicy()
        val delays = ArrayList<Long>()
        while (policy.canRetry(PlaybackProblem.CONNECTION)) delays.add(policy.nextDelayMs())
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L, 15_000L, 15_000L), delays)
        policy.reset()
        assertTrue(policy.canRetry(PlaybackProblem.CONNECTION))
    }

    @Test
    fun aFilmCutOffWellBeforeItsLengthEndedEarly() {
        val length = 6_000_000L // 1 h 40 min
        assertTrue(VodRecovery.endedEarly(positionMs = 2_400_000L, durationMs = length, previousEndMs = null))
        // Even in the credits: what is left is still there to watch.
        assertTrue(VodRecovery.endedEarly(positionMs = length - 120_000L, durationMs = length, previousEndMs = null))
    }

    @Test
    fun aFilmThatEndsAtItsLengthCameToItsEnd() {
        val length = 6_000_000L
        assertFalse(VodRecovery.endedEarly(positionMs = length, durationMs = length, previousEndMs = null))
        // A length a few seconds off, as a container often gives it.
        assertFalse(VodRecovery.endedEarly(positionMs = length - 4_000L, durationMs = length, previousEndMs = null))
    }

    @Test
    fun withoutALengthAnEndIsAnEnd() {
        assertFalse(VodRecovery.endedEarly(positionMs = 60_000L, durationMs = 0L, previousEndMs = null))
    }

    @Test
    fun endingAgainWhereItEndedBeforeIsItsEnd() {
        // A length worked out from the bitrate, longer than the file: started again once, then let be.
        val length = 6_000_000L
        assertFalse(VodRecovery.endedEarly(positionMs = 5_400_500L, durationMs = length, previousEndMs = 5_400_000L))
        // Further on than the last time: the connection was cut off again, after playing on.
        assertTrue(VodRecovery.endedEarly(positionMs = 5_700_000L, durationMs = length, previousEndMs = 5_400_000L))
    }

    @Test
    fun whatPassesByItselfGoesOnBeingTriedInTheBackground() {
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT
        )) {
            assertTrue("$code", VodRecovery.healsFrom(code, null))
        }
        // The server failing, and a provider still counting the screen the Wi-Fi dropped.
        for (status in listOf(408, 500, 503, 403, 429, 458, 509)) {
            assertTrue("HTTP $status", VodRecovery.healsFrom(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
    }

    @Test
    fun aMissingFilmOrAnAccountNotServedIsNotTriedInTheBackground() {
        for (status in listOf(401, 402, 404, 410)) {
            assertFalse("HTTP $status", VodRecovery.healsFrom(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, status))
        }
        for (code in listOf(
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        )) {
            assertFalse("$code", VodRecovery.healsFrom(code, null))
        }
    }

    @Test
    fun aProviderRefusingTheAccountIsAskedLessOften() {
        assertEquals(VodRecovery.HEAL_ROUND_MS, VodRecovery.healRoundMs(null))
        assertEquals(VodRecovery.HEAL_ROUND_MS, VodRecovery.healRoundMs(503))
        for (status in listOf(403, 429, 458, 509)) {
            assertEquals("HTTP $status", VodRecovery.REFUSED_HEAL_ROUND_MS, VodRecovery.healRoundMs(status))
        }
    }

    @Test
    fun aStallThatFillsUpIsWaitedForAndOneThatDoesNotIsReconnected() {
        // Stuck from the start: said at 8 s, reconnected at the look 28 s in.
        var stuck = VodRecovery.stuckAfter(0, filledMs = 0, windowMs = VodRecovery.STALL_NOTICE_MS)
        assertEquals(8_000L, stuck)
        stuck = VodRecovery.stuckAfter(stuck, filledMs = 100, windowMs = VodRecovery.STALL_CHECK_MS)
        assertTrue(stuck < VodRecovery.STALL_RECONNECT_MS)
        stuck = VodRecovery.stuckAfter(stuck, filledMs = 0, windowMs = VodRecovery.STALL_CHECK_MS)
        assertTrue(stuck >= VodRecovery.STALL_RECONNECT_MS)
        // A slow line that fills a little at each look is never reconnected.
        var slow = 0L
        repeat(20) {
            slow = VodRecovery.stuckAfter(slow, filledMs = 600, windowMs = VodRecovery.STALL_CHECK_MS)
            assertEquals(0L, slow)
        }
    }

    /** What the film player does with a jump of the position, and then at the end it comes to. */
    private class Item {
        var reachedMs: Long? = null

        fun jumped(reason: Int, toMs: Long) {
            if (VodRecovery.movesReached(reason)) reachedMs = toMs
        }

        fun endedEarly(reportedMs: Long, durationMs: Long): Boolean =
            VodRecovery.endedEarly(VodRecovery.endPosition(reportedMs, reachedMs, SAMPLE_MS), durationMs, null)
    }

    @Test
    fun thirtySecondsOnNearTheEndIsTheEndNotACutOff() {
        val length = 6_000_000L
        val item = Item().apply { reachedMs = length - 20_000L }
        // +30 s, which the player stops at the film's length, and the end it comes to at once.
        item.jumped(Player.DISCONTINUITY_REASON_SEEK, length)
        assertFalse(item.endedEarly(reportedMs = length, durationMs = length))

        val adjusted = Item().apply { reachedMs = length - 25_000L }
        adjusted.jumped(Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT, length - 2_000L)
        assertFalse(adjusted.endedEarly(reportedMs = length, durationMs = length))
    }

    @Test
    fun anEpisodeLeftForTheNextOneStillEndsWhereItWasLastSeen() {
        val length = 2_700_000L
        val item = Item().apply { reachedMs = 1_200_000L }
        // Moving on, Media3 says the one before was played to its length.
        item.jumped(Player.DISCONTINUITY_REASON_AUTO_TRANSITION, 0L)
        assertEquals(1_200_000L + SAMPLE_MS * 2, VodRecovery.endPosition(length, item.reachedMs, SAMPLE_MS))
        assertTrue("cut off", item.endedEarly(reportedMs = length, durationMs = length))
        assertEquals("never seen playing: as reported", length, VodRecovery.endPosition(length, null, SAMPLE_MS))
    }

    @Test
    fun aFilmKeepsAPhonesScreenOnOnlyWhileItPlaysOrIsAboutTo() {
        assertTrue(VodRecovery.keepsScreenOn(Player.STATE_READY, playWhenReady = true, reconnecting = false, failed = false))
        assertTrue("loading", VodRecovery.keepsScreenOn(Player.STATE_BUFFERING, true, false, false))
        assertTrue("waiting to start again by itself", VodRecovery.keepsScreenOn(Player.STATE_IDLE, true, true, false))

        assertFalse("paused", VodRecovery.keepsScreenOn(Player.STATE_READY, false, false, false))
        assertFalse("paused for a while, its connection let go", VodRecovery.keepsScreenOn(Player.STATE_IDLE, false, false, false))
        assertFalse("at its end", VodRecovery.keepsScreenOn(Player.STATE_ENDED, true, false, false))
        assertFalse("on the error screen", VodRecovery.keepsScreenOn(Player.STATE_IDLE, true, false, true))
    }

    private companion object {
        const val SAMPLE_MS = 500L
    }
}
