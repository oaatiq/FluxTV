package com.fluxtv.app.data.remote

import com.fluxtv.app.data.m3u.M3uEntry

/**
 * Where a playlist load is, for the screens that wait on one: a load can take minutes on a slow line
 * or a weak box, and words that sit still for that long look like a TV that has hung. The steps are
 * the ones a person can follow ("Signing in…", then the channels counted as they arrive), not a
 * percentage: providers seldom say how large a list is, and send it compressed when they do.
 */
sealed class LoadStep {
    /** A playlist file on the TV is being opened. */
    data object Opening : LoadStep()

    /** A playlist link was asked for, and its server has not answered yet. */
    data object Connecting : LoadStep()

    /** An account with a provider (Xtream Codes): signing in to it. */
    data object SigningIn : LoadStep()

    /** An account with a provider: its channel categories are being read. */
    data object Categories : LoadStep()

    /** The channels are arriving: [count] read so far. */
    data class Channels(val count: Int) : LoadStep()

    /**
     * The [count] channels are in, and the films and series an account's get.php lists after them
     * are being read past: they can run to a hundred thousand lines, and the count would stand still
     * for minutes with nothing to say why.
     */
    data class SkippingFilms(val count: Int) : LoadStep()

    /** All [count] channels are in, and are being numbered and saved. */
    data class Saving(val count: Int) : LoadStep()
}

/**
 * Passes a load's [LoadStep]s to [sink], from the thread the load runs on. A new step is passed at
 * once; the channel count, which goes up with every channel, at most every [intervalMs], so that a
 * list of a hundred thousand channels does not redraw the screen a hundred thousand times.
 */
class LoadProgress(
    private val sink: ((LoadStep) -> Unit)?,
    private val intervalMs: Long = COUNT_INTERVAL_MS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private var lastMs = 0L
    private var passedAny = false

    fun step(step: LoadStep) {
        val sink = sink ?: return
        sink(step)
        lastMs = nowMs()
        passedAny = true
    }

    /** [count] channels read so far; [skippingFilms]: once the films and series have begun (see [LoadStep.SkippingFilms]). */
    fun channels(count: Int, skippingFilms: Boolean = false) {
        val sink = sink ?: return
        val now = nowMs()
        if (passedAny && now - lastMs < intervalMs) return
        sink(if (skippingFilms) LoadStep.SkippingFilms(count) else LoadStep.Channels(count))
        lastMs = now
        passedAny = true
    }

    /**
     * For [M3uParser][com.fluxtv.app.data.m3u.M3uParser]: counts the entries read that are [counted],
     * the channels. The first one that is not (an account's get.php has its films and series after
     * its channels) is said at once, as [LoadStep.SkippingFilms]; a channel found after it still
     * counts, under the same words, rather than switching back and forth.
     */
    fun entryCounter(counted: (M3uEntry) -> Boolean = { true }): (M3uEntry) -> Unit {
        var count = 0
        var skipping = false
        return { entry ->
            when {
                counted(entry) -> channels(++count, skipping)
                !skipping -> {
                    skipping = true
                    step(LoadStep.SkippingFilms(count))
                }
            }
        }
    }

    companion object {
        /** About seven times a second: the count reads as running, and costs next to nothing. */
        const val COUNT_INTERVAL_MS = 150L

        /** For a load nobody watches: the periodic refresh, a reload for a channel that failed. */
        val NONE = LoadProgress(null)
    }
}
