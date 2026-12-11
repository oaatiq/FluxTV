package com.fluxtv.app.playback

import com.fluxtv.app.playback.SoundFaultEpisodes.End
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sound's faults in the history: once per episode, and how each ended. */
class SoundFaultEpisodesTest {

    private val episodes = SoundFaultEpisodes(quietMs = 10_000)
    private val output = "Sound output"
    private val jump = "UnexpectedDiscontinuityException"

    @Test
    fun aRunOfFaultsIsWrittenOnceAndAgainAfterTheSoundRecovered() {
        assertTrue(episodes.fault(output, jump, 1_000))
        assertFalse(episodes.fault(output, jump, 3_000))
        assertFalse(episodes.fault(output, jump, 5_000))
        // Playing since before the first: over 10 s after the last fault.
        assertEquals(emptyList<SoundFaultEpisodes.Ended>(), episodes.recovered(14_999, playingSinceMs = 500))
        val ended = episodes.recovered(15_000, playingSinceMs = 500).single()
        assertEquals(SoundFaultEpisodes.Ended(output, jump, 3, 4_000, End.RECOVERED, restarted = false), ended)
        assertEquals(
            "Sound output fault over (UnexpectedDiscontinuityException, 3 faults in 4 s): Media3 recovered by itself, the sound playing on",
            ended.describe("FluxTV")
        )
        // The same fault later is a new episode, written again.
        assertTrue(episodes.fault(output, jump, 60_000))
    }

    @Test
    fun soundThatStoppedMeanwhileCountsOnlyFromWhenItPlaysAgain() {
        episodes.fault(output, jump, 1_000)
        // Not playing: nothing ends, and nothing to look at until it plays.
        assertEquals(emptyList<SoundFaultEpisodes.Ended>(), episodes.recovered(30_000, playingSinceMs = 0))
        assertNull(episodes.nextCheckMs(playingSinceMs = 0))
        // Playing again at 25 s: ten seconds from then.
        assertEquals(35_000L, episodes.nextCheckMs(playingSinceMs = 25_000))
        assertEquals(emptyList<SoundFaultEpisodes.Ended>(), episodes.recovered(34_000, playingSinceMs = 25_000))
        assertEquals(1, episodes.recovered(35_000, playingSinceMs = 25_000).size)
        assertNull(episodes.nextCheckMs(playingSinceMs = 25_000))
    }

    @Test
    fun eachKindIsItsOwnEpisode() {
        assertTrue(episodes.fault(output, jump, 1_000))
        assertTrue(episodes.fault(output, "WriteException", 2_000))
        assertTrue(episodes.fault("Sound decoder", "CodecException", 2_000))
        assertFalse(episodes.fault(output, "WriteException", 8_000))
        assertEquals(11_000L, episodes.nextCheckMs(playingSinceMs = 500))
        val first = episodes.recovered(12_000, playingSinceMs = 500)
        assertEquals(listOf(jump, "CodecException"), first.map { it.error })
        assertEquals(listOf("WriteException"), episodes.recovered(18_000, playingSinceMs = 500).map { it.error })
    }

    @Test
    fun aRetryKeepsTheEpisodeOpenAndItsRecoveryIsSaid() {
        episodes.fault(output, jump, 1_000)
        episodes.restarted()
        val restarted = episodes.recovered(20_000, playingSinceMs = 5_000).single()
        assertTrue(restarted.restarted)
        assertTrue(restarted.describe("FluxTV"), restarted.describe("FluxTV").endsWith("1 fault): the sound plays again since FluxTV restarted the channel"))
    }

    @Test
    fun anErrorTheSoundStoppedWithLeavesItOpenForTheRetry() {
        episodes.fault(output, "InitializationException", 30_000)
        // Media3 stops the channel with the sound's error; FluxTV restarts it.
        episodes.stoppedByError()
        assertEquals(emptyList<SoundFaultEpisodes.Ended>(), episodes.recovered(31_000, playingSinceMs = 0))
        episodes.restarted()
        // The restart plays, and the sound plays on: recovered, said with both.
        val ended = episodes.recovered(45_000, playingSinceMs = 34_000).single()
        assertEquals(End.RECOVERED, ended.end)
        assertTrue(ended.stoppedByError && ended.restarted)
        assertEquals(
            "Sound output fault over (InitializationException, 1 fault): Media3 did not recover (it stopped the " +
                "channel with an error); the sound plays again since FluxTV restarted it",
            ended.describe("FluxTV")
        )
    }

    @Test
    fun aChannelChangeEndsWhatIsStillOpen() {
        episodes.fault(output, jump, 40_000)
        assertTrue(episodes.endAll(End.LEFT).single().describe("FluxTV").endsWith("not over when the channel was changed or stopped"))
        episodes.fault(output, jump, 50_000)
        episodes.stoppedByError()
        assertTrue(episodes.endAll(End.LEFT).single().describe("FluxTV").endsWith("(Media3 had stopped it with an error)"))
        assertEquals(emptyList<SoundFaultEpisodes.Ended>(), episodes.endAll(End.LEFT))
    }
}
