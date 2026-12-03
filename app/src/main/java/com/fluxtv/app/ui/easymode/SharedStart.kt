package com.fluxtv.app.ui.easymode

import java.text.Normalizer
import java.util.Locale

/** Where a name can be cut between two words: a space, or a sign between words as providers use them. */
private val SEPARATORS = setOf('|', ':', '-', '–', '—', '·', '•', '/')

private fun isSeparator(c: Char) = c.isWhitespace() || c in SEPARATORS

private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
private val MARKS = Regex("\\p{M}+")

/** The words of [text], in lower case and without accents, so that "Séries" is "SERIES". */
private fun words(text: String): List<String> =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
        .split(NON_WORD).filter { it.isNotEmpty() }

/**
 * The names a category's channel list shows: without the start they all share, when the category's
 * own name, at the top of the list, already says it. A provider often names every channel of a
 * category after it ("|FR| DISNEYPLUS EVENTS 01", "|FR| DISNEYPLUS EVENTS 02"), and the end, the
 * one part that tells them apart, is what a list too narrow for the whole name cuts off: every row
 * then reads the same. Under the heading "FR| DISNEYPLUS EVENTS", "01" and "02" say what they are.
 *
 * Only whole words go: the start ends where every name goes on with a space or a sign between words
 * (| : - · / and the like), which goes too. Each of its words must be in [heading], or begin one of
 * its words as "AR" does "ARAB", so that a start the names share for another reason stays: "TF1" in
 * "TF1 HD" and "TF1 Séries Films", under "FR| TNT". When the whole shared start cannot go, the
 * longest part of it that can does. Nothing goes when a name would be left without a letter or a
 * digit, for fewer than two names, or without a heading (Favorites, All channels, a search).
 *
 * Returns the names in [names]' order: the same list when nothing goes.
 */
internal fun withoutSharedStart(names: List<String>, heading: String?): List<String> {
    if (heading.isNullOrBlank() || names.size < 2) return names
    val headingWords = words(heading)
    if (headingWords.isEmpty()) return names
    val first = names[0]
    var common = first.length
    for (name in names) {
        var i = 0
        val most = minOf(common, name.length)
        while (i < most && name[i] == first[i]) i++
        common = i
        if (common == 0) return names
    }
    for (cut in common downTo 1) {
        // Between two words in every name: the start ends a word, and each name goes on with a space
        // or a separator (before `common`, the names are alike, so the first one says it for all).
        if (isSeparator(first[cut - 1])) continue
        if (!names.all { it.length > cut && isSeparator(it[cut]) }) continue
        val dropped = words(first.substring(0, cut))
        if (dropped.isEmpty()) continue
        val said = dropped.all { w -> headingWords.any { h -> h == w || (w.length >= 2 && h.startsWith(w)) } }
        if (!said) continue
        val rest = names.map { it.substring(cut).trimStart(::isSeparator) }
        if (rest.all { r -> r.any(Char::isLetterOrDigit) }) return rest
    }
    return names
}
