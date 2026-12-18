package com.fluxtv.app.data.xtream

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * An account with an IPTV provider whose server is an Xtream Codes panel (or one of the panels that
 * copy its interface): the server's address, and the account's user name and password, which is all
 * such a provider gives its customers. The panel's M3U playlist (get.php), programme guide
 * (xmltv.php) and player interface (player_api.php) all sit at [server] and take the same two.
 *
 * FluxTV saves an account as its get.php link ([link]), so it is one string like any other playlist:
 * Settings, the phone page and older FluxTVs (which load it as an M3U playlist) all keep working.
 * [PlaylistFetcher][com.fluxtv.app.data.remote.PlaylistFetcher] recognises such a link and loads the
 * live channels through the player interface instead (see [XtreamClient]).
 */
class XtreamLogin private constructor(
    /** "http://provider.example:8080", with the path the panel sits under if it has one; no "/" at the end. */
    val server: HttpUrl,
    val username: String,
    val password: String,
    /** The stream format the link asks for: "ts", "m3u8", or null when it names none. */
    val output: String?
) {
    /** The address of one of the panel's files ("get.php"), without a query. */
    private fun file(name: String): HttpUrl.Builder = server.newBuilder().addPathSegment(name)

    /** The get.php link FluxTV saves this account as: the panel's M3U playlist of it. */
    fun link(): String = file("get.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .addQueryParameter("type", "m3u_plus")
        .addQueryParameter("output", output ?: "ts")
        .build()
        .toString()

    /**
     * The playlist link to read this account's live channels from when its player interface could
     * not be used: [given] when it already is a playlist, else this account's own ([link]) — a
     * player_api.php address pasted in place of the playlist answers with JSON, which is no playlist.
     * The address's stream format ([output]) is kept.
     */
    fun m3uLink(given: String): String =
        if (given.substringBefore('?').substringAfterLast('/').lowercase() == "player_api.php") link() else given

    /** The player interface, for [action] ("get_live_streams"), or the sign-in itself without one. */
    fun api(action: String? = null): HttpUrl = file("player_api.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .apply { if (action != null) addQueryParameter("action", action) }
        .build()

    /** The account's programme guide (XMLTV). */
    fun guideUrl(): String = file("xmltv.php")
        .addQueryParameter("username", username)
        .addQueryParameter("password", password)
        .build()
        .toString()

    /**
     * A live channel's address, as the panel's own get.php writes it: /live/user/password/id.ext. The
     * user name and password go in as they are; only characters an address cannot carry are encoded.
     */
    fun liveUrl(streamId: String, extension: String): String = streamUrl("live", streamId, extension)

    /** A film's address: /movie/user/password/id.ext, [extension] being its file type ("mp4", "mkv"). */
    fun movieUrl(streamId: String, extension: String?): String = streamUrl("movie", streamId, fileType(extension))

    /** An episode's address: /series/user/password/id.ext. */
    fun episodeUrl(episodeId: String, extension: String?): String = streamUrl("series", episodeId, fileType(extension))

    private fun streamUrl(kind: String, id: String, extension: String): String = server.newBuilder()
        .addPathSegment(kind)
        .addPathSegment(username)
        .addPathSegment(password)
        .addPathSegment("$id.$extension")
        .build()
        .toString()

    /** A file type as a panel gives it, or "mp4" when it gives none or something that is not one. */
    private fun fileType(extension: String?): String =
        extension?.trim()?.removePrefix(".")?.lowercase()?.takeIf { it.isNotEmpty() && it.length <= 8 && it.all(Char::isLetterOrDigit) }
            ?: "mp4"

    /** The server as Settings shows it: "http://provider.example:8080", without the account. */
    val serverLabel: String get() = server.toString().removeSuffix("/")

    /** The same server and user name: the same account, whatever else its link says. */
    fun sameAccount(other: XtreamLogin): Boolean =
        server.scheme == other.server.scheme &&
            server.host == other.server.host &&
            server.port == other.server.port &&
            server.pathSegments.filter { it.isNotEmpty() } == other.server.pathSegments.filter { it.isNotEmpty() } &&
            username == other.username

    /** The same account with another user name, password or server, keeping the stream format. */
    fun withSignIn(newServer: HttpUrl, newUsername: String, newPassword: String): XtreamLogin =
        XtreamLogin(newServer, newUsername, newPassword, output)

    // Never the password: an account can end up in a message or a log by way of its toString.
    override fun toString(): String = "XtreamLogin($serverLabel, $username)"

    companion object {
        private val PANEL_FILES = setOf("get.php", "player_api.php")
        private val NOT_PART_OF_SERVER = setOf("get.php", "player_api.php", "xmltv.php", "panel_api.php")

        /**
         * The account a link signs in to: a panel's get.php link (what providers send) or its
         * player_api.php address, with a user name and password. Null for any other link.
         */
        fun fromLink(link: String): XtreamLogin? {
            val url = link.trim().toHttpUrlOrNull() ?: return null
            val file = url.pathSegments.lastOrNull()?.lowercase() ?: return null
            if (file !in PANEL_FILES) return null
            val username = url.queryParameter("username")?.takeIf { it.isNotEmpty() } ?: return null
            val password = url.queryParameter("password")?.takeIf { it.isNotEmpty() } ?: return null
            return XtreamLogin(serverOf(url), username, password, outputOf(url.queryParameter("output")))
        }

        /**
         * An account typed in, or sent from a phone: [server] as the provider gave it ("provider.tv:8080"
         * will do: http:// is assumed, as panels are mostly plain http). A whole get.php link pasted as
         * the server gives its own account, when no user name and password were typed. Null when the
         * server is not an address, or the user name or password is missing.
         */
        fun fromParts(server: String, username: String, password: String): XtreamLogin? {
            val user = username.trim()
            val pass = password.trim()
            if (user.isEmpty() && pass.isEmpty()) fromLink(withScheme(server))?.let { return it }
            if (user.isEmpty() || pass.isEmpty()) return null
            return XtreamLogin(parseServer(server) ?: return null, user, pass, output = null)
        }

        /**
         * The server address typed in, cleaned up: http:// when no scheme is given, and without a
         * query, a "/" at the end, or the panel file a pasted link ends in. Null when it is not an
         * http or https address.
         */
        fun parseServer(typed: String): HttpUrl? {
            val url = withScheme(typed).toHttpUrlOrNull() ?: return null
            return serverOf(url)
        }

        private fun withScheme(typed: String): String {
            // A pasted address can bring a line break or spaces along; an address has none of its own.
            val clean = typed.filterNot { it.isWhitespace() }
            if (clean.isEmpty()) return clean
            return if (clean.contains("://")) clean else "http://$clean"
        }

        /** [url] without its query, its panel file and the empty segments at its end. */
        private fun serverOf(url: HttpUrl): HttpUrl {
            val segments = url.pathSegments.toMutableList()
            while (segments.isNotEmpty() && (segments.last().isEmpty() || segments.last().lowercase() in NOT_PART_OF_SERVER)) {
                segments.removeAt(segments.size - 1)
            }
            val builder = url.newBuilder().query(null).fragment(null).encodedPath("/")
            for (segment in segments) builder.addPathSegment(segment)
            return builder.build()
        }

        /** "ts" and "mpegts" are MPEG-TS, "m3u8" and "hls" HLS; anything else names no format FluxTV picks. */
        internal fun outputOf(value: String?): String? = when (value?.trim()?.lowercase()) {
            "ts", "mpegts" -> "ts"
            "m3u8", "hls" -> "m3u8"
            else -> null
        }
    }
}
