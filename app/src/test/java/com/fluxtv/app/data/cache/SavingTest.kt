package com.fluxtv.app.data.cache

import com.fluxtv.app.AtomicFileBeforeAndroid11
import com.fluxtv.app.data.guide.GuideOutcome
import com.fluxtv.app.data.guide.GuideRepository
import com.fluxtv.app.data.library.WatchEntry
import com.fluxtv.app.data.library.WatchProgressStore
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.remote.PlaylistFetcher
import com.fluxtv.app.data.repository.ChannelRepository
import com.fluxtv.app.data.repository.RefreshOutcome
import com.fluxtv.app.data.settings.SavedPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * What is saved is there after a restart: the channels, a list held back, the programme guide and how
 * far a film was watched. Each of these on the AtomicFile of the Android version the class says, for
 * the two ways there are of replacing a file: 2.1 and 2.2 counted on one of them, and saved nothing on
 * Android 10 and older.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
abstract class SavingTest {

    protected val context = RuntimeEnvironment.getApplication()!!

    @Before
    fun startClean() {
        context.filesDir.listFiles()?.forEach { it.delete() }
    }

    protected fun channel(n: Int) = Channel(stableId = "u:$n", number = n, name = "Channel $n", url = "http://example.test/$n", group = "News")
    protected fun list(count: Int, updatedAtMs: Long) = CachedPlaylist((1..count).map(::channel), updatedAtMs, "Home", "p1")

    /** The names in the app's folder: what a save leaves besides the file itself would stay for good. */
    protected fun files(): List<String> = context.filesDir.list()!!.sorted()

    /** What a later start reads. */
    private fun read() = PlaylistCache(context).load()?.let { it.channels.size to it.updatedAtMs }

    @Test
    fun theChannelsAreThereAfterARestartTheFirstTimeAndEachTimeAfter() {
        val cache = PlaylistCache(context)
        cache.save(list(5, 1L))
        assertEquals(5 to 1L, read())
        cache.save(list(9, 2L))
        assertEquals(9 to 2L, read())
        PlaylistCache(context).save(list(3, 3L))
        assertEquals(3 to 3L, read())
        assertEquals(listOf("playlist_cache.json"), files())
    }

    @Test
    fun aSaveThatFailsLeavesTheChannelsBefore() {
        PlaylistCache(context).save(list(4, 1L))
        PlaylistCache(context).apply { allocating = { if (it == PlaylistCache.WRITING) throw OutOfMemoryError("test") } }.save(list(8, 2L))
        assertEquals(4 to 1L, read())
        PlaylistCache(context).save(list(8, 3L))
        assertEquals("and the next one is saved", 8 to 3L, read())
        assertEquals(listOf("playlist_cache.json"), files())
    }

    @Test
    fun aRefreshBringsItsChannelsToTheNextStart() = runBlocking {
        val source = File(context.cacheDir, "source.m3u")
        val playlist = SavedPlaylist(id = "p1", name = "Home", url = source.absolutePath, type = "file")
        for (count in listOf(40, 45)) {
            source.writeText("#EXTM3U\n" + (1..count).joinToString("") { "#EXTINF:-1 group-title=\"All\",Channel $it\nhttp://p.example/live/u/p/$it.ts\n" })
            val now = ChannelRepository(PlaylistCache(context), PlaylistFetcher(context))
            now.loadFromCache("p1")
            assertTrue(now.refresh(playlist) is RefreshOutcome.Success)

            val later = ChannelRepository(PlaylistCache(context), PlaylistFetcher(context))
            later.loadFromCache("p1")
            assertEquals(now.channels.value, later.channels.value)
            assertEquals(count, later.channels.value.size)
        }
    }

    @Test
    fun aListHeldBackIsRememberedReplacedAndForgotten() {
        val first = HeldBackList("p1", 1L, 2, 3L, 4L, 5)
        val second = HeldBackList("p1", 6L, 7, 8L, 9L, 10)
        PlaylistCache(context).saveHeldBack(first)
        assertEquals(first, PlaylistCache(context).loadHeldBack())
        PlaylistCache(context).saveHeldBack(second)
        assertEquals(second, PlaylistCache(context).loadHeldBack())
        PlaylistCache(context).saveHeldBack(null)
        assertNull(PlaylistCache(context).loadHeldBack())
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun theProgrammeGuideIsThereAfterARestart() = runBlocking {
        val tf1 = Channel(stableId = "u:TF1", number = 1, name = "TF1", url = "http://example.test/tf1", tvgId = "tf1.fr")
        for (title in listOf("Journal", "Le 13 heures")) {
            val source = File(context.cacheDir, "guide.xml").apply { writeText(xmltv(title)) }
            val now = GuideRepository(context) { OkHttpClient() }
            assertTrue(now.refresh(listOf(source.path), "p1", listOf(tf1), "test") is GuideOutcome.Loaded)

            val later = GuideRepository(context) { OkHttpClient() }
            later.loadFromCache("p1")
            assertEquals(title, later.guide.value.nowAndNext(tf1, System.currentTimeMillis())?.now?.title)
        }
        assertEquals(listOf("guide_cache.json"), files())
    }

    @Test
    fun whereAFilmWasStoppedIsThereAfterARestart() {
        // Writes are finished when each call returns.
        fun store() = WatchProgressStore(context, Dispatchers.Unconfined).apply { load() }
        val store = store()
        for (minutes in 10L..12L) {
            store.record(
                WatchEntry(
                    playlistId = "p1", kind = WatchEntry.KIND_MOVIE, id = "1", title = "Film",
                    positionMs = minutes * 60_000L, durationMs = 6_000_000L, updatedAtMs = minutes
                )
            )
            val saved = store().entry("p1", WatchEntry.KIND_MOVIE, "1")
            assertNotNull("after $minutes min", saved)
            assertEquals(minutes * 60_000L, saved!!.positionMs)
        }
        assertEquals(listOf("watch_progress.json"), files())
    }

    /** What is beside the saved channels while new ones are written. */
    protected fun besideWhileSaving(): List<String> {
        PlaylistCache(context).save(list(2, 1L))
        var during = emptyList<String>()
        PlaylistCache(context).apply { allocating = { if (it == PlaylistCache.WRITING) during = files() } }.save(list(3, 2L))
        return during
    }

    private fun xmltv(title: String): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        fun at(offsetMs: Long) = format.format(Date(now + offsetMs))
        return "<?xml version=\"1.0\"?><tv><channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>" +
            "<programme channel=\"tf1.fr\" start=\"${at(-1_800_000)}\" stop=\"${at(1_800_000)}\"><title>$title</title></programme></tv>"
    }
}

/** Android 11 and later: the new file is written beside the old one, then takes its place. */
class SavingSinceAndroid11Test : SavingTest() {

    @Test
    fun thisIsTheAtomicFileOfAndroid11() {
        assertEquals(listOf("playlist_cache.json", "playlist_cache.json.new"), besideWhileSaving())
    }
}

/** Android 7 to 10: the old file is set aside, and the new one written in its place. */
@Config(shadows = [AtomicFileBeforeAndroid11::class])
class SavingBeforeAndroid11Test : SavingTest() {

    @Test
    fun thisIsTheAtomicFileOfAndroid10() {
        assertEquals(listOf("playlist_cache.json", "playlist_cache.json.bak"), besideWhileSaving())
    }

    /** The power cut while the list was written: what was set aside is read. */
    @Test
    fun aWriteCutShortLeavesTheChannelsBefore() {
        PlaylistCache(context).save(list(6, 1L))
        val file = File(context.filesDir, "playlist_cache.json")
        file.renameTo(File(file.path + ".bak"))
        file.writeText("{\"channels\":[{\"stableId\":\"u:1\",")
        assertEquals(6, PlaylistCache(context).load()?.channels?.size)
    }
}
