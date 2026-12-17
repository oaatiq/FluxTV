package com.fluxtv.app.playback

import com.fluxtv.app.playback.StartTimeline.Kind
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartStepsTest {

    private val timeline = StartTimeline()
    private val master = Any()
    private val media = Any()
    private val segment = Any()

    /** An HLS start: a redirected master playlist on a new connection, its quality's playlist, video. */
    private fun hlsStart() {
        timeline.tune(1_000)
        timeline.begin(1, 1_010)
        timeline.requestStarted(1, master, "worker.example", 1_015)
        timeline.connecting(master, 1_015)
        timeline.connected(master, 1_100)
        timeline.answered(master, 1_200, 302, "worker.example", null, "/live.m3u8")
        timeline.connecting(master, 1_210)
        timeline.connected(master, 1_290)
        timeline.answered(master, 1_400, 200, "cdn.example", "application/vnd.apple.mpegurl", "/x/live.m3u8")
        timeline.requestStarted(1, media, "cdn.example", 1_410)
        timeline.answered(media, 1_600, 200, "cdn.example", "application/vnd.apple.mpegURL", "/x/720.m3u8")
        timeline.requestStarted(1, segment, "cdn.example", 1_610)
        timeline.answered(segment, 1_760, 200, "cdn.example", "video/MP2T", "/x/720/1.ts")
    }

    @Test
    fun eachStepIsTimedFromWhenThePlayerWasHandedTheChannel() {
        hlsStart()
        assertNull("nothing to tell before it plays", timeline.steps(playlistKept = false))
        timeline.picture(1_850)
        timeline.playing(1_900)
        val steps = timeline.steps(playlistKept = false)!!
        assertEquals(750L, steps.videoAnsweredMs)
        assertEquals(840L, steps.pictureMs)
        assertEquals(890L, steps.playingMs)
        assertEquals(0L, steps.earlierTriesMs)

        val (first, second, third) = steps.requests
        assertEquals(Kind.PLAYLIST, first.kind)
        assertEquals("worker.example", first.host)
        assertEquals("cdn.example", first.finalHost)
        assertEquals(1, first.redirects)
        assertEquals(385L, first.durationMs)
        assertEquals("two new connections, one per host", 165L, first.connectMs)
        assertEquals(Kind.PLAYLIST, second.kind)
        assertEquals(0L, second.connectMs)
        assertEquals(Kind.VIDEO, third.kind)
        assertEquals(150L, third.durationMs)
    }

    @Test
    fun thePageAndTheHistorySayItInWords() {
        hlsStart()
        timeline.picture(1_850)
        timeline.playing(1_900)
        val steps = timeline.steps(playlistKept = false)!!
        assertEquals(
            listOf(
                "Start" to "#1 app start",
                "1. Playlist" to "worker.example → cdn.example · at 5 ms, 385 ms (new connection 165 ms)",
                "2. Playlist" to "cdn.example · at 400 ms, 190 ms",
                "3. Video" to "cdn.example · at 600 ms, 150 ms",
                "Video answered" to "750 ms",
                "First picture" to "840 ms (+90 ms)",
                "Playing" to "890 ms (+50 ms)"
            ),
            steps.rows()
        )
        assertEquals(
            "Start steps: #1 app start · video answered 750 ms (playlist at 5 ms, redirected, 385 ms (new connection 165 ms); " +
                "playlist at 400 ms, 190 ms; video at 600 ms, 150 ms) · picture 840 ms · playing 890 ms",
            steps.historyLine()
        )
    }

    @Test
    fun aKeptPlaylistIsSaidAndAPlainStreamIsOneRequest() {
        timeline.tune(0)
        timeline.begin(4, 0)
        timeline.requestStarted(4, segment, "panel.example", 5)
        timeline.answered(segment, 420, 200, "panel.example", null, "/live/u/p/11070.ts")
        timeline.playing(900)
        timeline.picture(950)
        val steps = timeline.steps(playlistKept = true)!!
        assertEquals("1. Playlist" to "kept from last time", steps.rows()[1])
        // The picture after playing: the steps are said in the order they came.
        assertEquals(listOf("Video answered", "Playing", "First picture"), steps.rows().drop(3).map { it.first })
        assertEquals("950 ms (+50 ms)", steps.rows().last().second)
    }

    @Test
    fun onlyTheCurrentLoadsRequestsCountAndTriesBeforeItAreSaid() {
        timeline.tune(0)
        timeline.begin(1, 10)
        timeline.requestStarted(1, master, "a.example", 20)
        timeline.answered(master, 3_000, 403, "a.example", "text/plain", "/v.m3u8")
        timeline.begin(2, 3_100)
        // A late event of the first load's request is not this one's.
        timeline.failed(master, 3_150)
        timeline.requestStarted(1, Any(), "a.example", 3_160)
        timeline.requestStarted(2, segment, "a.example", 3_200)
        timeline.answered(segment, 3_300, 200, "a.example", "video/mp2t", "/s.ts")
        timeline.playing(3_500)
        val steps = timeline.steps(playlistKept = false)!!
        assertEquals(1, steps.requests.size)
        assertEquals(3_100L, steps.earlierTriesMs)
        assertEquals("Start" to "#1 load 2 app start, retry", steps.rows().first())
        assertEquals("Tries before this one" to "3100 ms", steps.rows()[1])
    }

    @Test
    fun aRestartAfterTheChannelPlayedIsNotAnotherTry() {
        timeline.tune(0)
        timeline.begin(1, 0)
        timeline.playing(500)
        timeline.markTold()
        timeline.begin(2, 60_000)
        timeline.playing(61_000)
        assertEquals(0L, timeline.steps(playlistKept = false)!!.earlierTriesMs)
    }

    @Test
    fun theChannelBeforePlayingDoesNotHideThisOnesTries() {
        timeline.tune(0)
        timeline.begin(1, 0)
        timeline.playing(500)
        timeline.markTold()
        timeline.tune(10_000)
        timeline.begin(2, 10_000)
        timeline.begin(3, 12_000)
        timeline.playing(12_800)
        assertEquals(2_000L, timeline.steps(playlistKept = false)!!.earlierTriesMs)
    }

    @Test
    fun aRadioIsTimedByItsSound() {
        timeline.tune(0)
        timeline.begin(1, 0)
        timeline.requestStarted(1, segment, "radio.example", 10)
        timeline.answered(segment, 300, 200, "radio.example", "audio/mpeg", "/stream")
        timeline.playing(700)
        val steps = timeline.steps(playlistKept = false)!!
        assertEquals("1. Sound" to "radio.example · at 10 ms, 290 ms", steps.rows()[1])
        assertEquals("Sound answered" to "300 ms", steps.rows()[2])
        assertEquals("Start steps: #1 app start · sound answered 300 ms (sound at 10 ms, 290 ms) · playing 700 ms", steps.historyLine())
    }

    @Test
    fun onceToldNothingMoreIsRecorded() {
        hlsStart()
        timeline.playing(1_900)
        timeline.markTold()
        repeat(100) { timeline.requestStarted(1, Any(), "cdn.example", 2_000L + it) }
        assertEquals(3, timeline.steps(playlistKept = false)!!.requests.size)
    }

    @Test
    fun whatAnAnswerIs() {
        assertEquals(Kind.PLAYLIST, StartTimeline.kindOf("application/x-mpegURL; charset=utf-8", "/a"))
        assertEquals(Kind.PLAYLIST, StartTimeline.kindOf("text/plain", "/live/index.m3u8?token=1"))
        assertEquals(Kind.PLAYLIST, StartTimeline.kindOf("application/dash+xml", "/a"))
        assertEquals(Kind.VIDEO, StartTimeline.kindOf("video/mp2t", "/a"))
        assertEquals(Kind.SOUND, StartTimeline.kindOf("audio/aac", "/radio"))
        assertEquals(Kind.PLAYLIST, StartTimeline.kindOf("audio/mpegurl", "/radio"))
        assertEquals(Kind.SOUND, StartTimeline.kindOf(null, "/hls/a/1.aac"))
        assertEquals(Kind.VIDEO, StartTimeline.kindOf(null, "/live/u/p/11070.ts"))
        assertEquals(Kind.VIDEO, StartTimeline.kindOf("application/octet-stream", "/live/u/p/11070"))
        assertEquals(Kind.OTHER, StartTimeline.kindOf("text/html", "/index.html"))
    }

    @Test
    fun eachTuneIsNumberedAndSaysHowColdItWas() {
        timeline.tune(0)
        timeline.begin(1, 0)
        timeline.playing(500)
        assertEquals(StartSteps.Cold.APP_START, timeline.steps(playlistKept = false)!!.cold)
        timeline.markTold()
        timeline.tune(10_000)
        timeline.begin(2, 10_000)
        timeline.playing(10_400)
        val warm = timeline.steps(playlistKept = false)!!
        assertEquals(2, warm.attempt)
        assertEquals(StartSteps.Cold.WARM, warm.cold)
        assertEquals("Start" to "#2 warm", warm.rows().first())
        timeline.markTold()
        timeline.tune(20_000, newPlayer = true)
        timeline.begin(3, 20_000)
        timeline.playing(20_900)
        assertEquals(StartSteps.Cold.NEW_PLAYER, timeline.steps(playlistKept = false)!!.cold)
    }

    @Test
    fun aRetrySaysWhyButNeverAnErrorsOwnText() {
        timeline.tune(0)
        timeline.begin(1, 0)
        timeline.begin(2, 2_000, "trying the stream as HLS", asHls = true)
        timeline.playing(2_600)
        val steps = timeline.steps(playlistKept = false)!!
        assertEquals(2, steps.load)
        assertTrue(steps.asHls)
        assertEquals("Start" to "#1 load 2 app start, as HLS, trying the stream as HLS", steps.rows().first())
        assertEquals("retry", StartTimeline.retryWord("HTTP 403 for http://h.example/live/user/secret/1.ts"))
        assertEquals("retry", StartTimeline.retryWord(null))
        assertEquals("network restored", StartTimeline.retryWord("network restored"))
    }

    @Test
    fun theTunesOwnLoadHasNoReason() {
        timeline.tune(0)
        timeline.begin(1, 0, "manual retry")
        timeline.playing(400)
        assertNull(timeline.steps(playlistKept = false)!!.reason)
    }

    @Test
    fun firstBytesAreTheFirstReadAfterTheVideoAnswered() {
        timeline.tune(1_000)
        timeline.begin(1, 1_000)
        timeline.prepared(1_004)
        timeline.requestStarted(1, master, "cdn.example", 1_010)
        timeline.answered(master, 1_100, 200, "cdn.example", "application/vnd.apple.mpegurl", "/live.m3u8")
        timeline.bytesIn(1_105)
        assertTrue("a playlist's bytes are not the video's", !timeline.bytesSeen)
        timeline.requestStarted(1, segment, "cdn.example", 1_110)
        timeline.answered(segment, 1_300, 200, "cdn.example", "video/mp2t", "/1.ts")
        timeline.bytesIn(1_320)
        assertTrue(timeline.bytesSeen)
        timeline.bytesIn(1_500)
        timeline.tracks(1_450)
        timeline.decoderCreated("OMX.amlogic.avc.decoder.awesome", hardware = true, initMs = 35, atMs = 1_480)
        timeline.decoderCreated("c2.android.avc.decoder", hardware = false, initMs = 9, atMs = 1_490)
        timeline.picture(1_600)
        timeline.playing(1_650)
        val steps = timeline.steps(playlistKept = false)!!
        assertEquals(4L, steps.preparedMs)
        assertEquals(320L, steps.firstBytesMs)
        assertEquals(450L, steps.tracksMs)
        assertEquals(StartSteps.Decoder("OMX.amlogic.avc.decoder.awesome", true, false, 35L, 480L), steps.decoder)
        val rows = steps.rows()
        assertEquals("OMX.amlogic.avc.decoder.awesome (hardware, opened in 35 ms) at 480 ms", rows.toMap()["Video decoder"])
        assertEquals(
            listOf("Handed over", "Video answered", "First video bytes", "Tracks found", "Decoder ready", "First picture", "Playing"),
            rows.dropWhile { it.first != "Handed over" }.map { it.first }
        )
        assertEquals(
            "Start steps: #1 app start · handed over 4 ms · video answered 300 ms (playlist at 10 ms, 90 ms; video at 110 ms, 190 ms)" +
                " · first bytes 320 ms · tracks 450 ms · decoder OMX.amlogic.avc.decoder.awesome (hardware, opened in 35 ms) at 480 ms" +
                " · picture 600 ms · playing 650 ms",
            steps.historyLine()
        )
    }

    @Test
    fun aKeptDecoderIsSaidAndANewLoadForgetsTheLastOnesSteps() {
        timeline.tune(0)
        timeline.begin(1, 0)
        timeline.decoderKept("c2.android.avc.decoder", hardware = false, atMs = 200)
        timeline.playing(300)
        assertEquals("c2.android.avc.decoder (software, kept) at 200 ms", timeline.steps(playlistKept = false)!!.rows().toMap()["Video decoder"])
        timeline.markTold()
        assertTrue("nothing more to look for once told", timeline.bytesSeen)
        timeline.begin(2, 1_000)
        assertTrue(!timeline.bytesSeen)
        timeline.playing(1_200)
        val steps = timeline.steps(playlistKept = false)!!
        assertNull(steps.decoder)
        assertNull(steps.preparedMs)
        assertNull(steps.firstBytesMs)
    }

    /** Real requests through ChannelCalls: OkHttp's own events feed the timeline. */
    @Test
    fun channelCallsTellTheTimelineHowEachRequestWent() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/real/live.m3u8"))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody("#EXTM3U\n"))
        server.enqueue(MockResponse().setHeader("Content-Type", "video/mp2t").setBody("x".repeat(188)))
        server.start()
        try {
            val client = OkHttpClient()
            val clock = { System.nanoTime() / 1_000_000 }
            val calls = PlayerFactory.ChannelCalls({ client }, clock = clock, timeline = timeline)
            val number = calls.nextLoad()
            timeline.tune(clock())
            timeline.begin(number, clock())
            calls.newCall(Request.Builder().url(server.url("/live.m3u8")).build()).execute().use { it.body!!.string() }
            calls.newCall(Request.Builder().url(server.url("/real/1.ts")).build()).execute().use { it.body!!.string() }
            timeline.playing(clock())

            val steps = timeline.steps(playlistKept = false)!!
            assertEquals(2, steps.requests.size)
            val (playlist, video) = steps.requests
            assertEquals(Kind.PLAYLIST, playlist.kind)
            assertEquals(1, playlist.redirects)
            assertTrue("the first request made the connection", playlist.connectMs >= 0)
            assertEquals(Kind.VIDEO, video.kind)
            assertEquals("the second reused it", 0L, video.connectMs)
            assertEquals(200, video.code)
        } finally {
            server.shutdown()
        }
    }
}
