package com.fluxtv.app.data.remote

import android.content.Context
import android.net.Uri
import com.fluxtv.app.data.m3u.M3uEntry
import com.fluxtv.app.data.m3u.M3uParser
import com.fluxtv.app.data.m3u.M3uPlaylist
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.XtreamAccount
import com.fluxtv.app.data.xtream.XtreamClient
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.util.localFile
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

sealed class FetchResult {
    /**
     * [guideUrls]: the programme guides the playlist names (see [M3uPlaylist]). [account]: for an
     * account with a provider, how the provider described it on signing in; null for any other
     * playlist, and when the provider's server does not say. [notAddresses]: lines left out for being
     * no stream's address (see [M3uPlaylist.notAddresses]).
     */
    data class Success(
        val entries: List<M3uEntry>,
        val guideUrls: List<String>,
        val account: XtreamAccount? = null,
        val notAddresses: Int = 0
    ) : FetchResult()
    /**
     * [httpCode]: the provider's server answered, with this error. [account]: the playlist is an
     * account with a provider (see [XtreamLogin]), and this is what is wrong with it.
     */
    data class Failure(val reason: String, val httpCode: Int? = null, val account: AccountProblem? = null) : FetchResult()
}

/**
 * Reads an M3U playlist from a remote URL, a local file path, or a content:// URI (REQ-PL-002).
 *
 * The playlist is parsed line by line as it arrives instead of being read into one string first: a
 * provider's list can run to tens of megabytes, and that string plus its copies could take more
 * memory than a TV box gives an app, while a channel is playing. An empty playlist comes back as an
 * empty list, which the repository reports like any other playlist with no channels.
 *
 * A link to an Xtream Codes panel's playlist (get.php with a user name and password, which is how
 * a provider's sign-in is saved too) is read through the panel's player interface instead: its live
 * channels only, the same channels get.php lists, with the account's programme guide (see
 * [XtreamClient]).
 */
class PlaylistFetcher(
    private val context: Context,
    private val baseClient: () -> OkHttpClient = ::newHttpClient,
    private val xtream: XtreamClient = XtreamClient(baseClient)
) {

    // Built on first use, which is a refresh on a background thread. A stall is caught between reads
    // (the base client's read timeout); the whole call gets far longer, since it includes reading the
    // playlist, and at 60 s a large list over a slow line could never finish.
    private val client by lazy { baseClient().newBuilder().callTimeout(10, TimeUnit.MINUTES).build() }

    /**
     * [userAgent]: the player name the provider gets (Preferences, or FluxTV's own). [progress]: where
     * the load is, with the channels counted as they are read.
     */
    fun fetch(
        source: String,
        type: String,
        userAgent: String = DEFAULT_USER_AGENT,
        progress: LoadProgress = LoadProgress.NONE
    ): FetchResult {
        return try {
            when {
                source.startsWith("content:") -> {
                    progress.step(LoadStep.Opening)
                    val stream = context.contentResolver.openInputStream(Uri.parse(source))
                        ?: return FetchResult.Failure("empty content")
                    success(stream.bufferedReader().use { M3uParser.parse(it, onEntry = progress.entryCounter()) })
                }

                type == "file" || source.startsWith("/") || source.startsWith("file:") -> {
                    progress.step(LoadStep.Opening)
                    success(localFile(source).bufferedReader().use { M3uParser.parse(it, onEntry = progress.entryCounter()) })
                }

                else -> {
                    val login = XtreamLogin.fromLink(source)
                    if (login != null) {
                        xtream.playlist(login, source, userAgent, progress) { link ->
                            // get.php lists the account's films and episodes after its channels, and
                            // there can be ten times as many of them. Only the channels are kept of it,
                            // and only they are counted: the rest are dropped as they are read, rather
                            // than all held until the list ends, which a TV box may not have room for.
                            download(link, userAgent, progress) { !XtreamClient.isFilmOrEpisode(it.url, login.username) }
                        }
                    } else {
                        download(source, userAgent, progress)
                    }
                }
            }
        } catch (e: Exception) {
            FetchResult.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Downloads and parses the M3U playlist at [url], keeping and counting the entries that are [wanted]. */
    private fun download(
        url: String,
        userAgent: String,
        progress: LoadProgress,
        wanted: (M3uEntry) -> Boolean = { true }
    ): FetchResult = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        progress.step(LoadStep.Connecting)
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return FetchResult.Failure("HTTP ${resp.code}", resp.code)
            val body = resp.body ?: return FetchResult.Failure("empty response")
            progress.step(LoadStep.Channels(0))
            // charStream() decodes with the response's charset and drops a BOM, as string() did.
            success(body.charStream().buffered().use { M3uParser.parse(it, keep = wanted, onEntry = progress.entryCounter(wanted)) })
        }
    } catch (e: Exception) {
        FetchResult.Failure(e.message ?: e.javaClass.simpleName)
    }

    private fun success(playlist: M3uPlaylist) =
        FetchResult.Success(playlist.entries, playlist.guideUrls, notAddresses = playlist.notAddresses)
}
