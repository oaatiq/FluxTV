package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveBufferCapTest {

    private val mb = 1024 * 1024

    @Test
    fun aLowMemoryBoxGetsAQuarterOfItsHeap() {
        assertEquals(48 * mb, PlayerFactory.bufferBytes(192))
        assertEquals(32 * mb, PlayerFactory.bufferBytes(128))
    }

    @Test
    fun aBiggerHeapIsCappedToo() {
        // 30 s at 50 Mbit/s is about 190 MB: kept by time alone, it outgrew a 256 MB heap.
        assertEquals(64 * mb, PlayerFactory.bufferBytes(256))
        assertEquals(128 * mb, PlayerFactory.bufferBytes(512))
    }

    @Test
    fun aHeapNotKnownLeavesMedia3sOwnCap() {
        assertNull(PlayerFactory.bufferBytes(0))
    }
}
