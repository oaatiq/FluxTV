package com.fluxtv.app.data.guide

import com.fluxtv.app.data.model.Channel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A guide that the memory has no room for, at each step that takes the most of it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideMemoryTest {

    private val context = RuntimeEnvironment.getApplication()
    private val tf1 = Channel(stableId = "u:TF1", number = 1, name = "TF1", url = "http://example.test/tf1", tvgId = "tf1.fr")
    private val france2 = Channel(stableId = "u:France2", number = 2, name = "France 2", url = "http://example.test/france2", tvgId = "france2.fr")
    private val saved = File(context.filesDir, "guide_cache.json")

    private fun xmltv(): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        fun at(offsetMs: Long) = format.format(Date(now + offsetMs))
        val file = File(context.cacheDir, "guide.xml")
        file.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="tf1.fr"><display-name>TF1</display-name></channel>
              <programme channel="tf1.fr" start="${at(-1_800_000)}" stop="${at(1_800_000)}"><title>Journal</title></programme>
              <programme channel="tf1.fr" start="${at(1_800_000)}" stop="${at(5_400_000)}"><title>Météo</title></programme>
            </tv>
            """.trimIndent()
        )
        return file.path
    }

    private fun repository(outOfMemoryAt: String? = null) = GuideRepository(context) { OkHttpClient() }.apply {
        allocating = { step -> if (step == outOfMemoryAt) throw OutOfMemoryError("test") }
    }

    private fun GuideRepository.load(source: String) = runBlocking { refresh(listOf(source), "p1", listOf(tf1, france2), "test") }

    @Test
    fun aGuideReadWithNoRoomLeftToKeepItFailsAsTooLargeAndTheOneThereIsStays() {
        val source = xmltv()
        val repository = repository()
        assertTrue(repository.load(source) is GuideOutcome.Loaded)
        val before = repository.guide.value
        assertNotNull(before.programmesFor(tf1))

        repository.allocating = { step -> if (step == GuideRepository.KEPT) throw OutOfMemoryError("test") }
        val outcome = repository.load(source)
        assertEquals("too large for the memory available", (outcome as GuideOutcome.Failed).reason)
        assertSame("the guide there is stays", before, repository.guide.value)
        assertEquals(outcome.problem, repository.problem.value)
    }

    @Test
    fun aGuideOfAnotherPlaylistIsNotLeftInPlace() {
        val source = xmltv()
        val repository = repository()
        assertTrue(runBlocking { repository.refresh(listOf(source), "another", listOf(tf1), "test") } is GuideOutcome.Loaded)
        repository.allocating = { step -> if (step == GuideRepository.KEPT) throw OutOfMemoryError("test") }
        assertTrue(repository.load(source) is GuideOutcome.Failed)
        assertSame(Guide.EMPTY, repository.guide.value)
    }

    @Test
    fun aSavedGuideTooLargeToReadNowIsLetGo() {
        assertTrue(repository().load(xmltv()) is GuideOutcome.Loaded)
        assertTrue("saved", saved.exists())

        val starting = repository(outOfMemoryAt = GuideRepository.SAVED)
        runBlocking { starting.loadFromCache("p1") }
        assertSame(Guide.EMPTY, starting.guide.value)
        assertFalse("not read again at the next start", saved.exists())

        val next = repository()
        runBlocking { next.loadFromCache("p1") }
        assertSame(Guide.EMPTY, next.guide.value)
    }

    @Test
    fun aGuideThatCannotBeSavedIsShownAllTheSame() {
        val repository = repository(outOfMemoryAt = GuideRepository.SAVING)
        assertTrue(repository.load(xmltv()) is GuideOutcome.Loaded)
        assertEquals("Journal", repository.guide.value.nowAndNext(tf1, System.currentTimeMillis())?.now?.title)
        assertNull(repository.problem.value)

        val next = repository()
        runBlocking { next.loadFromCache("p1") }
        assertSame("nothing half-written was left to start from", Guide.EMPTY, next.guide.value)
    }

    @Test
    fun aSavedGuideIsStartedFromAsBefore() {
        assertTrue(repository().load(xmltv()) is GuideOutcome.Loaded)
        val next = repository()
        runBlocking { next.loadFromCache("p1") }
        assertEquals("Journal", next.guide.value.nowAndNext(tf1, System.currentTimeMillis())?.now?.title)
    }

    @Test
    fun aCappedGuideWithFewerChannelsDoesNotDisplaceTheOneThereIs() {
        // The guide there is has both channels of the playlist; a fresh read of the same one is
        // capped by its bounds — one channel listing past its share — and holds less of it:
        // it is not taken in place of the fuller one (MTV-014).
        val repository = repository()
        assertTrue(repository.load(xmltvFull()) is GuideOutcome.Loaded)
        val before = repository.guide.value
        assertEquals(2, before.channelCount)

        val outcome = repository.load(xmltvCapped())
        assertTrue(outcome is GuideOutcome.Failed)
        assertEquals("more than is kept", (outcome as GuideOutcome.Failed).reason)
        assertSame("the fuller guide stays", before, repository.guide.value)
        assertEquals(outcome.problem, repository.problem.value)
    }

    /** Both channels, one programme each. */
    private fun xmltvFull(): String = xmltvOf(
        "guide-full.xml",
        "<channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>" +
            "<channel id=\"france2.fr\"><display-name>France 2</display-name></channel>",
        """
        <programme channel="tf1.fr" start="${at(-1_800_000)}" stop="${at(1_800_000)}"><title>Journal</title></programme>
        <programme channel="france2.fr" start="${at(-1_800_000)}" stop="${at(1_800_000)}"><title>Soir</title></programme>
        """.trimIndent()
    )

    /**
     * TF1 alone lists one more programme than the real per-channel bound keeps: the read is
     * capped there, and France 2, listed after it, is left without its programme.
     */
    private fun xmltvCapped(): String {
        // Two-minute slots from just after the start of the kept window (the three hours before
        // now): 1001 of them sit inside it, one past what the real per-channel bound keeps.
        val first = System.currentTimeMillis() - 3 * 3_600_000L + 30_000L
        val programmes = (0..1000).joinToString("") { i ->
            val start = format.format(Date(first + i * 120_000L))
            val stop = format.format(Date(first + i * 120_000L + 60_000L))
            "<programme channel=\"tf1.fr\" start=\"$start\" stop=\"$stop\"><title>Slot $i</title></programme>"
        }
        return xmltvOf("guide-capped.xml", "<channel id=\"tf1.fr\"><display-name>TF1</display-name></channel>", programmes)
    }

    private fun xmltvOf(name: String, channels: String, programmes: String): String {
        val file = File(context.cacheDir, name)
        // Joined by hand, not a raw string: the pieces already sit at the line's start, and a
        // declaration must be the very first thing in the file for the guide to be read.
        file.writeText(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<tv>\n  " + channels + "\n  " + programmes + "\n</tv>\n"
        )
        return file.path
    }

    private fun at(offsetMs: Long): String = format.format(Date(System.currentTimeMillis() + offsetMs))

    private val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
}
