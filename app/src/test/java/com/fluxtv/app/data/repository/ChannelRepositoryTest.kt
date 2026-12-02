package com.fluxtv.app.data.repository

import android.content.ContextWrapper
import com.fluxtv.app.data.cache.PlaylistCache
import com.fluxtv.app.data.remote.PlaylistFetcher
import com.fluxtv.app.data.settings.SavedPlaylist
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChannelRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    // Only reads playlist files here: the context is for content: addresses and the cache's folder.
    private val context = ContextWrapper(null)
    private val repository = ChannelRepository(PlaylistCache(context), PlaylistFetcher(context))

    private fun playlist(vararg addresses: String): SavedPlaylist {
        val file = folder.newFile()
        file.writeText("#EXTM3U\n" + addresses.joinToString("") { "#EXTINF:-1,\n$it\n" })
        return SavedPlaylist(id = "xtream", name = "Xtream", url = file.absolutePath, type = "file")
    }

    @Test
    fun aChannelWithoutATitleKeepsItsIdentityWithThePasswordOutOfItsName() = runBlocking {
        repository.activate(
            playlist(
                "http://tv.example:8080/live/alice/Sesame4242/101.ts",
                "http://tv.example:8080/alice/Sesame4242/103"
            )
        )
        val channels = repository.channels.value
        assertEquals(
            listOf("http://tv.example:8080/live/alice/***/101.ts", "http://tv.example:8080/alice/***/103"),
            channels.map { it.name }
        )
        assertEquals(
            listOf("http://tv.example:8080/live/alice/Sesame4242/101.ts", "http://tv.example:8080/alice/Sesame4242/103"),
            channels.map { it.url }
        )
        // The identities these channels had before their names lost the password, which their
        // favorites, numbers and last-channel mark are stored under.
        assertEquals(
            listOf("u:b0de2169dec25000c1b7c829ae800f4f2aa5ae0d", "u:a25d64174a7364d9b38f2ce7961a69eb237c7c77"),
            channels.map { it.stableId }
        )
    }

    @Test
    fun aChannelWithoutATitleKeepsItsNumberWhenThePasswordChanges() = runBlocking {
        repository.activate(
            playlist(
                "http://tv.example:8080/live/alice/Sesame4242/101.ts",
                "http://tv.example:8080/live/alice/Sesame4242/102.ts",
                "http://tv.example:8080/live/alice/Sesame4242/103.ts"
            )
        )
        val before = repository.channels.value
        // The provider gave the account a new password: the same channels, at new addresses. Their
        // names, without it, have not changed, so they are known as a titled channel would be.
        repository.refresh(
            playlist(
                "http://tv.example:8080/live/alice/NewPass77/101.ts",
                "http://tv.example:8080/live/alice/NewPass77/102.ts",
                "http://tv.example:8080/live/alice/NewPass77/103.ts"
            )
        )
        val after = repository.channels.value
        assertEquals(before.map { it.stableId }, after.map { it.stableId })
        assertEquals(before.map { it.number }, after.map { it.number })
        assertEquals(before.map { it.name }, after.map { it.name })
    }
}
