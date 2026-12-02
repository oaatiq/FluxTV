package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryPolicyTest {

    /** The quick retries [problem] gets, and their pauses. */
    private fun pauses(problem: PlaybackProblem): List<Long> {
        val policy = RecoveryPolicy()
        val out = ArrayList<Long>()
        while (policy.canRetry(problem)) out.add(policy.nextDelayMs())
        return out
    }

    @Test
    fun mostProblemsGetSixQuickRetriesWithGrowingPauses() {
        val expected = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L)
        assertEquals(expected, pauses(PlaybackProblem.CONNECTION))
        assertEquals(expected, pauses(PlaybackProblem.REFUSED))
        assertEquals(expected, pauses(PlaybackProblem.UNAVAILABLE))
    }

    @Test
    fun aChannelTheProviderDoesNotHaveGetsTwo() {
        assertEquals(listOf(1_000L, 2_000L), pauses(PlaybackProblem.GONE))
    }

    @Test
    fun retriesSpentOnAnotherProblemCountForAMissingChannel() {
        val policy = RecoveryPolicy()
        repeat(3) { policy.nextDelayMs() }
        assertFalse(policy.canRetry(PlaybackProblem.GONE))
        assertTrue(policy.canRetry(PlaybackProblem.CONNECTION))
        policy.reset()
        assertTrue(policy.canRetry(PlaybackProblem.GONE))
    }
}
