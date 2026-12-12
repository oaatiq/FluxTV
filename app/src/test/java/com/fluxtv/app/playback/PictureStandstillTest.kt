package com.fluxtv.app.playback

import com.fluxtv.app.playback.PictureStandstill.Companion.FROZEN_PICTURE_MS
import com.fluxtv.app.playback.PictureStandstill.Companion.MIN_DROPPED_FRAMES_FOR_LATENESS
import com.fluxtv.app.playback.PictureStandstill.Companion.MIN_FRAMES_BEFORE_FREEZE
import com.fluxtv.app.playback.PictureStandstill.Companion.NO_PICTURE_MS
import com.fluxtv.app.playback.PictureStandstill.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a picture standing still while its channel plays on calls for (the frozen-picture watch). */
class PictureStandstillTest {

    /** Still for [stillMs], with playback moving on all that while, nothing dropped. */
    private fun still(frames: Int, stillMs: Long, dropped: Int = 0) =
        PictureStandstill(framesShown = frames, stillForMs = stillMs, playedOnMs = stillMs, droppedMeanwhile = dropped).verdict

    @Test
    fun aPictureThatHadComeInSteadilyIsFrozenAfterSixSeconds() {
        assertEquals(Verdict.WAIT, still(frames = 500, stillMs = FROZEN_PICTURE_MS - 1))
        assertEquals(Verdict.FROZEN, still(frames = 500, stillMs = FROZEN_PICTURE_MS))
    }

    @Test
    fun aPictureThatStopsWithinItsFirstSecondsIsCaught() {
        // A channel's first 30 frames, then nothing while the sound plays on. Frames counted from the
        // watch's first look, two seconds in, were none at all, and neither rule ever took it.
        assertEquals(Verdict.WAIT, still(frames = 30, stillMs = FROZEN_PICTURE_MS))
        assertEquals(Verdict.FROZEN, still(frames = 30, stillMs = NO_PICTURE_MS))
        // Its first frame and nothing after it.
        assertEquals(Verdict.FROZEN, still(frames = 1, stillMs = NO_PICTURE_MS))
    }

    @Test
    fun theFramesBeforeAStallCount() {
        // Coming back from a stall, the decoder's frames since the load are thousands: a stop now is
        // a freeze at six seconds, as before the stall.
        assertEquals(Verdict.FROZEN, still(frames = 9_000, stillMs = FROZEN_PICTURE_MS))
        assertEquals(Verdict.FROZEN, still(frames = MIN_FRAMES_BEFORE_FREEZE, stillMs = FROZEN_PICTURE_MS))
        assertEquals(Verdict.WAIT, still(frames = MIN_FRAMES_BEFORE_FREEZE - 1, stillMs = FROZEN_PICTURE_MS))
    }

    @Test
    fun soundWithNoPictureAtAllIsNoPictureNotAFreeze() {
        assertEquals(Verdict.WAIT, still(frames = 0, stillMs = NO_PICTURE_MS - 1))
        assertEquals(Verdict.NO_PICTURE, still(frames = 0, stillMs = NO_PICTURE_MS))
        // However long: no frame ever is the view's, not the decoder's.
        assertEquals(Verdict.NO_PICTURE, still(frames = 0, stillMs = 60_000))
    }

    @Test
    fun aBusyBoxDroppingLateFramesIsLeftToCatchUp() {
        assertEquals(Verdict.BEHIND, still(frames = 500, stillMs = FROZEN_PICTURE_MS, dropped = MIN_DROPPED_FRAMES_FOR_LATENESS))
        assertEquals(Verdict.FROZEN, still(frames = 500, stillMs = FROZEN_PICTURE_MS, dropped = MIN_DROPPED_FRAMES_FOR_LATENESS - 1))
        assertEquals(Verdict.BEHIND, still(frames = 20, stillMs = NO_PICTURE_MS, dropped = 40))
    }

    @Test
    fun playbackThatDidNotMoveOnIsNoFreeze() {
        // Still for long enough, but the clock hardly moved: not a picture left behind by its sound.
        val stalled = PictureStandstill(framesShown = 500, stillForMs = 30_000, playedOnMs = FROZEN_PICTURE_MS * 2 / 3 - 1, droppedMeanwhile = 0)
        assertEquals(Verdict.WAIT, stalled.verdict)
        val fewFrames = PictureStandstill(framesShown = 10, stillForMs = 30_000, playedOnMs = NO_PICTURE_MS * 2 / 3 - 1, droppedMeanwhile = 0)
        assertEquals(Verdict.WAIT, fewFrames.verdict)
    }
}
