package com.fluxtv.app.data.library

import com.fluxtv.app.data.xtream.LibraryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchRulesTest {

    private fun film(id: String, position: Long, duration: Long, at: Long, playlist: String = "p1") =
        WatchEntry(playlist, WatchEntry.KIND_MOVIE, id, "Film $id", positionMs = position, durationMs = duration, updatedAtMs = at)

    private fun episode(id: String, series: String, position: Long, duration: Long, at: Long) =
        WatchEntry("p1", WatchEntry.KIND_EPISODE, id, "Series $series", seriesId = series, season = 1, episode = id.toInt(),
            positionMs = position, durationMs = duration, updatedAtMs = at)

    private val hour = 3_600_000L

    @Test
    fun theClosingCreditsCountAsTheEnd() {
        // Two hours: the last 6 minutes. Ten minutes: the last 30 seconds.
        assertFalse(WatchRules.finished(2 * hour - 7 * 60_000, 2 * hour))
        assertTrue(WatchRules.finished(2 * hour - 5 * 60_000, 2 * hour))
        assertFalse(WatchRules.finished(9 * 60_000, 10 * 60_000))
        assertTrue(WatchRules.finished(9 * 60_000 + 31_000, 10 * 60_000))
        // A length not known yet finishes nothing.
        assertFalse(WatchRules.finished(5 * hour, 0))
    }

    @Test
    fun resumesWhatWasWatchedForAWhileAndNotFinished() {
        assertEquals(0L, WatchRules.resumeAtMs(null))
        assertEquals(0L, WatchRules.resumeAtMs(film("1", 20_000, hour, 0)))
        assertEquals(1_200_000L, WatchRules.resumeAtMs(film("1", 1_200_000, hour, 0)))
        assertEquals(0L, WatchRules.resumeAtMs(film("1", hour - 1_000, hour, 0)))
        assertEquals(90_000L, WatchRules.resumeAtMs(film("1", 90_000, 0, 0)))
    }

    @Test
    fun theBarShowsHowMuchWasWatched() {
        assertNull(WatchRules.fraction(film("1", 10_000, hour, 0)))
        assertNull(WatchRules.fraction(film("1", 90_000, 0, 0)))
        assertEquals(0.5f, WatchRules.fraction(film("1", hour / 2, hour, 0))!!, 0.001f)
        assertEquals(1f, WatchRules.fraction(film("1", hour, hour, 0))!!, 0.001f)
    }

    @Test
    fun continueWatchingListsFilmsStartedAndNotFinishedMostRecentFirst() {
        val all = listOf(
            film("old", 600_000, hour, at = 1),
            film("new", 600_000, hour, at = 3),
            film("done", hour, hour, at = 4),
            film("barely", 5_000, hour, at = 5),
            film("other", 600_000, hour, at = 6, playlist = "p2")
        )
        assertEquals(listOf("new", "old"), WatchRules.continueWatching(all, "p1", LibraryKind.MOVIES).map { it.id })
    }

    @Test
    fun continueWatchingListsEachSeriesOnceByItsLastEpisode() {
        val all = listOf(
            episode("1", "A", hour, hour, at = 1),
            episode("2", "A", 600_000, hour, at = 5),
            episode("7", "B", hour, hour, at = 3)
        )
        val shown = WatchRules.continueWatching(all, "p1", LibraryKind.SERIES)
        assertEquals(listOf("A", "B"), shown.map { it.seriesId })
        assertEquals("2", shown[0].id)
        // A series whose last episode was finished is still there: its next one is to watch.
        assertEquals("7", shown[1].id)
        assertTrue(WatchRules.continueWatching(all, "p1", LibraryKind.MOVIES).isEmpty())
    }

    @Test
    fun recordingReplacesTheSameFilmAndKeepsTheNewest() {
        var all = listOf(film("1", 60_000, hour, at = 1))
        all = WatchRules.recorded(all, film("1", 120_000, hour, at = 2))
        assertEquals(1, all.size)
        assertEquals(120_000L, all.single().positionMs)
        // The same id in another playlist is another film.
        all = WatchRules.recorded(all, film("1", 60_000, hour, at = 3, playlist = "p2"))
        assertEquals(2, all.size)

        var many = (1..WatchRules.MAX_ENTRIES).map { film("$it", 60_000, hour, at = it.toLong()) }
        many = WatchRules.recorded(many, film("new", 60_000, hour, at = 10_000))
        assertEquals(WatchRules.MAX_ENTRIES, many.size)
        assertTrue(many.none { it.id == "1" })
        assertTrue(many.any { it.id == "new" })
    }
}
