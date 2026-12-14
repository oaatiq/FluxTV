package com.fluxtv.app.playback

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.Util
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.hls.DefaultHlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistTracker
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MediaSourceEventListener
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.source.chunk.MediaChunkIterator
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** Robolectric for android.net.Uri and Point, and for Media3's own track selector to check against. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartingVariantTest {

    private fun variant(
        bandwidth: Int,
        width: Int,
        height: Int,
        codecs: String = "avc1.4D401F,mp4a.40.2",
        frameRate: String? = "25.000"
    ) = "#EXT-X-STREAM-INF:BANDWIDTH=$bandwidth,RESOLUTION=${width}x$height,CODECS=\"$codecs\"" +
        (frameRate?.let { ",FRAME-RATE=$it" } ?: "") + "\nv${height}_$bandwidth.m3u8\n"

    private fun text(vararg variants: String, head: String = "") = "#EXTM3U\n$head" + variants.joinToString("")

    private fun parse(text: String): HlsMultivariantPlaylist =
        HlsPlaylistParser().parse(Uri.parse("https://cdn.example/live/master.m3u8"), text.byteInputStream()) as HlsMultivariantPlaylist

    /** The usual ladder, lowest first: 360p, 540p, 720p, 1080p. */
    private val ladder = arrayOf(
        variant(800_000, 640, 360),
        variant(1_600_000, 960, 540),
        variant(2_800_000, 1280, 720),
        variant(5_000_000, 1920, 1080)
    )

    private fun params(width: Int = 1920, height: Int = 1080, maxHeight: Int = Int.MAX_VALUE) =
        DefaultTrackSelector.Parameters.Builder(RuntimeEnvironment.getApplication())
            .setViewportSize(width, height, /* viewportOrientationMayChange = */ true)
            .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            .build()

    private fun support(
        handledUpToHeight: Int = Int.MAX_VALUE,
        adaptive: Int = RendererCapabilities.ADAPTIVE_SEAMLESS
    ): (Format) -> Int = { format ->
        RendererCapabilities.create(
            if (format.height <= handledUpToHeight) C.FORMAT_HANDLED else C.FORMAT_EXCEEDS_CAPABILITIES,
            adaptive,
            RendererCapabilities.TUNNELING_NOT_SUPPORTED,
            RendererCapabilities.HARDWARE_ACCELERATION_SUPPORTED,
            RendererCapabilities.DECODER_SUPPORT_PRIMARY
        )
    }

    private fun heightFirst(playlist: HlsMultivariantPlaylist) = playlist.variants[0].format.height

    @Test
    fun theQualityChosenForTheSpeedAndScreenIsListedFirst() {
        // 30 Mbit/s, as the phone measured on 2026-12-14, and a 1080p screen.
        assertEquals(3, StartingVariant.startingIndex(parse(text(*ladder)), params(), 30_000_000L, support()))
        // A 720p TV takes 720p.
        assertEquals(2, StartingVariant.startingIndex(parse(text(*ladder)), params(1280, 720), 30_000_000L, support()))
        // A phone held upright still gets the picture its screen fits sideways.
        assertEquals(3, StartingVariant.startingIndex(parse(text(*ladder)), params(1080, 2400), 30_000_000L, support()))
        // The size limit of Preferences.
        assertEquals(1, StartingVariant.startingIndex(parse(text(*ladder)), params(maxHeight = 576), 30_000_000L, support()))
        // A decoder that cannot play 1080p.
        assertEquals(2, StartingVariant.startingIndex(parse(text(*ladder)), params(), 30_000_000L, support(handledUpToHeight = 720)))
        // 3 Mbit/s: 0.7 of it is 2.1 Mbit/s, so 540p.
        assertEquals(1, StartingVariant.startingIndex(parse(text(*ladder)), params(), 3_000_000L, support()))
        // Less than the lowest needs: the lowest.
        assertEquals(0, StartingVariant.startingIndex(parse(text(*ladder)), params(), 500_000L, support()))
    }

    @Test
    fun theParserListsItFirstAndKeepsEveryQuality() {
        val chooser = StartingVariant(selector = { params() }, speed = { 30_000_000L })
        val parser = chooser.parserFactory().createPlaylistParser()
        val master = text(*ladder)

        // No decoder known yet (the player is being built): as it came.
        val asItCame = parser.parse(Uri.parse("https://cdn.example/live/master.m3u8"), master.byteInputStream()) as HlsMultivariantPlaylist
        assertEquals(360, heightFirst(asItCame))

        chooser.videoDecoder = FakeCapabilities(C.TRACK_TYPE_VIDEO, support())
        val chosen = parser.parse(Uri.parse("https://cdn.example/live/master.m3u8"), master.byteInputStream()) as HlsMultivariantPlaylist
        assertEquals(listOf(1080, 360, 540, 720), chosen.variants.map { it.format.height })
        assertEquals(asItCame.variants.map { it.url }.toSet(), chosen.variants.map { it.url }.toSet())
        assertEquals(asItCame.mediaPlaylistUrls.toSet(), chosen.mediaPlaylistUrls.toSet())
        assertEquals(asItCame.baseUri, chosen.baseUri)
    }

    @Test
    fun aPlaylistThatAlreadyStartsRightIsLeftAsItIs() {
        val chooser = StartingVariant(selector = { params() }, speed = { 30_000_000L })
        chooser.videoDecoder = FakeCapabilities(C.TRACK_TYPE_VIDEO, support())
        val playlist = parse(text(*ladder.reversedArray()))
        assertSame(playlist, chooser.firstChosen(playlist))
    }

    @Test
    fun whatIsNotCertainIsLeftToMedia3() {
        fun index(text: String, params: DefaultTrackSelector.Parameters = params(), support: (Format) -> Int = support()) =
            StartingVariant.startingIndex(parse(text), params, 30_000_000L, support)

        // Two codecs, which the device may decode differently.
        assertNull(index(text(variant(800_000, 640, 360), variant(4_000_000, 1920, 1080, codecs = "hvc1.1.6.L120.90,mp4a.40.2"))))
        // A quality without a size, or without codecs.
        assertNull(index(text(variant(800_000, 640, 360), "#EXT-X-STREAM-INF:BANDWIDTH=5000000,CODECS=\"avc1.4D401F,mp4a.40.2\"\nhd.m3u8\n")))
        assertNull(index(text(variant(800_000, 640, 360), "#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\nhd.m3u8\n")))
        // A frame rate for some qualities only.
        assertNull(index(text(variant(800_000, 640, 360, frameRate = null), variant(5_000_000, 1920, 1080))))
        // An I-frame playlist among the qualities.
        assertNull(index(text(*ladder) + "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=200000,RESOLUTION=640x360,CODECS=\"avc1.4D401F\",URI=\"iframe.m3u8\"\n"))
        // Sound that can change quality: the same language in two groups shares the speed with the picture.
        val twoSoundGroups =
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"lo\",NAME=\"Arabic\",URI=\"a_lo.m3u8\"\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"hi\",NAME=\"Arabic\",URI=\"a_hi.m3u8\"\n"
        assertNull(index(text(variant(800_000, 640, 360, codecs = "avc1.4D401F,mp4a.40.2"), variant(5_000_000, 1920, 1080), head = twoSoundGroups)))
        // Sound only, chosen in Preferences or after a picture failed.
        assertNull(index(text(*ladder), params().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()))
        // A decoder that plays them but cannot change between them: the best one, not the speed, decides.
        assertNull(index(text(*ladder), support = support(adaptive = RendererCapabilities.ADAPTIVE_NOT_SUPPORTED)))
        // A bitrate right at what the speed allows: a slightly different estimate by the time Media3 chooses could tip it.
        assertNull(StartingVariant.startingIndex(parse(text(*ladder)), params(), 4_000_000L, support()))
        // One quality: nothing to choose.
        assertNull(index(text(variant(5_000_000, 1920, 1080))))
    }

    /**
     * Whatever is moved first is what Media3 1.5's own track selector and adaptive selection start
     * with, over many ladders, speeds, screens, size limits and decoders; and with it moved first,
     * Media3 still starts with it.
     */
    @Test
    fun whatIsMovedFirstIsWhatMedia3StartsWith() {
        val ladders = listOf(
            text(*ladder),
            text(*ladder.reversedArray()),
            text(ladder[2], ladder[0], ladder[3], ladder[1]),
            text(ladder[0], ladder[3]),
            text(variant(1_500_000, 1280, 720), variant(3_000_000, 1280, 720), variant(6_000_000, 1920, 1080)),
            text(variant(5_000_000, 1920, 1080), variant(16_000_000, 3840, 2160)),
            text(variant(800_000, 640, 360, frameRate = null), variant(2_800_000, 1280, 720, frameRate = null)),
            // The sound apart from the picture, as Télé Maroc's.
            text(
                variant(800_000, 640, 360),
                variant(2_800_000, 1280, 720),
                head = "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",NAME=\"Arabic\",DEFAULT=YES,URI=\"a.m3u8\"\n"
            ).replace("\nv", ",AUDIO=\"aac\"\nv")
        )
        val speeds = listOf(300_000L, 1_000_000L, 2_000_000L, 2_500_000L, 6_000_000L, 9_000_000L, 30_000_000L, 100_000_000L)
        val screens = listOf(1920 to 1080, 1280 to 720, 1080 to 2400, 3840 to 2160, Int.MAX_VALUE to Int.MAX_VALUE)
        val limits = listOf(Int.MAX_VALUE, 720, 480)
        val decoders = listOf(support(), support(handledUpToHeight = 1080), support(handledUpToHeight = 720))
        var moved = 0
        var told = 0
        for (master in ladders) for (bps in speeds) for ((w, h) in screens) for (limit in limits) for (decoder in decoders) {
            val playlist = parse(master)
            val params = params(w, h, limit)
            val predicted = StartingVariant.startingIndex(playlist, params, bps, decoder) ?: continue
            told++
            val case = "${playlist.variants.map { it.format.height to it.format.bitrate }} at $bps bit/s, screen ${w}x$h, limit $limit"
            assertEquals(case, media3Choice(playlist, params, bps, decoder), predicted)
            if (predicted > 0) {
                moved++
                assertEquals("$case, moved first", 0, media3Choice(StartingVariant.withFirst(playlist, predicted), params, bps, decoder))
            }
        }
        assertTrue("told $told", told > 500)
        assertTrue("moved $moved", moved > 100)
    }

    /** Media3's own playlist tracker, with these parsers, asks for the moved quality's playlist right after the master playlist. */
    @Test
    fun media3AsksForTheChosenQualitysPlaylistFirst() {
        val chooser = StartingVariant(selector = { params() }, speed = { 30_000_000L })
        chooser.videoDecoder = FakeCapabilities(C.TRACK_TYPE_VIDEO, support())
        assertEquals(listOf("/master.m3u8", "/v1080_5000000.m3u8"), askedFirst(chooser.parserFactory()))
        // Media3's own parsers: the first quality listed, which it then does not play.
        assertEquals(listOf("/master.m3u8", "/v360_800000.m3u8"), askedFirst(DefaultHlsPlaylistParserFactory()))
    }

    /** The first two requests Media3's playlist tracker makes, reading playlists with [parsers]. */
    private fun askedFirst(parsers: HlsPlaylistParserFactory): List<String> {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/master.m3u8" -> MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(text(*ladder))
                else -> MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(
                    "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:1\n#EXTINF:6.0,\n1.ts\n#EXTINF:6.0,\n2.ts\n"
                )
            }
        }
        server.start()
        val tracker = DefaultHlsPlaylistTracker(
            DefaultHlsDataSourceFactory(OkHttpDataSource.Factory(OkHttpClient())),
            DefaultLoadErrorHandlingPolicy(),
            parsers
        )
        try {
            tracker.start(Uri.parse(server.url("/master.m3u8").toString()), MediaSourceEventListener.EventDispatcher()) { }
            val asked = ArrayList<String>()
            val until = System.currentTimeMillis() + 10_000
            while (asked.size < 2 && System.currentTimeMillis() < until) {
                // The tracker hears its loads on this thread's looper.
                shadowOf(Looper.getMainLooper()).idle()
                server.takeRequest(20, TimeUnit.MILLISECONDS)?.let { asked += it.path!! }
            }
            return asked
        } finally {
            tracker.stop()
            server.shutdown()
        }
    }

    /** HLS channels are opened by the HLS factory given the parsers; everything else as before. */
    @Test
    fun hlsChannelsGoThroughTheirOwnFactory() {
        val data = OkHttpDataSource.Factory(OkHttpClient())
        val factory = ChannelMediaSourceFactory(DefaultMediaSourceFactory(data), HlsMediaSource.Factory(data))
        fun source(address: String, mimeType: String? = null) =
            factory.createMediaSource(MediaItem.Builder().setUri(address).setMimeType(mimeType).build())

        assertTrue(source("https://ma-tv.example/f/medi1-afrique.m3u8") is HlsMediaSource)
        // An address without .m3u8, opened as HLS (the controller says so by the type).
        assertTrue(source("http://panel.example/live/u/p/11070", MimeTypes.APPLICATION_M3U8) is HlsMediaSource)
        assertTrue(source("http://panel.example/live/u/p/11070.ts") is ProgressiveMediaSource)
        assertTrue(source("http://panel.example/live/u/p/11070") is ProgressiveMediaSource)
    }

    /** The quality Media3's own DefaultTrackSelector and AdaptiveTrackSelection start [playlist] with. */
    private fun media3Choice(
        playlist: HlsMultivariantPlaylist,
        params: DefaultTrackSelector.Parameters,
        bitsPerSecond: Long,
        support: (Format) -> Int
    ): Int {
        val selector = DefaultTrackSelector(RuntimeEnvironment.getApplication())
        selector.init({}, FixedMeter(bitsPerSecond))
        selector.setParameters(params)
        // The main group as HlsMediaPeriod makes it, and the sound beside it.
        val video = TrackGroup("main", *playlist.variants.map { asMedia3Derives(it.format) }.toTypedArray())
        val sound = TrackGroup("main:audio", Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setCodecs("mp4a.40.2").build())
        val result = selector.selectTracks(
            arrayOf(FakeCapabilities(C.TRACK_TYPE_VIDEO, support), FakeCapabilities(C.TRACK_TYPE_AUDIO) { RendererCapabilities.create(C.FORMAT_HANDLED) }),
            TrackGroupArray(video, sound),
            MediaSource.MediaPeriodId(Any()),
            Timeline.EMPTY
        )
        val selection = result.selections[0]!!
        selection.enable()
        selection.updateSelectedTrack(0, 0, C.TIME_UNSET, emptyList(), Array(selection.length()) { MediaChunkIterator.EMPTY })
        return selection.getIndexInTrackGroup(selection.selectedIndex)
    }

    /** HlsMediaPeriod.deriveVideoFormat. */
    private fun asMedia3Derives(variant: Format): Format {
        val codecs = Util.getCodecsOfType(variant.codecs, C.TRACK_TYPE_VIDEO)
        return Format.Builder()
            .setId(variant.id)
            .setLabel(variant.label)
            .setContainerMimeType(variant.containerMimeType)
            .setSampleMimeType(MimeTypes.getMediaMimeType(codecs))
            .setCodecs(codecs)
            .setMetadata(variant.metadata)
            .setAverageBitrate(variant.averageBitrate)
            .setPeakBitrate(variant.peakBitrate)
            .setWidth(variant.width)
            .setHeight(variant.height)
            .setFrameRate(variant.frameRate)
            .setSelectionFlags(variant.selectionFlags)
            .setRoleFlags(variant.roleFlags)
            .build()
    }

    private class FakeCapabilities(private val type: Int, private val support: (Format) -> Int) : RendererCapabilities {
        override fun getName() = "fake"
        override fun getTrackType() = type
        override fun supportsFormat(format: Format): Int =
            if (MimeTypes.getTrackType(format.sampleMimeType) == type) support(format) else RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
        override fun supportsMixedMimeTypeAdaptation(): Int = RendererCapabilities.ADAPTIVE_NOT_SUPPORTED
    }

    private class FixedMeter(private val bitsPerSecond: Long) : BandwidthMeter {
        override fun getBitrateEstimate() = bitsPerSecond
        override fun getTransferListener(): TransferListener? = null
        override fun addEventListener(eventHandler: android.os.Handler, eventListener: BandwidthMeter.EventListener) = Unit
        override fun removeEventListener(eventListener: BandwidthMeter.EventListener) = Unit
    }
}
