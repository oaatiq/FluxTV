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

    private fun GuideRepository.load(source: String) = runBlocking { refresh(listOf(source), "p1", listOf(tf1), "test") }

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
}
