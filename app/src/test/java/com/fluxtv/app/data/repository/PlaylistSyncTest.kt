package com.fluxtv.app.data.repository

import com.fluxtv.app.data.cache.CachedPlaylist
import com.fluxtv.app.data.cache.PlaylistCache
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.remote.PlaylistFetcher
import com.fluxtv.app.data.settings.SavedPlaylist
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * How a refresh follows the playlist's own changes: channels added, changed and removed at the
 * source, and what a server sends in place of its playlist. Each test serves the playlist from a
 * file, as a playlist saved as a file on the TV is read, through the same fetcher, parser and merge
 * as a link.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistSyncTest {

    private val context = RuntimeEnvironment.getApplication()
    private val source = File(context.filesDir, "source.m3u")
    private val source2 = File(context.filesDir, "source2.m3u")
    private val playlist = SavedPlaylist(id = "p1", name = "Home", url = source.absolutePath, type = "file")
    private var now = 1_800_000_000_000L
    private val log = ArrayList<String>()

    private class E(val name: String, val url: String, val tvgId: String? = null, val group: String? = null, val logo: String? = null, val chno: Int? = null)

    private fun serve(vararg entries: E) = serve(entries.toList())

    private fun serve(entries: List<E>) {
        source.writeText(
            "#EXTM3U\n" + entries.joinToString("") { e ->
                val attrs = listOfNotNull(
                    e.tvgId?.let { "tvg-id=\"$it\"" },
                    e.logo?.let { "tvg-logo=\"$it\"" },
                    e.group?.let { "group-title=\"$it\"" },
                    e.chno?.let { "tvg-chno=\"$it\"" }
                ).joinToString(" ")
                "#EXTINF:-1 $attrs,${e.name}\n${e.url}\n"
            }
        )
    }

    private fun repository() = ChannelRepository(PlaylistCache(context), PlaylistFetcher(context), log = { log += it }, clock = { now })

    private fun ChannelRepository.update(manual: Boolean = false) = runBlocking { refresh(playlist, manual = manual) }

    private fun ChannelRepository.named(name: String): Channel? = channels.value.firstOrNull { it.name == name }

    private fun ChannelRepository.ids() = channels.value.associate { it.name to it.stableId }

    private val sport = E("Sport", "http://p.example/live/u/p/2.ts", group = "Sports")
    private val base = listOf(
        E("News", "http://p.example/live/u/p/1.ts", tvgId = "news.fr", group = "News"),
        sport,
        E("Cinema", "http://p.example/live/u/p/3.ts", group = "Films"),
        E("Music HD", "http://p.example/live/u/p/4.ts", tvgId = "music.fr", group = "Music"),
        E("Music SD", "http://p.example/live/u/p/5.ts", tvgId = "music.fr", group = "Music")
    )

    /** [count] channels without tvg-ids, named and numbered from [from]. */
    private fun many(count: Int, from: Int = 1) = (from until from + count).map { E("Channel $it", "http://p.example/live/u/p/$it.ts", group = "All") }

    @Before
    fun startClean() {
        context.filesDir.listFiles()?.forEach { it.delete() }
    }

    // ---- added, changed, removed ----

    @Test
    fun anAddedChannelComesWithItsDetailsAfterTheLastNumber() {
        serve(base)
        val repo = repository()
        repo.update()
        serve(base.take(1) + E("Docs", "http://p.example/live/u/p/9.ts", tvgId = "docs.fr", group = "Docs", logo = "http://l.example/d.png") + base.drop(1))
        val outcome = repo.update() as RefreshOutcome.Success
        assertEquals(1, outcome.added)
        assertEquals(0, outcome.removed)
        val docs = repo.named("Docs")!!
        assertEquals(6, docs.number)
        assertEquals("http://p.example/live/u/p/9.ts", docs.url)
        assertEquals("Docs", docs.group)
        assertEquals("docs.fr", docs.tvgId)
        assertEquals("http://l.example/d.png", docs.logoUrl)
    }

    @Test
    fun aRemovedChannelIsGoneAfterTheRefresh() {
        serve(base)
        val repo = repository()
        repo.update()
        serve(base - sport)
        val outcome = repo.update() as RefreshOutcome.Success
        assertNull(repo.named("Sport"))
        assertEquals(1, outcome.removed)
        // And from the list saved for the next start.
        val later = repository().apply { loadFromCache("p1") }
        assertNull(later.named("Sport"))
    }

    @Test
    fun aChannelRenamedAtTheSameAddressKeepsItsIdentityAndNumber() {
        serve(base)
        val repo = repository()
        repo.update()
        val before = repo.named("Sport")!!
        serve(base.map { if (it === sport) E("Sport HD", it.url, group = it.group) else it })
        val outcome = repo.update() as RefreshOutcome.Success
        val renamed = repo.named("Sport HD")!!
        assertEquals(before.stableId, renamed.stableId)
        assertEquals(before.number, renamed.number)
        assertEquals(0, outcome.added)
        assertEquals(0, outcome.removed)
        assertEquals(base.size, repo.channels.value.size)
    }

    @Test
    fun aChannelRenamedWithANewGuideIdAtTheSameAddressKeepsItsIdentity() {
        serve(base)
        val repo = repository()
        repo.update()
        val before = repo.named("News")!!
        serve(base.map { if (it.name == "News") E("News 24", it.url, tvgId = "news24.fr", group = it.group) else it })
        repo.update()
        val renamed = repo.named("News 24")!!
        assertEquals(before.stableId, renamed.stableId)
        assertEquals("news24.fr", renamed.tvgId)
    }

    @Test
    fun aProviderNumberThatIsNoneOrADuplicateOrAbsurdIsNotHonoured() {
        // MTV-017: 0 and less are the provider's "none"; the first claim to a number has it; a
        // number absurdly large claims nothing; and no number the list hands out is taken twice.
        // Unclaimed entries are numbered past the highest the list has (First's 5), not into a gap.
        serve(
            E("None", "http://p.example/live/u/p/1.ts", chno = 0),
            E("Negative", "http://p.example/live/u/p/2.ts", chno = -3),
            E("First", "http://p.example/live/u/p/3.ts", chno = 5),
            E("Second", "http://p.example/live/u/p/4.ts", chno = 5),
            E("Absurd", "http://p.example/live/u/p/5.ts", chno = 2_000_000_000),
            E("Plain", "http://p.example/live/u/p/6.ts")
        )
        val repo = repository()
        repo.update()
        val numbers = repo.channels.value.associate { it.name to it.number }
        assertEquals(1, numbers["None"])
        assertEquals(2, numbers["Negative"])
        assertEquals(5, numbers["First"])
        assertEquals(6, numbers["Second"])
        assertEquals(7, numbers["Absurd"])
        assertEquals(8, numbers["Plain"])
    }

    @Test
    fun aLaterClaimDoesNotTakeTheNumberAnEarlierEntryWasGiven() {
        // The claim is reserved before any gap is filled, so the second channel is not numbered 4.
        serve(
            E("Late Claim", "http://p.example/live/u/p/1.ts"),
            E("A", "http://p.example/live/u/p/2.ts"),
            E("B", "http://p.example/live/u/p/3.ts"),
            E("Claimed", "http://p.example/live/u/p/4.ts", chno = 4)
        )
        val repo = repository()
        repo.update()
        val numbers = repo.channels.value.associate { it.name to it.number }
        assertEquals(1, numbers["Late Claim"])
        assertEquals(2, numbers["A"])
        assertEquals(3, numbers["B"])
        assertEquals(4, numbers["Claimed"])
    }

    @Test
    fun aListSavedWithOneNumberTwiceIsNumberedUniquelyAgain() {
        // A list an old version saved with two channels of one number: the refresh heals it, and
        // the cache the next start reads has one channel to each number.
        val duplicated = Channel("id:news.fr", 7, "News", "http://p.example/live/u/p/1.ts", tvgId = "news.fr")
        PlaylistCache(context).save(CachedPlaylist(listOf(duplicated, duplicated.copy(stableId = "hash:x", name = "News HD", url = "http://p.example/live/u/p/2.ts")), now, playlistId = "p1"))
        serve(base)
        val repo = repository().apply { loadFromCache("p1") }
        repo.update()
        val numbers = repo.channels.value.map { it.number }
        assertEquals(numbers.size, numbers.toSet().size)
        val restarted = repository().apply { loadFromCache("p1") }
        assertEquals(restarted.channels.value.associate { it.stableId to it.number }, repo.channels.value.associate { it.stableId to it.number })
    }

    @Test
    fun twoChannelsThatSwappedAddressesEachKeepTheirOwnIdentity() {
        val a = E("A", "http://p.example/live/u/p/10.ts", group = "G")
        val b = E("B", "http://p.example/live/u/p/11.ts", group = "G")
        serve(a, b)
        val repo = repository()
        repo.update()
        val ids = repo.ids()
        serve(E("A", b.url, group = "G"), E("B", a.url, group = "G"))
        repo.update()
        assertEquals(ids, repo.ids())
        assertEquals(b.url, repo.named("A")!!.url)
    }

    @Test
    fun anAddressSeveralChannelsShareGivesNoneOfThemAnotherIdentity() {
        val offline = "http://p.example/offline.ts"
        serve(E("A", offline, group = "G"), E("B", offline, group = "G"))
        val repo = repository()
        repo.update()
        val before = repo.ids().values.toSet()
        serve(E("C", offline, group = "H"), E("D", offline, group = "H"))
        repo.update()
        assertTrue(repo.ids().values.none { it in before })
    }

    @Test
    fun aChangedAddressLogoAndGroupReachTheChannelWithoutADuplicate() {
        serve(base)
        val repo = repository()
        repo.update()
        val before = repo.named("News")!!
        serve(base.map { if (it.name == "News") E("News", "http://q.example/live/u/p/1.ts", tvgId = "news.fr", group = "Info", logo = "http://l.example/n2.png") else it })
        repo.update()
        val after = repo.named("News")!!
        assertEquals(before.stableId, after.stableId)
        assertEquals(before.number, after.number)
        assertEquals("http://q.example/live/u/p/1.ts", after.url)
        assertEquals("Info", after.group)
        assertEquals("http://l.example/n2.png", after.logoUrl)
        assertEquals(base.size, repo.channels.value.size)
    }

    // ---- versions that share a tvg-id ----

    @Test
    fun versionsOfOneGuideIdKeepTheirIdentitiesWhenListedTheOtherWayRound() {
        serve(base)
        val repo = repository()
        repo.update()
        val before = repo.channels.value.associate { it.name to (it.stableId to it.number) }
        serve(base.filter { !it.name.startsWith("Music") } + base.filter { it.name == "Music SD" } + base.filter { it.name == "Music HD" })
        repo.update()
        assertEquals(before, repo.channels.value.associate { it.name to (it.stableId to it.number) })
        assertEquals("id:music.fr", repo.named("Music HD")!!.stableId)
    }

    @Test
    fun aVersionLeftOutDoesNotHandItsIdentityToTheOther() {
        serve(base)
        val repo = repository()
        repo.update()
        val sd = repo.named("Music SD")!!
        serve(base.filter { it.name != "Music HD" })
        repo.update()
        assertEquals(sd.stableId, repo.named("Music SD")!!.stableId)
        assertEquals(sd.number, repo.named("Music SD")!!.number)
        // Back again, it is the channel it was.
        serve(base)
        repo.update()
        assertEquals("id:music.fr", repo.named("Music HD")!!.stableId)
        assertEquals(sd.stableId, repo.named("Music SD")!!.stableId)
    }

    @Test
    fun aMovedVersionKeepsThePlainIdItHadWhenTheOtherIsListedFirst() {
        serve(base)
        val repo = repository()
        repo.update()
        val hd = repo.named("Music HD")!!
        val sd = repo.named("Music SD")!!
        // Both move to another server, and the provider lists SD first: neither version sits at its
        // old address, so neither keeps the identity an exact match would give.
        serve(
            base.filter { !it.name.startsWith("Music") } +
                E("Music SD", "http://q.example/live/u/p/5.ts", tvgId = "music.fr", group = "Music") +
                E("Music HD", "http://q.example/live/u/p/4.ts", tvgId = "music.fr", group = "Music")
        )
        repo.update()
        assertEquals(hd.stableId, repo.named("Music HD")!!.stableId)
        assertEquals("id:music.fr", hd.stableId)
        assertEquals(sd.stableId, repo.named("Music SD")!!.stableId)
        assertEquals(hd.number, repo.named("Music HD")!!.number)
        assertEquals(sd.number, repo.named("Music SD")!!.number)
    }

    @Test
    fun aMovedVersionRenamedWithTheMoveKeepsItsPlainIdWhenListedSecond() {
        serve(base)
        val repo = repository()
        repo.update()
        val hd = repo.named("Music HD")!!
        val sd = repo.named("Music SD")!!
        // The same move, with HD renamed at the same time: the names now match the other way round.
        serve(
            base.filter { !it.name.startsWith("Music") } +
                E("Music SD", "http://q.example/live/u/p/5.ts", tvgId = "music.fr", group = "Music") +
                E("Music HD+", "http://q.example/live/u/p/4.ts", tvgId = "music.fr", group = "Music")
        )
        repo.update()
        assertEquals(hd.stableId, repo.named("Music HD+")!!.stableId)
        assertEquals(sd.stableId, repo.named("Music SD")!!.stableId)
    }

    @Test
    fun aPlainIdNotToBeReclaimedStillGoesToTheFirstVersion() {
        serve(base)
        val repo = repository()
        repo.update()
        val sd = repo.named("Music SD")!!
        // HD left out: SD is the only version left, and the plain id stays where it was.
        serve(base.filter { !it.name.startsWith("Music") } + E("Music SD", "http://q.example/live/u/p/5.ts", tvgId = "music.fr", group = "Music"))
        repo.update()
        assertEquals(sd.stableId, repo.named("Music SD")!!.stableId)
        // HD is back at its old address with the list reordered, and takes the plain id back; SD
        // keeps the identity it first had.
        serve(base.filter { !it.name.startsWith("Music") } + E("Music SD", "http://p.example/live/u/p/5.ts", tvgId = "music.fr", group = "Music") + base.filter { it.name == "Music HD" })
        repo.update()
        assertEquals("id:music.fr", repo.named("Music HD")!!.stableId)
        assertEquals(sd.stableId, repo.named("Music SD")!!.stableId)
    }

    @Test
    fun anUnmovedPairIsNotDisturbedByTheReclaim() {
        serve(base)
        val repo = repository()
        repo.update()
        // Reordered only: each version is recognised where it sits, and neither id changes.
        serve(base.filter { !it.name.startsWith("Music") } + base.filter { it.name == "Music SD" } + base.filter { it.name == "Music HD" })
        repo.update()
        assertEquals("id:music.fr", repo.named("Music HD")!!.stableId)
    }

    @Test
    fun anUnchangedListKeepsEveryIdentityItWasFirstGiven() {
        // Names with commas, and versions of one tvg-id: the identities a first load gives are those
        // every earlier version gave, which favorites are stored under.
        val list = base + E("Sport 1, HD", "http://p.example/live/u/p/7.ts", tvgId = "sport1.fr") +
            E("Sport 1, SD", "http://p.example/live/u/p/8.ts", tvgId = "sport1.fr")
        serve(list)
        val repo = repository()
        repo.update()
        val first = repo.channels.value.map { it.stableId to it.number }
        repeat(2) { repo.update() }
        assertEquals(first, repo.channels.value.map { it.stableId to it.number })
        assertEquals("id:sport1.fr", repo.named("Sport 1, HD")!!.stableId)
    }

    // ---- what a server sends in place of its playlist ----

    @Test
    fun aWebPageInPlaceOfThePlaylistLeavesTheChannelsAsTheyWere() {
        serve(base)
        val repo = repository()
        repo.update()
        val before = repo.channels.value
        source.writeText("<!DOCTYPE html>\n<html>\n<body>\n<h1>Temporarily down</h1>\n</body>\n</html>\n")
        val outcome = repo.update() as RefreshOutcome.Failed
        assertTrue(outcome.noChannels)
        assertTrue(outcome.keptExisting)
        assertTrue(outcome.reason, outcome.reason.startsWith("not a playlist"))
        assertEquals(before, repo.channels.value)
        assertEquals(before, repository().apply { loadFromCache("p1") }.channels.value)
    }

    @Test
    fun aMessageInPlaceOfThePlaylistLeavesTheChannelsAsTheyWere() {
        serve(base)
        val repo = repository()
        repo.update()
        val before = repo.channels.value
        source.writeText("Account expired\n")
        assertTrue((repo.update() as RefreshOutcome.Failed).noChannels)
        assertEquals(before, repo.channels.value)
    }

    // ---- a list lacking most of the channels ----

    @Test
    fun aListLackingMostChannelsIsHeldBackUntilALaterRefreshFindsTheSame() {
        serve(many(30))
        val repo = repository()
        repo.update()
        val numbers = repo.channels.value.associate { it.stableId to it.number }
        serve(many(10))

        val held = repo.update() as RefreshOutcome.Failed
        assertEquals(HeldBack(before = 30, after = 10, kept = 10), held.heldBack)
        assertTrue(held.keptExisting)
        assertEquals(30, repo.channels.value.size)
        assertEquals(RefreshProblem(now, "p1", heldBack = true), repo.lastProblem.value)

        now += SHRINK_CONFIRM_MS / 2
        assertNotNull((repo.update() as RefreshOutcome.Failed).heldBack)
        assertEquals(30, repo.channels.value.size)

        now += SHRINK_CONFIRM_MS / 2
        val done = repo.update() as RefreshOutcome.Success
        assertEquals(20, done.removed)
        assertEquals(10, repo.channels.value.size)
        assertNull(repo.lastProblem.value)
        assertTrue(repo.channels.value.all { numbers[it.stableId] == it.number })
        assertNull("nothing is waited for any more", PlaylistCache(context).loadHeldBack())
    }

    @Test
    fun aHeldBackListIsRememberedWhenFluxTvStartsAgain() {
        serve(many(30))
        repository().update()
        serve(many(10))
        assertNotNull((repository().apply { loadFromCache("p1") }.update() as RefreshOutcome.Failed).heldBack)

        now += SHRINK_CONFIRM_MS
        val restarted = repository().apply { loadFromCache("p1") }
        assertTrue(restarted.update() is RefreshOutcome.Success)
        assertEquals(10, restarted.channels.value.size)
    }

    @Test
    fun anotherPartOfTheListStartsTheWaitAgain() {
        serve(many(30))
        val repo = repository()
        repo.update()
        serve(many(10))
        repo.update()
        now += SHRINK_CONFIRM_MS
        // Cut short at another place: not the list seen an hour ago.
        serve(many(12))
        assertNotNull((repo.update() as RefreshOutcome.Failed).heldBack)
        now += SHRINK_CONFIRM_MS
        serve(many(12))
        assertTrue(repo.update() is RefreshOutcome.Success)
        assertEquals(12, repo.channels.value.size)
    }

    @Test
    fun aListOnlyOfNewChannelsDoesNotConfirmTheOtherOneSeenAnHourAgo() {
        serve(many(30))
        val repo = repository()
        repo.update()
        // Both keep none of the channels there are: without the list's own signature, the second
        // would be taken for the first an hour later.
        serve((11 until 21).map { E("Channel $it", "http://p.example/live/u/p/$it.ts", group = "All") })
        assertNotNull((repo.update() as RefreshOutcome.Failed).heldBack)
        now += SHRINK_CONFIRM_MS
        serve((21 until 31).map { E("Channel $it", "http://p.example/live/u/p/$it.ts", group = "All") })
        val again = repo.update() as RefreshOutcome.Failed
        assertNotNull("a list never seen before is not the one seen an hour ago", again.heldBack)
        assertEquals(30, repo.channels.value.size)
        now += SHRINK_CONFIRM_MS
        serve((21 until 31).map { E("Channel $it", "http://p.example/live/u/p/$it.ts", group = "All") })
        assertTrue(repo.update() is RefreshOutcome.Success)
        assertEquals(10, repo.channels.value.size)
    }

    @Test
    fun aListWhoseTransportParametersWereRenewedIsConfirmedAsTheSame() {
        serve(many(30))
        val repo = repository()
        repo.update()
        serve(many(10))
        repo.update()
        now += SHRINK_CONFIRM_MS / 2
        // The provider renewed what comes after the "?" of every address: the same list again.
        serve(many(10).map { E(it.name, "${it.url}?token=renewed") })
        assertNotNull((repo.update() as RefreshOutcome.Failed).heldBack)
        now += SHRINK_CONFIRM_MS
        serve(many(10).map { E(it.name, "${it.url}?token=renewed") })
        assertTrue(repo.update() is RefreshOutcome.Success)
        assertEquals(10, repo.channels.value.size)
    }

    @Test
    fun refreshNowPutsASmallerListInUseAtOnce() {
        serve(many(30))
        val repo = repository()
        repo.update()
        serve(many(10))
        val outcome = repo.update(manual = true) as RefreshOutcome.Success
        assertEquals(20, outcome.removed)
        assertEquals(10, repo.channels.value.size)
    }

    @Test
    fun aListLosingAThirdOrLessIsPutInUseAtOnce() {
        serve(many(30))
        val repo = repository()
        repo.update()
        serve(many(20))
        assertTrue(repo.update() is RefreshOutcome.Success)
        assertEquals(20, repo.channels.value.size)
    }

    @Test
    fun aSmallListMayLoseMostOfItsChannelsAtOnce() {
        serve(many(SHRINK_GUARD_MIN_CHANNELS - 1))
        val repo = repository()
        repo.update()
        serve(many(2))
        assertTrue(repo.update() is RefreshOutcome.Success)
        assertEquals(2, repo.channels.value.size)
    }

    @Test
    fun aListWhoseChannelsAllMovedServerIsNotHeldBack() {
        serve(many(30))
        val repo = repository()
        repo.update()
        val ids = repo.channels.value.map { it.stableId }
        serve(many(30).map { E(it.name, it.url.replace("p.example", "q.example"), group = it.group) })
        assertTrue(repo.update() is RefreshOutcome.Success)
        assertEquals(ids, repo.channels.value.map { it.stableId })
    }

    @Test
    fun aRefreshAskedBeforeTheLinkWasChangedDoesNotBringTheOldListBack() {
        serve(base)
        val repo = repository()
        repo.update()
        // Another playlist takes long; meanwhile the link is edited in Settings.
        serve(many(10))
        val edited = playlist.copy(url = source2.absolutePath)
        source2.writeText(
            "#EXTM3U\n" + many(10).joinToString("") { e ->
                "#EXTINF:-1 group-title=\"All\",${e.name}\n${e.url}\n"
            }
        )
        val stale = runBlocking {
            repo.refresh(playlist) {
                // The playlist saved under this id is no longer the one asked to refresh.
                false
            }
        } as RefreshOutcome.Failed
        assertTrue(stale.keptExisting)
        assertEquals(5, repo.channels.value.size)
        // The playlist as it now stands, at its new link, still goes in use afterwards.
        val current = runBlocking { repo.refresh(edited) }
        assertTrue(current is RefreshOutcome.Success)
        assertEquals(10, repo.channels.value.size)
    }

    // ---- a switch staged until the settings have taken it (MTV-009) ----

    /** Another playlist's list, three channels long, for a switch away from [playlist]. */
    private fun otherPlaylist(): Pair<SavedPlaylist, File> {
        val file = File(context.filesDir, "other.m3u")
        file.writeText(
            "#EXTM3U\n" + many(3).joinToString("") { e ->
                "#EXTINF:-1 group-title=\"All\",${e.name}\n${e.url}\n"
            }
        )
        return playlist.copy(id = "p2", name = "Other", url = file.absolutePath) to file
    }

    @Test
    fun aStagedActivationLeavesTheSavedListAloneUntilItIsCommitted() {
        serve(base)
        val repo = repository()
        repo.update()
        val (other, _) = otherPlaylist()
        // The switch loads and puts its channels on TV at once.
        assertTrue(runBlocking { repo.activate(other, stageCache = true) } is RefreshOutcome.Success)
        assertEquals("p2", repo.playlistId)
        assertEquals(3, repo.channels.value.size)
        // On disk, though, the list saved for the next start is still the playlist the settings
        // name: the save that puts the new one in the settings has not happened yet.
        assertEquals("p1", PlaylistCache(context).load()!!.playlistId)
        assertEquals(5, PlaylistCache(context).load()!!.channels.size)
        // The settings would not take the playlist: the staged list is forgotten, the saved one stays.
        runBlocking { repo.settleStagedCache(commit = false) }
        val disk = PlaylistCache(context).load()!!
        assertEquals("p1", disk.playlistId)
        assertEquals(5, disk.channels.size)
    }

    @Test
    fun aCommittedActivationKeepsItsChannelsForTheNextStart() {
        serve(base)
        val repo = repository()
        repo.update()
        val (other, _) = otherPlaylist()
        assertTrue(runBlocking { repo.activate(other, stageCache = true) } is RefreshOutcome.Success)
        // The settings took the playlist: its channels are saved for the next start.
        runBlocking { repo.settleStagedCache(commit = true) }
        val disk = PlaylistCache(context).load()!!
        assertEquals("p2", disk.playlistId)
        assertEquals(3, disk.channels.size)
        assertEquals("Other", disk.sourceName)
        // A later start reads them as the playlist in use.
        val later = repository().apply { loadFromCache("p2") }
        assertEquals(3, later.channels.value.size)
    }

    @Test
    fun anActivationThatFailedStagesNothing() {
        serve(base)
        val repo = repository()
        repo.update()
        val (other, otherFile) = otherPlaylist()
        otherFile.delete()
        assertTrue(runBlocking { repo.activate(other, stageCache = true) } is RefreshOutcome.Failed)
        assertEquals("p1", repo.playlistId)
        // Nothing was staged, and committing (or not) leaves the saved list as it was.
        runBlocking { repo.settleStagedCache(commit = true) }
        val disk = PlaylistCache(context).load()!!
        assertEquals("p1", disk.playlistId)
        assertEquals(5, disk.channels.size)
    }

    // ---- what Diagnostics is told ----

    @Test
    fun eachRefreshLeavesALineSayingWhatItChanged() {
        serve(base)
        val repo = repository()
        repo.update()
        repo.update()
        serve(base.drop(1) + E("Docs", "http://p.example/live/u/p/9.ts"))
        repo.update()
        source.delete()
        repo.update()
        assertEquals(4, log.size)
        assertEquals("Playlist “Home” updated: 5 channels", log[0])
        assertEquals("Playlist “Home” updated: 5 channels, none new or gone", log[1])
        assertEquals("Playlist “Home” updated: 5 channels (1 new, 1 gone)", log[2])
        assertTrue(log[3], log[3].startsWith("Playlist “Home” could not be updated: "))
        assertTrue(log[3], log[3].endsWith(". Keeping its 5 channels"))
        assertTrue("never the link", log.none { source.absolutePath in it })
        assertEquals(RefreshProblem(now, "p1", heldBack = false), repo.lastProblem.value)
    }

    @Test
    fun aHeldBackListIsSaidAsSuch() {
        serve(many(30))
        val repo = repository()
        repo.update()
        serve(many(10))
        repo.update()
        assertEquals(
            "Playlist “Home” not updated: the new list has only 10 of the 30 channels there are. They stay " +
                "until an update an hour or more later finds the same list, or until Refresh now in Settings",
            log.last()
        )
    }
}
