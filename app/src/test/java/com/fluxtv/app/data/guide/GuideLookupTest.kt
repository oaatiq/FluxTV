package com.fluxtv.app.data.guide

import com.fluxtv.app.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideLookupTest {

    private val tf1 = listOf(Programme(0, 1_000, "Journal"), Programme(1_000, 2_000, "Météo"))
    private val m6 = listOf(Programme(0, 2_000, "Film"))
    private val guide = Guide(
        byKey = mapOf("i:tf1.fr" to tf1, "n:m6" to m6),
        updatedAtMs = 0L,
        sources = emptyList(),
        playlistId = null,
        channelCount = 2
    )

    private fun channel(name: String, tvgId: String? = null, number: Int = 1) =
        Channel(stableId = "u:$name", number = number, name = name, url = "http://example.test/$name", tvgId = tvgId)

    @Test
    fun aChannelIsFoundByItsTvgIdThenByItsNameAndAgainTheSame() {
        val byId = channel("TF1 HD", tvgId = "TF1.fr")
        val byName = channel("FR: M6 HD")
        repeat(3) {
            assertSame(tf1, guide.programmesFor(byId))
            assertSame(m6, guide.programmesFor(byName))
            assertEquals("Météo", guide.nowAndNext(byId, 1_500)?.now?.title)
            assertEquals("Film", guide.nowAndNext(byName, 500)?.now?.title)
        }
    }

    @Test
    fun aChannelTheGuideDoesNotHaveStaysWithoutProgrammes() {
        val unknown = channel("Arte")
        repeat(3) {
            assertNull(guide.programmesFor(unknown))
            assertNull(guide.nowAndNext(unknown, 500))
        }
    }

    @Test
    fun theSharedEmptyGuideRemembersNoChannelItHasNothingToMatchOn() {
        repeat(3) { i -> assertNull(Guide.EMPTY.programmesFor(channel("Unknown $i", number = i))) }
        // A populated guide that simply has no programmes keeps its useful memoization.
        assertNull(guide.programmesFor(channel("Arte")))
        assertNull(guide.programmesFor(channel("Arte")))
    }

    @Test
    fun aChannelRenamedByARefreshIsLookedUpAgain() {
        // Same identity, another name: what the guide finds goes by the channel as it is now.
        assertNull(guide.programmesFor(channel("Arte")))
        assertSame(m6, guide.programmesFor(channel("Arte").copy(name = "M6")))
    }

    @Test
    fun moreChannelsThanItKeepsAreStillAnsweredRight() {
        for (i in 0 until 50_500) assertNull(guide.programmesFor(channel("Unknown $i", number = i)))
        assertSame(m6, guide.programmesFor(channel("M6")))
    }

    private fun guideFor(channels: List<Channel>) = Guide(
        byKey = emptyMap(),
        updatedAtMs = 0L,
        sources = emptyList(),
        playlistId = null,
        channelCount = 0,
        wantedHashes = channels.flatMap { Guide.keysOf(it) }.map { it.hashCode() }.distinct().sorted().toIntArray()
    )

    @Test
    fun aGuideCoversTheChannelsItWasCutDownForAndNotOnesGainedSince() {
        val channels = listOf(channel("TF1 HD", tvgId = "TF1.fr"), channel("FR: M6 HD", number = 2))
        val guide = guideFor(channels)
        repeat(2) { assertTrue(guide.covers(channels)) }
        assertTrue(guide.covers(ArrayList(channels)))
        assertFalse(guide.covers(channels + channel("Arte", number = 3)))
    }

    @Test
    fun theChannelsAGuideWasMadeForAreCoveredWithoutLooking() {
        val channels = listOf(channel("TF1 HD", tvgId = "TF1.fr"), channel("FR: M6 HD", number = 2))
        // Cut down for none of them, as far as its keys go: only being told it was made for them answers.
        val guide = guideFor(emptyList())
        assertFalse(guide.covers(channels))
        guide.madeFor(channels)
        assertTrue(guide.covers(channels))
        // Another list, even of the same channels, is looked at.
        assertFalse(guide.covers(ArrayList(channels)))
    }
}
