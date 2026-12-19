package com.fluxtv.app.data.guide

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.util.concurrent.CountDownLatch

/**
 * A guide fetch that is stopped while it runs stops, and leaves neither a half-read guide nor
 * a late one where the guide there is stands (MTV-013).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideCancellationTest {

    private val context = RuntimeEnvironment.getApplication()
    private val tf1 = com.fluxtv.app.data.model.Channel(stableId = "u:TF1", number = 1, name = "TF1", url = "http://example.test/tf1", tvgId = "tf1.fr")
    private val server = MockWebServer()

    /** Set true by the dispatcher once the reader has begun taking the (slow) body. */
    private val bodyStarted = CountDownLatch(1)

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                bodyStarted.countDown()
                // A body that never ends: the reader is still inside it when the test stops the refresh.
                return MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/xml")
                    .setBody("x".repeat(600_000))
                    .throttleBody(1, 1, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun repository() = GuideRepository(context) {
        OkHttpClient.Builder().readTimeout(java.time.Duration.ofSeconds(2)).build()
    }

    @Test
    fun aRefreshStoppedWhileItRunsIsNotAFailureAndLeavesTheGuideThereIs() {
        val first = File(context.cacheDir, "guide-one.xml").apply { writeText(xmltv("Journal")) }
        val repository = repository()
        assertTrue(runBlocking { repository.refresh(listOf(first.path), "p1", listOf(tf1), "test") } is GuideOutcome.Loaded)
        val before = repository.guide.value
        assertNotNull(before.programmesFor(tf1))

        val scope = CoroutineScope(Dispatchers.IO)
        var stopped = false
        try {
            runBlocking {
                val refresh = scope.async { repository.refresh(listOf(server.url("/guide").toString()), "p1", listOf(tf1), "test") }
                assertTrue("the body was reached", bodyStarted.await(10, java.util.concurrent.TimeUnit.SECONDS))
                scope.cancel()
                try {
                    refresh.await()
                } catch (_: CancellationException) {
                    stopped = true
                }
            }
        } finally {
            scope.cancel()
        }
        assertTrue("the refresh was stopped, not finished", stopped)
        assertSame("the guide there is stays", before, repository.guide.value)
        assertEquals("no failure is recorded for a stopped fetch", null, repository.problem.value)
    }

    @Test
    fun aRefreshStoppedBeforeItReadsAnythingPublishesNothing() {
        val repository = repository()
        val before = repository.guide.value

        val scope = CoroutineScope(Dispatchers.IO)
        var stopped = false
        try {
            runBlocking {
                val refresh = scope.launch {
                    // The server never answers, so the fetch is inside enqueue's wait when it is stopped.
                    repository.refresh(listOf(server.url("/guide").toString()), "p1", listOf(tf1), "test")
                }
                // Give it time to enqueue the call, then stop it before any answer can come.
                bodyStarted.await(10, java.util.concurrent.TimeUnit.SECONDS)
                scope.cancel()
                refresh.join()
                stopped = refresh.isCancelled
            }
        } finally {
            scope.cancel()
        }
        assertTrue("the refresh was stopped, not finished", stopped)
        assertSame(Guide.EMPTY, repository.guide.value)
        assertEquals(null, repository.problem.value)
        assertTrue("the guide was never saved", !File(context.filesDir, "guide_cache.json").exists())
    }

    private fun xmltv(firstTitle: String): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        fun at(offsetMs: Long) = format.format(Date(now + offsetMs))
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="tf1.fr"><display-name>TF1</display-name></channel>
              <programme channel="tf1.fr" start="${at(-1_800_000)}" stop="${at(1_800_000)}"><title>$firstTitle</title></programme>
            </tv>
        """.trimIndent()
    }
}
