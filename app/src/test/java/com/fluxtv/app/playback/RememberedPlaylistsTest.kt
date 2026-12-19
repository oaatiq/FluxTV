package com.fluxtv.app.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** Robolectric for android.net.Uri, which the data sources hand around. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RememberedPlaylistsTest {

    private val master = """
        #EXTM3U
        #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720
        720/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=9000000,RESOLUTION=1920x1080
        1080/index.m3u8
    """.trimIndent().toByteArray()

    private val media = """
        #EXTM3U
        #EXT-X-TARGETDURATION:4
        #EXTINF:4.0,
        seg1.ts
    """.trimIndent().toByteArray()

    private var now = 0L
    private val remembered = RememberedPlaylists(maxAgeMs = 60_000L, clock = { now })

    /** Keeps [bytes] for [address] under the current load's identity, as the data source files it. */
    private fun RememberedPlaylists.keep(address: String, bytes: ByteArray) {
        keep(keyFor(address), address, bytes)
    }

    @Test
    fun onlyMasterPlaylistsAreKept() {
        assertTrue(RememberedPlaylists.isMasterPlaylist(master))
        assertFalse(RememberedPlaylists.isMasterPlaylist(media))
        assertFalse(RememberedPlaylists.isMasterPlaylist(byteArrayOf(0x47, 0x40, 0x11, 0x10)))
        // A byte order mark and a blank line before the header are still a playlist.
        assertTrue(RememberedPlaylists.isMasterPlaylist(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), '\n'.code.toByte()) + master))

        remembered.newLoad()
        remembered.keep("http://a/media.m3u8", media)
        assertNull(remembered.serve("http://a/media.m3u8"))
        remembered.keep(remembered.keyFor("http://a/live.m3u8"), "http://cdn/live.m3u8?t=1", master)
        val copy = remembered.serve("http://a/live.m3u8")
        assertNotNull(copy)
        assertEquals("http://cdn/live.m3u8?t=1", copy!!.finalAddress)
    }

    @Test
    fun aCopyTooOldIsNotUsed() {
        remembered.newLoad()
        remembered.keep("http://a/live.m3u8", master)
        now = 60_001L
        assertNull(remembered.serve("http://a/live.m3u8"))
    }

    @Test
    fun whatWasServedBelongsToTheLoadItWasServedFor() {
        remembered.newLoad()
        remembered.keep("http://a/live.m3u8", master)
        remembered.newLoad()
        assertFalse(remembered.servedThisLoad("http://a/live.m3u8"))
        remembered.serve("http://a/live.m3u8")
        assertTrue(remembered.servedThisLoad("http://a/live.m3u8"))
        remembered.newLoad()
        assertFalse(remembered.servedThisLoad("http://a/live.m3u8"))
    }

    @Test
    fun aCopyIsOnTrialFromWhenItIsServedUntilTheChannelStarts() {
        remembered.newLoad()
        remembered.keep("http://a/live.m3u8", master)
        remembered.newLoad()
        assertFalse(remembered.copyOnTrial())
        remembered.serve("http://a/live.m3u8")
        assertTrue(remembered.copyOnTrial())
        remembered.started()
        assertFalse(remembered.copyOnTrial())
        remembered.serve("http://a/live.m3u8")
        remembered.newLoad()
        assertFalse(remembered.copyOnTrial())
        remembered.serve("http://a/live.m3u8")
        remembered.refuse(remembered.keyFor("http://a/live.m3u8"))
        assertFalse(remembered.copyOnTrial())
    }

    @Test
    fun aCopyThatDidNotWorkIsNeverKeptAgain() {
        remembered.newLoad()
        remembered.keep("http://a/live.m3u8", master)
        remembered.refuse(remembered.keyFor("http://a/live.m3u8"))
        assertNull(remembered.serve("http://a/live.m3u8"))
        remembered.keep("http://a/live.m3u8", master)
        assertNull(remembered.serve("http://a/live.m3u8"))
    }

    /** Served, then failed before the channel started, as FluxPlayerController.onPlayerError hears it. */
    private fun servedAndFailed(address: String, errorCode: Int) {
        remembered.newLoad()
        remembered.keep(address, master)
        remembered.newLoad()
        assertNotNull(remembered.serve(address))
        remembered.failed(remembered.keyFor(address), errorCode)
        assertFalse(remembered.copyOnTrial())
        assertNull(remembered.serve(address))
    }

    @Test
    fun aYoungCopyRefusedOrAPlaylistThatCannotBeReadIsNotKeptAgain() {
        servedAndFailed("http://a/live.m3u8", PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        remembered.keep("http://a/live.m3u8", master)
        assertNull(remembered.serve("http://a/live.m3u8"))

        servedAndFailed("http://b/live.m3u8", PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)
        remembered.keep("http://b/live.m3u8", master)
        assertNull(remembered.serve("http://b/live.m3u8"))
    }

    @Test
    fun aConnectionThatFailedIsLetOffOnce() {
        val address = "http://a/live.m3u8"
        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        // The provider's next answer is kept, and used.
        remembered.keep(address, master)
        assertNotNull(remembered.serve(address))

        // The same again before a copy of it worked: a copy whose links lead nowhere.
        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        remembered.keep(address, master)
        assertNull(remembered.serve(address))
    }

    @Test
    fun aCopyThatWorkedSinceIsLetOffAgain() {
        val address = "http://a/live.m3u8"
        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        remembered.keep(address, master)
        remembered.newLoad()
        assertNotNull(remembered.serve(address))
        remembered.started()

        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        remembered.keep(address, master)
        assertNotNull(remembered.serve(address))
    }

    /** As the app makes it: copies used for 10 min. */
    private val tenMinutes = RememberedPlaylists(clock = { now })

    /**
     * Kept now, served [servedAfterMs] later for a new load, and failed with [errorCode] [heardAfterMs]
     * after that, as FluxPlayerController.onPlayerError hears it.
     */
    private fun ranOut(
        address: String,
        servedAfterMs: Long,
        errorCode: Int = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        heardAfterMs: Long = 0L
    ) {
        tenMinutes.keep(address, master)
        now += servedAfterMs
        tenMinutes.newLoad()
        assertNotNull(tenMinutes.serve(address))
        now += heardAfterMs
        tenMinutes.failed(tenMinutes.keyFor(address), errorCode)
        assertFalse(tenMinutes.copyOnTrial())
        assertNull(tenMinutes.serve(address))
    }

    @Test
    fun aCopyThatRanOutIsUsedForHalfItsAgeFromThen() {
        val address = "http://a/live.m3u8"
        ranOut(address, servedAfterMs = 8 * 60_000L)
        assertEquals(4 * 60_000L, tenMinutes.maxAgeFor(address))
        // The provider's next answer is kept, and used within the new age only.
        tenMinutes.keep(address, master)
        now += 4 * 60_000L
        assertNotNull(tenMinutes.serve(address))
        tenMinutes.keep(address, master)
        now += 4 * 60_000L + 1
        assertNull(tenMinutes.serve(address))
        // Other channels keep the 10 min.
        assertEquals(RememberedPlaylists.MAX_AGE_MS, tenMinutes.maxAgeFor("http://b/live.m3u8"))
    }

    @Test
    fun theAgeIsTheCopysWhenItWasServedNotWhenTheFaultIsHeard() {
        val address = "http://a/live.m3u8"
        // Served 3 min old; the request took 30 s to time out.
        ranOut(address, servedAfterMs = 3 * 60_000L, heardAfterMs = 30_000L)
        assertEquals(90_000L, tenMinutes.maxAgeFor(address))
    }

    @Test
    fun linksThatDoNotLastAMinuteAreNotWorthACopy() {
        // Halved each time a copy runs out: 10 min, 5 min, 2.5 min, 75 s, then refused.
        val address = "http://a/live.m3u8"
        var age = RememberedPlaylists.MAX_AGE_MS
        repeat(3) {
            ranOut(address, servedAfterMs = age)
            age /= 2
            assertEquals(age, tenMinutes.maxAgeFor(address))
        }
        assertEquals(75_000L, age)
        ranOut(address, servedAfterMs = age)
        tenMinutes.keep(address, master)
        assertNull(tenMinutes.serve(address))

        // A copy that fails younger than twice the least age is refused at once.
        ranOut("http://b/live.m3u8", servedAfterMs = 2 * RememberedPlaylists.MIN_AGE_MS - 1)
        tenMinutes.keep("http://b/live.m3u8", master)
        assertNull(tenMinutes.serve("http://b/live.m3u8"))
    }

    @Test
    fun aConnectionThatFailedLeavesTheAgeAsItWas() {
        val address = "http://a/live.m3u8"
        ranOut(address, servedAfterMs = 8 * 60_000L, errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        assertEquals(RememberedPlaylists.MAX_AGE_MS, tenMinutes.maxAgeFor(address))
        tenMinutes.keep(address, master)
        assertNotNull(tenMinutes.serve(address))
    }

    @Test
    fun onlyTheLatestFewAreKept() {
        for (i in 0..RememberedPlaylists.MAX_PLAYLISTS) remembered.keep("http://a/$i.m3u8", master)
        assertNull(remembered.serve("http://a/0.m3u8"))
        assertNotNull(remembered.serve("http://a/${RememberedPlaylists.MAX_PLAYLISTS}.m3u8"))
    }

    @Test
    fun refusalRecordsAreCappedByRecency() {
        val address = "http://a/live.m3u8"
        remembered.newLoad()
        remembered.keep(address, master)
        remembered.newLoad()
        assertNotNull(remembered.serve(address))
        remembered.failed(remembered.keyFor(address), PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        remembered.keep(address, master)
        assertNull(remembered.serve(address))  // refused: not kept again

        // Records beyond the cap give way, the most recently heard of kept: the address is
        // opened the usual way again, at the cost of one start.
        for (i in 0 until RememberedPlaylists.MAX_RECORDS) remembered.refuse(remembered.keyFor("http://r/$i.m3u8"))
        remembered.keep(address, master)
        assertNotNull(remembered.serve(address))
    }

    @Test
    fun twoChannelsWithTheSameAddressButDifferentRequestsDoNotShareACopy() {
        val address = "http://a/live.m3u8"
        val asA = RememberedPlaylists.identityOf(StreamRequest(address, "PlayerA", emptyMap()))
        val asB = RememberedPlaylists.identityOf(StreamRequest(address, "PlayerB", mapOf("Referer" to "http://x/")))

        remembered.newLoad(asA)
        remembered.keep(address, master)
        assertNotNull(remembered.serve(address))

        // The same address, asked for as B: nothing of A's is served, and B's own answer
        // is kept under B's key.
        remembered.newLoad(asB)
        assertNull(remembered.serve(address))
        remembered.keep(address, master)
        assertNotNull(remembered.serve(address))

        // Back and forth: each still serves its own copy.
        remembered.newLoad(asA)
        assertNotNull(remembered.serve(address))
        remembered.newLoad(asB)
        assertNotNull(remembered.serve(address))

        // A's copy failing for good leaves B's alone.
        remembered.newLoad(asA)
        assertNotNull(remembered.serve(address))
        remembered.refuse(remembered.keyFor(address))
        remembered.newLoad(asB)
        assertNotNull(remembered.serve(address))
        remembered.newLoad(asA)
        assertNull(remembered.serve(address))
    }

    @Test
    fun equivalentRequestsShareACopy() {
        // Two channels asked for the same way — the same user agent, no headers of their own —
        // have one identity, so the copy one of them keeps answers the other at its address.
        val plain = StreamRequest("http://a/live.m3u8", "FluxTV/1", emptyMap())
        val alsoPlain = StreamRequest("http://other/live.m3u8", "FluxTV/1", emptyMap())
        assertEquals(RememberedPlaylists.identityOf(plain), RememberedPlaylists.identityOf(alsoPlain))

        remembered.newLoad(RememberedPlaylists.identityOf(plain))
        remembered.keep("http://a/live.m3u8", master)
        remembered.newLoad(RememberedPlaylists.identityOf(alsoPlain))
        assertNotNull(remembered.serve("http://a/live.m3u8"))
    }

    @Test
    fun identityOfDistinguishesRequests() {
        val plain = RememberedPlaylists.identityOf(StreamRequest("http://a/live.m3u8", "FluxTV/1", emptyMap()))
        val otherUserAgent = RememberedPlaylists.identityOf(StreamRequest("http://a/live.m3u8", "VLC", emptyMap()))
        val withHeader = RememberedPlaylists.identityOf(StreamRequest("http://a/live.m3u8", "FluxTV/1", mapOf("Referer" to "http://r/")))
        val otherValue = RememberedPlaylists.identityOf(StreamRequest("http://a/live.m3u8", "FluxTV/1", mapOf("Referer" to "http://s/")))
        assertNotEquals("", plain)
        assertNotEquals(plain, otherUserAgent)
        assertNotEquals(plain, withHeader)
        assertNotEquals(withHeader, otherValue)
    }

    @Test
    fun theProvidersAnswerIsKeptAndTheNextOpenIsAnsweredFromMemory() {
        val upstream = FakeSource(mapOf("http://w/live.m3u8" to Answer("http://cdn/live.m3u8", master)))
        val source = RememberingDataSource(upstream, remembered)

        assertArrayEquals(master, readAll(source, "http://w/live.m3u8"))
        assertEquals(1, upstream.opens)

        // Opened again: nothing asked of the provider, and the address relative links resolve
        // against is the one the provider answered from.
        assertArrayEquals(master, readAll(source, "http://w/live.m3u8"))
        assertEquals(1, upstream.opens)
        assertTrue(remembered.servedThisLoad("http://w/live.m3u8"))
    }

    @Test
    fun theAddressAfterRedirectsIsWhatRelativeLinksResolveAgainst() {
        val upstream = FakeSource(mapOf("http://w/live.m3u8" to Answer("http://cdn/x/live.m3u8", master)))
        val source = RememberingDataSource(upstream, remembered)
        readAll(source, "http://w/live.m3u8")

        source.open(DataSpec(Uri.parse("http://w/live.m3u8")))
        assertEquals("http://cdn/x/live.m3u8", source.uri.toString())
        source.close()
    }

    @Test
    fun videoAndMediaPlaylistsGoStraightThrough() {
        val video = ByteArray(200_000) { if (it % 188 == 0) 0x47 else 1 }
        val upstream = FakeSource(
            mapOf(
                "http://a/seg.ts" to Answer("http://a/seg.ts", video),
                "http://a/media.m3u8" to Answer("http://a/media.m3u8", media)
            )
        )
        val source = RememberingDataSource(upstream, remembered)
        assertArrayEquals(video, readAll(source, "http://a/seg.ts"))
        assertArrayEquals(media, readAll(source, "http://a/media.m3u8"))
        readAll(source, "http://a/seg.ts")
        readAll(source, "http://a/media.m3u8")
        assertEquals(4, upstream.opens)
    }

    @Test
    fun aPlaylistCutShortIsNotKept() {
        val upstream = FakeSource(mapOf("http://w/live.m3u8" to Answer("http://w/live.m3u8", master)))
        val source = RememberingDataSource(upstream, remembered)
        source.open(DataSpec(Uri.parse("http://w/live.m3u8")))
        source.read(ByteArray(20), 0, 20)
        source.close()
        assertNull(remembered.serve("http://w/live.m3u8"))
    }

    @Test
    fun aRequestForPartOfAnAddressIsNeitherKeptNorAnswered() {
        val upstream = FakeSource(mapOf("http://w/live.m3u8" to Answer("http://w/live.m3u8", master)))
        val source = RememberingDataSource(upstream, remembered)
        readAll(source, "http://w/live.m3u8")
        source.open(DataSpec.Builder().setUri("http://w/live.m3u8").setPosition(10).build())
        source.close()
        assertEquals(2, upstream.opens)
    }

    private fun readAll(source: DataSource, address: String): ByteArray {
        source.open(DataSpec(Uri.parse(address)))
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1000)
        while (true) {
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buffer, 0, n)
        }
        source.close()
        return out.toByteArray()
    }

    private class Answer(val finalAddress: String, val bytes: ByteArray)

    /** A provider answering [answers], each from its final address, in pieces of at most 1000 bytes. */
    private class FakeSource(private val answers: Map<String, Answer>) : DataSource {
        var opens = 0
        private var open: Answer? = null
        private var at = 0

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long {
            opens++
            open = answers.getValue(dataSpec.uri.toString())
            at = dataSpec.position.toInt()
            return C.LENGTH_UNSET.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val bytes = open!!.bytes
            if (at >= bytes.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, bytes.size - at)
            System.arraycopy(bytes, at, buffer, offset, n)
            at += n
            return n
        }

        override fun getUri(): Uri? = open?.let { Uri.parse(it.finalAddress) }

        override fun close() {
            open = null
        }
    }
}
