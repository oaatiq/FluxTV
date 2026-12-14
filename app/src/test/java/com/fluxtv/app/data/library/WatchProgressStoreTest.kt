package com.fluxtv.app.data.library

import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** What was watched, kept in its file, when it is changed before the file has been read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WatchProgressStoreTest {

    private val context = RuntimeEnvironment.getApplication()

    // Writes are finished when each call returns.
    private fun store() = WatchProgressStore(context, Dispatchers.Unconfined)

    private fun film(playlistId: String, id: String, positionMs: Long = 600_000L) = WatchEntry(
        playlistId = playlistId, kind = WatchEntry.KIND_MOVIE, id = id, title = "Film $id",
        positionMs = positionMs, durationMs = 6_000_000L, updatedAtMs = positionMs
    )

    /** What a later start reads. */
    private fun saved(): List<String> = store().apply { load() }.entries.value.map { "${it.playlistId}/${it.id}" }.sorted()

    @Before
    fun twoPlaylistsWatched() {
        File(context.filesDir, "watch_progress.json").delete()
        store().apply {
            load()
            record(film("home", "1"))
            record(film("home", "2"))
            record(film("cabin", "3"))
        }
        assertEquals(listOf("cabin/3", "home/1", "home/2"), saved())
    }

    @Test
    fun aPlaylistDeletedBeforeItsFilmsWereOpenedTakesThemWithIt() {
        val store = store()
        store.forgetPlaylist("home")
        assertEquals(listOf("cabin/3"), store.entries.value.map { "${it.playlistId}/${it.id}" })
        assertEquals(listOf("cabin/3"), saved())
    }

    @Test
    fun aFilmWatchedBeforeTheFileWasReadKeepsWhatTheFileHeld() {
        store().record(film("home", "1", positionMs = 1_200_000L))
        assertEquals(listOf("cabin/3", "home/1", "home/2"), saved())
        assertEquals(1_200_000L, store().apply { load() }.entry("home", WatchEntry.KIND_MOVIE, "1")!!.positionMs)
    }

    @Test
    fun aFilmTakenOffBeforeTheFileWasReadDoesNotComeBack() {
        store().forget("home", WatchEntry.KIND_MOVIE, "2")
        assertEquals(listOf("cabin/3", "home/1"), saved())
    }

    @Test
    fun aPlaylistWithNothingWatchedChangesNothing() {
        val file = File(context.filesDir, "watch_progress.json")
        val before = file.readBytes()
        val modified = file.lastModified()
        store().forgetPlaylist("never used")
        assertEquals(modified, file.lastModified())
        assertEquals(before.toList(), file.readBytes().toList())
    }
}
