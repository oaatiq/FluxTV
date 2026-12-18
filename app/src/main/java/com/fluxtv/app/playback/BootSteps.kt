package com.fluxtv.app.playback

import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import com.fluxtv.app.BuildConfig

/**
 * How the app's own cold start went, phase by phase, for Diagnostics (MotionTV, BuildConfig.START_STEPS):
 * from Android starting the process to the first channel playing, so the wait before a channel is even
 * tuned can be told apart from the channel's own start ([StartTimeline]). Each phase keeps the first time
 * it was reached, on SystemClock.elapsedRealtime (monotonic), and the whole start is told once per
 * process, in the history and on adb as one `[startsteps] Boot steps: …` line, once the first channel
 * plays (and its picture is in). The line holds phase names and milliseconds only: no address, channel
 * or account.
 *
 * What it can't tell: a process Android started for the boot receiver, a service or a worker before the
 * screen opened shows a long wait before "activity"; "tune" is the first tune in the process, which is
 * the start channel's unless someone zapped before it played; "first frame" is the first time the
 * screen's views were about to be drawn, not the first frame with everything in it.
 */
class BootTimeline {

    /** The phases, in the order a cold start normally reaches them. */
    enum class Phase(val label: String) {
        PROCESS("process"),
        APP_CREATE("app"),
        APP_READY("app ready"),
        ACTIVITY("activity"),
        FIRST_FRAME("first frame"),
        SETTINGS("settings"),
        CACHE_READ("cache read"),
        SORTED("sorted"),
        START_CHANNEL("start channel"),
        SURFACE("surface"),
        TUNE("tune"),
        HANDED_OVER("handed over"),
        PICTURE("picture"),
        PLAYING("playing")
    }

    private val times = LongArray(Phase.entries.size) { -1L }

    /** Whether the start has been told; nothing is marked after that. */
    @Volatile
    var told = false
        private set

    /** Notes [phase] as reached at [atMs]; only the first time counts, and a time of 0 or less is no time. */
    @Synchronized
    fun mark(phase: Phase, atMs: Long) {
        if (told || atMs <= 0L) return
        if (times[phase.ordinal] <= 0L) times[phase.ordinal] = atMs
    }

    /**
     * The start once the first channel plays and, when [needPicture], its picture is in too; null before
     * that and after it was told once.
     */
    @Synchronized
    fun takeLine(needPicture: Boolean): String? {
        if (told || at(Phase.PLAYING) == null) return null
        if (needPicture && at(Phase.PICTURE) == null) return null
        told = true
        return line()
    }

    /**
     * Each phase in ms from the process start (from the app's start when the process start isn't known),
     * "—" for one not reached, then the longest wait between two phases in the order they happened.
     */
    @Synchronized
    fun line(): String {
        val base = at(Phase.PROCESS) ?: at(Phase.APP_CREATE) ?: times.filter { it > 0L }.minOrNull() ?: 0L
        return buildString {
            append("Boot steps: ")
            Phase.entries.forEachIndexed { i, phase ->
                if (i > 0) append(" · ")
                append(phase.label).append(' ')
                val at = at(phase)
                if (at == null) append('—') else append(at - base).append(" ms")
            }
            val reached = Phase.entries.filter { at(it) != null }.sortedBy { times[it.ordinal] }
            var longest: Pair<Int, Long>? = null
            for (i in 1 until reached.size) {
                val wait = times[reached[i].ordinal] - times[reached[i - 1].ordinal]
                if (longest == null || wait > longest.second) longest = i to wait
            }
            longest?.let { (i, wait) ->
                append(" · longest wait ").append(reached[i - 1].label).append(" → ").append(reached[i].label)
                append(' ').append(wait).append(" ms")
            }
        }
    }

    private fun at(phase: Phase): Long? = times[phase.ordinal].takeIf { it > 0L }
}

/** This process's [BootTimeline], or none when start steps are off; every call then does nothing. */
object BootSteps {

    val timeline: BootTimeline? = if (BuildConfig.START_STEPS) BootTimeline() else null

    /** Notes [phase] as reached now. */
    fun mark(phase: BootTimeline.Phase) {
        val timeline = timeline ?: return
        if (!timeline.told) timeline.mark(phase, SystemClock.elapsedRealtime())
    }

    /** Notes [phase] as reached at [atMs] (SystemClock.elapsedRealtime). */
    fun markAt(phase: BootTimeline.Phase, atMs: Long) {
        timeline?.mark(phase, atMs)
    }

    /** Notes the first frame the first time [view]'s window is about to draw, then stops listening. */
    fun markFirstDraw(view: View) {
        val timeline = timeline ?: return
        if (timeline.told) return
        view.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val observer = view.viewTreeObserver
                if (observer.isAlive) observer.removeOnPreDrawListener(this)
                timeline.mark(BootTimeline.Phase.FIRST_FRAME, SystemClock.elapsedRealtime())
                return true
            }
        })
    }
}
