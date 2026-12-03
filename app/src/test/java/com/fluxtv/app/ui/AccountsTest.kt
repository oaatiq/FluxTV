package com.fluxtv.app.ui

import com.fluxtv.app.data.repository.RefreshOutcome
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.XtreamAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Settings and the phone page say about an account with a provider. */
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
    fun onlyAnAccountsLinkIsAnAccount() {
        assertTrue(isAccountLink("http://p.example:8080/get.php?username=a&password=b&type=m3u_plus", "url"))
        assertFalse(isAccountLink("http://p.example:8080/get.php?username=a&password=b", "file"))
        assertFalse(isAccountLink("http://p.example/list.m3u", "url"))
    }
}
