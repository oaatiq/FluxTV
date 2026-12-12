package com.fluxtv.app.playback

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Which of a channel's requests the provider holds unanswered (PlayerFactory.ChannelCalls), as an
 * IPTV panel does while it starts a channel's source, or before it answers that it has nothing.
 */
class ChannelCallsTest {

    private lateinit var server: MockWebServer
    private val client = OkHttpClient()
    private val clock = { System.nanoTime() / 1_000_000 }
    private val calls = PlayerFactory.ChannelCalls({ client }, clock = clock)

    @Before
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                // The portal sends the channel on to the server that has it, as Xtream panels do.
                "/live/user/pass/1.ts" -> MockResponse().setResponseCode(302).setHeader("Location", "/held/1.ts")
                // That server says yes only after a while, then sends nothing.
                "/held/1.ts" -> MockResponse()
                    .setHeader("Content-Type", "video/mp2t")
                    .setHeadersDelay(HELD_MS, TimeUnit.MILLISECONDS)
                "/quick.ts" -> MockResponse().setHeader("Content-Type", "video/mp2t").setBody("x".repeat(188))
                // Takes the request and never answers.
                "/never.ts" -> MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After
    fun stop() {
        calls.closeAll()
        server.shutdown()
    }

    /** Asks for [path] on another thread, as Media3 does; the thread ends with the answer read. */
    private fun ask(path: String): Thread = thread {
        runCatching {
            calls.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.body?.bytes() }
        }
    }

    private fun waitUntil(timeoutMs: Long = 3_000, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < end) {
            if (condition()) return true
            Thread.sleep(10)
        }
        return condition()
    }

    @Test
    fun aRequestTheProviderHoldsIsUnansweredUntilItAnswers() {
        calls.nextLoad()
        assertNull("nothing asked yet", calls.unansweredForMs())
        val asking = ask("/live/user/pass/1.ts")
        // The redirect is answered at once; the request it leads to is the one held.
        assertTrue("held request seen", waitUntil { calls.unansweredForMs() != null })
        Thread.sleep(300)
        val waited = calls.unansweredForMs()
        assertNotNull(waited)
        assertTrue("has waited a while: $waited ms", waited!! >= 250)
        asking.join(HELD_MS * 4)
        assertNull("answered at last, with nothing", calls.unansweredForMs())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aQuickAnswerIsNeverHeld() {
        calls.nextLoad()
        ask("/quick.ts").join(3_000)
        assertNull(calls.unansweredForMs())
    }

    @Test
    fun onlyTheNewestLoadsRequestsCount() {
        calls.nextLoad()
        ask("/live/user/pass/1.ts")
        assertTrue(waitUntil { calls.unansweredForMs() != null })
        // The channel was handed to the player again: the older load's request is not this one's.
        calls.nextLoad()
        assertNull(calls.unansweredForMs())
    }

    @Test
    fun aRequestThatEndsWithoutAnAnswerIsNoLongerWaitedFor() {
        calls.nextLoad()
        val call = calls.newCall(Request.Builder().url(server.url("/never.ts")).build())
        val asking = thread { runCatching { call.execute().close() } }
        assertTrue(waitUntil { calls.unansweredForMs() != null })
        // Let go of, as a load that is replaced or stopped lets go of its requests.
        call.cancel()
        assertTrue("no longer waited for", waitUntil { calls.unansweredForMs() == null })
        asking.join(3_000)
    }

    @Test
    fun aSoundSegmentThatCameInLeavesThePicturesStuckRequestOpen() {
        calls.nextLoad()
        // The picture's request, made before Android moved to another network, hangs on the old one.
        ask("/never.ts")
        assertTrue(waitUntil { calls.openFromBefore(clock() + 1) })
        Thread.sleep(20)
        val moved = clock()
        // A separate sound track's segment, asked for after the move, comes in whole over the new
        // network. It used to let go of the move (f0f055d); the picture's request is still from before.
        ask("/quick.ts").join(3_000)
        assertTrue("the picture's request from before the move", calls.openFromBefore(moved))
        // Nothing still open had started a minute before the move.
        assertFalse(calls.openFromBefore(moved - 60_000))
    }

    @Test
    fun requestsMadeSinceAMomentOrEndedAreNotFromBeforeIt() {
        calls.nextLoad()
        ask("/quick.ts").join(3_000)
        // Read to the end: no longer open, however long ago it started.
        assertTrue(waitUntil { !calls.openFromBefore(clock() + 1) })
        val moved = clock()
        Thread.sleep(20)
        // Asked for after the move, and still open: an HLS channel's segment over the new network.
        ask("/never.ts")
        assertTrue(waitUntil { calls.openFromBefore(clock() + 1) })
        assertFalse(calls.openFromBefore(moved))
    }

    @Test
    fun aNewLoadLetsGoOfTheOldOnesOpenRequests() {
        calls.nextLoad()
        ask("/never.ts")
        assertTrue(waitUntil { calls.openFromBefore(clock() + 1) })
        // Connected again: the old load's requests are closed and no longer count.
        calls.closeOlder(calls.nextLoad())
        assertTrue(waitUntil { !calls.openFromBefore(clock() + 1) })
    }

    private companion object {
        const val HELD_MS = 1_500L
    }
}
