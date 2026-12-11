package com.fluxtv.app.playback

/**
 * Faults of a channel's sound that Media3 reports and may get over by itself (the sound output's and
 * the sound decoder's: see FluxPlayerController's onAudioSinkError), grouped into episodes. The
 * history gets one line when an episode starts and one when it ends, saying how it ended. It does not
 * get every fault (a stream losing packets can make one every few seconds), nor only the first one of
 * a channel, which hid a fault that came back after the sound had recovered.
 *
 * An episode is the faults of one kind ([fault]: where from, and which error). It stays open through
 * FluxTV's retries, and through the player stopping with the sound's own error ([stoppedByError]:
 * Media3 did not get over it, and FluxTV tries again), and it ends:
 * - [End.RECOVERED] once the sound has played for [quietMs] with no fault of that kind: Media3 got
 *   over it by itself, or the sound came back after FluxTV restarted the channel ([Ended.restarted]),
 *   which Media3 may have stopped first ([Ended.stoppedByError]);
 * - [End.LEFT] when another channel was chosen, or the channel stopped, before that.
 * A fault of that kind after it starts a new episode.
 *
 * Times are SystemClock.elapsedRealtime(). Used on the main thread only.
 */
class SoundFaultEpisodes(private val quietMs: Long = QUIET_MS) {

    enum class End { RECOVERED, LEFT }

    /** An episode over: [faults] faults of [error] from [source], [lastedMs] from the first to the last. */
    data class Ended(
        val source: String,
        val error: String,
        val faults: Int,
        val lastedMs: Long,
        val end: End,
        val restarted: Boolean,
        val stoppedByError: Boolean = false
    ) {
        /** For the history: "Sound output fault over (UnexpectedDiscontinuityException, 3 faults in 12 s): …". */
        fun describe(appName: String): String {
            val count = if (faults == 1) "1 fault" else "$faults faults in ${seconds(lastedMs)} s"
            val how = when {
                end == End.LEFT && stoppedByError ->
                    "not over when the channel was changed or stopped (Media3 had stopped it with an error)"
                end == End.LEFT -> "not over when the channel was changed or stopped"
                stoppedByError ->
                    "Media3 did not recover (it stopped the channel with an error); the sound plays again since " +
                        "$appName restarted it"
                restarted -> "the sound plays again since $appName restarted the channel"
                else -> "Media3 recovered by itself, the sound playing on"
            }
            return "$source fault over ($error, $count): $how"
        }

        private fun seconds(ms: Long): Long = ((ms + 500) / 1000).coerceAtLeast(1)
    }

    private class Open(val startedMs: Long) {
        var lastMs = startedMs
        var faults = 1
        var restarted = false
        var stoppedByError = false
    }

    /** By source and error, in the order they started. */
    private val open = LinkedHashMap<Pair<String, String>, Open>()

    /** A fault of [error] from [source] at [nowMs]: true when it starts an episode, the fault to write. */
    fun fault(source: String, error: String, nowMs: Long): Boolean {
        val episode = open[source to error]
        if (episode == null) {
            open[source to error] = Open(nowMs)
            return true
        }
        episode.lastMs = nowMs
        episode.faults++
        return false
    }

    /** FluxTV started the channel again (a retry) while episodes were open: theirs did not end by itself. */
    fun restarted() = open.values.forEach { it.restarted = true }

    /**
     * The player stopped with an error of the sound's own while episodes were open: Media3 did not get
     * over them. They stay open, for FluxTV's retry to end them as recovered if the sound comes back.
     */
    fun stoppedByError() = open.values.forEach { it.stoppedByError = true }

    /**
     * Ends as [End.RECOVERED] the episodes the sound has played on from for [quietMs]: since their
     * last fault, and since the sound last started ([playingSinceMs]; 0 while it is not playing).
     */
    fun recovered(nowMs: Long, playingSinceMs: Long): List<Ended> {
        if (playingSinceMs <= 0L) return emptyList()
        return end(End.RECOVERED) { nowMs - maxOf(it.lastMs, playingSinceMs) >= quietMs }
    }

    /** When [recovered] may next end one; null when none is open or the sound is not playing. */
    fun nextCheckMs(playingSinceMs: Long): Long? =
        if (playingSinceMs <= 0L) null else open.values.minOfOrNull { maxOf(it.lastMs, playingSinceMs) + quietMs }

    /** Ends every open episode as [end]. */
    fun endAll(end: End): List<Ended> = end(end) { true }

    private fun end(end: End, which: (Open) -> Boolean): List<Ended> {
        val ended = ArrayList<Ended>()
        val entries = open.entries.iterator()
        while (entries.hasNext()) {
            val (key, episode) = entries.next()
            if (!which(episode)) continue
            ended += Ended(
                key.first, key.second, episode.faults, episode.lastMs - episode.startedMs, end,
                episode.restarted, episode.stoppedByError
            )
            entries.remove()
        }
        return ended
    }

    companion object {
        /** Sound playing this long with no fault of a kind ends its episode. */
        const val QUIET_MS = 10_000L
    }
}
