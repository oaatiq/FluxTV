package com.fluxtv.app.ui.easymode

import com.fluxtv.app.data.model.Channel
import java.text.Normalizer
import java.util.Locale

private val CombiningMarks = Regex("\\p{Mn}+")

/** For search: "Météo" and "meteo" alike. */
internal fun foldForSearch(text: String): String =
    CombiningMarks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

/**
 * The channels a search finds, on the TV and on a phone: those whose name holds [query] (case and
 * accents ignored), or whose number starts with it. [foldedNames] are [all]'s names through
 * [foldForSearch], in the same order, folded once per playlist rather than at every letter typed.
 */
internal fun searchChannels(all: List<Channel>, foldedNames: List<String>, query: String): List<Channel> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    val folded = foldForSearch(trimmed)
    return all.filterIndexed { i, c -> foldedNames.getOrElse(i) { "" }.contains(folded) || c.number.toString().startsWith(trimmed) }
}

/**
 * Whether a text field on the TV has the focus. While it does, digits typed on a keyboard go into
 * the field rather than to the remote's channel-number entry ([com.fluxtv.app.MainActivity]).
 */
object TvTextEntry {
    @Volatile
    var focused: Boolean = false
}
