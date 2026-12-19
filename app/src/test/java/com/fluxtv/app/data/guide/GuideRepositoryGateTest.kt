package com.fluxtv.app.data.guide

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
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

/**
 * Now / Next is read only from a guide made for the lineup on TV: [GuideRepository.guideFor] gives
 * another playlist's guide as none, so that during a switch the new playlist's channels cannot show
 * the old one's programmes, on the banner, in the list rows or in More (MTV-025).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideRepositoryGateTest {

    private val context = RuntimeEnvironment.getApplication()
    private val tf1 = com.fluxtv.app.data.model.Channel(stableId = "u:TF1", number = 1, name = "TF1", url = "http://example.test/tf1", tvgId = "tf1.fr")
    private val m6 = com.fluxtv.app.data.model.Channel(stableId = "u:M6", number = 2, name = "M6", url = "http://example.test/m6", tvgId = "m6.fr")

    @Before
    fun start() {
        File(context.filesDir, "guide_cache.json").delete()
    }

    private fun repository() = GuideRepository(context) { OkHttpClient.Builder().build() }

    @Test
    fun aGuideMadeForAPlaylistIsGivenForItAlone() {
        val repository = repository()
        val first = File(context.cacheDir, "gate-p1.xml").apply { writeText(xmltv("Journal", "tf1.fr")) }
        assertTrue(runBlocking { repository.refresh(listOf(first.path), "p1", listOf(tf1), "test") } is GuideOutcome.Loaded)
        val kept = repository.guide.value

        assertSame("the guide there is is given for its own playlist", kept, repository.guideFor("p1"))
        assertSame("another playlist's id is given none", Guide.EMPTY, repository.guideFor("p2"))
        assertSame("no playlist is given none", Guide.EMPTY, repository.guideFor(null))
    }

    @Test
    fun withNoGuideAtAllNothingIsGiven() {
        val repository = repository()
        assertSame(Guide.EMPTY, repository.guideFor("p1"))
        assertSame(Guide.EMPTY, repository.guideFor(null))
    }

    @Test
    fun aSwitchOfPlaylistEmptiesWhatTheBannerReadsUntilTheNewGuideArrives() {
        val repository = repository()
        val first = File(context.cacheDir, "gate-a.xml").apply { writeText(xmltv("Journal", "tf1.fr")) }
        assertTrue(runBlocking { repository.refresh(listOf(first.path), "pA", listOf(tf1), "test") } is GuideOutcome.Loaded)

        // The switch: the channels of playlist B are on TV (their repository id is B's) while A's
        // guide still stands in the repository. The banner asks for the lineup on TV.
        assertSame(Guide.EMPTY, repository.guideFor("pB"))
        assertNull("A's title does not come through the gate for B's channels", repository.guideFor("pB").nowAndNext(tf1, System.currentTimeMillis()))

        // B's guide arrives, made for B's channels.
        val second = File(context.cacheDir, "gate-b.xml").apply { writeText(xmltv("Le 12 45", "m6.fr")) }
        assertTrue(runBlocking { repository.refresh(listOf(second.path), "pB", listOf(m6), "test") } is GuideOutcome.Loaded)
        assertNotNull("B's own guide now comes through", repository.guideFor("pB").nowAndNext(m6, System.currentTimeMillis()))
        assertSame("A's playlist is no longer the one given", Guide.EMPTY, repository.guideFor("pA"))
    }

    private fun xmltv(firstTitle: String, channelId: String): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        fun at(offsetMs: Long) = format.format(Date(now + offsetMs))
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="$channelId"><display-name>Test</display-name></channel>
              <programme channel="$channelId" start="${at(-1_800_000)}" stop="${at(1_800_000)}"><title>$firstTitle</title></programme>
            </tv>
        """.trimIndent()
    }
}
