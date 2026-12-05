package com.fluxtv.app.ui.easymode

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Where a name can be cut between two words: a space, or a sign between words as providers use them. */
private val SEPARATORS = setOf('|', ':', '-', '–', '—', '·', '•', '/')

private fun isSeparator(c: Char) = c.isWhitespace() || c in SEPARATORS

private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
private val MARKS = Regex("\\p{M}+")

/**
 * The words of [text], in lower case and without accents, so that "Séries" is "series". A text of
 * plain letters, digits and signs (most labels, "FR" or "AR-4K", each time a row shows one) has no
 * accents to take off, and its words are its runs of letters and digits: it is cut up here, as the
 * patterns would, without them.
 */
internal fun foldedWords(text: String): List<String> {
    if (text.any { it.code >= 0x80 }) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
            .split(NON_WORD).filter { it.isNotEmpty() }
    }
    val words = ArrayList<String>(2)
    var start = -1
    for (i in 0..text.length) {
        val inWord = i < text.length && text[i].let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
        if (inWord && start < 0) start = i
        if (!inWord && start >= 0) {
            words += text.substring(start, i).lowercase(Locale.ROOT)
            start = -1
        }
    }
    return words
}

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
 * word is a name: "CINE+" stays under "FR| CINEMA"), or the code of a country or a language the
 * heading names ([codeSaid]: "MA" under "ARAB| MOROCCO المغرب"), so that a start the names share for
 * another reason stays: "TF1" in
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
    val headingWords = foldedWords(heading)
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
        if (!codeSaid(word, headingWords)) break
        if (said.isNotEmpty()) said.append(' ')
        said.append(word)
        var j = i
        while (j < n && !isSeparator(name[j]) && !isWordChar(name[j])) j++
        if (j < n && isSeparator(name[j])) (cuts ?: ArrayList<Cut>(4).also { cuts = it }).add(Cut(j, said.toString()))
    }
    return cuts ?: emptyList()
}

/**
 * Whether [word] (folded, as [foldedWords] gives it) is said by [headingWords]: it is one of them;
 * or it is a code of two or three letters one of them begins with ("AR" of "ARAB"); or it is the code
 * of a country or a language whose name, in one of the languages providers name categories in, is
 * among them: "MA" and "MAR" under "MOROCCO", "MAROC" or "المغرب", "DE" under "GERMANY" or "ALLEMAGNE".
 */
internal fun codeSaid(word: String, headingWords: List<String>): Boolean {
    if (headingWords.any { h -> h == word || (word.length in 2..MAX_CODE && h.startsWith(word)) }) return true
    if (word.length !in 2..3) return false
    return PlaceNames.of(word).any { name -> name.isNotEmpty() && headingWords.containsAll(name) }
}

/**
 * The names of the countries and languages a code stands for ("ma": Morocco, Maroc, المغرب, Marokko,
 * …; "de": Germany, Allemagne, Deutschland, German, Allemand, Deutsch, …), each as its folded words.
 * Worked out for a code the first time it is asked about, then kept: a list asks about few codes.
 */
private object PlaceNames {
    private val languages = listOf(
        Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN, Locale.ITALIAN, Locale("es"), Locale("pt"),
        Locale("nl"), Locale("tr"), Locale("ar")
    )
    private val known = ConcurrentHashMap<String, List<List<String>>>()
    private val countries: Set<String> by lazy { Locale.getISOCountries().toSet() }
    private val isoLanguages: Set<String> by lazy { Locale.getISOLanguages().toSet() }

    /** The ISO country codes of three letters ("MAR"), for the two-letter code each stands for. */
    private val threeLetters: Map<String, String> by lazy {
        Locale.getISOCountries().mapNotNull { code ->
            runCatching { Locale("", code).isO3Country }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { it.uppercase(Locale.ROOT) to code }
        }.toMap()
    }

    fun of(code: String): List<List<String>> = known.getOrPut(code) { namesOf(code) }

    private fun namesOf(code: String): List<List<String>> {
        val upper = code.uppercase(Locale.ROOT)
        val country = if (upper.length == 2) upper.takeIf { it in countries } else threeLetters[upper]
        val language = code.lowercase(Locale.ROOT).takeIf { it.length == 2 && it in isoLanguages }
        val names = LinkedHashSet<List<String>>()
        for (inLanguage in languages + Locale.getDefault()) {
            if (country != null) names += foldedWords(Locale("", country).getDisplayCountry(inLanguage))
            if (language != null) names += foldedWords(Locale(language).getDisplayLanguage(inLanguage))
        }
        // An unknown code is named by itself, which says nothing new.
        return names.filter { it != listOf(code) }
    }
}

/** A letter, a digit or a mark on one: what [foldedWords] keeps together as a word. */
private fun isWordChar(c: Char): Boolean = when (Character.getType(c).toByte()) {
    Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
    Character.MODIFIER_LETTER, Character.OTHER_LETTER,
    Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER,
    Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
    else -> false
}

/** One word as [foldedWords] gives it: lower case, without accents (at no cost for a plain one). */
private fun foldWord(word: String): String =
    if (word.all { it.code < 0x80 }) word.lowercase(Locale.ROOT)
    else Normalizer.normalize(word, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
