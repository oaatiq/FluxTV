package com.fluxtv.app.data.xtream

import com.fluxtv.app.data.m3u.M3uParser
import com.fluxtv.app.data.remote.FetchResult
import com.fluxtv.app.data.remote.LoadProgress
import com.fluxtv.app.data.remote.LoadStep
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class XtreamClientTest {

    private lateinit var server: MockWebServer
    private val client = XtreamClient { OkHttpClient() }
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var m3uDownloads = 0

    /** What the pretend panel answers; each is made afresh for every request. */
    private var signIn: () -> MockResponse = { json(ACTIVE) }
    private var categories: () -> MockResponse = { json(CATEGORIES) }
    private var streams: () -> MockResponse = { json(STREAMS) }
    private var getPhp: () -> MockResponse = { MockResponse().setBody(m3uOf(CHANNELS + FILMS)) }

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
                return when (url.encodedPath) {
                    "/player_api.php" -> when (url.queryParameter("action")) {
                        null -> signIn()
                        "get_live_categories" -> categories()
                        "get_live_streams" -> streams()
                        else -> json("[]")
                    }
                    "/get.php" -> getPhp()
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private val base get() = server.url("/").toString().removeSuffix("/")
    private val login get() = XtreamLogin.fromParts(base, USER, PASSWORD)!!

    // ---- signing in ----

    @Test
    fun readsTheAccountHoweverThePanelWritesItsNumbers() {
        val account = (client.signIn(login, "FluxTV/test") as SignIn.Accepted).account
        assertEquals("Active", account.status)
        assertEquals(1_893_456_000_000L, account.expiresAtMs)
        assertFalse(account.trial)
        assertEquals(1, account.activeConnections)
        assertEquals(2, account.maxConnections)
        assertEquals(listOf("m3u8", "ts", "rtmp"), account.outputs)
        assertEquals("FluxTV/test", requests.single().getHeader("User-Agent"))

        signIn = {
            json(
                """{"user_info":{"auth":"1","status":"Active","exp_date":null,"is_trial":1,"active_cons":0,
                "max_connections":"0","allowed_output_formats":null},"server_info":{}}"""
            )
        }
        val other = (client.signIn(login) as SignIn.Accepted).account
        assertNull(other.expiresAtMs)
        assertTrue(other.trial)
        assertEquals(0, other.activeConnections)
        assertNull("0 is no limit", other.maxConnections)
        assertEquals(emptyList<String>(), other.outputs)
    }

    @Test
    fun aWrongPasswordIsSaidSo() {
        val wrong = XtreamLogin.fromParts(base, USER, "nope")!!
        assertEquals(SignIn.Refused(AccountProblem.WrongLogin), client.signIn(wrong))
    }

    @Test
    fun anAccountThatEndedOrWasStoppedIsRefused() {
        signIn = { json(EXPIRED) }
        assertEquals(SignIn.Refused(AccountProblem.Ended(1_700_000_000_000L)), client.signIn(login))
        signIn = { json(ACTIVE.replace("\"Active\"", "\"Banned\"")) }
        assertEquals(SignIn.Refused(AccountProblem.Stopped("Banned")), client.signIn(login))
        signIn = { json(ACTIVE.replace("\"Active\"", "\"Disabled\"")) }
        assertEquals(SignIn.Refused(AccountProblem.Stopped("Disabled")), client.signIn(login))
    }

    @Test
    fun aServerWithoutThePlayerInterfaceIsToldApart() {
        signIn = { MockResponse().setResponseCode(404) }
        assertEquals(SignIn.NoInterface("HTTP 404", 404), client.signIn(login))
        signIn = { MockResponse().setBody("<html><body>It works!</body></html>") }
        assertTrue(client.signIn(login) is SignIn.NoInterface)
        signIn = { json("""{"error":"no"}""") }
        assertTrue(client.signIn(login) is SignIn.NoInterface)
    }

    @Test
    fun aServerThatIsNotThereIsUnreachable() {
        val gone = login
        server.shutdown()
        assertTrue(client.signIn(gone) is SignIn.Unreachable)
    }

    @Test
    fun aByteOrderMarkBeforeTheJsonIsSkipped() {
        signIn = { json("﻿" + ACTIVE) }
        assertTrue(client.signIn(login) is SignIn.Accepted)
        streams = { MockResponse().setBody(Buffer().write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())).writeUtf8(STREAMS)) }
        assertEquals(6, (client.liveChannels(login, "ts") as LiveList.Channels).entries.size)
    }

    // ---- the channels ----

    @Test
    fun theChannelsAreTheOnesGetPhpLists() {
        val native = (client.liveChannels(login, "ts") as LiveList.Channels).entries
        val fromM3u = M3uParser.parse(m3uOf(CHANNELS).reader().buffered()).entries
        assertEquals(fromM3u, native)
    }

    @Test
    fun channelsAreInThePanelsOrderWithoutAdultOnes() {
        val live = client.liveChannels(login, "m3u8") as LiveList.Channels
        assertEquals(7, live.listed)
        assertEquals(CHANNELS.map { it.name.trim().ifEmpty { "$base/live/$USER/$PASSWORD/${it.id}.m3u8" } }, live.entries.map { it.name })
        assertEquals("$base/live/$USER/$PASSWORD/101.m3u8", live.entries.first().url)
        assertFalse(live.entries.any { it.name == "Adults only" })
    }

    @Test
    fun aChannelListThatIsNotJsonIsNoInterface() {
        streams = { MockResponse().setBody("<html>Forbidden</html>") }
        assertTrue(client.liveChannels(login, "ts") is LiveList.NoInterface)
        streams = { json("""{"user_info":{"auth":0}}""") }
        assertTrue(client.liveChannels(login, "ts") is LiveList.NoInterface)
        streams = { MockResponse().setResponseCode(500) }
        assertEquals(LiveList.NoInterface("HTTP 500", 500), client.liveChannels(login, "ts"))
    }

    @Test
    fun categoriesMayComeAsAnObject() {
        categories = { json("""{"0":{"category_id":"1","category_name":"UK"},"3":{"category_id":2,"category_name":"Sports"}}""") }
        val groups = (client.liveChannels(login, "ts") as LiveList.Channels).entries.map { it.group }
        assertEquals(listOf("UK", "Sports", "Sports", "UK", "UK", null), groups)
    }

    // ---- the playlist, and get.php when the interface fails ----

    @Test
    fun theAccountsPlaylistHasItsLiveChannelsAndItsGuide() {
        val result = playlist() as FetchResult.Success
        assertEquals(6, result.entries.size)
        assertEquals(listOf("$base/xmltv.php?username=$USER&password=$PASSWORD"), result.guideUrls)
        assertEquals(0, m3uDownloads)
        // The account may use both: the link asks for MPEG-TS.
        assertTrue(result.entries.all { it.url.endsWith(".ts") })
    }

    @Test
    fun channelsComeInAFormatTheAccountMayUse() {
        signIn = { json(ACTIVE.replace("\"m3u8\",\"ts\",\"rtmp\"", "\"m3u8\"")) }
        assertTrue((playlist() as FetchResult.Success).entries.all { it.url.endsWith(".m3u8") })
    }

    @Test
    fun withoutAnInterfaceGetPhpIsReadWithoutFilmsAndSeries() {
        signIn = { MockResponse().setResponseCode(404) }
        val result = playlist() as FetchResult.Success
        assertEquals(1, m3uDownloads)
        assertEquals(CHANNELS.size, result.entries.size)
        assertFalse(result.entries.any { "/movie/" in it.url || "/series/" in it.url })
        // The account's own guide, as get.php names none.
        assertEquals(listOf("$base/xmltv.php?username=$USER&password=$PASSWORD"), result.guideUrls)
    }

    @Test
    fun aBrokenOrEmptyChannelListFallsBackToGetPhp() {
        streams = { MockResponse().setResponseCode(503) }
        assertEquals(CHANNELS.size, (playlist() as FetchResult.Success).entries.size)
        streams = { json("[]") }
        assertEquals(CHANNELS.size, (playlist() as FetchResult.Success).entries.size)
        assertEquals(2, m3uDownloads)
    }

    @Test
    fun getPhpWithOnlyFilmsHasNoLiveChannels() {
        signIn = { MockResponse().setResponseCode(404) }
        getPhp = { MockResponse().setBody(m3uOf(FILMS)) }
        assertEquals(AccountProblem.NoLiveChannels, (playlist() as FetchResult.Failure).account)
    }

    @Test
    fun whenGetPhpFailsTooItsErrorIsTheOneReported() {
        signIn = { MockResponse().setResponseCode(404) }
        getPhp = { MockResponse().setResponseCode(403) }
        val failure = playlist() as FetchResult.Failure
        assertEquals(403, failure.httpCode)
        assertNull(failure.account)
    }

    @Test
    fun aRefusedAccountIsNotAskedForGetPhp() {
        val wrong = XtreamLogin.fromParts(base, USER, "nope")!!
        val failure = client.playlist(wrong, wrong.link(), "FluxTV/test") { m3uDownloads++; FetchResult.Success(emptyList(), emptyList()) }
        assertEquals(AccountProblem.WrongLogin, (failure as FetchResult.Failure).account)
        signIn = { json(EXPIRED) }
        assertEquals(AccountProblem.Ended(1_700_000_000_000L), (playlist() as FetchResult.Failure).account)
        assertEquals(0, m3uDownloads)
    }

    @Test
    fun anEndDateStillToComeIsNotGivenAsTheDayItEnded() {
        // Expired, says the panel, though its end date (2030) has not come: ended by hand, or the TV's
        // clock is wrong. Settings says it has ended, without "on 1 January 2030".
        signIn = { json(ACTIVE.replace("\"Active\"", "\"Expired\"")) }
        assertEquals(SignIn.Refused(AccountProblem.Ended(null)), client.signIn(login))
    }

    @Test
    fun anUnreachableServerIsNotAskedTwice() {
        val gone = login
        server.shutdown()
        val failure = client.playlist(gone, gone.link(), "FluxTV/test") { m3uDownloads++; FetchResult.Failure("x") }
        assertEquals(AccountProblem.Unreachable, (failure as FetchResult.Failure).account)
        assertEquals(0, m3uDownloads)
    }

    @Test
    fun onlyAdultChannelsIsNoLiveChannels() {
        streams = { json("""[{"num":1,"name":"A","stream_id":1,"is_adult":"1","category_id":"1"}]""") }
        assertEquals(AccountProblem.NoLiveChannels, (playlist() as FetchResult.Failure).account)
    }

    @Test
    fun aChannelListWithNoUsableStreamIdsFallsBackToGetPhp() {
        // The panel listed channels but gave no stream id for any of them: malformed rows, not an
        // adults-only account, so get.php still gets its chance (MTV-021).
        streams = { json("""[{"num":1,"name":"A","is_adult":"0","category_id":"1"},{"num":2,"name":"B","category_id":"1"}]""") }
        val success = playlist() as FetchResult.Success
        assertEquals(CHANNELS.size, success.entries.size)
        assertEquals(1, m3uDownloads)
    }

    @Test
    fun mixedValidAndBrokenRowsKeepTheValidChannels() {
        streams = { json("""[{"num":1,"name":"Broken","is_adult":"0"},{"num":2,"name":"Good","stream_id":101,"is_adult":"0"}]""") }
        val success = playlist() as FetchResult.Success
        assertEquals(listOf("$base/live/$USER/$PASSWORD/101.ts"), success.entries.map { it.url })
        assertEquals(0, m3uDownloads)
    }

    // ---- small rules ----

    @Test
    fun picksAFormatTheAccountMayUse() {
        assertEquals("ts", XtreamClient.streamExtension(null, emptyList()))
        assertEquals("m3u8", XtreamClient.streamExtension("m3u8", emptyList()))
        assertEquals("m3u8", XtreamClient.streamExtension("m3u8", listOf("m3u8", "ts")))
        assertEquals("ts", XtreamClient.streamExtension(null, listOf("m3u8", "ts", "rtmp")))
        assertEquals("ts", XtreamClient.streamExtension("m3u8", listOf("ts")))
        assertEquals("m3u8", XtreamClient.streamExtension("ts", listOf("m3u8", "rtmp")))
        assertEquals("m3u8", XtreamClient.streamExtension(null, listOf("hls")))
    }

    @Test
    fun theIdentityNameIsWhatFollowsTheLastComma() {
        assertNull(XtreamClient.idNameOf("BBC One"))
        assertEquals("HD", XtreamClient.idNameOf("Sport 1, HD"))
        assertNull(XtreamClient.idNameOf("Sport 1,"))
    }

    @Test
    fun filmsAndEpisodesAreToldFromChannels() {
        assertTrue(XtreamClient.isFilmOrEpisode("http://p.example/movie/anna/pw/12.mp4", "anna"))
        assertTrue(XtreamClient.isFilmOrEpisode("http://p.example/series/anna/pw/12.mkv", "anna"))
        assertFalse(XtreamClient.isFilmOrEpisode("http://p.example/live/anna/pw/12.ts", "anna"))
        assertFalse(XtreamClient.isFilmOrEpisode("http://cdn.example/movie/trailer.m3u8", "anna"))
    }

    // ---- what a screen is told while it waits ----

    @Test
    fun aLoadSaysItSignsInGetsTheCategoriesAndCountsTheChannels() {
        val steps = ArrayList<LoadStep>()
        // Every count, not seven a second, to see each one.
        val progress = LoadProgress({ steps += it }, intervalMs = 0)
        val result = client.playlist(login, login.link(), "FluxTV/test", progress) { download(it) } as FetchResult.Success
        assertEquals(6, result.entries.size)
        assertEquals(
            listOf(LoadStep.SigningIn, LoadStep.Categories) + (0..6).map { LoadStep.Channels(it) },
            steps
        )
    }

    @Test
    fun aRefusedAccountStopsAtSigningIn() {
        val steps = ArrayList<LoadStep>()
        val wrong = XtreamLogin.fromParts(base, USER, "nope")!!
        client.playlist(wrong, wrong.link(), "FluxTV/test", LoadProgress({ steps += it })) { error("get.php was asked for") }
        assertEquals(listOf(LoadStep.SigningIn), steps)
    }

    // ---- a player_api.php address pasted as the playlist (MTV-011) ----

    @Test
    fun aPastedPlayerApiLinkFallsBackToGetPhpNotToItself() {
        // A player_api.php answer is JSON, which is no playlist: the fallback must read the
        // account's get.php instead.
        val api = "$base/player_api.php?username=$USER&password=$PASSWORD"
        signIn = { MockResponse().setResponseCode(404) }
        val result = client.playlist(login, api, "FluxTV/test") { download(it) } as FetchResult.Success
        assertEquals(1, m3uDownloads)
        assertEquals(CHANNELS.size, result.entries.size)
        assertEquals(requestUrlsOf("/get.php"), listOf("$base/get.php?username=$USER&password=$PASSWORD&type=m3u_plus&output=ts"))
    }

    @Test
    fun aGetPhpPlaylistFallsBackToTheLinkItWasGiven() {
        signIn = { MockResponse().setResponseCode(404) }
        val result = playlist() as FetchResult.Success
        assertEquals(1, m3uDownloads)
        assertEquals(login.link(), requests.filter { it.requestUrl!!.encodedPath == "/get.php" }.single().requestUrl!!.toString())
        assertEquals(CHANNELS.size, result.entries.size)
    }

    @Test
    fun aPastedPlayerApiLinkWithAnOutputKeepsTheFormatTheLinkAskedFor() {
        // The fallback playlist is asked for in the format the pasted address names.
        val api = "$base/player_api.php?username=$USER&password=$PASSWORD&output=hls"
        val login = XtreamLogin.fromLink(api)!!
        signIn = { MockResponse().setResponseCode(404) }
        client.playlist(login, api, "FluxTV/test") { download(it) }
        val asked = requests.filter { it.requestUrl!!.encodedPath == "/get.php" }.single().requestUrl!!
        assertEquals("m3u8", asked.queryParameter("output"))
        assertEquals(login.link(), asked.toString())
    }

    @Test
    fun aRefusedOrUnreachableAccountWithAPastedApiLinkIsNotAskedForGetPhp() {
        val api = "$base/player_api.php?username=$USER&password=$PASSWORD"
        val wrong = XtreamLogin.fromParts(base, USER, "nope")!!
        val failure = client.playlist(wrong, api, "FluxTV/test") { m3uDownloads++; FetchResult.Success(emptyList(), emptyList()) }
        assertEquals(AccountProblem.WrongLogin, (failure as FetchResult.Failure).account)
        val gone = login
        server.shutdown()
        val unreachable = client.playlist(gone, api, "FluxTV/test") { m3uDownloads++; FetchResult.Failure("x") }
        assertEquals(AccountProblem.Unreachable, (unreachable as FetchResult.Failure).account)
        assertEquals("no get.php download on refusal or unreachability", 0, m3uDownloads)
    }

    // ---- helpers ----

    private fun playlist(): FetchResult = client.playlist(login, login.link(), "FluxTV/test") { download(it) }

    private fun requestUrlsOf(path: String): List<String> =
        requests.filter { it.requestUrl!!.encodedPath == path }.map { it.requestUrl!!.toString() }

    /** What PlaylistFetcher does with a link that is not an account's. */
    private fun download(url: String): FetchResult {
        m3uDownloads++
        OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return FetchResult.Failure("HTTP ${response.code}", response.code)
            val playlist = M3uParser.parse(response.body!!.charStream().buffered())
            return FetchResult.Success(playlist.entries, playlist.guideUrls)
        }
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private class Item(
        val id: Int,
        val num: Int,
        val name: String,
        val category: String?,
        val epg: String? = null,
        val icon: String? = null,
        val adult: Boolean = false,
        val kind: String = "live"
    )

    /** The panel's get.php, written the way Xtream Codes writes it. */
    private fun m3uOf(items: List<Item>): String = buildString {
        append("#EXTM3U\n")
        for (item in items.filter { !it.adult }.sortedBy { it.num }) {
            append("#EXTINF:-1 tvg-id=\"${item.epg.orEmpty()}\" tvg-name=\"${item.name}\" tvg-logo=\"${item.icon.orEmpty()}\" ")
            append("group-title=\"${item.category.orEmpty()}\",${item.name}\n")
            val ext = if (item.kind == "live") "ts" else "mp4"
            append("$base/${item.kind}/$USER/$PASSWORD/${item.id}.$ext\n")
        }
    }

    private companion object {
        const val USER = "anna"
        const val PASSWORD = "s3cret"

        const val ACTIVE = """{"user_info":{"username":"anna","password":"s3cret","message":"","auth":1,
            "status":"Active","exp_date":"1893456000","is_trial":"0","active_cons":"1","created_at":"1700000000",
            "max_connections":"2","allowed_output_formats":["m3u8","ts","rtmp"]},
            "server_info":{"url":"provider.example","port":"8080","https_port":"8443","server_protocol":"http",
            "rtmp_port":"8880","timezone":"UTC","timestamp_now":1764000000,"time_now":"2025-11-24 16:00:00"}}"""

        /** The same account, which ended on 14 November 2023. */
        val EXPIRED = ACTIVE.replace("\"Active\"", "\"Expired\"").replace("\"exp_date\":\"1893456000\"", "\"exp_date\":\"1700000000\"")

        const val CATEGORIES = """[{"category_id":"1","category_name":"UK","parent_id":0},
            {"category_id":"2","category_name":"Sports","parent_id":0}]"""

        // Listed out of order: the panel's numbers give the order, and get.php is written in it.
        val CHANNELS = listOf(
            Item(101, 1, "BBC One HD", "UK", epg = "bbc1.uk", icon = "http://logos.example/bbc1.png"),
            Item(102, 2, "Sport 1, HD", "Sports"),
            Item(103, 3, "Sport 1, SD", "Sports"),
            Item(104, 4, "News 24", "UK", epg = "news.uk", icon = "http://logos.example/news.png"),
            Item(105, 5, "  News 24 SD  ", "UK", epg = "news.uk", icon = "http://logos.example/news.png"),
            Item(106, 7, "", null)
        )
        val ADULT = Item(107, 6, "Adults only", "Sports", adult = true)
        val FILMS = listOf(
            Item(9001, 8, "A film", "Films", kind = "movie"),
            Item(9002, 9, "Episode 1", "Series", kind = "series")
        )

        // Ids and numbers come as numbers and as text, categories both ways, and one names none.
        const val STREAMS = """[
            {"num":2,"name":"Sport 1, HD","stream_type":"live","stream_id":"102","stream_icon":"","epg_channel_id":null,"added":"1700000000","is_adult":"0","category_id":"2","category_ids":[2],"custom_sid":"","tv_archive":0,"direct_source":"","tv_archive_duration":0},
            {"num":1,"name":"BBC One HD","stream_type":"live","stream_id":101,"stream_icon":"http://logos.example/bbc1.png","epg_channel_id":"bbc1.uk","is_adult":0,"category_id":"1"},
            {"num":"3","name":"Sport 1, SD","stream_type":"live","stream_id":103.0,"stream_icon":null,"epg_channel_id":"","is_adult":"0","category_id":2},
            {"num":6,"name":"Adults only","stream_type":"live","stream_id":107,"is_adult":"1","category_id":"2"},
            {"num":4,"name":"News 24","stream_type":"live","stream_id":104,"stream_icon":"http://logos.example/news.png","epg_channel_id":"news.uk","is_adult":"0","category_id":null,"category_ids":[1]},
            {"num":5,"name":"  News 24 SD  ","stream_type":"live","stream_id":105,"stream_icon":"http://logos.example/news.png","epg_channel_id":"news.uk","is_adult":"0","category_id":"1"},
            {"num":7,"name":"","stream_type":"live","stream_id":106,"is_adult":"0"}
        ]"""
    }
}
