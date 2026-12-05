package com.fluxtv.app.ui.easymode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.fluxtv.app.data.xtream.LanguageTags
import com.fluxtv.app.data.xtream.TaggedName
import com.fluxtv.app.ui.theme.LocalTidyNames
import java.util.Locale

/**
 * A channel's or a category's name as FluxTV shows it: the label the provider put before it ("MA" of
 * "|MA| 2M", "ARAB" of "ARAB| ROTANA") on a small badge, or null for none, and the name after it.
 */
internal data class ShownName(val badge: String?, val text: String)

/**
 * How the names under one [heading] (a category's name; null for Favorites, All channels and a
 * search) are shown, one row at a time: only the rows on screen are worked out, so a list of 20 000
 * channels costs what it did. [tidy]: names written all in capitals are shown in ordinary ones
 * ([tidyCapitals]), as Preferences says.
 *
 * The label goes to a badge, where it takes little room and reads as what it is rather than as the
 * start of the name; under a heading that already says it (a "MA" under "ARAB| MOROCCO"), it goes.
 */
internal class NameShower(heading: String?, private val tidy: Boolean) {
    private val headingWords = heading?.let(::foldedWords).orEmpty()

    fun show(name: String): ShownName {
        val tagged = ProviderTag.split(name)
        val badge = tagged.tag?.let { tag ->
            val parts = foldedWords(tag)
            // "AR-4K" under a heading that says "AR": the 4K is still worth a badge.
            val unsaid = if (parts.isNotEmpty() && headingWords.isNotEmpty() && codeSaid(parts[0], headingWords)) parts.drop(1) else parts
            unsaid.takeIf { it.isNotEmpty() }?.joinToString(" ")?.uppercase(Locale.ROOT)
        }
        return ShownName(badge, if (tidy) tidyCapitals(tagged.rest) else tagged.rest)
    }
}

/**
 * The labels providers put before live channels' and categories' names. Those of films and series
 * ("|FR| Lupin", "[EN] The Office", [LanguageTags]) and, besides, a code followed by a bar or a colon
 * and no leading sign: "FR| TF1", "ARAB| ROTANA", "AR: BEIN SPORTS 1". Without the leading sign
 * only a code is taken: two or three capitals (four or more only for the few region labels
 * providers use, such as ARAB or MULTI) before a bar, two or three before a colon. "Love | Death"
 * and "SPORTS | EVENTS" stay whole.
 */
internal object ProviderTag {
    private val BAR = Regex("""^\s*([A-Z]{2,6}(?:-[A-Z0-9]{1,4})?)\s*\|\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val COLON = Regex("""^\s*([A-Z]{2,3})\s*:\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val REGIONS = setOf("ARAB", "ARABIC", "MULTI", "LATAM", "LATINO", "EXYU", "ASIA", "AFRICA", "INDIA", "KURD")

    fun split(name: String): TaggedName {
        val labelled = LanguageTags.split(name)
        if (labelled.tag != null) return labelled
        // Both patterns start with a capital, after any spaces, and need their sign: a name that
        // cannot match is not matched against them (most names, each time a row scrolls into sight;
        // see LanguageTags.split).
        if (LanguageTags.firstNonSpace(name) !in 'A'..'Z') return labelled
        val bar = if ('|' in name) BAR.matchEntire(name) else null
        if (bar != null) {
            val tag = bar.groupValues[1]
            val code = tag.substringBefore('-')
            if (code.length <= 3 || code in REGIONS) return tagged(name, tag, bar.groupValues[2])
        }
        val colon = (if (':' in name) COLON.matchEntire(name) else null) ?: return labelled
        return tagged(name, colon.groupValues[1], colon.groupValues[2])
    }

    private fun tagged(name: String, tag: String, rest: String): TaggedName {
        val trimmed = rest.trim()
        return if (trimmed.any { it.isLetterOrDigit() }) TaggedName(tag, trimmed) else TaggedName(null, name.trim())
    }
}

/**
 * [text] in ordinary capitals when the provider wrote it all in capitals: "POP MASRAHIYAT TELEMAROC"
 * reads "Pop Masrahiyat Telemaroc", which is quicker to read, from a sofa too, and narrower, so more
 * of a name fits its row. A name with any small letter is written as the provider meant and stays
 * as it is ("beIN SPORTS", "TF1 Séries Films"), and so does one with no word of four letters or
 * more ("MBC 1", "TF1 HD"): it is codes and initials.
 *
 * In a name it changes, a word stays in capitals when it is initials or a code: one with a digit
 * ("TF1", "2M", "4K"), one without a vowel ("MBC", "HD", "TV"), or one of the brands and codes in
 * [KEEP] ("HBO", "ESPN", "USA"). Only Latin letters are changed: Arabic has no capitals, and the
 * initials of other alphabets cannot be told from words.
 */
internal fun tidyCapitals(text: String): String {
    if (text.none { it.isLetter() && isLatin(it) }) return text
    if (text.any { it.isLowerCase() && isLatin(it) }) return text
    var hasLongWord = false
    var run = 0
    for (c in text) {
        if (c.isLetter() && isLatin(c)) {
            run++
            if (run >= 4) { hasLongWord = true; break }
        } else {
            run = 0
        }
    }
    if (!hasLongWord) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (!isWordPart(c)) {
            out.append(c)
            i++
            continue
        }
        var end = i
        while (end < text.length && isWordPart(text[end])) end++
        out.append(tidyWord(text.substring(i, end)))
        i = end
    }
    return out.toString()
}

/** Words kept in capitals however they look: brands, codes and initials with a vowel in them. */
private val KEEP = setOf(
    "HBO", "OCS", "AMC", "ITV", "ESPN", "AXN", "OSN", "RAI", "ART", "TVE", "TVA", "RTP", "RTS", "ABC",
    "DAZN", "UFC", "WWE", "NBA", "LBCI", "OTV", "DMC", "NTV", "ATV", "USA", "UK", "US", "UAE", "KSA",
    "EU", "AD", "VIP", "UHD", "HEVC", "HDR", "SAT", "II", "III", "IV", "VOD", "PPV", "TOD"
)

/** Brands written in their own capitals. */
private val OWN_CAPITALS = mapOf("BEIN" to "beIN", "IPTV" to "IPTV")

private fun tidyWord(word: String): String {
    OWN_CAPITALS[word]?.let { return it }
    if (word.any { it.isDigit() } || word in KEEP) return word
    if (word.any { !isLatin(it) && it.isLetter() }) return word
    if (word.none { it.uppercaseChar() in VOWELS }) return word
    // "L'EQUIPE" and "AL-AOULA": each part after a sign begins with a capital.
    val out = StringBuilder(word.length)
    var start = true
    for (c in word) {
        if (c.isLetter()) {
            out.append(if (start) c else c.lowercaseChar())
            start = false
        } else {
            out.append(c)
            start = c == '-' || c == '\'' || c == '’'
        }
    }
    return out.toString()
}

private const val VOWELS = "AEIOUYÀÁÂÄÃÅÈÉÊËÌÍÎÏÒÓÔÖÕÙÚÛÜÝ"

private fun isWordPart(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-'

/** Whether [c] is a Latin letter; the plain ones are told without looking it up. */
private fun isLatin(c: Char) =
    if (c.code < 0x80) c in 'A'..'Z' || c in 'a'..'z'
    else Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN

/** A [NameShower] for the names under [heading], tidied as Preferences says ([LocalTidyNames]). */
@Composable
internal fun rememberNameShower(heading: String?): NameShower {
    val tidy = LocalTidyNames.current
    return remember(heading, tidy) { NameShower(heading, tidy) }
}

/** [name] as shown under [heading] (a channel's own category, for the channel playing). */
@Composable
internal fun rememberShownName(name: String, heading: String?): ShownName {
    val shower = rememberNameShower(heading)
    return remember(name, shower) { shower.show(name) }
}
