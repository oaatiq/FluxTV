package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.DecoderReuseEvaluation
import com.fluxtv.app.ffmpegvideo.FfmpegVideoRenderer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FilmDecoderTest {

    private fun picture(width: Int, height: Int): Format =
        Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(width).setHeight(height).build()

    private val mstar = "OMX.MS.AVC.Decoder"

    @Test
    fun anMStarDecoderGoesForTheNextEpisodeWhenItsPictureHasAnotherSize() {
        val next = NextStream()
        next.began()
        assertEquals(
            DecoderReuseEvaluation.DISCARD_REASON_VIDEO_RESOLUTION_CHANGED,
            next.discardReason(mstar, picture(1920, 1080), picture(1280, 720))
        )
        // A wider film: the same width, less height.
        assertEquals(
            DecoderReuseEvaluation.DISCARD_REASON_VIDEO_RESOLUTION_CHANGED,
            next.discardReason(mstar, picture(1920, 1080), picture(1920, 800))
        )
    }

    @Test
    fun itIsKeptForAnEpisodeOfTheSameSize() {
        val next = NextStream()
        next.began()
        assertNull(next.discardReason(mstar, picture(1920, 1080), picture(1920, 1080)))
    }

    @Test
    fun aChangeOfQualityInsideOneFilmIsLeftToMedia3() {
        val next = NextStream()
        // The film starts: its first format builds the decoder.
        next.began()
        next.formatRead()
        assertNull(next.discardReason(mstar, picture(1920, 1080), picture(1280, 720)))
    }

    @Test
    fun otherDecodersAreKeptAsMedia3KeepsThem() {
        val next = NextStream()
        next.began()
        for (name in listOf("OMX.amlogic.avc.decoder.awesome2", "c2.mtk.avc.decoder", "c2.qti.avc.decoder", "c2.android.avc.decoder")) {
            assertNull(name, next.discardReason(name, picture(1920, 1080), picture(1280, 720)))
        }
    }

    @Test
    fun theFilmPlayersOnlyVideoRendererIsItsOwn() {
        val player = VodPlayerFactory.create(
            RuntimeEnvironment.getApplication(), { OkHttpClient() }, "test", maxVideoHeight = 0, pauseOnNoisyAudio = false
        )
        try {
            val video = (0 until player.rendererCount)
                .filter { player.getRendererType(it) == C.TRACK_TYPE_VIDEO }
                .map { player.getRenderer(it) }
            // Its own MediaCodec renderer first, then the bundled FFmpeg one for MPEG-2 video where
            // the device has no decoder of its own: the track selector picks the first wherever it can.
            assertEquals(2, video.size)
            assertTrue(video[0] is FilmVideoRenderer)
            assertTrue(video[1] is FfmpegVideoRenderer)
            // FFmpeg's sound decoder is still there, after the device's own.
            assertTrue((0 until player.rendererCount).any { player.getRenderer(it).javaClass.simpleName == "FfmpegAudioRenderer" })
        } finally {
            player.release()
        }
    }
}
