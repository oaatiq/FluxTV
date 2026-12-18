package com.fluxtv.app.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.R
import com.fluxtv.app.ui.components.TouchBackButton
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxTheme

/**
 * Visual mockups only, for looking at the proposed "Live TV" action in the film player before it is
 * built (debug builds; never shipped). Nothing here is wired to a player: a still picture stands in
 * for the film, and every control is drawn to FilmControls' own sizes, colours and spacing —
 * 66 dp round buttons (84 for Play / Pause) in 112 dp columns 20 dp apart on the TV, 48 dp (60 for
 * Play / Pause) in 80 dp columns 6 dp apart on a phone, the chip being the library screens' own
 * TouchBackButton. Production code is not touched by this file.
 *
 * Previews:
 *  1. Tv960ControlsWithLiveTv  — TV at 960 dp, the full row with Live TV added, none focused.
 *  2. Tv960LiveTvFocused       — the same, the remote on Live TV (accent fill, white border).
 *  3. MobilePortrait           — the chip in the top bar in portrait. A film turns the phone
 *                               sideways as it plays (as films do today), so the full controls are
 *                               shown in landscape; this one is to judge the chip's place.
 *  4. MobileLandscape          — the player as it is used: the chip above the title, the touch
 *                               controls as they are, unchanged.
 *  5. MobileTopBarChipDetail   — the top bar alone, larger, to read the chip closely.
 */
@Composable
private fun MockControlButton(
    icon: Painter,
    label: String,
    touch: Boolean,
    big: Boolean = false,
    focused: Boolean = false,
    onClick: () -> Unit
) {
    val size = when {
        touch && big -> 60.dp
        touch -> 48.dp
        big -> 84.dp
        else -> 66.dp
    }
    Column(
        Modifier.width(if (touch) 80.dp else 112.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .background(if (focused) FluxAccent else Color(0xB31E2A3A))
                .border(3.dp, if (focused) FluxFocus else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                icon,
                contentDescription = label,
                modifier = Modifier.size(size * 0.5f),
                colorFilter = ColorFilter.tint(if (focused) FluxOnAccent else FluxOnSurface)
            )
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (focused) FluxOnSurface else FluxMuted,
                fontSize = if (touch) 13.sp else 18.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center
            )
        )
    }
}

/** The proposed TV row: the controls' buttons as they are, with Live TV added at the end. */
@Composable
private fun MockTvButtonRow(liveTvFocused: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Top) {
        MockControlButton(painterResource(R.drawable.ic_pip_previous), "Previous", touch = false) {}
        MockControlButton(painterResource(R.drawable.ic_replay), "Back 10 s", touch = false) {}
        MockControlButton(painterResource(R.drawable.ic_pip_play), "Play", big = true, touch = false) {}
        MockControlButton(painterResource(R.drawable.ic_forward), "Forward 30 s", touch = false) {}
        MockControlButton(painterResource(R.drawable.ic_pip_next), "Next", touch = false) {}
        MockControlButton(painterResource(R.drawable.ic_subtitles), "Sound & subtitles", touch = false) {}
        MockControlButton(
            painterResource(R.drawable.ic_live_tv),
            "Live TV",
            touch = false,
            focused = liveTvFocused
        ) {}
    }
}

/** The touch row as it is today (no Live TV button: on a phone the chip in the top bar carries the action). */
@Composable
private fun MockTouchButtonRow() {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        MockControlButton(painterResource(R.drawable.ic_pip_previous), "Previous", touch = true) {}
        MockControlButton(painterResource(R.drawable.ic_replay), "Back 10 s", touch = true) {}
        MockControlButton(painterResource(R.drawable.ic_pip_play), "Play", big = true, touch = true) {}
        MockControlButton(painterResource(R.drawable.ic_forward), "Forward 30 s", touch = true) {}
        MockControlButton(painterResource(R.drawable.ic_pip_next), "Next", touch = true) {}
        MockControlButton(painterResource(R.drawable.ic_subtitles), "Sound & subtitles", touch = true) {}
    }
}

/** The time reached, the bar and the film's length, as the controls' time line shows them. */
@Composable
private fun MockTimeLine(touch: Boolean, played: Float) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MockTimeText("1:07:42", touch)
        Box(
            Modifier
                .weight(1f)
                .padding(horizontal = if (touch) 12.dp else 20.dp)
                .height(if (touch) 40.dp else 36.dp)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val thickness = 6.dp.toPx()
                val y = size.height / 2
                val start = Offset(0f, y)
                drawLine(Color(0x40FFFFFF), start, Offset(size.width, y), strokeWidth = thickness, cap = StrokeCap.Round)
                drawLine(Color(0x66FFFFFF), start, Offset(size.width * 0.75f, y), strokeWidth = thickness, cap = StrokeCap.Round)
                drawLine(FluxAccent, start, Offset(size.width * played, y), strokeWidth = thickness, cap = StrokeCap.Round)
                if (touch) drawCircle(FluxFocus, 8.dp.toPx(), Offset(size.width * played, y))
            }
        }
        MockTimeText("2:04:00", touch)
    }
}

@Composable
private fun MockTimeText(text: String, touch: Boolean) {
    BasicText(
        text,
        modifier = Modifier.widthIn(min = if (touch) 56.dp else 104.dp),
        maxLines = 1,
        style = TextStyle(
            color = FluxOnSurface,
            fontSize = if (touch) 15.sp else 24.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
    )
}

/** A still picture standing in for the film, dark enough for the words over it to be read. */
@Composable
private fun MockFilm(modifier: Modifier) {
    Box(
        modifier.background(
            Brush.linearGradient(listOf(Color(0xFF0E1B2E), Color(0xFF05090F), Color(0xFF132437)))
        )
    )
}

/** The words over the film, as VodPlayer shows them over the picture — and, proposed, the chip above them. */
@Composable
private fun MockTitle(touch: Boolean, withChip: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
            .padding(horizontal = if (touch) 24.dp else 48.dp, vertical = if (touch) 16.dp else 27.dp)
    ) {
        if (withChip) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TouchBackButton("Live TV", onClick = {})
            }
            Spacer(Modifier.height(6.dp))
        }
        BasicText(
            "Dark Waters",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 20.sp else 28.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(
            "S1 · E3 · The Storm",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxMuted, fontSize = if (touch) 15.sp else 20.sp)
        )
    }
}

/** The TV player: the film, the words over it, and the controls row with Live TV at its end. */
@Composable
private fun TvPlayerFrame(liveTvFocused: Boolean) {
    Column(Modifier.fillMaxSize()) {
        MockFilm(Modifier.weight(1f).fillMaxWidth())
        MockTitle(touch = false, withChip = false)
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 48.dp, end = 48.dp, top = 56.dp, bottom = 27.dp)
        ) {
            MockTimeLine(touch = false, played = 0.62f)
            Spacer(Modifier.height(16.dp))
            MockTvButtonRow(liveTvFocused)
        }
    }
}

/** The phone's player as it is used: turned sideways, the chip above the title, the touch row as it is. */
@Composable
private fun MobilePlayerFrame() {
    Column(Modifier.fillMaxSize()) {
        MockTitle(touch = true, withChip = true)
        MockFilm(Modifier.weight(1f).fillMaxWidth())
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp)
        ) {
            MockTimeLine(touch = true, played = 0.62f)
            Spacer(Modifier.height(8.dp))
            MockTouchButtonRow()
        }
    }
}

/** 1 — Android TV at 960 dp: the full row with Live TV added, no button focused. */
@Preview(name = "1 · TV 960dp — row with Live TV", widthDp = 960, heightDp = 540, showBackground = true, backgroundColor = 0xFF000000L)
@Composable
private fun Tv960ControlsWithLiveTv() {
    FluxTheme { TvPlayerFrame(liveTvFocused = false) }
}

/** 2 — Android TV at 960 dp: the remote on Live TV (accent fill, white border, bold name). */
@Preview(name = "2 · TV 960dp — Live TV focused", widthDp = 960, heightDp = 540, showBackground = true, backgroundColor = 0xFF000000L)
@Composable
private fun Tv960LiveTvFocused() {
    FluxTheme { TvPlayerFrame(liveTvFocused = true) }
}

/** 3 — Android Mobile portrait: the chip in the top bar. Films turn the phone sideways to play; this shows the chip's place. */
@Preview(name = "3 · Mobile portrait — Live TV chip", widthDp = 360, heightDp = 740, showBackground = true, backgroundColor = 0xFF000000L)
@Composable
private fun MobilePortrait() {
    FluxTheme {
        Column(Modifier.fillMaxSize()) {
            MockTitle(touch = true, withChip = true)
            MockFilm(Modifier.weight(1f).fillMaxWidth())
            Spacer(Modifier.weight(1f))
        }
    }
}

/** 4 — Android Mobile landscape: the player as it is used, the chip above the title, the controls as they are. */
@Preview(name = "4 · Mobile landscape — player with chip", widthDp = 740, heightDp = 360, showBackground = true, backgroundColor = 0xFF000000L)
@Composable
private fun MobileLandscape() {
    FluxTheme { MobilePlayerFrame() }
}

/** 5 — The top bar alone: the Live TV chip as the library pages already show it, with the film's name under it. */
@Preview(name = "5 · Mobile — top bar chip detail", widthDp = 360, heightDp = 200, showBackground = true, backgroundColor = 0xFF000000L)
@Composable
private fun MobileTopBarChipDetail() {
    FluxTheme {
        MockTitle(touch = true, withChip = true)
    }
}
