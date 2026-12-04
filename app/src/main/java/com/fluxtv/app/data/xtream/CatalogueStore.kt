package com.fluxtv.app.data.xtream

import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** Something kept on the box, with when it was read from the provider (ms since 1970). */
data class Saved<out T>(val value: T, val savedAtMs: Long)

/**
 * What Movies and Series read from a provider, kept on the box from one session to the next in the
 * app's cache folder (which Android may empty when storage runs short: all of it is read again then):
 *
 * - the [CatalogueIndex] of each account's films and of its series, which search looks in;
 * - each account's categories, and what each category held when it was last read, shown at once the
 *   next time while the provider is asked again (it took 8 to 12 seconds to answer for one);
 * - films' and series' pages, a series' seasons and episodes with them (10 to 16 seconds).
 *
 * Kept apart for each account (server and user name) and for films and series. The oldest go first
 * when there are too many ([prune]). Every read and write here is blocking: call them off the main
 * thread. A file that cannot be read is as good as none.
 */
class CatalogueStore(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val categoriesSerializer = ListSerializer(LibraryCategory.serializer())

    // ---- the index ----

    /** The newest index of [login]'s films or series, or null when there is none yet. */
    fun index(login: XtreamLogin, kind: LibraryKind): CatalogueIndex? {
        val prefix = indexPrefix(login, kind)
        val files = dir.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(INDEX_SUFFIX) } ?: return null
        for (file in files.sortedByDescending { builtAtOf(it) }) {
            val index = CatalogueIndex.open(file)
            if (index != null && index.kind == kind) return index
            file.delete()
        }
        return null
    }

    /**
     * Reads [login]'s whole list of films or series from the provider into a new index, which takes
     * the place of the one before (in a file of its own: the one before stays readable meanwhile).
     * [progress] hears how many have been read so far, now and then. An answer with nothing in it does
     * not replace an index that has something: a provider failing for a moment can answer that.
     */
    fun buildIndex(
        library: XtreamLibrary,
        login: XtreamLogin,
        kind: LibraryKind,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null,
        previousSize: Int = 0,
        progress: (Int) -> Unit = {}
    ): LibraryResult<CatalogueIndex> {
        val now = clock()
        val target = File(dir, "${indexPrefix(login, kind)}$now$INDEX_SUFFIX")
        val writer = try {
            CatalogueIndex.Writer(target, kind)
        } catch (e: IOException) {
            return LibraryResult.Failed(LibraryProblem.UNREACHABLE, "cannot write the index: ${e.message}")
        }
        try {
            var diskProblem: IOException? = null
            val read = library.scanAll(login, kind, userAgent, calls) { item, num, categories ->
                try {
                    writer.add(item, num, categories)
                    if (writer.size % PROGRESS_EVERY == 0) progress(writer.size)
                    true
                } catch (e: IOException) {
                    diskProblem = e
                    false
                }
            }
            diskProblem?.let { return LibraryResult.Failed(LibraryProblem.UNREACHABLE, "cannot write the index: ${it.message}") }
            if (read is LibraryResult.Failed) return read
            if (writer.size == 0 && previousSize > 0) {
                return LibraryResult.Failed(LibraryProblem.BUSY, "the provider listed nothing this time")
            }
            val index = writer.finish(now)
            dropIndexes(login, kind, keep = index.file)
            return LibraryResult.Ok(index)
        } catch (e: IOException) {
            return LibraryResult.Failed(LibraryProblem.UNREACHABLE, "cannot write the index: ${e.message}")
        } finally {
            writer.abort()
        }
    }

    private fun dropIndexes(login: XtreamLogin, kind: LibraryKind, keep: File?) {
        val prefix = indexPrefix(login, kind)
        dir.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(INDEX_SUFFIX) && f != keep }?.forEach { it.delete() }
    }

    // ---- categories and what they hold ----

    fun categories(login: XtreamLogin, kind: LibraryKind): Saved<List<LibraryCategory>>? =
        readJson(file(login, LIST + kind.tag, "categories"), categoriesSerializer)

    fun saveCategories(login: XtreamLogin, kind: LibraryKind, categories: List<LibraryCategory>) =
        writeJson(file(login, LIST + kind.tag, "categories"), categoriesSerializer, categories)

    /** What [categoryId] held when it was last read, in the panel's order. */
    fun items(login: XtreamLogin, kind: LibraryKind, categoryId: String): Saved<List<LibraryItem>>? =
        read(file(login, LIST + kind.tag, "c-" + safeName(categoryId))) { input ->
            val count = input.readInt()
            if (count < 0 || count > MAX_ITEMS) throw IOException("bad count")
            List(count) { CatalogueIndex.readRecord(input, kind).item }
        }

    fun saveItems(login: XtreamLogin, kind: LibraryKind, categoryId: String, items: List<LibraryItem>) =
        write(file(login, LIST + kind.tag, "c-" + safeName(categoryId))) { out ->
            out.writeInt(items.size)
            items.forEachIndexed { i, item -> CatalogueIndex.writeRecord(out, item, i.toLong()) }
        }

    // ---- pages ----

    fun movie(login: XtreamLogin, streamId: String): Saved<MovieDetails>? =
        readJson(file(login, PAGE + "movie", safeName(streamId)), MovieDetails.serializer())

    fun saveMovie(login: XtreamLogin, streamId: String, details: MovieDetails) =
        writeJson(file(login, PAGE + "movie", safeName(streamId)), MovieDetails.serializer(), details)

    fun series(login: XtreamLogin, seriesId: String): Saved<SeriesDetails>? =
        readJson(file(login, PAGE + "series", safeName(seriesId)), SeriesDetails.serializer())

    fun saveSeries(login: XtreamLogin, seriesId: String, details: SeriesDetails) =
        writeJson(file(login, PAGE + "series", safeName(seriesId)), SeriesDetails.serializer(), details)

    // ---- series with no episodes ----

    /**
     * The series of [login]'s account the provider was last seen to list no episodes for, learnt as
     * their pages were read: marked on their posters, so that nobody waits for one to find it empty.
     */
    fun emptySeries(login: XtreamLogin): Set<String> =
        read(file(login, LIST + "series", "no-episodes")) { input ->
            val count = input.readInt()
            if (count < 0 || count > MAX_EMPTY_SERIES) throw IOException("bad count")
            HashSet<String>(count * 2).apply { repeat(count) { add(input.readUTF()) } }
        }?.value.orEmpty()

    fun saveEmptySeries(login: XtreamLogin, seriesIds: Set<String>) =
        write(file(login, LIST + "series", "no-episodes")) { out ->
            val ids = seriesIds.take(MAX_EMPTY_SERIES)
            out.writeInt(ids.size)
            ids.forEach(out::writeUTF)
        }

    // ---- keeping it small ----

    /**
     * Lets go of what was not used for [MAX_AGE_MS], then of the oldest until at most [maxPages]
     * pages and [maxLists] category lists are kept, and [maxBytes] in all besides the indexes, the
     * newest of which are kept for each account.
     */
    fun prune(maxPages: Int = MAX_PAGES, maxLists: Int = MAX_LISTS, maxBytes: Long = MAX_BYTES) {
        val now = clock()
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        val kept = ArrayList<File>()
        for (f in files) {
            val name = f.name
            if (name.endsWith(PART_SUFFIX) || name.endsWith(".tmp")) {
                // Left by a write the box was switched off in the middle of.
                if (now - f.lastModified() > STALE_PART_MS) f.delete()
                continue
            }
            if (now - f.lastModified() > MAX_AGE_MS) {
                f.delete()
                continue
            }
            if (!name.endsWith(INDEX_SUFFIX)) kept.add(f)
        }
        val pages = kept.filter { it.name.contains(".$PAGE") }
        val lists = kept - pages.toSet()
        val gone = HashSet<File>()
        for ((group, max) in listOf(pages to maxPages, lists to maxLists)) {
            group.sortedBy { it.lastModified() }.dropLast(max).forEach { if (it.delete()) gone.add(it) }
        }
        var total = kept.filter { it !in gone }.sumOf { it.length() }
        for (f in kept.filter { it !in gone }.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
        }
    }

    /** Lets go of everything kept for [login]'s account (its playlist deleted). */
    fun forget(login: XtreamLogin) {
        val prefix = accountKey(login) + "."
        dir.listFiles { f -> f.name.startsWith(prefix) }?.forEach { it.delete() }
    }

    // ---- files ----

    private fun file(login: XtreamLogin, group: String, name: String) = File(dir, "${accountKey(login)}.$group.$name")

    private fun indexPrefix(login: XtreamLogin, kind: LibraryKind) = "${accountKey(login)}.$INDEX${kind.tag}."

    private fun <T> readJson(file: File, serializer: KSerializer<T>): Saved<T>? =
        read(file) { input ->
            val bytes = ByteArray(input.readInt().also { if (it < 0 || it > MAX_JSON) throw IOException("bad length") })
            input.readFully(bytes)
            json.decodeFromString(serializer, String(bytes, Charsets.UTF_8))
        }

    private fun <T> writeJson(file: File, serializer: KSerializer<T>, value: T) =
        write(file) { out ->
            val bytes = json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8)
            out.writeInt(bytes.size)
            out.write(bytes)
        }

    /** What [file] holds, with when it was saved, or null when there is nothing (readable) there. */
    private fun <T> read(file: File, body: (DataInputStream) -> T): Saved<T>? {
        if (!file.isFile) return null
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file), 32 * 1024)).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return null
                val savedAt = input.readLong()
                Saved(body(input), savedAt)
            }.also {
                // Used now: kept longer than the ones not opened for a while.
                file.setLastModified(clock())
            }
        } catch (_: Exception) {
            // Not ours, written by another version, or cut short: as good as none.
            file.delete()
            null
        }
    }

    /** Writes [file] whole, through a file of its own first: a box switched off meanwhile leaves the one before. */
    private fun write(file: File, body: (DataOutputStream) -> Unit) {
        try {
            dir.mkdirs()
            val part = File(dir, file.name + PART_SUFFIX)
            FileOutputStream(part).use { stream ->
                val out = DataOutputStream(BufferedOutputStream(stream, 32 * 1024))
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeLong(clock())
                body(out)
                out.flush()
            }
            if (!part.renameTo(file)) {
                file.delete()
                if (!part.renameTo(file)) part.delete()
            }
        } catch (_: IOException) {
            // Storage full or gone: the provider is asked again next time.
        }
    }

    companion object {
        private const val MAGIC = 0x46584353 // "FXCS"
        private const val VERSION = 1
        private const val INDEX_SUFFIX = ".idx"
        private const val INDEX = "index-"
        private const val LIST = "list-"
        private const val PAGE = "page-"
        private const val PART_SUFFIX = ".part"
        private const val PROGRESS_EVERY = 250
        private const val MAX_ITEMS = 2_000_000
        private const val MAX_JSON = 64 * 1024 * 1024
        private const val MAX_EMPTY_SERIES = 20_000

        const val MAX_PAGES = 600
        const val MAX_LISTS = 400
        const val MAX_BYTES = 48L * 1024 * 1024
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        private const val STALE_PART_MS = 60L * 60 * 1000

        private val LibraryKind.tag get() = if (this == LibraryKind.MOVIES) "movies" else "series"

        /** The account a file belongs to, without its user name in the clear. */
        fun accountKey(login: XtreamLogin): String = hash("${login.serverLabel}|${login.username}").take(16)

        /** An id as part of a file name: as it is when it is plain, else a hash of it. */
        internal fun safeName(id: String): String =
            if (id.length in 1..40 && id.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }) id
            else "h" + hash(id).take(24)

        private fun builtAtOf(file: File): Long =
            file.name.removeSuffix(INDEX_SUFFIX).substringAfterLast('.').toLongOrNull() ?: 0L

        private fun hash(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
