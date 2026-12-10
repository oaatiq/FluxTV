package com.fluxtv.app.ui.easymode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.playback.PlaybackStatus
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.isolatedText
import java.util.Locale
import kotlin.math.abs

/**
 * Where the screen of a channel that is not on ([com.fluxtv.app.playback.PlaybackProblem.notOn])
 * offers to go with one key, OK: the same channel in another version ([Kind.OTHER_VERSION], "ARRABIAA
 * HD" for "ARRABIAA FHD"), which a provider often still sends when one version is down, or else the
 * channel watched before ([Kind.BACK]). Neither when it too was found not on a moment ago.
 *
 * Made for a Viewer who should not have to work out what to do: one obvious way out, said in words
 * with the channel's number and name, rather than a list of choices. Nothing changes channel by
 * itself: the Viewer may want to wait for this one, which FluxTV keeps checking.
 */
internal data class NotOnWayOut(val channel: Channel, val kind: Kind) {
    enum class Kind { OTHER_VERSION, BACK }

    /** What OK does, for the key hint: "Watch" or "Back to", before the channel's number and [name]. */
    val verb: String get() = if (kind == Kind.OTHER_VERSION) "Watch" else "Back to"
}

/** The way out of the channel on screen, when the screen says it is not on; null otherwise. */
internal fun UiState.notOnWayOut(): NotOnWayOut? {
    val playback = playback
    if (!playback.showRecoveryPrompt || playback.problem?.notOn != true) return null
    return notOnWayOut(playback.channel ?: currentChannel, channels, previousChannelId, playback)
}

/** [UiState.notOnWayOut], worked out again only when what it depends on changes. */
@Composable
internal fun rememberNotOnWayOut(state: UiState): NotOnWayOut? {
    val playback = state.playback
    val current = playback.channel ?: state.currentChannel
    val shown = playback.showRecoveryPrompt && playback.problem?.notOn == true
    return remember(shown, current, state.channels, state.previousChannelId, playback.notOn) { state.notOnWayOut() }
}

/**
 * On a TV, under a channel that is not on: what OK does, the way out ("OK  Watch 882 · Arrabiaa HD",
 * "OK  Back to 892 · Medi 1 TV"), or with none, try again; and ▲ ▼, as always.
 */
@Composable
internal fun NotOnKeys(wayOut: NotOnWayOut?) {
    Row(horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
        if (wayOut != null) {
            val name = rememberShownName(wayOut.channel.name, wayOut.channel.group)
            KeyHint("OK", "${wayOut.verb} ${wayOut.channel.number} · ${isolatedText(name.text)}")
        } else {
            KeyHint("OK", "Try again")
        }
        KeyHint("▲ ▼", "Change channel")
    }
}

internal fun notOnWayOut(
    current: Channel?,
    channels: List<Channel>,
    previousId: String?,
    playback: PlaybackStatus
): NotOnWayOut? {
    val channel = current ?: return null
    val skip = playback.notOn
    ChannelVersions.otherVersion(channel, channels, skip)?.let { return NotOnWayOut(it, NotOnWayOut.Kind.OTHER_VERSION) }
    val backId = previousId?.takeIf { it != channel.stableId && it !in skip } ?: return null
    return channels.firstOrNull { it.stableId == backId }?.let { NotOnWayOut(it, NotOnWayOut.Kind.BACK) }
}

/**
 * The versions of one channel in a playlist: the same name once the provider's label is told apart
 * ([ProviderTag]) and the words that only say the quality are left out ("FHD", "HD", "SD", "4K",
 * "HEVC", "ᶠᴴᴰ", "(Backup)"…). "beIN SPORTS 1 HD" and "beIN SPORTS 2 HD" stay apart, and so do "FR|
 * TF1" and "BE| TF1", which are not the same channel.
 */
internal object ChannelVersions {

    /** Words that only say a version's quality or that it is a spare, in capitals. */
    private val QUALITY = setOf(
        "FHD", "HD", "SD", "UHD", "QHD", "4K", "8K", "HEVC", "H265", "H264", "X265", "HQ", "LQ", "HDR",
        "1080P", "1080I", "720P", "576P", "576I", "480P", "50FPS", "60FPS", "25FPS", "RAW", "LOW",
        "BACKUP", "BAK", "ALT", "VIP"
    )

    /**
     * The superscript and small capital letters some playlists write the quality in ("TF1 ᶠᴴᴰ"),
     * and the plain capital each stands for.
     */
    private val LOOKALIKES: Map<Char, Char> = buildMap {
        val superscripts = "ᴬᴮᴰᴱᴳᴴᴵᴶᴷᴸᴹᴺᴼᴾᴿᵀᵁⱽᵂᶜᶠˢᵖˣʰᵏ⁰¹²³⁴⁵⁶⁷⁸⁹"
        val superPlain = "ABDEGHIJKLMNOPRTUVWCFSPXHK0123456789"
        superscripts.forEachIndexed { i, c -> put(c, superPlain[i]) }
        val smallCaps = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘʀꜱᴛᴜᴠᴡʏᴢ"
        val capsPlain = "ABCDEFGHIJKLMNOPRSTUVWYZ"
        smallCaps.forEachIndexed { i, c -> put(c, capsPlain[i]) }
    }

    /** What two versions of one channel have in common: their label and the words of their name. */
    data class Key(val label: String?, val words: List<String>)

    /** [name]'s [Key], or null for a name that is nothing but quality words. */
    fun keyOf(name: String): Key? {
        val tagged = ProviderTag.split(name)
        val words = words(tagged.rest).filter { it !in QUALITY }
        if (words.isEmpty()) return null
        return Key(tagged.tag?.let { words(it).joinToString(" ") }, words)
    }

    /**
     * Another version of [channel] among [channels], none of [skip] (stable ids): one in its own
     * category first, then the nearest by number, as versions are usually listed side by side. Not
     * an entry of the same address under another category: that is the same stream.
     */
    fun otherVersion(channel: Channel, channels: List<Channel>, skip: Set<String>): Channel? {
        val key = keyOf(channel.name) ?: return null
        // A cheap look at the name first: only the few names that could match are worked out whole.
        val first = key.words.first()
        return channels.asSequence()
            .filter { it.stableId != channel.stableId && it.url != channel.url && it.stableId !in skip }
            .filter { it.name.contains(first, ignoreCase = true) && keyOf(it.name) == key }
            .minWithOrNull(compareBy<Channel>({ it.group != channel.group }, { abs(it.number - channel.number) }))
    }

    /** The words of [text] in capitals, lookalike letters made plain, signs between them dropped. */
    private fun words(text: String): List<String> {
        val out = ArrayList<String>()
        val word = StringBuilder()
        var lookalikeRun = false
        fun end() {
            if (word.isNotEmpty()) out.add(word.toString().uppercase(Locale.ROOT))
            word.clear()
        }
        for (c in text) {
            val plain = LOOKALIKES[c]
            when {
                plain != null -> {
                    // "TF1ᴴᴰ": the superscript run is a word of its own.
                    if (!lookalikeRun) end()
                    lookalikeRun = true
                    word.append(plain)
                }
                c.isLetterOrDigit() -> {
                    if (lookalikeRun) end()
                    lookalikeRun = false
                    word.append(c)
                }
                else -> {
                    end()
                    lookalikeRun = false
                }
            }
        }
        end()
        return out
    }
}
