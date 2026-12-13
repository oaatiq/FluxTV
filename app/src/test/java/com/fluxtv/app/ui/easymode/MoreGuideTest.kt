package com.fluxtv.app.ui.easymode

import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.guide.NowNext
import com.fluxtv.app.data.guide.Programme
import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreGuideTest {

    private val minute = 60_000L
    private val news = Programme(0, 30 * minute, "News")
    private val film = Programme(30 * minute, 120 * minute, "Film")
    private val late = Programme(150 * minute, 180 * minute, "Late news")

    private fun guide(updatedAtMs: Long = 1L, playlistId: String? = "p1", programmes: Map<String, List<Programme>> = emptyMap()) =
        Guide(byKey = programmes, updatedAtMs = updatedAtMs, sources = emptyList(), playlistId = playlistId, channelCount = programmes.size)

    private fun channel(name: String) = Channel(stableId = "u:$name", number = 1, name = name, url = "http://example.test/$name")

    // Where the guide stands

    @Test
    fun aGuideForThisPlaylistIsReadyEvenWhileANewOneLoadsOrFailed() {
        assertEquals(GuideReadiness.READY, guideReadiness(guide(), "p1", loading = false, problem = null, hasSource = true))
        assertEquals(GuideReadiness.READY, guideReadiness(guide(), "p1", loading = true, problem = null, hasSource = true))
        assertEquals(GuideReadiness.READY, guideReadiness(guide(), "p1", loading = false, problem = "timed out", hasSource = true))
    }

    @Test
    fun withoutAGuideItIsLoadingUntilATryFails() {
        val none = guide(updatedAtMs = 0L, playlistId = null)
        // Before the first try (20 s after the first channel plays) and during it.
        assertEquals(GuideReadiness.LOADING, guideReadiness(none, "p1", loading = false, problem = null, hasSource = true))
        assertEquals(GuideReadiness.LOADING, guideReadiness(none, "p1", loading = true, problem = "timed out", hasSource = true))
        assertEquals(GuideReadiness.FAILED, guideReadiness(none, "p1", loading = false, problem = "timed out", hasSource = true))
    }

    @Test
    fun anotherPlaylistsGuideIsNotThisOnes() {
        assertEquals(GuideReadiness.LOADING, guideReadiness(guide(playlistId = "p2"), "p1", loading = false, problem = null, hasSource = true))
    }

    @Test
    fun aPlaylistThatNamesNoGuideHasNone() {
        val none = guide(updatedAtMs = 0L, playlistId = null)
        assertEquals(GuideReadiness.NONE_SET, guideReadiness(none, "p1", loading = false, problem = null, hasSource = false))
        assertEquals(GuideReadiness.NONE_SET, guideReadiness(none, "p1", loading = false, problem = "old", hasSource = false))
    }

    // What More shows

    @Test
    fun theProgrammeOnNowWithTheNextOne() {
        val more = moreGuideFor(GuideReadiness.READY, found = true, nowNext = NowNext(news, film))
        more as MoreGuide.Showing
        assertSame(news, more.now)
        assertSame(film, more.next)
    }

    @Test
    fun eachReasonForNoProgrammeIsToldApart() {
        assertEquals(GuideGap.NO_GUIDE_SET, gap(moreGuideFor(GuideReadiness.NONE_SET, found = false, nowNext = null)))
        assertEquals(GuideGap.LOADING, gap(moreGuideFor(GuideReadiness.LOADING, found = false, nowNext = null)))
        assertEquals(GuideGap.COULD_NOT_LOAD, gap(moreGuideFor(GuideReadiness.FAILED, found = false, nowNext = null)))
        assertEquals(GuideGap.NO_MATCH, gap(moreGuideFor(GuideReadiness.READY, found = false, nowNext = null)))
        assertEquals(GuideGap.NOTHING_NOW, gap(moreGuideFor(GuideReadiness.READY, found = true, nowNext = null)))
    }

    @Test
    fun aGapInTheGuideSaysWhatComesNextWhenItKnows() {
        val withNext = moreGuideFor(GuideReadiness.READY, found = true, nowNext = NowNext(null, late)) as MoreGuide.Missing
        assertEquals(GuideGap.NOTHING_NOW, withNext.gap)
        assertSame(late, withNext.next)
        val without = moreGuideFor(GuideReadiness.READY, found = true, nowNext = null) as MoreGuide.Missing
        assertNull(without.next)
    }

    @Test
    fun onlyAGapInAGuideThatHasTheChannelShowsNext() {
        for (readiness in listOf(GuideReadiness.NONE_SET, GuideReadiness.LOADING, GuideReadiness.FAILED)) {
            val more = moreGuideFor(readiness, found = true, nowNext = NowNext(null, late)) as MoreGuide.Missing
            assertNull(more.next)
        }
    }

    @Test
    fun fromTheGuideItself() {
        val g = guide(programmes = mapOf("n:m6" to listOf(news, film, late)))
        val m6 = channel("M6")
        fun at(ms: Long) = moreGuideFor(GuideReadiness.READY, g.nowAndNext(m6, ms) != null || g.programmesFor(m6) != null, g.nowAndNext(m6, ms))
        assertEquals("News", (at(10 * minute) as MoreGuide.Showing).now.title)
        // When News ends, Film is on, without anything asked for again.
        assertEquals("Film", (at(30 * minute) as MoreGuide.Showing).now.title)
        // Between Film and Late news: nothing now, Late news next.
        val gap = at(130 * minute) as MoreGuide.Missing
        assertEquals(GuideGap.NOTHING_NOW, gap.gap)
        assertEquals("Late news", gap.next?.title)
        // After the guide's last programme: still a channel it has, with nothing now nor next.
        val over = at(200 * minute) as MoreGuide.Missing
        assertEquals(GuideGap.NOTHING_NOW, over.gap)
        assertNull(over.next)
        // A channel the guide does not have.
        val other = channel("Unknown")
        assertEquals(GuideGap.NO_MATCH, gap(moreGuideFor(GuideReadiness.READY, g.programmesFor(other) != null, g.nowAndNext(other, 10 * minute))))
    }

    private fun gap(more: MoreGuide) = (more as MoreGuide.Missing).gap

    // What it says

    @Test
    fun theWordsForEachReason() {
        val unavailable = "Programme information unavailable"
        assertEquals(unavailable, gapMessage(GuideGap.NO_GUIDE_SET).heading)
        assertEquals("This playlist has no TV guide.", gapMessage(GuideGap.NO_GUIDE_SET).line)
        assertEquals("No TV guide information is available for this channel.", gapMessage(GuideGap.NO_MATCH).line)
        assertTrue(gapMessage(GuideGap.COULD_NOT_LOAD).line.startsWith("The TV guide could not be loaded."))
        assertTrue(gapMessage(GuideGap.COULD_NOT_LOAD).line.endsWith("will try again automatically."))
        assertEquals("Loading programme information", gapMessage(GuideGap.LOADING).heading)
        assertEquals("You can watch TV while the guide loads.", gapMessage(GuideGap.LOADING).line)
        assertEquals("No programme information is available for the current time.", gapMessage(GuideGap.NOTHING_NOW).line)
        assertEquals(5, GuideGap.values().map { gapMessage(it).line }.toSet().size)
    }

    @Test
    fun theTimeLeftSaysLeft() {
        assertEquals("15 min left", timeLeftText(endMs = 15 * minute, nowMs = 0))
        // The minute under way counts: never "0 min".
        assertEquals("1 min left", timeLeftText(endMs = 30_000, nowMs = 0))
        assertEquals("15 min left", timeLeftText(endMs = 15 * minute, nowMs = 1))
        assertEquals("59 min left", timeLeftText(endMs = 59 * minute, nowMs = 0))
        assertEquals("1 h left", timeLeftText(endMs = 60 * minute, nowMs = 0))
        assertEquals("1 h 40 min left", timeLeftText(endMs = 100 * minute, nowMs = 0))
        assertEquals("2 h left", timeLeftText(endMs = 120 * minute, nowMs = 0))
        assertNull(timeLeftText(endMs = 10 * minute, nowMs = 10 * minute))
        assertNull(timeLeftText(endMs = 10 * minute, nowMs = 11 * minute))
    }

    @Test
    fun howMuchHasGone() {
        assertEquals(0f, programmeProgress(news, -minute), 0f)
        assertEquals(0.5f, programmeProgress(news, 15 * minute), 0.001f)
        assertEquals(1f, programmeProgress(news, 40 * minute), 0f)
        // A programme with no length does not divide by nothing.
        assertEquals(1f, programmeProgress(Programme(5, 5, "Blip"), 10), 0f)
    }
}
