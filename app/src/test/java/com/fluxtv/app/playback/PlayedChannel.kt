package com.fluxtv.app.playback

import android.graphics.SurfaceTexture
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.fluxtv.app.data.cache.DiagnosticsStore
import com.fluxtv.app.data.model.Channel
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertTrue
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import java.time.Duration
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * A channel of a provider on this machine, played by the app's own player: the real
 * [FluxPlayerController] and Media3, over real connections, with a decoder that stands in for the
 * TV's (the picture alone: there is none for the sound). The clock is the test's: it stands still
 * while the provider is asked something, so that a busy build machine does not run out the app's own
 * timeouts, and [run] turns it.
 */
internal class PlayedChannel(private val path: String) : AutoCloseable {

    /** What the provider sends when the channel's address is asked. */
    enum class Answer {
        /** A live HLS playlist, whatever the address looks like; its pieces then play. */
        HLS,

        /** Five seconds of picture as one plain stream (MPEG-TS). */
        PLAIN,

        /** A web page in place of the channel, with the status of a good answer. */
        PAGE,

        /** The provider cannot send it now: HTTP 503. */
        BUSY
    }

    /** What the provider sends now, once it has sent what is in [next], each once. */
    @Volatile
    var usual = Answer.HLS
    val next = ConcurrentLinkedQueue<Answer>()

    /** Each time the channel's address was asked: when, on [nowMs]'s clock, and what was sent. */
    val asked: MutableList<Pair<Long, Answer>> = Collections.synchronizedList(ArrayList())

    private val context = RuntimeEnvironment.getApplication()
    private val picture = javaClass.getResourceAsStream("/ts/in_step.ts")!!.use { it.readBytes() }
    private val startedAtMs = SystemClock.elapsedRealtime()
    private val client = OkHttpClient()
    private val server = MockWebServer()
    private val store = DiagnosticsStore(context)
    private val main = shadowOf(Looper.getMainLooper())
    private var shownOn: Player? = null
    private val surfaces = ArrayList<Surface>()

    val controller: FluxPlayerController

    init {
        addDecoder()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path!!.startsWith(PIECE)) return MockResponse().setBody(Buffer().write(picture))
                val answer = next.poll() ?: usual
                asked += nowMs to answer
                return when (answer) {
                    Answer.HLS -> MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(playlist())
                    // In chunks, as a live stream is sent: its length is not known.
                    Answer.PLAIN -> MockResponse().setHeader("Content-Type", "video/mp2t").setChunkedBody(Buffer().write(picture), 8_192)
                    Answer.PAGE -> MockResponse().setHeader("Content-Type", "text/html").setBody("<html><body>Back soon</body></html>")
                    Answer.BUSY -> MockResponse().setResponseCode(503)
                }
            }
        }
        server.start()
        controller = FluxPlayerController(context, store, NetworkMonitor(context)) { client }
    }

    /** The test's clock, from 0. */
    val nowMs: Long get() = SystemClock.elapsedRealtime() - startedAtMs

    val phase: PlaybackPhase get() = controller.status.value.phase

    /** The history as Diagnostics has it, oldest first, the address left out. */
    val history: List<String> get() = store.events.value.map { it.message.replace(url, "<address>") }

    private val url: String get() = server.url(path).toString()

    /** A live list of five-second pieces, the last six of them: each is the same picture, so a break is said before each. */
    private fun playlist(): String {
        val last = 1_000 + nowMs / PIECE_MS
        val first = last - 5
        return "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:5\n#EXT-X-MEDIA-SEQUENCE:$first\n#EXT-X-DISCONTINUITY-SEQUENCE:$first\n" +
            (first..last).joinToString("") { "#EXT-X-DISCONTINUITY\n#EXTINF:5.0,\n$PIECE$it.ts\n" }
    }

    fun tune() = controller.playChannel(Channel(stableId = "u:1", number = 1, name = "Chan", url = url, group = "All"))

    /** Lets [ms] go by on the test's clock, or until [until]; how long it took. */
    fun run(ms: Long, until: () -> Boolean = { false }): Long {
        val from = nowMs
        while (!until() && nowMs - from < ms) {
            // Short steps while it loads or plays, which leave the player and its decoder the time to
            // keep up; longer ones between two tries, when only the app's own pauses go by.
            val state = controller.player?.playbackState
            val busy = state == Player.STATE_BUFFERING || state == Player.STATE_READY
            main.idleFor(Duration.ofMillis(if (busy) 50 else 250))
            settle()
        }
        return nowMs - from
    }

    /** The channel plays within [withinMs]; how long it took. */
    fun assertPlays(withinMs: Long, message: String): Long {
        val took = run(withinMs) { phase == PlaybackPhase.PLAYING }
        assertTrue("$message: $phase after $took ms\n${told()}", phase == PlaybackPhase.PLAYING)
        return took
    }

    /** For a failed check: what the provider was asked, and the history. */
    fun told(): String = "asked: ${asked.joinToString { (at, answer) -> "${at / 1000.0} s $answer" }}\n" + history.joinToString("\n")

    /** Waits for what the last step set off: the player's own thread, and the requests on their way. */
    private fun settle() {
        val giveUpAt = System.nanoTime() + 2_000_000_000L
        do {
            showOnScreen()
            Thread.sleep(1)
            controller.player?.let { shadowOf((it as ExoPlayer).playbackLooper).idle() }
            main.idle()
        } while (client.dispatcher.runningCallsCount() > 0 && System.nanoTime() < giveUpAt)
    }

    /** The video view: each new player gets a surface of its own. */
    private fun showOnScreen() {
        val player = controller.activePlayer.value ?: return
        if (player === shownOn) return
        shownOn = player
        surfaces += Surface(SurfaceTexture(0))
        player.setVideoSurface(surfaces.last())
    }

    private fun addDecoder() {
        val level = MediaCodecInfo.CodecProfileLevel().apply {
            profile = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
            level = MediaCodecInfo.CodecProfileLevel.AVCLevel52
        }
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(MediaFormat().apply { setString(MediaFormat.KEY_MIME, MimeTypes.VIDEO_H264) })
            .setProfileLevels(arrayOf(level))
            .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(DECODER).setCapabilities(capabilities).build())
        ShadowMediaCodec.addDecoder(DECODER, ShadowMediaCodec.CodecConfig(200_000, 200_000) { input, output -> output.put(input) })
        MediaCodecUtil.clearDecoderInfoCache()
    }

    override fun close() {
        controller.release()
        surfaces.forEach { it.release() }
        ShadowMediaCodec.clearCodecs()
        MediaCodecUtil.clearDecoderInfoCache()
        server.shutdown()
        client.dispatcher.executorService.shutdown()
    }

    private companion object {
        const val DECODER = "test.avc.decoder"
        const val PIECE = "/piece"
        const val PIECE_MS = 5_000L
    }
}
