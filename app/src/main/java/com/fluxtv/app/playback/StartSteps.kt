package com.fluxtv.app.playback

import java.util.IdentityHashMap

/**
 * How a channel's start went, step by step, for Diagnostics (MotionTV, BuildConfig.START_STEPS):
 * each request to the provider until it answered with video (how long, whether it needed a new
 * connection, where it was redirected), then when the first picture showed and when the channel
 * played. Whoever helps a Viewer then sees which part of a slow start was slow: the provider, a
 * redirect, a playlist, the picture or the buffer.
 *
 * Fed by [PlayerFactory.ChannelCalls] (the requests, on OkHttp's threads) and by
 * [FluxPlayerController] (each load, the picture, playing). Times are milliseconds on one clock;
 * a request is told apart by its call ([key]). Only the current load's requests are recorded, at
 * most [MAX_REQUESTS] of them, and nothing once the start has been told ([told]): HLS asks for a
 * playlist every few seconds for as long as a channel plays, which would otherwise pile up here.
 */
class StartTimeline {

    enum class Kind { PLAYLIST, VIDEO, SOUND, OTHER }

    private class Call(val host: String, val startMs: Long) {
        var finalHost = host
        var redirects = 0
        var connectingSinceMs = -1L
        var connectMs = 0L
        var answeredAtMs = -1L
        var code = 0
        var kind = Kind.OTHER
        var failedAtMs = -1L
    }

    private var load = -1
    private var loadAtMs = 0L
    private val calls = IdentityHashMap<Any, Call>()
    private val order = ArrayList<Call>()
    private var pictureAtMs = -1L
    private var playingAtMs = -1L

    /** When the channel was chosen, how many loads it has had since, and whether one of them played. */
    private var tuneAtMs = -1L
    private var loadsSinceTune = 0
    private var playedSinceTune = false

    /** Tunes since the app started; the current one's number tells one attempt from the next in a log. */
    private var tunes = 0
    private var newPlayer = false

    /** The current load: why it was made (null: the channel was just chosen) and whether it went as HLS. */
    private var loadReason: String? = null
    private var loadAsHls = false
    private var preparedAtMs = -1L
    private var firstBytesAtMs = -1L
    private var tracksAtMs = -1L
    private var decoderName: String? = null
    private var decoderHardware = false
    private var decoderKept = false
    private var decoderInitMs = -1L
    private var decoderAtMs = -1L

    /**
     * The first media bytes have been seen, or the start has been told: [bytesIn] has nothing more
     * to do. Read on Media3's loading threads for every chunk read, so without the lock.
     */
    @Volatile
    var bytesSeen = false
        private set

    /** The current load's start has been written to the history: nothing more to record for it. */
    @Volatile
    var told = false
        private set

    /**
     * A channel was chosen at [atMs]. [newPlayer]: the player (and so its decoders and connections)
     * was built for this tune, rather than kept from the channel before.
     */
    @Synchronized
    fun tune(atMs: Long, newPlayer: Boolean = false) {
        tuneAtMs = atMs
        loadsSinceTune = 0
        playedSinceTune = false
        tunes++
        this.newPlayer = newPlayer
    }

    /**
     * The player was handed load number [number] at [atMs]: what follows is its start. [reason]: why
     * a load other than the tune's own was made (a retry, a fallback to HLS), said through
     * [retryWord]. [asHls]: the address was handed over as HLS rather than for Media3 to tell.
     */
    @Synchronized
    fun begin(number: Int, atMs: Long, reason: String? = null, asHls: Boolean = false) {
        // The load before, of this channel, played: a later one is a restart, not one more try at
        // the start. (The first load after a tune follows the channel before's.)
        if (playingAtMs >= 0 && loadsSinceTune > 0) playedSinceTune = true
        load = number
        loadAtMs = atMs
        calls.clear()
        order.clear()
        pictureAtMs = -1L
        playingAtMs = -1L
        loadsSinceTune++
        loadReason = if (loadsSinceTune > 1) retryWord(reason) else null
        loadAsHls = asHls
        preparedAtMs = -1L
        firstBytesAtMs = -1L
        tracksAtMs = -1L
        decoderName = null
        decoderKept = false
        decoderInitMs = -1L
        decoderAtMs = -1L
        bytesSeen = false
        told = false
    }

    /** prepare() returned for the current load at [atMs]: what handing the channel over cost the caller. */
    @Synchronized
    fun prepared(atMs: Long) {
        if (preparedAtMs < 0 && load >= 0) preparedAtMs = atMs
    }

    /**
     * Network bytes were read at [atMs]. The first read once the provider has answered with video (or
     * sound) is taken as the first of the media's own bytes: Media3 reads a request's body as soon as
     * its headers are in, and an HLS load's playlists have been read by then. OkHttp's
     * responseBodyStart is not used: it says the body may be read, not that a byte of it came.
     */
    @Synchronized
    fun bytesIn(atMs: Long) {
        if (told || load < 0) {
            bytesSeen = true
            return
        }
        if (firstBytesAtMs >= 0) return
        val media = order.any { (it.kind == Kind.VIDEO || it.kind == Kind.SOUND) && it.code in 200..299 && it.answeredAtMs <= atMs }
        if (media) {
            firstBytesAtMs = atMs
            bytesSeen = true
        }
    }

    /** The player found the load's tracks at [atMs]. */
    @Synchronized
    fun tracks(atMs: Long) {
        if (tracksAtMs < 0 && load >= 0) tracksAtMs = atMs
    }

    /** A video decoder [name] was opened for the load, taking [initMs]; done at [atMs]. */
    @Synchronized
    fun decoderCreated(name: String, hardware: Boolean, initMs: Long, atMs: Long) {
        if (load < 0 || decoderName != null) return
        decoderName = name
        decoderHardware = hardware
        decoderKept = false
        decoderInitMs = initMs
        decoderAtMs = atMs
    }

    /** The video decoder [name] of the load before plays this one too, as said at [atMs]. */
    @Synchronized
    fun decoderKept(name: String, hardware: Boolean, atMs: Long) {
        if (load < 0 || decoderName != null) return
        decoderName = name
        decoderHardware = hardware
        decoderKept = true
        decoderInitMs = -1L
        decoderAtMs = atMs
    }

    @Synchronized
    fun requestStarted(number: Int, key: Any, host: String, atMs: Long) {
        if (number != load || told || order.size >= MAX_REQUESTS) return
        val call = Call(host, atMs)
        calls[key] = call
        order.add(call)
    }

    /** A new connection (name lookup, connecting, encryption) began; reused ones say nothing. */
    @Synchronized
    fun connecting(key: Any, atMs: Long) {
        val call = calls[key] ?: return
        if (call.connectingSinceMs < 0) call.connectingSinceMs = atMs
    }

    @Synchronized
    fun connected(key: Any, atMs: Long) {
        val call = calls[key] ?: return
        if (call.connectingSinceMs >= 0) call.connectMs += atMs - call.connectingSinceMs
        call.connectingSinceMs = -1L
    }

    /**
     * [key]'s request was answered [code] by [host] at [atMs], with [contentType] for [path]. A
     * redirect is counted and waited past: the answer that counts is the last one.
     */
    @Synchronized
    fun answered(key: Any, atMs: Long, code: Int, host: String, contentType: String?, path: String) {
        val call = calls[key] ?: return
        if (code in 300..399) {
            call.redirects++
            return
        }
        call.finalHost = host
        call.code = code
        call.answeredAtMs = atMs
        call.kind = kindOf(contentType, path)
    }

    @Synchronized
    fun failed(key: Any, atMs: Long) {
        val call = calls[key] ?: return
        if (call.answeredAtMs < 0) call.failedAtMs = atMs
    }

    /** The load's first picture is on screen. */
    @Synchronized
    fun picture(atMs: Long) {
        if (pictureAtMs < 0 && load >= 0) pictureAtMs = atMs
    }

    /** The load plays. */
    @Synchronized
    fun playing(atMs: Long) {
        if (playingAtMs < 0 && load >= 0) playingAtMs = atMs
    }

    /** It has been written to the history ([told]). */
    fun markTold() {
        told = true
        bytesSeen = true
    }

    /**
     * The current load's start so far, once it plays; null before. [playlistKept]: its master
     * playlist came from memory (RememberedPlaylists), with no request for it.
     */
    @Synchronized
    fun steps(playlistKept: Boolean): StartSteps? {
        if (playingAtMs < 0) return null
        fun since(ms: Long) = (ms - loadAtMs).coerceAtLeast(0L)
        // The first video, or the first sound for a channel with none (a radio).
        val media = order.firstOrNull { it.kind == Kind.VIDEO && it.code in 200..299 }
            ?: order.firstOrNull { it.kind == Kind.SOUND && it.code in 200..299 }
        val videoAt = media?.let { since(it.answeredAtMs) }
        // What the provider was asked before it answered with video, and that request itself.
        val asked = order
            .filter { videoAt == null || since(it.startMs) <= videoAt }
            .map {
                val end = if (it.answeredAtMs >= 0) it.answeredAtMs else it.failedAtMs
                StartSteps.Request(
                    kind = it.kind,
                    askedAtMs = since(it.startMs),
                    host = it.host,
                    finalHost = it.finalHost,
                    redirects = it.redirects,
                    durationMs = if (end >= 0) end - it.startMs else null,
                    connectMs = it.connectMs,
                    code = it.code
                )
            }
        val earlier = if (loadsSinceTune > 1 && !playedSinceTune && tuneAtMs >= 0) loadAtMs - tuneAtMs else 0L
        return StartSteps(
            requests = asked,
            playlistKept = playlistKept,
            videoAnsweredMs = videoAt,
            soundOnly = media?.kind == Kind.SOUND,
            pictureMs = pictureAtMs.takeIf { it >= 0 }?.let(::since),
            playingMs = since(playingAtMs),
            earlierTriesMs = earlier,
            attempt = tunes,
            load = loadsSinceTune,
            cold = when {
                tunes == 1 -> StartSteps.Cold.APP_START
                newPlayer -> StartSteps.Cold.NEW_PLAYER
                else -> StartSteps.Cold.WARM
            },
            reason = loadReason,
            asHls = loadAsHls,
            preparedMs = preparedAtMs.takeIf { it >= 0 }?.let(::since),
            firstBytesMs = firstBytesAtMs.takeIf { it >= 0 }?.let(::since),
            tracksMs = tracksAtMs.takeIf { it >= 0 }?.let(::since),
            decoder = decoderName?.let {
                StartSteps.Decoder(it, decoderHardware, decoderKept, decoderInitMs.takeIf { ms -> ms >= 0 }, since(decoderAtMs))
            }
        )
    }

    companion object {
        const val MAX_REQUESTS = 24

        /**
         * Why the controller made a load, as the start steps say it. Only reasons known to be fixed
         * words are kept: others (an error's own text) could carry the channel's address, with the
         * account's user name and password in it, and are said as a plain "retry".
         */
        fun retryWord(reason: String?): String = if (reason != null && reason in SAFE_REASONS) reason else "retry"

        private val SAFE_REASONS = setOf(
            "manual retry", "resume after a long pause", "network restored", "another network took over",
            "decoder error, trying once more", "trying the stream as HLS", "opening the address as it is",
            "stream ended", "picture froze", "loaded but not playing", "prolonged buffering",
            "stopped to load on a connection from before the network changed"
        )

        /**
         * What an answer is, from its content type and, when that says nothing useful, its address:
         * an HLS or DASH playlist, sound alone, or video (a plain stream's bytes count as video).
         */
        fun kindOf(contentType: String?, path: String): Kind {
            val type = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            val file = path.substringBefore('?').lowercase()
            return when {
                "mpegurl" in type || type == "application/dash+xml" -> Kind.PLAYLIST
                type.startsWith("video/") -> Kind.VIDEO
                type.startsWith("audio/") && "mpegurl" !in type -> Kind.SOUND
                file.endsWith(".m3u8") || file.endsWith(".m3u") || file.endsWith(".mpd") -> Kind.PLAYLIST
                file.endsWith(".aac") || file.endsWith(".mp3") -> Kind.SOUND
                file.endsWith(".ts") || file.endsWith(".m4s") || file.endsWith(".mp4") -> Kind.VIDEO
                // A plain IPTV stream is often sent as bytes with no type, at an address with no extension.
                type == "application/octet-stream" || type == "binary/octet-stream" -> Kind.VIDEO
                else -> Kind.OTHER
            }
        }
    }
}

/**
 * One start, as [StartTimeline] saw it: times are from when the player was handed the channel.
 * [earlierTriesMs]: how long the tries before this one took, when this load was not the first since
 * the channel was chosen (0 otherwise).
 */
data class StartSteps(
    val requests: List<Request>,
    val playlistKept: Boolean,
    /** When the provider first answered with video, or with sound for a channel with none ([soundOnly]). */
    val videoAnsweredMs: Long?,
    val soundOnly: Boolean = false,
    val pictureMs: Long?,
    val playingMs: Long,
    val earlierTriesMs: Long = 0L,
    /** The tune's number since the app started (0: not known), and this load's number since that tune. */
    val attempt: Int = 0,
    val load: Int = 1,
    val cold: Cold = Cold.WARM,
    /** Why this load was made, when it was not the tune's own ([StartTimeline.retryWord]). */
    val reason: String? = null,
    val asHls: Boolean = false,
    /** When prepare() returned, the first media bytes were read, the tracks were found; null: not seen. */
    val preparedMs: Long? = null,
    val firstBytesMs: Long? = null,
    val tracksMs: Long? = null,
    val decoder: Decoder? = null
) {
    /** How much of the player this start had to make: none of it at app start, all but nothing when warm. */
    enum class Cold { APP_START, NEW_PLAYER, WARM }

    /** The load's video decoder: [kept] from the load before, or opened in [initMs]; ready [atMs]. */
    data class Decoder(val name: String, val hardware: Boolean, val kept: Boolean, val initMs: Long?, val atMs: Long)

    /**
     * A request to the provider, sent [askedAtMs] after the player was handed the channel:
     * [durationMs] until its last answer (null: none came). What passes between one answer and the
     * next request is the player's own (reading the playlist, choosing what to ask for next).
     */
    data class Request(
        val kind: StartTimeline.Kind,
        val askedAtMs: Long,
        val host: String,
        val finalHost: String,
        val redirects: Int,
        val durationMs: Long?,
        val connectMs: Long,
        val code: Int
    )

    /** The Diagnostics page's lines: what, and how long. */
    fun rows(): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        if (attempt > 0) rows += "Start" to startText()
        if (earlierTriesMs > 0) rows += "Tries before this one" to "$earlierTriesMs ms"
        var n = 0
        if (playlistKept) rows += "${++n}. Playlist" to "kept from last time"
        for (r in requests) rows += "${++n}. ${word(r.kind)}" to requestText(r, hosts = true)
        decoder?.let { rows += "Video decoder" to decoderText(it) }
        val milestones = listOfNotNull(
            preparedMs?.let { "Handed over" to it },
            videoAnsweredMs?.let { "${answeredWord()} answered" to it },
            firstBytesMs?.let { "First ${answeredWord().lowercase()} bytes" to it },
            tracksMs?.let { "Tracks found" to it },
            decoder?.let { "Decoder ready" to it.atMs },
            pictureMs?.let { "First picture" to it },
            "Playing" to playingMs
        ).sortedBy { it.second }
        var before = 0L
        for ((what, at) in milestones) {
            rows += what to (if (before == 0L) "$at ms" else "$at ms (+${at - before} ms)")
            before = at
        }
        return rows
    }

    /** One line for the history, without the addresses (the "Preparing" line before it has them). */
    fun historyLine(): String {
        val asked = buildList {
            if (playlistKept) add("playlist kept")
            requests.forEach { add("${word(it.kind).lowercase()} ${requestText(it, hosts = false)}") }
        }
        return buildString {
            append("Start steps: ")
            if (attempt > 0) append(startText()).append(" · ")
            if (earlierTriesMs > 0) append("earlier tries $earlierTriesMs ms · ")
            preparedMs?.let { append("handed over $it ms · ") }
            append("${answeredWord().lowercase()} answered ${videoAnsweredMs?.let { "$it ms" } ?: "—"}")
            if (asked.isNotEmpty()) append(" (").append(asked.joinToString("; ")).append(")")
            firstBytesMs?.let { append(" · first bytes $it ms") }
            tracksMs?.let { append(" · tracks $it ms") }
            decoder?.let { append(" · decoder ${decoderText(it)}") }
            pictureMs?.let { append(" · picture $it ms") }
            append(" · playing $playingMs ms")
        }
    }

    /** "#12 load 2 warm, as HLS, trying the stream as HLS": which start, of which tune, and why. */
    private fun startText(): String = buildString {
        append("#$attempt")
        if (load > 1) append(" load $load")
        append(
            when (cold) {
                Cold.APP_START -> " app start"
                Cold.NEW_PLAYER -> " new player"
                Cold.WARM -> " warm"
            }
        )
        if (asHls) append(", as HLS")
        reason?.let { append(", ").append(it) }
    }

    private fun decoderText(d: Decoder): String = buildString {
        append(d.name).append(if (d.hardware) " (hardware, " else " (software, ")
        append(if (d.kept) "kept" else d.initMs?.let { "opened in $it ms" } ?: "opened")
        append(") at ${d.atMs} ms")
    }

    private fun answeredWord() = if (soundOnly) "Sound" else "Video"

    private fun word(kind: StartTimeline.Kind) = when (kind) {
        StartTimeline.Kind.PLAYLIST -> "Playlist"
        StartTimeline.Kind.VIDEO -> "Video"
        StartTimeline.Kind.SOUND -> "Sound"
        StartTimeline.Kind.OTHER -> "Other"
    }

    private fun requestText(r: Request, hosts: Boolean): String = buildString {
        if (hosts) append(if (r.finalHost != r.host) "${r.host} → ${r.finalHost} · " else "${r.host} · ")
        append("at ${r.askedAtMs} ms, ")
        if (!hosts && r.redirects > 0) append(if (r.redirects == 1) "redirected, " else "${r.redirects} redirects, ")
        append(r.durationMs?.let { "$it ms" } ?: "no answer")
        if (r.code != 0 && r.code !in 200..299) append(", HTTP ${r.code}")
        if (r.connectMs > 0) append(" (new connection ${r.connectMs} ms)")
    }
}
