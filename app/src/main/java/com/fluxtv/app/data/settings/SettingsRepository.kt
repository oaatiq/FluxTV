package com.fluxtv.app.data.settings

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.data.remote.DEFAULT_USER_AGENT
import com.fluxtv.app.data.remote.headerValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.UUID

/** The name a playlist gets when the administrator gives it none. */
const val DEFAULT_PLAYLIST_NAME = "My Playlist"

/** TV's text sizes, in percent of the normal size: Normal, Large and Extra large. */
const val TEXT_SIZE_NORMAL = 100
const val TEXT_SIZE_LARGE = 125
const val TEXT_SIZE_EXTRA_LARGE = 150
val TEXT_SIZES = listOf(TEXT_SIZE_NORMAL, TEXT_SIZE_LARGE, TEXT_SIZE_EXTRA_LARGE)

/**
 * One playlist the administrator has saved. Its favorites and last channel belong to it, because
 * channel identities only mean something within their own playlist (REQ-PL-008): switching to
 * another playlist and back finds them as they were. [guideUrl]: a programme guide (XMLTV) set in
 * Settings, used instead of the ones the playlist names; blank for those. [account]: for an account
 * with a provider, what the provider last said about its subscription; null until it has been asked,
 * and for any other playlist. [startChannelStableId]: the channel chosen in Preferences → When
 * MotionTV opens, used while [FluxSettings.openOnChosenChannel] says so, and kept when it does not,
 * so that going back to A chosen channel finds it again.
 */
@Serializable
data class SavedPlaylist(
    val id: String,
    val name: String,
    val url: String,
    val type: String = "url",
    val favorites: Set<String> = emptySet(),
    val lastChannelStableId: String? = null,
    val guideUrl: String = "",
    val account: AccountNote? = null,
    val startChannelStableId: String? = null
)

fun newPlaylistId(): String = UUID.randomUUID().toString()

private object Keys {
    /** The saved playlists, as one JSON list. */
    val PLAYLISTS = stringPreferencesKey("playlists")
    /** The id of the one playlist in use. */
    val ACTIVE_PLAYLIST = stringPreferencesKey("active_playlist")
    val FAVORITES_ONLY = booleanPreferencesKey("favorites_only")
    val ADMIN_PIN = stringPreferencesKey("admin_pin")
    val MAX_VIDEO_HEIGHT = intPreferencesKey("max_video_height")
    val REFRESH_HOURS = intPreferencesKey("refresh_hours")
    val FRAME_RATE = booleanPreferencesKey("frame_rate_matching")
    val START_ON_BOOT = booleanPreferencesKey("start_on_boot")
    /** Preferences → When MotionTV opens: on each playlist's chosen channel, rather than the last one. */
    val OPEN_ON_CHOSEN = booleanPreferencesKey("open_on_chosen_channel")
    val USER_AGENT = stringPreferencesKey("user_agent")
    val TEXT_SIZE = intPreferencesKey("text_size_percent")
    val EVEN_VOLUME = booleanPreferencesKey("even_volume")
    val PROGRAMME_IN_LIST = booleanPreferencesKey("programme_in_list")
    val TIDY_NAMES = booleanPreferencesKey("tidy_names")
    val AUTO_UPDATE = booleanPreferencesKey("auto_update")
    val UPDATE_URL = stringPreferencesKey("update_url")
    val PLAY_WITH_SCREEN_OFF = booleanPreferencesKey("play_with_screen_off")
    val VIEWER_SWITCHING = booleanPreferencesKey("viewer_switching")
    val HIDDEN_LANGUAGES = stringSetPreferencesKey("hidden_languages")
    val GRID_ORDER = stringPreferencesKey("library_order")
}

/** Where versions before multiple playlists kept their one playlist; read once by [SinglePlaylistMigration]. */
private object LegacyKeys {
    val PLAYLIST_URL = stringPreferencesKey("playlist_url")
    val PLAYLIST_NAME = stringPreferencesKey("playlist_name")
    val PLAYLIST_TYPE = stringPreferencesKey("playlist_type")
    val LAST_CHANNEL = stringPreferencesKey("last_channel")
    val FAVORITES = stringSetPreferencesKey("favorites")
}

private val json = Json { ignoreUnknownKeys = true }
private val playlistsSerializer = ListSerializer(SavedPlaylist.serializer())

// An unreadable list reads as none, like an unreadable settings file: FluxTV then opens Settings.
private fun Preferences.playlists(): List<SavedPlaylist> {
    val raw = this[Keys.PLAYLISTS] ?: return emptyList()
    return try {
        json.decodeFromString(playlistsSerializer, raw)
    } catch (_: Exception) {
        emptyList()
    }
}

private fun MutablePreferences.setPlaylists(playlists: List<SavedPlaylist>) {
    this[Keys.PLAYLISTS] = json.encodeToString(playlistsSerializer, playlists)
}

/**
 * The one playlist of an earlier version becomes the first saved playlist, in use, with the favorites
 * and last channel it had. It runs before settings are first read after the update, so nothing is
 * set up again and TV starts on the same channel (REQ-UPD-001/002).
 */
private object SinglePlaylistMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        LegacyKeys.PLAYLIST_URL in currentData || LegacyKeys.PLAYLIST_NAME in currentData ||
            LegacyKeys.PLAYLIST_TYPE in currentData || LegacyKeys.LAST_CHANNEL in currentData ||
            LegacyKeys.FAVORITES in currentData

    override suspend fun migrate(currentData: Preferences): Preferences {
        val p = currentData.toMutablePreferences()
        val url = p[LegacyKeys.PLAYLIST_URL]
        if (!url.isNullOrBlank() && Keys.PLAYLISTS !in p) {
            val playlist = SavedPlaylist(
                id = newPlaylistId(),
                name = p[LegacyKeys.PLAYLIST_NAME]?.takeIf { it.isNotBlank() } ?: DEFAULT_PLAYLIST_NAME,
                url = url,
                type = p[LegacyKeys.PLAYLIST_TYPE] ?: "url",
                favorites = p[LegacyKeys.FAVORITES] ?: emptySet(),
                lastChannelStableId = p[LegacyKeys.LAST_CHANNEL]
            )
            p.setPlaylists(listOf(playlist))
            p[Keys.ACTIVE_PLAYLIST] = playlist.id
        }
        p.remove(LegacyKeys.PLAYLIST_URL)
        p.remove(LegacyKeys.PLAYLIST_NAME)
        p.remove(LegacyKeys.PLAYLIST_TYPE)
        p.remove(LegacyKeys.LAST_CHANNEL)
        p.remove(LegacyKeys.FAVORITES)
        return p.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}

/**
 * A settings file that cannot be parsed (failing flash, a power cut at the wrong moment) made every
 * read throw, so FluxTV crashed at every start. It is replaced with empty settings instead: FluxTV
 * then opens Settings to be set up again, which is the most it can do with a file that is gone.
 */
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "flux_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { listOf(SinglePlaylistMigration) }
)

/**
 * All persisted preferences. Stored in DataStore, which survives app restarts and updates
 * (REQ-REL-008, REQ-UPD-001, REQ-UPD-002).
 */
data class FluxSettings(
    val playlists: List<SavedPlaylist> = emptyList(),
    val activePlaylistId: String? = null,
    val favoritesOnly: Boolean = false,
    val adminPin: String = "",
    val maxVideoHeight: Int = 0,
    val refreshIntervalHours: Int = 12,
    /** Off at first in MotionTV, whose zaps a TV going dark to switch modes would slow. */
    val frameRateMatching: Boolean = BuildConfig.FRAME_RATE_MATCHING_DEFAULT,
    val startOnBoot: Boolean = true,
    /**
     * Preferences → When MotionTV opens: on the channel chosen for the playlist in use
     * ([startChannelStableId]) rather than on the last one watched. MotionTV only
     * (BuildConfig.CHOSEN_START_CHANNEL).
     */
    val openOnChosenChannel: Boolean = false,
    /** The player name (User-Agent) sent to the provider; blank for FluxTV's own. */
    val userAgent: String = "",
    /** How large TV's text is, in percent of the normal size: one of [TEXT_SIZES]. */
    val textSizePercent: Int = TEXT_SIZE_NORMAL,
    /** Whether quiet channels are brought up and loud ones down to one volume. */
    val evenVolume: Boolean = true,
    /** Whether the channel list shows what is on now beside each name, when the guide has it. */
    val programmeInList: Boolean = true,
    /**
     * Whether channels' and categories' names written all in capitals ("POP MASRAHIYAT") are shown in
     * ordinary ones ("Pop Masrahiyat"), initials and codes kept ("MBC", "HD", "2M").
     */
    val tidyNames: Boolean = true,
    /** Whether a newer FluxTV is downloaded and installed by itself (Settings → Updates). */
    val autoUpdate: Boolean = true,
    /** Where FluxTV looks for a newer build; blank for the address it was built with. */
    val updateUrl: String = "",
    /**
     * On a phone or tablet: whether the channel's sound plays on when the screen goes off. Never on a
     * TV, whatever this says (a backup restored from a phone could carry it there).
     */
    val playWithScreenOff: Boolean = false,
    /**
     * Whether the Viewer may put another saved playlist on TV from the channel list (Playlists), by
     * the names given in Settings. Off: playlists are chosen in Settings only, as always before.
     */
    val viewerSwitching: Boolean = false,
    /**
     * Movies and Series: the languages whose films, series and categories are left out, by the label
     * providers put before names ("FR" of "|FR| Lupin", see LanguageTags).
     */
    val hiddenLanguages: Set<String> = emptySet(),
    /** Movies and Series: the order of a category's posters (a GridOrder's name); blank for the provider's. */
    val gridOrder: String = ""
) {
    /** The User-Agent for the playlists and for channels whose playlist entry names none. */
    val effectiveUserAgent: String get() = headerValue(userAgent).ifBlank { DEFAULT_USER_AGENT }

    /** The one playlist Easy Mode shows. Channels of different playlists are never combined. */
    val activePlaylist: SavedPlaylist? = playlists.firstOrNull { it.id == activePlaylistId }

    /** The active playlist's own favorites, last channel, and channel chosen to open on. */
    val favorites: Set<String> = activePlaylist?.favorites.orEmpty()
    val lastChannelStableId: String? = activePlaylist?.lastChannelStableId
    val startChannelStableId: String? = activePlaylist?.startChannelStableId

    val isConfigured: Boolean get() = !activePlaylist?.url.isNullOrBlank()
}

class SettingsRepository(private val context: Context) {

    /**
     * A file that cannot be read is read again, a few times quickly, before anything is said: it used
     * to read as the defaults at once, so that a read that failed for a moment showed a TV that has
     * a playlist as one to set up from the start, and ended the flow, so that nothing changed in
     * Settings reached the screen again. Still unreadable, it reads as the defaults rather than have
     * every caller wait or throw, and goes on being tried: the real settings take over once it reads.
     */
    val settings: Flow<FluxSettings> = context.dataStore.data.retryWhen { e, attempt ->
        if (e !is IOException) return@retryWhen false
        if (attempt < QUICK_READ_RETRIES) {
            delay(QUICK_READ_RETRY_MS shl attempt.toInt())
        } else {
            if (attempt == QUICK_READ_RETRIES) emit(emptyPreferences())
            delay(SLOW_READ_RETRY_MS)
        }
        true
    }.map { p ->
        FluxSettings(
            playlists = p.playlists(),
            activePlaylistId = p[Keys.ACTIVE_PLAYLIST],
            favoritesOnly = p[Keys.FAVORITES_ONLY] ?: false,
            adminPin = p[Keys.ADMIN_PIN] ?: "",
            maxVideoHeight = p[Keys.MAX_VIDEO_HEIGHT] ?: 0,
            refreshIntervalHours = p[Keys.REFRESH_HOURS] ?: 12,
            frameRateMatching = p[Keys.FRAME_RATE] ?: BuildConfig.FRAME_RATE_MATCHING_DEFAULT,
            startOnBoot = p[Keys.START_ON_BOOT] ?: true,
            openOnChosenChannel = p[Keys.OPEN_ON_CHOSEN] ?: false,
            userAgent = p[Keys.USER_AGENT] ?: "",
            textSizePercent = p[Keys.TEXT_SIZE]?.takeIf { it in TEXT_SIZES } ?: TEXT_SIZE_NORMAL,
            evenVolume = p[Keys.EVEN_VOLUME] ?: true,
            programmeInList = p[Keys.PROGRAMME_IN_LIST] ?: true,
            tidyNames = p[Keys.TIDY_NAMES] ?: true,
            autoUpdate = p[Keys.AUTO_UPDATE] ?: true,
            updateUrl = p[Keys.UPDATE_URL] ?: "",
            playWithScreenOff = p[Keys.PLAY_WITH_SCREEN_OFF] ?: false,
            viewerSwitching = p[Keys.VIEWER_SWITCHING] ?: false,
            hiddenLanguages = p[Keys.HIDDEN_LANGUAGES] ?: emptySet(),
            gridOrder = p[Keys.GRID_ORDER] ?: ""
        )
    }

    /** Saves [playlist] as a new one. Only with [activate] does it become the playlist in use. */
    suspend fun addPlaylist(playlist: SavedPlaylist, activate: Boolean) {
        context.dataStore.edit {
            it.setPlaylists(it.playlists() + playlist)
            if (activate) it[Keys.ACTIVE_PLAYLIST] = playlist.id
        }
    }

    suspend fun setActivePlaylist(id: String) {
        context.dataStore.edit { if (it.playlists().any { p -> p.id == id }) it[Keys.ACTIVE_PLAYLIST] = id }
    }

    suspend fun renamePlaylist(id: String, name: String) = editPlaylist(id) { it.copy(name = name) }

    /**
     * A new address for the same provider's playlist keeps its favorites and last channel. What the
     * provider said about the old sign-in goes: [account] is what it said about the new one, if anything.
     */
    suspend fun setPlaylistLink(id: String, url: String, type: String, account: AccountNote? = null) =
        editPlaylist(id) { it.copy(url = url, type = type, account = account) }

    /** What the provider has just said about the account of playlist [id] (see [AccountNote]). */
    suspend fun noteAccount(id: String, note: AccountNote) = editPlaylist(id) { it.copy(account = note) }

    /** Blank goes back to the programme guides the playlist names. */
    suspend fun setGuideUrl(id: String, url: String) = editPlaylist(id) { it.copy(guideUrl = url.trim()) }

    /** Deletes a saved playlist, never the one in use: false if [id] is in use (or already gone). */
    suspend fun deletePlaylist(id: String): Boolean {
        var deleted = false
        context.dataStore.edit {
            if (it[Keys.ACTIVE_PLAYLIST] == id) return@edit
            val all = it.playlists()
            val rest = all.filterNot { p -> p.id == id }
            if (rest.size != all.size) {
                it.setPlaylists(rest)
                deleted = true
            }
        }
        return deleted
    }

    suspend fun setLastChannel(playlistId: String, stableId: String) =
        editPlaylist(playlistId) { it.copy(lastChannelStableId = stableId) }

    suspend fun toggleFavorite(playlistId: String, stableId: String) = editPlaylist(playlistId) {
        it.copy(favorites = if (stableId in it.favorites) it.favorites - stableId else it.favorites + stableId)
    }

    private suspend fun editPlaylist(id: String, change: (SavedPlaylist) -> SavedPlaylist) {
        context.dataStore.edit {
            val all = it.playlists()
            if (all.none { p -> p.id == id }) return@edit
            it.setPlaylists(all.map { p -> if (p.id == id) change(p) else p })
        }
    }

    suspend fun setFavoritesOnly(value: Boolean) {
        context.dataStore.edit { it[Keys.FAVORITES_ONLY] = value }
    }

    suspend fun setAdminPin(pin: String) {
        context.dataStore.edit { it[Keys.ADMIN_PIN] = pin }
    }

    suspend fun setMaxVideoHeight(height: Int) {
        context.dataStore.edit { it[Keys.MAX_VIDEO_HEIGHT] = height }
    }

    suspend fun setRefreshHours(hours: Int) {
        context.dataStore.edit { it[Keys.REFRESH_HOURS] = hours }
    }

    suspend fun setFrameRateMatching(value: Boolean) {
        context.dataStore.edit { it[Keys.FRAME_RATE] = value }
    }

    suspend fun setStartOnBoot(value: Boolean) {
        context.dataStore.edit { it[Keys.START_ON_BOOT] = value }
    }

    /** When MotionTV opens: on the playlist's chosen channel ([value]), or on the last one watched. */
    suspend fun setOpenOnChosenChannel(value: Boolean) {
        context.dataStore.edit { it[Keys.OPEN_ON_CHOSEN] = value }
    }

    /**
     * [stableId] becomes the channel [playlistId] opens on, and A chosen channel what When MotionTV
     * opens says, both in one write.
     */
    suspend fun chooseStartChannel(playlistId: String, stableId: String) {
        context.dataStore.edit {
            val all = it.playlists()
            if (all.none { p -> p.id == playlistId }) return@edit
            it.setPlaylists(all.map { p -> if (p.id == playlistId) p.copy(startChannelStableId = stableId) else p })
            it[Keys.OPEN_ON_CHOSEN] = true
        }
    }

    suspend fun setUserAgent(value: String) {
        context.dataStore.edit { it[Keys.USER_AGENT] = value.trim() }
    }

    suspend fun setTextSize(percent: Int) {
        if (percent in TEXT_SIZES) context.dataStore.edit { it[Keys.TEXT_SIZE] = percent }
    }

    suspend fun setEvenVolume(value: Boolean) {
        context.dataStore.edit { it[Keys.EVEN_VOLUME] = value }
    }

    suspend fun setProgrammeInList(value: Boolean) {
        context.dataStore.edit { it[Keys.PROGRAMME_IN_LIST] = value }
    }

    suspend fun setTidyNames(value: Boolean) {
        context.dataStore.edit { it[Keys.TIDY_NAMES] = value }
    }

    suspend fun setViewerSwitching(value: Boolean) {
        context.dataStore.edit { it[Keys.VIEWER_SWITCHING] = value }
    }

    suspend fun setHiddenLanguages(languages: Set<String>) {
        context.dataStore.edit { it[Keys.HIDDEN_LANGUAGES] = languages }
    }

    suspend fun setGridOrder(order: String) {
        context.dataStore.edit { it[Keys.GRID_ORDER] = order }
    }

    suspend fun setAutoUpdate(value: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_UPDATE] = value }
    }

    suspend fun setPlayWithScreenOff(value: Boolean) {
        context.dataStore.edit { it[Keys.PLAY_WITH_SCREEN_OFF] = value }
    }

    /** Blank goes back to the address FluxTV was built with. */
    suspend fun setUpdateUrl(value: String) {
        context.dataStore.edit { it[Keys.UPDATE_URL] = value.trim() }
    }

    private companion object {
        /** Quick reads again after a failed one, 0.2 s apart and doubling: 3 s in all. */
        const val QUICK_READ_RETRIES = 4L
        const val QUICK_READ_RETRY_MS = 200L

        /** How often a file still unreadable after those is tried again. */
        const val SLOW_READ_RETRY_MS = 30_000L
    }
}
