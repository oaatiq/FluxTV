package com.fluxtv.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.data.remote.LoadStep
import com.fluxtv.app.ui.easymode.WaitingDots
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale

/** What a playlist load is doing, in words; [fallback] before it has said (it can wait on another load). */
fun loadStepLabel(step: LoadStep?, fallback: String): String = when (step) {
    null -> fallback
    LoadStep.Opening -> "Opening the playlist file…"
    LoadStep.Connecting -> "Connecting to the provider…"
    LoadStep.SigningIn -> "Signing in…"
    LoadStep.Categories -> "Getting the categories…"
    is LoadStep.Channels -> "Loading channels…"
    is LoadStep.SkippingFilms -> "Skipping films and series…"
    is LoadStep.Saving -> "Putting the channels in order…"
}

/** How many channels a load has read ("12,480 channels so far"); null before the first one. */
fun loadStepCount(step: LoadStep?, locale: Locale = Locale.getDefault()): String? {
    fun channels(n: Int) = NumberFormat.getIntegerInstance(locale).format(n) + if (n == 1) " channel" else " channels"
    return when (step) {
        is LoadStep.Channels -> step.count.takeIf { it > 0 }?.let { channels(it) + " so far" }
        is LoadStep.SkippingFilms -> channels(step.count)
        is LoadStep.Saving -> channels(step.count)
        else -> null
    }
}

/**
 * A short "Channels" value while a load runs: "Loading…", then the count as it climbs
 * ("Loading… 12,480").
 */
fun loadingShort(step: LoadStep?, locale: Locale = Locale.getDefault()): String {
    val count = when (step) {
        is LoadStep.Channels -> step.count.takeIf { it > 0 }
        is LoadStep.SkippingFilms -> step.count
        is LoadStep.Saving -> step.count
        else -> null
    }
    return if (count == null) "Loading…" else "Loading… " + NumberFormat.getIntegerInstance(locale).format(count)
}

/**
 * A playlist load in a line, for Settings: the moving dots that mean "wait", what the load is doing
 * and, once channels arrive, how many so far. It shows only once the load has run [appearAfterMs],
 * so a playlist that loads at once does not flash it on and off.
 *
 * TalkBack reads the step when it changes, not the count, which changes several times a second.
 */
@Composable
fun LoadProgressLine(
    step: LoadStep?,
    fallback: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 20.sp,
    appearAfterMs: Long = APPEAR_AFTER_MS
) {
    if (!appeared(appearAfterMs)) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        WaitingDots((fontSize.value * 0.4f).dp)
        Column {
            BasicText(
                loadStepLabel(step, fallback),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = TextStyle(color = FluxAccent, fontSize = fontSize)
            )
            loadStepCount(step)?.let {
                BasicText(it, style = TextStyle(color = FluxOnSurface, fontSize = fontSize * 0.85f))
            }
        }
    }
}

/**
 * A playlist load in the middle of a screen that has nothing else to show (Easy Mode with no
 * channels yet): the dots, what the load is doing as the title, and the channels counted under it.
 * The count's line is kept while it is empty, so the words below do not jump when it fills.
 */
@Composable
fun LoadProgressBlock(
    step: LoadStep?,
    fallback: String,
    titleSize: TextUnit,
    countSize: TextUnit,
    dotSize: Dp,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        WaitingDots(dotSize)
        Spacer(Modifier.height(dotSize * 1.6f))
        BasicText(
            loadStepLabel(step, fallback),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = TextStyle(color = FluxOnSurface, fontSize = titleSize, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        )
        BasicText(
            loadStepCount(step) ?: "",
            style = TextStyle(color = FluxAccent, fontSize = countSize, textAlign = TextAlign.Center)
        )
    }
}

/** Whether [afterMs] have passed since this first showed. */
@Composable
private fun appeared(afterMs: Long): Boolean {
    var shown by remember { mutableStateOf(afterMs <= 0) }
    if (!shown) LaunchedEffect(Unit) {
        delay(afterMs)
        shown = true
    }
    return shown
}

/** Long enough to skip a load that is over at once, short enough that a press is seen to have done something. */
private const val APPEAR_AFTER_MS = 400L
