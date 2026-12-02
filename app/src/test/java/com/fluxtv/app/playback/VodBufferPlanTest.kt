package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VodBufferPlanTest {

    @Test
    fun aLowMemoryBoxBuffersAheadOnly() {
        // 192 MB of heap: 48 MB, none of it spent on what was played.
        val plan = VodPlayerFactory.bufferPlan(192)
        assertEquals(48 * 1024 * 1024, plan.targetBytes)
        assertEquals(0, plan.backBufferMs)
        assertEquals(32 * 1024 * 1024, VodPlayerFactory.bufferPlan(128).targetBytes)
        assertEquals(0, VodPlayerFactory.bufferPlan(128).backBufferMs)
    }

    @Test
    fun elsewhereTheLast15SecondsStayForAnInstantStepBack() {
        val plan = VodPlayerFactory.bufferPlan(256)
        assertNull(plan.targetBytes)
        assertEquals(15_000, plan.backBufferMs)
    }

    @Test
    fun aHeapNotKnownIsNotCapped() {
        assertNull(VodPlayerFactory.bufferPlan(0).targetBytes)
    }
}
