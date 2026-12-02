package com.fluxtv.app.data.xtream

import com.fluxtv.app.data.m3u.M3uEntry
import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import com.fluxtv.app.data.remote.FetchResult
import com.fluxtv.app.data.remote.headerValue
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeToSequence
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** The account as the provider's panel describes it when FluxTV signs in. */
data class XtreamAccount(
    /** The panel's word for the account's state: "Active", "Expired", "Banned", "Disabled"… */
    val status: String,
    /** When the subscription ends; null for one that does not. */
    val expiresAtMs: Long?,
    val trial: Boolean,
    /** The streams open on the account now, on every device together; null when the panel does not say. */
    val activeConnections: Int?,
    /** How many streams it may have open at once; null when the panel does not say or sets no limit. */
    val maxConnections: Int?,
    /** The stream formats the account may use ("ts", "m3u8"…); empty when the panel does not list them. */
    val outputs: List<String>
)

/** Why an account's channels cannot be had, in terms Settings can explain. */
sealed class AccountProblem {
    /** The panel does not know this user name and password: it answered "auth": 0. */
    data object WrongLogin : AccountProblem()

    /** The subscription has ended: on [endedAtMs], when the panel says. */
    data class Ended(val endedAtMs: Long?) : AccountProblem()

    /** The provider has stopped the account. [status] is the panel's word for it ("Banned", "Disabled"). */
    data class Stopped(val status: String) : AccountProblem()

    /** The server could not be reached: no connection, no answer in time, or a broken one. */
    data object Unreachable : AccountProblem()

    /** Signed in, but the account has no live channels. */
    data object NoLiveChannels : AccountProblem()
}

/** How signing in to an account went. */
sealed class SignIn {
    data class Accepted(val account: XtreamAccount) : SignIn()

    /** The panel answered, and the account cannot be used. */
    data class Refused(val problem: AccountProblem) : SignIn()

    /** The server could not be reached. [reason] is for the history. */
    data class Unreachable(val reason: String) : SignIn()

    /**
     * The server answered, but not as a panel's player interface does (an error, or something other
     * than its JSON). Its get.php may still work: some servers offer nothing else.
     */
    data class NoInterface(val reason: String, val httpCode: Int? = null) : SignIn()
}

/** An account's live channels, or why the panel would not list them. */
sealed class LiveList {
    /** [entries] in the panel's order. [listed]: how many the panel listed, adult channels included. */
    data class Channels(val entries: List<M3uEntry>, val listed: Int) : LiveList()
    data class Unreachable(val reason: String) : LiveList()
    data class NoInterface(val reason: String, val httpCode: Int? = null) : LiveList()
}

/**
 * Talks to a provider's Xtream Codes panel through its player interface (player_api.php), the way
 * IPTV apps sign in with a server, user name and password.
 *
 * Only the live channels are read: get.php, the panel's M3U playlist, also lists every film and every
 * episode of every series as a channel, which makes a large account's playlist many times the size,
 * far too much for some TV boxes, and fills the channel list with things that are not channels.
 *
 * The channels come out as the same entries get.php gives for them, with the same names, groups,
 * logos, guide ids and addresses (/live/user/password/id.ts), so a channel is the same channel either
 * way: its number, favorite mark and last-channel mark are kept when an account saved as an M3U link
 * is loaded this way, and back. Channels the provider marks as adult are left out.
 *
 * Panels differ in the details, and the reading is lenient: numbers may come as text or as numbers,
 * values may be missing or null, and the answer may start with a byte order mark.
 */
class XtreamClient(private val baseClient: () -> OkHttpClient) {

    // Signing in is a short answer: a server that does not give it within 45 s is reported, rather
    // than kept waiting on for the minutes a channel list can take.
    private val signInClient by lazy { baseClient().newBuilder().callTimeout(45, TimeUnit.SECONDS).build() }

    // Built on first use, which is a refresh on a background thread. A large account's channel list
    // runs to megabytes, and over a slow line it may take minutes, like a playlist.
    private val listClient by lazy { baseClient().newBuilder().callTimeout(10, TimeUnit.MINUTES).build() }

    /** Signs in to [login]: how the account stands, as the panel says. */
    fun signIn(login: XtreamLogin, userAgent: String = DEFAULT_USER_AGENT): SignIn {
        val answer = try {
            readSmall(signInClient, login.api(), userAgent)
        } catch (e: IOException) {
            return SignIn.Unreachable(e.message ?: e.javaClass.simpleName)
        }
        val text = when (answer) {
            is Small.Failed -> return SignIn.NoInterface(answer.reason, answer.httpCode)
            is Small.Text -> answer.text
        }
        val root = parse(text) as? JsonObject ?: return SignIn.NoInterface("not a sign-in answer")
        val user = root["user_info"] as? JsonObject ?: return SignIn.NoInterface("no account in the answer")
        val auth = user["auth"]
        if (auth.number() == 0L || auth.text().equals("false", ignoreCase = true)) {
            return SignIn.Refused(AccountProblem.WrongLogin)
        }
        val account = XtreamAccount(
            status = user["status"].text() ?: "Active",
            // Seconds since 1970; 0 or nothing for an account that does not end.
            expiresAtMs = user["exp_date"].number()?.takeIf { it > 0 }?.let { it * 1000 },
            trial = user["is_trial"].flag(),
            activeConnections = user["active_cons"].number()?.toInt(),
            maxConnections = user["max_connections"].number()?.toInt()?.takeIf { it > 0 },
            outputs = (user["allowed_output_formats"] as? JsonArray).orEmpty().mapNotNull { it.text()?.lowercase() }
        )
        return when (account.status.lowercase()) {
            // The date only once it has passed: a panel may call an account expired with its end date
            // still to come (ended by hand, or the TV's clock is wrong), and "ended on" a date to come
            // would mislead.
            "expired" -> SignIn.Refused(AccountProblem.Ended(account.expiresAtMs?.takeIf { it <= System.currentTimeMillis() }))
            in STOPPED_STATUSES -> SignIn.Refused(AccountProblem.Stopped(account.status))
            // "Active", or a word FluxTV does not know, in which case the channels will tell.
            else -> SignIn.Accepted(account)
        }
    }

    /**
     * The account's live channels, with addresses in [extension] ("ts" or "m3u8"), in the panel's
     * order (its "num"). The channel numbers stay FluxTV's own, which keep across refreshes.
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun liveChannels(login: XtreamLogin, extension: String, userAgent: String = DEFAULT_USER_AGENT): LiveList {
        val categories = try {
            when (val answer = readSmall(listClient, login.api("get_live_categories"), userAgent, CATEGORIES_LIMIT)) {
                is Small.Failed -> return LiveList.NoInterface(answer.reason, answer.httpCode)
                is Small.Text -> categoryNames(parse(answer.text) ?: return LiveList.NoInterface("categories are not JSON"))
            }
        } catch (e: IOException) {
            return LiveList.Unreachable(e.message ?: e.javaClass.simpleName)
        }

        val request = request(login.api("get_live_streams"), userAgent)
        return try {
            listClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return LiveList.NoInterface("HTTP ${response.code}", response.code)
                val body = response.body ?: return LiveList.NoInterface("empty answer")
                readStreams(withoutByteOrderMark(body.byteStream()), login, extension, categories)
            }
        } catch (e: IOException) {
            LiveList.Unreachable(e.message ?: e.javaClass.simpleName)
        } catch (_: SerializationException) {
            // Not its message: it quotes the answer, which can hold the account's password.
            LiveList.NoInterface("channel list is not JSON")
        } catch (_: IllegalArgumentException) {
            LiveList.NoInterface("channel list is not JSON")
        }
    }

    /**
     * [login]'s live channels, as a playlist for [PlaylistFetcher][com.fluxtv.app.data.remote.PlaylistFetcher],
     * with the account's programme guide. When the server has no player interface, or it fails, or
     * lists no live channels, the account's get.php [link] is read instead, through [m3u], without
     * its films and series. A server that cannot be reached, or an account the panel refuses, is not
     * asked for get.php as well: it would only take as long again to fail.
     */
    fun playlist(
        login: XtreamLogin,
        link: String,
        userAgent: String = DEFAULT_USER_AGENT,
        m3u: (String) -> FetchResult
    ): FetchResult {
        val account = when (val signIn = signIn(login, userAgent)) {
            is SignIn.Accepted -> signIn.account
            is SignIn.Refused -> return FetchResult.Failure(describe(signIn.problem), account = signIn.problem)
            is SignIn.Unreachable -> return FetchResult.Failure(signIn.reason, account = AccountProblem.Unreachable)
            is SignIn.NoInterface -> return fromM3u(login, link, m3u)
        }
        return when (val live = liveChannels(login, streamExtension(login.output, account.outputs), userAgent)) {
            is LiveList.Unreachable -> FetchResult.Failure(live.reason, account = AccountProblem.Unreachable)
            is LiveList.NoInterface -> fromM3u(login, link, m3u)
            is LiveList.Channels -> when {
                live.listed == 0 -> fromM3u(login, link, m3u)
                live.entries.isEmpty() -> FetchResult.Failure("only adult channels", account = AccountProblem.NoLiveChannels)
                else -> FetchResult.Success(live.entries, listOf(login.guideUrl()))
            }
        }
    }

    /** get.php without the account's films and series, which it lists after the live channels. */
    private fun fromM3u(login: XtreamLogin, link: String, m3u: (String) -> FetchResult): FetchResult =
        when (val result = m3u(link)) {
            is FetchResult.Failure -> result
            is FetchResult.Success -> {
                val live = result.entries.filterNot { isFilmOrEpisode(it.url, login.username) }
                if (live.isEmpty()) {
                    FetchResult.Failure("no live channels", account = AccountProblem.NoLiveChannels)
                } else {
                    // The account's own guide, when the playlist does not name one.
                    FetchResult.Success(live, result.guideUrls.ifEmpty { listOf(login.guideUrl()) })
                }
            }
        }

    // ---- reading ----

    private sealed class Small {
        class Text(val text: String) : Small()
        class Failed(val reason: String, val httpCode: Int?) : Small()
    }

    private fun request(url: HttpUrl, userAgent: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", headerValue(userAgent).ifEmpty { DEFAULT_USER_AGENT })
        .build()

    /**
     * A short answer (the sign-in, the categories) as text. One longer than [limit] is not what was
     * asked for (a server that sends its whole playlist to any address, say), and is not read.
     */
    private fun readSmall(client: OkHttpClient, url: HttpUrl, userAgent: String, limit: Long = SIGN_IN_LIMIT): Small =
        client.newCall(request(url, userAgent)).execute().use { response: Response ->
            if (!response.isSuccessful) return Small.Failed("HTTP ${response.code}", response.code)
            val source = response.body?.source() ?: return Small.Failed("empty answer", null)
            if (source.request(limit + 1)) return Small.Failed("answer too large", null)
            Small.Text(source.buffer.readUtf8().removePrefix("﻿"))
        }

    /** [text] as JSON, or null when it is not JSON (an error page, say). */
    private fun parse(text: String): JsonElement? = try {
        json.parseToJsonElement(text)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Category id → name. Ids come as text or as numbers, and the list as a JSON array or, from a
     * panel whose PHP turned it into one, as an object of them.
     */
    private fun categoryNames(element: JsonElement): Map<String, String> {
        val names = HashMap<String, String>()
        val all = when (element) {
            is JsonArray -> element
            is JsonObject -> element.values
            else -> return names
        }
        for (category in all) {
            val obj = category as? JsonObject ?: continue
            val id = obj["category_id"].id() ?: continue
            val name = obj["category_name"].raw() ?: continue
            names[id] = name
        }
        return names
    }

    /**
     * Reads get_live_streams one channel at a time, as it arrives: a large account's list runs to
     * megabytes, and held as one string, with its copies, it could take more memory than a TV box
     * gives an app while a channel plays.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private fun readStreams(
        input: InputStream,
        login: XtreamLogin,
        extension: String,
        categories: Map<String, String>
    ): LiveList.Channels {
        // A repeated logo or guide id is kept once, as the M3U parser keeps it.
        val seen = HashMap<String, String>()
        fun shared(s: String?): String? = if (s == null) null else seen.getOrPut(s) { s }

        val found = ArrayList<Numbered>()
        var listed = 0
        for (element in json.decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)) {
            val stream = element as? JsonObject ?: continue
            listed++
            if (stream["is_adult"].flag()) continue
            val id = stream["stream_id"].id() ?: continue
            val url = login.liveUrl(id, extension)
            // The title get.php writes; the M3U parser cuts nothing from it, and takes the identity
            // from what follows its last comma, as it always did (see M3uEntry.idName).
            val name = stream["name"].raw()?.let { clean(it) }?.takeIf { it.isNotEmpty() } ?: url
            val categoryId = stream["category_id"].id() ?: (stream["category_ids"] as? JsonArray)?.firstOrNull().id()
            val entry = M3uEntry(
                name = name,
                url = url,
                logo = shared(stream["stream_icon"].raw()),
                group = categoryId?.let { categories[it] },
                tvgId = shared(stream["epg_channel_id"].raw()),
                idName = if (name == url) null else idNameOf(name)
            )
            found.add(Numbered(stream["num"].number() ?: Long.MAX_VALUE, entry))
        }
        // The panel's order: its numbers, and the order it listed them in where those are the same or missing.
        return LiveList.Channels(found.sortedBy { it.num }.map { it.entry }, listed)
    }

    private class Numbered(val num: Long, val entry: M3uEntry)

    internal companion object {
        private val json = Json { isLenient = true; ignoreUnknownKeys = true }

        /** The words panels use for an account the provider has stopped. */
        private val STOPPED_STATUSES = setOf("banned", "disabled", "inactive", "suspended", "blocked")

        private const val SIGN_IN_LIMIT = 1L * 1024 * 1024
        private const val CATEGORIES_LIMIT = 8L * 1024 * 1024

        /** For the history, which keeps the reason a refresh failed. */
        fun describe(problem: AccountProblem): String = when (problem) {
            AccountProblem.WrongLogin -> "user name or password not accepted"
            is AccountProblem.Ended -> "subscription ended"
            is AccountProblem.Stopped -> "account ${problem.status}"
            AccountProblem.Unreachable -> "server not reached"
            AccountProblem.NoLiveChannels -> "no live channels"
        }

        /**
         * The format channels are asked for in: the one the link names when the account may use it,
         * else MPEG-TS, which FluxTV is tuned for and nearly every account may use, else HLS.
         */
        fun streamExtension(wanted: String?, allowed: List<String>): String {
            val usable = allowed.mapNotNull { XtreamLogin.outputOf(it) }
            return when {
                usable.isEmpty() -> wanted ?: "ts"
                wanted != null && wanted in usable -> wanted
                "ts" in usable -> "ts"
                else -> "m3u8"
            }
        }

        /** The identity name the M3U parser would take from [name]'s #EXTINF line (see M3uEntry.idName). */
        fun idNameOf(name: String): String? {
            val comma = name.lastIndexOf(',')
            if (comma < 0) return null
            val after = name.substring(comma + 1).trim()
            return after.takeIf { it.isNotEmpty() && it != name }
        }

        /** A name on one line, as an M3U title is: no line breaks or tabs, nothing around it. */
        private fun clean(name: String): String =
            if (name.none { it < ' ' }) name.trim() else name.map { if (it < ' ') ' ' else it }.joinToString("").trim()

        /**
         * Whether [url] is one of the account's films or episodes (/movie/user/… or /series/user/…),
         * which get.php lists after its live channels.
         */
        fun isFilmOrEpisode(url: String, username: String): Boolean {
            if (!url.contains("/movie/") && !url.contains("/series/")) return false
            val segments = url.toHttpUrlOrNull()?.pathSegments ?: return false
            for (i in 0 until segments.size - 1) {
                if ((segments[i] == "movie" || segments[i] == "series") && segments[i + 1] == username) return true
            }
            return false
        }

        /** Skips a UTF-8 byte order mark, which some panels' PHP puts before their JSON. */
        private fun withoutByteOrderMark(input: InputStream): InputStream {
            val buffered = BufferedInputStream(input)
            buffered.mark(3)
            val bom = ByteArray(3)
            var read = 0
            while (read < 3) {
                val n = buffered.read(bom, read, 3 - read)
                if (n < 0) break
                read += n
            }
            if (read == 3 && bom[0] == 0xEF.toByte() && bom[1] == 0xBB.toByte() && bom[2] == 0xBF.toByte()) return buffered
            buffered.reset()
            return buffered
        }

        // ---- lenient values: "1", 1, 1.0, true, null and "" all read the way a panel means them ----

        /** The value as it is, or null for null and blank. */
        private fun JsonElement?.raw(): String? {
            val primitive = this as? JsonPrimitive ?: return null
            if (primitive is JsonNull) return null
            return primitive.content.takeIf { it.isNotBlank() }
        }

        private fun JsonElement?.text(): String? = raw()?.trim()

        /** A whole number, from a number or from text; null for anything else. */
        private fun JsonElement?.number(): Long? {
            val text = text() ?: return null
            return text.toLongOrNull() ?: text.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }?.toLong()
        }

        /** An id: 12, "12" and 12.0 are all "12"; one that is not a number is kept as it is. */
        private fun JsonElement?.id(): String? {
            val text = text() ?: return null
            return text.toLongOrNull()?.toString()
                ?: text.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && it in -9.0E15..9.0E15 }?.toLong()?.toString()
                ?: text
        }

        private fun JsonElement?.flag(): Boolean = when (text()?.lowercase()) {
            "1", "true", "yes" -> true
            else -> false
        }
    }
}
