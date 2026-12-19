package com.fluxtv.app.ui.library

import com.fluxtv.app.data.library.WatchProgressStore
import com.fluxtv.app.data.xtream.CatalogueStore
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
 * The prefetch after a first sign-in ([LibraryModel.prefetchAll]): both kinds' categories are kept on
 * the box without a grid open (nothing on screen, no build said on it), a later [LibraryModel.open]
 * shows them at once and from the provider, and an account in use takes precedence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryModelPrefetchTest {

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

    /** [json] that takes [ms] to give its body: the prefetch is waited for while it runs. */
    private fun delayed(body: String, ms: Long) = json(body).setBodyDelay(ms, TimeUnit.MILLISECONDS)

    private fun awaitBlocking(condition: () -> Boolean) {
        runBlocking {
            withTimeout(10_000) {
                while (!condition()) delay(10)
            }
        }
    }

    @Test
    fun categoriesLandOnTheBoxWithoutTheGridOpen() {
        answers["get_vod_categories"] = { json("""[{"category_id":"1","category_name":"Films"}]""") }
        answers["get_series_categories"] = { delayed("""[{"category_id":"2","category_name":"Drama"}]""", 200) }
        model.prefetchAll(login(), "playlist", "FluxTV-Test")
        awaitBlocking { store.categories(login(), LibraryKind.MOVIES) != null }
        awaitBlocking { store.categories(login(), LibraryKind.SERIES) != null }
        assertEquals(
            listOf("Films"),
            store.categories(login(), LibraryKind.MOVIES)!!.value.map { it.name }
        )
        assertEquals(
            listOf("Drama"),
            store.categories(login(), LibraryKind.SERIES)!!.value.map { it.name }
        )
        // Nothing on screen: the grid was never opened, so no build is said on it.
        assertTrue(model.state.value.categories is Load.Loading)
        assertTrue(model.state.value.items is Load.Loading)
        assertTrue(model.state.value.indexing.isEmpty())
    }

    @Test
    fun openingAfterwardsShowsThePrefetchedCategories() {
        answers["get_vod_categories"] = { json("""[{"category_id":"1","category_name":"Films"}]""") }
        answers["get_series_categories"] = { json("""[{"category_id":"2","category_name":"Drama"}]""") }
        model.prefetchAll(login(), "playlist", "FluxTV-Test")
        awaitBlocking { store.categories(login(), LibraryKind.MOVIES) != null }
        awaitBlocking { store.categories(login(), LibraryKind.SERIES) != null }
        model.open(login(), "playlist", LibraryKind.MOVIES, "FluxTV-Test")
        awaitBlocking {
            val categories = model.state.value.categories
            categories is Load.Done && categories.value.map { it.name } == listOf("Films")
        }
    }

    @Test
    fun anAccountInUseTakesPrecedence() {
        answers["get_vod_categories"] = { delayed("""[{"category_id":"1","category_name":"Slow"}]""", 5_000) }
        model.prefetchAll(login(), "playlist", "FluxTV-Test")
        model.open(login(), "playlist", LibraryKind.MOVIES, "FluxTV-Test")
        awaitBlocking { model.state.value.playlistId == "playlist" }
        // The prefetch stood down; the grid's own read shows the categories.
        answers["get_vod_categories"] = { json("""[{"category_id":"1","category_name":"Films"}]""") }
        awaitBlocking {
            val categories = model.state.value.categories
            categories is Load.Done
        }
    }

    private companion object {
        const val USER = "user"
        const val PASSWORD = "pass"
    }
}
