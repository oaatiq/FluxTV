package com.fluxtv.app.ui.easymode

import com.fluxtv.app.data.xtream.LanguageTags
import com.fluxtv.app.data.xtream.TaggedName
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The names a list shows are taken apart without patterns where no pattern can match (a label must
 * start with |, [ or a capital) and without accents to take off where there are none: these say the
 * answers are the same as the patterns' were, for names of every sort.
 */
class NameShortcutsTest {

    /** What LanguageTags.split and ProviderTag.split were before the shortcuts: every name through the patterns. */
    private object Patterns {
        val BARS = Regex("""^\s*\|\s*([^|]{1,12}?)\s*\|\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
        val BRACKETS = Regex("""^\s*\[\s*([^\]]{1,12}?)\s*]\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
        val BAR = Regex("""^\s*([A-Z]{2,6}(?:-[A-Z0-9]{1,4})?)\s*\|\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
        val COLON = Regex("""^\s*([A-Z]{2,3})\s*:\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
        val REGIONS = setOf("ARAB", "ARABIC", "MULTI", "LATAM", "LATINO", "EXYU", "ASIA", "AFRICA", "INDIA", "KURD")
        val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        val MARKS = Regex("\\p{M}+")

        fun languageSplit(name: String): TaggedName {
            val match = BARS.matchEntire(name) ?: BRACKETS.matchEntire(name) ?: return TaggedName(null, name.trim())
            val tag = match.groupValues[1].trim()
            val rest = match.groupValues[2].trim()
            if (tag.none { it.isLetter() } || rest.none { it.isLetterOrDigit() }) return TaggedName(null, name.trim())
            return TaggedName(tag, rest)
        }

        fun providerSplit(name: String): TaggedName {
            val labelled = languageSplit(name)
            if (labelled.tag != null) return labelled
            val bar = BAR.matchEntire(name)
            if (bar != null) {
                val tag = bar.groupValues[1]
                val code = tag.substringBefore('-')
                if (code.length <= 3 || code in REGIONS) return tagged(name, tag, bar.groupValues[2])
            }
            val colon = COLON.matchEntire(name) ?: return labelled
            return tagged(name, colon.groupValues[1], colon.groupValues[2])
        }

        private fun tagged(name: String, tag: String, rest: String): TaggedName {
            val trimmed = rest.trim()
            return if (trimmed.any { it.isLetterOrDigit() }) TaggedName(tag, trimmed) else TaggedName(null, name.trim())
        }

        fun foldedWords(text: String): List<String> =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
                .split(NON_WORD).filter { it.isNotEmpty() }
    }

    /** Names as providers write them, and names built at random from the signs that matter, spaces of every kind among them. */
    private val names: List<String> by lazy {
        val written = listOf(
            "", " ", "|", "[", "|MA| POP CHOUMICHA", "ARAB| ROTANA روتانا", "FR| TF1", "AR: BEIN SPORTS 1 HD",
            "|AR-4K| القدر", "[EN] BBC One", "  | FR |Lupin ", "Love | Death", "SPORTS | EVENTS", "TF1: 20H",
            "FR|", "2M Monde", "|2024| Best of", " |FR| TF1", "\u0085AR: MBC", " ARAB| ROTANA",
            "\tFR | TV5", "\u001C|FR| TF1", "ÉS| x", "fr| TF1", "MULTI| Dark", "ARABIC| X", "ABCDEFG| X",
            "AR-4K| Y", "AR-4KUHD| Y", "[]", "[ EN ]", "| | x", "Séries Films", "beIN SPORTS 1", "1 | 2",
        )
        val signs = "|[]:- \t \u0085 \u001CAFRZaé4Kا".toList()
        val random = Random(1234)
        written + List(40_000) { String(CharArray(random.nextInt(0, 12)) { signs[random.nextInt(signs.size)] }) }
    }

    @Test
    fun labelsAreFoundAsThePatternsFoundThem() {
        for (name in names) {
            assertEquals("LanguageTags.split(\"$name\")", Patterns.languageSplit(name), LanguageTags.split(name))
            assertEquals("ProviderTag.split(\"$name\")", Patterns.providerSplit(name), ProviderTag.split(name))
        }
    }

    @Test
    fun wordsAreFoldedAsThePatternsFoldedThem() {
        val random = Random(99)
        val plain = (32..126).map { it.toChar() }
        val texts = names + List(20_000) { String(CharArray(random.nextInt(0, 16)) { plain[random.nextInt(plain.size)] }) } +
            listOf("FR", "AR-4K", "ARAB| MOROCCO المغرب", "Séries", "TF1 HD", "--a--B--", "x_y", "4k/UHD")
        for (text in texts) {
            assertEquals("foldedWords(\"$text\")", Patterns.foldedWords(text), foldedWords(text))
        }
    }

    /**
     * Every character Android's patterns take for a space (`\s`: Unicode's White_Space, and the
     * separators of [\t\n\f\r\p{Z}] as ICU once defined it) is passed over before a label's first sign.
     */
    @Test
    fun everySpaceIsPassedOver() {
        val unicodeSpace = Regex("""(?U)\s""")
        for (code in 0..0xFFFF) {
            val c = code.toChar()
            val separator = Character.getType(c).toByte().let {
                it == Character.SPACE_SEPARATOR || it == Character.LINE_SEPARATOR || it == Character.PARAGRAPH_SEPARATOR
            }
            if (unicodeSpace.matches(c.toString()) || separator || c in "\t\n\u000C\r") {
                assertNull("U+%04X".format(code), LanguageTags.firstNonSpace(c.toString()))
            }
        }
    }
}
