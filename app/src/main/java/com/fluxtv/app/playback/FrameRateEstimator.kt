package com.fluxtv.app.playback

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Finds a picture's frame rate from when its frames are due, for a stream that does not say it.
 * Media3 reads no frame rate from plain MPEG-TS (H.264, H.265 or MPEG-2), the way most IPTV channels
 * come, so the TV's refresh rate could only be matched to HLS channels that list theirs, and films.
 *
 * Fed the presentation time of each frame shown. Gaps that disagree with the rest (a frame dropped,
 * a jump in the stream's clock) are left out. The rate is given once [INTERVALS] gaps in a row mostly
 * agree, as the nearest of the usual rates when one is that close (29.97, not 29.969). Fed by one
 * thread at a time.
 */
internal class FrameRateEstimator {

    private val gaps = LongArray(INTERVALS)
    private var count = 0
    private var frames = 0
    private var lastUs = NONE

    fun reset() {
        count = 0
        frames = 0
        lastUs = NONE
    }

    /**
     * One more frame, due at [presentationTimeUs]. Returns the frame rate once it is known; 0 when
     * [MAX_FRAMES] frames have gone by without a steady one (a rate that keeps changing); null while
     * it is still counting.
     */
    fun onFrame(presentationTimeUs: Long): Float? {
        frames++
        val last = lastUs
        lastUs = presentationTimeUs
        if (last != NONE) {
            val gap = presentationTimeUs - last
            if (gap in MIN_GAP_US..MAX_GAP_US) {
                gaps[count % INTERVALS] = gap
                count++
                if (count >= INTERVALS) steadyRate()?.let { return it }
            }
        }
        return if (frames >= MAX_FRAMES) 0f else null
    }

    /** The rate of the last [INTERVALS] gaps, when nearly all of them agree. */
    private fun steadyRate(): Float? {
        val median = gaps.sortedArray()[INTERVALS / 2]
        val agreeing = gaps.filter { abs(it - median) * 1000 <= median * SPREAD_PER_MILLE }
        if (agreeing.size < MIN_AGREEING) return null
        return usualRate(1_000_000.0 / agreeing.average())
    }

    companion object {
        /** Gaps measured: just under a second at 25 fps, the time [MIN_AGREEING] of them take. */
        const val INTERVALS = 24

        /** Of [INTERVALS], how many must agree: a dropped frame or two does not hold the rate up. */
        const val MIN_AGREEING = 21

        /** How far a gap may be from the middle one and still agree with it: 1%. */
        private const val SPREAD_PER_MILLE = 10

        /** After this many frames (12 s at 25 fps) with no steady rate, it is said to be none. */
        const val MAX_FRAMES = 300

        /** Gaps outside 250 to about 9.5 frames a second are a jump in the clock, not a frame. */
        private const val MIN_GAP_US = 4_000L
        private const val MAX_GAP_US = 105_000L

        private const val NONE = Long.MIN_VALUE

        /**
         * The rates video is made at. One measured within [USUAL_RATE_ERROR] of one (the 0.5% a TV
         * mode may be off too, see RefreshRateMatch) is taken as the nearest: an encoder's clock a
         * little off still gives 25, and the same 25 each time, which the TV's mode is already in.
         */
        private val USUAL_RATES = floatArrayOf(
            15f, 24_000f / 1001f, 24f, 25f, 30_000f / 1001f, 30f, 48f, 50f, 60_000f / 1001f, 60f, 100f, 120f
        )
        private const val USUAL_RATE_ERROR = 0.005

        /** [measured], as the usual rate nearest it when that is close enough, else to a thousandth. */
        internal fun usualRate(measured: Double): Float {
            val nearest = USUAL_RATES.minBy { abs(it - measured) }
            return if (abs(nearest - measured) <= measured * USUAL_RATE_ERROR) nearest
            else (measured * 1000).roundToInt() / 1000f
        }
    }
}
