package com.fluxtv.app.playback

import android.net.Uri
import android.util.SparseArray
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.PesReader
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.ts.TsPayloadReader
import kotlin.math.abs

/**
 * The extractors a channel is read with: Media3's own, except that plain MPEG-TS goes through
 * [AligningPayloadReaderFactory], which puts a sound stream stamped on a clock far from the
 * picture's back in step with it. [onRealigned] hears of each change, on Media3's loading thread:
 * how far apart the sound was stamped, in microseconds (negative: behind the picture), or 0 once a
 * stream that was apart is stamped in step again.
 *
 * Its TsExtractor is built as Media3 1.5.0's DefaultExtractorsFactory builds its own (one program,
 * the subtitle settings DefaultMediaSourceFactory hands over, 600 packets searched for a duration);
 * a Media3 update should check that this still holds.
 */
internal class LiveExtractorsFactory(private val onRealigned: (Long) -> Unit) : ExtractorsFactory {
    private val base = DefaultExtractorsFactory()

    @Volatile
    private var subtitleParserFactory: SubtitleParser.Factory = DefaultSubtitleParserFactory()

    @Volatile
    private var textTrackTranscoding = true

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        this.subtitleParserFactory = subtitleParserFactory
        base.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    @Deprecated("Deprecated in Media3, which still hands its subtitle setting over through it (1.5.0).")
    @Suppress("DEPRECATION")
    override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
        textTrackTranscoding = textTrackTranscodingEnabled
        base.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
        return this
    }

    override fun createExtractors(): Array<Extractor> = withAlignedTs(base.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        withAlignedTs(base.createExtractors(uri, responseHeaders))

    /** Media3's list, in its order (the one the address and headers point to first), TS replaced. */
    private fun withAlignedTs(extractors: Array<Extractor>): Array<Extractor> =
        Array(extractors.size) { i -> if (extractors[i] is TsExtractor) alignedTs() else extractors[i] }

    private fun alignedTs(): Extractor = TsExtractor(
        TsExtractor.MODE_SINGLE_PMT,
        if (textTrackTranscoding) 0 else TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
        subtitleParserFactory,
        TimestampAdjuster(0),
        AligningPayloadReaderFactory(DefaultTsPayloadReaderFactory(0, emptyList()), onRealigned),
        TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES
    )
}

/**
 * Makes the readers of one TsExtractor (one per load) so that each sound or subtitle stream follows
 * the picture's clock ([FollowingReader]). The picture streams note their times in [clock]; any
 * stream that is not PES (sections such as SCTE-35) is left as Media3 makes it.
 */
internal class AligningPayloadReaderFactory(
    private val base: TsPayloadReader.Factory,
    private val onRealigned: (Long) -> Unit
) : TsPayloadReader.Factory {
    private val clock = PictureClock()

    override fun createInitialPayloadReaders(): SparseArray<TsPayloadReader> = base.createInitialPayloadReaders()

    override fun createPayloadReader(streamType: Int, esInfo: TsPayloadReader.EsInfo): TsPayloadReader? {
        val reader = base.createPayloadReader(streamType, esInfo)
        if (reader !is PesReader) return reader
        return if (streamType in PICTURE_STREAM_TYPES) PictureReader(reader, clock) else FollowingReader(reader, clock, onRealigned)
    }

    private companion object {
        val PICTURE_STREAM_TYPES = setOf(
            TsExtractor.TS_STREAM_TYPE_H262,
            TsExtractor.TS_STREAM_TYPE_DC2_H262,
            TsExtractor.TS_STREAM_TYPE_H263,
            TsExtractor.TS_STREAM_TYPE_H264,
            TsExtractor.TS_STREAM_TYPE_H265
        )
    }
}

/** What the picture streams of one TS have said: how many there are, and the latest picture time. */
internal class PictureClock {
    var pictureStreams = 0

    /** The PTS of the latest picture PES read, 90 kHz, or -1 before the first (or after a seek). */
    var pts = -1L
}

/** A picture stream's reader that notes each PES's time in [clock] before Media3 reads it. */
internal class PictureReader(
    private val reader: TsPayloadReader,
    private val clock: PictureClock
) : TsPayloadReader by reader {
    init {
        clock.pictureStreams++
    }

    override fun seek() {
        clock.pts = -1
        reader.seek()
    }

    override fun consume(data: ParsableByteArray, flags: Int) {
        if (flags and TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR != 0) {
            val pts = PesTimestamps.pts(data.data, data.position, data.limit())
            if (pts >= 0) clock.pts = pts
        }
        reader.consume(data, flags)
    }
}

/**
 * A sound (or subtitle) stream's reader that moves its timestamps back in step with the picture's
 * when the provider stamps it on a clock far from it.
 *
 * Seen on M24 Maroc (2026-12-11): its sound was stamped 78 s behind its picture, all the time. Media3
 * starts at the first picture and leaves out the sound stamped before it, which was all of it: no
 * sound reached the speaker, the picture stayed on its first frame, the player said it was buffering
 * with plenty loaded, and the channel was reconnected every 15 s, for ever ("prolonged buffering").
 * Another channel of the same provider has its sound stamped 0.2 s behind the picture next to it in
 * the stream; M24 then plays in step.
 *
 * In a working stream the sound and the picture that arrive together are stamped within a second or
 * so of each other. So the sound's PES packets are held, from Media3, until the picture's time is
 * known (the first picture PES, a few packets in), and compared with it:
 * - within [LIMIT] of the picture: passed on as they are, from then on;
 * - further: over the next [SAMPLES] sound PES packets (about a second of sound, which the provider's
 *   head start sends at once), and moved by the median distance so that they sit [IN_STEP] from the
 *   picture, as in a working stream. Every PES after it is moved by the same amount.
 * Later PES packets are compared again: one [LIMIT] or more apart (the provider changed its clock)
 * moves the sound again, straight away. A stream with no picture is passed on as it is, and so is
 * one whose picture has no time by the time [MAX_HELD_BYTES] of sound are held.
 *
 * Not being Media3's PesReader (which is final), the readers here miss the last sample of a stream
 * that ends, which TsExtractor hands only to its own: nothing a live channel has.
 */
internal class FollowingReader(
    private val reader: TsPayloadReader,
    private val clock: PictureClock,
    private val onRealigned: (Long) -> Unit
) : TsPayloadReader by reader {
    /** Added to this stream's PTS and DTS, 90 kHz; null until decided. */
    private var shift: Long? = null
    private val held = ArrayList<Pair<ByteArray, Int>>()
    private var heldBytes = 0

    /** This stream's distances from the picture while it is held, 90 kHz. */
    private val gaps = ArrayList<Long>()

    override fun seek() {
        shift = null
        held.clear()
        heldBytes = 0
        gaps.clear()
        reader.seek()
    }

    override fun consume(data: ParsableByteArray, flags: Int) {
        if (shift == null && clock.pictureStreams == 0) decide(0, 0)
        if (flags and TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR != 0) {
            val pts = PesTimestamps.pts(data.data, data.position, data.limit())
            if (pts >= 0) judge(pts)
        }
        val shift = shift
        if (shift != null) {
            pass(data, flags, shift)
            return
        }
        held += data.data.copyOfRange(data.position, data.limit()) to flags
        heldBytes += data.bytesLeft()
        if (heldBytes > MAX_HELD_BYTES) {
            if (gaps.isEmpty()) decide(0, 0) else decide(IN_STEP - median(gaps), median(gaps))
        }
    }

    /** Looks at a PES packet of this stream stamped [pts], before it is held or passed on. */
    private fun judge(pts: Long) {
        val current = shift
        if (clock.pictureStreams == 0 || clock.pts < 0) return
        val gap = PesTimestamps.difference(pts, clock.pts)
        if (current != null) {
            if (abs(PesTimestamps.difference(pts + current, clock.pts)) < LIMIT) return
            if (abs(gap) < LIMIT) decide(0, 0) else decide(IN_STEP - gap, gap)
            return
        }
        if (abs(gap) < LIMIT) {
            decide(0, 0)
            return
        }
        gaps += gap
        if (gaps.size >= SAMPLES) decide(IN_STEP - median(gaps), median(gaps))
    }

    /** From now on, moves this stream by [newShift]; [gap]: how far apart it was stamped. */
    private fun decide(newShift: Long, gap: Long) {
        val before = shift ?: 0L
        shift = newShift
        gaps.clear()
        if (newShift != before) onRealigned(gap * 100 / 9)
        val waiting = held.toList()
        held.clear()
        heldBytes = 0
        for ((bytes, flags) in waiting) pass(ParsableByteArray(bytes), flags, newShift)
    }

    private fun pass(data: ParsableByteArray, flags: Int, shift: Long) {
        if (shift != 0L && flags and TsPayloadReader.FLAG_PAYLOAD_UNIT_START_INDICATOR != 0) {
            PesTimestamps.shift(data.data, data.position, data.limit(), shift)
        }
        reader.consume(data, flags)
    }

    private fun median(values: List<Long>): Long = values.sorted()[values.size / 2]

    companion object {
        /** Further apart than this, 90 kHz (5 s), a stream is on another clock than the picture's. */
        const val LIMIT = 5L * 90_000

        /** Where moved sound sits from the picture that arrives with it, 90 kHz (0.2 s behind). */
        const val IN_STEP = -18_000L

        /** Sound PES packets measured before a stream is moved. */
        const val SAMPLES = 8

        /** Sound held, at most, while the picture's time is not known or the gap is measured. */
        const val MAX_HELD_BYTES = 64 * 1024
    }
}

/**
 * Reads and moves the 33-bit, 90 kHz timestamps in the header of a PES packet that starts at a
 * TS packet's payload. A header cut short by its TS packet (a large adaptation field) is left as it
 * is: muxers put it whole in the first packet.
 */
internal object PesTimestamps {
    const val WRAP = 1L shl 33

    /** The PTS of the PES packet that starts at [position], or -1 when it has none. */
    fun pts(bytes: ByteArray, position: Int, limit: Int): Long =
        if (hasPts(bytes, position, limit)) read(bytes, position + 9) else -1

    /** Adds [ticks] to the PTS, and the DTS if there is one, of the PES packet that starts at [position]. */
    fun shift(bytes: ByteArray, position: Int, limit: Int, ticks: Long) {
        if (!hasPts(bytes, position, limit)) return
        write(bytes, position + 9, read(bytes, position + 9) + ticks)
        if (bytes[position + 7].toInt() and 0x40 != 0 && limit - position >= 19) {
            write(bytes, position + 14, read(bytes, position + 14) + ticks)
        }
    }

    /** [a] minus [b], the shorter way round the 33-bit clock. */
    fun difference(a: Long, b: Long): Long {
        val d = (a - b).mod(WRAP)
        return if (d >= WRAP / 2) d - WRAP else d
    }

    private fun hasPts(bytes: ByteArray, p: Int, limit: Int): Boolean =
        limit - p >= 14 &&
            bytes[p].toInt() == 0 && bytes[p + 1].toInt() == 0 && bytes[p + 2].toInt() == 1 &&
            bytes[p + 6].toInt() and 0xC0 == 0x80 &&
            bytes[p + 7].toInt() and 0x80 != 0

    private fun read(b: ByteArray, i: Int): Long =
        ((b[i].toLong() and 0x0E) shl 29) or
            ((b[i + 1].toLong() and 0xFF) shl 22) or
            ((b[i + 2].toLong() and 0xFE) shl 14) or
            ((b[i + 3].toLong() and 0xFF) shl 7) or
            ((b[i + 4].toLong() and 0xFF) shr 1)

    private fun write(b: ByteArray, i: Int, value: Long) {
        val v = value.mod(WRAP)
        b[i] = ((b[i].toInt() and 0xF0) or ((v shr 29).toInt() and 0x0E) or 1).toByte()
        b[i + 1] = (v shr 22).toInt().toByte()
        b[i + 2] = (((v shr 14).toInt() and 0xFE) or 1).toByte()
        b[i + 3] = (v shr 7).toInt().toByte()
        b[i + 4] = (((v shl 1).toInt() and 0xFE) or 1).toByte()
    }
}
