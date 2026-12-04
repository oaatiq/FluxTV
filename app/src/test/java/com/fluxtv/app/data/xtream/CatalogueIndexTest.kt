package com.fluxtv.app.data.xtream

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class CatalogueIndexTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val library = XtreamLibrary { OkHttpClient() }
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var now = 1_700_000_000_000L
    private lateinit var store: CatalogueStore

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
                return answers[url.queryParameter("action")]?.invoke() ?: json("[]")
            }
        }
        server.start()
        store = CatalogueStore(folder.newFolder("catalogue")) { now }
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun login() = XtreamLogin.fromParts(server.url("/").toString(), USER, PASSWORD)!!

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun series(vararg names: String): String =
        names.mapIndexed { i, name -> """{"num":${i + 1},"name":"$name","series_id":"${100 + i}","category_id":"1"}""" }
            .joinToString(",", "[", "]")

    private fun <T> ok(result: LibraryResult<T>): T {
        assertTrue("expected a result, got $result", result is LibraryResult.Ok)
        return (result as LibraryResult.Ok).value
    }

    private fun build(kind: LibraryKind = LibraryKind.SERIES, previousSize: Int = 0) =
        store.buildIndex(library, login(), kind, previousSize = previousSize)

    // ---- building ----

    @Test
    fun readsTheWholeListOnceIntoAFile() {
        answers["get_series"] = {
            json(
                "﻿" + """[
                {"num":"2","name":"A Show (2019)","series_id":"77","cover":"http://img/s.jpg","rating":"7.4",
                 "last_modified":"1650000000","category_id":"20","category_ids":[20,21]},
                {"num":1,"name":"Adult","series_id":"78","is_adult":1,"category_id":"20"},
                {"num":3,"name":"Other","series_id":79,"rating_5based":4,"releaseDate":"2008-05-30","category_ids":[22]}
                ]"""
            )
        }
        val index = ok(build())
        assertNull("the whole catalogue, not a category", requests.single().requestUrl!!.queryParameter("category_id"))
        assertEquals("get_series", requests.single().requestUrl!!.queryParameter("action"))
        assertEquals(2, index.size)
        assertEquals(now, index.builtAtMs)
        val show = index.search("show")!!.single()
        assertEquals(LibraryItem(LibraryKind.SERIES, "77", "A Show (2019)", "http://img/s.jpg", "20", 7.4, 2019, null, 1_650_000_000L), show)
        val other = index.search("other")!!.single()
        assertEquals("22", other.categoryId)
        assertEquals(8.0, other.rating!!, 0.001)
        assertEquals(2008, other.year)
        assertTrue("adult ones are left out", index.search("adult")!!.isEmpty())
        // Only the index is left in the folder: nothing half-written.
        assertEquals(1, folder.root.resolve("catalogue").listFiles()!!.size)
    }

    @Test
    fun keepsAFilmsFileType() {
        answers["get_vod_streams"] = {
            json("""[{"num":1,"name":"Big Buck Bunny","stream_id":1001,"stream_icon":"http://img/b.jpg","container_extension":"mkv","added":"1600000000"}]""")
        }
        val film = ok(build(LibraryKind.MOVIES)).search("bunny")!!.single()
        assertEquals(LibraryKind.MOVIES, film.kind)
        assertEquals("mkv", film.extension)
        assertEquals(1_600_000_000L, film.addedSec)
        assertEquals("get_vod_streams", requests.single().requestUrl!!.queryParameter("action"))
    }

    @Test
    fun theIndexIsFoundAgainAfterARestart() {
        answers["get_series"] = { json(series("Lost", "Dark")) }
        ok(build())
        val again = CatalogueStore(folder.root.resolve("catalogue")) { now }.index(login(), LibraryKind.SERIES)
        assertNotNull(again)
        assertEquals(listOf("Dark"), again!!.search("dark")!!.map { it.name })
        assertNull("films have none yet", store.index(login(), LibraryKind.MOVIES))
        val otherAccount = XtreamLogin.fromParts(server.url("/").toString(), "someone", PASSWORD)!!
        assertNull("another account has none", store.index(otherAccount, LibraryKind.SERIES))
    }

    @Test
    fun aFileThatIsNotAnIndexIsIgnored() {
        answers["get_series"] = { json(series("Lost")) }
        val index = ok(build())
        index.file.writeText("not an index")
        assertNull(CatalogueIndex.open(index.file))
        assertNull(store.index(login(), LibraryKind.SERIES))
    }

    // ---- searching ----

    @Test
    fun searchIgnoresCaseAndAccents() {
        answers["get_series"] = { json(series("Amélie", "Alien", "AMELIE 2", "Pokémon", "Çà et là", "Straße")) }
        val index = ok(build())
        assertEquals(listOf("Amélie", "AMELIE 2"), index.search("  amelie ")!!.map { it.name })
        assertEquals(listOf("Amélie", "AMELIE 2"), index.search("AMÉLIE")!!.map { it.name })
        assertEquals(listOf("Pokémon"), index.search("pokemon")!!.map { it.name })
        assertEquals(listOf("Çà et là"), index.search("ca et la")!!.map { it.name })
        assertEquals(listOf("Straße"), index.search("straße")!!.map { it.name })
        assertEquals(emptyList<LibraryItem>(), index.search("   "))
        assertEquals(emptyList<LibraryItem>(), index.search("zzz"))
    }

    @Test
    fun findsWhatTheProviderSearchFinds() {
        val names = listOf("|FR| Breaking Bad", "|IT| La casa de papel", "Better Call Saul", "|MULTI| Squid Game", "Bad Sisters")
        answers["get_series"] = { json(series(*names.toTypedArray())) }
        val index = ok(build())
        for (query in listOf("bad", "a", "|fr|", "casa de", "saul", "squid game", "x")) {
            val fromProvider = ok(library.search(login(), LibraryKind.SERIES, query)).map { it.id }.toSet()
            assertEquals(query, fromProvider, index.search(query)!!.map { it.id }.toSet())
        }
    }

    @Test
    fun theTitleItselfFirstThenTitlesThatStartWithItThenWordsThenTheRest() {
        answers["get_series"] = {
            json(
                series(
                    "|FR| The Dark Knight",
                    "Godarkos",
                    "|IT| Darkwing Duck",
                    "|FR| Dark",
                    "Dark Matter",
                    "[MULTI] dark ",
                    "|4K| |DE| Dark - Staffel 1",
                    "Into the dark"
                )
            )
        }
        val index = ok(build())
        assertEquals(
            listOf(
                // The title itself, past its language tags, in the provider's order.
                "|FR| Dark", "[MULTI] dark",
                // Titles that start with it.
                "|IT| Darkwing Duck", "Dark Matter", "|4K| |DE| Dark - Staffel 1",
                // A word that starts with it.
                "|FR| The Dark Knight", "Into the dark",
                // Anywhere else.
                "Godarkos"
            ),
            index.search("dark")!!.map { it.name }
        )
        // A tag is searched like the rest of the name.
        assertEquals(listOf("|FR| The Dark Knight", "|FR| Dark"), index.search("|fr|")!!.map { it.name })
    }

    @Test
    fun atMostTheLimitEachSeriesOnce() {
        val names = List(40) { "Show ${it + 1}" }
        answers["get_series"] = {
            // The provider lists the first series twice (it is in two categories).
            json(names.mapIndexed { i, n -> """{"num":${i + 1},"name":"$n","series_id":"${i + 1}"}""" }
                .plus("""{"num":41,"name":"Show 1","series_id":"1"}""")
                .joinToString(",", "[", "]"))
        }
        val index = ok(build())
        assertEquals(41, index.size)
        assertEquals(listOf("Show 1", "Show 2", "Show 3"), index.search("show", limit = 3)!!.map { it.name })
        assertEquals(40, index.search("show", limit = 300)!!.size)
        assertEquals(40, index.search("show")!!.map { it.id }.toSet().size)
        assertEquals(listOf("Show 1", "Show 10"), index.search("show 1", limit = 2)!!.map { it.name })
        assertEquals(emptyList<LibraryItem>(), index.search("show", limit = 0))
    }

    @Test
    fun aNameTypedWithALetterWrongFindsTheCloseOnes() {
        answers["get_series"] = {
            json(series("|EN| The Crown", "The Crowded Room", "Crown Vic", "Harry Potter", "Dark", "Amélie", "The Office"))
        }
        val index = ok(build())
        assertEquals(emptyList<LibraryItem>(), index.search("the crownd"))
        // A letter too many, missing, changed, two swapped; the closest first.
        assertEquals(listOf("|EN| The Crown", "The Crowded Room"), index.searchClose("the crownd")!!.map { it.name })
        assertEquals(listOf("|EN| The Crown"), index.searchClose("the crwn")!!.map { it.name })
        assertEquals(listOf("Harry Potter"), index.searchClose("hary poter")!!.map { it.name })
        assertEquals(listOf("Harry Potter"), index.searchClose("harry pottre")!!.map { it.name })
        assertEquals(listOf("Amélie"), index.searchClose("AMELIA")!!.map { it.name })
        assertEquals(listOf("Dark"), index.searchClose("dork")!!.map { it.name })
        // The last word may still be being typed.
        assertEquals(listOf("Harry Potter"), index.searchClose("hary pot")!!.map { it.name })
        // Every word must be close to one of the name's.
        assertEquals(emptyList<LibraryItem>(), index.searchClose("the crownd jewels"))
        // Too far, or too short to tell a letter wrong from another word.
        assertEquals(emptyList<LibraryItem>(), index.searchClose("crumbs"))
        assertEquals(emptyList<LibraryItem>(), index.searchClose("dxyk"))
        // A number is never another one: "Dark 2" is not "Dark 3".
        assertEquals(emptyList<LibraryItem>(), index.searchClose("the crownd 2"))
        assertEquals(emptyList<LibraryItem>(), index.searchClose("drk"))
        assertEquals(emptyList<LibraryItem>(), index.searchClose("  "))
        assertEquals(emptyList<LibraryItem>(), index.searchClose("the crownd", limit = 0))
        assertEquals(emptyList<LibraryItem>(), index.searchClose("the crownd") { true })
    }

    @Test
    fun howManyLettersAWordHasWrong() {
        val distance = BoundedDistance(16)
        fun d(a: String, b: String, bound: Int = 2, asStart: Boolean = false): Int {
            val bytes = b.toByteArray()
            return distance.between(a.toByteArray(), bytes, 0, bytes.size, bound, asStart)
        }
        assertEquals(0, d("crown", "crown"))
        assertEquals(1, d("crownd", "crown"))
        assertEquals(1, d("crwn", "crown"))
        assertEquals(1, d("crawn", "crown"))
        assertEquals(1, d("corwn", "crown"))
        assertEquals(2, d("crownnd", "crown"))
        assertEquals(3, d("abcdef", "uvwxyz"))
        assertEquals(2, d("abcdef", "uvwxyz", bound = 1))
        assertEquals(0, d("pot", "potter", bound = 0, asStart = true))
        assertEquals(1, d("pot", "potter", bound = 0))
        assertEquals(1, d("poter", "potter", bound = 1, asStart = true))
        assertEquals(0, d("pott", "potter", bound = 1, asStart = true))
    }

    @Test
    fun aLargeCatalogueIsSearchedQuickly() {
        val count = 60_000
        val body = (1..count).joinToString(",", "[", "]") {
            """{"num":$it,"name":"|FR| Série numéro $it","series_id":"$it","cover":"http://provider.example:8080/images/$it.jpg","category_id":"${it % 50}"}"""
        }
        answers["get_series"] = { json(body) }
        val index = ok(build())
        assertEquals(count, index.size)
        val started = System.nanoTime()
        repeat(20) { assertEquals(300, index.search("serie")!!.size) }
        val ms = (System.nanoTime() - started) / 1_000_000 / 20
        assertTrue("a search took $ms ms", ms < 500)
        assertEquals(listOf("|FR| Série numéro 59999"), index.search("numero 59999")!!.map { it.name })
        // Names close to a mistyped one: every name is compared word by word, still in a moment.
        val closeStarted = System.nanoTime()
        repeat(5) { assertEquals(300, index.searchClose("serei numerro")!!.size) }
        val closeMs = (System.nanoTime() - closeStarted) / 1_000_000 / 5
        println("A search for close names in $count: $closeMs ms")
        assertTrue("a search for close names took $closeMs ms", closeMs < 1_000)
        assertEquals(listOf("|FR| Série numéro 59999"), index.searchClose("serie numerro 59999")!!.map { it.name })
        // Little of it is held: the folded names and two numbers each.
        assertTrue(index.file.length() < 12L * 1024 * 1024)
    }

    @Test
    fun everyFilmIsReadBackAsItWasWritten() {
        // Films of very different sizes, one larger than the writer's buffer, so that records start
        // anywhere in it: where each starts is counted without anything being written out first.
        val films = (1..3_000).map { n ->
            LibraryItem(
                kind = LibraryKind.MOVIES,
                id = "$n",
                name = "Film $n " + "é".repeat(if (n == 1_500) 40_000 else n % 97),
                posterUrl = if (n % 3 == 0) null else "http://provider.example/p/$n.jpg",
                categoryId = "${n % 7}",
                rating = if (n % 5 == 0) null else (n % 20) / 2.0,
                year = 1950 + n % 70,
                extension = "mkv",
                addedSec = 1_600_000_000L + n
            )
        }
        val target = File(folder.newFolder("written"), "movies.index")
        val index = CatalogueIndex.Writer(target, LibraryKind.MOVIES).use { writer ->
            films.forEachIndexed { i, film -> writer.add(film, num = i.toLong()) }
            writer.finish(now)
        }
        assertEquals(films.size, index.size)
        for (category in 0 until 7) {
            assertEquals(films.filter { it.categoryId == "$category" }, index.category("$category"))
        }
    }

    // ---- refreshing ----

    @Test
    fun aNewIndexTakesThePlaceOfTheOldOne() {
        answers["get_series"] = { json(series("Lost", "Dark")) }
        val first = ok(build())
        answers["get_series"] = { json(series("Dark", "Severance")) }
        now += 25 * 60 * 60 * 1000L
        val second = ok(build(previousSize = first.size))
        assertEquals(now, second.builtAtMs)
        assertFalse("the old one is gone", first.file.exists())
        val current = store.index(login(), LibraryKind.SERIES)!!
        assertEquals(second.file, current.file)
        assertEquals(listOf("Severance"), current.search("sever")!!.map { it.name })
        assertEquals(emptyList<LibraryItem>(), current.search("lost"))
    }

    @Test
    fun aFailedOrEmptyReadKeepsTheIndexThereWas() {
        answers["get_series"] = { json(series("Lost", "Dark")) }
        val first = ok(build())

        answers["get_series"] = { MockResponse().setResponseCode(503) }
        assertEquals(LibraryProblem.BUSY, (build(previousSize = first.size) as LibraryResult.Failed).problem)
        answers["get_series"] = { json("""[{"num":1,"name":"Lost","series_id":1}, {"name": """) }
        assertTrue(build(previousSize = first.size) is LibraryResult.Failed)
        answers["get_series"] = { json("[]") }
        assertTrue(build(previousSize = first.size) is LibraryResult.Failed)

        assertEquals(first.file, store.index(login(), LibraryKind.SERIES)!!.file)
        assertEquals(listOf(first.file.name), folder.root.resolve("catalogue").list()!!.toList())
        // An account that really has nothing gets an empty index.
        answers["get_series"] = { json("[]") }
        assertEquals(0, ok(build(previousSize = 0)).size)
    }

    @Test
    fun aBuildNoLongerWantedLeavesNothingBehind() {
        answers["get_series"] = { json(series("Lost")) }
        val calls = CallCanceller().apply { cancelAll() }
        assertTrue(store.buildIndex(library, login(), LibraryKind.SERIES, calls = calls) is LibraryResult.Failed)
        assertEquals(emptyList<String>(), folder.root.resolve("catalogue").list()!!.toList())
    }

    @Test
    fun tellsHowFarItHasGot() {
        answers["get_series"] = { json(series(*Array(600) { "Show $it" })) }
        val heard = ArrayList<Int>()
        ok(store.buildIndex(library, login(), LibraryKind.SERIES) { heard += it })
        assertEquals(listOf(250, 500), heard)
    }

    // ---- what a category holds ----

    @Test
    fun knowsWhatEachCategoryHolds() {
        answers["get_series"] = {
            json("""[
                {"num":3,"name":"Third","series_id":"3","category_id":"20"},
                {"num":1,"name":"First","series_id":"1","category_id":"21","category_ids":[21,20]},
                {"num":2,"name":"Second","series_id":"2","category_id":"22"},
                {"num":4,"name":"Fourth","series_id":"4","category_id":"20"}
                ]""")
        }
        val index = ok(build())
        assertTrue(index.knowsCategories)
        assertEquals(listOf("First", "Third", "Fourth"), index.category("20")!!.map { it.name })
        assertEquals(listOf("Second"), index.category("22")!!.map { it.name })
        assertEquals(emptyList<LibraryItem>(), index.category("99"))
        // And once opened again from the file, as after a restart.
        val again = CatalogueIndex.open(index.file)!!
        assertEquals(listOf("First", "Third", "Fourth"), again.category("20")!!.map { it.name })
        assertEquals(listOf("First"), again.category("21")!!.map { it.name })
    }

    @Test
    fun aLargeCategoryIsReadWholeAndInOrder() {
        // Every third series in category 7, the others in 8; given in reverse order of their numbers.
        answers["get_series"] = {
            json(
                (0 until 3000).reversed().joinToString(",", "[", "]") { i ->
                    """{"num":${i + 1},"name":"Show $i","series_id":"$i","category_id":"${if (i % 3 == 0) 7 else 8}","cover":"http://img/$i.jpg"}"""
                }
            )
        }
        val index = ok(build())
        val seven = index.category("7")!!
        assertEquals((0 until 3000 step 3).map { "Show $it" }, seven.map { it.name })
        assertEquals("http://img/2997.jpg", seven.last().posterUrl)
        assertEquals(2000, index.category("8")!!.size)
        // Searching still finds the right details, read from between the others.
        assertEquals(listOf("2998"), index.search("show 2998")!!.map { it.id })
    }

    @Test
    fun anIndexWrittenByTheVersionBeforeIsStillReadAndToBeWrittenAgain() {
        answers["get_series"] = {
            json("""[
                {"num":1,"name":"First","series_id":"1","category_id":"21","category_ids":[21,20]},
                {"num":2,"name":"Second","series_id":"2","category_id":"20"}
                ]""")
        }
        val index = ok(build())
        val file = index.file
        file.writeBytes(asVersion1(file.readBytes()))
        val old = CatalogueIndex.open(file)
        assertNotNull(old)
        assertFalse(old!!.knowsCategories)
        assertEquals(listOf("Second"), old.search("second")!!.map { it.name })
        assertEquals(listOf("First", "Second"), old.category("20")!!.map { it.name })
    }

    /**
     * [bytes] of an index as version 1 wrote it: no list of what each category holds, and a trailer
     * without its length.
     */
    private fun asVersion1(bytes: ByteArray): ByteArray {
        val trailer = java.nio.ByteBuffer.wrap(bytes, bytes.size - 32, 32)
        val builtAt = trailer.long
        val size = trailer.int
        val recordsEnd = trailer.long
        val namesLength = trailer.int
        val categoriesLength = trailer.int
        val categoriesStart = (recordsEnd + namesLength + 8L * size).toInt()
        assertEquals(bytes.size - 32, categoriesStart + categoriesLength)
        val out = java.nio.ByteBuffer.allocate(categoriesStart + 28)
        out.put(bytes, 0, categoriesStart)
        out.putInt(4, 1)
        out.putLong(builtAt).putInt(size).putLong(recordsEnd).putInt(namesLength).putInt(0x46584345)
        return out.array()
    }

    // ---- saved lists and pages ----

    @Test
    fun keepsCategoriesListsAndPages() {
        val account = login()
        val categories = listOf(LibraryCategory("1", "Action"), LibraryCategory("2", "Drama"))
        val items = listOf(
            LibraryItem(LibraryKind.MOVIES, "10", "Ten", "http://img/10.jpg", "1", 7.5, 2001, "mkv", 1_600_000_000L),
            LibraryItem(LibraryKind.MOVIES, "11", "Eleven", null, null, null, null, null, 0)
        )
        val details = SeriesDetails(
            "A Show", "Plot", null, null, null, "2015", 8.0, "http://img/s.jpg", null,
            listOf(Season(1, "Season 1", listOf(Episode("21", 1, 1, "Pilot", "mp4", null, 2580, null))))
        )
        assertNull(store.categories(account, LibraryKind.MOVIES))
        store.saveCategories(account, LibraryKind.MOVIES, categories)
        store.saveItems(account, LibraryKind.MOVIES, "1", items)
        store.saveSeries(account, "77", details)
        store.saveMovie(account, "10", MovieDetails("Ten", null, null, null, null, null, 5400, null, null, null, "mkv"))
        assertEquals(Saved(categories, now), store.categories(account, LibraryKind.MOVIES))
        assertNull("films and series apart", store.categories(account, LibraryKind.SERIES))
        assertEquals(items, store.items(account, LibraryKind.MOVIES, "1")!!.value)
        assertNull(store.items(account, LibraryKind.MOVIES, "2"))
        assertEquals(details, store.series(account, "77")!!.value)
        assertEquals(5400, store.movie(account, "10")!!.value.durationSec)
        // A category id that cannot be part of a file name as it is.
        store.saveItems(account, LibraryKind.MOVIES, "../x y", items.take(1))
        assertEquals(items.take(1), store.items(account, LibraryKind.MOVIES, "../x y")!!.value)

        store.forget(account)
        assertNull(store.series(account, "77"))
        assertNull(store.items(account, LibraryKind.MOVIES, "1"))
    }

    @Test
    fun aSavedFileCutShortIsAsGoodAsNone() {
        val account = login()
        store.saveSeries(account, "77", SeriesDetails("A Show", null, null, null, null, null, null, null, null, emptyList()))
        val file = folder.root.resolve("catalogue").listFiles()!!.single()
        file.writeBytes(file.readBytes().copyOf(file.length().toInt() - 3))
        assertNull(store.series(account, "77"))
    }

    @Test
    fun theOldestGoFirst() {
        // Files are dated by the file system.
        now = System.currentTimeMillis()
        val account = login()
        val dir = folder.root.resolve("catalogue")
        for (i in 1..5) {
            store.saveMovie(account, "$i", MovieDetails("Film $i", null, null, null, null, null, null, null, null, null, null))
            store.saveItems(account, LibraryKind.MOVIES, "$i", emptyList())
        }
        // Film 1 and category 1 used longest ago.
        for (f in dir.listFiles()!!) f.setLastModified(now - (10 - f.name.last().digitToInt()) * 60_000L)
        answers["get_series"] = { json(series("Lost")) }
        val index = ok(build())
        store.prune(maxPages = 2, maxLists = 3)
        assertNull(store.movie(account, "3"))
        assertNotNull(store.movie(account, "4"))
        assertNotNull(store.movie(account, "5"))
        assertNull(store.items(account, LibraryKind.MOVIES, "2"))
        assertNotNull(store.items(account, LibraryKind.MOVIES, "3"))
        assertTrue("the index stays", index.file.exists())

        // What was not used for a month goes, the index too.
        now += CatalogueStore.MAX_AGE_MS + 60_000
        store.prune()
        assertEquals(emptyList<File>(), dir.listFiles()!!.toList())
    }

    @Test
    fun seriesWithNoEpisodesAreKeptForEachAccount() {
        val account = login()
        assertEquals(emptySet<String>(), store.emptySeries(account))
        store.saveEmptySeries(account, setOf("101", "abc/def"))
        val again = CatalogueStore(folder.root.resolve("catalogue")) { now }
        assertEquals(setOf("101", "abc/def"), again.emptySeries(account))
        val otherAccount = XtreamLogin.fromParts(server.url("/").toString(), "someone", PASSWORD)!!
        assertEquals(emptySet<String>(), again.emptySeries(otherAccount))
        store.saveEmptySeries(account, emptySet())
        assertEquals(emptySet<String>(), store.emptySeries(account))
    }

    private companion object {
        const val USER = "viewer"
        const val PASSWORD = "s3cret"
    }
}
