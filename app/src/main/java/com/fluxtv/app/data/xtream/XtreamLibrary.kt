package com.fluxtv.app.data.xtream

import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import com.fluxtv.app.data.remote.headerValue
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeToSequence
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Films or series: the two parts of a provider's catalogue besides its live channels. */
enum class LibraryKind { MOVIES, SERIES }

/** One of the provider's categories of films or of series. */
@Serializable
data class LibraryCategory(val id: String, val name: String)

/** A film or a series, as the catalogue lists it. */
data class LibraryItem(
    val kind: LibraryKind,
    /** The film's stream id, or the series' id. */
    val id: String,
    val name: String,
    val posterUrl: String?,
    val categoryId: String?,
    /** Out of 10, as panels give it; null when it gives none. */
    val rating: Double?,
    val year: Int?,
    /** A film's file type ("mp4", "mkv"); null for a series. */
    val extension: String?,
    /** When the provider added it (a series: last changed it), in seconds since 1970; 0 when it does not say. */
    val addedSec: Long
)

/** What the provider says about a film, for its page. */
@Serializable
data class MovieDetails(
    val name: String,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val releaseDate: String?,
    val durationSec: Int?,
    val rating: Double?,
    val posterUrl: String?,
    val backdropUrl: String?,
    /** The file type to ask for it in, from its details when the list had none. */
    val extension: String?
)

@Serializable
data class Episode(
    val id: String,
    val season: Int,
    val number: Int,
    val title: String,
    val extension: String?,
    val plot: String?,
    val durationSec: Int?,
    val imageUrl: String?
)

@Serializable
data class Season(val number: Int, val name: String, val episodes: List<Episode>)

/** What the provider says about a series, with its seasons and their episodes in order. */
@Serializable
data class SeriesDetails(
    val name: String,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val releaseDate: String?,
    val rating: Double?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val seasons: List<Season>
)

/** Why the catalogue could not be read, in terms the screen can explain. */
enum class LibraryProblem {
    /** No connection to the server, or no answer in time. */
    UNREACHABLE,

    /**
     * The server answered that it cannot serve for now: an error of its own (5xx), too many requests
     * (429), or no answer in time on its side (408). It passes, unlike [NOT_OFFERED].
     */
    BUSY,

    /** The server does not offer films or series to apps: an error, or an answer that is not a panel's. */
    NOT_OFFERED,

    /** The panel no longer accepts the account (its password changed, or it ended). */
    REFUSED,

    /** The provider no longer has this film or series. */
    NOT_FOUND,

    /**
     * The answer needs more memory than the TV has free for it now (a series with thousands of
     * episodes, a panel listing everything at once). Not kept trying as a server that is down is: it
     * would take the same memory again.
     */
    TOO_LARGE
}

sealed class LibraryResult<out T> {
    data class Ok<T>(val value: T) : LibraryResult<T>()

    /** [reason]: for the Diagnostics history; never holds the password. */
    data class Failed(val problem: LibraryProblem, val reason: String) : LibraryResult<Nothing>()
}

/**
 * Reads a provider's films and series through its Xtream Codes panel's player interface
 * (player_api.php): their categories, what each category holds, and a film's or a series' details,
 * with a series' seasons and episodes.
 *
 * A large account lists tens of thousands of films; all of them at once run to tens of megabytes,
 * which takes long over a slow line and more memory than a TV box gives an app. So the catalogue is
 * read one category at a time, the way it is browsed, and read as it arrives rather than held whole.
 * A search goes through the whole list the same way, keeping only what matches; [scanAll] hands the
 * whole list over one at a time, for the [CatalogueIndex] that searches without the provider.
 *
 * Films and episodes the provider marks as adult are left out, as the adult live channels are.
 *
 * Each read takes a [CallCanceller], through which whoever asked for it stops its requests once the
 * answer is no longer wanted.
 */
class XtreamLibrary(private val baseClient: () -> OkHttpClient) {

    // A category's list can run to megabytes over a slow line; a details page is short.
    private val listClient by lazy { baseClient().newBuilder().callTimeout(3, TimeUnit.MINUTES).build() }

    // The whole catalogue, read in the background for the index: tens of megabytes on a large account.
    private val scanClient by lazy { baseClient().newBuilder().callTimeout(10, TimeUnit.MINUTES).build() }
    private val detailsClient by lazy { baseClient().newBuilder().callTimeout(45, TimeUnit.SECONDS).build() }

    /** Called where a whole answer takes the most memory, so tests can run out of it there. */
    internal var allocating: (step: String) -> Unit = {}

    fun categories(
        login: XtreamLogin,
        kind: LibraryKind,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null
    ): LibraryResult<List<LibraryCategory>> {
        val action = if (kind == LibraryKind.MOVIES) "get_vod_categories" else "get_series_categories"
        return readWhole(detailsClient, login.api(action), userAgent, CATEGORIES_LIMIT, calls) { root ->
            val categories = ArrayList<LibraryCategory>()
            val seen = HashSet<String>()
            for (category in root.items()) {
                val obj = category as? JsonObject ?: continue
                val id = obj["category_id"].id() ?: continue
                val name = obj["category_name"].text() ?: continue
                if (seen.add(id)) categories.add(LibraryCategory(id, name))
            }
            LibraryResult.Ok(categories)
        }
    }

    /** What [categoryId] holds, in the panel's order. */
    fun items(
        login: XtreamLogin,
        kind: LibraryKind,
        categoryId: String,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null
    ): LibraryResult<List<LibraryItem>> {
        val url = login.api(listAction(kind)).newBuilder().addQueryParameter("category_id", categoryId).build()
        val found = ArrayList<Numbered>()
        return stream(listClient, url, userAgent, kind, calls) { item, num, _ ->
            found.add(Numbered(num, item))
            true
        }.map { found.sortedBy { it.num }.map { it.item }.distinctBy { it.id } }
    }

    /**
     * The whole list of films or of series, handed to [take] one at a time as it arrives, with its
     * number in the panel's order and every category it is in, until [take] says it has enough.
     */
    fun scanAll(
        login: XtreamLogin,
        kind: LibraryKind,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null,
        take: (item: LibraryItem, num: Long, categoryIds: List<String>) -> Boolean
    ): LibraryResult<Unit> = stream(scanClient, login.api(listAction(kind)), userAgent, kind, calls) { item, num, obj ->
        take(item, num, categoryIdsOf(obj, item))
    }

    /**
     * Films or series whose name holds [query] (ignoring case and accents), from the whole catalogue,
     * in the panel's order: at most [limit] of them.
     */
    fun search(
        login: XtreamLogin,
        kind: LibraryKind,
        query: String,
        limit: Int = SEARCH_LIMIT,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null
    ): LibraryResult<List<LibraryItem>> {
        val wanted = searchKey(query)
        if (wanted.isEmpty()) return LibraryResult.Ok(emptyList())
        val found = ArrayList<LibraryItem>()
        val seen = HashSet<String>()
        return stream(listClient, login.api(listAction(kind)), userAgent, kind, calls) { item, _, _ ->
            // Panels list a film or series once per category it is in; a match is taken once, so the
            // limit counts distinct ones.
            if (matches(item, wanted) && seen.add(item.id)) found.add(item)
            found.size < limit
        }.map { found }
    }

    fun movieDetails(
        login: XtreamLogin,
        streamId: String,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null
    ): LibraryResult<MovieDetails> {
        val url = login.api("get_vod_info").newBuilder().addQueryParameter("vod_id", streamId).build()
        return readWhole(detailsClient, url, userAgent, DETAILS_LIMIT, calls) { root ->
            val obj = root as? JsonObject
            val info = obj?.get("info") as? JsonObject
            val data = obj?.get("movie_data") as? JsonObject
            if (info == null && data == null) return@readWhole LibraryResult.Failed(LibraryProblem.NOT_FOUND, "no such film")
            LibraryResult.Ok(
                MovieDetails(
                    name = info?.get("name").text() ?: data?.get("name").text() ?: "",
                    plot = info?.let { it["plot"].text() ?: it["description"].text() },
                    genre = info?.get("genre").text(),
                    cast = info?.let { it["cast"].text() ?: it["actors"].text() },
                    director = info?.get("director").text(),
                    releaseDate = info?.let { it["releasedate"].text() ?: it["release_date"].text() ?: it["releaseDate"].text() },
                    durationSec = info?.let { durationOf(it) },
                    rating = info?.get("rating").decimal()?.takeIf { it > 0 },
                    posterUrl = info?.let { it["movie_image"].text() ?: it["cover_big"].text() },
                    backdropUrl = info?.let { firstPicture(it["backdrop_path"]) },
                    extension = data?.get("container_extension").text()
                )
            )
        }
    }

    fun seriesDetails(
        login: XtreamLogin,
        seriesId: String,
        userAgent: String = DEFAULT_USER_AGENT,
        calls: CallCanceller? = null
    ): LibraryResult<SeriesDetails> {
        val url = login.api("get_series_info").newBuilder().addQueryParameter("series_id", seriesId).build()
        return readWhole(listClient, url, userAgent, SERIES_LIMIT, calls) { root ->
            val obj = root as? JsonObject
                ?: return@readWhole LibraryResult.Failed(LibraryProblem.NOT_FOUND, "no such series")
            val info = obj["info"] as? JsonObject
            val episodes = episodesOf(obj["episodes"])
            if (info == null && episodes.isEmpty()) return@readWhole LibraryResult.Failed(LibraryProblem.NOT_FOUND, "no such series")
            LibraryResult.Ok(
                SeriesDetails(
                    name = info?.get("name").text() ?: "",
                    plot = info?.let { it["plot"].text() ?: it["description"].text() },
                    genre = info?.get("genre").text(),
                    cast = info?.let { it["cast"].text() ?: it["actors"].text() },
                    director = info?.get("director").text(),
                    releaseDate = info?.let { it["releaseDate"].text() ?: it["release_date"].text() ?: it["releasedate"].text() },
                    rating = info?.get("rating").decimal()?.takeIf { it > 0 },
                    posterUrl = info?.let { it["cover"].text() ?: it["cover_big"].text() },
                    backdropUrl = info?.let { firstPicture(it["backdrop_path"]) },
                    seasons = seasonsOf(obj["seasons"], episodes)
                )
            )
        }
    }

    // ---- reading ----

    private class Numbered(val num: Long, val item: LibraryItem)

    private fun listAction(kind: LibraryKind) = if (kind == LibraryKind.MOVIES) "get_vod_streams" else "get_series"

    private fun request(url: HttpUrl, userAgent: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", headerValue(userAgent).ifEmpty { DEFAULT_USER_AGENT })
        .build()

    private fun call(client: OkHttpClient, url: HttpUrl, userAgent: String, calls: CallCanceller?): Call {
        val call = client.newCall(request(url, userAgent))
        return calls?.register(call) ?: call
    }

    /** An answer of at most [limit] bytes, as JSON, handed to [read]. */
    private fun <T> readWhole(
        client: OkHttpClient,
        url: HttpUrl,
        userAgent: String,
        limit: Long,
        calls: CallCanceller?,
        read: (JsonElement) -> LibraryResult<T>
    ): LibraryResult<T> = try {
        call(client, url, userAgent, calls).execute().use { response ->
            if (!response.isSuccessful) return failedStatus(response.code)
            val source = response.body?.source() ?: return LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "empty answer")
            if (source.request(limit + 1)) return LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "answer too large")
            val text = source.buffer.readUtf8().removePrefix("﻿")
            allocating(READING_WHOLE)
            val root = try {
                xtreamJson.parseToJsonElement(text)
            } catch (_: SerializationException) {
                return LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "answer is not JSON")
            } catch (_: IllegalArgumentException) {
                return LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "answer is not JSON")
            }
            if (refusesAccount(root)) return LibraryResult.Failed(LibraryProblem.REFUSED, "account not accepted")
            read(root)
        }
    } catch (e: IOException) {
        LibraryResult.Failed(LibraryProblem.UNREACHABLE, e.message ?: e.javaClass.simpleName)
    } catch (_: OutOfMemoryError) {
        // What was read of it is let go: the screen says so, and FluxTV carries on.
        tooLarge()
    }

    /**
     * Reads a list of films or series one at a time as it arrives, handing each to [take], with its
     * number in the panel's order, until [take] says it has enough.
     */
    @OptIn(ExperimentalSerializationApi::class)
    private fun stream(
        client: OkHttpClient,
        url: HttpUrl,
        userAgent: String,
        kind: LibraryKind,
        calls: CallCanceller?,
        take: (LibraryItem, Long, JsonObject) -> Boolean
    ): LibraryResult<Unit> = try {
        call(client, url, userAgent, calls).execute().use { response ->
            if (!response.isSuccessful) return failedStatus(response.code)
            val body = response.body ?: return LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "empty answer")
            val input: BufferedInputStream = withoutByteOrderMark(body.byteStream())
            var order = 0L
            // Whether to go on.
            fun hand(element: JsonElement): Boolean {
                val obj = element as? JsonObject ?: return true
                val item = itemOf(obj, kind) ?: return true
                order++
                return take(item, obj["num"].number() ?: (Long.MAX_VALUE / 2 + order), obj)
            }
            when (firstJsonChar(input)) {
                '['.code -> {
                    for (element in xtreamJson.decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)) {
                        if (!hand(element)) break
                    }
                }
                // An object: a panel whose PHP turned its list into one, as long as the list, an
                // empty one ({}) for an empty category, or the account refused. Read as it arrives too.
                '{'.code -> {
                    var refused = false
                    forEachEntry(input) { key, value ->
                        if (key == "user_info" && refusesAccount(JsonObject(mapOf(key to value)))) {
                            refused = true
                            false
                        } else {
                            hand(value)
                        }
                    }
                    if (refused) return LibraryResult.Failed(LibraryProblem.REFUSED, "account not accepted")
                }
                -1 -> {}
                else -> return LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "answer is not JSON")
            }
            LibraryResult.Ok(Unit)
        }
    } catch (_: OutOfMemoryError) {
        // Here or in [take]: what was read is let go, and whoever asked hears why.
        tooLarge()
    } catch (e: IOException) {
        LibraryResult.Failed(LibraryProblem.UNREACHABLE, e.message ?: e.javaClass.simpleName)
    } catch (_: SerializationException) {
        // Not its message: it quotes the answer, which can hold the account's password.
        LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "list is not JSON")
    } catch (_: IllegalArgumentException) {
        LibraryResult.Failed(LibraryProblem.NOT_OFFERED, "list is not JSON")
    }

    private fun <T> failedStatus(code: Int): LibraryResult<T> = LibraryResult.Failed(problemOf(code), "HTTP $code")

    private fun <T> tooLarge(): LibraryResult<T> =
        LibraryResult.Failed(LibraryProblem.TOO_LARGE, "too large for the memory available")

    private fun <T, R> LibraryResult<T>.map(f: (T) -> R): LibraryResult<R> = when (this) {
        is LibraryResult.Ok -> LibraryResult.Ok(f(value))
        is LibraryResult.Failed -> this
    }

    internal companion object {
        private const val CATEGORIES_LIMIT = 8L * 1024 * 1024
        private const val DETAILS_LIMIT = 4L * 1024 * 1024

        /** A soap with thousands of episodes runs to a few megabytes. */
        private const val SERIES_LIMIT = 32L * 1024 * 1024
        const val SEARCH_LIMIT = 300
        const val READING_WHOLE = "reading whole"

        private val YEAR_IN_NAME = Regex("""[(\[]\s*((?:19|20)\d{2})\s*[)\]]\s*$""")
        private val COMBINING_MARKS = Regex("\\p{Mn}+")

        /** "Météo" and "meteo" alike, for search. */
        fun fold(text: String): String =
            COMBINING_MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

        /** What a search for [query] looks for in names: [fold]ed, without spaces around it. */
        fun searchKey(query: String): String = fold(query.trim())

        /**
         * Why an HTTP [code] keeps the catalogue from being read. A server failing for a moment (a
         * provider's overloaded server, the 52x of the service in front of it) used to read as one
         * that offers no films at all, and was never asked again.
         */
        fun problemOf(code: Int): LibraryProblem = when {
            code == 401 || code == 403 -> LibraryProblem.REFUSED
            code == 408 || code == 429 || code == 458 || code >= 500 -> LibraryProblem.BUSY
            else -> LibraryProblem.NOT_OFFERED
        }

        /** Whether [item] is found by a search for [key] (a [searchKey]). */
        fun matches(item: LibraryItem, key: String): Boolean = fold(item.name).contains(key)

        /** The answer panels give every action for a user name and password they do not accept. */
        private fun refusesAccount(root: JsonElement): Boolean {
            val user = (root as? JsonObject)?.get("user_info") as? JsonObject ?: return false
            val auth = user["auth"]
            return auth.number() == 0L || auth.text().equals("false", ignoreCase = true)
        }

        /** One film or series of a list, or null for one that is adult or has no id. */
        fun itemOf(obj: JsonObject, kind: LibraryKind): LibraryItem? {
            if (obj["is_adult"].flag()) return null
            val movie = kind == LibraryKind.MOVIES
            val id = (if (movie) obj["stream_id"] else obj["series_id"]).id() ?: return null
            val name = obj["name"].text()?.let(::oneLine)?.takeIf { it.isNotEmpty() } ?: return null
            val categoryId = obj["category_id"].id() ?: (obj["category_ids"] as? JsonArray)?.firstOrNull().id()
            val rating = obj["rating"].decimal()?.takeIf { it > 0 }
                ?: obj["rating_5based"].decimal()?.takeIf { it > 0 }?.times(2)
            val year = obj["year"].number()?.toInt()?.takeIf { it in 1890..2100 }
                ?: yearOf(obj["releaseDate"].text() ?: obj["release_date"].text() ?: obj["releasedate"].text())
                ?: YEAR_IN_NAME.find(name)?.groupValues?.get(1)?.toInt()
            return LibraryItem(
                kind = kind,
                id = id,
                name = name,
                posterUrl = (if (movie) obj["stream_icon"] else obj["cover"]).text(),
                categoryId = categoryId,
                rating = rating,
                year = year,
                extension = if (movie) obj["container_extension"].text() else null,
                addedSec = (if (movie) obj["added"] else obj["last_modified"]).number() ?: 0
            )
        }

        /** Every category [item] is in: its own first, then the others the panel lists ("category_ids"). */
        private fun categoryIdsOf(obj: JsonObject, item: LibraryItem): List<String> {
            val others = (obj["category_ids"] as? JsonArray)?.mapNotNull { it.id() }.orEmpty()
            val first = item.categoryId ?: return others.distinct()
            return if (others.isEmpty() || others == listOf(first)) listOf(first) else (listOf(first) + others).distinct()
        }

        private fun yearOf(date: String?): Int? =
            date?.take(4)?.toIntOrNull()?.takeIf { it in 1890..2100 }

        private fun oneLine(text: String): String =
            if (text.none { it < ' ' }) text.trim() else text.map { if (it < ' ') ' ' else it }.joinToString("").trim()

        /** "duration_secs", else "duration" as "01:36:00" or a number of minutes. */
        private fun durationOf(info: JsonObject): Int? {
            info["duration_secs"].number()?.toInt()?.takeIf { it > 0 }?.let { return it }
            val text = info["duration"].text() ?: info["episode_run_time"].text() ?: return null
            val parts = text.split(':').map { it.trim().toIntOrNull() ?: return null }
            return when (parts.size) {
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                2 -> parts[0] * 60 + parts[1]
                1 -> parts[0] * 60
                else -> null
            }?.takeIf { it > 0 }
        }

        /** A picture given as one address or as a list of them. */
        private fun firstPicture(element: JsonElement?): String? = when (element) {
            is JsonArray -> element.firstNotNullOfOrNull { it.text() }
            else -> element.text()
        }

        /**
         * A series' episodes, which panels give as an object of seasons ({"1": [...], "2": [...]}),
         * as a list of seasons ([[...], [...]]), or as one flat list.
         */
        fun episodesOf(element: JsonElement?): List<Episode> {
            val out = ArrayList<Episode>()
            // Panels give the same episode again across season lists and flat repeats; the first
            // copy is kept, so a row plays the episode it stands for rather than a second one.
            val seen = HashSet<String>()
            fun addFrom(list: JsonElement, seasonKey: Int?) {
                for (e in list.items()) {
                    when (e) {
                        is JsonObject -> episodeOf(e, seasonKey)?.let { if (seen.add(it.id)) out.add(it) }
                        is JsonArray -> addFrom(e, null)
                        else -> Unit
                    }
                }
            }
            when (element) {
                is JsonObject -> for ((key, list) in element) addFrom(list, key.trim().toIntOrNull())
                is JsonArray -> addFrom(element, null)
                else -> Unit
            }
            return out
        }

        private fun episodeOf(obj: JsonObject, seasonKey: Int?): Episode? {
            val id = obj["id"].id() ?: obj["stream_id"].id() ?: return null
            if (obj["is_adult"].flag()) return null
            val info = obj["info"] as? JsonObject
            val season = obj["season"].number()?.toInt() ?: seasonKey ?: 1
            val number = obj["episode_num"].number()?.toInt() ?: 0
            val title = obj["title"].text()?.let(::oneLine)?.takeIf { it.isNotEmpty() }
                ?: info?.get("name").text()?.let(::oneLine)
                ?: "Episode $number"
            return Episode(
                id = id,
                season = season,
                number = number,
                title = title,
                extension = obj["container_extension"].text(),
                plot = info?.let { it["plot"].text() ?: it["description"].text() },
                durationSec = info?.let { durationOf(it) },
                imageUrl = info?.let { it["movie_image"].text() ?: it["cover_big"].text() }
            )
        }

        /**
         * The seasons, in order, each with its episodes in order: named as the panel's season list
         * names them where it has them, "Season N" otherwise. A season the list names but with no
         * episodes is left out: there is nothing to play in it.
         */
        fun seasonsOf(element: JsonElement?, episodes: List<Episode>): List<Season> {
            val names = HashMap<Int, String>()
            for (s in element.items()) {
                val obj = s as? JsonObject ?: continue
                val number = obj["season_number"].number()?.toInt() ?: continue
                obj["name"].text()?.let { names[number] = it }
            }
            return episodes.groupBy { it.season }.toSortedMap().map { (number, list) ->
                Season(number, names[number] ?: "Season $number", list.distinctBy { it.id }.sortedBy { it.number })
            }
        }
    }
}
