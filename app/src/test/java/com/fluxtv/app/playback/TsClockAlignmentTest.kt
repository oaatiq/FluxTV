package com.fluxtv.app.playback

import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ts.TsPayloadReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * How FollowingReader puts a sound stream stamped on another clock back in step with the picture,
 * with M24 Maroc's figures of 2026-12-11 (sound stamped 78.16 s behind) and a working channel's.
 */
class TsClockAlignmentTest {

    private val start = 18_082L * 90_000 // M24's picture time when it was captured, 90 kHz
    private val pusi = TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR

    /** What a reader passes on to Media3's: the bytes and flags of each TS packet payload. */
    private class Recorder : TsPayloadReader {
        val got = ArrayList<Pair<ByteArray, Int>>()
        override fun init(timestampAdjuster: TimestampAdjuster, extractorOutput: ExtractorOutput, idGenerator: TsPayloadReader.TrackIdGenerator) = Unit
        override fun seek() = Unit
        override fun consume(data: ParsableByteArray, flags: Int) {
            got += data.data.copyOfRange(data.position, data.limit()) to flags
        }

        /** The PTS of each PES passed on. */
        fun times(): List<Long> = got.filter { it.second and TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR != 0 }
            .map { PesTimestamps.pts(it.first, 0, it.first.size) }
    }

    private class Stream {
        val clock = PictureClock()
        val picture = Recorder()
        val sound = Recorder()
        val gaps = ArrayList<Long>()
        val pictureReader = PictureReader(picture, clock)
        val soundReader = FollowingReader(sound, clock) { gaps += it }
    }

    /** A TS payload holding the start of a PES packet of [streamId] stamped [pts] (and [dts]). */
    private fun pes(streamId: Int, pts: Long, dts: Long? = null, payload: Int = 40): ByteArray {
        val header = if (dts == null) 5 else 10
        val bytes = ByteArray(9 + header + payload)
        bytes[2] = 1
        bytes[3] = streamId.toByte()
        bytes[4] = 0
        bytes[5] = 0
        bytes[6] = 0x80.toByte()
        bytes[7] = (if (dts == null) 0x80 else 0xC0).toByte()
        bytes[8] = header.toByte()
        stamp(bytes, 9, if (dts == null) 0x2 else 0x3, pts)
        if (dts != null) stamp(bytes, 14, 0x1, dts)
        return bytes
    }

    /** Writes a 33-bit time as ISO 13818-1 lays it out: [prefix], then 3, 15 and 15 bits, each with a marker bit. */
    private fun stamp(bytes: ByteArray, at: Int, prefix: Int, time: Long) {
        val t = time.mod(PesTimestamps.WRAP)
        bytes[at] = ((prefix shl 4) or (((t shr 30) and 0x7).toInt() shl 1) or 1).toByte()
        val middle = ((t shr 15) and 0x7FFF).toInt()
        bytes[at + 1] = (middle shr 7).toByte()
        bytes[at + 2] = (((middle and 0x7F) shl 1) or 1).toByte()
        val low = (t and 0x7FFF).toInt()
        bytes[at + 3] = (low shr 7).toByte()
        bytes[at + 4] = (((low and 0x7F) shl 1) or 1).toByte()
    }

    /** Reads what [stamp] writes. */
    private fun stampAt(bytes: ByteArray, at: Int): Long {
        fun b(i: Int) = bytes[at + i].toLong() and 0xFF
        return ((b(0) shr 1 and 0x7) shl 30) or (((b(1) shl 7) or (b(2) shr 1)) shl 15) or ((b(3) shl 7) or (b(4) shr 1))
    }

    private fun TsPayloadReader.feed(bytes: ByteArray, flags: Int) = consume(ParsableByteArray(bytes), flags)

    private fun seconds(s: Double): Long = (s * 90_000).toLong()

    @Test
    fun timestampsAreReadAndMovedRoundTheClock() {
        val bytes = pes(0xC0, start)
        assertEquals(start, PesTimestamps.pts(bytes, 0, bytes.size))
        // Written back as the standard lays it out, prefix and marker bits kept.
        PesTimestamps.shift(bytes, 0, bytes.size, 12_345_678_901L % PesTimestamps.WRAP)
        assertArrayEquals(pes(0xC0, start + 12_345_678_901L % PesTimestamps.WRAP), bytes)
        PesTimestamps.shift(bytes, 0, bytes.size, -(12_345_678_901L % PesTimestamps.WRAP))
        PesTimestamps.shift(bytes, 0, bytes.size, PesTimestamps.WRAP - start - 100)
        assertEquals(PesTimestamps.WRAP - 100, PesTimestamps.pts(bytes, 0, bytes.size))
        PesTimestamps.shift(bytes, 0, bytes.size, 300)
        assertEquals(200L, PesTimestamps.pts(bytes, 0, bytes.size))
        assertEquals(300L, PesTimestamps.difference(200, PesTimestamps.WRAP - 100))
        assertEquals(-300L, PesTimestamps.difference(PesTimestamps.WRAP - 100, 200))
        // Not the start of a PES packet with a time.
        assertEquals(-1L, PesTimestamps.pts(ByteArray(20), 0, 20))
        assertEquals(-1L, PesTimestamps.pts(bytes, 0, 12))
    }

    @Test
    fun soundStampedFarBehindThePictureIsPlayedInStepWithIt() {
        val s = Stream()
        s.pictureReader.feed(pes(0xE0, start, start - 3_600), pusi)
        // M24: the sound that arrives with the picture is stamped 78.16 s (± a few hundredths) earlier.
        val behind = seconds(78.156)
        val sound = (0 until 12).map { i ->
            val picture = start + seconds(0.17 * i)
            s.pictureReader.feed(pes(0xE0, picture), pusi)
            val pts = picture - behind + (if (i % 2 == 0) 450 else -450)
            s.soundReader.feed(pes(0xC0, pts), pusi)
            s.soundReader.feed(ByteArray(184), 0) // the rest of that PES, in the next TS packet
            pts
        }
        val passed = s.sound.times()
        assertEquals(sound.size, passed.size)
        // Each passed on 0.2 s behind the picture it came with, give or take the stamps' wobble.
        for (i in sound.indices) {
            val picture = start + seconds(0.17 * i)
            val gap = PesTimestamps.difference(passed[i], picture)
            assertTrue("PES $i is ${gap / 90.0} ms from its picture", abs(gap - FollowingReader.IN_STEP) <= 900)
        }
        // All by one amount, the PES held while the gap was measured too, and in their order.
        val shift = PesTimestamps.difference(passed[0], sound[0])
        assertEquals(sound.map { (it + shift).mod(PesTimestamps.WRAP) }, passed)
        assertEquals(sound.size * 2, s.sound.got.size)
        assertEquals(0, s.sound.got[1].second)
        // Said once: stamped 78.16 s behind.
        assertEquals(1, s.gaps.size)
        assertEquals(-78.156, s.gaps[0] / 1e6, 0.02)
    }

    @Test
    fun soundStampedInStepIsPassedOnAsItIs() {
        val s = Stream()
        // Sound that comes before the first picture waits for its time, a packet or two.
        val early = pes(0xC0, start - seconds(0.3))
        s.soundReader.feed(early, pusi)
        assertEquals(0, s.sound.got.size)
        s.pictureReader.feed(pes(0xE0, start), pusi)
        // A working channel of the same provider: 0.22 s behind.
        val next = pes(0xC0, start - seconds(0.22))
        s.soundReader.feed(next, pusi)
        val more = ByteArray(184) { 7 }
        s.soundReader.feed(more, 0)
        assertEquals(3, s.sound.got.size)
        assertArrayEquals(early, s.sound.got[0].first)
        assertArrayEquals(next, s.sound.got[1].first)
        assertArrayEquals(more, s.sound.got[2].first)
        assertEquals(emptyList<Long>(), s.gaps)
    }

    @Test
    fun soundWithoutAPictureIsPassedOnAtOnce() {
        val clock = PictureClock()
        val sound = Recorder()
        val reader = FollowingReader(sound, clock) { throw AssertionError("nothing to line up with") }
        val first = pes(0xC0, start)
        reader.feed(ByteArray(184), 0)
        reader.feed(first, pusi)
        assertEquals(2, sound.got.size)
        assertArrayEquals(first, sound.got[1].first)
    }

    @Test
    fun soundIsLetGoWhenThePictureNeverSaysItsTime() {
        val s = Stream()
        val each = pes(0xC0, start, payload = 160)
        var fed = 0
        while (s.sound.got.isEmpty()) {
            s.soundReader.feed(each.copyOf(), pusi)
            fed++
            assertTrue(fed * each.size <= FollowingReader.MAX_HELD_BYTES + each.size)
        }
        assertEquals(fed, s.sound.got.size)
        assertTrue(s.sound.got.all { it.first.contentEquals(each) })
    }

    @Test
    fun soundThatComesBackInStepIsNoLongerMoved() {
        val s = Stream()
        s.pictureReader.feed(pes(0xE0, start), pusi)
        repeat(FollowingReader.SAMPLES) { s.soundReader.feed(pes(0xC0, start - seconds(78.0)), pusi) }
        assertEquals(1, s.gaps.size)
        // The provider fixed its clock: the sound is stamped 0.2 s behind again.
        val fixed = pes(0xC0, start - seconds(0.2))
        s.soundReader.feed(fixed, pusi)
        assertEquals(listOf(-78_000_000L, 0L), s.gaps)
        assertArrayEquals(fixed, s.sound.got.last().first)
    }

    @Test
    fun aDecodeTimeMovesWithThePresentationTime() {
        val s = Stream()
        s.pictureReader.feed(pes(0xE0, start), pusi)
        repeat(FollowingReader.SAMPLES) { s.soundReader.feed(pes(0xBD, start - seconds(60.0), start - seconds(60.5)), pusi) }
        val passed = s.sound.got.last().first
        val pts = stampAt(passed, 9)
        val dts = stampAt(passed, 14)
        assertEquals(seconds(0.5), PesTimestamps.difference(pts, dts))
        assertEquals(FollowingReader.IN_STEP, PesTimestamps.difference(pts, start))
        assertEquals(0x3, (passed[9].toInt() and 0xF0) shr 4)
        assertEquals(0x1, (passed[14].toInt() and 0xF0) shr 4)
    }
}
