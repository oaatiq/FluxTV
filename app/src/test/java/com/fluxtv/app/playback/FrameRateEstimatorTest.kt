package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameRateEstimatorTest {

    /** Feeds [times] in order; the first rate given, or null when none came. */
    private fun FrameRateEstimator.rateOf(times: List<Long>): Float? {
        for (t in times) onFrame(t)?.let { return it }
        return null
    }

    /** Presentation times of [frames] frames [ticks] apart on MPEG-TS's 90 kHz clock, as Media3 gives them. */
    private fun tsTimes(ticks: Long, frames: Int, startTicks: Long = 0): List<Long> =
        (0 until frames).map { (startTicks + it * ticks) * 1_000_000 / 90_000 }

    @Test
    fun theUsualTsRatesAreFound() {
        assertEquals(25f, FrameRateEstimator().rateOf(tsTimes(3600, 60)))
        assertEquals(50f, FrameRateEstimator().rateOf(tsTimes(1800, 60)))
        assertEquals(30f, FrameRateEstimator().rateOf(tsTimes(3000, 60)))
        assertEquals(24f, FrameRateEstimator().rateOf(tsTimes(3750, 60)))
    }

    @Test
    fun ntscRatesAreToldFromTheRoundOnes() {
        // 0.1% apart: 29.97 on a 30 Hz mode would show a frame twice every 33 s.
        assertEquals(30_000f / 1001f, FrameRateEstimator().rateOf(tsTimes(3003, 60)))
        assertEquals(24_000f / 1001f, FrameRateEstimator().rateOf(tsTimes(3754, 60))!!, 0.001f)
        assertEquals(60_000f / 1001f, FrameRateEstimator().rateOf(tsTimes(1501, 60))!!, 0.002f)
    }

    @Test
    fun itTakesUnderASecondAt25Fps() {
        val estimator = FrameRateEstimator()
        val times = tsTimes(3600, 60)
        // 24 gaps need 25 frames.
        for (t in times.take(FrameRateEstimator.INTERVALS)) assertNull(estimator.onFrame(t))
        assertEquals(25f, estimator.onFrame(times[FrameRateEstimator.INTERVALS]))
    }

    @Test
    fun droppedFramesDoNotChangeTheRate() {
        // Every tenth frame is not shown: its gap is twice as long.
        val times = tsTimes(3600, 80).filterIndexed { i, _ -> i % 10 != 5 }
        assertEquals(25f, FrameRateEstimator().rateOf(times))
    }

    @Test
    fun aJumpInTheClockIsLeftOut() {
        val times = tsTimes(3600, 10) + tsTimes(3600, 40, startTicks = 90_000 * 600)
        assertEquals(25f, FrameRateEstimator().rateOf(times))
        val backwards = tsTimes(3600, 10, startTicks = 90_000 * 600) + tsTimes(3600, 40)
        assertEquals(25f, FrameRateEstimator().rateOf(backwards))
    }

    @Test
    fun aClockALittleOffStillGivesTheUsualRate() {
        // 40.1 ms a frame: 24.94 fps, taken as 25.
        val times = (0 until 60).map { it * 40_100L }
        assertEquals(25f, FrameRateEstimator().rateOf(times))
    }

    @Test
    fun anUnusualRateIsGivenAsMeasured() {
        assertEquals(20f, FrameRateEstimator().rateOf((0 until 60).map { it * 50_000L }))
        assertEquals(12.5f, FrameRateEstimator().rateOf((0 until 60).map { it * 80_000L }))
    }

    @Test
    fun aRateThatKeepsChangingEndsAsNone() {
        // Gaps of 50 and 33 ms in turn (pulled-down film): no rate holds.
        var t = 0L
        val times = (0 until FrameRateEstimator.MAX_FRAMES).map { i -> t.also { t += if (i % 2 == 0) 50_000 else 33_333 } }
        val estimator = FrameRateEstimator()
        for (time in times.dropLast(1)) assertNull(estimator.onFrame(time))
        assertEquals(0f, estimator.onFrame(times.last()))
    }

    @Test
    fun aResetStartsCountingAgain() {
        val estimator = FrameRateEstimator()
        estimator.rateOf(tsTimes(3600, 60))
        estimator.reset()
        // Not 25 from what came before: the next channel is counted from its own frames.
        for (t in tsTimes(3000, FrameRateEstimator.INTERVALS)) assertNull(estimator.onFrame(t))
        assertEquals(30f, estimator.rateOf(tsTimes(3000, 10, startTicks = 3000L * FrameRateEstimator.INTERVALS)))
    }
}
