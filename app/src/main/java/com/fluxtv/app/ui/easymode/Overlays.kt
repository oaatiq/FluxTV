package com.fluxtv.app.ui.easymode

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.data.guide.Guide
import com.fluxtv.app.data.model.Channel
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.components.InTextDirection
import com.fluxtv.app.ui.components.NetworkImage
import com.fluxtv.app.ui.components.TagBadge
import com.fluxtv.app.ui.components.isolatedText
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.LocalTextScale
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Scrim = Color(0xCC0A0F18)

private const val MINUTE_MS = 60_000L

/** The time now, moved on as each minute starts: for the clock and the banner's Now / Next. */
@Composable
fun rememberMinuteClock(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(MINUTE_MS - value % MINUTE_MS)
        }
    }
    return now
}

/** The time in the TV's own format: 24-hour or 12-hour, as its settings say. */
@Composable
internal fun rememberTimeFormat(): java.text.DateFormat {
    val context = LocalContext.current
    return remember(context) { DateFormat.getTimeFormat(context) }
}

/**
 * The top right corner of the TV screen: the large [clock] shown with the channel banner, and under
 * it what is wrong with the [connection], for as long as it lasts (see [ConnectionNotice]).
 */
@Composable
fun TopRightOverlay(clock: Boolean, connection: ConnectionNotice?) {
    Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.TopEnd) {
        Column(horizontalAlignment = Alignment.End) {
            if (clock) ClockCard()
            if (connection != null) {
                if (clock) Spacer(Modifier.height(12.dp))
                ConnectionBadge(connection)
            }
        }
    }
}

/** The large clock: the time, and the day and date under it. */
@Composable
private fun ClockCard() {
    val now = rememberMinuteClock()
    val timeFormat = rememberTimeFormat()
    val dateFormat = remember {
        val locale = Locale.getDefault()
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Scrim)
            .padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.End
    ) {
        BasicText(
            timeFormat.format(Date(now)),
            style = TextStyle(color = FluxOnSurface, fontSize = 60.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(dateFormat.format(Date(now)), style = TextStyle(color = FluxMuted, fontSize = 22.sp))
    }
}

/** The time alone, as large as a title, for the top of the channel list. */
@Composable
fun ClockText(modifier: Modifier = Modifier) {
    val now = rememberMinuteClock()
    val timeFormat = rememberTimeFormat()
    BasicText(
        timeFormat.format(Date(now)),
        modifier = modifier,
        style = TextStyle(color = FluxOnSurface, fontSize = 34.sp, fontWeight = FontWeight.Bold)
    )
}

/**
 * The channel watched before the one playing ([UiState.previousChannelId]), while the playlist still
 * has it: where ◀ goes on a TV, and MotionTV's Back to … on a phone. Null before any change.
 */
@Composable
internal fun rememberBackChannel(state: UiState): Channel? {
    val id = state.previousChannelId
    return remember(state.channels, id) { id?.let { wanted -> state.channels.firstOrNull { it.stableId == wanted } } }
}

/**
 * Bottom channel banner shown briefly on tune-in (REQ-SEN-014: number, logo, name), with what is on
 * now and next when the programme guide has it, and a thin bar under Now for how much of it has gone.
 * The name is the largest line, on two lines rather than cut, without the provider's label its
 * category says ("|MA|" under "ARAB| MOROCCO"); the number beside it is a little smaller.
 * [back]: MotionTV says at its end what ◀ goes back to ([BackHint]); null says nothing there.
 */
@Composable
fun ChannelInfoBanner(channel: Channel, guide: Guide, back: Channel? = null) {
    val now = rememberMinuteClock()
    val nowNext = remember(guide, channel, now) { guide.nowAndNext(channel, now) }
    val timeFormat = rememberTimeFormat()
    val logoUrl = channel.logoUrl
    val group = channel.group
    val name = rememberShownName(channel.name, group)
    val category = group?.takeIf { it.isNotBlank() }?.let { rememberShownName(it, null) }
    Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.BottomStart) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Scrim)
                .padding(horizontal = 28.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                channel.number.toString(),
                style = TextStyle(color = FluxAccent, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.width(20.dp))
            if (!logoUrl.isNullOrBlank()) {
                NetworkImage(model = logoUrl, modifier = Modifier.size(64.dp))
                Spacer(Modifier.width(20.dp))
            }
            // As wide as its widest line, so the progress bar can span the lines above it; with what
            // ◀ goes back to after it, narrower when there is not room for both, not that.
            Column(Modifier.then(if (back != null) Modifier.weight(1f, fill = false) else Modifier).width(IntrinsicSize.Max)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (name.badge != null) {
                        TagBadge(name.badge, fontSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                    }
                    InTextDirection(name.text, Modifier.weight(1f, fill = false)) {
                        BasicText(
                            name.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = FluxOnSurface, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
                        )
                    }
                }
                if (category != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (category.badge != null) {
                            TagBadge(category.badge, fontSize = 16.sp)
                            Spacer(Modifier.width(10.dp))
                        }
                        BasicText(category.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = FluxMuted, fontSize = 22.sp))
                    }
                }
                if (nowNext != null) {
                    Spacer(Modifier.height(10.dp))
                    nowNext.now?.let {
                        val times = "${timeFormat.format(Date(it.startMs))} – ${timeFormat.format(Date(it.endMs))}"
                        ProgrammeLine("Now", it.title, times, current = true)
                        val length = (it.endMs - it.startMs).coerceAtLeast(1L)
                        ProgrammeProgress(((now - it.startMs).toFloat() / length).coerceIn(0f, 1f))
                    }
                    nowNext.next?.let {
                        ProgrammeLine("Next", it.title, "at ${timeFormat.format(Date(it.startMs))}", current = false)
                    }
                }
            }
            if (back != null) {
                Spacer(Modifier.width(36.dp))
                Box(Modifier.width(1.dp).height(64.dp).background(Color(0x33FFFFFF)))
                Spacer(Modifier.width(28.dp))
                BackHint(back)
            }
        }
    }
}

/**
 * At the end of MotionTV's banner: "◀ Back to" and the channel watched before, which ◀ (or the
 * remote's last-channel key) goes back to ([com.fluxtv.app.BuildConfig.BACK_TO_LAST_CHANNEL]). The
 * key is there, unsaid, in FluxTV.
 */
@Composable
private fun BackHint(back: Channel) {
    val name = rememberShownName(back.name, back.group)
    Column {
        KeyHint("◀", "Back to")
        Spacer(Modifier.height(10.dp))
        BasicText(
            // The name set apart, so that an Arabic one leaves the number before it.
            "${back.number} · ${isolatedText(name.text)}",
            modifier = Modifier.widthIn(max = 340.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/** "Now  News at Eight  20:00 – 20:30": the titles line up under each other, the times follow. */
@Composable
private fun ProgrammeLine(label: String, title: String, time: String, current: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            label,
            modifier = Modifier.width(72.dp * LocalTextScale.current),
            style = TextStyle(color = if (current) FluxAccent else FluxMuted, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(
            title,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = FluxOnSurface,
                fontSize = 24.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal
            )
        )
        Spacer(Modifier.width(16.dp))
        BasicText(time, maxLines = 1, style = TextStyle(color = FluxMuted, fontSize = 22.sp))
    }
}

/** How far into the programme on now: under its title, as a thin line the accent colour fills. */
@Composable
private fun ProgrammeProgress(fraction: Float) {
    Box(
        Modifier
            .padding(start = 72.dp * LocalTextScale.current, top = 4.dp, bottom = 6.dp)
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0x33FFFFFF))
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(FluxAccent))
    }
}

/**
 * Direct channel-number entry overlay (REQ-REM-005): the number typed so far, and under it the
 * [channel] it leads to, its logo and name, as each digit comes, so the Viewer sees where OK goes
 * before going there ([UiState.channelNumbered][com.fluxtv.app.ui.UiState.channelNumbered]). With no
 * channel at that number, it says so at once, while another digit can still lead to one. Its lines
 * keep their height either way, so the card does not jump about as the digits come.
 */
@Composable
fun NumberEntryOverlay(entry: String, channel: Channel?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(min = 360.dp, max = 640.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xDD0A0F18))
                .padding(horizontal = 48.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText("Channel", style = TextStyle(color = FluxMuted, fontSize = 22.sp))
            Spacer(Modifier.height(8.dp))
            BasicText(
                entry.ifEmpty { "_" },
                style = TextStyle(color = FluxAccent, fontSize = 72.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                val logoUrl = channel?.logoUrl
                if (channel == null) {
                    BasicText(
                        "No channel ${entry.toIntOrNull() ?: entry}",
                        style = TextStyle(color = FluxMuted, fontSize = 26.sp)
                    )
                } else {
                    if (!logoUrl.isNullOrBlank()) {
                        NetworkImage(model = logoUrl, modifier = Modifier.size(52.dp))
                        Spacer(Modifier.width(16.dp))
                    }
                    val name = rememberShownName(channel.name, channel.group)
                    if (name.badge != null) {
                        TagBadge(name.badge, fontSize = 18.sp)
                        Spacer(Modifier.width(12.dp))
                    }
                    BasicText(
                        name.text,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = FluxOnSurface, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // Kept in place, unseen, when there is no channel to watch: OK only closes this then.
            BasicText(
                "OK to watch",
                modifier = Modifier.alpha(if (channel != null) 1f else 0f),
                style = TextStyle(color = FluxMuted, fontSize = 22.sp)
            )
        }
    }
}

/** How long OK is held on the picture before the ring shows: a plain press never flashes it. */
private const val HOLD_HINT_AFTER_MS = 400L

/**
 * How far OK held on the TV's picture has got towards opening Settings, from 0 to 1 at
 * [AppViewModel.HOLD_FOR_SETTINGS_MS], where letting go of it opens Settings; null while it is not
 * held, and for the first [HOLD_HINT_AFTER_MS], so a plain press (the channel list) shows nothing.
 * [heldSince]: [AppViewModel.okHeldSince]. Moved on every frame while the ring fills: read it where
 * it is drawn, so only the ring is drawn again.
 */
@Composable
fun rememberHoldProgress(heldSince: Long): State<Float?> =
    produceState<Float?>(null, heldSince) {
        value = null
        if (heldSince == 0L) return@produceState
        val shownAt = heldSince + HOLD_HINT_AFTER_MS
        val wait = shownAt - SystemClock.elapsedRealtime()
        if (wait > 0) delay(wait)
        val span = (AppViewModel.HOLD_FOR_SETTINGS_MS - HOLD_HINT_AFTER_MS).toFloat()
        while (true) {
            val fraction = ((SystemClock.elapsedRealtime() - shownAt) / span).coerceIn(0f, 1f)
            value = fraction
            if (fraction >= 1f) break
            withFrameMillis { }
        }
    }

/**
 * OK held on the TV's picture: a ring filling around the Settings sign, and in words what holding
 * does, then, once it is full, that letting go opens Settings. Holding OK is one of the ways into
 * Settings for whoever looks after the TV; without this, nothing showed until it was let go, and a
 * Viewer who rested a thumb on OK was taken into Settings with no warning.
 */
@Composable
fun HoldForSettingsHint(progress: State<Float?>) {
    val full by remember(progress) { derivedStateOf { (progress.value ?: 0f) >= 1f } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xDD0A0F18))
                .padding(horizontal = 48.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val stroke = 8.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(
                        color = Color(0x33FFFFFF),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(stroke)
                    )
                    drawArc(
                        color = FluxAccent,
                        startAngle = -90f,
                        sweepAngle = 360f * (progress.value ?: 0f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
                Image(
                    Icons.Filled.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    colorFilter = ColorFilter.tint(if (full) FluxAccent else FluxOnSurface)
                )
            }
            Spacer(Modifier.height(20.dp))
            BasicText(
                if (full) "Let go of OK to open Settings" else "Keep holding OK for Settings",
                style = TextStyle(color = FluxOnSurface, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

/** Brief top-center toast, e.g. "No channel 55". */
@Composable
fun TransientMessage(message: String) {
    Box(Modifier.fillMaxSize().overscan(), contentAlignment = Alignment.TopCenter) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Scrim)
                .padding(horizontal = 24.dp, vertical = 14.dp)
        ) {
            BasicText(message, style = TextStyle(color = FluxOnSurface, fontSize = 22.sp))
        }
    }
}
