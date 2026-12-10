package com.fluxtv.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which channel steps are part of a quick run, whose last channel alone is tuned. */
class StepRunTest {

    @Test
    fun aLoneStepTunesAtOnce() {
        val run = StepRun(quickMs = 400)
        assertFalse(run.step(nowMs = 10_000, held = false))
        // A second press after the picture has had time to show is a lone step too.
        assertFalse(run.step(nowMs = 11_500, held = false))
    }

    @Test
    fun stepsCloseTogetherAreARun() {
        val run = StepRun(quickMs = 400)
        assertFalse(run.step(nowMs = 10_000, held = false))
        assertTrue(run.step(nowMs = 10_250, held = false))
        assertTrue(run.step(nowMs = 10_500, held = false))
        // The run is over: the next press tunes at once.
        assertFalse(run.step(nowMs = 10_900, held = false))
    }

    @Test
    fun aHeldKeysStepsAreARun() {
        val run = StepRun(quickMs = 400)
        assertFalse(run.step(nowMs = 10_000, held = false))
        // Held past 2 s, a step every 500 ms: each is part of the run, though further apart than 400 ms.
        assertTrue(run.step(nowMs = 12_000, held = true))
        assertTrue(run.step(nowMs = 12_500, held = true))
    }

    @Test
    fun theFirstStepEverIsLone() {
        // Elapsed time can be small just after a boot: no step before it is no run.
        assertFalse(StepRun(quickMs = 400).step(nowMs = 100, held = false))
    }
}
