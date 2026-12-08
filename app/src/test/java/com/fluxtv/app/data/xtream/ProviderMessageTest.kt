package com.fluxtv.app.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the details out of a message from a provider, pasted whole into the sign-in. */
class ProviderMessageTest {

    private fun found(server: String?, username: String?, password: String?) = FoundSignIn(server, username, password)

    @Test
    fun readsTheLinesOfATypicalMessage() {
        val message = """
            Thank you for your order!

            Your IPTV subscription details:
            Username: anna2027
            Password: Xk93mPq
            Server URL: http://line.provider.example:8080
            Expiry date: 2027-03-12
            Max connections: 2
        """.trimIndent()
        assertEquals(found("http://line.provider.example:8080", "anna2027", "Xk93mPq"), ProviderMessage.signIn(message))
    }

    @Test
    fun aPanelLinkInTheMessageSaysAllThreeAtOnce() {
        val message = "Your M3U link: http://line.provider.example:8080/get.php?username=anna&amp;password=s3cret&amp;type=m3u_plus&amp;output=ts."
        val result = ProviderMessage.signIn(message)!!
        assertEquals(found("http://line.provider.example:8080", "anna", "s3cret"), result)
        assertTrue(result.complete)
        // The programme guide's link carries the account too.
        assertEquals(
            found("https://p.example", "a", "b"),
            ProviderMessage.signIn("EPG: https://p.example/xmltv.php?username=a&password=b")
        )
    }

    @Test
    fun theLinkWinsOverLinesThatSaySomethingElse() {
        val message = "Server: http://old.example:80\nM3U: http://new.example:8080/get.php?username=a&password=b"
        assertEquals(found("http://new.example:8080", "a", "b"), ProviderMessage.signIn(message))
    }

    @Test
    fun readsMessagesFromChatAppsWithTheirMarksAndSigns() {
        val whatsApp = """
            ✅ *Your line is ready*
            🌐 *Host:* http://tv.provider.example:2095
            👤 *User:* `mike_77`
            🔑 *Pass:* "p@ss*word"
        """.trimIndent()
        assertEquals(found("http://tv.provider.example:2095", "mike_77", "p@ss*word"), ProviderMessage.signIn(whatsApp))

        val markdown = "**Username:** anna\n**Password:** s3cret\n**DNS:** provider.example:8080"
        assertEquals(found("http://provider.example:8080", "anna", "s3cret"), ProviderMessage.signIn(markdown))
    }

    @Test
    fun takesTheOtherWaysOfWritingALabelAndItsValue() {
        assertEquals(
            found("http://provider.example:8080", "anna", "s3cret"),
            ProviderMessage.signIn("Host / URL -> provider.example:8080\nUser name = anna\nPassword (case sensitive): s3cret")
        )
        assertEquals(
            found(null, "anna", "s3cret"),
            ProviderMessage.signIn("Username : anna  Password : s3cret")
        )
        // The value on the line after its label.
        assertEquals(found(null, "anna", "s3cret"), ProviderMessage.signIn("Username:\nanna\nPassword:\ns3cret"))
    }

    @Test
    fun readsFrenchSpanishAndArabicMessages() {
        assertEquals(
            found("http://serveur.example:8080", "anna", "s3cret"),
            ProviderMessage.signIn("Serveur : serveur.example:8080\nNom d'utilisateur : anna\nMot de passe : s3cret")
        )
        assertEquals(
            found("http://servidor.example", "ana", "clave1"),
            ProviderMessage.signIn("Servidor: http://servidor.example\nUsuario: ana\nContraseña: clave1")
        )
        assertEquals(
            found("http://srv.example:8080", "ahmed", "x1y2"),
            ProviderMessage.signIn("السيرفر: http://srv.example:8080\nاسم المستخدم: ahmed\nكلمة المرور: x1y2")
        )
    }

    @Test
    fun anAddressOnItsOwnLineIsTheServer() {
        val message = "Username: anna\nPassword: s3cret\n\nhttp://line.provider.example:8080/"
        assertEquals(found("http://line.provider.example:8080", "anna", "s3cret"), ProviderMessage.signIn(message))
    }

    @Test
    fun saysWhichOfTheThreeItFound() {
        val result = ProviderMessage.signIn("Username: anna\nPassword: s3cret")!!
        assertEquals(found(null, "anna", "s3cret"), result)
        assertFalse(result.complete)
    }

    @Test
    fun aPlaylistLinkWordsAndEmailsAreNotAServer() {
        assertNull(ProviderMessage.signIn("Link: http://provider.example/lists/sports.m3u"))
        assertNull(ProviderMessage.signIn("Panel: Xtream UI\nApp: Smart IPTV"))
        assertNull(ProviderMessage.signIn("Email address: help@provider.example"))
        assertNull(ProviderMessage.signIn("Hello, here is your free trial. Enjoy!"))
        assertNull(ProviderMessage.signIn(""))
    }

    @Test
    fun wordsThatOnlyContainALabelAreNotOne() {
        // "Username" and "passport" are not "user" and "pass"; a link's query is not a label either.
        assertNull(ProviderMessage.signIn("Bring your passport: required. Max users: 2. User-Agent: IPTV Smarters"))
        assertNull(ProviderMessage.signIn("http://provider.example/list.m3u?username=a&password=b"))
    }

    @Test
    fun keepsWhatAPasswordEndsWithButNotTheSentencesFullStop() {
        val result = ProviderMessage.signIn("Your user is anna. Username: anna, Password: s3cret.")!!
        assertEquals("anna", result.username)
        assertEquals("s3cret.", result.password)
    }

    @Test
    fun findsAPlaylistLinkAmongWords() {
        assertEquals(
            "https://provider.example/lists/sports.m3u",
            ProviderMessage.firstLink("Here is your playlist: https://provider.example/lists/sports.m3u. Enjoy!")
        )
        assertEquals(
            "http://p.example/get.php?username=a&password=b&type=m3u_plus",
            ProviderMessage.firstLink("(http://p.example/get.php?username=a&amp;password=b&amp;type=m3u_plus)")
        )
        assertNull(ProviderMessage.firstLink("no link here"))
    }

    @Test
    fun neverShowsThePassword() {
        assertFalse(found("http://p.example", "anna", "s3cret").toString().contains("s3cret"))
    }

    @Test
    fun saysWhatWasFoundAndWhatIsLeftToType() {
        assertEquals("Found the server, user name and password", found("http://p.example", "a", "b").said)
        assertEquals("Found the user name and password. Type the server address.", found(null, "a", "b").said)
        assertEquals("Found the server. Type the user name and password.", found("http://p.example", null, null).said)
    }
}
