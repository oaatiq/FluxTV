package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recency caps behind MTV-030: the most recently used keys stay, the rest go. */
class RecencyCappedTest {

    @Test
    fun aSetBeyondItsCapLosesItsLeastRecentlyUsedKey() {
        val set = RecencyCappedSet(3)
        for (key in listOf("a", "b", "c")) set.add(key)
        set.add("d")
        assertFalse("a" in set)
        assertTrue("d" in set)
        assertEquals(3, set.size)
    }

    @Test
    fun aKeyHeardAgainStaysWhileItsNeighboursGo() {
        val set = RecencyCappedSet(3)
        for (key in listOf("a", "b", "c")) set.add(key)
        assertTrue("a" in set)  // a use of it: b is now the least recently used
        set.add("d")
        assertTrue("a" in set)
        assertFalse("b" in set)
        assertTrue("c" in set)
        assertTrue("d" in set)
    }

    @Test
    fun aSetLosesNothingItDoesNotHaveTo() {
        val set = RecencyCappedSet(3)
        set.add("a")
        set.add("a")  // already one of the set: no key goes for it
        assertTrue("a" in set)
        set.remove("a")
        assertFalse("a" in set)
        assertEquals(0, set.size)
        set.removeAll(listOf("x", "y"))
        assertEquals(0, set.size)
    }

    @Test
    fun aMapBeyondItsCapLosesItsLeastRecentlyUsedKey() {
        val map = RecencyCappedMap(2)
        map["a"] = 1L
        map["b"] = 2L
        map["c"] = 3L
        assertNull(map["a"])
        assertEquals(2L, map["b"])
        assertEquals(3L, map["c"])
    }

    @Test
    fun aMapValueReadIsAUseOfIt() {
        val map = RecencyCappedMap(2)
        map["a"] = 1L
        map["b"] = 2L
        assertEquals(1L, map["a"])  // a read: b is now the least recently used
        map["c"] = 3L
        assertNull(map["b"])
        assertEquals(1L, map["a"])
        assertEquals(3L, map["c"])
    }

    @Test
    fun aMapValueWrittenAgainTakesNoSecondPlace() {
        val map = RecencyCappedMap(2)
        map["a"] = 1L
        map["a"] = 5L
        map["b"] = 2L
        map["c"] = 3L
        assertNull(map["a"])
        assertEquals(2L, map["b"])
        assertEquals(3L, map["c"])
    }
}
