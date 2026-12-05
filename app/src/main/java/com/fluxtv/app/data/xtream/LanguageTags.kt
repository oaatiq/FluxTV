package com.fluxtv.app.data.xtream

import java.util.Locale

/**
 * A name split at the label providers put before it: [tag] the label as written, without its signs
 * ("AR-4K" of "|AR-4K| القدر"), or null when there is none; [rest] the name after it.
 */
data class TaggedName(val tag: String?, val rest: String) {
    /** The language the label stands for ("AR" of "AR-4K"), by which a language is hidden; null for none. */
    val language: String? get() = tag?.let(LanguageTags::languageOf)
}

/**
 * The language labels providers start names with: "|FR| Lupin", "|MULTI| Dark", "[EN] The Office",
 * "|AR-4K| القدر". Every film and series of a category repeated it, before the title, so that a
 * poster's narrow title showed "|MULTI| Hear…": it shows as a small badge instead, and a language
 * can be hidden, its films, series and categories with it (a provider lists the same series once
 * per language).
 */
object LanguageTags {
    private val BARS = Regex("""^\s*\|\s*([^|]{1,12}?)\s*\|\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val BRACKETS = Regex("""^\s*\[\s*([^\]]{1,12}?)\s*]\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val PARTS = Regex("""[\s\-_/.]+""")

    /** Labels that say how a film is made, not its language: shown, but never a language to hide. */
    private val NOT_LANGUAGES = setOf("4K", "8K", "UHD", "FHD", "HD", "SD", "HEVC", "H265", "3D", "HDR", "VIP", "NEW")

    /**
     * [name] split at its label; a name that is only a label, or has none, is all [TaggedName.rest].
     * A name that does not start with | or [ is not matched against either pattern: each row of a
     * channel list scrolling into sight asks, and a pattern match is a call into the system's regex
     * library, which most names cannot match anyway.
     */
    fun split(name: String): TaggedName {
        val first = firstNonSpace(name)
        val match = when (first) {
            '|' -> BARS.matchEntire(name)
            '[' -> BRACKETS.matchEntire(name)
            else -> null
        } ?: return TaggedName(null, name.trim())
        val tag = match.groupValues[1].trim()
        val rest = match.groupValues[2].trim()
        if (tag.none { it.isLetter() } || rest.none { it.isLetterOrDigit() }) return TaggedName(null, name.trim())
        return TaggedName(tag, rest)
    }

    /**
     * The first character of [text] that is not a space, or null for none. A pattern that starts
     * `^\s*` and a sign can only match a text whose first such character is that sign, as long as
     * every character the pattern's `\s` takes for a space is skipped here. Kotlin's isWhitespace
     * covers all of Android's but U+0085 (next line), so that one is skipped too. Skipping a few
     * more (U+001C to U+001F) only means the pattern is asked, and answers no.
     */
    fun firstNonSpace(text: String): Char? = text.firstOrNull { !it.isWhitespace() && it != '\u0085' }

    /** The language [tag] stands for: its first word in capitals ("AR" of "AR-4K"), or null for "4K" and the like. */
    fun languageOf(tag: String): String? {
        val first = tag.split(PARTS).firstOrNull { it.isNotEmpty() }?.uppercase(Locale.ROOT) ?: return null
        return first.takeIf { it.any(Char::isLetter) && it !in NOT_LANGUAGES }
    }

    /** The language of [name]'s label, if it has one. */
    fun languageOfName(name: String): String? = split(name).language

    /** Whether [name] is in one of the [hidden] languages. */
    fun isHidden(name: String, hidden: Set<String>): Boolean =
        hidden.isNotEmpty() && languageOfName(name)?.let { it in hidden } == true

    /** How [tag] reads on a badge: "AR-4K" as "AR 4K". */
    fun badge(tag: String): String = tag.split(PARTS).filter { it.isNotEmpty() }.joinToString(" ").uppercase(Locale.ROOT)

    /**
     * The languages [names] are labelled in, the most used first, with how many of [names] each
     * labels: what the viewer can choose to hide.
     */
    fun languagesIn(names: List<String>): List<Pair<String, Int>> =
        names.mapNotNull(::languageOfName).groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
}
