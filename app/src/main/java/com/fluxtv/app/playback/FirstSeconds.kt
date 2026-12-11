package com.fluxtv.app.playback

import java.util.Locale

/**
 * What the first seconds of a channel brought from the provider, as FluxPlayerController's check for
 * a provider that answers and then sends nothing reads them (startNoDataWatch).
 */
internal enum class FirstSeconds {
    /** No answer yet: the connection is still being made, or failing. */
    NO_ANSWER,

    /** The provider answered and is sending, if slowly: the channel is on its way. */
    SENDING,

    /** The provider answered and has sent next to nothing since: it is not sending the channel. */
    SILENT,

    /**
     * The provider answered and sent a little, then nothing more for [NOTHING_MORE_MS]: what it
     * still held of a channel whose source has stopped, which many IPTV panels hand to whoever asks
     * for the channel. One still picture shows, often minutes old, and the channel never starts.
     * Counted as [SENDING], such a channel used to be retried as a connection that failed, under
     * "Connection interrupted", for as long as it stayed on screen.
     */
    STOPPED;

    companion object {
        /**
         * Less than this in all the seconds watched is nothing: a few MPEG-TS packets (188 bytes
         * each) or a playlist, not a channel. A radio channel at 32 kbit/s sends it in a second.
         */
        const val SOMETHING_BYTES = 4_096L

        /**
         * How long a channel sent as one stream may bring less than [SOMETHING_BYTES] while it is
         * starting before it counts as [STOPPED]. While the player fills up to start, such a stream
         * comes without a pause; a radio channel sends four times that much in this time.
         */
        const val NOTHING_MORE_MS = 4_000L

        /**
         * [answers]: how many times the provider answered yes since the start; [bytes]: what came
         * after; [latestBytes]: what of it came in the last [NOTHING_MORE_MS], for a channel sent as
         * one stream, and else [bytes], which cannot tell a stop.
         */
        fun of(answers: Int, bytes: Long, latestBytes: Long = bytes): FirstSeconds = when {
            bytes >= SOMETHING_BYTES -> if (latestBytes >= SOMETHING_BYTES) SENDING else STOPPED
            answers <= 0 -> NO_ANSWER
            else -> SILENT
        }
    }
}

/**
 * Follows a channel's start for FluxPlayerController.startNoDataWatch, one [look] at a time, until
 * the provider is found not to be sending it. [windowMs]: how long the start is watched before
 * anything is said about it. [oneStream]: the channel comes as one stream (MPEG-TS as IPTV panels
 * send it), whose stop can be told ([FirstSeconds.STOPPED]); HLS comes in requests with pauses between
 * them. [answers] and [bytes]: what [PlayerFactory.ReceivedData] had counted when the start began.
 *
 * A provider that sent nothing at all is judged once, at the end of the window, as it always was:
 * one that answers later is given its own seconds, by the watchdog. A stop is looked for from the end
 * of the window until the channel starts, as it can come at any time: a provider that answers late,
 * then sends a little, has stopped all the same.
 */
internal class FirstSecondsWatch(
    private val windowMs: Long,
    private val oneStream: Boolean,
    private val answers: Int,
    private val bytes: Long
) {
    /**
     * What had come in at each look ([Look.atMs] after the start), oldest first, back to the last one
     * taken at least [FirstSeconds.NOTHING_MORE_MS] ago.
     */
    private val looks = ArrayDeque(listOf(Look(0L, bytes)))
    private var windowEnded = false

    private class Look(val atMs: Long, val bytes: Long)

    /**
     * What [atMs] after the start, with [answersNow] and [bytesNow] counted so far, says the provider
     * is doing: [FirstSeconds.SILENT] or [FirstSeconds.STOPPED], it is not sending the channel; null,
     * nothing to say (yet).
     */
    fun look(atMs: Long, answersNow: Int, bytesNow: Long): FirstSeconds? {
        looks.addLast(Look(atMs, bytesNow))
        while (looks.size > 1 && atMs - looks[1].atMs >= FirstSeconds.NOTHING_MORE_MS) looks.removeFirst()
        if (atMs < windowMs) return null
        val firstAfterWindow = !windowEnded
        windowEnded = true
        val since = looks.first()
        val latest =
            if (oneStream && atMs - since.atMs >= FirstSeconds.NOTHING_MORE_MS) bytesNow - since.bytes
            else bytesNow - bytes
        return when (val seen = FirstSeconds.of(answersNow - answers, bytesNow - bytes, latest)) {
            FirstSeconds.STOPPED -> seen
            FirstSeconds.SILENT -> if (firstAfterWindow) seen else null
            else -> null
        }
    }
}

/** [bytes] as the Diagnostics history writes an amount of data: "0 KB", "350 KB", "1.2 MB". */
internal fun dataAmount(bytes: Long): String =
    if (bytes < 1024L * 1024L) "${bytes.coerceAtLeast(0L) / 1024L} KB"
    else String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
