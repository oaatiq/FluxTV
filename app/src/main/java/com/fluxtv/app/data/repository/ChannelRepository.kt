package com.fluxtv.app.data.repository

import com.fluxtv.app.data.cache.CachedPlaylist
import com.fluxtv.app.data.cache.HeldBackList
import com.fluxtv.app.data.cache.PlaylistCache
import com.fluxtv.app.data.m3u.M3uEntry
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import com.fluxtv.app.data.remote.FetchResult
import com.fluxtv.app.data.remote.LoadProgress
import com.fluxtv.app.data.remote.LoadStep
import com.fluxtv.app.data.remote.PlaylistFetcher
import com.fluxtv.app.data.settings.AccountNote
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.XtreamAccount
import com.fluxtv.app.util.atBackgroundPriority
import com.fluxtv.app.util.sha1Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

sealed class RefreshOutcome {
    /**
     * [account]: for an account with a provider, how the provider described it, when it did.
     * [added]: channels the list did not have before; [removed]: channels it no longer has. A first
     * load, with no channels before, has them all added.
     */
    data class Success(
        val count: Int,
        val account: XtreamAccount? = null,
        val added: Int = 0,
        val removed: Int = 0
    ) : RefreshOutcome()

    /**
     * [tooLarge]: the playlist did not fit in the memory this TV gives FluxTV. [httpCode]: the
     * provider's server answered with this error. [noChannels]: it opened, but held no channels.
     * [account]: the playlist is an account with a provider, and this is what is wrong with it.
     * [heldBack]: it loaded, but lacks most of the channels there are, and was not put in use (see
     * [ChannelRepository.refresh]).
     */
    data class Failed(
        val reason: String,
        val keptExisting: Boolean,
        val tooLarge: Boolean = false,
        val httpCode: Int? = null,
        val noChannels: Boolean = false,
        val account: AccountProblem? = null,
        val heldBack: HeldBack? = null
    ) : RefreshOutcome()
}

/**
 * A list a refresh did not put in use: of the [before] channels there are, it has only [kept], among
 * the [after] it lists.
 */
data class HeldBack(val before: Int, val after: Int, val kept: Int)

/**
 * The last refresh of the playlist in use, when it put no list in use: when it was ([atMs]), and
 * whether the list was [heldBack] rather than not loaded at all. Gone once a load puts one in use.
 */
data class RefreshProblem(val atMs: Long, val playlistId: String, val heldBack: Boolean)

/**
 * What the provider said about the account a load signed in to, to be kept with its playlist (see
 * [AccountNote]); null when it said nothing new: the playlist is not an account, or the server could
 * not be asked.
 */
fun RefreshOutcome.accountNote(nowMs: Long = System.currentTimeMillis()): AccountNote? = when (this) {
    is RefreshOutcome.Success -> account?.let { AccountNote.of(it, nowMs) }
    is RefreshOutcome.Failed -> account?.let { AccountNote.of(it, nowMs) }
}

/**
 * The line Diagnostics' history keeps for a refresh of the playlist named [name], which had [before]
 * channels: what it changed, or why it changed nothing. Names only, never a link.
 */
internal fun refreshLogLine(name: String, outcome: RefreshOutcome, before: Int): String {
    fun channels(n: Int) = if (n == 1) "1 channel" else "$n channels"
    return when (outcome) {
        is RefreshOutcome.Success -> "Playlist “$name” updated: ${channels(outcome.count)}" + when {
            before == 0 -> ""
            outcome.added == 0 && outcome.removed == 0 -> ", none new or gone"
            else -> " (${outcome.added} new, ${outcome.removed} gone)"
        }
        is RefreshOutcome.Failed -> outcome.heldBack?.let { held ->
            "Playlist “$name” not updated: the new list has only ${held.kept} of the ${channels(held.before)} " +
                "there are. They stay until an update an hour or more later finds the same list, or until " +
                "Refresh now in Settings"
        } ?: ("Playlist “$name” could not be updated: ${outcome.reason}" +
            if (outcome.keptExisting && before > 0) ". Keeping its ${channels(before)}" else "")
    }
}

/**
 * A fetched playlist: its channels and the programme guides it names, or why there are none.
 * [kept]: how many of the channels loaded before it still has; [keptHash]: which (see [Merged]).
 * [incomingHash]: a hash of the list itself, in any order, of an identity that does not change when
 * the transport parameters at the end of an address are renewed (see [ChannelRepository.merge]).
 */
private class Fetched(
    val channels: List<Channel>?,
    val failure: RefreshOutcome.Failed?,
    val guideUrls: List<String> = emptyList(),
    val account: XtreamAccount? = null,
    val kept: Int = 0,
    val keptHash: Long = 0L,
    val incomingHash: Long = 0L
)

/**
 * [ChannelRepository.merge]'s channels, with how many of the old ones they still have ([kept]) and a
 * hash of which ([keptHash]): the same old channels give the same hash, in any order.
 */
private class Merged(val channels: List<Channel>, val kept: Int, val keptHash: Long, val incomingHash: Long)

/** How many old channels of one name a channel at a new address is compared with, at most. */
private const val MAX_SAME_NAME_LOOKED_AT = 500

/** In ChannelRepository's waiting versions: the version that had the plain tvg-id came back for it. */
private const val CLAIMED = -1

/** In ChannelRepository's addresses: one that more than one channel has. */
private const val SHARED = -2

/** [h] spread over 64 bits, for a sum of hashes that two lists of different channels rarely share. */
private fun spread(h: Int): Long {
    var x = h.toLong() * -7046029254386353131L
    x = x xor (x ushr 29)
    return x * -4658895280553007687L
}

/**
 * A refresh of a list of at least this many channels is held back when it loses more than a third of
 * them (see [ChannelRepository.refresh]). A small list can lose most of its channels in one go.
 */
internal const val SHRINK_GUARD_MIN_CHANNELS = 20

/** How long after it was first seen the same held-back list is taken for what the provider sends. */
internal const val SHRINK_CONFIRM_MS = 60 * 60_000L

/** The most digits a channel number can have (MTV-018): one policy for allocation, entry, picker. */
internal const val MAX_CHANNEL_DIGITS = 6

/** A provider number above this (a mistyped field, a test feed) is no claim on a channel number. */
internal const val MAX_PROVIDER_NUMBER = 999_999

/**
 * Single source of truth for the channel line-up, which is always one saved playlist's: channels of
 * different playlists are never combined.
 *
 * Refreshing never destroys a previously valid playlist on failure (REQ-PL-005) and preserves
 * channel numbering across refreshes by keying on [Channel.stableId] (REQ-PL-008). Another playlist
 * replaces the channels only once it has loaded.
 *
 * [onAccountNote]: what the provider said about the account a saved playlist signs in to, each time
 * one is loaded (a refresh, whoever asks for it, or a switch), for Settings → Playlists to show how
 * its subscription stands.
 *
 * [log]: one line per refresh, whoever asked for it, for Diagnostics' history: what it changed, or
 * why it changed nothing. A refresh nobody waits for (the periodic one, the one after start-up) used
 * to leave no trace, so a playlist that had not been updated for days looked the same as one that had.
 * Never the playlist's link, which can hold the provider's user name and password. [clock]: now.
 */
class ChannelRepository(
    private val cache: PlaylistCache,
    private val fetcher: PlaylistFetcher,
    private val onAccountNote: suspend (playlistId: String, note: AccountNote) -> Unit = { _, _ -> },
    private val log: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val _channels = MutableStateFlow<List<Channel>>(emptyList())
    val channels: StateFlow<List<Channel>> = _channels.asStateFlow()

    private val _lastUpdatedMs = MutableStateFlow(0L)
    val lastUpdatedMs: StateFlow<Long> = _lastUpdatedMs.asStateFlow()

    /** Whether the last refresh of the playlist in use put no list in use, for Settings to say. */
    private val _lastProblem = MutableStateFlow<RefreshProblem?>(null)
    val lastProblem: StateFlow<RefreshProblem?> = _lastProblem.asStateFlow()

    /** The programme guides (XMLTV) the playlist of [channels] names in its first line. */
    private val _guideUrls = MutableStateFlow<List<String>>(emptyList())
    val guideUrls: StateFlow<List<String>> = _guideUrls.asStateFlow()

    /** The saved playlist [channels] are from, which favorites and the last channel are kept for. */
    @Volatile
    var playlistId: String? = null
        private set

    /**
     * One refresh at a time. The start-up refresh, the periodic job (overdue after the TV was off, it
     * can run at boot too) and Settings can otherwise overlap: each holds a whole playlist in memory
     * while it works, and each merges into the list the other one is replacing. Checking a playlist
     * and switching to one hold it too.
     */
    private val refreshLock = Mutex()

    /**
     * Held while channels are put in place, by a load and by [loadFromCache], so that one never
     * replaces newer channels the other has just put there. Only for that moment, unlike
     * [refreshLock]: the saved channels must not wait for a download that can take minutes.
     */
    private val publishLock = Any()

    /**
     * A load of [activate] whose cache write waits for its caller: the playlist has to be kept in the
     * settings first, and one the settings would not take must leave the cache with the playlist the
     * settings still name, so the next start shows one config, old or new, not half of each. Stages
     * are set inside [refreshLock] and settled outside it, hence [stagingLock].
     */
    private val stagingLock = Any()
    private var stagedCache: StagedCache? = null

    /** A staged load's result: the cache to write once it is committed, and whether it retires a held-back record. */
    private class StagedCache(val playlist: CachedPlaylist, val clearsHeldBack: Boolean = true)

    /**
     * Starts from the saved channels if they are [activeId]'s. A switch to another playlist that the
     * power cut short can leave the other one's channels in the cache, and those are not shown.
     *
     * Channels already loaded are newer than the saved ones, or the same: they stay. The start-up
     * and the periodic job, which can start the process, both read the cache, and a refresh of the
     * job's that finished while the start-up was reading the file was replaced with what it had read.
     */
    fun loadFromCache(activeId: String?) {
        if (activeId == null || _channels.value.isNotEmpty()) return
        val cached = cache.load() ?: return
        if (cached.playlistId != null && cached.playlistId != activeId) return
        val channels = try {
            sharingRepeats(cached.channels)
        } catch (_: OutOfMemoryError) {
            // Read, but no room left for the shared copy: started without, like a cache too large to
            // read (see [PlaylistCache.load]). The refresh then numbers the channels in the
            // playlist's order, as on a first load.
            return
        }
        synchronized(publishLock) {
            if (_channels.value.isNotEmpty()) return
            playlistId = activeId
            _channels.value = channels
            _lastUpdatedMs.value = cached.updatedAtMs
            _guideUrls.value = cached.guideUrls
        }
    }

    /**
     * The cache is read back with a copy of every value on every channel, while the parser has
     * channels share one copy of a repeated group title, logo, tvg-id, user agent or referer. Shared
     * here too, the list FluxTV starts from, and keeps until the next refresh, is as small as a
     * refreshed one.
     */
    private fun sharingRepeats(channels: List<Channel>): List<Channel> {
        val seen = HashMap<String, String>()
        fun shared(s: String?): String? = if (s == null) null else seen.getOrPut(s) { s }
        return channels.map {
            it.copy(
                logoUrl = shared(it.logoUrl),
                group = shared(it.group),
                userAgent = shared(it.userAgent),
                referer = shared(it.referer),
                tvgId = shared(it.tvgId),
                tvgName = shared(it.tvgName)
            )
        }
    }

    /**
     * Puts a staged activation's cache away, once its caller knows whether the settings kept the
     * playlist: [commit] writes it for the next start, else it is forgotten and the cache keeps the
     * playlist the settings still name. Nothing staged, nothing happens. Called outside
     * [refreshLock] — the settings save must neither wait for a load nor be waited on by one — and
     * off the caller's thread, as a cache write is.
     */
    suspend fun settleStagedCache(commit: Boolean) = withContext(Dispatchers.IO) {
        synchronized(stagingLock) {
            val staged = stagedCache ?: return@withContext
            stagedCache = null
            if (commit) {
                cache.save(staged.playlist)
                if (staged.clearsHeldBack) cache.saveHeldBack(null)
            }
        }
    }

    /**
     * Fetches [playlist] again and merges it into the channels, keeping their numbers. Only the
     * playlist the channels are from is refreshed (or any, before one is loaded): a refresh asked for
     * before another playlist was put in use must not bring the old one's channels back.
     *
     * [onProgress], here and in [activate] and [check]: where the load is, for a screen that waits on
     * it (see [LoadStep]), called on the thread the load runs on. Nothing is reported while another
     * load still holds the playlist: that one's steps are not this one's.
     *
     * [inBackground]: nobody is waiting for it, and a channel is likely playing (the refresh after
     * start-up, the scheduled one). Reading, numbering and saving a large playlist is a lot of work
     * for a TV box's processor; it then gives way to the picture and to the remote, as the guide's
     * loading does.
     *
     * A list that lacks more than a third of the channels there are (of a list of at least
     * [SHRINK_GUARD_MIN_CHANNELS]) is held back, unless [manual]: a server can send part of its list
     * and end it cleanly (a timeout of its own, a proxy), or another list, and it used to replace the
     * channels at once, which came back on the next refresh with new numbers. It is put in use once
     * another refresh, at least [SHRINK_CONFIRM_MS] after the first that brought it, brings the same
     * (the same old channels in it): then the provider did remove them. [manual]: Refresh now, whose
     * result is on screen, puts it in use at once.
     *
     * [stillCurrent], for callers that read the playlist some time before the refresh can start: it is
     * asked, inside the lock just before fetching, whether that same playlist is still the one saved
     * (same id, link and kind). A long wait for another load covers a change in Settings: an edit to
     * the link would otherwise pass the id check and put the old link's channels back over it.
     */
    suspend fun refresh(
        playlist: SavedPlaylist,
        userAgent: String = DEFAULT_USER_AGENT,
        onProgress: ((LoadStep) -> Unit)? = null,
        inBackground: Boolean = false,
        manual: Boolean = false,
        stillCurrent: (suspend () -> Boolean)? = null
    ): RefreshOutcome =
        refreshLock.withLock {
            val loaded = playlistId
            if (loaded != null && loaded != playlist.id) {
                return@withLock RefreshOutcome.Failed("another playlist is in use", keptExisting = true)
            }
            if (stillCurrent != null && !stillCurrent()) {
                log("Playlist “${playlist.name}” was not refreshed: it was changed meanwhile")
                return@withLock RefreshOutcome.Failed("the playlist was changed meanwhile", keptExisting = true)
            }
            val before = _channels.value.size
            val outcome = load(
                playlist, keepNumbers = true, userAgent, progress = LoadProgress(onProgress),
                inBackground = inBackground, guardShrink = !manual
            )
            if (outcome is RefreshOutcome.Failed) {
                _lastProblem.value = RefreshProblem(clock(), playlist.id, heldBack = outcome.heldBack != null)
            }
            // A reason can quote the source (a file's path, say): never its link, which can hold the
            // provider's user name and password.
            val line = refreshLogLine(playlist.name, outcome, before)
            log(if (playlist.url.isEmpty()) line else line.replace(playlist.url, "its link"))
            outcome
        }

    /**
     * Puts [playlist] in place of the channels there are, once it has loaded: one that cannot be
     * loaded leaves them as they are. Its channels are numbered afresh, not after the last number of
     * another provider's list, unless [keepNumbers]: the same playlist at a new link, whose channels
     * keep their numbers. A new link to a list that is mostly another one is numbered afresh anyway.
     *
     * [stageCache]: the playlist is kept on disk only once the caller has kept it in the settings —
     * see [settleStagedCache]; the channels themselves go on TV as before.
     */
    suspend fun activate(
        playlist: SavedPlaylist,
        keepNumbers: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        onProgress: ((LoadStep) -> Unit)? = null,
        stageCache: Boolean = false
    ): RefreshOutcome = refreshLock.withLock {
        load(playlist, keepNumbers, userAgent, renumberIfMostlyNew = keepNumbers, progress = LoadProgress(onProgress), stageCache = stageCache)
    }

    /** Fetches [source] to see that it loads, and how many channels it holds, without using it. */
    suspend fun check(
        source: String,
        type: String,
        userAgent: String = DEFAULT_USER_AGENT,
        onProgress: ((LoadStep) -> Unit)? = null
    ): RefreshOutcome =
        refreshLock.withLock {
            withContext(Dispatchers.IO) {
                val fetched = fetch(source, type, emptyList(), userAgent, progress = LoadProgress(onProgress))
                fetched.channels?.let { RefreshOutcome.Success(it.size, fetched.account) } ?: fetched.failure!!
            }
        }

    /**
     * [userAgent]: the player name the provider gets (FluxSettings.effectiveUserAgent).
     * [inBackground]: see [refresh]. [guardShrink]: a list that lacks most of the channels there are
     * is held back (see [refresh]). [stageCache]: the cache write waits for [settleStagedCache]
     * instead, for an activation the caller keeps in the settings only after it has loaded.
     */
    private suspend fun load(
        playlist: SavedPlaylist,
        keepNumbers: Boolean,
        userAgent: String,
        renumberIfMostlyNew: Boolean = false,
        progress: LoadProgress = LoadProgress.NONE,
        inBackground: Boolean = false,
        guardShrink: Boolean = false,
        stageCache: Boolean = false
    ): RefreshOutcome =
        withContext(Dispatchers.IO) {
            // Only around what does not suspend ([atBackgroundPriority]): the account's note does.
            fun <T> gently(block: () -> T): T = if (inBackground) atBackgroundPriority(block) else block()
            val old = if (keepNumbers) _channels.value else emptyList()
            val fetched = gently { fetch(playlist.url, playlist.type, old, userAgent, renumberIfMostlyNew, progress) }
            val now = clock()
            val outcome = fetched.failure
                ?: (if (guardShrink) holdBack(playlist.id, old.size, fetched, now) else null)
                ?: RefreshOutcome.Success(
                    fetched.channels!!.size, fetched.account,
                    added = fetched.channels.size - fetched.kept,
                    removed = old.size - fetched.kept
                )
            outcome.accountNote()?.let { note ->
                // A note that cannot be written is only a note: the load goes on.
                try { onAccountNote(playlist.id, note) } catch (_: IOException) { }
            }
            if (outcome !is RefreshOutcome.Success) return@withContext outcome
            val merged = fetched.channels!!
            val saved = CachedPlaylist(merged, now, playlist.name, playlist.id, fetched.guideUrls)
            synchronized(publishLock) {
                playlistId = playlist.id
                _channels.value = merged
                _guideUrls.value = fetched.guideUrls
                _lastUpdatedMs.value = now
                _lastProblem.value = null
            }
            if (stageCache) {
                // The cache waits for [settleStagedCache]: until the settings keep this playlist, they
                // still name the one whose channels the cache must hold for the next start.
                synchronized(stagingLock) { stagedCache = StagedCache(saved) }
            } else {
                // A save of its own supersedes one staged earlier and never settled (its caller died
                // before it could): the stage would only put a stale list back over this one.
                synchronized(stagingLock) { stagedCache = null }
                gently { cache.save(saved) }
                // A list held back before is no longer waited for: this one is in use.
                cache.saveHeldBack(null)
            }
            outcome
        }

    /**
     * The refresh's outcome when [fetched] lacks more than a third of the [before] channels there are
     * and is to wait (see [refresh]); null when it is put in use: it lacks fewer, or the same list was
     * held back at least [SHRINK_CONFIRM_MS] ago. The first time a list is held back is remembered on
     * disk, as the next refresh can come after the TV was off.
     *
     * "The same" is the list itself, not just the old channels it still has: two lists of only
     * channels new to the playlist both keep none of them, and the second would be taken for the
     * first were it not for the signature of its incoming identities ([Fetched.incomingHash]), which
     * does not change when the transport parameters at the end of an address are renewed. A record
     * saved before there was a signature does not confirm anything (see [HeldBackList]).
     */
    private fun holdBack(playlistId: String, before: Int, fetched: Fetched, nowMs: Long): RefreshOutcome.Failed? {
        val after = fetched.channels?.size ?: return null
        if (before < SHRINK_GUARD_MIN_CHANNELS || 3L * fetched.kept >= 2L * before) return null
        val seen = cache.loadHeldBack()
        val same = seen != null && seen.playlistId == playlistId &&
            seen.keptHash == fetched.keptHash && seen.keptCount == fetched.kept &&
            seen.incomingCount > 0 && seen.incomingHash == fetched.incomingHash &&
            seen.incomingCount == fetched.channels.size
        val age = if (same) nowMs - seen!!.firstSeenMs else -1L
        if (age >= SHRINK_CONFIRM_MS) return null
        // First seen now; or again, too soon, which keeps the time it was first seen. A time to come
        // (the TV's clock was wrong when it was seen) starts again from now.
        if (!same || age < 0) cache.saveHeldBack(
            HeldBackList(playlistId, fetched.keptHash, fetched.kept, nowMs, fetched.incomingHash, fetched.channels.size)
        )
        return RefreshOutcome.Failed(
            "the new list has only ${fetched.kept} of the $before channels there are, among $after",
            keptExisting = true,
            heldBack = HeldBack(before, after, fetched.kept)
        )
    }

    /** Fetches and parses [source], numbering its channels after those of [old] that it still has. */
    private fun fetch(
        source: String,
        type: String,
        old: List<Channel>,
        userAgent: String,
        renumberIfMostlyNew: Boolean = false,
        progress: LoadProgress = LoadProgress.NONE
    ): Fetched {
        val keptExisting = _channels.value.isNotEmpty()
        return try {
            when (val result = fetcher.fetch(source, type, userAgent, progress)) {
                is FetchResult.Failure -> Fetched(
                    null,
                    RefreshOutcome.Failed(result.reason, keptExisting, httpCode = result.httpCode, account = result.account)
                )

                is FetchResult.Success ->
                    if (result.entries.isEmpty()) {
                        // Lines, but none of them an address: a web page or a message in its place.
                        val reason = if (result.notAddresses > 0) "not a playlist: no stream addresses in it" else "no channels parsed"
                        Fetched(null, RefreshOutcome.Failed(reason, keptExisting, noChannels = true))
                    } else {
                        progress.step(LoadStep.Saving(result.entries.size))
                        val merged = merge(old, result.entries, renumberIfMostlyNew)
                                        Fetched(merged.channels, null, result.guideUrls, result.account, merged.kept, merged.keptHash, merged.incomingHash)
                    }
            }
        } catch (_: OutOfMemoryError) {
            // A playlist too large for this TV ends the refresh rather than FluxTV: what was read of it
            // is let go, and the channels already loaded stay.
            Fetched(
                null,
                RefreshOutcome.Failed("playlist too large for the memory available", keptExisting, tooLarge = true)
            )
        }
    }

    /**
     * The identity of [e] in this playlist, or null when it repeats an entry already in [taken]
     * (REQ-PL-007).
     *
     * A tvg-id is an EPG key, not a channel key: providers often give the HD, FHD and SD versions of
     * a channel the same one, and keying on it alone dropped every version but the first. One version
     * gets "id:<tvg-id>", so the identities favorites, numbers and the last channel are stored under
     * do not change; the others get that id qualified by a hash of their name and address. The same
     * tvg-id, name and address again is a duplicate.
     *
     * Which version gets the plain id is decided by the list loaded before ([oldIds]), not by where the
     * versions are in this one: the version that had it gets it back ([oldPrimaries]: by tvg-id, the
     * channel that had it), and one that had the qualified id keeps that. It used to go to the first
     * version in the list, so a provider that listed SD before HD, or left HD out for a while, gave
     * HD's favorite and number to SD. A version new to the list (or whose name or address changed)
     * takes a plain id nobody kept: none came before ([oldPrimaries] has none for it), the first of them
     * at once, as always; otherwise only once the list is read, by [waiting], which holds the first such
     * version of each tvg-id, or [CLAIMED] — with [movedVersion] first given back to the version that
     * is the one which had it, moved to another address.
     */
    private fun stableId(
        e: M3uEntry,
        index: Int,
        taken: MutableSet<String>,
        oldIds: Map<String, Channel>,
        oldPrimaries: Map<String, Channel>,
        waiting: MutableMap<String, Int>
    ): String? {
        val nameAndUrl = sha1Hex("${e.idName ?: e.name}|${e.url}")
        val tvgId = e.tvgId
        if (tvgId.isNullOrBlank()) return "u:$nameAndUrl".takeIf { taken.add(it) }
        // Registered for every version, the one with the plain id too, so that an exact repeat of it
        // is recognised.
        val variant = "id:$tvgId|$nameAndUrl"
        if (!taken.add(variant)) return null
        val primary = "id:$tvgId"
        val hadIt = oldPrimaries[tvgId]
        return when {
            hadIt == null -> if (variant !in oldIds && taken.add(primary)) primary else variant
            hadIt.name == e.name && hadIt.url == e.url -> {
                waiting[tvgId] = CLAIMED
                if (taken.add(primary)) primary else variant
            }
            variant in oldIds -> variant
            else -> {
                if (tvgId !in waiting) waiting[tvgId] = index
                variant
            }
        }
    }

    /**
     * The channels of [parsed], numbered against [old], the list loaded before: a channel it still
     * has keeps its identity and number, so its favorite and last-channel mark too, and a new one
     * comes after the last number. With [renumberIfMostlyNew] (a new link), another list is numbered
     * afresh: one with fewer than half of the old channels, and made of fewer than half old ones.
     */
    private fun merge(old: List<Channel>, parsed: List<M3uEntry>, renumberIfMostlyNew: Boolean = false): Merged {
        val oldByStable = old.associateBy { it.stableId }
        // By tvg-id, the old channel that had its plain id (see [stableId]).
        val oldPrimaries = HashMap<String, Channel>()
        for (c in old) {
            val tvgId = c.tvgId
            if (!tvgId.isNullOrBlank() && c.stableId.length == tvgId.length + 3 && c.stableId == "id:$tvgId") oldPrimaries[tvgId] = c
        }
        val taken = HashSet<String>(parsed.size * 2)
        val ids = arrayOfNulls<String>(parsed.size)
        val waiting = HashMap<String, Int>()
        var kept = 0
        for (i in parsed.indices) {
            val id = stableId(parsed[i], i, taken, oldByStable, oldPrimaries, waiting) ?: continue // REQ-PL-007: drop duplicates
            ids[i] = id
            kept++
        }
        var found = 0
        for (id in ids) if (id != null && id in oldByStable) found++
        if (found < old.size && found < kept) recognizeMoved(old, parsed, ids, oldByStable, taken)
        // The plain ids that the version which had them did not come back for. The move matching
        // above has already given the versions it recognised back their identities, the one which
        // had the plain id among them, so that an SD listed before a moved HD cannot take the HD's
        // identity while it is matched. What is left of the versions new to the list: the one that
        // is the version which had the plain id, moved in a way the matching missed, takes it back
        // (movedVersion), and otherwise the first of them does, as before.
        val fresh = HashMap<String, MutableList<Int>>()
        for (j in parsed.indices) {
            val id = ids[j] ?: continue
            if (id in oldByStable) continue
            val tvgId = parsed[j].tvgId ?: continue
            if (id.startsWith("id:$tvgId|")) fresh.getOrPut(tvgId) { ArrayList() }.add(j)
        }
        for ((tvgId, i) in waiting) {
            if (i == CLAIMED) continue
            val primary = "id:$tvgId"
            if (!taken.add(primary)) continue
            val hadIt = oldPrimaries[tvgId] ?: continue
            val versions = fresh[tvgId] ?: continue
            val moved = movedVersion(parsed, versions, hadIt)
            if (moved >= 0) {
                ids[moved] = primary
                continue
            }
            val current = ids[i] ?: continue
            if (current in oldByStable) continue // the move matching found it: it keeps that identity
            ids[i] = primary
        }
        found = 0
        for (id in ids) if (id != null && id in oldByStable) found++
        val renumber = renumberIfMostlyNew && 2 * found < old.size && 2 * found < kept
        var maxNumber = if (renumber) 0 else old.maxOfOrNull { it.number } ?: 0
        // Provider numbers are reserved before any gap is filled (MTV-017), so that an entry whose
        // claim comes later in the list keeps it. The first entry to claim a number has it: two that
        // claim the same one would both get it, and digit tuning would then start the second of
        // them. An absurd number (a test feed, a mistyped field) is no claim at all; the highest
        // number an EPG can name has four digits (9999), and 999999 keeps any real provider list
        // comfortably inside it.
        val reserved = HashSet<Int>()
        val claimed = arrayOfNulls<Int>(parsed.size)
        for (i in parsed.indices) {
            val chno = parsed[i].tvgChno ?: continue
            if (chno > MAX_PROVIDER_NUMBER || !reserved.add(chno)) continue
            claimed[i] = chno
        }
        // Every number the list hands out, claims included, so that a second keeper of one a claim
        // took, or of one the list already has (a list an old version saved with two channels of
        // one number), is numbered afresh and the next refresh finds the numbers unique.
        val seen = HashSet(reserved)
        val result = ArrayList<Channel>(kept)
        var keptHash = 0L
        var incomingHash = 0L
        for (i in parsed.indices) {
            val id = ids[i] ?: continue
            val e = parsed[i]
            val before = oldByStable[id]
            if (before != null) keptHash += spread(id.hashCode())
            // The identity a refresh of the same list gives the entry again, whatever the transport
            // parameters the provider renewed (see [withoutTransport]): an order-independent
            // signature of the list itself, which the shrink safeguard confirms by.
            incomingHash += spread((id + "|" + withoutTransport(e.url)).hashCode())
            val number = claimed[i] ?: (if (renumber) null else before?.number?.takeIf { seen.add(it) }) ?: nextFreeNumber(maxNumber, seen)
            seen.add(number)
            if (number > maxNumber) maxNumber = number
            result.add(
                Channel(
                    stableId = id,
                    number = number,
                    name = e.name,
                    url = e.url,
                    logoUrl = e.logo,
                    group = e.group,
                    userAgent = e.userAgent,
                    referer = e.referer,
                    tvgId = e.tvgId,
                    tvgName = e.tvgName,
                    guideShiftMin = e.guideShiftMin ?: 0
                )
            )
        }
        return Merged(result, found, keptHash, incomingHash)
    }

    /**
     * Gives each entry whose identity [old] does not have the identity of the old channel it is, at a
     * new address or under a new name, and returns how many it gave. A channel without a tvg-id is
     * known by its name and address, so when the provider moves server (a new link, or new addresses
     * in the same one) or renames it, it would lose its number, favorite and last-channel mark. In the
     * playlist's order, an entry takes the first old channel left with the same name and the same
     * address apart from the server; failing that, the same name and group (new account details in
     * the address, say); failing that, the same address under another name (a channel renamed, "Sport"
     * to "Sport HD"), where only one old channel left and one entry have that address. Names come
     * first, so that two channels that swapped addresses each keep their own. [ids] gets the old
     * identities, none of which another entry has: the old channels left are those whose identity is
     * not in [taken], which holds every entry's (and the tvg-id variant of each entry too).
     */
    private fun recognizeMoved(
        old: List<Channel>,
        parsed: List<M3uEntry>,
        ids: Array<String?>,
        oldByStable: Map<String, Channel>,
        taken: MutableSet<String>
    ): Int {
        val left = old.filter { it.stableId !in taken }
        if (left.isEmpty()) return 0
        var unknownCount = 0
        for (id in ids) if (id != null && id !in oldByStable) unknownCount++
        // The old channels left, by name: the first of each name, and from each the next one.
        val firstByName = HashMap<String, Int>(left.size * 2)
        val next = IntArray(left.size)
        for (j in left.indices.reversed()) {
            next[j] = firstByName[left[j].name] ?: -1
            firstByName[left[j].name] = j
        }
        // Those an entry has taken, by name or by address.
        val used = BooleanArray(left.size)
        // Takes the first one of [e]'s name that is [same] out of them. Only so many are looked at, so
        // that a list with thousands of channels of one name ("E01", say) does not take minutes.
        fun take(e: M3uEntry, same: (Channel) -> Boolean): Channel? {
            var before = -1
            var j = firstByName[e.name] ?: return null
            var looked = 0
            while (j >= 0 && looked++ < MAX_SAME_NAME_LOOKED_AT) {
                if (!used[j] && same(left[j])) {
                    when {
                        before >= 0 -> next[before] = next[j]
                        next[j] >= 0 -> firstByName[e.name] = next[j]
                        else -> firstByName.remove(e.name)
                    }
                    used[j] = true
                    return left[j]
                }
                before = j
                j = next[j]
            }
            return null
        }
        val unknown = IntArray(unknownCount)
        var count = 0
        for (i in ids.indices) ids[i]?.let { if (it !in oldByStable) unknown[count++] = i }
        var matched = 0
        for (byAddress in listOf(true, false)) {
            var still = 0
            for (k in 0 until count) {
                val i = unknown[k]
                val e = parsed[i]
                val c = if (byAddress) take(e) { sameApartFromServer(it.url, e.url) } else take(e) { it.group == e.group }
                        if (c == null) unknown[still++] = i else { ids[i] = c.stableId; taken.add(c.stableId); matched++ }
            }
            count = still
        }
        if (count == 0) return matched
        // The same address under another name. An address several old channels left, or several
        // entries, have is a stand-in many channels share (an "offline" clip, say), and matches none.
        val oldAt = HashMap<String, Int>()
        for (j in left.indices) if (!used[j]) oldAt[left[j].url] = if (left[j].url in oldAt) SHARED else j
        val entryAt = HashMap<String, Int>(count * 2)
        for (k in 0 until count) {
            val url = parsed[unknown[k]].url
            entryAt[url] = if (url in entryAt) SHARED else k
        }
        for (k in 0 until count) {
            val i = unknown[k]
            val url = parsed[i].url
            if (entryAt[url] != k) continue
            val j = oldAt[url] ?: continue
            if (j == SHARED) continue
            ids[i] = left[j].stableId
            used[j] = true
            taken.add(left[j].stableId)
            matched++
        }
        return matched
    }

    /**
     * Which of [fresh], the entries of one tvg-id whose identities are new to the list, is the
     * former primary channel [hadIt] moved to an address it does not sit at any more: the one of
     * the same name at an address like its old one apart from the server; failing that, of the
     * same name (renamed "Sport" to "Sport HD" with the move); failing that, at the address
     * [hadIt] moved to, when only one of [fresh] has it. -1 for none of them.
     */
    private fun movedVersion(parsed: List<M3uEntry>, fresh: List<Int>, hadIt: Channel): Int {
        var byName = -1
        var atAddress = -1
        var addressUsed = false
        for (i in fresh) {
            val e = parsed[i]
            if (sameApartFromServer(hadIt.url, e.url)) {
                if (e.name == hadIt.name) return i
                if (!addressUsed) {
                    atAddress = i
                    addressUsed = true
                }
            } else if (byName < 0 && e.name == hadIt.name) {
                byName = i
            }
        }
        return if (byName >= 0) byName else atAddress
    }

    /** Whether [a] and [b] are the same address but for the server ("http://host:port"). */
    private fun sameApartFromServer(a: String, b: String): Boolean {
        val i = afterServer(a)
        val j = afterServer(b)
        return a.length - i == b.length - j && a.regionMatches(i, b, j, a.length - i)
    }

    /** Where [url] goes on after "scheme://server"; 0 for an address without a scheme. */
    private fun afterServer(url: String): Int {
        val scheme = url.indexOf("://")
        if (scheme <= 0) return 0
        for (k in scheme + 3 until url.length) {
            val ch = url[k]
            if (ch == '/' || ch == '?' || ch == '#' || ch == '|') return k
        }
        return url.length
    }

    /**
     * [url] without the transport parameters a provider renews (after "?" or ";"): the stream still
     * sits at the address they leave, so a list with them renewed is the same list again.
     */
    private fun withoutTransport(url: String): String {
        val i = url.indexOfAny(charArrayOf('?', ';'))
        return if (i < 0) url else url.substring(0, i)
    }

    /**
     * The next channel number the list has not taken (MTV-017): one past the highest the list has,
     * or, when that range is claimed (an entry whose chno sits near the top, a legacy list numbered
     * past the cap), the first free one at or under the cap. Should every number be taken — more
     * channels than the cap has room for — the model still needs one: the one past [max].
     */
    private fun nextFreeNumber(max: Int, taken: Set<Int>): Int {
        var n = minOf(max, MAX_PROVIDER_NUMBER)
        while (n < MAX_PROVIDER_NUMBER) {
            n++
            if (n !in taken) return n
        }
        n = 0
        while (n <= MAX_PROVIDER_NUMBER) {
            n++
            if (n !in taken) return n
        }
        return if (max == Int.MAX_VALUE) MAX_PROVIDER_NUMBER else max + 1
    }
}
