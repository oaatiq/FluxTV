package com.fluxtv.app.ffmpegvideo

import androidx.media3.common.C
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.VideoDecoderOutputBuffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.nio.ByteBuffer

/**
 * Which pictures the MPEG-2 decoder shows, and at what time. Its library runs on arm64 boxes alone:
 * here [NativeSide] gives the pictures back, in the order FFmpeg does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    shadows = [FfmpegVideoDecoderTest.Library::class, FfmpegVideoDecoderTest.NativeSide::class],
    instrumentedPackages = ["com.fluxtv.app.ffmpegvideo"]
)
class FfmpegVideoDecoderTest {

    private val decoder = FfmpegVideoDecoder(4, 4, 16, null, 1)

    @After
    fun release() = decoder.release()

    @Test
    fun everyPictureHasItsOwnTime() {
        assertEquals((0..7).toList(), shown("I2 B0 B1 P5 B3 B4 P8 B6 B7"))
    }

    @Test
    fun onesFromBeforeTheStartAreNotShownNorLeftInTheWayOfTheNext() {
        decoder.setOutputStartTimeUs(timeOf(7))
        assertEquals((7..13).toList(), shown("I2 B0 B1 P5 B3 B4 P8 B6 B7 P11 B9 B10 I14 B12 B13"))
    }

    @Test
    fun aJumpBackShowsNothingOfThePlaceItLeft() {
        assertEquals((90..94).toList(), shown("I92 B90 B91 P95 B93 B94"))
        decoder.flush()
        decoder.setOutputStartTimeUs(timeOf(0))
        assertEquals((0..7).toList(), shown("I2 B0 B1 P5 B3 B4 P8 B6 B7"))
    }

    private fun timeOf(picture: Int): Long = picture * 40_000L

    /** Sends [pictures], each named by its type and its place on screen; tells which ones came out. */
    private fun shown(pictures: String): List<Int> {
        val shown = ArrayList<Int>()
        val giveUpAt = System.nanoTime() + 10_000_000_000
        var ended = false

        fun takeOne() {
            check(System.nanoTime() < giveUpAt) { "Only $shown after 10 s" }
            val output = decoder.dequeueOutputBuffer() ?: return Thread.sleep(1)
            if (output.isEndOfStream) {
                ended = true
            } else {
                shown += output.decoderPrivate
                assertEquals("time of picture ${shown.last()}", timeOf(shown.last()), output.timeUs)
            }
            output.release()
        }

        fun send(fill: DecoderInputBuffer.() -> Unit) {
            var input = decoder.dequeueInputBuffer()
            while (input == null) {
                takeOne()
                input = decoder.dequeueInputBuffer()
            }
            input.fill()
            decoder.queueInputBuffer(input)
        }

        for (picture in pictures.split(' ')) send {
            val place = picture.drop(1).toInt()
            timeUs = timeOf(place)
            ensureSpaceForWrite(2)
            data!!.put(picture[0].code.toByte()).put(place.toByte())
            flip()
        }
        send { addFlag(C.BUFFER_FLAG_END_OF_STREAM) }
        while (!ended) takeOne()
        return shown
    }

    @Implements(FfmpegVideoLibrary::class, isInAndroidSdk = false)
    class Library {
        companion object {
            @JvmStatic
            @Implementation
            fun isAvailable(): Boolean = true
        }
    }

    /** A B picture comes out at once, an I or P picture when the next of them goes in. */
    @Implements(FfmpegVideoDecoder::class, isInAndroidSdk = false)
    class NativeSide {
        private class Picture(val place: Int, val timeUs: Long)

        private val out = ArrayDeque<Picture>()
        private var kept: Picture? = null

        @Implementation
        fun videoInit(threads: Int): Long = 1

        @Implementation
        fun videoDecode(context: Long, encoded: ByteBuffer, length: Int, timeUs: Long): Long {
            val picture = Picture(encoded.get(1).toInt(), timeUs)
            if (encoded.get(0) == 'B'.code.toByte()) {
                out += picture
            } else {
                kept?.let { out += it }
                kept = picture
            }
            return 0
        }

        @Implementation
        fun videoGetFrameTimeUs(context: Long): Long = out.firstOrNull()?.timeUs ?: C.TIME_UNSET

        @Implementation
        fun videoDropFrame(context: Long) {
            out.removeFirst()
        }

        @Implementation
        fun videoGetFrame(context: Long, outputBuffer: VideoDecoderOutputBuffer): Int {
            outputBuffer.decoderPrivate = out.removeFirst().place
            return 0
        }

        @Implementation
        fun videoFlush(context: Long) {
            out.clear()
            kept = null
        }
    }
}
