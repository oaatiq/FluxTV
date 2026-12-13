package com.fluxtv.app.setup

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * MotionTV's quick setup on the phone page: under the user name and password and the link, one box for
 * whatever the provider sent, read for a link or a sign-in.
 */
class PhoneSetupPasteTest {

    private val sent = CopyOnWriteArrayList<Pair<String, String>>()
    @Volatile private var status: AddStatus? = null

    private val server = PhoneSetupServer(
        tvName = "Living room TV",
        status = { status },
        submit = { link, name ->
            sent += link to name
            status = AddStatus.Checking
            true
        },
        signInProblem = { _, _, _ -> "Enter the user name and password your provider gave you." },
        offerPaste = true
    )
    private val http = OkHttpClient.Builder().followRedirects(false).build()
    private var port = 0

    @Before
    fun start() {
        port = server.start()!!
    }

    @After
    fun stop() {
        server.stop()
    }

    @Test
    fun thePageOffersPastingTheWholeMessageUnderTheTwo() {
        val html = get("/${server.token}").use { it.body!!.string() }
        val signIn = html.indexOf("href=\"/${server.token}/signin\"")
        val link = html.indexOf("href=\"/${server.token}/link\"")
        val paste = html.indexOf("href=\"/${server.token}/paste\"")
        assertTrue(signIn in 0 until link)
        assertTrue(link < paste)
        assertTrue(html.contains("Not sure which?"))
        assertEquals(3, Regex("<span class=\"tile\"><svg").findAll(html).count())

        val box = get("/${server.token}/paste").use { it.body!!.string() }
        assertTrue(box.contains("action=\"/${server.token}/paste\""))
        assertTrue(box.contains("name=\"message\""))
        assertTrue(box.contains("<a href=\"/${server.token}\">Change</a>"))
        // No name to choose before the first channel: Settings renames it later.
        assertFalse(box.contains("name=\"name\""))

        val linkPage = get("/${server.token}/link").use { it.body!!.string() }
        assertTrue(linkPage.contains("name=\"link\""))
        assertTrue(linkPage.contains("href=\"/${server.token}\""))
    }

    @Test
    fun aWholeMessageWithTheThreeReachesTheTvAsTheAccountsLink() {
        val message = "Hello! Your details:\nUsername: anna\nPassword: s3cret\nServer URL: http://line.provider.example:8080\nThanks!"
        paste(message).use { response ->
            assertEquals(303, response.code)
            assertEquals("/${server.token}/status", response.header("Location"))
        }
        assertEquals(
            listOf("http://line.provider.example:8080/get.php?username=anna&password=s3cret&type=m3u_plus&output=ts" to ""),
            sent
        )
        val checking = get("/${server.token}/status").use { it.body!!.string() }
        assertTrue(checking.contains("signing in"))
    }

    @Test
    fun anAccountLinkGoesAsItIsWritten() {
        paste("M3U: http://p.example:8080/get.php?username=a&password=b&type=m3u_plus&output=m3u8").close()
        assertEquals(listOf("http://p.example:8080/get.php?username=a&password=b&type=m3u_plus&output=m3u8" to ""), sent)
    }

    @Test
    fun aPlaylistLinkGoesAsALink() {
        paste("Here is your list: https://cdn.provider.example/family.m3u?token=abc. Enjoy!").close()
        assertEquals(listOf("https://cdn.provider.example/family.m3u?token=abc" to ""), sent)
        val checking = get("/${server.token}/status").use { it.body!!.string() }
        assertTrue(checking.contains("opening the link"))
    }

    @Test
    fun partOfASignInComesBackAsTheSignInFormFilledIn() {
        val html = paste("Username: anna\nPassword: s3cret").use { it.body!!.string() }
        assertTrue(html.contains("Found the user name and password. Type the server address."))
        assertTrue(html.contains("action=\"/${server.token}/signin\""))
        assertTrue(html.contains("value=\"anna\""))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aRefusedPastedSignInShowsWhyWithTheSignInForm() {
        paste("Server: p.example:8080\nUser: anna\nPass: wrong").close()
        status = AddStatus.Failed("The provider did not accept this user name and password.")
        val html = get("/${server.token}/status").use { it.body!!.string() }
        assertTrue(html.contains("The provider did not accept this user name and password."))
        assertTrue(html.contains("action=\"/${server.token}/signin\""))
        assertTrue(html.contains("value=\"http://p.example:8080\""))
        assertTrue(html.contains("value=\"anna\""))
    }

    @Test
    fun nothingToUseSaysSoAndKeepsWhatWasPasted() {
        val html = paste("Thank you for your order!").use { it.body!!.string() }
        assertTrue(html.contains("There is no link, server address, user name or password in what you pasted."))
        assertTrue(html.contains("Thank you for your order!</textarea>"))
        assertTrue(sent.isEmpty())

        val empty = paste("   ").use { it.body!!.string() }
        assertTrue(empty.contains("Paste what your provider sent first."))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun withoutQuickSetupThereIsNoPasting() {
        val before = PhoneSetupServer(
            tvName = "TV",
            status = { null },
            submit = { link, name -> sent += link to name; true },
            signInProblem = { _, _, _ -> "" }
        )
        val beforePort = before.start()!!
        try {
            val home = get("/${before.token}", beforePort).use { it.body!!.string() }
            assertTrue(home.contains("href=\"/${before.token}/signin\""))
            assertTrue(home.contains("href=\"/${before.token}/link\""))
            assertFalse(home.contains("/${before.token}/paste"))
            get("/${before.token}/paste", beforePort).use { assertEquals(303, it.code) }
            paste("http://p.example/list.m3u", before.token, beforePort).use { assertEquals(303, it.code) }
            assertTrue(sent.isEmpty())
        } finally {
            before.stop()
        }
    }

    private fun get(path: String, port: Int = this.port): Response =
        http.newCall(Request.Builder().url("http://127.0.0.1:$port$path").build()).execute()

    private fun paste(message: String, token: String = server.token, port: Int = this.port): Response {
        val form = FormBody.Builder().add("message", message).build()
        return http.newCall(Request.Builder().url("http://127.0.0.1:$port/$token/paste").post(form).build()).execute()
    }
}
