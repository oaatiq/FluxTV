package com.fluxtv.app.setup

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import com.fluxtv.app.AppName
import com.fluxtv.app.data.xtream.XtreamLogin
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.NumberFormat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.concurrent.thread

/**
 * The web page a phone opens from the QR code in Settings → Playlists → Use your phone (on a phone
 * or tablet, Send it from another phone), so that a playlist link never has to be typed with the
 * remote. Any phone browser will do:
 * there is nothing to install.
 *
 * It runs on the TV itself, on the home network, and only for as long as the administrator keeps that
 * screen open: Settings is behind the deliberate gesture and the optional PIN, so that screen is the
 * setup session. Every address it answers starts with a random [token] that only the QR code carries,
 * so only a phone that scanned the TV's screen can send it anything, and a new session has a new one.
 * The phone gets plain HTML (no script), which every browser shows the same way.
 *
 * Without a camera (or on a computer), the TV's address alone is typed, `192.168.1.20:8790`: that page
 * asks for the four-digit [tvCode] the TV shows beside its name, and the right one leads on to the
 * token's page. After [MAX_WRONG_CODES] wrong codes no code is taken any more, the right one neither,
 * and [onTooManyCodes] ends the session, so that no one else on the network can find the code by trying.
 *
 * The page opens on what the provider sent, asked as the TV asks it and with the TV's icons: a user
 * name and password (an Xtream login: server address, user name and password, see [XtreamLogin]), or
 * a playlist link (M3U), side by side as equals. Each opens its own form, which says which was chosen
 * and leads back to the choice. A sign-in goes to the TV as the account's playlist link.
 *
 * [offerPaste] (MotionTV's quick setup): under the two, a third way for someone not sure which they
 * have: one box for whatever the provider sent, their whole message or the link alone. What was
 * pasted is read for either ([Pasted]); a sign-in that is not complete comes back as the sign-in form,
 * filled in with what was found.
 *
 * [submit] is called on a server thread with the link and name the phone sent; false means the TV is
 * still busy with the last one. [status] is what the phone is shown afterwards. [signInProblem] says,
 * in plain words, what is missing from a sign-in that is not complete.
 */
class PhoneSetupServer(
    private val tvName: String,
    /** What the page calls the device it sends to: "TV", or "device" for a phone or tablet. */
    private val device: String = "TV",
    private val status: () -> AddStatus?,
    private val submit: (link: String, name: String) -> Boolean,
    private val signInProblem: (server: String, username: String, password: String) -> String,
    private val offerPaste: Boolean = false,
    /** Called once, on a server thread, after the phone has been told: this session should end. */
    private val onTooManyCodes: (PhoneSetupServer) -> Unit = {}
) {
    val token: String = randomToken()

    /**
     * Four digits shown on the TV and on the phone page, so the administrator can tell TVs apart, and
     * typed on the page at the TV's bare address to get in without the QR code.
     */
    val tvCode: String = (SecureRandom().nextInt(9000) + 1000).toString()

    private var serverSocket: ServerSocket? = null
    private var stopped = false
    private val workers: ExecutorService = Executors.newFixedThreadPool(MAX_CONNECTIONS)

    // What the phone sent last, put back in the form it came from when it did not work.
    @Volatile private var lastLink = ""
    @Volatile private var lastName = ""
    @Volatile private var lastSignIn: SignInForm? = null

    // Wrong codes typed at the bare address in this session, counted for every phone together.
    private val codeLock = Any()
    private var wrongCodes = 0

    /** A sign-in as the phone sent it. */
    private class SignInForm(val server: String, val username: String, val password: String, val name: String)

    /**
     * Opens the server and returns its port, or null if no port could be opened or the session has
     * already ended. Blocks briefly, and a [stop] that comes meanwhile waits for it, so a session
     * ended while it was starting never leaves the server running.
     */
    @Synchronized
    fun start(): Int? {
        if (stopped) return null
        val socket = open(PREFERRED_PORT) ?: open(0) ?: return null
        serverSocket = socket
        thread(name = "FluxTV phone setup", isDaemon = true) { acceptLoop(socket) }
        return socket.localPort
    }

    /** Ends the session: the page and every address under the token stop answering. */
    @Synchronized
    fun stop() {
        stopped = true
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        workers.shutdownNow()
    }

    private fun open(port: Int): ServerSocket? = try {
        ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port), BACKLOG)
        }
    } catch (_: Exception) {
        null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break // closed by stop()
            }
            try {
                workers.execute { handle(client) }
            } catch (_: RejectedExecutionException) {
                closeQuietly(client)
            }
        }
    }

    // ---- HTTP ----

    private class Request(val method: String, val path: String, val body: String)

    /** [endsSession]: once the phone has this answer, the session is over ([onTooManyCodes]). */
    private class Response(
        val code: Int,
        val html: String = "",
        val location: String? = null,
        val endsSession: Boolean = false
    )

    private fun handle(client: Socket) {
        try {
            client.soTimeout = READ_TIMEOUT_MS
            val input = client.getInputStream().buffered()
            // A browser that tries https:// first, as some do with an address typed without http://, is
            // turned away at once: it then goes on to http:// rather than wait out the read timeout.
            input.mark(1)
            if (input.read() == TLS_HANDSHAKE) return
            input.reset()
            val response = when (val request = read(input)) {
                null -> Response(400, page(null, "<p>The $device did not understand the phone's request.</p>"))
                else -> route(request)
            }
            write(client.getOutputStream(), response)
            if (response.endsSession) onTooManyCodes(this)
        } catch (_: Exception) {
            // A phone that went away mid-request, or a read timeout: nothing to answer.
        } finally {
            closeQuietly(client)
        }
    }

    /** Reads one request, or null when it is malformed or larger than a playlist link needs. */
    private fun read(input: InputStream): Request? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 3) return null
        var contentLength = 0
        var headerBytes = 0
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES) return null
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
                contentLength = line.substring(colon + 1).trim().toIntOrNull() ?: return null
            }
        }
        if (contentLength !in 0..MAX_BODY_BYTES) return null
        val body = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = input.read(body, read, contentLength - read)
            if (n < 0) return null
            read += n
        }
        return Request(parts[0].uppercase(), parts[1].substringBefore('?'), String(body, Charsets.UTF_8))
    }

    /** One line without its line ending, or null at the end of the stream or past [MAX_HEADER_BYTES]. */
    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) return line.toString().removeSuffix("\r")
            line.append(b.toChar())
            if (line.length > MAX_HEADER_BYTES) return null
        }
    }

    private fun route(request: Request): Response {
        val segments = request.path.trim('/').split('/')
        // The TV's address alone, as typed from its screen: the way in is the code the TV shows.
        if (segments[0].isEmpty()) return codeEntry(request)
        if (!sameToken(segments[0])) return Response(404, page(null, expired(), showTv = false))
        val home = "/$token"
        return when (segments.getOrNull(1).orEmpty()) {
            "" -> Response(200, page(null, chooser()))
            "send" -> if (request.method == "POST") send(request.body) else Response(303, location = home)
            "signin" -> if (request.method == "POST") signIn(request.body) else Response(200, page(null, signInForm()))
            "link" -> Response(200, page(null, form()))
            "paste" -> when {
                !offerPaste -> Response(303, location = home)
                request.method == "POST" -> paste(request.body)
                else -> Response(200, page(null, pasteForm()))
            }
            "status" -> statusPage()
            else -> Response(303, location = home)
        }
    }

    /**
     * The page at the TV's bare address: the four-digit [tvCode] leads on to the token's page. Only a
     * code of four digits counts as a try; nothing of the session is shown before it is right, not
     * even the TV's name, since anyone on the network can open this address.
     */
    private fun codeEntry(request: Request): Response {
        val typed = if (request.method == "POST") {
            val form = parseForm(request.body) ?: return Response(400, page(null, codeForm(), showTv = false))
            // Arabic-Indic digits, as some phone keyboards type them, are the same digits.
            form["code"].orEmpty().filter { it.isDigit() }.map { it.digitToInt() }.joinToString("")
        } else {
            null
        }
        fun codePage(status: String?) = Response(200, page(status, codeForm(), showTv = false))
        synchronized(codeLock) {
            if (wrongCodes >= MAX_WRONG_CODES) return Response(200, page(null, tooManyCodes(), showTv = false))
            if (typed == null) return codePage(null)
            if (typed.length != tvCode.length) {
                return codePage(box("Type the four digits", "The code is the four digits the $device shows beside its name.", "bad"))
            }
            if (MessageDigest.isEqual(typed.toByteArray(), tvCode.toByteArray())) return Response(303, location = "/$token")
            wrongCodes++
            val left = MAX_WRONG_CODES - wrongCodes
            if (left == 0) return Response(200, page(null, tooManyCodes(), showTv = false), endsSession = true)
            val tries = if (left == 1) "1 try left." else "$left tries left."
            return codePage(box("That is not the code", "Check the four digits the $device shows now and type them again. $tries", "bad"))
        }
    }

    private fun signIn(body: String): Response {
        val form = parseForm(body) ?: return Response(400, page(null, signInForm()))
        // A pasted address can bring a line break or spaces along; an address has none of its own.
        val sent = SignInForm(
            server = form["server"].orEmpty().filterNot { it.isWhitespace() },
            username = form["username"].orEmpty().trim(),
            password = form["password"].orEmpty().trim(),
            name = form["name"].orEmpty().trim().take(MAX_NAME_LENGTH)
        )
        val login = XtreamLogin.fromParts(sent.server, sent.username, sent.password)
            ?: return Response(200, page(failed(signInProblem(sent.server, sent.username, sent.password)), signInForm(sent)))
        return sendSignIn(login, sent)
    }

    private fun sendSignIn(login: XtreamLogin, sent: SignInForm): Response {
        if (submit(login.link(), sent.name)) lastSignIn = sent
        return Response(303, location = "/$token/status")
    }

    private fun send(body: String): Response {
        val form = parseForm(body) ?: return Response(400, page(null, form()))
        // A pasted link can bring a line break or spaces along; a link has none of its own.
        val link = form["link"].orEmpty().filterNot { it.isWhitespace() }
        val name = form["name"].orEmpty().trim().take(MAX_NAME_LENGTH)
        if (link.isEmpty()) {
            return Response(200, page(failed("Paste the playlist link first."), form(link, name)))
        }
        return sendLink(link, name)
    }

    private fun sendLink(link: String, name: String): Response {
        // Still busy with the last link, the TV takes no other: the phone is shown how that one goes.
        if (submit(link, name)) {
            lastLink = link
            lastName = name
            lastSignIn = null
        }
        return Response(303, location = "/$token/status")
    }

    /**
     * Whatever the provider sent, pasted whole: a link goes to the TV as one, a whole sign-in as the
     * account's link, and part of a sign-in comes back as the sign-in form, filled in with what was
     * found and saying what is left to type. Nothing is sent that the person did not send.
     */
    private fun paste(body: String): Response {
        val form = parseForm(body) ?: return Response(400, page(null, pasteForm()))
        val text = form["message"].orEmpty()
        if (text.isBlank()) return Response(200, page(failed("Paste what your provider sent first."), pasteForm()))
        return when (val pasted = Pasted.read(text)) {
            null -> Response(
                200,
                page(
                    failed(
                        "There is no link, server address, user name or password in what you pasted. " +
                            "Copy your provider's whole message, or just the link, and paste it again."
                    ),
                    pasteForm(text)
                )
            )
            is Pasted.Link -> sendLink(pasted.link, "")
            is Pasted.SignIn -> sendSignIn(
                pasted.login,
                SignInForm(pasted.login.serverLabel, pasted.login.username, pasted.login.password, name = "")
            )
            is Pasted.Partial -> {
                val found = pasted.found
                Response(
                    200,
                    page(
                        box("Almost there", esc(found.said) + " Then press Send to ${device.replaceFirstChar { it.uppercase() }}.", style = ""),
                        signInForm(SignInForm(found.server.orEmpty(), found.username.orEmpty(), found.password.orEmpty(), name = ""))
                    )
                )
            }
        }
    }

    private fun statusPage(): Response = when (val s = status()) {
        null -> Response(303, location = "/$token")
        AddStatus.Checking -> Response(
            200,
            page(
                box(
                    "Checking the playlist…",
                    if (lastSignIn != null) "The $device is signing in and loading the channels. A large account can take a minute or two."
                    else "The $device is opening the link to see that it works. A large playlist can take a minute or two.",
                    style = ""
                ),
                "",
                refreshSeconds = 2
            )
        )
        is AddStatus.Added -> Response(
            200,
            if (s.inUse) {
                page(
                    box(
                        "Done",
                        "The $device now shows ${channels(s.count)} from “${esc(s.name)}”. " +
                            "You can put your phone away: the $device works without it.",
                        style = "ok"
                    ),
                    ANOTHER
                )
            } else {
                page(
                    box(
                        "Saved on the $device",
                        "“${esc(s.name)}” (${channels(s.count)}) is saved on the $device, but not in use yet. " +
                            "To watch it, choose <strong>Use this playlist</strong> on the $device.",
                        style = "ok"
                    ),
                    ANOTHER
                )
            }
        )
        is AddStatus.AlreadySaved -> Response(
            200,
            page(box("Already on the $device", "This $device already has this playlist, saved as “${esc(s.name)}”.", "ok"), ANOTHER)
        )
        is AddStatus.Failed -> Response(200, page(failed(s.message), lastSignIn?.let { signInForm(it) } ?: form(lastLink, lastName)))
    }

    private fun write(out: OutputStream, r: Response) {
        val body = r.html.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ${r.code} ${reasonPhrase(r.code)}\r\n")
            if (body.isNotEmpty()) append("Content-Type: text/html; charset=utf-8\r\n")
            r.location?.let { append("Location: $it\r\n") }
            append("Content-Length: ${body.size}\r\n")
            // The address carries the token: it is not cached, framed or passed on to other sites.
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    private fun sameToken(candidate: String): Boolean =
        MessageDigest.isEqual(candidate.toByteArray(), token.toByteArray())

    // ---- the page ----

    private fun page(status: String?, content: String, refreshSeconds: Int = 0, showTv: Boolean = true): String = """
        <!doctype html>
        <html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="referrer" content="no-referrer">
        ${if (refreshSeconds > 0) "<meta http-equiv=\"refresh\" content=\"$refreshSeconds;url=/$token/status\">" else ""}
        <title>Add channels to ${AppName}</title>
        <style>$CSS</style></head>
        <body><main>
        <h1>Add channels to ${AppName}</h1>
        ${if (showTv) tvBlock() else ""}
        ${status.orEmpty()}
        $content
        </main></body></html>
    """

    private fun tvBlock() = "<p class=\"tv\">Sending to <strong>${esc(tvName)}</strong><br>" +
        "${device.replaceFirstChar { it.uppercase() }} code <strong>$tvCode</strong>: the $device's screen shows the same code.</p>"

    /**
     * The page's first screen: what the provider sent, as the TV asks it, with the same icons and in
     * the same order. With [offerPaste], pasting their whole message is offered under the two, for
     * someone who is not sure which they have.
     */
    private fun chooser(): String = buildString {
        append("<h2 class=\"ask\">What did your provider send you?</h2>")
        append(choice("/$token/signin", KEY_ICON, SIGN_IN_TITLE, "XTREAM", "Live TV, films and series", "server · user · pass"))
        append(choice("/$token/link", LINK_ICON, LINK_TITLE, "M3U", "Live TV", "http://…/list.m3u"))
        if (offerPaste) {
            append("<p class=\"or\">Not sure which?</p>")
            append(choice("/$token/paste", PASTE_ICON, PASTE_TITLE, null, "The $device finds the link, or the user name and password, in it.", null))
        }
    }

    /** One way to send, as a card: its icon, its name and the word providers use, what it brings, and what it looks like. */
    private fun choice(href: String, icon: String, title: String, tag: String?, gives: String, sample: String?) =
        "<a class=\"choice\" href=\"$href\"><span class=\"tile\">$icon</span><span class=\"what\">" +
            (tag?.let { "<span class=\"tag\">$it</span>" } ?: "") +
            "<span class=\"title\">$title</span><span class=\"gives\">${esc(gives)}</span>" +
            (sample?.let { "<span class=\"sample\">${esc(it)}</span>" } ?: "") + "</span></a>"

    /** Above a form: the way that was chosen, and the way back to the others. */
    private fun chosen(icon: String, title: String, tag: String?) =
        "<div class=\"chosen\"><span class=\"tile\">$icon</span><h2>$title${wordTag(tag)}</h2>" +
            "<a href=\"/$token\">Change</a></div>"

    /** The word providers use for a way to send ("XTREAM", "M3U"), beside its name. */
    private fun wordTag(word: String?) = if (word == null) "" else " <span class=\"tag\">$word</span>"

    private fun form(link: String = "", name: String = ""): String = """
        ${chosen(LINK_ICON, LINK_TITLE, "M3U")}
        <form method="post" action="/$token/send" accept-charset="utf-8">
        <label for="link">Playlist link</label>
        <textarea id="link" name="link" inputmode="url" autocapitalize="off" autocomplete="off" autocorrect="off" spellcheck="false" required placeholder="https://…">${esc(link)}</textarea>
        <p class="hint">Paste the link your provider sent. It often ends in .m3u, or has get.php in it.</p>
        <label for="name">Name <span class="opt">(optional)</span></label>
        <input id="name" name="name" maxlength="$MAX_NAME_LENGTH" autocomplete="off" placeholder="For example: Sports package" value="${esc(name)}">
        <p class="hint">Shown only in the ${device}'s Settings, to tell playlists apart.</p>
        <button type="submit">Send to ${device.replaceFirstChar { it.uppercase() }}</button>
        </form>
    """.trimIndent()

    /**
     * The quick setup's third way ([offerPaste]): whatever the provider sent, pasted whole. No name to
     * choose: the provider's address names it, and Settings can rename it later.
     */
    private fun pasteForm(text: String = ""): String = """
        ${chosen(PASTE_ICON, PASTE_TITLE, null)}
        <form method="post" action="/$token/paste" accept-charset="utf-8">
        <label for="message">What your provider sent you</label>
        <textarea id="message" name="message" autocapitalize="off" autocomplete="off" autocorrect="off" spellcheck="false" required placeholder="Paste their whole message, or just the link">${esc(text)}</textarea>
        <p class="hint">Copy the e-mail or message your provider sent, then paste it here. The $device finds the link, or the server address, user name and password, in it.</p>
        <button type="submit">Send to ${device.replaceFirstChar { it.uppercase() }}</button>
        </form>
    """.trimIndent()

    private fun signInForm(sent: SignInForm? = null): String = """
        ${chosen(KEY_ICON, SIGN_IN_TITLE, "XTREAM")}
        <form method="post" action="/$token/signin" accept-charset="utf-8">
        <label for="server">Server address</label>
        <input id="server" name="server" inputmode="url" autocapitalize="off" autocomplete="off" autocorrect="off" spellcheck="false" required placeholder="http://provider.example:8080" value="${esc(sent?.server.orEmpty())}">
        <p class="hint">As your provider wrote it, with the port number if there is one (such as :8080).</p>
        <label for="username">User name</label>
        <input id="username" name="username" autocapitalize="off" autocomplete="off" autocorrect="off" spellcheck="false" required value="${esc(sent?.username.orEmpty())}">
        <label for="password">Password</label>
        <input id="password" name="password" type="password" autocapitalize="off" autocomplete="off" autocorrect="off" spellcheck="false" required value="${esc(sent?.password.orEmpty())}">
        <label for="name">Name <span class="opt">(optional)</span></label>
        <input id="name" name="name" maxlength="$MAX_NAME_LENGTH" autocomplete="off" placeholder="For example: Sports package" value="${esc(sent?.name.orEmpty())}">
        <p class="hint">Shown only in the ${device}'s Settings, to tell playlists apart.</p>
        <button type="submit">Send to ${device.replaceFirstChar { it.uppercase() }}</button>
        </form>
    """.trimIndent()

    private fun codeForm(): String = """
        <form method="post" action="/" accept-charset="utf-8">
        <label for="code">Code on the ${device.replaceFirstChar { it.uppercase() }}</label>
        <input id="code" name="code" inputmode="numeric" autocomplete="off" autocorrect="off" spellcheck="false" required autofocus>
        <p class="hint">The four digits the $device shows beside its name, after the word “code”.</p>
        <button type="submit">Continue</button>
        </form>
        <p class="switch">With a phone, you can scan the square code on the $device's screen instead: then there is nothing to type.</p>
    """.trimIndent()

    private fun tooManyCodes() = box(
        "Too many wrong codes",
        "For safety, the $device has stopped phone setup. Start it again on the $device " +
            "(<strong>Show a new code</strong>, or <strong>Start again</strong> in Settings), then type the new code it shows.",
        style = "bad"
    )

    private fun expired() = "<div class=\"status bad\"><h2>This link no longer works</h2>" +
        (if (offerPaste) {
            "<p>Phone setup ends when the $device leaves its screen, and after 15 minutes. Scan the code the $device " +
                "shows now. If it shows none, choose <strong>Show a new code</strong> there, or " +
                "<strong>${if (device == "TV") "Use your phone" else "Send it from another phone"}</strong> in Settings → Playlists.</p></div>"
        } else {
            "<p>Phone setup ends when the $device leaves its screen. On the $device, choose " +
                "<strong>${if (device == "TV") "Use your phone" else "Send it from another phone"}</strong> again and scan the new code.</p></div>"
        }) + "<p class=\"switch\">No camera? <a href=\"/\">Type the four-digit code the $device shows</a></p>"

    private fun failed(message: String) =
        box("Not added", "${esc(message)} Nothing on the $device was changed.", style = "bad")

    private fun box(title: String, html: String, style: String) =
        "<div class=\"status $style\"><h2>$title</h2><p>$html</p></div>"

    private fun channels(count: Int) =
        if (count == 1) "1 channel" else "${NumberFormat.getIntegerInstance().format(count)} channels"

    private companion object {
        /** Tried first so the address stays the same between sessions; any free port otherwise. */
        const val PREFERRED_PORT = 8790
        const val BACKLOG = 8
        const val MAX_CONNECTIONS = 4
        const val READ_TIMEOUT_MS = 10_000
        const val MAX_HEADER_BYTES = 8 * 1024

        /**
         * A playlist link with its user name and password runs to a few hundred characters; a
         * provider's whole message, pasted, to a few thousand, each sent as up to twelve bytes (an
         * emoji is four, each written %XX).
         */
        const val MAX_BODY_BYTES = 64 * 1024
        const val MAX_NAME_LENGTH = 60

        /** About one chance in 1,800 for someone trying codes, before the session ends. */
        const val MAX_WRONG_CODES = 5

        /** The first byte of a TLS handshake: a browser trying https:// on this http:// port. */
        const val TLS_HANDSHAKE = 0x16

        const val ANOTHER = "<p><a href=\"./\">Add another playlist</a></p>"

        // The ways to send, named as the TV names them.
        const val SIGN_IN_TITLE = "A user name and password"
        const val LINK_TITLE = "A playlist link"
        const val PASTE_TITLE = "Paste their whole message"

        // The TV's own icons (res/drawable ic_key, ic_link, ic_paste: Material Icons, Apache License 2.0).
        const val KEY_ICON = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M12.65,10C11.83,7.67 9.61,6 7,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6c2.61,0 4.83,-1.67 5.65,-4H17v4h4v-4h2v-4H12.65zM7,14c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z\"/></svg>"
        const val LINK_ICON = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4V7H7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h4v-1.9H7c-1.71,0 -3.1,-1.39 -3.1,-3.1zM8,13h8v-2H8v2zM17,7h-4v1.9h4c1.71,0 3.1,1.39 3.1,3.1s-1.39,3.1 -3.1,3.1h-4V17h4c2.76,0 5,-2.24 5,-5s-2.24,-5 -5,-5z\"/></svg>"
        const val PASTE_ICON = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M19,2h-4.18C14.4,0.84 13.3,0 12,0c-1.3,0 -2.4,0.84 -2.82,2H5c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM12,2c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM19,20H5V4h2v3h10V4h2v16z\"/></svg>"

        const val CSS =
            ":root{color-scheme:light dark;--bg:#f3f5f8;--card:#fff;--text:#14181f;--muted:#4d5866;" +
                "--accent:#0a6fae;--on-accent:#fff;--ok:#16723a;--bad:#b3261e;--border:#c6cfda;--faint:rgba(10,111,174,.12)}" +
                "@media (prefers-color-scheme:dark){:root{--bg:#0b0f16;--card:#151c27;--text:#f2f4f7;" +
                "--muted:#b0bac6;--accent:#2ec4f3;--on-accent:#00131c;--ok:#62d38f;--bad:#ff8a80;--border:#2e3a4b;" +
                "--faint:rgba(46,196,243,.16)}}" +
                "*{box-sizing:border-box}" +
                "body{margin:0;background:var(--bg);color:var(--text);" +
                "font:18px/1.45 system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}" +
                "main{max-width:34rem;margin:0 auto;padding:24px 16px 40px}" +
                "h1{font-size:1.6rem;line-height:1.2;margin:0 0 14px}" +
                ".tv{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:12px 16px;margin:0 0 20px}" +
                "label{display:block;font-weight:600;margin:18px 0 6px}" +
                ".opt{font-weight:400;color:var(--muted)}" +
                "textarea,input{display:block;width:100%;font:inherit;padding:12px;border:2px solid var(--border);" +
                "border-radius:10px;background:var(--card);color:var(--text)}" +
                "textarea{min-height:7rem;resize:vertical;word-break:break-all}" +
                "textarea:focus,input:focus{outline:none;border-color:var(--accent)}" +
                ".hint{color:var(--muted);font-size:.95rem;margin:6px 0 0}" +
                ".switch{margin:22px 0 0}" +
                "button{display:block;width:100%;margin:26px 0 0;padding:16px;font:inherit;font-weight:700;" +
                "font-size:1.15rem;border:0;border-radius:12px;background:var(--accent);color:var(--on-accent)}" +
                ".status{border:2px solid var(--border);border-radius:12px;background:var(--card);padding:14px 16px;margin:0 0 20px}" +
                ".status h2{font-size:1.25rem;margin:0 0 6px}.status p{margin:0}" +
                ".ok{border-color:var(--ok)}.ok h2{color:var(--ok)}" +
                ".bad{border-color:var(--bad)}.bad h2{color:var(--bad)}" +
                "a{color:var(--accent);font-weight:600}" +
                ".ask{font-size:1.25rem;margin:0 0 12px}" +
                ".choice{display:flex;gap:14px;align-items:flex-start;padding:16px;margin:0 0 12px;" +
                "border:2px solid var(--border);border-radius:16px;background:var(--card);color:var(--text);" +
                "font-weight:400;text-decoration:none}" +
                ".choice:hover,.choice:focus,.choice:active{border-color:var(--accent);outline:none}" +
                ".tile{flex:none;display:flex;align-items:center;justify-content:center;width:48px;height:48px;" +
                "border-radius:13px;background:var(--faint);color:var(--accent)}" +
                ".tile svg{width:28px;height:28px;fill:currentColor}" +
                ".what{flex:1;min-width:0}" +
                ".title{display:block;font-size:1.1rem;font-weight:700}" +
                ".tag{display:inline-block;font-size:.72rem;font-weight:700;letter-spacing:.08em;color:var(--accent);" +
                "vertical-align:middle}" +
                ".choice .tag{display:block;margin:0 0 2px}" +
                ".gives{display:block;color:var(--muted);font-size:.95rem}" +
                ".sample{display:block;margin-top:8px;padding:5px 9px;border-radius:8px;background:var(--bg);" +
                "color:var(--muted);font:14px/1.4 ui-monospace,Menlo,Consolas,monospace;overflow:hidden;" +
                "text-overflow:ellipsis;white-space:nowrap}" +
                ".or{margin:22px 0 8px;color:var(--muted);font-weight:600}" +
                ".chosen{display:flex;align-items:center;gap:12px;margin:0 0 4px}" +
                ".chosen h2{flex:1;font-size:1.2rem;margin:0}"

        private const val TOKEN_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"

        /** 12 characters of 31: about 59 bits, for a session that lasts minutes. */
        fun randomToken(): String {
            val random = SecureRandom()
            return String(CharArray(12) { TOKEN_ALPHABET[random.nextInt(TOKEN_ALPHABET.length)] })
        }

        fun parseForm(body: String): Map<String, String>? = try {
            body.split('&').filter { it.isNotEmpty() }.associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
        } catch (_: IllegalArgumentException) {
            null
        }

        fun esc(s: String): String = buildString(s.length) {
            for (c in s) {
                when (c) {
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '&' -> append("&amp;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(c)
                }
            }
        }

        fun reasonPhrase(code: Int) = when (code) {
            200 -> "OK"
            303 -> "See Other"
            400 -> "Bad Request"
            else -> "Not Found"
        }

        fun closeQuietly(socket: Socket) {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }
}

/**
 * The TV's address on the home network, which the phone reaches it at, or null when the TV is not
 * on a network. The active network's own address comes first: a box can have Wi-Fi and a cable.
 */
fun localNetworkAddress(context: Context): String? {
    val fromActive = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm?.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it.isLanIpv4() }
    } catch (_: Exception) {
        null
    }
    val address = fromActive ?: try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it.isLanIpv4() }
    } catch (_: Exception) {
        null
    }
    return address?.hostAddress
}

private fun InetAddress.isLanIpv4() = this is Inet4Address && !isLoopbackAddress && !isLinkLocalAddress

/** The name the TV goes by in its own settings ("Living room TV"), else its maker and model. */
fun tvDisplayName(context: Context): String {
    // Settings.Global.DEVICE_NAME, which Android 7.1 added; on 7.0 the read simply finds nothing.
    val named = try {
        Settings.Global.getString(context.contentResolver, "device_name")
    } catch (_: Exception) {
        null
    }
    if (!named.isNullOrBlank()) return named.trim()
    val model = Build.MODEL.orEmpty().trim()
    val maker = Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.uppercase() }
    return when {
        model.isEmpty() -> "this TV"
        maker.isEmpty() || model.startsWith(maker, ignoreCase = true) -> model
        else -> "$maker $model"
    }
}
