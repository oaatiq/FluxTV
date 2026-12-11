package com.fluxtv.app.ui

import com.fluxtv.app.AppName
import com.fluxtv.app.data.repository.RefreshOutcome
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.XtreamAccount
import com.fluxtv.app.data.xtream.XtreamClient
import com.fluxtv.app.playback.ErrorMapper
import com.fluxtv.app.playback.PlaybackProblem
import com.fluxtv.app.playback.PlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Settings, the phone page and the refusal screen say about an account with a provider. */
class AccountsTest {

    @Test
    fun aLinkThatIsNotAWebAddressIsTurnedDownAtOnce() {
        val problem = "That is not a playlist link: a playlist link starts with http:// or https://."
        assertEquals(problem, linkProblem("not a link", "url", fromPhone = false))
        assertEquals(problem, linkProblem("provider.example/get.php?username=a&password=b", "url", fromPhone = false))
        assertEquals(problem, linkProblem("not a link", "url", fromPhone = true))
        assertEquals(null, linkProblem("http://provider.example/list.m3u", "url", fromPhone = false))
        assertEquals(null, linkProblem("HTTPS://provider.example/list.m3u", "url", fromPhone = true))
    }

    @Test
    fun aFileOnThisDeviceIsAPlaylistButNotFromAnotherPhone() {
        assertEquals(null, linkProblem("Download/list.m3u", "file", fromPhone = false))
        assertEquals(null, linkProblem("/sdcard/Download/list.m3u", "url", fromPhone = false))
        assertEquals(null, linkProblem("file:///sdcard/list.m3u", "url", fromPhone = false))
        assertEquals(null, linkProblem("content://downloads/1", "url", fromPhone = false))
        assertTrue(linkProblem("/sdcard/Download/list.m3u", "url", fromPhone = true) != null)
    }

    private val march2027 = 1_804_852_800_000L // 12 March 2027, at noon (UTC)

    private fun account(
        status: String = "Active",
        expires: Long? = march2027,
        trial: Boolean = false,
        active: Int? = 1,
        max: Int? = 2
    ) = XtreamAccount(status, expires, trial, active, max, listOf("ts"))

    @Test
    fun anActiveAccountSaysUntilWhenAndOnHowManyScreens() {
        val text = accountText(account())
        assertTrue(text, text.startsWith("Subscription active until "))
        assertTrue(text, text.contains("2027"))
        assertTrue(text, text.endsWith(" Up to 2 screens at once (1 in use now)."))
    }

    @Test
    fun itSaysWhenThereIsNoEndOrOnlyOneScreen() {
        assertEquals("Subscription active, with no end date. One screen at a time.", accountText(account(expires = null, active = null, max = 1)))
        assertEquals("Subscription active, with no end date.", accountText(account(expires = null, max = null)))
        assertTrue(accountText(account(trial = true)).startsWith("Trial subscription active until "))
    }

    @Test
    fun aStatusFluxTvDoesNotKnowIsTheProvidersOwnWord() {
        assertTrue(accountText(account(status = "Pending")).startsWith("The provider says this account is “Pending”."))
    }

    @Test
    fun eachProblemSaysWhatToDo() {
        assertTrue(accountProblemText(AccountProblem.WrongLogin).contains("did not accept this user name and password"))
        val ended = accountProblemText(AccountProblem.Ended(march2027))
        assertTrue(ended, ended.startsWith("The subscription ended on ") && ended.contains("2027"))
        assertEquals("The subscription has ended. Renew it with the provider.", accountProblemText(AccountProblem.Ended(null)))
        assertTrue(accountProblemText(AccountProblem.Stopped("Banned")).contains("“Banned”"))
        assertTrue(accountProblemText(AccountProblem.Unreachable).contains("could not reach the provider's server"))
        assertTrue(accountProblemText(AccountProblem.NoLiveChannels).contains("no live TV channels"))
    }

    @Test
    fun aSignInThatFailedWithoutAWordFromTheProviderIsExplainedByItsError() {
        fun failed(code: Int?, account: AccountProblem? = null) =
            signInProblemText(RefreshOutcome.Failed("x", keptExisting = false, httpCode = code, account = account))
        assertTrue(failed(403).contains("refused the sign-in"))
        assertTrue(failed(401).contains("refused the sign-in"))
        assertTrue(failed(404).contains("no TV service at this server address"))
        assertTrue(failed(502).contains("(error 502)"))
        assertTrue(failed(null).contains("could not reach the provider's server"))
        // What the provider said comes first.
        assertTrue(failed(403, AccountProblem.Ended(null)).contains("has ended"))
    }

    @Test
    fun aRefusedChannelIsExplainedByWhatTheReloadsSignInSaid() {
        fun loaded(account: XtreamAccount?) = refusalHint(RefreshOutcome.Success(100, account))
        fun failed(problem: AccountProblem?, code: Int? = null) =
            refusalHint(RefreshOutcome.Failed("x", keptExisting = true, httpCode = code, account = problem))

        // Every screen in use, by the provider's own count: said as its report.
        assertEquals(
            "The subscription allows one screen at a time, and the provider reports it in use. $AppName keeps trying.",
            loaded(account(active = 1, max = 1))
        )
        assertEquals("The provider reports all 2 screens the subscription allows in use. $AppName keeps trying.", loaded(account(active = 2, max = 2)))
        assertEquals("The provider reports all 2 screens the subscription allows in use. $AppName keeps trying.", loaded(account(active = 3, max = 2)))
        // A screen free rules out the account, and proves nothing else: every other cause is said as
        // one that may be, none first, the network among them.
        val free = loaded(account(active = 1, max = 2))!!
        assertTrue(free, free.startsWith("The subscription is active, with a screen free. "))
        for (cause in listOf("This channel alone", "an outdated address", "a provider fault", "this network (VPN, country)")) {
            assertTrue("$cause: $free", free.contains(cause))
        }
        assertTrue(free, free.endsWith(" may be the cause."))
        // The panel does not count screens: another device is one more that may be.
        val unknown = loaded(account(active = null, max = 2))!!
        assertTrue(unknown, unknown.startsWith("The subscription is active. Another device, this channel alone,"))
        assertTrue(unknown, unknown.endsWith(" may be the cause."))
        assertEquals(unknown, loaded(account(active = 1, max = null)))
        // A state it does not know, in the provider's word.
        assertTrue(loaded(account(status = "Pending"))!!.contains("“Pending”"))

        // The sign-in itself refused: what is wrong with the account.
        assertEquals("The subscription has ended. Renew it with the provider.", failed(AccountProblem.Ended(null)))
        assertTrue(failed(AccountProblem.Stopped("Banned"))!!.contains("“Banned”"))
        assertTrue(failed(AccountProblem.WrongLogin)!!.contains("no longer accepts"))

        // Nothing said about the account: the refusal's own hint stays.
        assertEquals(null, loaded(null))
        assertEquals(null, failed(null, code = 403))
        assertEquals(null, failed(AccountProblem.Unreachable))
        assertEquals(null, failed(AccountProblem.NoLiveChannels))
    }

    @Test
    fun eachRefusalHintFitsTheScreensTwoLines() {
        val hints = listOf(
            account(active = 1, max = 1), account(active = 2, max = 2), account(active = 1, max = 2),
            account(active = null, max = null), account(status = "Disabled by admin")
        ).map { refusalHint(it) } +
            listOf(AccountProblem.WrongLogin, AccountProblem.Ended(march2027), AccountProblem.Stopped("Banned"))
                .mapNotNull { refusalHint(RefreshOutcome.Failed("x", keptExisting = true, account = it)) }
        for (hint in hints) assertTrue("${hint.length}: $hint", hint.length <= REFUSAL_HINT_MAX)
    }

    @Test
    fun theRefusalScreenSaysWhatTheProviderSaidOnlyForARefusal() {
        val found = "The subscription has ended. Renew it with the provider."
        val status = PlaybackStatus(accountHint = found)
        assertEquals(found, status.hint(PlaybackProblem.REFUSED))
        assertEquals(PlaybackProblem.GONE.hint, status.hint(PlaybackProblem.GONE))
        // The answer naming its screen limit comes first.
        assertEquals(ErrorMapper.SCREEN_LIMIT_HINT, status.copy(limitReported = true).hint(PlaybackProblem.REFUSED))
        assertEquals(PlaybackProblem.GONE.hint, status.copy(limitReported = true).hint(PlaybackProblem.GONE))
        // Nothing known: the refusal's own, which assumes no cause.
        val own = PlaybackStatus().hint(PlaybackProblem.REFUSED)
        assertEquals(PlaybackProblem.REFUSED.hint, own)
        assertTrue(own, own.startsWith("It did not say why") && !own.contains("screen") && !own.contains("Another"))
    }

    @Test
    fun theHistorySaysHowTheAccountStood() {
        assertEquals("Active, 2 of 2 screens in use", XtreamClient.describe(account(active = 2, max = 2)))
        assertEquals("Active, up to 2 screens", XtreamClient.describe(account(active = null, max = 2)))
        assertEquals("Active", XtreamClient.describe(account(max = null)))
    }

    @Test
    fun onlyAnAccountsLinkIsAnAccount() {
        assertTrue(isAccountLink("http://p.example:8080/get.php?username=a&password=b&type=m3u_plus", "url"))
        assertFalse(isAccountLink("http://p.example:8080/get.php?username=a&password=b", "file"))
        assertFalse(isAccountLink("http://p.example/list.m3u", "url"))
    }
}
