package com.fluxtv.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldArrowGateTest {

    @Test
    fun aPressOfItsOwnAlwaysMoves() {
        val gate = HeldArrowGate()
        assertTrue(gate.down(repeatCount = 0))
        // Pressed again before anything was drawn: still the Viewer's own press.
        assertTrue(gate.down(repeatCount = 0))
    }

    @Test
    fun whereDrawingKeepsUpEveryRepeatMoves() {
        val gate = HeldArrowGate()
        assertTrue(gate.down(0))
        for (i in 1..40) {
            gate.drawn()
            assertTrue("repeat $i", gate.down(i))
        }
    }

    @Test
    fun repeatsThatComeBeforeTheNextFrameAreDropped() {
        val gate = HeldArrowGate()
        assertTrue(gate.down(0))
        // A slow frame: three repeats queued while it was drawn.
        assertFalse(gate.down(1))
        assertFalse(gate.down(2))
        gate.drawn()
        assertTrue(gate.down(3))
        assertFalse(gate.down(4))
    }

    @Test
    fun aHeldArrowOnASlowScreenMovesOncePerFrameAndStopsWhenLetGo() {
        // Repeats every 50 ms, a frame every 120 ms, for 3 s of holding.
        val gate = HeldArrowGate()
        var moves = 0
        var nextFrame = 120L
        for (t in 0L..3_000L step 50L) {
            while (nextFrame <= t) {
                gate.drawn()
                nextFrame += 120L
            }
            if (gate.down(repeatCount = (t / 50L).toInt())) moves++
        }
        // One step per frame drawn (and the press), not one per repeat (61): nothing is left queued
        // to run on after the arrow is let go.
        assertEquals(26, moves)
    }
}
