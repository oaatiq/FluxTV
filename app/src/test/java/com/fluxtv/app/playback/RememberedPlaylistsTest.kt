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

    @Test
    fun onlyMasterPlaylistsAreKept() {
        assertTrue(RememberedPlaylists.isMasterPlaylist(master))
        assertFalse(RememberedPlaylists.isMasterPlaylist(media))
        assertFalse(RememberedPlaylists.isMasterPlaylist(byteArrayOf(0x47, 0x40, 0x11, 0x10)))
        // A byte order mark and a blank line before the header are still a playlist.
        assertTrue(RememberedPlaylists.isMasterPlaylist(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), '\n'.code.toByte()) + master))

        remembered.keep("http://a/media.m3u8", "http://a/media.m3u8", media)
        assertNull(remembered.serve("http://a/media.m3u8"))
        remembered.keep("http://a/live.m3u8", "http://cdn/live.m3u8?t=1", master)
        val copy = remembered.serve("http://a/live.m3u8")
        assertNotNull(copy)
        assertEquals("http://cdn/live.m3u8?t=1", copy!!.finalAddress)
    }

    @Test
    fun aCopyTooOldIsNotUsed() {
        remembered.keep("http://a/live.m3u8", "http://a/live.m3u8", master)
        now = 60_001L
        assertNull(remembered.serve("http://a/live.m3u8"))
    }

    @Test
    fun whatWasServedBelongsToTheLoadItWasServedFor() {
        remembered.keep("http://a/live.m3u8", "http://a/live.m3u8", master)
        remembered.newLoad()
        assertFalse(remembered.servedThisLoad("http://a/live.m3u8"))
        remembered.serve("http://a/live.m3u8")
        assertTrue(remembered.servedThisLoad("http://a/live.m3u8"))
        remembered.newLoad()
        assertFalse(remembered.servedThisLoad("http://a/live.m3u8"))
    }

    @Test
    fun aCopyIsOnTrialFromWhenItIsServedUntilTheChannelStarts() {
        remembered.keep("http://a/live.m3u8", "http://a/live.m3u8", master)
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
        remembered.refuse("http://a/live.m3u8")
        assertFalse(remembered.copyOnTrial())
    }

    @Test
    fun aCopyThatDidNotWorkIsNeverKeptAgain() {
        remembered.keep("http://a/live.m3u8", "http://a/live.m3u8", master)
        remembered.refuse("http://a/live.m3u8")
        assertNull(remembered.serve("http://a/live.m3u8"))
        remembered.keep("http://a/live.m3u8", "http://a/live.m3u8", master)
        assertNull(remembered.serve("http://a/live.m3u8"))
    }

    /** Served, then failed before the channel started, as FluxPlayerController.onPlayerError hears it. */
    private fun servedAndFailed(address: String, errorCode: Int) {
        remembered.keep(address, address, master)
        remembered.newLoad()
        assertNotNull(remembered.serve(address))
        remembered.failed(address, errorCode)
        assertFalse(remembered.copyOnTrial())
        assertNull(remembered.serve(address))
    }

    @Test
    fun aRefusalOrAPlaylistThatCannotBeReadIsTheCopysFault() {
        servedAndFailed("http://a/live.m3u8", PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        remembered.keep("http://a/live.m3u8", "http://a/live.m3u8", master)
        assertNull(remembered.serve("http://a/live.m3u8"))

        servedAndFailed("http://b/live.m3u8", PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)
        remembered.keep("http://b/live.m3u8", "http://b/live.m3u8", master)
        assertNull(remembered.serve("http://b/live.m3u8"))
    }

    @Test
    fun aConnectionThatFailedIsLetOffOnce() {
        val address = "http://a/live.m3u8"
        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        // The provider's next answer is kept, and used.
        remembered.keep(address, address, master)
        assertNotNull(remembered.serve(address))

        // The same again before a copy of it worked: a copy whose links lead nowhere.
        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        remembered.keep(address, address, master)
        assertNull(remembered.serve(address))
    }

    @Test
    fun aCopyThatWorkedSinceIsLetOffAgain() {
        val address = "http://a/live.m3u8"
        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
        remembered.keep(address, address, master)
        remembered.newLoad()
        assertNotNull(remembered.serve(address))
        remembered.started()

        servedAndFailed(address, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        remembered.keep(address, address, master)
        assertNotNull(remembered.serve(address))
    }

    @Test
    fun onlyTheLatestFewAreKept() {
        for (i in 0..RememberedPlaylists.MAX_PLAYLISTS) remembered.keep("http://a/$i.m3u8", "http://a/$i.m3u8", master)
        assertNull(remembered.serve("http://a/0.m3u8"))
        assertNotNull(remembered.serve("http://a/${RememberedPlaylists.MAX_PLAYLISTS}.m3u8"))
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
