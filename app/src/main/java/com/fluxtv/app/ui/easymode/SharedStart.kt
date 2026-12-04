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
 * The names a category's channel list shows: without the start most of them share, when the
 * category's own name, at the top of the list, already says it. A provider often names every channel
 * of a category after it ("|FR| DISNEYPLUS EVENTS 01", "|FR| DISNEYPLUS EVENTS 02"), and the end, the
 * one part that tells them apart, is what a list too narrow for the whole name cuts off: every row
 * then reads the same. Under the heading "FR| DISNEYPLUS EVENTS", "01" and "02" say what they are.
 *
 * Only whole words go: a start ends where a name goes on with a space or a sign between words
 * (| : - · / and the like), which goes too. Each of its words must be in [heading], or be a code of
 * two or three letters one of its words begins with, as "AR" does "ARAB" and "MA" "MAROC" (a longer
 * word is a name: "CINE+" stays under "FR| CINEMA"), so that a start the names share for another
 * reason stays: "TF1" in
 * "TF1 HD" and "TF1 Séries Films", under "FR| TNT".
 *
 * More than half the names must start with it, not all of them: one entry named otherwise (a
 * "##### DISNEYPLUS EVENTS #####" a provider puts at the top as a title, "FR| DISNEYPLUS EVENTS 16"
 * without the first sign) used to keep every other name whole. Such an entry stays as it is. Each
 * name loses the longest start that most names share and that leaves it a letter or a digit; a name
 * that would be left without one, or that starts otherwise, stays whole. Nothing goes for fewer than
 * two names, or without a heading (Favorites, All channels, a search).
 *
 * Returns the names in [names]' order: the same list when nothing goes. Quick enough for a category
 * of thousands of channels on the main thread: each name is read only as far as its first word the
 * heading does not say.
 */
internal fun withoutSharedStart(names: List<String>, heading: String?): List<String> {
    if (heading.isNullOrBlank() || names.size < 2) return names
    val headingWords = words(heading)
    if (headingWords.isEmpty()) return names
    val cuts = names.map { saidStarts(it, headingWords) }
    // How many names each start is one of, by its words.
    val counts = HashMap<String, Int>()
    for (list in cuts) for (cut in list) counts[cut.words] = (counts[cut.words] ?: 0) + 1
    val shared = counts.filterValues { it > names.size / 2 }.keys
    if (shared.isEmpty()) return names
    var changed = false
    val result = names.mapIndexed { i, name ->
        val rest = cuts[i].asReversed().firstNotNullOfOrNull { cut ->
            if (cut.words !in shared) null
            else name.substring(cut.end).trimStart(::isSeparator).takeIf { r -> r.any(Char::isLetterOrDigit) }
        }
        if (rest == null) name else rest.also { changed = true }
    }
    return if (changed) result else names
}

/** The longest code of a language or a country ("FR", "ESP") that stands for a longer word of the heading. */
private const val MAX_CODE = 3

/** A place [end] where a name can be cut after its first [words] (folded, one space between them). */
private class Cut(val end: Int, val words: String)

/**
 * The places [name] can be cut after words [headingWords] all say, shortest first: where a word
 * ends, and what follows it (a sign such as the "+" of "CANAL+", if any) goes on with a separator.
 * Read only as far as the first word the heading does not say.
 */
private fun saidStarts(name: String, headingWords: List<String>): List<Cut> {
    var cuts: ArrayList<Cut>? = null
    val said = StringBuilder()
    var i = 0
    val n = name.length
    while (i < n) {
        while (i < n && !isWordChar(name[i])) i++
        if (i >= n) break
        val start = i
        while (i < n && isWordChar(name[i])) i++
        val word = foldWord(name.substring(start, i))
        if (headingWords.none { h -> h == word || (word.length in 2..MAX_CODE && h.startsWith(word)) }) break
        if (said.isNotEmpty()) said.append(' ')
        said.append(word)
        var j = i
        while (j < n && !isSeparator(name[j]) && !isWordChar(name[j])) j++
        if (j < n && isSeparator(name[j])) (cuts ?: ArrayList<Cut>(4).also { cuts = it }).add(Cut(j, said.toString()))
    }
    return cuts ?: emptyList()
}

/** A letter, a digit or a mark on one: what [words] keeps together as a word. */
private fun isWordChar(c: Char): Boolean = when (Character.getType(c).toByte()) {
    Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
    Character.MODIFIER_LETTER, Character.OTHER_LETTER,
    Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
    Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
    else -> false
}

/** One word as [words] gives it: lower case, without accents (at no cost for a plain one). */
private fun foldWord(word: String): String =
    if (word.all { it.code < 0x80 }) word.lowercase(Locale.ROOT)
    else Normalizer.normalize(word, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
