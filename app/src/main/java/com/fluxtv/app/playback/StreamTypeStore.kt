package com.fluxtv.app.playback

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * What channel addresses turned out to be, HLS or a plain stream, where that is not what the address
 * looks like (FluxPlayerController.firstTryAsHls): an HLS playlist at an address without ".m3u8", a
 * plain stream at one ending in ".m3u". Such a channel's first try failed, and the right one came a
 * second or more later. That was learned only until FluxTV closed; kept here, each start of FluxTV
 * opens it the right way from the first try. What this says is only ever a first try: a provider that
 * changes a channel's stream still gets the other way tried, and what plays then is kept instead.
 *
 * Each address is kept as a hash, so that the user name and password an Xtream address carries are
 * not written again here; at most [MAX] of them, the latest. One thread reads and writes the file,
 * which is one line per change, rewritten to what is in memory once it holds twice [MAX].
 */
class StreamTypeStore(context: Context) {

    private val file = AtomicFile(File(context.filesDir, "stream_types.txt"))
    private val types = StreamTypes(MAX)

    @OptIn(ExperimentalCoroutinesApi::class) // limitedParallelism, stable since kotlinx.coroutines 1.9
    private val owner = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + owner)

    /** Lines in the file. Only the owner thread touches it. */
    private var linesOnDisk = 0

    init {
        // The owner thread's first task, so what is learned later goes after what was saved.
        scope.launch { load() }
    }

    /**
     * What [url] turned out to be: true for HLS, false for a plain stream, null when it played as its
     * address looks (or has not been seen, or the file is still being read). Cheap enough for the
     * main thread.
     */
    fun isHls(url: String): Boolean? = types.get(keyOf(url))

    /** [url] played as HLS ([hls]) or not; [asAddressLooks]: what its address would have tried first. */
    fun played(url: String, hls: Boolean, asAddressLooks: Boolean) {
        val key = keyOf(url)
        val type = hls.takeIf { it != asAddressLooks }
        if (!types.set(key, type)) return
        scope.launch { append(StreamTypes.line(key, type)) }
    }

    private fun load() {
        val text = try {
            String(file.readFully())
        } catch (_: FileNotFoundException) {
            return
        } catch (_: Exception) {
            rewrite()
            return
        }
        val saved = text.split('\n').filter { it.isNotBlank() }
        linesOnDisk = saved.size
        // A power cut can end the file inside a line, and the next one would be glued onto it.
        val clean = types.loadUnder(saved) && (text.isEmpty() || text.endsWith('\n'))
        if (!clean || linesOnDisk >= 2 * MAX) rewrite()
    }

    private fun append(line: String) {
        try {
            FileOutputStream(file.baseFile, true).use { it.write((line + "\n").toByteArray()) }
            if (++linesOnDisk >= 2 * MAX) rewrite()
        } catch (_: Exception) {
        }
    }

    /** Replaces the file with what is in memory; a power cut on the way leaves the previous file. */
    private fun rewrite() {
        var stream: FileOutputStream? = null
        try {
            stream = file.startWrite()
            val out = stream.bufferedWriter()
            val lines = types.lines()
            for (line in lines) {
                out.write(line)
                out.write("\n")
            }
            out.flush()
            file.finishWrite(stream)
            linesOnDisk = lines.size
        } catch (_: Exception) {
            stream?.let { file.failWrite(it) }
        }
    }

    companion object {
        /** Addresses kept, the latest: a few dozen bytes each. */
        const val MAX = 3_000

        /** 64 bits of the address's SHA-256, in hex: no two of a playlist's addresses share one. */
        internal fun keyOf(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(8)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

/**
 * The addresses [StreamTypeStore] keeps, by key: true for HLS, false for a plain stream. At most [max],
 * the latest set last. Safe from any thread.
 */
internal class StreamTypes(private val max: Int) {

    private val byKey = LinkedHashMap<String, Boolean>()

    @Synchronized
    fun get(key: String): Boolean? = byKey[key]

    /** Keeps [type] for [key], or forgets it (null). Whether that changed anything. */
    @Synchronized
    fun set(key: String, type: Boolean?): Boolean {
        if (byKey[key] == type) return false
        byKey.remove(key)
        if (type != null) {
            byKey[key] = type
            trim()
        }
        return true
    }

    /**
     * The file's [lines], oldest first, under what was learned since FluxTV started, which wins.
     * Whether every line could be read.
     */
    @Synchronized
    fun loadUnder(lines: List<String>): Boolean {
        val learned = LinkedHashMap(byKey)
        byKey.clear()
        var clean = true
        for (line in lines) {
            val parsed = parse(line)
            if (parsed == null) {
                clean = false
                continue
            }
            val (key, type) = parsed
            byKey.remove(key)
            if (type != null) byKey[key] = type
        }
        for ((key, type) in learned) {
            byKey.remove(key)
            byKey[key] = type
        }
        trim()
        return clean
    }

    /** What is kept, as lines of the file, oldest first. */
    @Synchronized
    fun lines(): List<String> = byKey.map { (key, type) -> line(key, type) }

    private fun trim() {
        val extra = byKey.size - max
        if (extra <= 0) return
        val oldest = byKey.keys.take(extra)
        for (key in oldest) byKey.remove(key)
    }

    companion object {
        /** "h key": HLS; "p key": a plain stream; "- key": forgotten, playing as its address looks. */
        fun line(key: String, type: Boolean?): String = when (type) {
            true -> "h $key"
            false -> "p $key"
            null -> "- $key"
        }

        /** The key and type of [line], or null for one that is not a line of the file. */
        fun parse(line: String): Pair<String, Boolean?>? {
            if (line.length < 3 || line[1] != ' ') return null
            val key = line.substring(2)
            if (!key.all { it in '0'..'9' || it in 'a'..'f' }) return null
            return when (line[0]) {
                'h' -> key to true
                'p' -> key to false
                '-' -> key to null
                else -> null
            }
        }
    }
}
