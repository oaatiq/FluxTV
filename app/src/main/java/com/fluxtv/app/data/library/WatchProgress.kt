package com.fluxtv.app.data.library

import android.content.Context
import android.util.AtomicFile
import com.fluxtv.app.data.xtream.LibraryKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * How far a film or an episode has been watched, for "Resume" and "Continue watching". [id] is the
 * film's stream id or the episode's id, which only mean something within their playlist's account.
 * An episode also names its series, season and number, and the series' name and poster, so that
 * Continue watching can show the series and open it on that episode.
 */
@Serializable
data class WatchEntry(
    val playlistId: String,
    /** "movie" or "episode". */
    val kind: String,
    val id: String,
    /** The film's name, or the series' name. */
    val title: String,
    val posterUrl: String? = null,
    val extension: String? = null,
    val seriesId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val positionMs: Long,
    /** 0 when the length is not known (yet). */
    val durationMs: Long,
    val updatedAtMs: Long
) {
    val isEpisode: Boolean get() = kind == KIND_EPISODE
    val finished: Boolean get() = WatchRules.finished(positionMs, durationMs)

    companion object {
        const val KIND_MOVIE = "movie"
        const val KIND_EPISODE = "episode"
    }
}

/** When to offer "Resume", when something counts as watched, and what Continue watching lists. */
object WatchRules {
    /** Less than this in is starting it, not watching it: nothing to resume. */
    const val MIN_RESUME_MS = 30_000L

    /** At most this many are kept, all playlists together; the oldest go first. */
    const val MAX_ENTRIES = 300

    /**
     * Watched to the end, or into the closing credits: the last 5 %, and at least the last 30 s.
     * Nothing is finished while its length is not known.
     */
    fun finished(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0 && positionMs >= durationMs - maxOf(30_000L, durationMs / 20)

    /** Where to start [entry] again, or 0 for the beginning: one barely begun, or watched to the end. */
    fun resumeAtMs(entry: WatchEntry?): Long {
        if (entry == null || entry.positionMs < MIN_RESUME_MS || entry.finished) return 0
        return entry.positionMs
    }

    /** How much of it has been watched, 0 to 1, for the bar under a poster or an episode; null for none. */
    fun fraction(entry: WatchEntry?): Float? {
        if (entry == null || entry.durationMs <= 0 || entry.positionMs < MIN_RESUME_MS) return null
        if (entry.finished) return 1f
        return (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
    }

    /**
     * Continue watching for [playlistId]'s [kind], most recent first: films started and not
     * finished; for series, the series of the episode watched last, one entry each (a finished
     * episode too: the next one is what to watch, which the series' page offers).
     */
    fun continueWatching(all: List<WatchEntry>, playlistId: String, kind: LibraryKind, limit: Int = 40): List<WatchEntry> {
        val mine = all.filter { it.playlistId == playlistId }.sortedByDescending { it.updatedAtMs }
        return when (kind) {
            LibraryKind.MOVIES -> mine.filter { it.kind == WatchEntry.KIND_MOVIE && resumeAtMs(it) > 0 }
            LibraryKind.SERIES -> mine.filter { it.isEpisode && it.seriesId != null && it.positionMs >= MIN_RESUME_MS }
                .distinctBy { it.seriesId }
        }.take(limit)
    }

    /** [entries] with [entry] in place of what it had for the same film or episode, the oldest let go. */
    fun recorded(entries: List<WatchEntry>, entry: WatchEntry): List<WatchEntry> {
        val rest = entries.filterNot { it.playlistId == entry.playlistId && it.kind == entry.kind && it.id == entry.id }
        val all = rest + entry
        return if (all.size <= MAX_ENTRIES) all else all.sortedByDescending { it.updatedAtMs }.take(MAX_ENTRIES)
    }
}

/**
 * Keeps [WatchEntry]s in a file of their own, apart from the settings: they change every few seconds
 * while something plays. The file goes through [AtomicFile], as the channel cache does: a power cut
 * mid-write leaves the previous one.
 */
class WatchProgressStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "watch_progress.json"))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val serializer = ListSerializer(WatchEntry.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()
    private var loaded = false

    private val _entries = MutableStateFlow<List<WatchEntry>>(emptyList())
    val entries: StateFlow<List<WatchEntry>> = _entries.asStateFlow()

    /** Reads the file, once; called on a background thread before the entries are first needed. */
    @Synchronized
    fun load() {
        if (loaded) return
        loaded = true
        val read = try {
            file.readFully().toString(Charsets.UTF_8).let { json.decodeFromString(serializer, it) }
        } catch (_: Exception) {
            // None yet, or unreadable: start without.
            emptyList()
        }
        _entries.update { current -> read.fold(current) { all, e -> if (all.any { it.sameAs(e) }) all else all + e } }
    }

    fun entry(playlistId: String, kind: String, id: String): WatchEntry? =
        _entries.value.firstOrNull { it.playlistId == playlistId && it.kind == kind && it.id == id }

    fun record(entry: WatchEntry) {
        _entries.update { WatchRules.recorded(it, entry) }
        save()
    }

    /** Takes [playlistId]'s film or episode [id] off Continue watching. */
    fun forget(playlistId: String, kind: String, id: String) {
        _entries.update { all -> all.filterNot { it.playlistId == playlistId && it.kind == kind && it.id == id } }
        save()
    }

    /** A deleted playlist's entries go with it. */
    fun forgetPlaylist(playlistId: String) {
        if (_entries.value.none { it.playlistId == playlistId }) return
        _entries.update { all -> all.filterNot { it.playlistId == playlistId } }
        save()
    }

    private fun save() {
        scope.launch {
            writeLock.withLock {
                var stream: FileOutputStream? = null
                try {
                    stream = file.startWrite()
                    stream.write(json.encodeToString(serializer, _entries.value).toByteArray(Charsets.UTF_8))
                    file.finishWrite(stream)
                } catch (_: Exception) {
                    // Non-fatal: the previous file stays.
                    stream?.let { file.failWrite(it) }
                }
            }
        }
    }

    private fun WatchEntry.sameAs(other: WatchEntry) =
        playlistId == other.playlistId && kind == other.kind && id == other.id
}
