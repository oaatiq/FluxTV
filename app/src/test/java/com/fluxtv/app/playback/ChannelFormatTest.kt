package com.fluxtv.app.playback

import com.fluxtv.app.playback.PlayedChannel.Answer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Channels whose address does not say what they are: HLS at one with no extension or at ".m3u", or a
 * plain stream at ".m3u". Which of the two a channel is, the player finds out, and an answer that came
 * at the wrong moment must not settle it: in 2.1 and 2.2 a single web page in place of an HLS
 * channel's playlist had it opened as a plain stream from then on, so that it never came back until
 * the Viewer tuned it again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChannelFormatTest {

    private val noExtension = "/live/u/p/1"
    private val m3u = "/live/u/p/1.m3u"

    /** [block] for an HLS channel that has played before, and plays now. */
    private fun playing(path: String, block: PlayedChannel.() -> Unit) = PlayedChannel(path).use {
        it.tune()
        it.assertPlays(5_000, "the channel at $path, for the first time")
        it.run(3_000)
        it.block()
    }

    private fun PlayedChannel.assertNeverSaidNotOn() =
        assertFalse("said not to be on\n${told()}", history.any { "is not on" in it || "Recovery exhausted" in it })

    @Test
    fun aPageInPlaceOfOneUpdateOfThePlaylistIsGotOverAtOnce() {
        for (path in listOf(noExtension, m3u)) playing(path) {
            next += Answer.PAGE
            // It plays out what it has, stops, and is connected again.
            assertTrue(run(40_000) { phase == PlaybackPhase.RECOVERING } < 40_000)
            assertPlays(4_000, "$path after one page")
            run(15_000)
            assertEquals("$path plays on\n${told()}", PlaybackPhase.PLAYING, phase)
            assertNeverSaidNotOn()
            assertFalse("it was HLS a moment ago, and is not tried as anything else\n${told()}", history.any { "opening its address as it is" in it })
        }
    }

    @Test
    fun aPageWhenTheChannelIsTunedAgainIsGotOver() {
        for ((path, pages) in listOf(noExtension to 1, m3u to 2, noExtension to 3)) playing(path) {
            controller.onStop()
            run(1_000)
            controller.onResume()
            repeat(pages) { next += Answer.PAGE }
            tune()
            assertPlays(12_000, "$path after $pages pages")
            assertNeverSaidNotOn()
        }
    }

    @Test
    fun aChannelIsBackWithinABackgroundTryOfAnOutageEnding() {
        for (path in listOf(noExtension, m3u)) playing(path) {
            usual = Answer.PAGE
            run(100_000)
            assertEquals("$path during the outage\n${told()}", PlaybackPhase.FAILED, phase)
            val before = asked.size
            run(90_000)
            assertTrue("no more than two requests every 30 s\n${told()}", asked.size - before <= 6)
            usual = Answer.HLS
            assertPlays(35_000, "$path once the provider sends it again")
        }
    }

    @Test
    fun aChannelNeverPlayedIsFoundWhateverCameFirst() {
        for (path in listOf(noExtension, m3u)) for (pages in 0..4) PlayedChannel(path).use {
            repeat(pages) { _ -> it.next += Answer.PAGE }
            it.tune()
            it.assertPlays(20_000, "$path after $pages pages")
            it.assertNeverSaidNotOn()
        }
        // The address as it is gets the playlist, so it is HLS; and then a page as it is opened as that.
        PlayedChannel(noExtension).use {
            it.next += listOf(Answer.HLS, Answer.PAGE)
            it.tune()
            it.assertPlays(8_000, "a page for the try as HLS")
        }
    }

    @Test
    fun aChannelThatIsAPlainStreamNowPlaysAndIsOpenedAsOneFromThenOn() {
        for (path in listOf(noExtension, m3u)) playing(path) {
            controller.onStop()
            run(1_000)
            controller.onResume()
            usual = Answer.PLAIN
            tune()
            assertPlays(5_000, "$path, a plain stream since")
            controller.onStop()
            run(1_000)
            controller.onResume()
            val before = asked.size
            tune()
            assertPlays(5_000, "$path, tuned again")
            assertEquals("opened as what it is at the first try\n${told()}", 1, asked.size - before)
        }
    }

    @Test
    fun anAddressThatSaysHlsIsNeverOpenedAsAnythingElse() {
        playing("/live/u/p/1.m3u8") {
            usual = Answer.PAGE
            run(100_000)
            assertEquals(told(), PlaybackPhase.FAILED, phase)
            usual = Answer.HLS
            assertPlays(35_000, "an .m3u8 address once the provider sends it again")
            assertFalse(told(), history.any { "opening its address as it is" in it || "trying it as HLS" in it })
        }
    }
}
