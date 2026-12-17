package com.fluxtv.app.ui.admin

import com.fluxtv.app.data.repository.RefreshProblem
import com.fluxtv.app.data.settings.AccountNote
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.xtream.FoundSignIn
import com.fluxtv.app.ui.isAccountLink
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/** What a saved playlist is, which its icon and the line under its name say. */
internal enum class PlaylistKind { LOGIN, LINK, FILE }

internal fun playlistKind(playlist: SavedPlaylist): PlaylistKind = when {
    playlist.type == "file" -> PlaylistKind.FILE
    isAccountLink(playlist.url, playlist.type) -> PlaylistKind.LOGIN
    else -> PlaylistKind.LINK
}

/**
 * The line under a saved playlist's name: what it is, in the words providers use ("Xtream login", "M3U
 * link"), and for the one in use, how many channels it has ([channels]: null for any other, whose
 * channels are not loaded).
 */
internal fun kindText(kind: PlaylistKind, channels: Int?): String {
    val what = when (kind) {
        PlaylistKind.LOGIN -> "Xtream login"
        PlaylistKind.LINK -> "M3U link"
        PlaylistKind.FILE -> "File on this device"
    }
    return if (channels != null && channels > 0) "$what · ${if (channels == 1) "1 channel" else "$channels channels"}" else what
}

/** How an account's subscription stands, in a few words. [warning]: something needs doing about it. */
internal data class AccountLine(val text: String, val warning: Boolean)

/** An ending subscription is a warning from this many days before, time enough to renew it. */
internal const val SUBSCRIPTION_SOON_DAYS = 7

/**
 * The line under a saved account in Settings → Playlists, from what its provider last said ([note]):
 * "Active until 12 Mar 2027", or a warning when it ends within [SUBSCRIPTION_SOON_DAYS] days ("Ends in
 * 5 days"), has ended, or the provider refuses it. [date] writes a date; "today" is where [zone] is.
 */
internal fun accountLine(
    note: AccountNote,
    nowMs: Long,
    zone: TimeZone = TimeZone.getDefault(),
    date: (Long) -> String = ::mediumDate
): AccountLine {
    val ends = note.endsAtMs
    return when (note.problem) {
        AccountNote.WRONG_LOGIN -> AccountLine("Sign-in not accepted", warning = true)
        AccountNote.STOPPED -> AccountLine("Stopped by the provider", warning = true)
        AccountNote.ENDED -> AccountLine(if (ends != null) "Ended on ${date(ends)}" else "Subscription ended", warning = true)
        else -> when {
            ends == null -> AccountLine("Active, no end date", warning = false)
            // It has ended since the provider last said it was active.
            ends <= nowMs && note.checkedAtMs < ends -> AccountLine("Ended on ${date(ends)}", warning = true)
            // The provider still let it in after its date: it says so, whatever the date says.
            ends <= nowMs -> AccountLine("Active", warning = false)
            else -> when (val days = daysBetween(nowMs, ends, zone)) {
                0L -> AccountLine("Ends today", warning = true)
                1L -> AccountLine("Ends tomorrow", warning = true)
                in 2L..SUBSCRIPTION_SOON_DAYS.toLong() -> AccountLine("Ends in $days days", warning = true)
                else -> AccountLine("Active until ${date(ends)}", warning = false)
            }
        }
    }
}

/**
 * When the playlist in use was last loaded, for the line under it: "Updated today 04:38", "Updated
 * yesterday 22:10", "Updated 12 Mar 2027, 04:38". [time] and [date] write a time and a date.
 */
internal fun updatedText(
    updatedMs: Long,
    nowMs: Long,
    zone: TimeZone = TimeZone.getDefault(),
    time: (Long) -> String = ::shortTime,
    date: (Long) -> String = ::mediumDate
): String = "Updated " + whenText(updatedMs, nowMs, zone, time, date)

/**
 * [updatedText] for the playlist in use, followed, when its last refresh since put no list in use
 * ([problem], for this playlist), by when that was: "Updated today 04:38 · last update failed today
 * 09:12", or "… · last update held back …" for a list lacking most of the channels. A refresh nobody
 * waited for used to fail without a word, and "Updated" alone could not tell an hour-old list that
 * is current from one the provider's server has been refusing to send since.
 */
internal fun updatedText(
    updatedMs: Long,
    nowMs: Long,
    problem: RefreshProblem?,
    zone: TimeZone = TimeZone.getDefault(),
    time: (Long) -> String = ::shortTime,
    date: (Long) -> String = ::mediumDate
): String {
    val updated = updatedText(updatedMs, nowMs, zone, time, date)
    if (problem == null) return updated
    val what = if (problem.heldBack) "last update held back" else "last update failed"
    return "$updated · $what ${whenText(problem.atMs, nowMs, zone, time, date)}"
}

/**
 * A moment as a person says it, for Settings: "today 04:38", "yesterday 22:10", "12 Mar 2027, 04:38",
 * rather than "03-12 04:38:12". Only Diagnostics' history keeps the seconds, being a log.
 */
internal fun whenText(
    ms: Long,
    nowMs: Long,
    zone: TimeZone = TimeZone.getDefault(),
    time: (Long) -> String = ::shortTime,
    date: (Long) -> String = ::mediumDate
): String = when (daysBetween(ms, nowMs, zone)) {
    0L -> "today ${time(ms)}"
    1L -> "yesterday ${time(ms)}"
    // Older, or ahead of the clock (a TV's clock can be wrong until it has synced): the date says it.
    else -> "${date(ms)}, ${time(ms)}"
}

/** Calendar days from [fromMs] to [toMs] where [zone] is: 0 on the same day, 1 on the next. */
internal fun daysBetween(fromMs: Long, toMs: Long, zone: TimeZone): Long {
    fun day(ms: Long): Long = Math.floorDiv(ms + zone.getOffset(ms), DAY_MS)
    return day(toMs) - day(fromMs)
}

/**
 * What pasting a provider's message filled in, for the line above the fields: all three, or which
 * were found and which are left to type ([FoundSignIn.said], which the phone page says too).
 */
internal fun foundText(found: FoundSignIn): String = found.said

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** "12 Mar 2027", in the device's language and way of writing dates. */
private fun mediumDate(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))

/** "04:38" or "4:38 AM", as the device's language writes a time. */
private fun shortTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))
