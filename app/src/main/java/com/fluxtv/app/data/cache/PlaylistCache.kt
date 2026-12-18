package com.fluxtv.app.data.cache

import android.content.Context
import android.util.AtomicFile
import com.fluxtv.app.data.model.Channel
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream

/**
 * [playlistId]: the saved playlist these channels are from. A cache written before there were several
 * playlists has none, and belongs to the playlist that was in use then, which is the one in use after
 * the update. [guideUrls]: the programme guides the playlist names.
 */
@Serializable
data class CachedPlaylist(
    val channels: List<Channel>,
    val updatedAtMs: Long,
    val sourceName: String? = null,
    val playlistId: String? = null,
    val guideUrls: List<String> = emptyList()
)

/**
 * A refresh held back because the list it brought lacks most of the channels there are (see
 * ChannelRepository's refresh): the playlist, the channels of it that the list still had ([keptHash],
 * [keptCount]), a signature of the list itself ([incomingHash], [incomingCount]), and when that was
 * first seen. Another refresh that brings the same list, an hour or more later, puts it in use: the
 * provider did remove them. Records saved before the signature was kept have none (the defaults):
 * they do not confirm anything — the next refresh starts the wait again.
 */
@Serializable
data class HeldBackList(
    val playlistId: String,
    val keptHash: Long,
    val keptCount: Int,
    val firstSeenMs: Long,
    val incomingHash: Long = 0L,
    val incomingCount: Int = 0
)

/**
 * Persists the last successfully parsed playlist to disk so FluxTV starts instantly and keeps
 * working offline / when a refresh fails (REQ-START-004, REQ-PL-005).
 *
 * TVs lose power mid-write (a power strip, a plug pulled), and a truncated cache would start the next
 * boot with no channels, so the file goes through [AtomicFile]: until a write has finished, a read
 * gets the previous playlist. It is streamed both ways, never held as one string, and reads and
 * writes take turns, because AtomicFile drops a write that a read runs into.
 */
@OptIn(ExperimentalSerializationApi::class)
class PlaylistCache(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = AtomicFile(File(context.filesDir, "playlist_cache.json"))

    /**
     * The held-back list ([HeldBackList]), in a file of its own: a few bytes, where the playlist's is
     * megabytes. Kept on disk because the refresh that confirms it can come after the TV was off.
     */
    private val heldBackFile = AtomicFile(File(context.filesDir, "playlist_held_back.json"))

    /** Called where reading or writing takes the most memory, so tests can run out of it there. */
    internal var allocating: (step: String) -> Unit = {}

    /**
     * Null with no cache, one that cannot be read, or one too large for the memory free now. That
     * last file stays: the shortage is often only at that moment (other apps, a start-up while a
     * channel is opening), and the next start may read it. A refresh replaces it either way.
     */
    @Synchronized
    fun load(): CachedPlaylist? = try {
        file.openRead().buffered().use {
            allocating(READING)
            json.decodeFromStream<CachedPlaylist>(it)
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        // What was read of it is let go when this returns.
        null
    }

    @Synchronized
    fun save(playlist: CachedPlaylist) {
        var stream: FileOutputStream? = null
        try {
            stream = file.startWrite()
            val out = stream.buffered()
            allocating(WRITING)
            json.encodeToStream(playlist, out)
            out.flush()
            commit(stream, file.baseFile)
        } catch (_: Exception) {
            // Non-fatal: an unwritable cache must never crash the app (REQ-REL). The previous one stays.
            if (stream != null) file.failWrite(stream)
        } catch (_: OutOfMemoryError) {
            // The same: a half-written file is dropped, the previous one stays.
            if (stream != null) file.failWrite(stream)
        }
    }

    /**
     * [AtomicFile.finishWrite]'s work, done so that it succeeds where a plain rename would not:
     * the stream is closed first, and the new file replaces the old one even where [File.renameTo]
     * refuses to (Windows, a base file that is already there; on Android rename(2) replaces it,
     * atomically as before — a write cut short by the power leaves the previous file).
     */
    private fun commit(stream: FileOutputStream, base: File) = commitAtomic(stream, base)

    /** The list a refresh held back, or null: none, or a file that cannot be read. */
    @Synchronized
    fun loadHeldBack(): HeldBackList? = try {
        if (!heldBackFile.baseFile.exists()) null
        else heldBackFile.openRead().buffered().use { json.decodeFromStream<HeldBackList>(it) }
    } catch (_: Exception) {
        null
    }

    /** Remembers [heldBack]; null forgets it (a refresh has put a list in use). */
    @Synchronized
    fun saveHeldBack(heldBack: HeldBackList?) {
        if (heldBack == null) {
            if (heldBackFile.baseFile.exists()) heldBackFile.delete()
            return
        }
        var stream: FileOutputStream? = null
        try {
            stream = heldBackFile.startWrite()
            val out = stream.buffered()
            json.encodeToStream(heldBack, out)
            out.flush()
            commit(stream, heldBackFile.baseFile)
        } catch (_: Exception) {
            // Only a reminder: without it, the next refresh holds the list back again.
            if (stream != null) heldBackFile.failWrite(stream)
        }
    }

    internal companion object {
        const val READING = "reading"
        const val WRITING = "writing"
    }
}
