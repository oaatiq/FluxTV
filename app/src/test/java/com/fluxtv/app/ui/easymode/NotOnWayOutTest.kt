package com.fluxtv.app.ui.easymode

import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.playback.PlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotOnWayOutTest {

    private fun channel(number: Int, name: String, group: String = "Morocco", url: String = "http://p/live/u/p/$number.ts") =
        Channel(stableId = "id$number", number = number, name = name, url = url, group = group)

    private val morocco = listOf(
        channel(881, "|MA| ARRABIAA FHD"),
        channel(882, "|MA| ARRABIAA HD"),
        channel(883, "|MA| LAAYOUNE TV HD"),
        channel(884, "|MA| AL MAGHRIBIA FHD"),
        channel(885, "|MA| AL MAGHRIBIA HD"),
        channel(892, "|MA| MEDI 1 TV")
    )

    @Test
    fun theSameChannelInAnotherQualityIsItsOtherVersion() {
        assertEquals(882, ChannelVersions.otherVersion(morocco[0], morocco, emptySet())?.number)
        assertEquals(884, ChannelVersions.otherVersion(morocco[4], morocco, emptySet())?.number)
        assertNull(ChannelVersions.otherVersion(morocco[5], morocco, emptySet()))
    }

    @Test
    fun theNumberInANameIsPartOfIt() {
        val sports = listOf(channel(1, "beIN SPORTS 1 HD"), channel(2, "beIN SPORTS 2 HD"), channel(3, "beIN SPORTS 1 SD"))
        assertEquals(3, ChannelVersions.otherVersion(sports[0], sports, emptySet())?.number)
        assertNull(ChannelVersions.otherVersion(sports[1], sports, emptySet()))
        // A channel an hour later is another channel.
        val shifted = listOf(channel(10, "TF1 HD"), channel(11, "TF1 +1"))
        assertNull(ChannelVersions.otherVersion(shifted[0], shifted, emptySet()))
    }

    @Test
    fun qualityWrittenSmallStillCounts() {
        val list = listOf(channel(1, "TF1 ᶠᴴᴰ"), channel(2, "TF1ᴴᴰ"), channel(3, "TF1 ʜᴅ"), channel(4, "TF1 (Backup)"))
        assertEquals(ChannelVersions.keyOf("TF1"), ChannelVersions.keyOf("TF1 ᶠᴴᴰ"))
        assertEquals(ChannelVersions.keyOf("TF1"), ChannelVersions.keyOf("TF1ᴴᴰ"))
        assertEquals(ChannelVersions.keyOf("TF1"), ChannelVersions.keyOf("TF1 ʜᴅ"))
        assertEquals(ChannelVersions.keyOf("TF1"), ChannelVersions.keyOf("TF1 (Backup)"))
        assertEquals(2, ChannelVersions.otherVersion(list[0], list, emptySet())?.number)
    }

    @Test
    fun anotherProvidersLabelIsAnotherChannel() {
        val list = listOf(channel(1, "FR| TF1 HD"), channel(2, "BE| TF1 HD"))
        assertNotEquals(ChannelVersions.keyOf("FR| TF1 HD"), ChannelVersions.keyOf("BE| TF1 HD"))
        assertNull(ChannelVersions.otherVersion(list[0], list, emptySet()))
    }

    @Test
    fun aNameOfQualityWordsAloneHasNoVersions() {
        assertNull(ChannelVersions.keyOf("HD"))
        assertNull(ChannelVersions.keyOf("|MA| FHD"))
    }

    @Test
    fun theSameStreamUnderAnotherCategoryIsNotAnotherVersion() {
        val list = listOf(channel(1, "ARRABIAA FHD"), channel(50, "ARRABIAA FHD", group = "Favourites", url = "http://p/live/u/p/1.ts"))
        assertNull(ChannelVersions.otherVersion(list[0], list, emptySet()))
    }

    @Test
    fun itsOwnCategoryComesBeforeANearerNumber() {
        val list = listOf(
            channel(100, "2M HD", group = "Morocco"),
            channel(101, "2M SD", group = "Africa"),
            channel(140, "2M FHD", group = "Morocco")
        )
        assertEquals(140, ChannelVersions.otherVersion(list[0], list, emptySet())?.number)
    }

    @Test
    fun aVersionFoundNotOnIsNotOffered() {
        val out = notOnWayOut(morocco[0], morocco, previousId = "id892", playback = PlaybackStatus(notOn = setOf("id881", "id882")))
        assertEquals(NotOnWayOut(morocco[5], NotOnWayOut.Kind.BACK), out)
    }

    @Test
    fun withNoOtherVersionTheWayOutIsTheChannelBefore() {
        val out = notOnWayOut(morocco[2], morocco, previousId = "id892", playback = PlaybackStatus())
        assertEquals(NotOnWayOut(morocco[5], NotOnWayOut.Kind.BACK), out)
        assertEquals("Back to", out?.verb)
    }

    @Test
    fun anotherVersionComesBeforeTheChannelBefore() {
        val out = notOnWayOut(morocco[0], morocco, previousId = "id892", playback = PlaybackStatus())
        assertEquals(NotOnWayOut(morocco[1], NotOnWayOut.Kind.OTHER_VERSION), out)
        assertEquals("Watch", out?.verb)
    }

    @Test
    fun noWayOutBackToAChannelThatIsNotOnEither() {
        // From 882, back to 881 is no way out when 881 was not on a moment ago.
        val out = notOnWayOut(morocco[2], morocco, previousId = "id881", playback = PlaybackStatus(notOn = setOf("id881")))
        assertNull(out)
        assertNull(notOnWayOut(morocco[2], morocco, previousId = "id883", playback = PlaybackStatus()))
        assertNull(notOnWayOut(morocco[2], morocco, previousId = null, playback = PlaybackStatus()))
    }
}
