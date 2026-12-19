package com.fluxtv.app

import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.guide.GuideOutcome
import com.fluxtv.app.data.repository.RefreshOutcome
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The Now / Next that TV shows ([AppContainer.displayedGuide]), on the app's own parts put together as
 * they are in the app. The guide comes after the channels, at the first run and at each start: in 2.2
 * it was looked at only when the channels changed, so no programme ever showed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DisplayedGuideTest {

    private val context = RuntimeEnvironment.getApplication()

    private val home = playlist("p1", "Home")
    private val cabin = playlist("p2", "Cabin")

    private fun playlist(id: String, name: String) =
        SavedPlaylist(id = id, name = name, url = File(context.filesDir, "$id.m3u").absolutePath, type = "file")

    /** [playlist] as its provider has it now: [names], each with its place in the guide. */
    private fun serve(playlist: SavedPlaylist, vararg names: String) = File(playlist.url).writeText(
        "#EXTM3U\n" + names.joinToString("") {
            "#EXTINF:-1 tvg-id=\"${it.lowercase()}.fr\" group-title=\"All\",$it\nhttp://${playlist.id}.example/live/u/p/$it.ts\n"
        }
    )

    /** A guide that says [title] is on [channel] now. */
    private fun guide(channel: String, title: String): List<String> {
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        fun at(offsetMs: Long) = format.format(Date(now + offsetMs))
        val file = File(context.cacheDir, "guide.xml")
        file.writeText(
            "<?xml version=\"1.0\"?><tv><channel id=\"${channel.lowercase()}.fr\"><display-name>$channel</display-name></channel>" +
                "<programme channel=\"${channel.lowercase()}.fr\" start=\"${at(-1_800_000)}\" stop=\"${at(1_800_000)}\"><title>$title</title></programme></tv>"
        )
        return listOf(file.path)
    }

    private suspend fun AppContainer.download(playlist: SavedPlaylist, sources: List<String>) {
        val outcome = guideRepository.refresh(sources, playlist.id, channelRepository.channels.value, "test")
        assertTrue(outcome is GuideOutcome.Loaded)
    }

    private fun AppContainer.titleOf(channel: String, guide: Guide): String? =
        channelRepository.channels.value.firstOrNull { it.name == channel }
            ?.let { guide.nowAndNext(it, System.currentTimeMillis())?.now?.title }

    /** Waits for TV to show [title] on [channel]: the guide is worked out on another thread, slowly on a busy machine. */
    private suspend fun AppContainer.assertShows(title: String?, channel: String, message: String) {
        withTimeoutOrNull(20_000L) { displayedGuide.first { titleOf(channel, it) == title } }
        assertEquals(message, title, titleOf(channel, displayedGuide.value))
    }

    @Before
    fun startClean() {
        context.filesDir.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
    }

    @Test
    fun theGuideShowsWheneverItComes() = runBlocking {
        SettingsRepository(context).addPlaylist(home, activate = true)
        serve(home, "TF1", "M6")
        val first = AppContainer(context)
        assertTrue(first.channelRepository.refresh(home) is RefreshOutcome.Success)
        first.assertShows(null, "TF1", "no guide yet")
        first.download(home, guide("TF1", "Journal"))
        first.assertShows("Journal", "TF1", "the first run: the guide comes after the channels")

        // The next start, as AppViewModel has it: the saved channels, then the saved guide.
        val later = AppContainer(context)
        later.channelRepository.loadFromCache(home.id)
        later.assertShows(null, "TF1", "the saved guide not read yet")
        later.guideRepository.loadFromCache(home.id)
        later.assertShows("Journal", "TF1", "the next start: the saved guide comes after the saved channels")

        later.download(home, guide("TF1", "Le 13 heures"))
        later.assertShows("Le 13 heures", "TF1", "downloaded again, with the channels as they were")

        serve(home, "TF1", "M6", "Arte")
        assertTrue(later.channelRepository.refresh(home) is RefreshOutcome.Success)
        later.assertShows("Le 13 heures", "TF1", "the guide stays with a channel added")
    }

    @Test
    fun anotherPlaylistsGuideIsNotShown() = runBlocking {
        SettingsRepository(context).addPlaylist(home, activate = true)
        // The same channel in both, so that the guide of one would do for the other.
        serve(home, "TF1", "M6")
        serve(cabin, "TF1", "Arte")
        val container = AppContainer(context)
        assertTrue(container.channelRepository.refresh(home) is RefreshOutcome.Success)
        container.download(home, guide("TF1", "Journal"))
        container.assertShows("Journal", "TF1", "the guide of the playlist on TV")

        assertTrue("the other playlist is put in use", container.channelRepository.activate(cabin) is RefreshOutcome.Success)
        container.assertShows(null, "TF1", "the guide there is was made for the playlist before")
        container.download(cabin, guide("TF1", "Le 20 heures"))
        container.assertShows("Le 20 heures", "TF1", "its own guide has come")
    }
}
