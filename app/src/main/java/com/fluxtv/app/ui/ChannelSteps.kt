package com.fluxtv.app.ui

import com.fluxtv.app.data.model.Channel

/**
 * The channel [direction] steps from the one with [currentId] in [lineup], round from the last to the
 * first and back: where Next (+1) and Previous (-1) go, as CH+ and CH− and a swipe on the picture do.
 * The first of the lineup when the channel on now is not in it (none yet, or not a favorite while
 * only favorites are shown). Null for an empty lineup.
 *
 * One reckoning for the change and for its button: MotionTV's Previous and Next name the channel
 * they go to ([com.fluxtv.app.BuildConfig.NAMED_CHANNEL_BUTTONS]), and must go to the one they name.
 */
internal fun stepFrom(lineup: List<Channel>, currentId: String?, direction: Int): Channel? {
    if (lineup.isEmpty()) return null
    val index = lineup.indexOfFirst { it.stableId == currentId }
    if (index < 0) return lineup.first()
    return lineup[((index + direction) % lineup.size + lineup.size) % lineup.size]
}

/**
 * Tells a channel step that is one of a quick run (CH+ pressed three times to go three on, a key held
 * down) from a lone one: the run's steps are only shown, and the channel it stops on is tuned
 * (AppViewModel.step). A step is part of a run when it comes within [quickMs] of the step before, or
 * from a key held down.
 */
internal class StepRun(private val quickMs: Long) {

    private var lastStepAtMs: Long? = null

    /** A step at [nowMs] (elapsed time); [held]: from a key held down. Whether it is part of a run. */
    fun step(nowMs: Long, held: Boolean): Boolean {
        val last = lastStepAtMs
        lastStepAtMs = nowMs
        return held || (last != null && nowMs - last < quickMs)
    }
}

/**
 * The pace of a channel key held down (▲ ▼ on the picture, CH+ CH−): the press steps one channel at
 * once, then nothing for [FIRST_STEP_AFTER_MS], so that a press held a little long goes one channel
 * as before; then a step every half second, five a second from [FASTER_AFTER_MS], ten a second from
 * [FASTEST_AFTER_MS], to get across a long playlist. Only the channel the hold stops on is tuned
 * (AppViewModel.step), so the pace costs no connections to the provider.
 *
 * Timed from the key's repeats, which most remotes send 20 to 30 times a second, but not counted
 * from them: the steps keep their pace whatever the remote's, and never come more than one to a
 * repeat (an IR remote repeating every 108 ms makes the fastest about nine a second).
 */
internal class HeldZapPace {

    private var pressedAtMs = 0L
    private var nextStepAtMs = Long.MAX_VALUE

    /** The key went down at [nowMs] (its first press): the step it makes is the caller's. */
    fun pressed(nowMs: Long) {
        pressedAtMs = nowMs
        nextStepAtMs = nowMs + FIRST_STEP_AFTER_MS
    }

    /** A repeat of the key held down, at [nowMs]: whether it steps a channel now. */
    fun repeat(nowMs: Long): Boolean {
        if (nowMs < nextStepAtMs) return false
        val gap = gapMs(nowMs - pressedAtMs)
        // Kept to the pace on average; after a late repeat, the next step waits at least half a step,
        // rather than coming with the very next repeat to catch up.
        nextStepAtMs = maxOf(nextStepAtMs + gap, nowMs + gap / 2)
        return true
    }

    /** Whether, held until [nowMs], the steps come too fast to read a banner's Now and Next. */
    fun fast(nowMs: Long): Boolean = nowMs - pressedAtMs >= FASTER_AFTER_MS

    companion object {
        const val FIRST_STEP_AFTER_MS = 2_000L
        const val FASTER_AFTER_MS = 4_000L
        const val FASTEST_AFTER_MS = 6_000L

        /** The time between two steps, for a key held [heldMs]. */
        fun gapMs(heldMs: Long): Long = when {
            heldMs < FASTER_AFTER_MS -> 500L
            heldMs < FASTEST_AFTER_MS -> 200L
            else -> 100L
        }
    }
}
