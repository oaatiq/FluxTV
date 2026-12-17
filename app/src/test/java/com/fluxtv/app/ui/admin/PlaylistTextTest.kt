package com.fluxtv.app.ui.admin

import com.fluxtv.app.data.repository.RefreshProblem
import com.fluxtv.app.data.settings.AccountNote
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.FoundSignIn
import com.fluxtv.app.data.xtream.SignIn
import com.fluxtv.app.data.xtream.XtreamAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

/** The lines Settings → Playlists writes under each saved playlist, and after a paste. */
class PlaylistTextTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val day = 24 * 60 * 60 * 1000L

    // 3 March 2027, 10:00 UTC.
    private val now = 1_804_068_000_000L
    private fun date(ms: Long) = "D${(ms - now) / day}"
    private fun line(note: AccountNote) = accountLine(note, now, utc, ::date)

    @Test
    fun anActiveSubscriptionSaysUntilWhen() {
        assertEquals(AccountLine("Active until D40", warning = false), line(AccountNote(now, now + 40 * day)))
        assertEquals(AccountLine("Active, no end date", warning = false), line(AccountNote(now, null)))
    }

    @Test
    fun oneEndingWithinAWeekIsAWarning() {
        assertEquals(AccountLine("Ends in 5 days", warning = true), line(AccountNote(now, now + 5 * day)))
        assertEquals(AccountLine("Ends in 7 days", warning = true), line(AccountNote(now, now + 7 * day)))
        assertEquals(AccountLine("Active until D8", warning = false), line(AccountNote(now, now + 8 * day)))
        // Days as the calendar counts them: tomorrow is tomorrow, even 15 hours away.
        assertEquals(AccountLine("Ends tomorrow", warning = true), line(AccountNote(now, now + 15 * 60 * 60 * 1000L)))
        assertEquals(AccountLine("Ends today", warning = true), line(AccountNote(now, now + 60 * 60 * 1000L)))
    }

    @Test
    fun oneThatEndedSinceTheProviderWasAskedHasEnded() {
        assertEquals(AccountLine("Ended on D-2", warning = true), line(AccountNote(now - 10 * day, now - 2 * day)))
        // The provider let it in after its date: it is still active.
        assertEquals(AccountLine("Active", warning = false), line(AccountNote(now - day, now - 2 * day)))
    }

    @Test
    fun whatTheProviderRefusedIsSaidInWords() {
        assertEquals(AccountLine("Ended on D-3", warning = true), line(AccountNote(now, now - 3 * day, AccountNote.ENDED)))
        assertEquals(AccountLine("Subscription ended", warning = true), line(AccountNote(now, null, AccountNote.ENDED)))
        assertEquals(AccountLine("Stopped by the provider", warning = true), line(AccountNote(now, null, AccountNote.STOPPED)))
        assertEquals(AccountLine("Sign-in not accepted", warning = true), line(AccountNote(now, null, AccountNote.WRONG_LOGIN)))
    }

    @Test
    fun theNoteKeepsWhatTheProviderSaidAndNothingElse() {
        val account = XtreamAccount("Active", now + 40 * day, trial = false, activeConnections = 1, maxConnections = 2, outputs = emptyList())
        assertEquals(AccountNote(now, now + 40 * day), AccountNote.of(SignIn.Accepted(account), now))
        assertEquals(AccountNote(now, null, AccountNote.WRONG_LOGIN), AccountNote.of(SignIn.Refused(AccountProblem.WrongLogin), now))
        assertEquals(AccountNote(now, now - day, AccountNote.ENDED), AccountNote.of(AccountProblem.Ended(now - day), now))
        assertEquals(AccountNote(now, null, AccountNote.STOPPED), AccountNote.of(AccountProblem.Stopped("Banned"), now))
        // Nothing new about the subscription: the last note stands.
        assertNull(AccountNote.of(SignIn.Unreachable("timeout"), now))
        assertNull(AccountNote.of(SignIn.NoInterface("HTTP 404", 404), now))
        assertNull(AccountNote.of(AccountProblem.NoLiveChannels, now))
    }

    @Test
    fun theUpdateTimeSaysTodayYesterdayOrTheDate() {
        val time = { ms: Long -> "T${(ms - now) / (60 * 60 * 1000L)}" }
        assertEquals("Updated today T-2", updatedText(now - 2 * 60 * 60 * 1000L, now, utc, time, ::date))
        assertEquals("Updated yesterday T-24", updatedText(now - day, now, utc, time, ::date))
        assertEquals("Updated D-3, T-72", updatedText(now - 3 * day, now, utc, time, ::date))
    }

    @Test
    fun theUpdateTimeSaysWhenALaterUpdateFailedOrWasHeldBack() {
        val time = { ms: Long -> "T${(ms - now) / (60 * 60 * 1000L)}" }
        val updated = now - 3 * day
        assertEquals("Updated D-3, T-72", updatedText(updated, now, null, utc, time, ::date))
        assertEquals(
            "Updated D-3, T-72 · last update failed today T-1",
            updatedText(updated, now, RefreshProblem(now - 60 * 60 * 1000L, "p1", heldBack = false), utc, time, ::date)
        )
        assertEquals(
            "Updated D-3, T-72 · last update held back yesterday T-24",
            updatedText(updated, now, RefreshProblem(now - day, "p1", heldBack = true), utc, time, ::date)
        )
    }

    @Test
    fun settingsSaysAMomentInWordsNotAsATimestamp() {
        val time = { ms: Long -> "T${(ms - now) / (60 * 60 * 1000L)}" }
        assertEquals("today T-2", whenText(now - 2 * 60 * 60 * 1000L, now, utc, time, ::date))
        assertEquals("yesterday T-24", whenText(now - day, now, utc, time, ::date))
        assertEquals("D-3, T-72", whenText(now - 3 * day, now, utc, time, ::date))
        // A retry later today is today; one on another day says its date.
        assertEquals("today T1", whenText(now + 60 * 60 * 1000L, now, utc, time, ::date))
    }

    @Test
    fun theKindOfPlaylistIsSaidInTheProvidersWords() {
        val login = SavedPlaylist("1", "xtr1", "http://p.example:8080/get.php?username=a&password=b&type=m3u_plus&output=ts")
        val link = SavedPlaylist("2", "MyTV", "https://p.example/list.m3u")
        val file = SavedPlaylist("3", "Local", "/sdcard/list.m3u", type = "file")
        assertEquals(PlaylistKind.LOGIN, playlistKind(login))
        assertEquals(PlaylistKind.LINK, playlistKind(link))
        assertEquals(PlaylistKind.FILE, playlistKind(file))
        assertEquals("Xtream login · 28 channels", kindText(PlaylistKind.LOGIN, 28))
        assertEquals("M3U link · 1 channel", kindText(PlaylistKind.LINK, 1))
        assertEquals("M3U link", kindText(PlaylistKind.LINK, null))
        assertEquals("File on this device", kindText(PlaylistKind.FILE, 0))
    }

    @Test
    fun aPasteSaysWhatItFoundAndWhatIsLeftToType() {
        assertEquals("Found the server, user name and password", foundText(FoundSignIn("http://p.example", "a", "b")))
        assertEquals("Found the user name and password. Type the server address.", foundText(FoundSignIn(null, "a", "b")))
        assertEquals("Found the server. Type the user name and password.", foundText(FoundSignIn("http://p.example", null, null)))
        assertEquals("Found the server and password. Type the user name.", foundText(FoundSignIn("http://p.example", null, "b")))
    }
}
