package com.fluxtv.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTextScale
import com.fluxtv.app.ui.theme.LocalTouchUi
import kotlinx.coroutines.delay

/**
 * The margin that keeps what matters on screen. On a TV, the title-safe margin, so essential controls
 * survive overscan (REQ-DEV-005). On a phone or tablet, the system bars, the camera cutout and the
 * keyboard, with a little room besides.
 */
fun Modifier.overscan(): Modifier = composed {
    if (LocalTouchUi.current) {
        windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 12.dp)
    } else {
        padding(horizontal = 48.dp, vertical = 27.dp)
    }
}

/**
 * [tvFraction] of the width on a TV, where a full-width field or button would be hard to take in from
 * the sofa; the full width on a phone, which is narrow enough already, up to [TouchFormMaxWidth] on a
 * tablet or a phone held sideways, where a button across the whole screen read as a bar, not a button.
 */
fun Modifier.formWidth(tvFraction: Float): Modifier = composed {
    if (LocalTouchUi.current) widthIn(max = TouchFormMaxWidth).fillMaxWidth() else fillMaxWidth(tvFraction)
}

/** The widest a field or a button of a form is by touch ([formWidth]): a phone upright is narrower. */
private val TouchFormMaxWidth = 600.dp

/**
 * Buttons side by side, on more lines where the screen is too narrow for them all, as a phone held
 * upright is. On a TV they fit one line, as before.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(modifier: Modifier = Modifier, spacing: Dp = 16.dp, content: @Composable () -> Unit) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) { content() }
}

/** "← Back" at the top of a Settings screen on a phone, for whoever does not use the Back gesture. */
@Composable
fun TouchBackButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            colorFilter = ColorFilter.tint(FluxOnSurface)
        )
        Spacer(Modifier.width(8.dp))
        BasicText(label, style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(color = FluxOnSurface, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    )
}

/**
 * A button. [icon]: drawn before the text, in its colour. [primary]: the one thing a screen is for
 * ("Check and add"), filled with the accent on a phone, where nothing has the focus to show which
 * button matters. On a TV only the focus is filled (REQ-SEN-015): a second filled button would read as
 * the focus.
 */
@Composable
fun FluxButton(
    text: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    icon: Painter? = null,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val filled = focused || (primary && LocalTouchUi.current)
    val content = if (filled) FluxOnAccent else FluxOnSurface
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (filled) FluxAccent else FluxSurfaceVariant)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
            .padding(horizontal = if (icon != null) 24.dp else 28.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(content))
            Spacer(Modifier.width(10.dp))
        }
        BasicText(
            text = text,
            style = TextStyle(
                color = content,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

/**
 * A setting that is on or off. Its state always keeps its room at the right, however long the label:
 * a long label wraps onto more lines instead of squeezing the state out of sight, as it did on a
 * phone held upright. On a phone, the state is also a switch, as phones show one, and ON / OFF beside it.
 */
@Composable
fun FluxToggleRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onToggle: (Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val touch = LocalTouchUi.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onToggle)
            .background(if (focused) FluxSurfaceVariant else FluxSurface)
            .border(
                if (touch) 2.dp else 3.dp,
                when {
                    focused -> FluxAccent
                    // On a phone an option that is on is outlined too, to be seen at a glance.
                    touch && checked -> FluxAccent.copy(alpha = 0.6f)
                    else -> Color.Transparent
                },
                shape
            )
            .padding(horizontal = if (touch) 18.dp else 24.dp, vertical = if (touch) 14.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            label,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 19.sp else 22.sp)
        )
        Spacer(Modifier.width(16.dp))
        BasicText(
            if (checked) "ON" else "OFF",
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                color = if (checked) FluxAccent else FluxMuted,
                fontSize = if (touch) 16.sp else 22.sp,
                fontWeight = FontWeight.Bold
            )
        )
        if (touch) {
            Spacer(Modifier.width(10.dp))
            SwitchMark(checked)
        }
    }
}

/**
 * The switch of a [FluxToggleRow] on a phone, and of a setting in a TV list: filled, its knob to the
 * right, when on. [onAccent]: drawn on the accent fill of a focused line, where an accent switch would
 * vanish, so in the dark of the text there instead.
 */
@Composable
internal fun SwitchMark(checked: Boolean, onAccent: Boolean = false) {
    val track = RoundedCornerShape(50)
    val fill = if (onAccent) FluxOnAccent else FluxAccent
    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 30.dp)
            .clip(track)
            .background(
                when {
                    checked -> fill
                    onAccent -> Color.Transparent
                    else -> FluxSurfaceVariant
                }
            )
            .border(2.dp, if (checked || onAccent) fill else FluxMuted, track)
            .padding(4.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            Modifier
                .size(if (checked) 22.dp else 18.dp)
                .clip(CircleShape)
                .background(
                    when {
                        onAccent && checked -> FluxFocus
                        onAccent -> FluxOnAccent
                        checked -> FluxOnAccent
                        else -> FluxMuted
                    }
                )
        )
    }
}

/**
 * A one-line text field. On a TV remote, ▲ and ▼ leave it for the control above or below: a one-line
 * field has no other use for them, and without this they stayed in the field, so nothing after it
 * (the next field, Check and add) could be reached with the arrows.
 *
 * [password]: what is typed shows as dots; a [KeyboardType.NumberPassword] field keeps its keypad of
 * digits. [autoCorrect]: off for what the keyboard must not "fix", such as a user name. [icon]: what
 * the field is for, at its left. [trailing]: a button inside it at the right (Paste, or the eye that
 * shows a password), for a touch screen. [onDone]: the keyboard's Done key, when it does something.
 */
@Composable
fun FluxTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    focusRequester: FocusRequester? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    autoCorrect: Boolean = true,
    icon: Painter? = null,
    trailing: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(10.dp)
    Column(modifier) {
        BasicText(label, style = TextStyle(color = FluxMuted, fontSize = 16.sp))
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = FluxOnSurface, fontSize = 20.sp),
            cursorBrush = SolidColor(FluxAccent),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (password && keyboardType != KeyboardType.NumberPassword) KeyboardType.Password else keyboardType,
                autoCorrectEnabled = if (autoCorrect && !password) null else false,
                imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default
            ),
            keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    val direction = when (event.key) {
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionUp -> FocusDirection.Up
                        else -> null
                    }
                    direction != null && event.type == KeyEventType.KeyDown && focusManager.moveFocus(direction)
                }
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .clip(shape)
                .background(FluxSurface)
                .border(3.dp, if (focused) FluxAccent else FluxSurfaceVariant, shape)
                // A button inside takes the room of the padding, so the field keeps its height.
                .padding(
                    start = 16.dp,
                    end = if (trailing != null) 4.dp else 16.dp,
                    top = if (trailing != null) 4.dp else 14.dp,
                    bottom = if (trailing != null) 4.dp else 14.dp
                ),
            decorationBox = { inner ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        Image(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            colorFilter = ColorFilter.tint(if (focused) FluxAccent else FluxMuted)
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) {
                            // Dimmer than what is typed, so that an example is not taken for a value
                            // (5.4:1 on the field, still easy to read).
                            BasicText(
                                placeholder,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(color = FluxMuted.copy(alpha = 0.7f), fontSize = 20.sp)
                            )
                        }
                        inner()
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(4.dp))
                        trailing()
                    }
                }
            }
        )
    }
}

@Composable
fun FluxChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(onClick = onClick)
            .background(if (selected) FluxAccent else FluxSurfaceVariant)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
            .padding(horizontal = 24.dp, vertical = 12.dp)
    ) {
        BasicText(
            text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = if (selected) FluxOnAccent else FluxOnSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

/**
 * A line of text too long for its place, which ends in "…": once it has been [active] for a moment,
 * it slides sideways to its end and comes round to its beginning again, [SLIDE_PASSES] times with a
 * pause between them, then rests at its beginning; one that fits does not move. For the row of a
 * list the remote rests on, or the channel playing on a phone: a channel's name the list is too
 * narrow for ("|FR| DISNEYPLUS EVENTS 07 : PSG - Marseille 21:00") can be read whole, whatever the
 * playlist and the text size. It stops by itself because a line that moves for ever beside the
 * picture draws the eye away from it (WCAG 2.2.2); the next time the row is active it slides again.
 *
 * Its edges fade rather than cut letters in half: the end it goes towards while there is more to
 * come, the beginning while letters go past it. At rest at its beginning, its first letter is whole,
 * so a cut word ("ASRAHIYAT" of "MASRAHIYAT") is never what is seen of it.
 *
 * Nothing changes for a row a held ▼ passes over: the text is laid out to slide only after that first
 * moment, so going through 20 000 channels costs what it did. One row at a time.
 */
@Composable
fun Modifier.slidesWhenCut(active: Boolean): Modifier {
    // The other rows hold nothing and start nothing; the next time this one is active, it waits again.
    if (!active) return this
    var rested by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SLIDE_FIRST_PAUSE_MS.toLong())
        rested = true
    }
    if (!rested) return this
    val density = LocalDensity.current
    val gap = with(density) { SLIDE_GAP.toPx() }
    val fade = with(density) { SLIDE_FADE.toPx() }
    val speed = with(density) { SLIDE_SPEED.toPx() }
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val offset = remember { Animatable(0f) }
    var textWidth by remember { mutableIntStateOf(0) }
    var boxWidth by remember { mutableIntStateOf(0) }
    LaunchedEffect(textWidth, boxWidth) {
        offset.snapTo(0f)
        if (boxWidth <= 0 || textWidth <= boxWidth) return@LaunchedEffect
        // Round to the beginning again: the text, then the gap before it comes back.
        val distance = textWidth + gap
        val millis = (distance / speed * 1000f).toInt().coerceAtLeast(1)
        repeat(SLIDE_PASSES) { pass ->
            if (pass > 0) delay(SLIDE_PAUSE_MS.toLong())
            offset.animateTo(distance, tween(durationMillis = millis, easing = LinearEasing))
            offset.snapTo(0f)
        }
    }
    return this
        .clipToBounds()
        // Drawn apart, so the fades take letters away rather than paint over the row's background.
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            val cut = textWidth > boxWidth
            val moved = offset.value
            val distance = textWidth + gap
            // The text, and after the gap the beginning that comes round again.
            val step = if (rightToLeft) moved else -moved
            translate(left = step) { this@drawWithContent.drawContent() }
            if (cut && moved > 0f) {
                translate(left = if (rightToLeft) step - distance else step + distance) { this@drawWithContent.drawContent() }
            }
            if (!cut) return@drawWithContent
            val width = size.width
            val edge = fade.coerceAtMost(width / 3f)
            // The beginning fades while letters go past it, not at rest; the end while more is to come.
            val gone = (minOf(moved, distance - moved) / edge).coerceIn(0f, 1f)
            val start = Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 1f - gone), 1f to Color.Black,
                startX = if (rightToLeft) width else 0f, endX = if (rightToLeft) width - edge else edge
            )
            val end = Brush.horizontalGradient(
                0f to Color.Black, 1f to Color.Transparent,
                startX = if (rightToLeft) edge else width - edge, endX = if (rightToLeft) 0f else width
            )
            drawRect(start, blendMode = BlendMode.DstIn)
            drawRect(end, blendMode = BlendMode.DstIn)
        }
        .layout { measurable, constraints ->
            // Laid out whole, without its "…", and shown through a window as wide as its place.
            val placeable = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
            val width = constraints.constrainWidth(placeable.width)
            if (textWidth != placeable.width) textWidth = placeable.width
            if (boxWidth != width) boxWidth = width
            layout(width, placeable.height) { placeable.placeRelative(0, 0) }
        }
}

/**
 * [content] in a box laid out from right to left when [text] is written so (in Arabic or Hebrew
 * letters from its first letter on), so that a line of it that slides ([slidesWhenCut]) shows its
 * beginning first, at the right, as it does before it slides, and goes on to the left.
 */
@Composable
fun InTextDirection(text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val rightToLeft = remember(text) { startsRightToLeft(text) }
    if (rightToLeft) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Box(modifier) { content() } }
    } else {
        Box(modifier) { content() }
    }
}

/**
 * [text] set apart from what it is written beside, in the direction of its own letters (Unicode's
 * first-strong isolate, U+2068 … U+2069): an Arabic name after a channel number, or before a few
 * English words, stays one piece, and the number keeps its place.
 */
fun isolatedText(text: String): String = "\u2068$text\u2069"

/** Whether [text]'s first letter is one written from right to left: then the whole line is. */
internal fun startsRightToLeft(text: CharSequence): Boolean {
    for (c in text) {
        when (Character.getDirectionality(c)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
    }
    return false
}

/** How long a row is rested on before its text starts to slide ([slidesWhenCut]). */
private const val SLIDE_FIRST_PAUSE_MS = 1_000

/** The pause at the beginning of the text between two slides. */
private const val SLIDE_PAUSE_MS = 2_000

/** How many times a line slides before it rests at its beginning, until its row is active again. */
private const val SLIDE_PASSES = 3

/** Between the end of the text and its beginning coming round again. */
private val SLIDE_GAP = 48.dp

/** How wide the fade at each edge of a sliding line is. */
private val SLIDE_FADE = 24.dp

/** How fast it slides: slow enough to read, from a sofa too. */
private val SLIDE_SPEED = 40.dp

/**
 * One channel in the channel list. [programme]: what is on now, from the programme guide, written
 * smaller and greyer after the name on the same line, so the row keeps its height and the name comes
 * first: when the line is too long, the programme is what gets cut short. While the row has the
 * focus, a line too long slides to show its end ([slidesWhenCut]). [isCurrent]: the channel
 * playing, marked with ▶ before its number, where it takes none of the name's or programme's width.
 * [onLongClick]: a long press on a touch screen, and OK held on a remote ([RemoteOk]). [badge]: the
 * label the provider put before the name ("MA" of "|MA| 2M"), on a small badge before it, where it
 * takes less room than in the name and reads as what it is. [checked]: the one chosen, in a list to
 * choose a channel from (Preferences → When MotionTV opens), marked ✓ at the end.
 *
 * [twoLines]: the TV channel list's rows. The name has the first line to itself, and the programme
 * the second, with what is left of it at its end ([programmeLeft], "15 min left") and a thin bar under
 * the logo for how much of it has gone ([progress]). A long name no longer pushes the programme out of
 * sight. Every row is as tall as one with a programme, so ▲ ▼ move through them evenly. [moreHint]:
 * the row in focus says that ▶ shows more about the channel.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChannelRow(
    number: Int,
    name: String,
    logoUrl: String?,
    isCurrent: Boolean,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    numberWidth: Dp = 64.dp,
    programme: String? = null,
    badge: String? = null,
    checked: Boolean = false,
    twoLines: Boolean = false,
    programmeLeft: String? = null,
    progress: Float? = null,
    moreHint: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    val remoteOk = remember { RemoteOk() }
    val touch = LocalTouchUi.current
    val holdMillis = LocalViewConfiguration.current.longPressTimeoutMillis
    val textColor = if (focused) FluxOnAccent else FluxOnSurface
    // On the focused row's cyan, the second line as dark as the first: told apart by size alone.
    val secondColor = if (focused) FluxOnAccent else FluxMuted
    val label = remember(name, programme, focused, twoLines) {
        buildAnnotatedString {
            // Each set apart in its own direction: an Arabic name before an English programme, or
            // the other way round, keeps its words and its digits in their places.
            append(isolatedText(name))
            if (!twoLines && !programme.isNullOrBlank()) {
                withStyle(SpanStyle(color = secondColor, fontSize = 18.sp)) {
                    append("   ")
                    append(isolatedText(programme))
                }
            }
        }
    }
    // Two lines of text, or the logo with its bar under it, whichever is taller, and the padding.
    val twoLineHeight = with(LocalDensity.current) { TwoLineName.toDp() + TwoLineProgramme.toDp() } + TwoLineGap
    val rowMinHeight = maxOf(twoLineHeight, LogoSize + LogoBarGap + LogoBarHeight) + TwoLinePadding * 2
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) remoteOk.cancel()
            }
            .then(
                // A second action under a held OK, on a remote: timed here, not by combinedClickable.
                if (onLongClick != null && !touch) {
                    Modifier.onPreviewKeyEvent { event -> remoteOk.onKey(event, holdMillis, onClick, onLongClick) }
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                interactionSource = remoteOk.interactions,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .background(
                when {
                    focused -> FluxAccent
                    isCurrent -> FluxSurfaceVariant
                    else -> Color.Transparent
                }
            )
            // A TV's row in focus has the white border of every focused control (REQ-SEN-015), one
            // line or two, so it is never taken for the one playing, marked ▶.
            .then(if (focused && !touch) Modifier.border(3.dp, FluxFocus, RoundedCornerShape(10.dp)) else Modifier)
            .then(
                if (twoLines) {
                    Modifier
                        .heightIn(min = rowMinHeight)
                        .padding(start = 4.dp, end = 16.dp, top = TwoLinePadding, bottom = TwoLinePadding)
                } else {
                    Modifier.padding(start = 4.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Every row keeps the slot, so the numbers line up. U+FE0E: the plain sign, never an emoji.
        Box(Modifier.width(16.dp * LocalTextScale.current), contentAlignment = Alignment.CenterStart) {
            if (isCurrent) {
                BasicText(
                    "\u25B6\uFE0E",
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(color = if (focused) FluxOnAccent else FluxAccent, fontSize = 14.sp)
                )
            }
        }
        BasicText(
            number.toString(),
            modifier = Modifier.width(numberWidth),
            style = TextStyle(color = textColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        )
        if (!logoUrl.isNullOrBlank()) {
            if (twoLines) {
                // The bar's place is kept when there is no programme, so every logo sits at one height.
                Column(Modifier.width(LogoSize)) {
                    NetworkImage(model = logoUrl, modifier = Modifier.size(LogoSize))
                    Spacer(Modifier.height(LogoBarGap))
                    if (progress != null) ProgrammeBar(progress, focused) else Spacer(Modifier.height(LogoBarHeight))
                }
            } else {
                NetworkImage(model = logoUrl, modifier = Modifier.size(LogoSize))
            }
            Spacer(Modifier.width(12.dp))
        }
        if (badge != null) {
            TagBadge(badge, fontSize = 16.sp, onAccent = focused)
            Spacer(Modifier.width(10.dp))
        }
        if (twoLines) {
            // Each line in the direction of what it says (an Arabic name or programme at the right,
            // sliding from there), the second line's time left in the app's: at the end of every
            // row, "25 min left" whatever the programme is written in.
            Column(Modifier.weight(1f)) {
                InTextDirection(name, Modifier.fillMaxWidth()) {
                    BasicText(
                        label,
                        modifier = Modifier.slidesWhenCut(focused),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = textColor, fontSize = 22.sp, lineHeight = TwoLineName)
                    )
                }
                if (!programme.isNullOrBlank()) {
                    Spacer(Modifier.height(TwoLineGap))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InTextDirection(programme, Modifier.weight(1f)) {
                            // In a box of the line's width rather than made that wide itself: a text
                            // held to a width slid ([slidesWhenCut]) from the left even when Arabic.
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                BasicText(
                                    isolatedText(programme),
                                    modifier = Modifier.slidesWhenCut(focused),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(color = secondColor, fontSize = 18.sp, lineHeight = TwoLineProgramme)
                                )
                            }
                        }
                        if (programmeLeft != null) {
                            Spacer(Modifier.width(10.dp))
                            BasicText(
                                // Set apart: beside an Arabic programme it still reads "25 min left".
                                isolatedText(programmeLeft),
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(color = secondColor, fontSize = 18.sp, lineHeight = TwoLineProgramme)
                            )
                        }
                    }
                }
            }
        } else {
            InTextDirection(name, Modifier.weight(1f)) {
                BasicText(
                    label,
                    modifier = Modifier.slidesWhenCut(focused),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = textColor, fontSize = 22.sp)
                )
            }
        }
        if (moreHint && focused) {
            Spacer(Modifier.width(10.dp))
            MoreKeyHint()
        }
        if (isFavorite) {
            Spacer(Modifier.width(12.dp))
            BasicText("★", style = TextStyle(color = if (focused) FluxOnAccent else FluxWarning, fontSize = 22.sp))
        }
        if (checked) {
            Spacer(Modifier.width(12.dp))
            Image(
                Icons.Filled.Check,
                contentDescription = "Chosen",
                modifier = Modifier.size(26.dp),
                colorFilter = ColorFilter.tint(if (focused) FluxOnAccent else FluxAccent)
            )
        }
    }
}

/** The TV list's two-line rows: the heights of their lines, and the logo with its programme bar. */
private val TwoLineName = 27.sp
private val TwoLineProgramme = 23.sp
private val TwoLineGap = 2.dp
private val LogoSize = 44.dp
private val LogoBarGap = 5.dp
private val LogoBarHeight = 4.dp
private val TwoLinePadding = 9.dp

/** How much of the programme on now has gone: a thin bar as wide as the logo above it. */
@Composable
private fun ProgrammeBar(progress: Float, focused: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(LogoBarHeight)
            .clip(RoundedCornerShape(2.dp))
            .background(if (focused) FluxOnAccent.copy(alpha = 0.25f) else Color(0x2EFFFFFF))
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(if (focused) FluxOnAccent else FluxAccent)
        )
    }
}

/** On the TV list's row in focus: ▶ and an "i", the key that shows more about the channel. */
@Composable
private fun MoreKeyHint() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(FluxOnAccent)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText("\u25B6\uFE0E", style = TextStyle(color = FluxOnSurface, fontSize = 12.sp))
        Spacer(Modifier.width(5.dp))
        Image(
            Icons.Filled.Info,
            contentDescription = "More",
            modifier = Modifier.size(18.dp),
            colorFilter = ColorFilter.tint(FluxOnSurface)
        )
    }
}

/**
 * OK on a remote, on a control with a second action under a held OK: let go at once, the click; held
 * past the long-press time, the long click. Compose 1.7's combinedClickable knows a long press only
 * from a touch screen, so a held OK was a click: "Hold OK: favorite" watched the channel instead.
 * The pressed look combinedClickable gave a key press goes through [interactions], shared with it.
 */
private class RemoteOk {
    val interactions = MutableInteractionSource()
    private val press = OkPress()
    private var shown: PressInteraction.Press? = null

    fun onKey(event: KeyEvent, holdMillis: Long, onClick: () -> Unit, onLongClick: () -> Unit): Boolean {
        if (event.key !in RemoteOkKeys) return false
        val native = event.nativeKeyEvent
        when (event.type) {
            KeyEventType.KeyDown -> if (press.down(native.eventTime, native.repeatCount)) showPressed()
            KeyEventType.KeyUp -> {
                val release = press.up(native.eventTime, holdMillis)
                shown?.let { interactions.tryEmit(PressInteraction.Release(it)) }
                shown = null
                when (release) {
                    OkRelease.TAP -> onClick()
                    OkRelease.HOLD -> onLongClick()
                    null -> Unit
                }
            }
        }
        // Down, its repeats, and up: none of them reaches combinedClickable, which would click.
        return true
    }

    /** The focus left in the middle of a press. */
    fun cancel() {
        press.cancel()
        shown?.let { interactions.tryEmit(PressInteraction.Cancel(it)) }
        shown = null
    }

    private fun showPressed() {
        shown?.let { interactions.tryEmit(PressInteraction.Cancel(it)) }
        shown = PressInteraction.Press(Offset.Zero).also { interactions.tryEmit(it) }
    }
}

private val RemoteOkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA)

/**
 * One category in the channel list's left column: its name and channel count (none when not known,
 * as for a provider's film categories); [selected] marks the one shown.
 */
@Composable
fun CategoryRow(
    name: String,
    count: Int?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    /** The language label the provider put before the name ("FR"), shown small before it. */
    badge: String? = null,
    /** A long name goes on to a second line rather than being cut, where the list has room for it. */
    maxLines: Int = 1,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val touch = LocalTouchUi.current
    val textColor = if (focused) FluxOnAccent else FluxOnSurface
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(onClick = onClick)
            .background(
                when {
                    focused -> FluxAccent
                    selected -> FluxSurfaceVariant
                    else -> Color.Transparent
                }
            )
            // The white border of every focused control on a TV (REQ-SEN-015), as a channel's row has.
            .then(if (focused && !touch) Modifier.border(3.dp, FluxFocus, shape) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (badge != null) {
            TagBadge(badge, onAccent = focused)
            Spacer(Modifier.width(8.dp))
        }
        BasicText(
            name,
            modifier = Modifier.weight(1f),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = textColor,
                fontSize = 20.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal
            )
        )
        if (count != null) {
            Spacer(Modifier.width(10.dp))
            BasicText(
                count.toString(),
                style = TextStyle(color = if (focused) FluxOnAccent else FluxMuted, fontSize = 20.sp)
            )
        }
    }
}

/**
 * A provider's language label ("FR", "MULTI", "AR 4K") as a small badge, before a name or over a
 * poster. [onAccent]: on the accent fill of a focused row.
 */
@Composable
fun TagBadge(text: String, modifier: Modifier = Modifier, fontSize: TextUnit = 13.sp, onAccent: Boolean = false) {
    BasicText(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (onAccent) Color(0x2600131C) else Color(0xD90B1220))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        maxLines = 1,
        softWrap = false,
        style = TextStyle(color = if (onAccent) FluxOnAccent else FluxOnSurface, fontSize = fontSize, fontWeight = FontWeight.Bold)
    )
}

@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BasicText(label, style = TextStyle(color = FluxMuted, fontSize = 18.sp))
        Spacer(Modifier.width(16.dp))
        // A long value wraps under itself on a narrow phone, rather than crushing the label.
        BasicText(
            value,
            modifier = Modifier.weight(1f, fill = false),
            style = TextStyle(
                color = FluxOnSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End
            )
        )
    }
}
