package com.fluxtv.app.util

/** What a hidden password reads as. */
private const val HIDDEN = "***"

/**
 * An address's scheme at its start, and the slashes after it, however many: OkHttp opens
 * "http:/server/…", "http:server/…" and "http:///server/…" as "http://server/…", so a playlist can
 * hold any of them.
 */
private val SCHEME = Regex("""^\s*([A-Za-z][A-Za-z0-9+.\-]*):[/\\]*""")

/** Schemes of files and documents on the device: their paths name folders, never an account. */
private val LOCAL_SCHEMES = setOf("file", "content")

/**
 * The path of a stream on an Xtream Codes panel: /live/USER/PASS/123.ts, /movie/USER/PASS/456.mkv,
 * /series/USER/PASS/789.mkv, /timeshift/USER/PASS/120/2026-12-02:20-00/123.ts. Group 1 is what comes
 * before the password, and a segment always follows it. A doubled slash (a playlist built as
 * "server/" + "/live/…") is allowed, as the panel's web server allows it.
 */
private val XTREAM_PATH = Regex("""^(/+(?:live|movie|series|timeshift)/+[^/]+/+)[^/]+(?=/)""", RegexOption.IGNORE_CASE)

/**
 * The older form of a channel's path, /USER/PASS/123: the stream's number last, an extension allowed,
 * and in text the punctuation after it. An ordinary path of that shape (/2026/12/02) loses its middle
 * segment too, which costs nothing where these are shown.
 */
private val LEGACY_PATH = Regex("""^(/+[^/]+/+)[^/]+(?=/+\d+(?:\.\w+)?[^\w/]*$)""")

/**
 * password=… or pass=… in a query, the name whole (not bypass=, passkey=). ";" before the name is
 * read as "&" is, which also covers an "&amp;" left in text. The value runs to the next "&" or the
 * fragment, through anything else, a "|" included: no part of a password is ever left showing; at
 * worst, what follows it is hidden with it.
 */
private val QUERY_PASSWORD = Regex("""([?&;](?:password|pass)=)[^&#]+""", RegexOption.IGNORE_CASE)

/** An address in text: from its scheme to the next space (see [addressEnd]). */
private val ADDRESS_IN_TEXT = Regex("""(?<![A-Za-z0-9+.\-])[A-Za-z][A-Za-z0-9+.\-]*://\S+""")

/** Brackets and quotes an address in text can stand between, and what closes each. */
private const val OPENERS = "([{<\"'"
private const val CLOSERS = ")]}>\"'"

/**
 * [address] with its password replaced by "***", and nothing else changed: for what FluxTV writes
 * down about a channel or a playlist, the Diagnostics history above all (REQ-SEC). A provider whose
 * server runs an Xtream Codes panel puts the account's user name and password in every address it
 * hands out. Hidden are:
 *
 * - the password in a stream's path: /live/USER/PASS/123.ts (or .m3u8, or no extension), and
 *   /movie/…, /series/… and /timeshift/… alike;
 * - the older form of a channel's path, /USER/PASS/123, the password before the stream's number;
 * - the value of password= and pass= in the query, as playlist and guide links carry them
 *   (get.php?username=USER&password=PASS&type=m3u_plus, xmltv.php?username=USER&password=PASS);
 * - the password in user:pass@server.
 *
 * The server, the port, the user name, the stream's number and its extension stay: they tell one
 * account and channel from another, which is what troubleshooting needs. An empty password stays
 * empty, which is worth seeing. A path is only read as Xtream's in an address on the network, not in
 * a file: or content: one. An address with no password in it comes back as it is (the very string,
 * so that a channel named after it takes no more memory), and one hidden once comes back the same.
 *
 * Never throws: should the address be beyond reading, all of it is hidden instead.
 */
fun hidePassword(address: String): String = try {
    hideIn(address).let { if (it == address) address else it }
} catch (_: RuntimeException) {
    HIDDEN
}

/**
 * [text] with the password of every address in it hidden as [hidePassword] hides it: for text that
 * may hold addresses among other words, such as an error's text, a history line, or a channel's name
 * (an entry the playlist gives no name is named after its address). An address starts at its scheme
 * ("http://") and ends at the next space, or, when a bracket or quote opened just before it, at the
 * one that closes it, so that "Preparing BBC One (http://…)." keeps its ")." Text cannot say where
 * an address with a space in it ends: it is taken to end at the space.
 *
 * Never throws either, as it runs when the saved channels are read at start-up: should the text be
 * beyond reading, all of it is hidden instead.
 */
fun hidePasswordsIn(text: String): String {
    if ("://" !in text) return text
    return try {
        ADDRESS_IN_TEXT.replace(text) { found ->
            val run = found.value
            val end = addressEnd(run, text.getOrNull(found.range.first - 1))
            hidePassword(run.substring(0, end)) + run.substring(end)
        }
    } catch (_: RuntimeException) {
        HIDDEN
    }
}

private fun hideIn(address: String): String {
    val scheme = SCHEME.find(address)
    if (scheme == null) {
        // No server, so no user name and password before it, nor a path to read as Xtream's.
        val query = address.indexOf('?')
        return if (query < 0) address else address.substring(0, query) + hideQuery(address.substring(query))
    }
    val authorityStart = scheme.range.last + 1
    val pathStart = address.indexOfAny(charArrayOf('/', '?', '#'), authorityStart).let { if (it < 0) address.length else it }
    // A "|" ends the path as it ends the address the player opens (streamAddress): Kodi's headers follow.
    val pathEnd = address.indexOfAny(charArrayOf('?', '#', '|'), pathStart).let { if (it < 0) address.length else it }
    val path = address.substring(pathStart, pathEnd)
    val local = scheme.groupValues[1].lowercase() in LOCAL_SCHEMES
    return address.substring(0, authorityStart) +
        hideUserInfo(address.substring(authorityStart, pathStart)) +
        (if (local) path else hidePath(path)) +
        hideQuery(address.substring(pathEnd))
}

/** user:pass@server:port → user:***@server:port. The last "@" ends it, as browsers read one in a password. */
private fun hideUserInfo(authority: String): String {
    val at = authority.lastIndexOf('@')
    val colon = authority.indexOf(':')
    return if (colon in 0 until at - 1) authority.substring(0, colon + 1) + HIDDEN + authority.substring(at) else authority
}

private fun hidePath(path: String): String {
    val form = if (XTREAM_PATH.containsMatchIn(path)) XTREAM_PATH else LEGACY_PATH
    return form.replaceFirst(path, "\$1$HIDDEN")
}

private fun hideQuery(rest: String): String = QUERY_PASSWORD.replace(rest, "\$1$HIDDEN")

/**
 * Where the address that starts [run] ends, [before] being the character in front of it: at the end
 * of [run], unless a bracket or quote was opened just before it and [run] ends with what closes it,
 * punctuation allowed after that.
 */
private fun addressEnd(run: String, before: Char?): Int {
    val kind = if (before == null) -1 else OPENERS.indexOf(before)
    if (kind < 0) return run.length
    var end = run.length
    while (end > 0 && run[end - 1] in ".,;:!?") end--
    return if (end > 0 && run[end - 1] == CLOSERS[kind]) end - 1 else run.length
}
