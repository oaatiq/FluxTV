package com.fluxtv.app.data.xtream

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * A compact copy of a provider's whole list of films, or of series, kept in a file: for each one its
 * id, name, poster, category, year and rating, and its name [folded][XtreamLibrary.fold] for search.
 *
 * Searching the provider meant reading its whole list again for every search, tens of megabytes on a
 * large account (20 seconds and more for a few thousand series on a TV box). The list is read once
 * instead, straight into this file ([Writer]), and searched here as the viewer types.
 *
 * Little of it is held in memory, as TV boxes give apps 192 MB at most and a film's buffer takes up
 * to 48 of them: the folded names, one after another in one array (about 40 bytes a film), where
 * each one's details start in the file, and which of them each category holds (4 bytes a film per
 * category it is in). The details of what a search finds, or a category holds, are read from the file.
 *
 * The file: a header, the details of each film or series one after another ([writeRecord]), then the
 * folded names, where each name ends, where each one's details start, which ones each category holds,
 * and a trailer that says where all of these are. Written whole to a file of its own, so a box
 * switched off mid-write leaves the previous index as it was.
 */
class CatalogueIndex private constructor(
    val file: File,
    val kind: LibraryKind,
    /** When the provider's list was read into it, in ms since 1970. */
    val builtAtMs: Long,
    /** How many films or series it holds. */
    val size: Int,
    private val names: ByteArray,
    private val nameEnds: IntArray,
    private val recordStarts: IntArray,
    private val recordsEnd: Int,
    /** For each category, the films or series it holds, in the file's order; null in a version 1 file. */
    private val categories: Map<String, IntArray>?
) {

    /**
     * Whether the file says which films or series each category holds, as one written since version
     * 2 does: [category] then reads only those. A version 1 file is read through for each category, a
     * second or more on a TV box with a large account, and is to be written again.
     */
    val knowsCategories: Boolean get() = categories != null

    /**
     * What a search for [query] finds: the films or series whose name holds it, ignoring case and
     * accents, as [XtreamLibrary.search] finds them. The best first: the name itself (past a language
     * tag such as "|FR|"), then names that start with it, then names with a word that starts with it,
     * then the rest; in the provider's order within each. At most [limit], each id once. Null when the
     * file can no longer be read.
     */
    fun search(query: String, limit: Int = XtreamLibrary.SEARCH_LIMIT): List<LibraryItem>? {
        val key = XtreamLibrary.searchKey(query)
        if (key.isEmpty() || limit <= 0) return emptyList()
        val pattern = key.toByteArray(Charsets.UTF_8)
        // The first [limit] of each rank, in the provider's order: no more can be shown.
        val ranked = Array(RANKS) { IntList(minOf(limit, 64)) }
        for (i in 0 until size) {
            val start = if (i == 0) 0 else nameEnds[i - 1]
            val end = nameEnds[i]
            val at = indexOf(names, pattern, start, end)
            if (at < 0) continue
            val list = ranked[rankOf(start, end, at, pattern)]
            if (list.size < limit) list.add(i)
        }
        val chosen = IntList(limit)
        for (list in ranked) for (k in 0 until list.size) if (chosen.size < limit * 2) chosen.add(list[k])
        val items = read(chosen) ?: return null
        val seen = HashSet<String>()
        return items.filter { seen.add(it.id) }.take(limit)
    }

    /**
     * What a search for [query] finds when [search] finds nothing, as for a name typed with a letter
     * wrong, missing, one too many or two swapped: "the crownd" for "The Crown". The films or series
     * whose name has, for each word of [query], a word close to it: the same but for one letter in a
     * word of 4 to 7, two in a longer one; a shorter word, or one with a digit, as it is. The last word may be the start of
     * one, as it may still be being typed. The closest first, in the provider's order within each; at
     * most [limit], each id once. Empty when [query] has no word long enough to be mistyped, or once
     * [stop] says to stop (checked as it goes: a large catalogue takes a moment). Null when the file
     * can no longer be read.
     */
    fun searchClose(query: String, limit: Int = XtreamLibrary.SEARCH_LIMIT, stop: () -> Boolean = { false }): List<LibraryItem>? {
        if (limit <= 0) return emptyList()
        val typed = wordsOf(XtreamLibrary.searchKey(query).toByteArray(Charsets.UTF_8))
        if (typed.none { typosAllowed(it) > 0 }) return emptyList()
        val lastTyped = typed.last()
        // The longest first: the fewest names have a word close to it, and a name is passed over as
        // soon as one word has none.
        val order = typed.sortedByDescending { it.size }
        val worst = typed.sumOf { typosAllowed(it) }
        val ranked = Array(worst + 1) { IntList(minOf(limit, 64)) }
        val words = IntList(32)
        val distance = BoundedDistance(order.maxOf { it.size } + MAX_TYPOS + 1)
        names@ for (i in 0 until size) {
            if (i and 0xFFF == 0 && stop()) return emptyList()
            val start = if (i == 0) 0 else nameEnds[i - 1]
            val end = nameEnds[i]
            wordBounds(names, start, end, words)
            var total = 0
            for (word in order) {
                val allowed = typosAllowed(word)
                var best = allowed + 1
                var w = 0
                while (w < words.size && best > 0) {
                    val d = distance.between(word, names, words[w], words[w + 1], allowed, asStart = word === lastTyped)
                    if (d < best) best = d
                    w += 2
                }
                if (best > allowed) continue@names
                total += best
            }
            val list = ranked[total]
            if (list.size < limit) list.add(i)
        }
        val chosen = IntList(limit)
        for (list in ranked) for (k in 0 until list.size) if (chosen.size < limit * 2) chosen.add(list[k])
        val items = read(chosen) ?: return null
        val seen = HashSet<String>()
        return items.filter { seen.add(it.id) }.take(limit)
    }

    /**
     * What the provider's list gave [categoryId], in its order: what a category holds, as far as this
     * index knows, to show before the provider has answered for it. Only those are read from the file,
     * in milliseconds; a version 1 file is read through ([knowsCategories]). Null when the file can no
     * longer be read, or [stop] said to stop: reading a large catalogue's file through takes a moment,
     * and the viewer may have moved on to another category.
     */
    fun category(categoryId: String, stop: () -> Boolean = { false }): List<LibraryItem>? {
        val table = categories ?: return readThrough(categoryId, stop)
        val positions = table[categoryId] ?: return emptyList()
        // A panel's list can name one film or series twice; the category shows it once.
        val seen = HashSet<String>()
        return records(positions)?.sortedBy { it.num }?.map { it.item }?.filter { seen.add(it.id) }
    }

    /** [category] in a version 1 file, which does not say what each category holds: every one is read. */
    private fun readThrough(categoryId: String, stop: () -> Boolean): List<LibraryItem>? = try {
        val found = ArrayList<Record>()
        DataInputStream(BufferedInputStream(FileInputStream(file), 64 * 1024)).use { input ->
            skipFully(input, HEADER_SIZE.toLong())
            for (i in 0 until size) {
                if (i % 2048 == 0 && stop()) return null
                val record = readRecord(input, kind)
                if (record.item.categoryId == categoryId || record.isAlsoIn(categoryId)) found.add(record)
            }
        }
        val seen = HashSet<String>()
        found.sortedBy { it.num }.map { it.item }.filter { seen.add(it.id) }
    } catch (_: IOException) {
        null
    }

    /** The films or series at [positions] (in the order given), read from the file. */
    private fun read(positions: IntList): List<LibraryItem>? = records(positions.toArray())?.map { it.item }

    /**
     * The records at [positions] (in the order given), read from the file in its order: those that lie
     * close together in one read ([RUN_GAP], [RUN_MAX]), the others each on its own, so that neither a
     * category of thousands nor a search's few hundred spread over the file reads what lies between.
     */
    private fun records(positions: IntArray): List<Record>? {
        if (positions.isEmpty()) return emptyList()
        val order = positions.indices.sortedBy { positions[it] }
        val out = arrayOfNulls<Record>(positions.size)
        fun startOf(i: Int) = recordStarts[i]
        fun endOf(i: Int) = if (i + 1 < size) recordStarts[i + 1] else recordsEnd
        return try {
            RandomAccessFile(file, "r").use { raf ->
                var buffer = ByteArray(4096)
                var j = 0
                while (j < order.size) {
                    val runStart = startOf(positions[order[j]])
                    var runEnd = endOf(positions[order[j]])
                    var m = j + 1
                    while (m < order.size) {
                        val next = positions[order[m]]
                        if (startOf(next) - runEnd > RUN_GAP || endOf(next) - runStart > RUN_MAX) break
                        runEnd = maxOf(runEnd, endOf(next))
                        m++
                    }
                    val length = runEnd - runStart
                    if (length > buffer.size) buffer = ByteArray(maxOf(length, buffer.size * 2))
                    raf.seek(runStart.toLong())
                    raf.readFully(buffer, 0, length)
                    for (n in j until m) {
                        val k = order[n]
                        val i = positions[k]
                        val from = startOf(i) - runStart
                        out[k] = readRecord(DataInputStream(buffer.inputStream(from, endOf(i) - startOf(i))), kind)
                    }
                    j = m
                }
            }
            out.map { it!! }
        } catch (_: IOException) {
            null
        }
    }

    /** How good a match at [at] is, 0 the best: see [search]. */
    private fun rankOf(start: Int, end: Int, at: Int, pattern: ByteArray): Int {
        val title = titleStart(names, start, end)
        if (regionMatches(names, title, end, pattern)) {
            return if (title + pattern.size == trimmedEnd(names, title, end)) RANK_NAME else RANK_START
        }
        var p = at
        while (p >= 0) {
            if (p == start || !isWordByte(names[p - 1])) return RANK_WORD
            p = indexOf(names, pattern, p + 1, end)
        }
        return RANK_INSIDE
    }

    /**
     * Writes an index as the provider's list is read, one film or series at a time ([add]), into a
     * file of its own beside [target]; [finish] puts it in [target]'s place. [abort], or a read that
     * fails, leaves nothing behind. Only the positions are held meanwhile, eight bytes a film, and the
     * categories each is in, four bytes a category.
     */
    class Writer(private val target: File, private val kind: LibraryKind) : Closeable {
        private val part = File(target.parentFile, target.name + ".part")
        private val namesPart = File(target.parentFile, target.name + ".names.part")
        private val out: CountingOutput
        private val data: DataOutputStream
        private val namesOut: BufferedOutputStream
        private val nameEnds = IntList(1024)
        private val recordStarts = IntList(1024)
        /** For each category, in the order first met, the films or series it holds. */
        private val categories = LinkedHashMap<String, IntList>()
        private var namesLength = 0
        private var done = false

        init {
            target.parentFile?.mkdirs()
            out = CountingOutput(FileOutputStream(part))
            data = DataOutputStream(out)
            namesOut = BufferedOutputStream(FileOutputStream(namesPart), 64 * 1024)
            data.writeInt(MAGIC)
            data.writeInt(VERSION)
            data.writeByte(kind.ordinal)
            data.flush()
        }

        val size: Int get() = recordStarts.size

        /**
         * Adds [item], [num] being its place in the provider's order and [categoryIds] the categories
         * it is in (the provider's "category_ids"), its own one first.
         */
        fun add(item: LibraryItem, num: Long, categoryIds: List<String> = listOfNotNull(item.categoryId)) {
            check(!done)
            // Where the record starts is counted as bytes go into the buffer ([CountingOutput]), and
            // [data] keeps none of its own, so it is right without writing anything out first. Writing
            // out for each film made some 100,000 small writes to the box's storage for a large account.
            if (out.count > Int.MAX_VALUE - (1 shl 20)) throw IOException("index too large")
            val position = recordStarts.size
            recordStarts.add(out.count.toInt())
            writeRecord(data, item, num, categoryIds.filter { it != item.categoryId }.joinToString(","))
            for (id in (listOfNotNull(item.categoryId) + categoryIds).distinct()) {
                categories.getOrPut(id) { IntList(16) }.add(position)
            }
            val folded = XtreamLibrary.fold(item.name).toByteArray(Charsets.UTF_8)
            namesOut.write(folded)
            namesLength += folded.size
            nameEnds.add(namesLength)
        }

        /** Puts the index in [target]'s place, and opens it. */
        fun finish(builtAtMs: Long): CatalogueIndex {
            check(!done)
            data.flush()
            val recordsEnd = out.count
            namesOut.close()
            FileInputStream(namesPart).use { it.copyTo(data, 64 * 1024) }
            writeInts(data, nameEnds)
            writeInts(data, recordStarts)
            val categoriesStart = out.count
            data.writeInt(categories.size)
            for ((id, positions) in categories) {
                writeText(data, id)
                data.writeInt(positions.size)
                writeInts(data, positions)
            }
            val categoriesLength = out.count - categoriesStart
            if (categoriesLength > Int.MAX_VALUE) throw IOException("index too large")
            data.writeLong(builtAtMs)
            data.writeInt(size)
            data.writeLong(recordsEnd)
            data.writeInt(namesLength)
            data.writeInt(categoriesLength.toInt())
            data.writeInt(TRAILER_MAGIC)
            data.flush()
            out.syncAndClose()
            done = true
            namesPart.delete()
            if (!part.renameTo(target)) {
                target.delete()
                if (!part.renameTo(target)) {
                    part.delete()
                    throw IOException("could not put the index in place")
                }
            }
            return open(target) ?: throw IOException("the index written cannot be read")
        }

        fun abort() {
            if (done) return
            done = true
            runCatching { data.close() }
            runCatching { namesOut.close() }
            part.delete()
            namesPart.delete()
        }

        override fun close() = abort()

        private fun writeInts(out: DataOutputStream, list: IntList) {
            val bytes = ByteBuffer.allocate(4 * 4096)
            var i = 0
            while (i < list.size) {
                bytes.clear()
                val n = minOf(4096, list.size - i)
                for (k in 0 until n) bytes.putInt(list[i + k])
                out.write(bytes.array(), 0, n * 4)
                i += n
            }
        }
    }

    /**
     * One film's or series' details as kept in a file, with its place in the provider's order and the
     * categories it is in besides its own ([LibraryItem.categoryId]), comma-separated.
     */
    internal class Record(val item: LibraryItem, val num: Long, private val otherCategories: String) {
        fun isAlsoIn(categoryId: String): Boolean =
            otherCategories.isNotEmpty() && otherCategories.split(',').any { it == categoryId }
    }

    companion object {
        private const val MAGIC = 0x46584349 // "FXCI"
        private const val TRAILER_MAGIC = 0x46584345 // "FXCE"
        /** Version 2 says which films or series each category holds ([knowsCategories]). */
        private const val VERSION = 2
        private const val VERSION_WITHOUT_CATEGORIES = 1
        private const val HEADER_SIZE = 9
        private const val TRAILER_SIZE = 8 + 4 + 8 + 4 + 4 + 4
        private const val TRAILER_SIZE_WITHOUT_CATEGORIES = 8 + 4 + 8 + 4 + 4

        /** Records this close to the one before are read with it rather than on their own ([records]). */
        private const val RUN_GAP = 2048

        /** The most read at once by [records], unless one record is longer. */
        private const val RUN_MAX = 64 * 1024

        private const val RANKS = 4
        private const val RANK_NAME = 0
        private const val RANK_START = 1
        private const val RANK_WORD = 2
        private const val RANK_INSIDE = 3

        /**
         * The index in [file], or null when there is none or it cannot be read (written by another
         * version). One written by version 1, which does not say what each category holds, is still
         * searched until the next one is written ([knowsCategories]).
         */
        fun open(file: File): CatalogueIndex? = try {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                if (length < HEADER_SIZE + TRAILER_SIZE_WITHOUT_CATEGORIES) return null
                if (raf.readInt() != MAGIC) return null
                val withCategories = when (raf.readInt()) {
                    VERSION -> true
                    VERSION_WITHOUT_CATEGORIES -> false
                    else -> return null
                }
                val trailerSize = if (withCategories) TRAILER_SIZE else TRAILER_SIZE_WITHOUT_CATEGORIES
                if (length < HEADER_SIZE + trailerSize) return null
                val kind = LibraryKind.entries.getOrNull(raf.readUnsignedByte()) ?: return null
                raf.seek(length - trailerSize)
                val builtAt = raf.readLong()
                val size = raf.readInt()
                val recordsEnd = raf.readLong()
                val namesLength = raf.readInt()
                val categoriesLength = if (withCategories) raf.readInt() else 0
                if (raf.readInt() != TRAILER_MAGIC) return null
                if (size < 0 || namesLength < 0 || categoriesLength < 0 || recordsEnd < HEADER_SIZE || recordsEnd > Int.MAX_VALUE) return null
                if (recordsEnd + namesLength + 8L * size + categoriesLength + trailerSize != length) return null
                raf.seek(recordsEnd)
                val names = ByteArray(namesLength)
                raf.readFully(names)
                val nameEnds = readInts(raf, size)
                val recordStarts = readInts(raf, size)
                val categories = if (withCategories) readCategories(raf, categoriesLength, size) else null
                CatalogueIndex(file, kind, builtAt, size, names, nameEnds, recordStarts, recordsEnd.toInt(), categories)
            }
        } catch (_: IOException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }

        /** Which films or series each category holds: [length] bytes from where [raf] is, of an index of [size]. */
        private fun readCategories(raf: RandomAccessFile, length: Int, size: Int): Map<String, IntArray> {
            val bytes = ByteArray(length)
            raf.readFully(bytes)
            val buffer = ByteBuffer.wrap(bytes)
            val input = DataInputStream(bytes.inputStream())
            val count = input.readInt()
            if (count < 0 || count > length) throw IOException("bad category count")
            val table = HashMap<String, IntArray>(count * 2)
            repeat(count) {
                val id = readText(input)
                val held = input.readInt()
                if (held < 0 || held > size) throw IOException("bad category size")
                // The positions as one block, straight from the bytes rather than one read at a time.
                val start = length - input.available()
                if (start + 4L * held > length) throw IOException("bad category size")
                val positions = IntArray(held)
                buffer.position(start)
                buffer.asIntBuffer().get(positions)
                if (positions.any { it !in 0 until size }) throw IOException("bad position")
                skipFully(input, 4L * held)
                table[id] = positions
            }
            if (input.available() != 0) throw IOException("bad categories")
            return table
        }

        private fun readInts(raf: RandomAccessFile, count: Int): IntArray {
            val bytes = ByteArray(count * 4)
            raf.readFully(bytes)
            val out = IntArray(count)
            ByteBuffer.wrap(bytes).asIntBuffer().get(out)
            return out
        }

        // ---- a film's or a series' details, as written in the index and the saved lists ----

        internal fun writeRecord(out: DataOutputStream, item: LibraryItem, num: Long, otherCategories: String = "") {
            writeText(out, item.id)
            writeText(out, item.name)
            writeText(out, item.posterUrl)
            writeText(out, item.categoryId)
            writeText(out, otherCategories)
            writeVarInt(out, item.year ?: 0)
            out.writeFloat(item.rating?.toFloat() ?: Float.NaN)
            writeText(out, item.extension)
            out.writeLong(item.addedSec)
            out.writeLong(num)
        }

        internal fun readRecord(input: DataInputStream, kind: LibraryKind): Record {
            val id = readText(input)
            val name = readText(input)
            val poster = readText(input).ifEmpty { null }
            val category = readText(input).ifEmpty { null }
            val others = readText(input)
            val year = readVarInt(input).takeIf { it != 0 }
            val rating = input.readFloat().takeIf { !it.isNaN() }?.let { Math.round(it * 100.0) / 100.0 }
            val extension = readText(input).ifEmpty { null }
            val added = input.readLong()
            val num = input.readLong()
            return Record(LibraryItem(kind, id, name, poster, category, rating, year, extension, added), num, others)
        }

        private fun writeText(out: DataOutputStream, text: String?) {
            val bytes = (text ?: "").toByteArray(Charsets.UTF_8)
            writeVarInt(out, bytes.size)
            out.write(bytes)
        }

        private fun readText(input: DataInputStream): String {
            val length = readVarInt(input)
            if (length == 0) return ""
            if (length < 0 || length > MAX_TEXT) throw IOException("bad text length")
            val bytes = ByteArray(length)
            input.readFully(bytes)
            return String(bytes, Charsets.UTF_8)
        }

        private const val MAX_TEXT = 1 shl 20

        private fun writeVarInt(out: OutputStream, value: Int) {
            var v = value
            while (v and 0x7F.inv() != 0) {
                out.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            out.write(v)
        }

        private fun readVarInt(input: InputStream): Int {
            var result = 0
            var shift = 0
            while (shift < 35) {
                val b = input.read()
                if (b < 0) throw EOFException()
                result = result or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            throw IOException("bad number")
        }

        private fun skipFully(input: InputStream, count: Long) {
            var left = count
            while (left > 0) {
                val skipped = input.skip(left)
                if (skipped <= 0) {
                    if (input.read() < 0) throw EOFException()
                    left--
                } else {
                    left -= skipped
                }
            }
        }

        // ---- matching, on the folded names' UTF-8 bytes ----

        /** Where [pattern] is first found in [bytes] from [from] to [end], or -1. */
        internal fun indexOf(bytes: ByteArray, pattern: ByteArray, from: Int, end: Int): Int {
            val first = pattern[0]
            val last = end - pattern.size
            var i = from
            while (i <= last) {
                if (bytes[i] == first && regionMatches(bytes, i, end, pattern)) return i
                i++
            }
            return -1
        }

        private fun regionMatches(bytes: ByteArray, at: Int, end: Int, pattern: ByteArray): Boolean {
            if (at + pattern.size > end) return false
            for (k in pattern.indices) if (bytes[at + k] != pattern[k]) return false
            return true
        }

        /** A letter or a digit: ASCII ones, and any byte of a character beyond ASCII. */
        private fun isWordByte(b: Byte): Boolean {
            val c = b.toInt() and 0xFF
            return c >= 0x80 || c in '0'.code..'9'.code || c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code
        }

        /**
         * Where the title starts in a folded name from [start] to [end]: past the language or quality
         * tags providers put before it ("|fr| ", "[multi] ", "|4k| |it| "), and what separates them
         * from it (" - ", ": ").
         */
        internal fun titleStart(bytes: ByteArray, start: Int, end: Int): Int {
            var i = start
            while (true) {
                while (i < end && isSeparator(bytes[i])) i++
                if (i >= end) return start
                val open = bytes[i].toInt()
                val close = when (open) {
                    '|'.code -> '|'.code
                    '['.code -> ']'.code
                    else -> return i
                }
                var j = i + 1
                while (j < end && j - i <= MAX_TAG && bytes[j].toInt() != close) j++
                if (j >= end || bytes[j].toInt() != close || j == i + 1) return i
                i = j + 1
            }
        }

        private const val MAX_TAG = 16

        /** The most letters a word of [searchClose] may have wrong. */
        private const val MAX_TYPOS = 2

        /**
         * How many letters a typed [word] may have wrong: see [searchClose]. None in a number, or a
         * word with one in it ("S02", "2019"): one digit wrong is another season, another year.
         */
        internal fun typosAllowed(word: ByteArray): Int = when {
            word.any { it in '0'.code.toByte()..'9'.code.toByte() } -> 0
            word.size < 4 -> 0
            word.size < 8 -> 1
            else -> MAX_TYPOS
        }

        /** The words of a folded [text]: its runs of letters and digits. */
        internal fun wordsOf(text: ByteArray): List<ByteArray> {
            val bounds = IntList(16)
            wordBounds(text, 0, text.size, bounds)
            return (0 until bounds.size step 2).map { text.copyOfRange(bounds[it], bounds[it + 1]) }
        }

        /** Where each word of [bytes] from [start] to [end] starts and ends, two by two, into [out]. */
        private fun wordBounds(bytes: ByteArray, start: Int, end: Int, out: IntList) {
            out.clear()
            var i = start
            while (i < end) {
                while (i < end && !isWordByte(bytes[i])) i++
                if (i >= end) break
                val wordStart = i
                while (i < end && isWordByte(bytes[i])) i++
                out.add(wordStart)
                out.add(i)
            }
        }

        private fun isSeparator(b: Byte): Boolean = b == ' '.code.toByte() || b == '-'.code.toByte() || b == ':'.code.toByte()

        private fun trimmedEnd(bytes: ByteArray, start: Int, end: Int): Int {
            var e = end
            while (e > start && bytes[e - 1] == ' '.code.toByte()) e--
            return e
        }
    }
}

/** A growable list of ints, without boxing each one. */
internal class IntList(capacity: Int) {
    private var values = IntArray(maxOf(capacity, 4))
    var size = 0
        private set

    fun add(value: Int) {
        if (size == values.size) values = values.copyOf(values.size * 2)
        values[size++] = value
    }

    operator fun get(index: Int): Int = values[index]

    fun toArray(): IntArray = values.copyOf(size)

    fun clear() {
        size = 0
    }
}

/**
 * How many letters (bytes) one word has wrong for another: one changed, missing, one too many or two
 * swapped, each counts one. Worked out only as far as [between]'s bound, in rows kept from one word to
 * the next: [CatalogueIndex.searchClose] compares hundreds of thousands of them.
 */
internal class BoundedDistance(capacity: Int) {
    private var before = IntArray(capacity + 1)
    private var previous = IntArray(capacity + 1)
    private var row = IntArray(capacity + 1)

    /**
     * How far [word] is from the one in [bytes] from [start] to [end]: [bound] + 1 when further than
     * [bound]. [asStart]: from the closest start of it instead, for a word still being typed. Words of
     * up to `capacity - bound - 1` bytes.
     */
    fun between(word: ByteArray, bytes: ByteArray, start: Int, end: Int, bound: Int, asStart: Boolean): Int {
        val n = word.size
        var m = end - start
        if (asStart) {
            if (m > n + bound) m = n + bound
        } else if (m - n > bound || n - m > bound) {
            return bound + 1
        }
        if (bound == 0) {
            if (m < n || (!asStart && m != n)) return 1
            for (k in 0 until n) if (word[k] != bytes[start + k]) return 1
            return 0
        }
        var before = before
        var previous = previous
        var row = row
        for (j in 0..m) previous[j] = j
        for (i in 1..n) {
            row[0] = i
            var least = i
            val a = word[i - 1]
            for (j in 1..m) {
                val b = bytes[start + j - 1]
                var v = previous[j - 1] + (if (a == b) 0 else 1)
                if (previous[j] + 1 < v) v = previous[j] + 1
                if (row[j - 1] + 1 < v) v = row[j - 1] + 1
                if (i > 1 && j > 1 && a == bytes[start + j - 2] && word[i - 2] == b && before[j - 2] + 1 < v) v = before[j - 2] + 1
                row[j] = v
                if (v < least) least = v
            }
            if (least > bound) return bound + 1
            val spare = before
            before = previous
            previous = row
            row = spare
        }
        var found = previous[m]
        if (asStart) for (j in 0 until m) if (previous[j] < found) found = previous[j]
        return if (found > bound) bound + 1 else found
    }
}

/** Counts the bytes written through it, so that each film's place in the file is known. */
private class CountingOutput(private val file: FileOutputStream) : OutputStream() {
    private val out = BufferedOutputStream(file, 64 * 1024)
    var count = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len
    }

    override fun flush() = out.flush()

    override fun close() = out.close()

    /** Writes it all out to the storage itself before closing, for the rename that follows. */
    fun syncAndClose() {
        out.flush()
        runCatching { file.fd.sync() }
        out.close()
    }
}
