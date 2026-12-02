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

    /** What PlaylistFetcher does with a link that is not an account's. */
    private fun download(url: String): FetchResult =
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return FetchResult.Failure("HTTP ${response.code}", response.code)
            val playlist = M3uParser.parse(response.body!!.charStream().buffered())
            FetchResult.Success(playlist.entries, playlist.guideUrls)
        }
}
