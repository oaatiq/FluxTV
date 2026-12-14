package com.fluxtv.app.data.cache

import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.remote.PlaylistFetcher
import com.fluxtv.app.data.repository.ChannelRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** A saved playlist that the memory has no room for, read at start-up or written after a refresh. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistCacheMemoryTest {

    private val context = RuntimeEnvironment.getApplication()
    private val file = File(context.filesDir, "playlist_cache.json")

    private fun channel(n: Int) = Channel(stableId = "u:$n", number = n, name = "Channel $n", url = "http://example.test/$n", group = "News")
    private fun playlist(count: Int) = CachedPlaylist((1..count).map(::channel), 1_000L, "Home", "p1")

    private fun cache(outOfMemoryAt: String? = null) = PlaylistCache(context).apply {
        allocating = { step -> if (step == outOfMemoryAt) throw OutOfMemoryError("test") }
    }

    @Test
    fun aSavedPlaylistTooLargeToReadStartsWithoutChannelsAndTheFileStays() {
        cache().save(playlist(3))
        val written = file.readBytes()

        val repository = ChannelRepository(cache(outOfMemoryAt = PlaylistCache.READING), PlaylistFetcher(context))
        repository.loadFromCache("p1")
        assertTrue(repository.channels.value.isEmpty())
        assertTrue("kept for a start with more memory free", written.contentEquals(file.readBytes()))

        val later = ChannelRepository(cache(), PlaylistFetcher(context))
        later.loadFromCache("p1")
        assertEquals(listOf("u:1", "u:2", "u:3"), later.channels.value.map { it.stableId })
    }

    @Test
    fun aPlaylistTooLargeToWriteLeavesThePreviousOne() {
        cache().save(playlist(2))
        cache(outOfMemoryAt = PlaylistCache.WRITING).save(playlist(5))

        val read = cache().load()!!
        assertEquals(2, read.channels.size)
        assertEquals("no half-written file is left beside it", listOf(file.name), context.filesDir.list()!!.filter { it.startsWith(file.name) })
    }

    @Test
    fun noRoomToReadIsNoCache() {
        cache().save(playlist(1))
        assertNull(cache(outOfMemoryAt = PlaylistCache.READING).load())
    }
}
