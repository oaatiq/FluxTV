package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodBufferPlanTest {

    private val mb = 1024 * 1024

    @Test
    fun aLowMemoryBoxBuffersAheadOnly() {
        // 192 MB of heap: 48 MB, none of it spent on what was played.
        val plan = VodPlayerFactory.bufferPlan(192)
        assertEquals(48 * mb, plan.targetBytes)
        assertEquals(0, plan.backBufferMs)
        assertEquals(32 * mb, VodPlayerFactory.bufferPlan(128).targetBytes)
        assertEquals(0, VodPlayerFactory.bufferPlan(128).backBufferMs)
    }

    @Test
    fun aBiggerHeapIsCappedAsLiveTvIs() {
        // Media3's own cap, about 140 MB, was more than half of a 256 MB heap.
        for (heapMb in listOf(256, 384, 512, 1024)) {
            assertEquals("$heapMb MB", PlayerFactory.bufferBytes(heapMb), VodPlayerFactory.bufferPlan(heapMb).targetBytes)
        }
    }

    @Test
    fun whatWasPlayedIsKeptWhereTheCapHasRoomForIt() {
        // 256 MB: a third of 64 MB holds 7 s at 25 Mbit/s, short of 10 s back: none kept.
        assertEquals(0, VodPlayerFactory.bufferPlan(256).backBufferMs)
        // 384 MB: about 11 s, enough for 10 s back to be instant.
        assertEquals(10_737, VodPlayerFactory.bufferPlan(384).backBufferMs)
        assertEquals(14_316, VodPlayerFactory.bufferPlan(512).backBufferMs)
        assertEquals(15_000, VodPlayerFactory.bufferPlan(1024).backBufferMs)
    }

    @Test
    fun whatWasPlayedNeverTakesTheRoomAheadOfAFilmUpTo75Mbits() {
        val bytesPerSecondAt75 = 75_000_000L / 8
        for (heapMb in 64..2048 step 8) {
            val plan = VodPlayerFactory.bufferPlan(heapMb)
            val cap = plan.targetBytes!!.toLong()
            val played = plan.backBufferMs * bytesPerSecondAt75 / 1000
            assertTrue("$heapMb MB: ${plan.backBufferMs} ms", played <= cap)
            // Kept at all, it is long enough for 10 s back.
            assertTrue("$heapMb MB: ${plan.backBufferMs} ms", plan.backBufferMs == 0 || plan.backBufferMs >= VodPlayerFactory.SEEK_BACK_MS)
        }
    }

    @Test
    fun aHeapNotKnownIsLeftToMedia3() {
        val plan = VodPlayerFactory.bufferPlan(0)
        assertNull(plan.targetBytes)
        assertEquals(15_000, plan.backBufferMs)
    }
}
