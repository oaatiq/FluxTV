package com.fluxtv.app.playback

/**
 * How long the last [kept] channels tuned took to show their first picture, and what is typical of
 * them (MotionTV's Diagnostics, [com.fluxtv.app.BuildConfig.PICTURE_TIMING]). Typical is the middle
 * one, which a single channel slow to answer does not pull up as it would an average.
 */
internal class PictureTimes(private val kept: Int = 20) {
    private val times = ArrayDeque<Long>()

    /** How many times are kept, up to [kept]. */
    val count: Int get() = times.size

    /** The middle time of those kept (half way between the two middle ones for an even count); 0 for none. */
    val typical: Long
        get() {
            if (times.isEmpty()) return 0L
            val sorted = times.sorted()
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
        }

    /** One more channel showed its picture [ms] after it was asked for; the oldest goes past [kept]. */
    fun add(ms: Long) {
        times.addLast(ms)
        while (times.size > kept) times.removeFirst()
    }
}
