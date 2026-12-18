package com.fluxtv.app.data.xtream

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class XtreamLibraryTest {

    private lateinit var server: MockWebServer
    private val library = XtreamLibrary { OkHttpClient() }
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** The pretend panel's answer to each action. */
    private val answers = HashMap<String, () -> MockResponse>()

    @Before
    fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val url = request.requestUrl!!
                if (url.queryParameter("username") != USER || url.queryParameter("password") != PASSWORD) {
                    return json("""{"user_info":{"auth":0}}""")
                }
                if (url.encodedPath != "/player_api.php") return MockResponse().setResponseCode(404)
                return answers[url.queryParameter("action")]?.invoke() ?: json("[]")
            }
        }
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun login(password: String = PASSWORD) =
        XtreamLogin.fromParts(server.url("/").toString(), USER, password)!!

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun <T> ok(result: LibraryResult<T>): T {
        assertTrue("expected a result, got $result", result is LibraryResult.Ok)
        return (result as LibraryResult.Ok).value
    }

    private fun problem(result: LibraryResult<*>): LibraryProblem = (result as LibraryResult.Failed).problem

    // ---- categories ----

    @Test
    fun readsCategoriesSentAsAListOrAsAnObject() {
        answers["get_vod_categories"] = {
            json("""[{"category_id":"10","category_name":"Action"},{"category_id":11,"category_name":"Drama"}]""")
        }
        answers["get_series_categories"] = {
            json("""{"a":{"category_id":"20","category_name":"Kids"},"b":{"category_id":"21","category_name":"Crime"}}""")
        }
        assertEquals(
            listOf(LibraryCategory("10", "Action"), LibraryCategory("11", "Drama")),
            ok(library.categories(login(), LibraryKind.MOVIES))
        )
        assertEquals(
            listOf(LibraryCategory("20", "Kids"), LibraryCategory("21", "Crime")),
            ok(library.categories(login(), LibraryKind.SERIES))
        )
    }

    @Test
    fun saysWhyTheCatalogueCannotBeRead() {
        assertEquals(LibraryProblem.REFUSED, problem(library.categories(login("wrong"), LibraryKind.MOVIES)))
        answers["get_vod_categories"] = { MockResponse().setResponseCode(404) }
        assertEquals(LibraryProblem.NOT_OFFERED, problem(library.categories(login(), LibraryKind.MOVIES)))
        answers["get_vod_categories"] = { MockResponse().setBody("<html>Not here</html>") }
        assertEquals(LibraryProblem.NOT_OFFERED, problem(library.categories(login(), LibraryKind.MOVIES)))
        val gone = login()
        server.shutdown()
        assertEquals(LibraryProblem.UNREACHABLE, problem(library.categories(gone, LibraryKind.MOVIES)))
    }

    @Test
    fun aServerFailingForAMomentIsBusyNotOfferingNothing() {
        answers["get_vod_categories"] = { MockResponse().setResponseCode(503) }
        assertEquals(LibraryProblem.BUSY, problem(library.categories(login(), LibraryKind.MOVIES)))
        answers["get_vod_streams"] = { MockResponse().setResponseCode(502) }
        assertEquals(LibraryProblem.BUSY, problem(library.items(login(), LibraryKind.MOVIES, "1")))
        for (code in listOf(408, 429, 458, 500, 504, 509, 520, 522)) {
            assertEquals("HTTP $code", LibraryProblem.BUSY, XtreamLibrary.problemOf(code))
        }
        assertEquals(LibraryProblem.REFUSED, XtreamLibrary.problemOf(401))
        assertEquals(LibraryProblem.REFUSED, XtreamLibrary.problemOf(403))
        assertEquals(LibraryProblem.NOT_OFFERED, XtreamLibrary.problemOf(404))
        assertEquals(LibraryProblem.NOT_OFFERED, XtreamLibrary.problemOf(400))
    }

    // ---- lists ----

    @Test
    fun readsACategorysFilmsInThePanelsOrderWithoutAdultOnes() {
        answers["get_vod_streams"] = {
            json(
                "﻿" + """[
                {"num":"3","name":"Third (2019)","stream_id":"303","stream_icon":"http://img/3.jpg","rating":"7.4",
                 "added":"1700000000","category_id":"10","container_extension":"mkv"},
                {"num":1,"name":"First","stream_id":101,"stream_icon":"","rating":"","rating_5based":4,
                 "added":1600000000,"category_ids":[10],"container_extension":"mp4","releasedate":"2008-05-30"},
                {"num":2,"name":"Adult","stream_id":202,"is_adult":"1","category_id":"10"},
                {"num":4,"name":"","stream_id":404},
                {"num":5,"name":"No id"}
                ]"""
            )
        }
        val films = ok(library.items(login(), LibraryKind.MOVIES, "10"))
        assertEquals("10", requests.last().requestUrl!!.queryParameter("category_id"))
        assertEquals(listOf("First", "Third (2019)"), films.map { it.name })
        val first = films[0]
        assertEquals("101", first.id)
        assertNull(first.posterUrl)
        assertEquals(8.0, first.rating!!, 0.001)
        assertEquals(2008, first.year)
        assertEquals("mp4", first.extension)
        assertEquals("10", first.categoryId)
        val third = films[1]
        assertEquals(2019, third.year)
        assertEquals(7.4, third.rating!!, 0.001)
        assertEquals("mkv", third.extension)
        assertEquals(1_700_000_000L, third.addedSec)
    }

    @Test
    fun readsSeries() {
        answers["get_series"] = {
            json("""[{"num":1,"name":"A Show","series_id":"77","cover":"http://img/s.jpg","rating":"8",
                "releaseDate":"2015-01-01","last_modified":"1650000000","category_id":"20"}]""")
        }
        val series = ok(library.items(login(), LibraryKind.SERIES, "20")).single()
        assertEquals(LibraryKind.SERIES, series.kind)
        assertEquals("77", series.id)
        assertEquals("http://img/s.jpg", series.posterUrl)
        assertEquals(2015, series.year)
        assertNull(series.extension)
        assertEquals("get_series", requests.last().requestUrl!!.queryParameter("action"))
    }

    @Test
    fun anEmptyCategoryIsAnEmptyList() {
        answers["get_vod_streams"] = { json("{}") }
        assertEquals(emptyList<LibraryItem>(), ok(library.items(login(), LibraryKind.MOVIES, "10")))
        answers["get_vod_streams"] = { json("") }
        assertEquals(emptyList<LibraryItem>(), ok(library.items(login(), LibraryKind.MOVIES, "10")))
    }

    @Test
    fun aListThatIsNotJsonSaysSoWithoutQuotingIt() {
        answers["get_vod_streams"] = { json("""[{"name":"x","stream_id":1}, {"name": """) }
        val failed = library.items(login(), LibraryKind.MOVIES, "10") as LibraryResult.Failed
        assertEquals(LibraryProblem.NOT_OFFERED, failed.problem)
        assertTrue(PASSWORD !in failed.reason)
    }

    @Test
    fun aListSentAsAnObjectIsReadAsItArrivesLikeAList() {
        answers["get_vod_streams"] = {
            json(
                "\uFEFF" + """{"0":{"num":2,"name":"Second","stream_id":"202"},
                "1":{"num":1,"name":"First","stream_id":101},
                "2":{"num":3,"name":"Adult","stream_id":303,"is_adult":1},
                "3":"not a film"}"""
            )
        }
        assertEquals(listOf("First", "Second"), ok(library.items(login(), LibraryKind.MOVIES, "10")).map { it.name })

        // Its end is never read once a search has what it wants: read whole, it would not be JSON.
        answers["get_vod_streams"] = { json("""{"0":{"name":"Amélie","stream_id":1},"1":{"name":"Alien","stream_id":2},"2":{"name": """) }
        assertEquals(listOf("Amélie"), ok(library.search(login(), LibraryKind.MOVIES, "amelie", limit = 1)).map { it.name })
        val failed = library.search(login(), LibraryKind.MOVIES, "amelie") as LibraryResult.Failed
        assertEquals("read to its end, it is not", LibraryProblem.NOT_OFFERED, failed.problem)
        assertTrue(PASSWORD !in failed.reason)
    }

    @Test
    fun anAccountRefusedIsSaidSoForAListToo() {
        assertEquals(LibraryProblem.REFUSED, problem(library.items(login("wrong"), LibraryKind.MOVIES, "10")))
        answers["get_vod_streams"] = { json("""{"server_info":{"url":"provider.example"},"user_info":{"auth":"false"}}""") }
        assertEquals(LibraryProblem.REFUSED, problem(library.items(login(), LibraryKind.MOVIES, "10")))
        answers["get_vod_streams"] = { json("""{"server_info":{"url":"provider.example"},"user_info":{"auth":1}}""") }
        assertEquals("accepted, and nothing listed", emptyList<LibraryItem>(), ok(library.items(login(), LibraryKind.MOVIES, "10")))
    }

    @Test
    fun aListOrAPageTooLargeForTheMemoryFailsAsTooLarge() {
        answers["get_vod_streams"] = { json("""[{"name":"A","stream_id":1},{"name":"B","stream_id":2}]""") }
        val scanned = library.scanAll(login(), LibraryKind.MOVIES) { _, _, _ -> throw OutOfMemoryError("test") }
        assertEquals(LibraryProblem.TOO_LARGE, problem(scanned))
        answers["get_vod_streams"] = { json("""{"0":{"name":"A","stream_id":1}}""") }
        val scannedObject = library.scanAll(login(), LibraryKind.MOVIES) { _, _, _ -> throw OutOfMemoryError("test") }
        assertEquals(LibraryProblem.TOO_LARGE, problem(scannedObject))

        answers["get_series_info"] = { json("""{"info":{"name":"A Show"},"episodes":{}}""") }
        library.allocating = { step -> if (step == XtreamLibrary.READING_WHOLE) throw OutOfMemoryError("test") }
        assertEquals(LibraryProblem.TOO_LARGE, problem(library.seriesDetails(login(), "77")))
        library.allocating = {}
        assertEquals("A Show", ok(library.seriesDetails(login(), "77")).name)
    }

    // ---- search ----

    @Test
    fun searchesTheWholeCatalogueIgnoringCaseAndAccents() {
        answers["get_vod_streams"] = {
            json("""[{"name":"Amélie","stream_id":1},{"name":"Alien","stream_id":2},{"name":"AMELIE 2","stream_id":3}]""")
        }
        val found = ok(library.search(login(), LibraryKind.MOVIES, "  amelie "))
        assertEquals(listOf("Amélie", "AMELIE 2"), found.map { it.name })
        assertNull("the whole catalogue", requests.last().requestUrl!!.queryParameter("category_id"))
        assertEquals(listOf("Amélie"), ok(library.search(login(), LibraryKind.MOVIES, "amelie", limit = 1)).map { it.name })
        assertEquals(emptyList<LibraryItem>(), ok(library.search(login(), LibraryKind.MOVIES, "  ")))
    }

    @Test
    fun aFilmListedTwiceIsShownOnce() {
        // Panels repeat a film or series in every category it is in, and some send one row again.
        answers["get_vod_streams"] = {
            json("""[
                {"num":1,"name":"One","stream_id":1},
                {"num":2,"name":"Two","stream_id":2},
                {"num":3,"name":"One","stream_id":1},
                {"num":4,"name":"One again","stream_id":1}
                ]""")
        }
        answers["get_series"] = { json("""[{"num":1,"name":"A Show","series_id":5},{"name":"A Show","series_id":5}]""") }
        assertEquals(listOf("One", "Two"), ok(library.items(login(), LibraryKind.MOVIES, "10")).map { it.name })
        assertEquals(listOf("A Show"), ok(library.items(login(), LibraryKind.SERIES, "20")).map { it.name })
        // The search's limit counts distinct ones, not repeats.
        answers["get_vod_streams"] = {
            json("""[{"num":1,"name":"Amelie","stream_id":1},{"num":2,"name":"Amelie","stream_id":1}]""")
        }
        assertEquals(listOf("Amelie"), ok(library.search(login(), LibraryKind.MOVIES, "amelie")).map { it.name })
    }

    // ---- details ----

    @Test
    fun aSearchNoLongerWantedStopsReadingTheCatalogue() {
        // A catalogue that would take minutes to arrive, a little at a time.
        val film = """{"num":1,"name":"Nothing to find here","stream_id":1}"""
        val body = "[" + List(4_000) { film }.joinToString(",") + "]"
        answers["get_vod_streams"] = { json(body).throttleBody(2_048, 1, TimeUnit.SECONDS) }
        val calls = CallCanceller()
        val result = AtomicReference<LibraryResult<List<LibraryItem>>>()
        val search = thread { result.set(library.search(login(), LibraryKind.MOVIES, "amelie", calls = calls)) }
        // Once the provider has been asked, another search is typed.
        val deadline = System.currentTimeMillis() + 5_000
        while (requests.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        Thread.sleep(300)
        val cancelledAt = System.currentTimeMillis()
        calls.cancelAll()
        search.join(5_000)
        assertFalse("the search read on after it was cancelled", search.isAlive)
        assertTrue(System.currentTimeMillis() - cancelledAt < 3_000)
        assertTrue(result.get() is LibraryResult.Failed)
    }

    @Test
    fun aReadCancelledBeforeItStartsDoesNotGetAnAnswer() {
        val calls = CallCanceller().apply { cancelAll() }
        assertTrue(library.categories(login(), LibraryKind.MOVIES, calls = calls) is LibraryResult.Failed)
    }

    @Test
    fun readsAFilmsDetails() {
        answers["get_vod_info"] = {
            json("""{"info":{"name":"Big Buck Bunny","movie_image":"http://img/p.jpg","plot":"A rabbit.",
                "genre":"Animation","actors":"Bunny","director":"Sacha","releasedate":"2008-05-30",
                "duration":"00:09:56","rating":"6.4","backdrop_path":["http://img/b.jpg"]},
                "movie_data":{"stream_id":1001,"name":"Big Buck Bunny","container_extension":"mkv"}}""")
        }
        val film = ok(library.movieDetails(login(), "1001"))
        assertEquals("1001", requests.last().requestUrl!!.queryParameter("vod_id"))
        assertEquals("Big Buck Bunny", film.name)
        assertEquals("A rabbit.", film.plot)
        assertEquals("Bunny", film.cast)
        assertEquals(596, film.durationSec)
        assertEquals(6.4, film.rating!!, 0.001)
        assertEquals("http://img/b.jpg", film.backdropUrl)
        assertEquals("mkv", film.extension)
    }

    @Test
    fun aFilmWithoutDetailsStillHasItsFileType() {
        answers["get_vod_info"] = { json("""{"info":[],"movie_data":{"stream_id":"5","name":"Bare","container_extension":"avi"}}""") }
        val film = ok(library.movieDetails(login(), "5"))
        assertEquals("Bare", film.name)
        assertNull(film.plot)
        assertEquals("avi", film.extension)

        answers["get_vod_info"] = { json("[]") }
        assertEquals(LibraryProblem.NOT_FOUND, problem(library.movieDetails(login(), "6")))
    }

    @Test
    fun readsASeriesSeasonsAndEpisodesInOrder() {
        answers["get_series_info"] = {
            json("""{"seasons":[{"season_number":1,"name":"Pilot season"},{"season_number":3,"name":"Never aired"}],
                "info":{"name":"A Show","plot":"Things happen.","cover":"http://img/s.jpg","backdrop_path":"http://img/sb.jpg"},
                "episodes":{
                  "2":[{"id":"22","episode_num":"2","title":"Two Two","container_extension":"mkv","season":2,"info":[]},
                       {"id":"21","episode_num":1,"title":"Two One","container_extension":"mkv","season":"2",
                        "info":{"duration_secs":"2580","plot":"More."}}],
                  "1":[{"id":"11","episode_num":1,"title":"","container_extension":"mp4","info":{"name":"From info"}}]
                }}""")
        }
        val series = ok(library.seriesDetails(login(), "77"))
        assertEquals("77", requests.last().requestUrl!!.queryParameter("series_id"))
        assertEquals("A Show", series.name)
        assertEquals("http://img/sb.jpg", series.backdropUrl)
        assertEquals(listOf(1, 2), series.seasons.map { it.number })
        assertEquals("Pilot season", series.seasons[0].name)
        assertEquals("Season 2", series.seasons[1].name)
        assertEquals("From info", series.seasons[0].episodes.single().title)
        assertEquals(listOf("21", "22"), series.seasons[1].episodes.map { it.id })
        assertEquals(2580, series.seasons[1].episodes[0].durationSec)
        assertEquals("More.", series.seasons[1].episodes[0].plot)
    }

    @Test
    fun readsEpisodesSentAsListsOfSeasons() {
        answers["get_series_info"] = {
            json("""{"info":{"name":"Listed"},"episodes":[
                [{"id":"1","episode_num":1,"season":1,"title":"S1E1"}],
                [{"id":"2","episode_num":1,"season":2,"title":"S2E1"},{"id":"3","episode_num":2,"season":2,"title":"S2E2"}]
                ]}""")
        }
        val series = ok(library.seriesDetails(login(), "8"))
        assertEquals(listOf(1, 2), series.seasons.map { it.number })
        assertEquals(listOf("S2E1", "S2E2"), series.seasons[1].episodes.map { it.title })

        answers["get_series_info"] = { json("[]") }
        assertEquals(LibraryProblem.NOT_FOUND, problem(library.seriesDetails(login(), "9")))
    }

    @Test
    fun anEpisodeSentTwicePlaysOnce() {
        // A panel that repeats an episode across its season lists, and again in a flat list, must
        // not give a page two rows or one lazy-layout key twice.
        answers["get_series_info"] = {
            json("""{"info":{"name":"Repeated"},"episodes":{
                "1":[{"id":"11","episode_num":1,"season":1,"title":"Pilot"},{"id":"11","episode_num":1,"season":1,"title":"Pilot"}],
                "2":[{"id":"21","episode_num":1,"season":2,"title":"S2E1"},{"id":"21","episode_num":1,"season":2,"title":"S2E1"}]}}""")
        }
        val series = ok(library.seriesDetails(login(), "12"))
        assertEquals(listOf("Pilot"), series.seasons[0].episodes.map { it.title })
        assertEquals(listOf("S2E1"), series.seasons[1].episodes.map { it.title })

        answers["get_series_info"] = {
            json("""{"info":{"name":"Repeated flat"},"episodes":[
                {"id":"31","episode_num":1,"season":1,"title":"Flat one"},
                {"id":"31","episode_num":1,"season":1,"title":"Flat one"}]}""")
        }
        val flat = ok(library.seriesDetails(login(), "13"))
        assertEquals(listOf("Flat one"), flat.seasons.single().episodes.map { it.title })
    }

    // ---- addresses ----

    @Test
    fun filmsAndEpisodesHaveTheirOwnAddresses() {
        val account = XtreamLogin.fromParts("provider.example:8080", "user", "pass")!!
        assertEquals("http://provider.example:8080/movie/user/pass/1001.mkv", account.movieUrl("1001", "mkv"))
        assertEquals("http://provider.example:8080/series/user/pass/21.mp4", account.episodeUrl("21", null))
        assertEquals("http://provider.example:8080/movie/user/pass/5.mp4", account.movieUrl("5", "../x"))
        assertEquals("http://provider.example:8080/movie/user/pass/6.mkv", account.movieUrl("6", ".MKV"))
    }

    private companion object {
        const val USER = "viewer"
        const val PASSWORD = "s3cret"
    }
}
