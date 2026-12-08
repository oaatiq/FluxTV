package com.fluxtv.app.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What someone pasted at setup: a link, a sign-in, part of one, or nothing, without being asked which. */
class PastedTest {

    @Test
    fun aPlaylistLinkAloneIsALink() {
        val pasted = Pasted.read("  https://cdn.provider.example/lists/family.m3u?token=abc123 \n") as Pasted.Link
        assertEquals("https://cdn.provider.example/lists/family.m3u?token=abc123", pasted.link)
        assertFalse(pasted.account)
    }

    @Test
    fun aProvidersAccountLinkIsKeptAsItIsWritten() {
        val message = "Your M3U: http://line.provider.example:8080/get.php?username=anna&amp;password=s3cret&amp;type=m3u_plus&amp;output=m3u8."
        val pasted = Pasted.read(message) as Pasted.Link
        // As written, so that it keeps the stream format it asks for (HLS here).
        assertEquals("http://line.provider.example:8080/get.php?username=anna&password=s3cret&type=m3u_plus&output=m3u8", pasted.link)
        assertTrue(pasted.account)
    }

    @Test
    fun theAccountLinkIsFoundAfterOtherLinks() {
        val message = "Get our app: https://app.provider.example/download\nM3U: http://p.example:8080/get.php?username=a&password=b"
        val pasted = Pasted.read(message) as Pasted.Link
        assertEquals("http://p.example:8080/get.php?username=a&password=b", pasted.link)
        assertTrue(pasted.account)
    }

    @Test
    fun aWholeMessageWithTheThreeIsASignIn() {
        val message = """
            ✅ Your line is ready!
            🌐 Host: http://tv.provider.example:2095
            👤 User: mike_77
            🔑 Pass: p@ss*word
        """.trimIndent()
        val pasted = Pasted.read(message) as Pasted.SignIn
        assertEquals("http://tv.provider.example:2095/get.php?username=mike_77&password=p%40ss*word&type=m3u_plus&output=ts", pasted.login.link())
    }

    @Test
    fun aSignInWinsOverAPlainLinkBesideIt() {
        // Got both: the sign-in also brings films and series, which the link would not.
        val message = "Server: p.example:8080\nUsername: anna\nPassword: s3cret\nBackup list: http://cdn.example/list.m3u"
        assertTrue(Pasted.read(message) is Pasted.SignIn)
    }

    @Test
    fun partOfASignInIsPartial() {
        val pasted = Pasted.read("Username: anna\nPassword: s3cret") as Pasted.Partial
        assertNull(pasted.found.server)
        assertEquals("anna", pasted.found.username)
        assertEquals("s3cret", pasted.found.password)
    }

    @Test
    fun aServerWithNothingAfterItsPortIsPartOfASignInNotAPlaylist() {
        val alone = Pasted.read("http://line.provider.example:8080/") as Pasted.Partial
        assertEquals("http://line.provider.example:8080", alone.found.server)

        // The server under a folder, written with the user name only.
        val withUser = Pasted.read("Server: http://p.example:8080/c/\nUser: anna") as Pasted.Partial
        assertEquals("http://p.example:8080/c", withUser.found.server)
        assertEquals("anna", withUser.found.username)
    }

    @Test
    fun aPlaylistLinkOnTheSameServerIsStillALink() {
        val message = "Server: http://p.example:8080\nUser: anna\nPlaylist: http://p.example:8080/playlist.m3u?token=x"
        val pasted = Pasted.read(message) as Pasted.Link
        assertEquals("http://p.example:8080/playlist.m3u?token=x", pasted.link)
    }

    @Test
    fun nothingToUseIsNull() {
        assertNull(Pasted.read(""))
        assertNull(Pasted.read("   \n"))
        assertNull(Pasted.read("Thank you for your order! We will be in touch soon."))
    }

    @Test
    fun whatIsPrintedNeverHoldsThePassword() {
        val link = Pasted.read("http://p.example:8080/get.php?username=anna&password=s3cret")!!
        val signIn = Pasted.read("Server: p.example:8080\nUsername: anna\nPassword: s3cret")!!
        val partial = Pasted.read("Username: anna\nPassword: s3cret")!!
        for (pasted in listOf(link, signIn, partial)) assertFalse(pasted.toString(), pasted.toString().contains("s3cret"))
    }
}
