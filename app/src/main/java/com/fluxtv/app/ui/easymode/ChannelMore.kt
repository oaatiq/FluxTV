package com.fluxtv.app.ui.easymode

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.guide.Programme
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.ui.components.InTextDirection
import com.fluxtv.app.ui.components.NetworkImage
import com.fluxtv.app.ui.components.TagBadge
import com.fluxtv.app.ui.components.isolatedText
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import java.util.Date

/**
 * More, beside the TV channel list's channels once ▶ is pressed on one: the channel in focus
 * ([channel], not the one playing), what is on it now (its times, a bar for how much has gone, the
 * time left) and what comes next. It only describes: it takes no focus, and nothing in it changes what
 * plays. ▲ ▼ in the list bring the next channel's here; OK there still watches the one in focus.
 *
 * Everything comes from the guide there is ([guide], with [readiness] saying where it stands): a look
 * up per channel, nothing fetched, parsed or kept apart for More. A guide that arrives, or a minute
 * that passes, redraws it where it stands.
 *
 * [playlistId]: the playlist the channel in focus is from (the lineup on TV). While the guide there is
 * was made for another playlist — during a switch, before the new one's arrives — nothing is read from
 * it, and [readiness] says where More stands instead.
 *
 * Without a programme on now, one card for all five reasons ([GuideGap]): its sign, one heading and
 * one line on why. Every part has a place of its own size, so going from channel to channel, or the
 * guide coming in, changes the words and moves nothing; OK ▶ Watch is at the foot, there for every
 * channel. Only the middle gives way when the largest text leaves it too little room.
 */
@Composable
internal fun ChannelMorePanel(
    channel: Channel,
    guide: Guide,
    playlistId: String?,
    readiness: GuideReadiness,
    modifier: Modifier = Modifier
) {
    val now = rememberMinuteClock()
    val more = remember(guide, readiness, channel, now) {
        // The guide must be this channel's playlist's own ([playlistId], the lineup on TV): More is
        // fed the guide there is, which during a switch can still be another playlist's.
        val current = guide.playlistId != null && guide.playlistId == playlistId
        val nowNext = if (readiness == GuideReadiness.READY && current) guide.nowAndNext(channel, now) else null
        val found = current && readiness == GuideReadiness.READY && (nowNext != null || guide.programmesFor(channel) != null)
        moreGuideFor(readiness, found, nowNext)
    }
    val name = rememberShownName(channel.name, channel.group)
    Column(modifier.fillMaxHeight()) {
        // Number, logo and name in a row, in the channel banner's order: the number on a line of its
        // own above the name left the programme's titles less room, and a gap under a short name.
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                channel.number.toString(),
                maxLines = 1,
                softWrap = false,
                style = TextStyle(color = FluxAccent, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.width(12.dp))
            val logoUrl = channel.logoUrl
            if (!logoUrl.isNullOrBlank()) {
                NetworkImage(model = logoUrl, modifier = Modifier.size(64.dp))
                Spacer(Modifier.width(12.dp))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (name.badge != null) {
                    TagBadge(name.badge, fontSize = 16.sp)
                    Spacer(Modifier.width(10.dp))
                }
                InTextDirection(name.text, Modifier.weight(1f, fill = false)) {
                    // Two lines' place, a name of one in the middle of it, beside the logo.
                    Box(Modifier.height(lines(2, 35.sp)), contentAlignment = Alignment.CenterStart) {
                        BasicText(
                            name.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            // Lines a little taller than the letters: two lines of 28 sp did not fit
                            // in 2 × 32 sp, and a long name was cut after the first.
                            style = TextStyle(color = FluxOnSurface, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 35.sp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            when (more) {
                is MoreGuide.Showing -> NowAndNext(more.now, more.next, now)
                is MoreGuide.Missing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    GapCard(more.gap, more.next)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        WatchKey()
    }
}

/** The text's height for [count] lines of [lineHeight]: a place that stays as it is whatever is in it. */
@Composable
private fun lines(count: Int, lineHeight: TextUnit): Dp = with(LocalDensity.current) { lineHeight.toDp() } * count

@Composable
private fun NowAndNext(now: Programme, next: Programme?, nowMs: Long) {
    val timeFormat = rememberTimeFormat()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(LiveRed))
            Spacer(Modifier.width(8.dp))
            BasicText("Now", style = TextStyle(color = FluxAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.height(4.dp))
        // Three lines: what the channel row has no room for is what More is for.
        BasicText(
            isolatedText(now.title),
            modifier = Modifier.height(lines(3, 31.sp)),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 31.sp)
        )
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(FluxSurfaceVariant)) {
            Box(Modifier.fillMaxWidth(programmeProgress(now, nowMs)).fillMaxHeight().background(FluxAccent))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(timeFormat.format(Date(now.startMs)), style = TextStyle(color = FluxMuted, fontSize = 18.sp))
            Spacer(Modifier.weight(1f))
            BasicText(timeLeftText(now.endMs, nowMs).orEmpty(), style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.weight(1f))
            BasicText(timeFormat.format(Date(now.endMs)), style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
        Spacer(Modifier.height(10.dp))
        NextLine(next)
    }
}

/**
 * "Next  10:30 PM  Late news", the title on up to two lines beside the label and the time; its place,
 * two lines, kept empty when the guide has nothing after.
 */
@Composable
private fun NextLine(next: Programme?) {
    val timeFormat = rememberTimeFormat()
    Row(Modifier.fillMaxWidth().height(lines(2, NextLineHeight)), verticalAlignment = Alignment.Top) {
        if (next != null) {
            val style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, lineHeight = NextLineHeight)
            BasicText("Next", maxLines = 1, softWrap = false, style = style.copy(color = FluxMuted, fontWeight = FontWeight.Bold))
            Spacer(Modifier.width(10.dp))
            BasicText(timeFormat.format(Date(next.startMs)), maxLines = 1, softWrap = false, style = style.copy(fontWeight = FontWeight.Bold))
            Spacer(Modifier.width(10.dp))
            BasicText(
                isolatedText(next.title),
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = style
            )
        }
    }
}

private val NextLineHeight = 23.sp

/** No programme on now: the reason's sign, the heading, the line on why, and Next if any. */
@Composable
private fun GapCard(gap: GuideGap, next: Programme?) {
    val message = gapMessage(gap)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(unbounded = true)
            .clip(RoundedCornerShape(14.dp))
            .background(FluxSurface)
            .padding(16.dp)
    ) {
        GapSign(gap, Modifier.size(40.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                message.heading,
                modifier = Modifier.height(lines(2, 26.sp)),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxOnSurface, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                message.line,
                modifier = Modifier.height(lines(3, 23.sp)),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = FluxMuted, fontSize = 18.sp, lineHeight = 23.sp)
            )
            Spacer(Modifier.height(4.dp))
            NextLine(next)
        }
    }
}

/** OK ▶ Watch, the remote's key drawn: at the foot of More, the same place for every channel. */
@Composable
private fun WatchKey() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(FluxSurfaceVariant)
                .border(3.dp, FluxAccent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            BasicText("OK", maxLines = 1, softWrap = false, style = TextStyle(color = FluxOnSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(12.dp))
        BasicText("\u25B6\uFE0E", style = TextStyle(color = FluxAccent, fontSize = 22.sp))
        Spacer(Modifier.width(8.dp))
        BasicText("Watch", style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold))
    }
}

/**
 * The reason's sign, so it can be told without reading: a guide crossed out (none set, or none for
 * this channel), going round again (could not load), an hourglass (loading), a clock (nothing now).
 */
@Composable
private fun GapSign(gap: GuideGap, modifier: Modifier) {
    if (gap == GuideGap.COULD_NOT_LOAD) {
        Image(Icons.Filled.Refresh, contentDescription = null, modifier = modifier, colorFilter = ColorFilter.tint(FluxWarning))
        return
    }
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (gap) {
            GuideGap.NO_GUIDE_SET, GuideGap.NO_MATCH -> {
                drawRoundRect(FluxMuted, Offset(3 * u, 4 * u), Size(18 * u, 16 * u), CornerRadius(2 * u), style = stroke)
                drawLine(FluxMuted, Offset(7 * u, 8.5f * u), Offset(17 * u, 8.5f * u), 1.8f * u, StrokeCap.Round)
                drawLine(FluxMuted, Offset(7 * u, 12 * u), Offset(17 * u, 12 * u), 1.8f * u, StrokeCap.Round)
                drawLine(FluxMuted, Offset(7 * u, 15.5f * u), Offset(13 * u, 15.5f * u), 1.8f * u, StrokeCap.Round)
                drawLine(CrossRed, Offset(3 * u, 3 * u), Offset(21 * u, 21 * u), 2.2f * u, StrokeCap.Round)
            }
            GuideGap.LOADING -> {
                // An hourglass: a bar at the top and the bottom, its sides narrowing to the waist.
                val glass = Path().apply {
                    moveTo(6 * u, 3 * u); lineTo(18 * u, 3 * u)
                    moveTo(6 * u, 21 * u); lineTo(18 * u, 21 * u)
                    moveTo(7 * u, 3 * u)
                    cubicTo(7 * u, 8 * u, 12 * u, 9.5f * u, 12 * u, 12 * u)
                    cubicTo(12 * u, 14.5f * u, 7 * u, 16 * u, 7 * u, 21 * u)
                    moveTo(17 * u, 3 * u)
                    cubicTo(17 * u, 8 * u, 12 * u, 9.5f * u, 12 * u, 12 * u)
                    cubicTo(12 * u, 14.5f * u, 17 * u, 16 * u, 17 * u, 21 * u)
                }
                drawPath(glass, FluxAccent, style = stroke)
                // The sand: what is left at the top, what has run through at the bottom.
                val sand = Path().apply {
                    moveTo(9 * u, 7 * u); lineTo(15 * u, 7 * u); lineTo(12 * u, 10.5f * u); close()
                    moveTo(12 * u, 16 * u); lineTo(15.5f * u, 19.5f * u); lineTo(8.5f * u, 19.5f * u); close()
                }
                drawPath(sand, FluxAccent)
            }
            GuideGap.NOTHING_NOW -> {
                drawCircle(FluxMuted, radius = 9 * u, center = Offset(12 * u, 12 * u), style = stroke)
                drawLine(FluxMuted, Offset(12 * u, 7 * u), Offset(12 * u, 12 * u), 1.8f * u, StrokeCap.Round)
                drawLine(FluxMuted, Offset(12 * u, 12 * u), Offset(15 * u, 14 * u), 1.8f * u, StrokeCap.Round)
            }
            GuideGap.COULD_NOT_LOAD -> Unit
        }
    }
}

private val LiveRed = Color(0xFFFF5A5F)
private val CrossRed = Color(0xFFFF8A8E)
private val Divider = Color(0x1AFFFFFF)
