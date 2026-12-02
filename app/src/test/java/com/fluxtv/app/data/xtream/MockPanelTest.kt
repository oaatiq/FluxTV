package com.fluxtv.app.data.xtream

import com.fluxtv.app.data.m3u.M3uParser
import com.fluxtv.app.data.remote.FetchResult
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Signs in to the pretend panel in tools/mock_xtream_server.py, which answers the way providers'
 * servers do. Skipped unless a panel is running and named in XTREAM_MOCK_URL:
 *
 *     python3 tools/mock_xtream_server.py --port 8080
 *     XTREAM_MOCK_URL=http://127.0.0.1:8080 ./gradlew :app:testDebugUnitTest --tests '*MockPanelTest' --rerun
 *
 * Panels started with --status Expired, with --status Banned and with --legacy-urls are tried too when
 * they are named in XTREAM_MOCK_EXPIRED_URL, XTREAM_MOCK_BANNED_URL and XTREAM_MOCK_LEGACY_URL. The
 * account is the panel's own, demo / demo.
 */
class MockPanelTest {

    private val http = OkHttpClient()
    private val client = XtreamClient { http }

    private fun panel(variable: String, password: String = "demo"): XtreamLogin {
        val url = System.getenv(variable)
        assumeTrue("$variable names no panel", !url.isNullOrBlank())
        return XtreamLogin.fromParts(url!!, "demo", password)!!
    }

    @Test
    fun signsIn() {
        val account = (client.signIn(panel("XTREAM_MOCK_URL")) as SignIn.Accepted).account
        assertEquals("Active", account.status)
        assertTrue(account.outputs.contains("ts"))
    }

    @Test
    fun theLiveChannelsAreTheOnesGetPhpLists() {
        val login = panel("XTREAM_MOCK_URL")
        val native = client.playlist(login, login.link()) { download(it) } as FetchResult.Success
        val m3u = download(login.link()) as FetchResult.Success
        val live = m3u.entries.filterNot { XtreamClient.isFilmOrEpisode(it.url, login.username) }
        assertTrue("the panel lists films or series too", live.size < m3u.entries.size)
        // Entry for entry: the same names, addresses, groups, logos and guide ids, so the same identities.
        assertEquals(live, native.entries)
        assertEquals(listOf(login.guideUrl()), native.guideUrls)
    }

    @Test
    fun theGuideIsTheAccountsXmltv() {
        val login = panel("XTREAM_MOCK_URL")
        http.newCall(Request.Builder().url(login.guideUrl()).build()).execute().use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body!!.string().contains("<tv"))
        }
    }

    @Test
    fun aWrongPasswordIsRefused() {
        val failure = client.playlist(panel("XTREAM_MOCK_URL", password = "wrong"), "unused") { error("get.php was asked for") }
        assertEquals(AccountProblem.WrongLogin, (failure as FetchResult.Failure).account)
    }

    @Test
    fun anExpiredAccountIsRefused() {
        assertTrue((client.signIn(panel("XTREAM_MOCK_EXPIRED_URL")) as SignIn.Refused).problem is AccountProblem.Ended)
    }

    @Test
    fun aBannedAccountIsRefused() {
        assertEquals(SignIn.Refused(AccountProblem.Stopped("Banned")), client.signIn(panel("XTREAM_MOCK_BANNED_URL")))
    }

    @Test
    fun withTheOldAddressesGetPhpWritesChannelsAreKnownByNameAndGroup() {
        // A panel whose get.php writes /user/password/id rather than /live/user/password/id.ts: the
        // addresses differ, so ChannelRepository knows each channel again by its name and group.
        val login = panel("XTREAM_MOCK_LEGACY_URL")
        val native = (client.playlist(login, login.link()) { download(it) } as FetchResult.Success).entries
        val live = (download(login.link()) as FetchResult.Success).entries.filterNot { XtreamClient.isFilmOrEpisode(it.url, login.username) }
        assertEquals(live.map { it.name to it.group }, native.map { it.name to it.group })
        assertNotEquals(live.map { it.url }, native.map { it.url })
    }

    @Test
    fun readsTheFilmsAndTheSeries() {
        val login = panel("XTREAM_MOCK_URL")
        val library = XtreamLibrary { http }
        fun <T> ok(result: LibraryResult<T>): T = (result as LibraryResult.Ok).value

        val animation = ok(library.categories(login, LibraryKind.MOVIES)).first { it.name == "Animation" }
        val films = ok(library.items(login, LibraryKind.MOVIES, animation.id))
        assertEquals(listOf("Big Buck Bunny", "Elephants Dream"), films.map { it.name })
        assertEquals(2008, films[0].year)
        val film = ok(library.movieDetails(login, films[0].id))
        assertEquals(596, film.durationSec)
        assertEquals("mp4", film.extension)
        assertEquals(listOf("Sintel"), ok(library.search(login, LibraryKind.MOVIES, "sint")).map { it.name })

        val shorts = ok(library.categories(login, LibraryKind.SERIES)).single()
        val series = ok(library.items(login, LibraryKind.SERIES, shorts.id)).single()
        val details = ok(library.seriesDetails(login, series.id))
        assertEquals(listOf(1, 2), details.seasons.map { it.number })
        assertEquals(listOf("Sintel", "Tears of Steel", "Big Buck Bunny, again"), details.seasons[1].episodes.map { it.title })

        // A film's and an episode's addresses are the panel's: it sends them on to the file.
        val noRedirects = http.newBuilder().followRedirects(false).build()
        for (url in listOf(login.movieUrl(films[0].id, film.extension), login.episodeUrl(details.seasons[0].episodes[0].id, "mp4"))) {
            noRedirects.newCall(Request.Builder().url(url).build()).execute().use { assertEquals(url, 302, it.code) }
        }
    }

    /** What PlaylistFetcher does with a link that is not an account's. */
    private fun download(url: String): FetchResult =
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return FetchResult.Failure("HTTP ${response.code}", response.code)
            val playlist = M3uParser.parse(response.body!!.charStream().buffered())
            FetchResult.Success(playlist.entries, playlist.guideUrls)
        }
}
