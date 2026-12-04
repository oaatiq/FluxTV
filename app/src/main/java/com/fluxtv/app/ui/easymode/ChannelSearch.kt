package com.fluxtv.app.ui.easymode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.fluxtv.app.data.model.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.coroutineContext

private val CombiningMarks = Regex("\\p{Mn}+")

/** For search: "Météo" and "meteo" alike. */
internal fun foldForSearch(text: String): String {
    // Most names are plain ASCII, where taking the accents apart changes nothing: only the case is
    // folded, without the cost of the normalizer and the pattern, 20 000 times over.
    if (text.all { it.code < 0x80 }) return text.lowercase(Locale.ROOT)
    return CombiningMarks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
}

/**
 * The channels of the playlist in use, ready to be searched, on the TV and on a phone: their names
 * folded for search ([foldForSearch]) and their numbers as text, worked out the first time someone
 * searches and kept until the playlist changes. Searched off the main thread ([rememberChannelSearch]):
 * with 20 000 channels and more, folding the names took the better part of a second on a TV, and each
 * letter typed went through all of them again, while the screen could not move.
 */
class ChannelSearchIndex(val channels: List<Channel>) {
    private val names: Array<String> by lazy { Array(channels.size) { foldForSearch(channels[it].name) } }
    private val numbers: Array<String> by lazy { Array(channels.size) { channels[it].number.toString() } }

    /** Folds the names now, ahead of the first search (on a background thread: it takes a moment). */
    fun prepare() {
        names
        numbers
    }

    /**
     * The channels whose name holds [query] (case and accents ignored), or whose number starts with
     * it, in their order; none for a blank query. Stops early, by throwing, once the search is cancelled.
     */
    suspend fun find(query: String): List<Channel> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val folded = foldForSearch(trimmed)
        val names = names
        val numbers = numbers
        val found = ArrayList<Channel>()
        for (i in channels.indices) {
            // A letter typed since makes this search worthless: it gives way to the next one.
            if (i and 0x3FF == 0) coroutineContext.ensureActive()
            if (names[i].contains(folded) || numbers[i].startsWith(trimmed)) found.add(channels[i])
        }
        return found
    }

    companion object {
        val EMPTY = ChannelSearchIndex(emptyList())
    }
}

/** What a search found: the [query] it was for, and its [channels]. */
class SearchResult(val query: String, val channels: List<Channel>)

/**
 * What [index] finds for [query], looked for on a background thread. Null until a search has its
 * answer, and for a blank query. While the next letter's answer is looked for, the last one stays on
 * screen ([SearchResult.query] says which search it is), rather than the list emptying at each letter.
 */
@Composable
internal fun rememberChannelSearch(index: ChannelSearchIndex, query: String): SearchResult? {
    val result by produceState<SearchResult?>(null, index, query) {
        value = if (query.isBlank()) null
        else SearchResult(query, withContext(Dispatchers.Default) { index.find(query) })
    }
    // A search just emptied lists nothing from this frame on, not from the next.
    return if (query.isBlank()) null else result
}

/**
 * Whether a text field on the TV has the focus. While it does, digits typed on a keyboard go into
 * the field rather than to the remote's channel-number entry ([com.fluxtv.app.MainActivity]).
 */
object TvTextEntry {
    @Volatile
    var focused: Boolean = false
}
