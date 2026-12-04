package com.fluxtv.app.ui.library

/**
 * Providers often name an episode after its series and numbers ("The Crown S01E01",
 * "|EN| The Crown - S01E02 - Hyde Park Corner"), which the episode row already shows.
 * [shown] keeps only what such a name adds; with nothing left it gives null, and the row
 * then just says "Episode N".
 */
object EpisodeTitles {
    /** Language tags at the start of a name: "|FR| ", "[MULTI] ". */
    private val leadingTag = Regex("""^\s*(?:\|[^|]{1,12}\||\[[^\]]{1,12}])\s*""")

    /** Season and episode: S01E02, S1 E2, S01.E02, Season 1 Episode 2, 1x02. */
    private val seasonEpisode = Regex(
        """(?i)(?:\bS(?:eason)?\s*\d{1,2}\s*[-._:]?\s*E(?:p(?:isode)?)?\.?\s*\d{1,4}\b|\b\d{1,2}x\d{1,4}\b)"""
    )

    /** A year in brackets right where the series name ended: "Dark (2017) S01E01". */
    private val leadingYear = Regex("""^\s*\(\d{4}\)""")

    private const val separators = " \t-–—:|._,·/"

    fun shown(title: String, seriesName: String, number: Int): String? {
        var rest = withoutTags(title)
        val series = withoutTags(seriesName).replace(Regex("""\s+"""), " ").trim()
        // The series name, also without a year the provider added to it: "Dark (2017)" -> "Dark".
        val names = listOf(series, series.replace(Regex("""\s*\(\d{4}\)\s*$"""), ""))
            .filter { it.isNotEmpty() }
            .distinct()
        for (name in names) {
            if (rest.startsWith(name, ignoreCase = true)) {
                rest = rest.substring(name.length).replace(leadingYear, "")
                break
            }
        }
        rest = rest.replace(seasonEpisode, " ")
        if (number > 0) {
            rest = rest.replace(Regex("""(?i)\b(?:Episode|Ep\.?|E)\s*0*$number\b"""), " ")
        }
        rest = rest.replace(Regex("""\s+"""), " ").trim { it in separators }
        if (rest.isEmpty() || rest.equals(series, ignoreCase = true) || isFileName(rest, series)) return null
        return rest
    }

    /**
     * A file's name rather than a title: one word joined by - _ or . that has the series' name in it,
     * "EN-Veliaht-Crown-Prince-2025-TR" under "Crown Prince".
     */
    private fun isFileName(name: String, series: String): Boolean {
        if (name.any { it.isWhitespace() } || name.none { it == '-' || it == '_' || it == '.' }) return false
        val words = wordsOf(name)
        val seriesWords = wordsOf(series)
        if (seriesWords.isEmpty() || seriesWords.size > words.size) return false
        return (0..words.size - seriesWords.size).any { start -> words.subList(start, start + seriesWords.size) == seriesWords }
    }

    private fun wordsOf(text: String): List<String> =
        text.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }

    private fun withoutTags(name: String): String {
        var s = name
        while (true) {
            val next = s.replaceFirst(leadingTag, "")
            if (next == s) return s.trim()
            s = next
        }
    }
}
