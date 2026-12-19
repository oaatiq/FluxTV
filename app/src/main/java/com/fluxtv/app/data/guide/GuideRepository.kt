package com.fluxtv.app.data.guide

import android.content.Context
import android.os.Process
import android.util.AtomicFile
import android.util.Xml
import com.fluxtv.app.AppName
import com.fluxtv.app.thisDevice
import com.fluxtv.app.data.cache.commitAtomic
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.util.atBackgroundPriority
import com.fluxtv.app.util.localFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

@Serializable
private class CachedGuideChannel(val keys: List<String>, val programmes: List<Programme>)

@Serializable
private class CachedGuide(
    val updatedAtMs: Long,
    val sources: List<String>,
    val playlistId: String? = null,
    val channels: List<CachedGuideChannel>,
    /** See [Guide.covers]; a guide saved before it was kept counts as covering no channel. */
    val wanted: IntArray = IntArray(0)
)

/** How loading the guide went. [problem] is in plain words, for Settings; [reason] is for the history. */
sealed class GuideOutcome {
    data class Loaded(val channelCount: Int, val brokenOff: Boolean, /** Entries were left out: the guide holds more than its bounds keep. */ val truncated: Boolean) : GuideOutcome()
    data class Failed(val problem: String, val reason: String) : GuideOutcome()
}

/**
 * The programme guide (XMLTV) of the playlist in use, for the channel banner's Now / Next.
 *
 * Only what the banner needs is kept: the playlist's channels, from a few hours ago to a day and a
 * half ahead, titles only. That is saved to a file, so the banner has it straight after a restart,
 * and fetched again when it is half a day old. A guide that cannot be fetched leaves the one there
 * is in place: it still covers the next day or so.
 */
@OptIn(ExperimentalSerializationApi::class)
class GuideRepository(
    context: Context,
    private val baseClient: () -> OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file = AtomicFile(File(context.filesDir, "guide_cache.json"))

    // A guide is often far larger than the playlist; like the playlist, it may take minutes.
    private val client by lazy { baseClient().newBuilder().callTimeout(10, TimeUnit.MINUTES).build() }

    private val _guide = MutableStateFlow(Guide.EMPTY)
    val guide: StateFlow<Guide> = _guide.asStateFlow()

    /**
     * [guide] while it was made for [playlistId], and none ([Guide.EMPTY]) while the guide there is
     * belongs to another playlist: during a switch, the new playlist's channels are on TV before its
     * guide has been fetched, and Now / Next must wait for the guide of the lineup on TV rather than
     * read another playlist's.
     */
    fun guideFor(playlistId: String?): Guide {
        val g = _guide.value
        return if (g.playlistId != null && g.playlistId == playlistId) g else Guide.EMPTY
    }

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /**
     * Called before what takes the most memory: reading the saved guide ([SAVED]), keeping one just
     * read ([KEPT]), saving it ([SAVING]). Nothing in FluxTV; a test runs out of memory there.
     */
    internal var allocating: (step: String) -> Unit = {}

    /** Why the last try to load the guide failed, in plain words; null once one has loaded. */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    private val lock = Mutex()

    /**
     * Starts from the saved guide, if it was made for [playlistId]. One too large for the memory there
     * is now (saved while it had room, FluxTV now starting beside something larger) is let go: FluxTV
     * starts without it, and downloads the guide again as when there is none, rather than run out of
     * memory reading it at every start.
     */
    suspend fun loadFromCache(playlistId: String?) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                allocating(SAVED)
                val cached = try {
                    file.openRead().buffered().use { json.decodeFromStream<CachedGuide>(it) }
                } catch (_: Exception) {
                    null
                } ?: return@withLock
                if (cached.playlistId != playlistId || _guide.value.updatedAtMs > cached.updatedAtMs) return@withLock
                val channels = cached.channels.map { GuideChannel(it.keys, it.programmes) }
                _guide.value = guideOf(channels, cached.updatedAtMs, cached.sources, playlistId, cached.wanted)
            } catch (_: OutOfMemoryError) {
                file.delete()
            }
        }
    }

    /** Whether the guide there is was made from [sources] for [playlistId] less than [maxAgeMs] ago. */
    fun isCurrent(sources: List<String>, playlistId: String?, maxAgeMs: Long): Boolean {
        val g = _guide.value
        val age = System.currentTimeMillis() - g.updatedAtMs
        // A TV's clock can be wrong until it has synced after power-on: an age below zero is unknown.
        return g.sources == sources && g.playlistId == playlistId && age in 0 until maxAgeMs
    }

    /**
     * Whether the guide there is was cut down for all of [channels] (see [Guide.covers]). Working that
     * out takes every channel's name apart, so it is done away from the main thread, and gives way to
     * the picture and to the remote as loading the guide does.
     */
    suspend fun covers(channels: List<Channel>): Boolean {
        val guide = _guide.value
        return withContext(Dispatchers.Default) { atBackgroundPriority { guide.covers(channels) } }
    }

    /** The playlist in use names no guide, and none is set in Settings: there is nothing to show. */
    suspend fun clear() = lock.withLock {
        _guide.value = Guide.EMPTY
        _problem.value = null
        withContext(Dispatchers.IO) { file.delete() }
    }

    /**
     * Fetches the guides at [sources] (the first one that has a channel wins it) and keeps what
     * [channels] need. [userAgent]: the player name the provider gets, as for the playlist.
     */
    suspend fun refresh(
        sources: List<String>,
        playlistId: String?,
        channels: List<Channel>,
        userAgent: String
    ): GuideOutcome = lock.withLock {
        _loading.value = true
        try {
            val outcome = withContext(Dispatchers.IO) { load(sources, playlistId, channels, userAgent) }
            _problem.value = (outcome as? GuideOutcome.Failed)?.problem
            outcome
        } finally {
            _loading.value = false
        }
    }

    private suspend fun load(
        sources: List<String>,
        playlistId: String?,
        channels: List<Channel>,
        userAgent: String
    ): GuideOutcome {
        val wanted = HashSet<String>(channels.size * 3)
        for (c in channels) wanted.addAll(Guide.keysOf(c))
        val now = System.currentTimeMillis()
        val from = now - KEEP_BEFORE_MS
        val to = now + KEEP_AFTER_MS
        val language = Locale.getDefault().language

        // Reading and sorting a large guide is a lot of work for a TV box's processor; it gives way to
        // the picture and to the remote.
        val thread = Process.myTid()
        val priority = Process.getThreadPriority(thread)
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val all = ArrayList<GuideChannel>()
            var brokenOff = false
            var truncated = false
            var failure: GuideOutcome.Failed? = null
            for (source in sources.take(MAX_SOURCES)) {
                try {
                    val result = open(source, userAgent) { stream ->
                        val parser = Xml.newPullParser()
                        // Guides are not always well-formed XML (an "&" left as it is, an HTML entity):
                        // the relaxed parser reads on where a strict one would stop.
                        runCatching { parser.setFeature(FEATURE_RELAXED, true) }
                        parser.setInput(stream, null)
                        XmltvParser.parse(parser, wanted, from, to, language)
                    }
                    if (!result.root || (result.brokenOff && result.channels.isEmpty())) {
                        // An error page sent as if it were the guide, say: not a guide at all.
                        // A document rooted in <tv> that breaks off before any of this playlist's
                        // channels was read counts the same: nothing of it can take the place of
                        // the guide there is.
                        failure = failure ?: GuideOutcome.Failed(
                            "The programme guide link opened, but what it sent is not a programme guide.",
                            "not an XMLTV guide"
                        )
                    } else {
                        all.addAll(result.channels)
                        brokenOff = brokenOff || result.brokenOff
                        truncated = truncated || result.truncated
                    }
                } catch (e: GuideHttpException) {
                    failure = failure ?: GuideOutcome.Failed(httpProblem(e.code), "HTTP ${e.code}")
                } catch (_: OutOfMemoryError) {
                    all.clear()
                    failure = tooLarge()
                    break
                } catch (e: CancellationException) {
                    // The refresh was stopped (a change of playlist, say): neither this guide nor the
                    // one there is is touched, and the caller is told rather than it counting as
                    // a failure to fetch again.
                    throw e
                } catch (e: Exception) {
                    failure = failure ?: GuideOutcome.Failed(
                        "The $thisDevice could not open the programme guide. Check its link and the internet connection.",
                        e.message ?: e.javaClass.simpleName
                    )
                }
            }
            if (all.isEmpty() && failure != null) {
                // Every guide failed: the one there is stays, unless it was another playlist's.
                if (_guide.value.playlistId != playlistId) _guide.value = Guide.EMPTY
                return failure
            }
            if ((brokenOff || truncated) && failure == null) {
                // Every guide was read only part-way (a dropped connection), or holds more than
                // its bounds keep: what was read is real, and is shown, but it may be far less
                // than the guide there is was. A current guide made for the same playlist is not
                // displaced by less of the same thing; the hourly look fetches it again.
                val there = _guide.value
                if (there.playlistId == playlistId && there.updatedAtMs > 0L && there.channelCount > all.size) {
                    return GuideOutcome.Failed(
                        if (truncated) "The programme guide holds more than the $thisDevice keeps; the one there is stays."
                        else "The programme guide could only partly be read just now; the one there is stays.",
                        if (truncated) "more than is kept" else "partly read"
                    )
                }
            }

            // Read whole, it is put in order to be looked up, which takes memory again: none left
            // for that is the same as none left to read it. The guide there is stays then, as when
            // every guide failed. Stopped after reading: the guide is not published, nor saved.
            coroutineContext.ensureActive()
            try {
                allocating(KEPT)
                val wantedHashes = wanted.map { it.hashCode() }.distinct().sorted().toIntArray()
                val guide = guideOf(all, now, sources, playlistId, wantedHashes)
                guide.madeFor(channels)
                _guide.value = guide
                save(now, sources, playlistId, all, wantedHashes)
                return GuideOutcome.Loaded(guide.channelCount, brokenOff, truncated)
            } catch (_: OutOfMemoryError) {
                all.clear()
                if (_guide.value.playlistId != playlistId) _guide.value = Guide.EMPTY
                return tooLarge()
            }
        } finally {
            Process.setThreadPriority(thread, priority)
        }
    }

    /** Opens [source] (a link, or a file on the TV), unpacking it when it is gzipped (".xml.gz"). */
    private suspend fun <T> open(source: String, userAgent: String, read: (InputStream) -> T): T {
        // A drive-letter path ("C:\tv.xml") is a file too; only the JVM's tests write those.
        if (source.startsWith("/") || source.startsWith("file:") || source.length > 2 && source[1] == ':') {
            return FileInputStream(localFile(source)).use { read(unpacked(it)) }
        }
        // Enqueued, not executed: OkHttp's execute() blocks on and does not stop when the refresh's
        // coroutine is cancelled, while the call here is stopped the moment that happens — before it
        // has the connection, in it, or reading the body, which the stream below also watches for.
        val call = client.newCall(Request.Builder().url(source).header("User-Agent", userAgent).build())
        val resp = suspendCancellableCoroutine { cont ->
            call.enqueue(object : okhttp3.Callback {
                override fun onResponse(c: Call, response: Response) {
                    if (cont.isActive) cont.resumeWith(Result.success(response))
                    else response.close()
                }
                override fun onFailure(c: Call, e: java.io.IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }
            })
            cont.invokeOnCancellation { call.cancel() }
        }
        resp.use { response ->
            if (!response.isSuccessful) throw GuideHttpException(response.code)
            val body = response.body ?: throw GuideHttpException(response.code)
            return body.byteStream().use { read(unpacked(CancellingStream(it, coroutineContext.job))) }
        }
    }

    /**
     * A stream that stops reading once [job] is cancelled, as the refresh's coroutine is when
     * a change of playlist arrives while the guide is being fetched. OkHttp would go on to the end
     * over the connection it holds; the reader gives up at once instead, and closing the stream
     * stops the call.
     */
    private class CancellingStream(private val stream: InputStream, private val job: Job?) :
        FilterInputStream(stream) {

        private fun check() {
            if (job != null && job.isCancelled) {
                close()
                throw StreamCancelledException()
            }
        }

        override fun read(): Int {
            check()
            return super.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            check()
            return super.read(b, off, len)
        }

        /** Read as an error the reader keeps what it read from: a stopped guide is a broken-off one. */
        private class StreamCancelledException : java.io.IOException("stopped")
    }

    /** [stream] as it is, or ungzipped when it starts as a gzip file does. */
    private fun unpacked(stream: InputStream): InputStream {
        val buffered = BufferedInputStream(stream, 64 * 1024)
        buffered.mark(2)
        val first = buffered.read()
        val second = buffered.read()
        buffered.reset()
        return if (first == 0x1f && second == 0x8b) BufferedInputStream(GZIPInputStream(buffered, 64 * 1024), 64 * 1024)
        else buffered
    }

    /**
     * Saves the guide just read. Non-fatal when it cannot be, for lack of room on the box or in
     * memory: the guide is shown all the same, and without a saved one the banner waits for the next
     * download after a restart.
     */
    private fun save(now: Long, sources: List<String>, playlistId: String?, channels: List<GuideChannel>, wantedHashes: IntArray) {
        var stream: FileOutputStream? = null
        try {
            allocating(SAVING)
            val cached = CachedGuide(now, sources, playlistId, channels.map { CachedGuideChannel(it.keys, it.programmes) }, wantedHashes)
            stream = file.startWrite()
            val out = stream.buffered()
            json.encodeToStream(cached, out)
            out.flush()
            commitAtomic(stream, file.baseFile)
        } catch (_: Exception) {
            if (stream != null) file.failWrite(stream)
        } catch (_: OutOfMemoryError) {
            if (stream != null) file.failWrite(stream)
        }
    }

    private fun tooLarge() = GuideOutcome.Failed(
        "The programme guide is too large for this $thisDevice's memory.",
        "too large for the memory available"
    )

    private fun guideOf(
        channels: List<GuideChannel>,
        updatedAtMs: Long,
        sources: List<String>,
        playlistId: String?,
        wantedHashes: IntArray
    ): Guide {
        val byKey = HashMap<String, List<Programme>>(channels.size * 3)
        for (c in channels) for (key in c.keys) byKey.putIfAbsent(key, c.programmes)
        return Guide(byKey, updatedAtMs, sources, playlistId, channels.size, wantedHashes)
    }

    private fun httpProblem(code: Int): String = when (code) {
        401, 403 -> "The provider refused the programme guide link. Check the user name and password in it."
        404, 410 -> "The provider has no programme guide at this link."
        else -> "The provider's server did not send the programme guide (error $code). ${AppName} tries again later."
    }

    private class GuideHttpException(val code: Int) : Exception("HTTP $code")

    companion object {
        internal const val SAVED = "saved"
        internal const val KEPT = "kept"
        internal const val SAVING = "saving"

        /** How old the guide may get before it is fetched again. */
        const val MAX_AGE_MS = 12 * 3_600_000L

        private const val KEEP_BEFORE_MS = 3 * 3_600_000L
        private const val KEEP_AFTER_MS = 36 * 3_600_000L

        /** A playlist naming more guides than this has the rest left out. */
        private const val MAX_SOURCES = 3

        private const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"
    }
}
