package com.fluxtv.app.playback

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * The HLS master playlists of the channels played last, kept as the provider sent them, so that
 * going back to one of those channels opens it without asking for its master playlist again.
 *
 * An HLS channel starts with requests one after another: the master playlist (often through a
 * redirect, which can itself ask a site for a fresh link), then the playlist of one quality, then
 * the first piece of video. Makkah Live and Madinah Live go through such a redirect, which took
 * 0.3 to 0.7 s on the MiniX and an Infinix phone (2026-12-12). Switching between the two, 20 times
 * each way with and without the copies, the channel played after a median of 554 ms instead of
 * 1094 ms on the MiniX, and 1090 ms instead of 1358 ms on the phone. What a master playlist says
 * (the qualities, and where each one's playlist is) stays the same for minutes: Makkah Live's,
 * signed for about 12 s, still led to its pictures after 10 min. The copy from the last time the
 * channel played is used for up to [maxAgeMs], 10 min, less for a channel whose copies were found to
 * run out sooner (below). Nothing is fetched in advance and nothing in the background: a copy is
 * only what the player read anyway, and it is used once the Viewer comes back to the channel.
 *
 * Only master playlists are kept (they list qualities and no pieces of video). A playlist of pieces
 * changes every few seconds and is always fetched; so is everything else. An Xtream panel's HLS
 * address usually answers with such a playlist straight away, and a plain stream (MPEG-TS) has no
 * playlist at all: those channels are opened as before. Nothing is ever asked of a provider that it
 * would not have been asked anyway, so an account allowed one connection at a time is not affected.
 *
 * A copy is kept, and looked for, under the address asked for and the request it is made with
 * ([identityOf]): two channels that share an address but send different headers of their own do not
 * hand each other's master playlist or redirect base around. The headers are part of the key only;
 * they are never logged or shown.
 *
 * A copy that does not work is forgotten and the channel is opened again the usual way at once
 * ([FluxPlayerController]); what follows depends on how it failed ([failed]). A provider that
 * refuses what the copy lists has most likely let its links run out: that channel's copies are used
 * from then on for half the age the failed one had when it was served, and the provider's next
 * answer is kept as usual. Links that do not last [MIN_AGE_MS] are not worth a copy: a copy that
 * fails younger than twice that has the address never kept again while FluxTV runs ([refused]), as
 * has a copy that cannot be read. A channel whose links last only seconds, or once, so costs at most
 * four failed tries a run (from 10 min: 5 min, 2.5 min, 75 s, then refused), each opened the usual
 * way straight after. A connection that failed is let off once: it may have been the network's doing.
 *
 * At most [MAX_PLAYLISTS] copies of at most [MAX_BYTES] each are kept: a few kilobytes each in
 * practice. Used on Media3's loading threads and the main thread.
 */
class RememberedPlaylists(
    private val maxAgeMs: Long = MAX_AGE_MS,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    /** A master playlist [bytes] as it came from [finalAddress], the address it was asked for at after redirects. */
    class Playlist(val finalAddress: String, val bytes: ByteArray, val keptAtMs: Long)

    private val kept = object : LinkedHashMap<String, Playlist>(MAX_PLAYLISTS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Playlist>) = size > MAX_PLAYLISTS
    }

    /** Addresses whose copy did not work: not kept again while FluxTV runs, at most [MAX_RECORDS] of them by recency. */
    private val refused = RecencyCappedSet(MAX_RECORDS)

    /** Addresses whose copy was let off for a connection that failed, and has not worked since ([failed]). */
    private val excused = RecencyCappedSet(MAX_RECORDS)

    /** How old a copy of these addresses may be, where one ran out younger than [maxAgeMs] ([failed]). */
    private val ageLimits = RecencyCappedMap(MAX_RECORDS)

    /** The addresses answered from a copy since [newLoad], with how old the copy was when it was served. */
    private val servedThisLoad = HashMap<String, Long>()

    /** A copy was served for the current load, which has not [started] yet: its faults may be the copy's. */
    @Volatile
    private var onTrial = false

    /** The request the current load is made with ([identityOf]): part of every key ([keyOf]). */
    @Volatile
    private var identity = ""

    /** The key a copy of [address] is kept and looked up under: the request ([identity]) and the address. */
    internal fun keyFor(address: String): String = synchronized(this) { keyOf(address) }

    private fun keyOf(address: String): String =
        if (identity.isEmpty()) address else identity + KEY_SEPARATION + address

    /**
     * Keeps [bytes], what the request [key] ([keyFor] of the address asked for) answered (from
     * [finalAddress]), if it is a master playlist.
     */
    fun keep(key: String, finalAddress: String, bytes: ByteArray) {
        if (bytes.size > MAX_BYTES || !isMasterPlaylist(bytes)) return
        synchronized(this) {
            if (key in refused) return
            kept[key] = Playlist(finalAddress, bytes, clock())
        }
    }

    /** The copy to answer [address] with, if one is kept and young enough; noted as served. */
    fun serve(address: String): Playlist? = synchronized(this) {
        val key = keyOf(address)
        val playlist = kept[key] ?: return null
        val age = clock() - playlist.keptAtMs
        if (age > (ageLimits[key] ?: maxAgeMs).coerceAtMost(maxAgeMs)) {
            kept.remove(key)
            return null
        }
        // The age now, not when a fault is heard: a request that times out takes seconds to say so.
        servedThisLoad[key] = age
        onTrial = true
        playlist
    }

    /**
     * A new load is handed to the player: what was served before it is no longer its. [identity]
     * ([identityOf]) is the request the load is made with; a copy kept for another request is not
     * served to this one ([serve]). Without one, the bare addresses are worked with.
     */
    fun newLoad(identity: String = "") = synchronized(this) {
        this.identity = identity
        servedThisLoad.clear()
        onTrial = false
    }

    /** The current load plays: a fault from now on is not its copy's, and a copy it was opened from worked. */
    fun started() = synchronized(this) {
        onTrial = false
        excused.removeAll(servedThisLoad.keys)
    }

    /** Whether the current load was opened from a copy and has not started yet (ChannelLoadErrorPolicy). */
    fun copyOnTrial(): Boolean = onTrial

    /** Whether the current load was answered from a copy for [address]. */
    fun servedThisLoad(address: String): Boolean = synchronized(this) { keyOf(address) in servedThisLoad }

    /** How old a copy of [address] may be when it is served. */
    internal fun maxAgeFor(address: String): Long =
        synchronized(this) { (ageLimits[keyOf(address)] ?: maxAgeMs).coerceAtMost(maxAgeMs) }

    /** [address]'s copy did not work: it goes, and is not kept again. */
    fun refuse(address: String) = synchronized(this) {
        forget(address)
        refused.add(address)
    }

    /**
     * The channel opened from [address]'s copy failed before it started, with [errorCode] (a
     * PlaybackException code).
     *
     * - The provider answered with an error (an HTTP status): the links the copy lists most likely
     *   ran out. The copy goes, and the address's copies are used for half the age this one had when
     *   it was served from then on, so that returns within that time still start from memory. It
     *   used to be refused, and the channel lost its quicker start for as long as FluxTV ran, though
     *   only the copies older than its links last fail. Halved below [MIN_AGE_MS], it is refused.
     * - A playlist that cannot be read: refused ([refuse]).
     * - A connection that failed or timed out may be the network's alone (a Wi-Fi dropping for a
     *   moment, a phone moving from Wi-Fi to mobile data): the copy goes, the age stays, and the
     *   provider's next answer is kept as before. Should a copy fail that way again before one has
     *   worked, it is refused after all: a copy whose links lead nowhere would otherwise cost a failed
     *   connection at every return to the channel.
     */
    fun failed(key: String, errorCode: Int) = synchronized(this) {
        val servedAge = servedThisLoad[key]
        when {
            errorCode in CONNECTION_FAULTS && excused.add(key) -> forget(key)
            errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && servedAge != null &&
                servedAge / 2 >= MIN_AGE_MS -> {
                ageLimits[key] = minOf(servedAge / 2, ageLimits[key] ?: maxAgeMs)
                forget(key)
            }
            else -> refuse(key)
        }
    }

    /** [key]'s copy goes, and the current load is no longer on trial. */
    private fun forget(key: String) {
        kept.remove(key)
        servedThisLoad.remove(key)
        onTrial = false
    }

    companion object {
        /** 32 rather than 8, so that going through more than 8 HLS channels before coming back does not push the first ones out. */
        const val MAX_PLAYLISTS = 32
        const val MAX_BYTES = 64 * 1024

        /**
         * How many refused, excused and age-limited addresses are remembered at most, the most recently
         * heard of: an address squeezed out is opened the usual way again, at the cost of one start.
         */
        internal const val MAX_RECORDS = 256

        /** Separates the request identity from the address in a key ([keyOf]); never a URI character. */
        internal const val KEY_SEPARATION = "\u241F"

        /**
         * The identity of the request made for [stream]: the user agent sent and the headers of its
         * own, joined, with the address left out. Two requests with the same identity are made the
         * same way and share copies ([keyOf]); a different user agent or header never does — not
         * even after the default user agent changes, for the user agent is read as sent. Only
         * [newLoad] without one (no request known) works on the bare addresses.
         */
        fun identityOf(stream: StreamRequest): String {
            val parts = buildList {
                add(stream.userAgent)
                for ((name, value) in stream.headers) add("$name=$value")
            }
            return parts.joinToString(KEY_SEPARATION)
        }

        /** A connection that failed or timed out: what [failed] lets off once. */
        private val CONNECTION_FAULTS = setOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        )

        /**
         * How long a copy is used, unless one of the channel's ran out sooner ([failed]). Makkah
         * Live's copy still led to its pictures after 10 min.
         */
        const val MAX_AGE_MS = 10 * 60_000L

        /**
         * The least a channel's copies are used for: links that last less are not worth one ([failed]),
         * and a provider whose links last seconds, or once, costs a few failed tries at most.
         */
        const val MIN_AGE_MS = 60_000L

        private val HEADER = "#EXTM3U".toByteArray()

        /** How many first bytes [startsAsPlaylist] needs to tell: room for a byte order mark and a blank line. */
        internal const val TELLING_BYTES = 16

        /**
         * Whether the first [length] bytes of [bytes] are, or could still become, the start of an HLS
         * playlist ("#EXTM3U", after a UTF-8 byte order mark and blank space).
         */
        internal fun startsAsPlaylist(bytes: ByteArray, length: Int = bytes.size): Boolean {
            var i = 0
            if (length >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) i = 3
            while (i < length && bytes[i].toInt().toChar() in " \t\r\n") i++
            val seen = min(length - i, HEADER.size)
            for (k in 0 until seen) if (bytes[i + k] != HEADER[k]) return false
            // Nothing but blank space in the first bytes is no playlist.
            return seen == HEADER.size || length < TELLING_BYTES
        }

        /** An HLS master playlist: qualities listed, no pieces of video. */
        internal fun isMasterPlaylist(bytes: ByteArray): Boolean {
            if (!startsAsPlaylist(bytes)) return false
            val text = String(bytes, Charsets.UTF_8)
            return "#EXT-X-STREAM-INF" in text && "#EXTINF" !in text
        }
    }
}

/**
 * The provider's data source, with the master playlists of [remembered] answered from memory and
 * those that come from the provider kept there. Every other request goes to [upstream] untouched,
 * with only the first bytes of an answer looked at to tell whether it is a playlist.
 */
class RememberingDataSource(
    private val upstream: DataSource,
    private val remembered: RememberedPlaylists
) : DataSource {

    /** The copy being read, or null when [upstream] is. */
    private var served: RememberedPlaylists.Playlist? = null
    private var servedUri: Uri? = null
    private var readAt = 0

    /** What [upstream] answered so far, while it may still be a master playlist; null once it is not. */
    private var recording: ByteArrayOutputStream? = null
    private var recordingFor: String? = null
    private var ended = false

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val address = dataSpec.uri.toString()
        val whole = dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong()
        if (whole) {
            remembered.serve(address)?.let { copy ->
                served = copy
                servedUri = Uri.parse(copy.finalAddress)
                readAt = 0
                return copy.bytes.size.toLong()
            }
        }
        val length = upstream.open(dataSpec)
        ended = false
        if (whole && (length == C.LENGTH_UNSET.toLong() || length <= RememberedPlaylists.MAX_BYTES)) {
            recording = ByteArrayOutputStream()
            recordingFor = remembered.keyFor(address)
        }
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        served?.let { copy ->
            if (length == 0) return 0
            if (readAt >= copy.bytes.size) return C.RESULT_END_OF_INPUT
            val n = min(length, copy.bytes.size - readAt)
            System.arraycopy(copy.bytes, readAt, buffer, offset, n)
            readAt += n
            return n
        }
        val n = upstream.read(buffer, offset, length)
        val out = recording ?: return n
        if (n == C.RESULT_END_OF_INPUT) {
            ended = true
        } else if (n > 0) {
            val before = out.size()
            out.write(buffer, offset, n)
            val bytes = out.size()
            // A piece of video or anything else gives itself away in its first bytes: stop copying it.
            val notPlaylist = before < RememberedPlaylists.TELLING_BYTES &&
                !RememberedPlaylists.startsAsPlaylist(out.toByteArray(), min(bytes, RememberedPlaylists.TELLING_BYTES))
            if (bytes > RememberedPlaylists.MAX_BYTES || notPlaylist) recording = null
        }
        return n
    }

    override fun getUri(): Uri? = servedUri ?: upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (served != null) emptyMap() else upstream.responseHeaders

    override fun close() {
        if (served != null) {
            served = null
            servedUri = null
            return
        }
        val out = recording
        val address = recordingFor
        val finalAddress = upstream.uri?.toString()
        recording = null
        recordingFor = null
        try {
            upstream.close()
        } finally {
            // Only a playlist read to its end is kept: one cut short would be missing qualities.
            if (out != null && ended && address != null && finalAddress != null) {
                remembered.keep(address, finalAddress, out.toByteArray())
            }
            ended = false
        }
    }

    class Factory(
        private val upstream: DataSource.Factory,
        private val remembered: RememberedPlaylists
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = RememberingDataSource(upstream.createDataSource(), remembered)
    }
}
