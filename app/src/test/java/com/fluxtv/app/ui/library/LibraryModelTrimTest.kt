package com.fluxtv.app.ui.library

import com.fluxtv.app.data.library.WatchProgressStore
import com.fluxtv.app.data.xtream.CatalogueStore
import com.fluxtv.app.data.xtream.LibraryItem
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.XtreamLibrary
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.playback.NetworkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * The low-memory path ([LibraryModel.makeRoom]): a finished build keeps no catalogue in the
 * coordination map, trimming is not undone by a late result, and a search afterwards is served
 * from the index on the box.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryModelTrimTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer

    /** The pretend panel's answer to each action. */
    private val answers = HashMap<String, () -> MockResponse>()

    private lateinit var store: CatalogueStore
    private lateinit var scope: CoroutineScope
    private lateinit var model: LibraryModel

    @Before
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                if (url.queryParameter("username") != USER || url.queryParameter("password") != PASSWORD) {
                    return json("""{"user_info":{"auth":0}}""")
                }
                return answers[url.queryParameter("action")]?.invoke() ?: json("[]")
            }
        }
        server.start()
        store = CatalogueStore(folder.newFolder("catalogue")) { System.currentTimeMillis() }
        scope = CoroutineScope(Job() + Dispatchers.Default)
        model = LibraryModel(
            library = XtreamLibrary { OkHttpClient() },
            store = store,
            progress = WatchProgressStore(RuntimeEnvironment.getApplication(), Dispatchers.Unconfined),
            scope = scope,
            lowMemory = true,
            network = MutableStateFlow(NetworkStatus.AVAILABLE),
            networkReturns = MutableStateFlow(0),
            onScreen = MutableStateFlow(true),
            log = {}
        )
    }

    @After
    fun stop() {
        model.close()
        scope.cancel()
        server.shutdown()
    }

    private fun login() = XtreamLogin.fromParts(server.url("/").toString(), USER, PASSWORD)!!

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    /** [json] that takes [ms] to give its body: the build is watched while it runs. */
    private fun delayed(body: String, ms: Long) = json(body).setBodyDelay(ms, TimeUnit.MILLISECONDS)

    private fun series(vararg names: String): String =
        names.mapIndexed { i, name -> """{"num":${i + 1},"name":"$name","series_id":"${100 + i}","category_id":"1"}""" }
            .joinToString(",", "[", "]")

    private fun open(kind: LibraryKind = LibraryKind.SERIES) {
        model.open(login(), "playlist", kind, "FluxTV-Test")
    }

    private fun film() = LibraryItem(LibraryKind.MOVIES, "1", "A Film", null, "1", null, null, null, 0)

    /** Waits for real time (the reads go over the network to [server]) until [condition] holds. */
    private fun awaitBlocking(condition: () -> Boolean) {
        runBlocking {
            withTimeout(10_000) {
                while (!condition()) delay(10)
            }
        }
    }

    @Test
    fun aFinishedBuildLeavesTheCoordinationMap() {
        answers["get_series"] = { delayed(series("Lost", "Dark"), 300) }
        open()
        awaitBlocking { model.state.value.indexing.isNotEmpty() }
        awaitBlocking { model.pendingIndexBuilds() == 1 }
        awaitBlocking { model.pendingIndexBuilds() == 0 }
        assertTrue(model.hasIndex(LibraryKind.SERIES))
        assertEquals("only the job in flight is kept", 0, model.pendingIndexBuilds())
    }

    @Test
    fun aLateResultDoesNotPutTheCatalogueBackAfterTrimming() {
        answers["get_series"] = { delayed(series("Lost", "Dark"), 500) }
        open()
        awaitBlocking { model.state.value.indexing.isNotEmpty() }
        awaitBlocking { model.pendingIndexBuilds() == 1 }
        model.playMovie(film(), details = null, fromStart = true)
        assertFalse("the trim let the index go", model.hasIndex(LibraryKind.SERIES))
        awaitBlocking { model.pendingIndexBuilds() == 0 }
        assertFalse("a late build does not repopulate the indexes", model.hasIndex(LibraryKind.SERIES))
    }

    @Test
    fun aSearchAfterTrimmingIsServedFromTheBox() {
        answers["get_series"] = { json(series("Lost", "Dark")) }
        open()
        awaitBlocking { model.hasIndex(LibraryKind.SERIES) }
        model.playMovie(film(), details = null, fromStart = true)
        assertFalse("the trim let the index go", model.hasIndex(LibraryKind.SERIES))
        model.setQuery("lost")
        awaitBlocking {
            val results = model.state.value.results
            results is Load.Done && results.value.isNotEmpty()
        }
    }

    private companion object {
        const val USER = "user"
        const val PASSWORD = "pass"
    }
}
