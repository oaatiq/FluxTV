package com.fluxtv.app.data.guide

import android.util.Xml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The format an XMLTV guide writes its times in. */
private val TIME_FORMAT = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

/** A stream of [data] that breaks off with an error once [limit] bytes have been read. */
private class ThrowingInputStream(private val data: ByteArray, private val limit: Int) : InputStream() {
    private var served = 0

    override fun read(): Int {
        if (served >= limit) throw IOException("broken off")
        return data[served++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (served >= limit) throw IOException("broken off")
        val n = minOf(len, limit - served)
        System.arraycopy(data, served, b, off, n)
        served += n
        return n
    }
}

/** What [XmltvParser] reads, and what it does with answers that are not what they say they are (MTV-012). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class XmltvParserTest {

    private val wanted = setOf("i:tf1.fr", "b:tf1.fr", "i:tf1", "b:tf1")

    /** A time [offsetMs] from now, as an XMLTV guide writes it. */
    private fun at(offsetMs: Long): String = TIME_FORMAT.format(Date(System.currentTimeMillis() + offsetMs))

    private val window = object {
        val from = System.currentTimeMillis() - 3 * 3_600_000L
        val to = System.currentTimeMillis() + 36 * 3_600_000L
    }

    private fun parse(xml: String): XmltvResult = parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))

    private fun parse(stream: InputStream): XmltvResult {
        val parser = Xml.newPullParser()
        // As GuideRepository does: guides are not always well-formed XML.
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        parser.setInput(stream, null)
        return XmltvParser.parse(parser, wanted, window.from, window.to, "en")
    }

    private fun guide(startMs: String, stopMs: String, title: String = "Journal") =
        "<programme channel=\"tf1.fr\" start=\"$startMs\" stop=\"$stopMs\"><title>$title</title></programme>"

    private fun withRoot(vararg elements: String) = "<tv>" + elements.joinToString("") + "</tv>"

    @Test
    fun aValidGuideIsReadWithItsRootSeen() {
        val result = parse(withRoot("<channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>", guide(at(-1_800_000), at(1_800_000)), guide(at(1_800_000), at(5_400_000), "Meteo")))
        assertEquals(1, result.channels.size)
        assertEquals(2, result.channels[0].programmes.size)
        assertEquals("Journal", result.channels[0].programmes[0].title)
        assertTrue(result.root)
        assertFalse(result.brokenOff)
    }

    @Test
    fun anEmptyTvRootIsValidAndReadsAsNoChannels() {
        val result = parse("<tv></tv>")
        assertTrue("valid empty <tv> is OK", result.root)
        assertFalse(result.brokenOff)
        assertEquals(0, result.channels.size)
    }

    @Test
    fun aDocumentRootedInSomethingElseIsNotAGuideWhateverItHolds() {
        // An XML answer whose root is not <tv> (an error page, another format) is invalid even
        // when it happens to carry channel and programme elements.
        val xml = withRoot("<channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>", guide(at(-1_800_000), at(1_800_000)))
            .replaceFirst("<tv>", "<playlist>").removeSuffix("</tv>") + "</playlist>"
        val result = parse(xml)
        assertFalse("not a guide", result.root)
        assertEquals("nothing of it is kept", 0, result.channels.size)
        assertFalse(result.brokenOff)
    }

    @Test
    fun anHtmlErrorPageIsNotAGuide() {
        val result = parse("<html><body><h1>403 Forbidden</h1></body></html>")
        assertFalse(result.root)
        assertEquals(0, result.channels.size)
    }

    @Test
    fun aGuideThatBreaksOffAfterTheRootKeepsWhatWasReadAndSaysSo() {
        // The connection breaks mid-guide: the root and one programme were read, then the stream
        // errors while the second is on its way.
        val read = "<tv><channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>" + guide(at(-1_800_000), at(1_800_000)) + "<prog"
        val rest = guide(at(1_800_000), at(5_400_000), "Meteo") + "</tv>"
        val bytes = (read + rest).toByteArray(Charsets.UTF_8)
        val result = parse(ThrowingInputStream(bytes, read.toByteArray(Charsets.UTF_8).size))
        assertTrue(result.root)
        assertTrue(result.brokenOff)
        assertEquals("what was read before the break stays", 1, result.channels.size)
        assertEquals(1, result.channels[0].programmes.size)
        assertEquals("Journal", result.channels[0].programmes[0].title)
    }

    @Test
    fun aGuideThatBreaksOffBeforeTheRootIsNotAGuide() {
        // The stream errors before any element arrives: nothing was read, and no root was seen.
        val result = parse(ThrowingInputStream("<playl".toByteArray(Charsets.UTF_8), 6))
        assertFalse(result.root)
        assertTrue(result.brokenOff)
        assertEquals(0, result.channels.size)
    }

    @Test
    fun aBrokenOffGuideWithNothingKeptIsNotAGuide() {
        // The root is there but the stream breaks off before any wanted channel or programme.
        val result = parse(ThrowingInputStream("<tv> ".toByteArray(Charsets.UTF_8), 5))
        assertTrue(result.root)
        assertTrue(result.brokenOff)
        assertEquals("nothing was read to keep", 0, result.channels.size)
    }

    @Test
    fun aDocumentThatEndsEarlyWithoutAnErrorReadsAsComplete() {
        // The relaxed parser takes a document that simply stops (no error) as finished: what was
        // read is kept, and no break is reported.
        val xml = "<tv><channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>" + guide(at(-1_800_000), at(1_800_000))
        val result = parse(xml)
        assertTrue(result.root)
        assertFalse(result.brokenOff)
        assertEquals(1, result.channels.size)
        assertEquals(1, result.channels[0].programmes.size)
    }

    @Test
    fun anUnwantedChannelProgrammeIsSkippedWithoutBreakingTheGuide() {
        val result = parse(withRoot("<programme channel=\"other.fr\" start=\"${at(-1_800_000)}\" stop=\"${at(1_800_000)}\"><title>X</title></programme>"))
        assertTrue(result.root)
        assertFalse(result.brokenOff)
        assertEquals(0, result.channels.size)
    }

    @Test
    fun aProgrammeBeforeItsChannelIsStillMatched() {
        val xml = withRoot(guide(at(-1_800_000), at(1_800_000)), "<channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>")
        val result = parse(xml)
        assertTrue(result.root)
        assertFalse(result.brokenOff)
        assertEquals(1, result.channels.size)
        assertEquals(1, result.channels[0].programmes.size)
    }

    @Test
    fun anUnwantedChannelInAValidTvRootIsStillValid() {
        val result = parse(withRoot("<channel id=\"other.fr\"><display-name>Other</display-name></channel>"))
        assertTrue(result.root)
        assertFalse(result.brokenOff)
        assertNull(result.channels.firstOrNull())
    }
}
