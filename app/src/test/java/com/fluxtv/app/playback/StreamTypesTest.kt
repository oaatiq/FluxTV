package com.fluxtv.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What StreamTypeStore keeps of the addresses that are not what they look like, and its file's lines. */
class StreamTypesTest {

    @Test
    fun whatPlayedIsKeptAndWhatLooksRightIsForgotten() {
        val types = StreamTypes(max = 10)
        assertTrue(types.set("aa", true))
        assertEquals(true, types.get("aa"))
        // Played again the same way: nothing to write.
        assertFalse(types.set("aa", true))
        // The provider changed it, and it now plays as its address looks: forgotten.
        assertTrue(types.set("aa", null))
        assertNull(types.get("aa"))
        assertFalse(types.set("bb", null))
    }

    @Test
    fun onlyTheLatestAreKept() {
        val types = StreamTypes(max = 2)
        types.set("01", true)
        types.set("02", false)
        types.set("01", false) // changed: now the latest
        types.set("03", true)
        assertNull(types.get("02"))
        assertEquals(false, types.get("01"))
        assertEquals(listOf("p 01", "h 03"), types.lines())
    }

    @Test
    fun theFileIsReadUnderWhatWasLearnedSinceTheStart() {
        val types = StreamTypes(max = 10)
        // Learned before the file was read, on the first tune: that wins.
        types.set("0a", false)
        val clean = types.loadUnder(listOf("h 0a", "h 0b", "p 0c", "- 0c", "p 0d"))
        assertTrue(clean)
        assertEquals(false, types.get("0a"))
        assertEquals(true, types.get("0b"))
        assertNull(types.get("0c"))
        assertEquals(false, types.get("0d"))
    }

    @Test
    fun aDamagedLineIsSkipped() {
        val types = StreamTypes(max = 10)
        // The last line was cut short by a power cut, and another glued onto it.
        assertFalse(types.loadUnder(listOf("h 0a", "x 0b", "h 0zh 0c", "p")))
        assertEquals(true, types.get("0a"))
        assertEquals(listOf("h 0a"), types.lines())
    }

    @Test
    fun linesReadBackAsTheyWereWritten() {
        for (type in listOf(true, false, null)) {
            assertEquals("0f" to type, StreamTypes.parse(StreamTypes.line("0f", type)))
        }
    }

    @Test
    fun addressesAreKeptAsShortHashes() {
        val key = StreamTypeStore.keyOf("http://provider.example:8080/live/user/secret/123")
        assertEquals(16, key.length)
        assertFalse(key.contains("secret"))
        assertEquals(key, StreamTypeStore.keyOf("http://provider.example:8080/live/user/secret/123"))
        assertNotEquals(key, StreamTypeStore.keyOf("http://provider.example:8080/live/user/secret/124"))
    }
}
