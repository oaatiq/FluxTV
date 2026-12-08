package com.fluxtv.app.data.xtream

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The sign-in found in a provider's message: whichever of the server address, user name and password
 * it was found to hold, the others null. [server] is written out in full ("http://provider.tv:8080").
 */
data class FoundSignIn(val server: String?, val username: String?, val password: String?) {
    /** All three: enough to sign in with. */
    val complete: Boolean get() = server != null && username != null && password != null

    /**
     * What was found and what is left to type, in words: "Found the server and user name. Type the
     * password." Settings says it above the fields a paste filled in, and the phone page above its own.
     */
    val said: String
        get() {
            val names = listOfNotNull(
                "server".takeIf { server != null },
                "user name".takeIf { username != null },
                "password".takeIf { password != null }
            )
            val missing = listOfNotNull(
                "server address".takeIf { server == null },
                "user name".takeIf { username == null },
                "password".takeIf { password == null }
            )
            val have = "Found the ${inWords(names)}"
            return if (missing.isEmpty()) have else "$have. Type the ${inWords(missing)}."
        }

    // Never the password: like an XtreamLogin, this can end up in a message or a log.
    override fun toString(): String = "FoundSignIn($server, $username)"
}

/** "a", "a and b", "a, b and c". */
private fun inWords(items: List<String>): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
}

/**
 * Reads the message a provider sent (an email, a WhatsApp or Telegram message, a web page) for what
 * FluxTV needs, so that it can be pasted whole instead of copied a line at a time. Providers write the
 * details in many ways ("Username:", "User :", "👤 *Login*: …", "Mot de passe", "كلمة المرور"…), and
 * most add the account's M3U link, which holds all three.
 *
 * Nothing is done with what it finds but fill in the form: the details are checked and signed in to
 * only when the person presses the button, as if typed.
 */
object ProviderMessage {

    /** The sign-in in [text]; null when it holds none of the three. */
    fun signIn(text: String): FoundSignIn? {
        val clean = normalise(text)
        val links = links(clean)
        // A panel's link holds all three, in a way that cannot be misread: it comes first.
        links.firstNotNullOfOrNull { accountIn(it) }?.let { return it }

        val server = values(clean, SERVER_LABELS).firstNotNullOfOrNull { serverAddress(it) }
            // An address on a line of its own ("🌐 http://line.provider.tv:8080"), with nothing after the port.
            ?: links.firstNotNullOfOrNull { link -> serverAddress(link)?.takeIf { it.toHttpUrlOrNull()?.encodedPath == "/" } }
        val username = values(clean, USER_LABELS).firstNotNullOfOrNull { cleanToken(it, endPunctuation = true) }
        val password = values(clean, PASSWORD_LABELS).firstNotNullOfOrNull { cleanToken(it, endPunctuation = false) }
        if (server == null && username == null && password == null) return null
        return FoundSignIn(server, username, password)
    }

    /** The first web address in [text]: a playlist link copied with the words around it. */
    fun firstLink(text: String): String? = links(normalise(text)).firstOrNull()

    /** Every web address in [text], in its order, as [firstLink] reads the first. */
    fun allLinks(text: String): List<String> = links(normalise(text))

    // ---- reading ----

    /** Panel files whose link carries the account (get.php is the M3U playlist providers send). */
    private val PANEL_FILES = setOf("get.php", "player_api.php", "xmltv.php", "panel_api.php")

    private val SERVER_LABELS = listOf(
        "server url", "server address", "server", "host", "dns", "portal url", "portal", "panel url", "panel",
        "xtream url", "url", "link", "address", "domain",
        "adresse du serveur", "serveur", "lien", "servidor", "enlace", "السيرفر", "سيرفر", "الخادم", "الرابط"
    )
    private val USER_LABELS = listOf(
        "username", "user name", "user id", "userid", "user", "login",
        "nom d'utilisateur", "nom d’utilisateur", "utilisateur", "identifiant", "usuario", "benutzername", "benutzer",
        "اسم المستخدم", "المستخدم", "يوزر"
    )
    private val PASSWORD_LABELS = listOf(
        "password", "passwort", "passwd", "pass", "pwd", "pw",
        "mot de passe", "mdp", "contraseña", "contrasena", "clave", "senha",
        "كلمة المرور", "كلمه المرور", "كلمة السر", "الباسورد", "باسورد"
    )

    private val LINK = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)

    /**
     * What follows one of [labels] and its separator ("User : john", "Password = x", "Host -> h.tv",
     * "**Username:** john"), in the order the text gives them. The label must not be part of a longer
     * word ("username" is not "user"+"name:", "passport" is not a password), may say more in brackets
     * ("Password (case sensitive):") or after a slash ("Host / URL:").
     */
    private fun values(text: String, labels: List<String>): List<String> {
        // The labels are words, without a sign a pattern would read; a space in one is any space.
        val alternatives = labels.sortedByDescending { it.length }.joinToString("|") { it.replace(" ", "\\s+") }
        val pattern = Regex(
            // Not inside a word, nor a link's query or path ("?username=", "/user/").
            "(?<![\\p{L}\\p{N}?&=/])(?:$alternatives)" +
                "(?:\\s*\\([^)\\n]{0,40}\\))?" +
                "(?:\\s*/\\s*\\p{L}+(?:\\s\\p{L}+)?)?" +
                "[*_]*(?:\\s*[:=：]+|\\s+(?:-+|–|—|→|->|=>|»)(?=\\s))" +
                // The value, on the same line or the next ("Username:⏎john"), past a bold mark.
                "[ \\t]*(?:\\r?\\n[ \\t]*)?(?:[*_`~]+[ \\t]*)?" +
                "([^\\s]+)",
            RegexOption.IGNORE_CASE
        )
        return pattern.findAll(text).map { it.groupValues[1] }.toList()
    }

    /** Every web address in [text], without the punctuation of the sentence around it. */
    private fun links(text: String): List<String> =
        LINK.findAll(text).map { it.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '*', '_', '>') }.toList()

    /** The account a panel's link carries, all three found at once. */
    private fun accountIn(link: String): FoundSignIn? {
        val url = link.toHttpUrlOrNull() ?: return null
        if (url.pathSegments.lastOrNull()?.lowercase() !in PANEL_FILES) return null
        val username = url.queryParameter("username")?.takeIf { it.isNotBlank() } ?: return null
        val password = url.queryParameter("password")?.takeIf { it.isNotBlank() } ?: return null
        val server = XtreamLogin.parseServer(link)?.toString()?.removeSuffix("/") ?: return null
        return FoundSignIn(server, username, password)
    }

    /**
     * [value] as a server address, written out in full; null for what is not one: a word ("Smart
     * IPTV"), or a playlist's own link (".../list.m3u"), since a panel sits at a host, under a folder at
     * most. A panel file at its end is let go of, as when typed.
     */
    private fun serverAddress(value: String): String? {
        val token = cleanToken(value, endPunctuation = true) ?: return null
        val url = XtreamLogin.parseServer(token) ?: return null
        // "me@mail.example" is an email address, not a server.
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.pathSegments.any { it.contains('.') }) return null
        if (!url.host.contains('.') && url.host != "localhost") return null
        return url.toString().removeSuffix("/")
    }

    /**
     * [value] without what a message wraps it in: quotes, `code` or *bold* marks around it, and, for
     * what cannot end in one ([endPunctuation]: a user name, an address), the comma or full stop of the
     * sentence. A password keeps whatever it ends with, but its wrapping.
     */
    private fun cleanToken(value: String, endPunctuation: Boolean): String? {
        var token = value
        for (mark in listOf("**", "__", "*", "_", "`", "~", "\"", "'")) {
            if (token.length > 2 * mark.length && token.startsWith(mark) && token.endsWith(mark)) {
                token = token.substring(mark.length, token.length - mark.length)
            }
        }
        token = token.trim('“', '”', '‘', '’', '«', '»', '<', '>', '[', ']')
        if (endPunctuation) token = token.trimEnd(',', ';', '.', '!', '?', ')')
        return token.takeIf { it.isNotEmpty() && it.any(Char::isLetterOrDigit) }
    }

    /**
     * The text as a message app or a web page hands it over, made plain: "&amp;" in a link copied from
     * an email, no-break and zero-width spaces, and a full-width colon.
     */
    private fun normalise(text: String): String = text
        .replace("&amp;", "&")
        .replace(' ', ' ')
        .replace(' ', ' ')
        .replace("​", "")
        .replace("‎", "")
        .replace("‏", "")
        .replace("﻿", "")
}
