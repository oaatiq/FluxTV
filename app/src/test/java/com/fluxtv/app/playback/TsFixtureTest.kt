package com.fluxtv.app.playback

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ts.TsExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import kotlin.math.abs

/**
 * Real MPEG-TS files, muxed by ffmpeg (tools/make_ts_fixtures.py), read by Media3's own TsExtractor
 * the way a channel is: what each track's samples are stamped once read. The other tests of
 * TsClockAlignment hand its readers PES packets made by hand; these go through TS packets, PAT, PMT,
 * continuity counters, PesReader, the H.264 and ADTS readers and Media3's TimestampAdjuster, which
 * is where M24 Maroc's sound was lost. Robolectric gives TsExtractor the Android classes it uses.
 *
 * The files: five seconds of a test picture and a tone, in step ([IN_STEP]), and the same with every
 * sound PES stamped 78.16 s earlier ([M24]), as M24 sent its sound on 2026-12-11; each also on a time
 * base 1000 s on, for a provider that restarts its encoder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TsFixtureTest {

    /** What [LiveExtractorsFactory] told: how far apart the sound was stamped each time, microseconds. */
    private val told = ArrayList<Long>()

    private fun aligning(): Extractor = LiveExtractorsFactory { told += it }.createExtractors().single { it is TsExtractor }

    private fun media3s(): Extractor = DefaultExtractorsFactory().createExtractors().single { it is TsExtractor }

    private fun ts(name: String): ByteArray = javaClass.getResourceAsStream("/ts/$name")!!.use { it.readBytes() }

    /** Each track's sample times, microseconds, in the order they were read. */
    private class Extracted : ExtractorOutput {
        val tracks = LinkedHashMap<Int, Track>()
        override fun track(id: Int, type: Int): TrackOutput = tracks.getOrPut(id) { Track(type) }
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) = Unit

        fun times(type: Int): List<Long> = tracks.values.single { it.type == type }.times

        /** The sound's sample times from the first picture's. */
        fun soundFromPicture(): List<Long> {
            val picture = times(C.TRACK_TYPE_VIDEO).first()
            return times(C.TRACK_TYPE_AUDIO).map { it - picture }
        }
    }

    private class Track(val type: Int) : TrackOutput {
        val times = ArrayList<Long>()
        override fun format(format: Format) = Unit
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
            input.read(ByteArray(length), 0, length)

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            times += timeUs
        }
    }

    /** Reads [bytes] to their end, as a live channel of unknown length (no duration looked for). */
    private fun extract(extractor: Extractor, bytes: ByteArray): Extracted {
        val out = Extracted()
        extractor.init(out)
        val stream = ByteArrayInputStream(bytes)
        val reader = DataReader { buffer, offset, length ->
            if (length == 0) 0 else stream.read(buffer, offset, length).let { if (it < 0) C.RESULT_END_OF_INPUT else it }
        }
        val input = DefaultExtractorInput(reader, 0, C.LENGTH_UNSET.toLong())
        val position = PositionHolder()
        while (true) {
            when (extractor.read(input, position)) {
                Extractor.RESULT_CONTINUE -> continue
                Extractor.RESULT_END_OF_INPUT -> return out
                else -> fail("a live stream is never asked to seek")
            }
        }
    }

    /** The PID of the first stream whose PES packets are sound (stream ids 0xC0 to 0xDF). */
    private fun soundPid(ts: ByteArray): Int = packets(ts).first { (i, pid) ->
        starts(ts, i) && ts[payload(ts, i) + 3].toInt() and 0xE0 == 0xC0
    }.second

    private fun picturePid(ts: ByteArray): Int = packets(ts).first { (i, _) ->
        starts(ts, i) && ts[payload(ts, i) + 3].toInt() and 0xF0 == 0xE0
    }.second

    /** Each TS packet's offset and PID. */
    private fun packets(ts: ByteArray): List<Pair<Int, Int>> =
        (ts.indices step PACKET).map { i -> i to (((ts[i + 1].toInt() and 0x1F) shl 8) or (ts[i + 2].toInt() and 0xFF)) }

    private fun starts(ts: ByteArray, i: Int) = ts[i + 1].toInt() and 0x40 != 0

    private fun payload(ts: ByteArray, i: Int): Int =
        if ((ts[i + 3].toInt() shr 4) and 2 != 0) i + 5 + (ts[i + 4].toInt() and 0xFF) else i + 4

    /**
     * [ts] without one TS packet of [pid]: the first that does not start a PES after the [afterStarts]th
     * PES of that stream, as a feed that lost it upstream delivers it. The next packet of the stream
     * then has a continuity counter one further on than TsExtractor expects.
     */
    private fun losing(ts: ByteArray, pid: Int, afterStarts: Int): ByteArray {
        var seen = 0
        val (lost, _) = packets(ts).first { (i, p) ->
            if (p == pid && starts(ts, i)) seen++
            p == pid && !starts(ts, i) && seen > afterStarts
        }
        return ts.copyOfRange(0, lost) + ts.copyOfRange(lost + PACKET, ts.size)
    }

    @Test
    fun theFileReproducesM24WithMedia3sOwnReaders() {
        val inStep = extract(media3s(), ts(IN_STEP)).soundFromPicture()
        val m24 = extract(media3s(), ts(M24)).soundFromPicture()
        // Every sound sample stamped 78.16 s before the picture it came with: Media3 starts at the
        // picture and leaves all of it out, and the channel never plays.
        assertEquals(inStep.size, m24.size)
        for (i in inStep.indices) assertEquals((inStep[i] - 78_160_000).toDouble(), m24[i].toDouble(), 2.0)
    }

    @Test
    fun m24PlaysInStepWithThePicture() {
        val inStep = extract(media3s(), ts(IN_STEP))
        val m24 = extract(aligning(), ts(M24))
        assertEquals(1, told.size)
        assertEquals(-78.16, told[0] / 1e6, 0.5)
        // The picture as Media3 reads it, but for the last frame, which only Media3's own PesReader
        // is handed at the end of a stream.
        val pictures = inStep.times(C.TRACK_TYPE_VIDEO)
        assertEquals(pictures.dropLast(1), m24.times(C.TRACK_TYPE_VIDEO).map { it - m24.times(C.TRACK_TYPE_VIDEO)[0] + pictures[0] })
        // Every sound sample, moved by one amount, to within a fraction of a second of where a
        // working channel has it.
        val sound = m24.soundFromPicture()
        val reference = inStep.soundFromPicture()
        assertEquals(reference.size, sound.size)
        val moved = sound.zip(reference) { a, b -> a - b }
        assertTrue("sound ${moved[0] / 1000} ms from where a working channel has it", abs(moved[0]) < 500_000)
        for (m in moved) assertEquals(moved[0].toDouble(), m.toDouble(), 2.0)
    }

    @Test
    fun aLostPacketLeavesTheSoundWhereItWas() {
        val file = ts(M24)
        val whole = extract(aligning(), file).soundFromPicture()
        told.clear()
        // Lost after the distance was measured (eight sound PES), then one while it is being measured.
        val sound = soundPid(file)
        val lossy = losing(losing(file, sound, afterStarts = 10), sound, afterStarts = 2)
        val read = extract(aligning(), lossy).soundFromPicture()
        // Told once, as without the losses: not measured again at each.
        assertEquals(1, told.size)
        // What the lost packets were in is gone; every other sample sits exactly where it did.
        assertTrue(read.size < whole.size)
        assertTrue(whole.containsAll(read))
        // A picture packet lost changes nothing for the sound.
        told.clear()
        assertEquals(whole, extract(aligning(), losing(file, picturePid(file), afterStarts = 40)).soundFromPicture())
        assertEquals(1, told.size)
    }

    @Test
    fun aClockTheProviderRestartsIsMeasuredAgain() {
        val out = extract(aligning(), ts(M24) + ts(M24_LATER))
        // Both on a new time base 1000 s on, the sound as far behind as before: nothing new to tell.
        assertEquals(1, told.size)
        val pictures = out.times(C.TRACK_TYPE_VIDEO)
        val laterPicture = pictures.first { it - pictures[0] > 500_000_000 }
        val (before, after) = out.times(C.TRACK_TYPE_AUDIO).partition { it < laterPicture - 100_000_000 }
        val first = before.map { it - pictures[0] }
        val second = after.map { it - laterPicture }
        // In step with the picture on the new time base as on the old one.
        assertTrue(abs(first.size - second.size) <= 1)
        for ((a, b) in first.takeLast(second.size).zip(second.takeLast(first.size))) {
            assertTrue("${(b - a) / 1000} ms apart", abs(b - a) < 100_000)
        }
    }

    @Test
    fun aChannelInStepStaysAsItIsWhenItsClockRestarts() {
        val both = ts(IN_STEP) + ts(IN_STEP_LATER)
        val media3 = extract(media3s(), both).soundFromPicture()
        val ours = extract(aligning(), both).soundFromPicture()
        // Not moved at the restart, whichever stream's new time came first.
        assertEquals(media3, ours)
        assertEquals(emptyList<Long>(), told)
    }

    private companion object {
        const val PACKET = 188
        const val IN_STEP = "in_step.ts"
        const val IN_STEP_LATER = "in_step_later.ts"
        const val M24 = "sound_78s_behind.ts"
        const val M24_LATER = "sound_78s_behind_later.ts"
    }
}
