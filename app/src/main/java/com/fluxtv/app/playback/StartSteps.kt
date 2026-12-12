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

    /** The current load's start has been written to the history: nothing more to record for it. */
    @Volatile
    var told = false
        private set

    /** A channel was chosen at [atMs]. */
    @Synchronized
    fun tune(atMs: Long) {
        tuneAtMs = atMs
        loadsSinceTune = 0
        playedSinceTune = false
    }

    /** The player was handed load number [number] at [atMs]: what follows is its start. */
    @Synchronized
    fun begin(number: Int, atMs: Long) {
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
        told = false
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
            earlierTriesMs = earlier
        )
    }

    companion object {
        const val MAX_REQUESTS = 24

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
    val earlierTriesMs: Long = 0L
) {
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
        if (earlierTriesMs > 0) rows += "Tries before this one" to "$earlierTriesMs ms"
        var n = 0
        if (playlistKept) rows += "${++n}. Playlist" to "kept from last time"
        for (r in requests) rows += "${++n}. ${word(r.kind)}" to requestText(r, hosts = true)
        val milestones = listOfNotNull(
            videoAnsweredMs?.let { "${answeredWord()} answered" to it },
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
            if (earlierTriesMs > 0) append("earlier tries $earlierTriesMs ms · ")
            append("${answeredWord().lowercase()} answered ${videoAnsweredMs?.let { "$it ms" } ?: "—"}")
            if (asked.isNotEmpty()) append(" (").append(asked.joinToString("; ")).append(")")
            pictureMs?.let { append(" · picture $it ms") }
            append(" · playing $playingMs ms")
        }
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
