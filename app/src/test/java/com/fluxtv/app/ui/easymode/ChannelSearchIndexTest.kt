package com.fluxtv.app.ui.easymode

import com.fluxtv.app.data.model.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.text.Normalizer
import java.util.Locale

class ChannelSearchIndexTest {

    private fun channel(number: Int, name: String) =
        Channel(stableId = "u:$number", number = number, name = name, url = "http://example.test/$number")

    private val few = listOf(
        channel(1, "TF1 HD"),
        channel(2, "Météo France"),
        channel(3, "|FR| CANAL+ SPORT"),
        channel(12, "AR: MBC 1 ᴴᴰ"),
        channel(120, "BBC One"),
        channel(121, "ÉCOLE TV")
    )

    private fun find(index: ChannelSearchIndex, query: String) = runBlocking { index.find(query) }

    @Test
    fun findsANameWhateverItsCaseAndAccents() {
        val index = ChannelSearchIndex(few)
        assertEquals(listOf("Météo France"), find(index, "meteo").map { it.name })
        assertEquals(listOf("Météo France"), find(index, "MÉTÉO").map { it.name })
        assertEquals(listOf("ÉCOLE TV"), find(index, "ecole").map { it.name })
        assertEquals(listOf("|FR| CANAL+ SPORT"), find(index, "canal+").map { it.name })
    }

    @Test
    fun findsANumberByItsStart() {
        val index = ChannelSearchIndex(few)
        assertEquals(listOf(1, 12, 120, 121), find(index, "1").map { it.number })
        assertEquals(listOf(12, 120, 121), find(index, " 12 ").map { it.number })
    }

    @Test
    fun aBlankSearchFindsNothing() {
        val index = ChannelSearchIndex(few)
        assertTrue(find(index, "").isEmpty())
        assertTrue(find(index, "   ").isEmpty())
    }

    @Test
    fun foldingAPlainNameTheQuickWayFoldsItAsBefore() {
        val names = listOf(
            "TF1 HD", "bbc one", "|FR| CANAL+ SPORT", "UK: Sky Sports F1 FHD", "123", "", "  x  ",
            "Météo", "ÉCOLE", "Çanakkale TV", "ﬁlm ᴴᴰ", "МАТЧ! ТВ", "الجزيرة", "İstanbul", "Straße"
        )
        for (name in names) {
            val before = Regex("\\p{Mn}+").replace(Normalizer.normalize(name, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)
            assertEquals(name, before, foldForSearch(name))
        }
    }

    @Test
    fun aCancelledSearchStops() {
        val index = ChannelSearchIndex(many(5_000))
        var stopped = false
        try {
            runBlocking {
                // A letter typed since: the search under way is cancelled, and gives way.
                coroutineContext[Job]!!.cancel()
                try {
                    index.find("a")
                } catch (e: CancellationException) {
                    stopped = true
                    throw e
                }
            }
            fail("a cancelled search ran to its end")
        } catch (_: CancellationException) {
        }
        assertTrue(stopped)
    }

    @Test
    fun aLargePlaylistIsSearchedAsTheSmallOneIs() {
        val all = many(25_000)
        val index = ChannelSearchIndex(all)
        for (query in listOf("sport", "SPORT", "météo", "4", "250", "bein", "zz-none")) {
            val expected = all.filter {
                foldForSearch(it.name).contains(foldForSearch(query.trim())) || it.number.toString().startsWith(query.trim())
            }
            assertEquals(query, expected, find(index, query))
        }
    }

    /** [count] channels named as providers name them, with categories and tags before the names. */
    private fun many(count: Int): List<Channel> {
        val tags = listOf("|FR| ", "AR: ", "UK | ", "DE - ", "", "ES• ")
        val names = listOf("Sport", "Météo", "beIN SPORTS", "News", "Cinéma", "Kids", "Música", "Doc")
        return List(count) { i -> channel(i + 1, "${tags[i % tags.size]}${names[i % names.size]} ${i / names.size} HD") }
    }
}
