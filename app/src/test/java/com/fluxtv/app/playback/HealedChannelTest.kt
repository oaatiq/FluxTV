package com.fluxtv.app.playback

import com.fluxtv.app.playback.PlayedChannel.Answer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A channel that a background try has just brought back, and that stops again within seconds: a
 * provider coming back is not steady at once. The screen then said for another 30 s that the channel
 * was not on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HealedChannelTest {

    /** [block] for a channel said not to be on, and then brought back by a background try as [answer]. */
    private fun healed(answer: Answer, block: PlayedChannel.() -> Unit) = PlayedChannel("/live/u/p/1.m3u8".takeIf { answer == Answer.HLS } ?: "/live/u/p/1.ts").use {
        it.usual = Answer.BUSY
        it.tune()
        it.run(10_000) { it.phase == PlaybackPhase.FAILED }
        assertEquals(it.told(), PlaybackPhase.FAILED, it.phase)
        it.usual = answer
        it.assertPlays(35_000, "brought back by a background try")
        it.block()
    }

    @Test
    fun aStopSecondsLaterIsGotOverAtOnce() = healed(Answer.HLS) {
        // One update of the playlist goes wrong: the channel plays out what it has, and stops.
        next += Answer.PAGE
        val played = run(20_000) { phase != PlaybackPhase.PLAYING }
        assertTrue("stopped after $played ms, before it counts as steady\n${told()}", played < 20_000)
        assertEquals("tried again rather than said not to be on\n${told()}", PlaybackPhase.RECOVERING, phase)
        assertPlays(3_000, "after one quick retry")
        run(10_000)
        assertEquals(told(), PlaybackPhase.PLAYING, phase)
    }

    @Test
    fun aChannelThatNeverPlaysForLongIsStillAskedForSparingly() = healed(Answer.PLAIN) {
        // Five seconds at each connection, and the provider closes it.
        val before = asked.size
        run(180_000)
        assertTrue("twice a round at most\n${told()}", asked.size - before in 4..10)
    }
}
