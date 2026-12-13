package com.fluxtv.app.ui.easymode

import com.fluxtv.app.AppName
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.guide.NowNext
import com.fluxtv.app.data.guide.Programme

/**
 * Where the programme guide of the playlist in use stands, as Settings tells it (its guide line):
 * what the TV channel list's More says when a channel has no programme to show.
 */
enum class GuideReadiness {
    /** A guide made for this playlist is there, freshly loaded or saved from before. */
    READY,

    /** The playlist names no guide, and none is set in Settings. */
    NONE_SET,

    /** None is there yet: the first one is on its way, or has not been asked for yet. */
    LOADING,

    /** The last try failed, and none was saved from before. */
    FAILED
}

/**
 * [guide]: the guide there is, with the playlist it was made for; [playlistId]: the playlist in use.
 * [hasSource]: the playlist names a guide (an account's is its provider's), or one is set in Settings.
 *
 * A guide saved from before counts as there while a new one is loading or failed to load: its
 * programmes are still shown. Before the first one is asked for (20 s after the first channel
 * plays) it is said to be loading, which it is about to be.
 */
fun guideReadiness(guide: Guide, playlistId: String?, loading: Boolean, problem: String?, hasSource: Boolean): GuideReadiness =
    when {
        guide.updatedAtMs > 0 && guide.playlistId == playlistId -> GuideReadiness.READY
        !hasSource -> GuideReadiness.NONE_SET
        loading -> GuideReadiness.LOADING
        problem != null -> GuideReadiness.FAILED
        else -> GuideReadiness.LOADING
    }

/** Why More has no programme on now for a channel. */
enum class GuideGap { NO_GUIDE_SET, NO_MATCH, COULD_NOT_LOAD, LOADING, NOTHING_NOW }

/** What More shows of a channel's programmes. */
sealed interface MoreGuide {
    /** The programme on now, and the one after it when the guide has it. */
    class Showing(val now: Programme, val next: Programme?) : MoreGuide

    /** No programme on now, and why; [next] only for a gap in a guide that has the channel. */
    class Missing(val gap: GuideGap, val next: Programme?) : MoreGuide
}

/**
 * What More shows for a channel: [found], whether the guide has the channel at all (it may have it
 * and still have nothing now nor next, once its programmes have run out); [nowNext], what it has now
 * and next. Only looked up in the guide there is: nothing is fetched or worked out again for More.
 */
fun moreGuideFor(readiness: GuideReadiness, found: Boolean, nowNext: NowNext?): MoreGuide = when (readiness) {
    GuideReadiness.NONE_SET -> MoreGuide.Missing(GuideGap.NO_GUIDE_SET, null)
    GuideReadiness.LOADING -> MoreGuide.Missing(GuideGap.LOADING, null)
    GuideReadiness.FAILED -> MoreGuide.Missing(GuideGap.COULD_NOT_LOAD, null)
    GuideReadiness.READY -> {
        val now = nowNext?.now
        when {
            now != null -> MoreGuide.Showing(now, nowNext.next)
            !found -> MoreGuide.Missing(GuideGap.NO_MATCH, null)
            else -> MoreGuide.Missing(GuideGap.NOTHING_NOW, nowNext?.next)
        }
    }
}

/** The heading and the line under it for a [GuideGap]: the same heading but while loading. */
class GapMessage(val heading: String, val line: String)

fun gapMessage(gap: GuideGap): GapMessage = when (gap) {
    GuideGap.NO_GUIDE_SET -> GapMessage(UNAVAILABLE, "This playlist has no TV guide.")
    GuideGap.NO_MATCH -> GapMessage(UNAVAILABLE, "No TV guide information is available for this channel.")
    // True: a failed guide is tried again at the hourly look, and as soon as the network is back.
    GuideGap.COULD_NOT_LOAD -> GapMessage(UNAVAILABLE, "The TV guide could not be loaded. $AppName will try again automatically.")
    GuideGap.LOADING -> GapMessage("Loading programme information", "You can watch TV while the guide loads.")
    GuideGap.NOTHING_NOW -> GapMessage(UNAVAILABLE, "No programme information is available for the current time.")
}

private const val UNAVAILABLE = "Programme information unavailable"

private const val MINUTE_MS = 60_000L

/**
 * "15 min left", "1 h 40 min left", "2 h left": what is left of a programme ending at [endMs]. The
 * minute under way counts, so the last one says "1 min left" rather than nothing. Null once it is over.
 */
fun timeLeftText(endMs: Long, nowMs: Long): String? {
    val left = endMs - nowMs
    if (left <= 0) return null
    val minutes = ((left + MINUTE_MS - 1) / MINUTE_MS).toInt()
    if (minutes < 60) return "$minutes min left"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0) "$hours h left" else "$hours h $rest min left"
}

/** How much of [programme] has gone by at [nowMs], from 0 to 1. */
fun programmeProgress(programme: Programme, nowMs: Long): Float {
    val length = (programme.endMs - programme.startMs).coerceAtLeast(1L)
    return ((nowMs - programme.startMs).toFloat() / length).coerceIn(0f, 1f)
}
