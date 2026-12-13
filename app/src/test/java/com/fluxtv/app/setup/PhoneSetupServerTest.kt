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
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The phone page's sign-in: what a phone sends, and what the TV is given. */
class PhoneSetupServerTest {

    private val sent = CopyOnWriteArrayList<Pair<String, String>>()
    @Volatile private var status: AddStatus? = null
    private val ended = CountDownLatch(1)

    private val server = PhoneSetupServer(
        tvName = "Living room TV",
        status = { status },
        submit = { link, name ->
            sent += link to name
            status = AddStatus.Checking
            true
        },
        signInProblem = { _, _, _ -> "Enter the user name and password your provider gave you." },
        onTooManyCodes = { ended.countDown() }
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
    fun thePageAsksWhichTheProviderSentWithBothAsEquals() {
        val html = get("/${server.token}").use { it.body!!.string() }
        assertTrue(html.contains("What did your provider send you?"))
        val signIn = html.indexOf("<a class=\"choice\" href=\"/${server.token}/signin\">")
        val link = html.indexOf("<a class=\"choice\" href=\"/${server.token}/link\">")
        // As on the TV: the user name and password first, then the link.
        assertTrue(signIn in 0 until link)
        assertTrue(html.contains("<span class=\"tag\">XTREAM</span><span class=\"title\">A user name and password</span>"))
        assertTrue(html.contains("<span class=\"tag\">M3U</span><span class=\"title\">A playlist link</span>"))
        // Each with the TV's icon, and no form until one is chosen.
        assertEquals(2, Regex("<span class=\"tile\"><svg").findAll(html).count())
        assertFalse(html.contains("<form"))
        // Pasting the whole message is MotionTV's.
        assertFalse(html.contains("/${server.token}/paste"))
        get("/${server.token}/paste").use { assertEquals(303, it.code) }
    }

    @Test
    fun theLinkPageSaysItWasChosenAndLeadsBack() {
        val html = get("/${server.token}/link").use { it.body!!.string() }
        assertTrue(html.contains("<h2>A playlist link <span class=\"tag\">M3U</span></h2>"))
        assertTrue(html.contains("<a href=\"/${server.token}\">Change</a>"))
        assertTrue(html.contains("action=\"/${server.token}/send\""))
        assertTrue(html.contains("name=\"link\""))
    }

    @Test
    fun theSignInPageAsksForTheServerUserNameAndPassword() {
        val html = get("/${server.token}/signin").use { it.body!!.string() }
        assertTrue(html.contains("name=\"server\""))
        assertTrue(html.contains("name=\"username\""))
        assertTrue(html.contains("name=\"password\" type=\"password\""))
        assertTrue(html.contains("<h2>A user name and password <span class=\"tag\">XTREAM</span></h2>"))
        assertTrue(html.contains("<a href=\"/${server.token}\">Change</a>"))
    }

    @Test
    fun aSignInReachesTheTvAsTheAccountsLink() {
        post("/${server.token}/signin", "provider.example:8080 ", " anna", "s3cret", "Sports").use { response ->
            assertEquals(303, response.code)
            assertEquals("/${server.token}/status", response.header("Location"))
        }
        assertEquals(
            listOf("http://provider.example:8080/get.php?username=anna&password=s3cret&type=m3u_plus&output=ts" to "Sports"),
            sent
        )
        val checking = get("/${server.token}/status").use { it.body!!.string() }
        assertTrue(checking.contains("signing in"))
    }

    @Test
    fun anIncompleteSignInComesBackFilledIn() {
        val html = post("/${server.token}/signin", "provider.example", "anna", "", "").use { it.body!!.string() }
        assertTrue(html.contains("Enter the user name and password your provider gave you."))
        assertTrue(html.contains("value=\"provider.example\""))
        assertTrue(html.contains("value=\"anna\""))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aRefusedSignInShowsWhyWithTheSignInForm() {
        post("/${server.token}/signin", "provider.example", "anna", "wrong", "").close()
        status = AddStatus.Failed("The provider did not accept this user name and password.")
        val html = get("/${server.token}/status").use { it.body!!.string() }
        assertTrue(html.contains("The provider did not accept this user name and password."))
        assertTrue(html.contains("action=\"/${server.token}/signin\""))
        assertTrue(html.contains("value=\"anna\""))
    }

    @Test
    fun anotherTokenGetsNothing() {
        get("/abcdefabcdef/signin").use { assertEquals(404, it.code) }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aWrongCodeSaysTheLinkNoLongerWorks() {
        val html = get("/abcdefabcdef").use { it.body!!.string() }
        assertTrue(html.contains("This link no longer works"))
        assertTrue(html.contains("href=\"/\""))
        assertFalse(html.contains(server.token))
    }

    @Test
    fun theBareAddressAsksForTheTvsCodeAndGivesNothingAway() {
        for (path in listOf("", "/", "//")) {
            get(path).use { response ->
                assertEquals(200, response.code)
                val html = response.body!!.string()
                assertTrue(html.contains("action=\"/\""))
                assertTrue(html.contains("name=\"code\" inputmode=\"numeric\""))
                assertFalse(html.contains("no longer works"))
                assertFalse(html.contains(server.token))
                // No TV name or TV code either (its four digits alone could turn up in the page's colours).
                assertFalse(html.contains("class=\"tv\""))
                assertFalse(html.contains("Living room TV"))
            }
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun theTvsCodeLeadsOnToThePage() {
        code(server.tvCode).use { response ->
            assertEquals(303, response.code)
            assertEquals("/${server.token}", response.header("Location"))
        }
        // Spaces, and the Arabic-Indic digits some phone keyboards type, are the same code.
        code(" ${server.tvCode.substring(0, 2)} ${server.tvCode.substring(2)} ").use {
            assertEquals("/${server.token}", it.header("Location"))
        }
        code(server.tvCode.map { '\u0660' + it.digitToInt() }.joinToString("")).use {
            assertEquals("/${server.token}", it.header("Location"))
        }
    }

    @Test
    fun aWrongCodeIsRefusedAndSaysHowManyTriesAreLeft() {
        code(wrongCodes(1).single()).use { response ->
            assertEquals(200, response.code)
            val html = response.body!!.string()
            assertTrue(html.contains("That is not the code"))
            assertTrue(html.contains("4 tries left."))
            assertTrue(html.contains("name=\"code\""))
            assertFalse(html.contains(server.token))
        }
        // Not four digits is not a try.
        code("12").use { assertTrue(it.body!!.string().contains("Type the four digits")) }
        code("").use { assertTrue(it.body!!.string().contains("Type the four digits")) }
        code(wrongCodes(2).last()).use { assertTrue(it.body!!.string().contains("3 tries left.")) }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun fiveWrongCodesEndTheSessionAndTheRightOneNoLongerWorks() {
        val wrong = wrongCodes(5)
        wrong.dropLast(1).forEach { code(it).close() }
        assertEquals(1L, ended.count)
        code(wrong.last()).use { assertTrue(it.body!!.string().contains("Too many wrong codes")) }
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        code(server.tvCode).use { response ->
            assertEquals(200, response.code)
            val html = response.body!!.string()
            assertTrue(html.contains("Too many wrong codes"))
            assertFalse(html.contains(server.token))
        }
        get("/").use { assertTrue(it.body!!.string().contains("Too many wrong codes")) }
        // The QR code's address is not a code typed: it still answers until the session ends.
        get("/${server.token}").use { assertEquals(200, it.code) }
    }

    @Test
    fun aBrowserTryingHttpsFirstIsTurnedAwayAtOnce() {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3_000
            // The start of a TLS ClientHello: a handshake record, TLS 1.0 record version.
            socket.getOutputStream().apply { write(byteArrayOf(0x16, 0x03, 0x01, 0x00, 0x05)); flush() }
            assertEquals(-1, socket.getInputStream().read())
        }
        get("/").use { assertEquals(200, it.code) }
    }

    /** Four-digit codes that are not the TV's. */
    private fun wrongCodes(count: Int): List<String> =
        (1000..9999).map { it.toString() }.filter { it != server.tvCode }.take(count)

    private fun code(code: String): Response {
        val form = FormBody.Builder().add("code", code).build()
        return http.newCall(Request.Builder().url("http://127.0.0.1:$port/").post(form).build()).execute()
    }

    private fun get(path: String): Response =
        http.newCall(Request.Builder().url("http://127.0.0.1:$port$path").build()).execute()

    private fun post(path: String, server: String, username: String, password: String, name: String): Response {
        val form = FormBody.Builder()
            .add("server", server)
            .add("username", username)
            .add("password", password)
            .add("name", name)
            .build()
        return http.newCall(Request.Builder().url("http://127.0.0.1:$port$path").post(form).build()).execute()
    }
}
