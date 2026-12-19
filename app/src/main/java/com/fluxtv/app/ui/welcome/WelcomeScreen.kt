package com.fluxtv.app.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.AppName
import com.fluxtv.app.BuildConfig
import com.fluxtv.app.R
import com.fluxtv.app.data.xtream.FoundSignIn
import com.fluxtv.app.data.xtream.LibraryKind
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.setup.AddStatus
import com.fluxtv.app.setup.Pasted
import com.fluxtv.app.ui.AppViewModel
import com.fluxtv.app.ui.PhoneSetup
import com.fluxtv.app.ui.UiState
import com.fluxtv.app.ui.admin.LinkKindHint
import com.fluxtv.app.ui.admin.OrTypeThem
import com.fluxtv.app.ui.admin.PasteButton
import com.fluxtv.app.ui.admin.PasteProblem
import com.fluxtv.app.ui.admin.PastedBanner
import com.fluxtv.app.ui.admin.PlaylistKind
import com.fluxtv.app.ui.admin.SignInFields
import com.fluxtv.app.ui.admin.StartingSoon
import com.fluxtv.app.ui.admin.TvKeyHint
import com.fluxtv.app.ui.admin.playlistKind
import com.fluxtv.app.ui.admin.rememberAutoStart
import com.fluxtv.app.ui.components.ButtonRow
import com.fluxtv.app.ui.components.FluxButton
import com.fluxtv.app.ui.components.FluxTextField
import com.fluxtv.app.ui.components.LoadProgressLine
import com.fluxtv.app.ui.components.LocalNetworkReturns
import com.fluxtv.app.ui.components.QrCode
import com.fluxtv.app.ui.components.TouchBackButton
import com.fluxtv.app.ui.components.formWidth
import com.fluxtv.app.ui.components.overscan
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxFocus
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnAccent
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant
import com.fluxtv.app.ui.theme.FluxWarning
import com.fluxtv.app.ui.theme.LocalTouchUi
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.NumberFormat

/**
 * MotionTV's quick setup (BuildConfig.QUICK_SETUP): what its first run opens on, in place of Settings →
 * Playlists, so that someone who has what their provider sent is watching their first channel within a
 * couple of minutes, with as few choices on the way as can be. What it leaves out (a name for the
 * playlist, a file, the player name, favorites, categories, preferences) is in Settings, later.
 *
 * Three steps, counted at the top: add the TV service, its channels load, and TV starts.
 *
 * - On a TV, the phone's QR code is there at once, the phone being the quick way, so a phone needs
 *   nothing pressed on the TV at all; its page asks for the same two things as the TV, with the same
 *   icons, and also takes the provider's whole message (PhoneSetupServer's offerPaste). *Use the remote
 *   instead* leads to the two things a provider sends, a user name and password or a link, to type
 *   with the remote.
 * - On a phone or tablet, *Paste what your provider sent* reads whatever was copied for a link or a
 *   sign-in ([Pasted]), and one tap more adds it. Typing either, another phone and the demo are under it.
 * - Once the channels have loaded, *All set* says what came with them, and TV starts by itself after a
 *   few seconds, as after the first playlist in Settings.
 *
 * Back steps back a screen; on the first it leaves MotionTV, and once all is set it starts TV. While the
 * channels load it waits for them.
 */
@Composable
fun WelcomeScreen(state: UiState, vm: AppViewModel, onExit: () -> Unit) {
    val touch = LocalTouchUi.current
    var page by remember { mutableStateOf(WelcomePage.START) }
    // Kept here rather than in the forms, which the loading screen takes the place of: a sign-in that
    // did not work comes back as it was typed.
    val draft = remember { Draft() }
    val added = state.addStatus as? AddStatus.Added
    val loading = state.addStatus == AddStatus.Checking
    val step = when {
        added != null -> 3
        loading -> 2
        else -> 1
    }

    // The phone page answers for the whole of the TV's quick setup (its code is the first thing on
    // screen, and a phone that scanned it may still send while the remote is used), and on a phone only
    // while it shows its code. It lasts through the loading and All set, for the phone to hear how it went.
    if (!touch || page == WelcomePage.PHONE) PhoneSession(vm, state.phoneSetup, canRestart = added == null && !loading)

    // What the last screen said is not carried to the next.
    LaunchedEffect(page) { vm.clearPlaylistMessages() }

    BackHandler {
        when {
            added != null -> vm.finishWelcome()
            loading -> Unit
            page == WelcomePage.START -> onExit()
            page == WelcomePage.SIGN_IN || page == WelcomePage.LINK -> page = if (touch) WelcomePage.START else WelcomePage.CHOOSE
            else -> page = WelcomePage.START
        }
    }

    Column(Modifier.fillMaxSize().background(Backdrop).overscan()) {
        Header(step)
        Spacer(Modifier.height(if (touch) 14.dp else 10.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                added != null -> AllSet(state, vm, added)
                loading -> Loading(state)
                else -> when (page) {
                    WelcomePage.START ->
                        if (touch) TouchStart(state, vm, draft, onSignIn = { page = WelcomePage.SIGN_IN }, onLink = { page = WelcomePage.LINK }, onPhone = { page = WelcomePage.PHONE })
                        else TvStart(state, vm, onRemote = { page = WelcomePage.CHOOSE })
                    WelcomePage.CHOOSE -> TvChoose(state, vm, onSignIn = { page = WelcomePage.SIGN_IN }, onLink = { page = WelcomePage.LINK }, onPhone = { page = WelcomePage.START })
                    WelcomePage.SIGN_IN -> SignInPage(state, vm, draft, onBack = { page = if (touch) WelcomePage.START else WelcomePage.CHOOSE })
                    WelcomePage.LINK -> LinkPage(state, vm, draft, onSignIn = { page = WelcomePage.SIGN_IN }, onBack = { page = if (touch) WelcomePage.START else WelcomePage.CHOOSE })
                    WelcomePage.PHONE -> TouchPhonePage(state, onBack = { page = WelcomePage.START }, onNewCode = vm::startPhoneSetup)
                }
            }
        }
        if (!touch) {
            Spacer(Modifier.height(8.dp))
            TvKeyHint(
                when {
                    added != null -> "OK or Back: watch now"
                    loading -> "TV starts by itself once your channels have loaded"
                    page == WelcomePage.START -> "◀ ▶: move  ·  OK: choose  ·  Back: leave $AppName"
                    else -> "Arrows: move  ·  OK: choose  ·  Back: go back"
                }
            )
        }
    }
}

/** Where the quick setup is, before the channels load. */
private enum class WelcomePage {
    /** On a TV, the phone's code; on a phone, the paste box with the other ways under it. */
    START,
    /** On a TV, after *Use the remote instead*: a user name and password, or a link? */
    CHOOSE,
    /** The server address, user name and password. */
    SIGN_IN,
    /** A playlist link. */
    LINK,
    /** On a phone or tablet: another phone sends it, by this one's code. */
    PHONE
}

/** The steps counted at the top: add the TV service, its channels load, TV starts. */
private const val STEPS = 3

/**
 * What has been typed or pasted, kept while the channels load: a sign-in that did not work comes back
 * as it was, to correct rather than to type again with a remote.
 */
private class Draft {
    var server by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var showPassword by mutableStateOf(false)
    var link by mutableStateOf("")

    /** What the paste box last found whole (a link or a sign-in), to add with one tap. */
    var pasted by mutableStateOf<Pasted?>(null)
    var pasteProblem by mutableStateOf<String?>(null)

    /** Part of a sign-in a paste filled in, said above the fields, and what they held before, for Undo. */
    var found by mutableStateOf<FoundSignIn?>(null)
    private var before: Triple<String, String, String>? = null

    fun fill(found: FoundSignIn) {
        before = Triple(server, username, password)
        found.server?.let { server = it }
        found.username?.let { username = it }
        found.password?.let { password = it }
        this.found = found
    }

    fun undoFill() {
        before?.let { (s, u, p) ->
            server = s
            username = u
            password = p
        }
        before = null
        found = null
    }
}

/**
 * The phone page's session while it is wanted. A TV turned on before its network was up has no address
 * for the code yet: the code comes by itself once the network does. [canRestart]: nothing is loading or
 * loaded, which a new session would forget.
 */
@Composable
private fun PhoneSession(vm: AppViewModel, setup: PhoneSetup?, canRestart: Boolean) {
    DisposableEffect(Unit) {
        vm.startPhoneSetup()
        onDispose { vm.stopPhoneSetup() }
    }
    val returns = LocalNetworkReturns.current
    val current by rememberUpdatedState(setup)
    val allowed by rememberUpdatedState(canRestart)
    LaunchedEffect(returns) {
        val s = current ?: return@LaunchedEffect
        if (allowed && !s.starting && !s.ended && s.address == null) vm.startPhoneSetup()
    }
}

// ---- the top of every screen ----

/**
 * The name, and how far the setup is: three dots, and "Step 1 of 3" in words. A little smaller on a
 * phone, whose screen is narrow for all of it on one line.
 */
@Composable
private fun Header(step: Int) {
    val touch = LocalTouchUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(FluxAccent),
            contentAlignment = Alignment.Center
        ) {
            Image(
                rememberVectorPainter(Icons.Filled.PlayArrow),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(FluxOnAccent)
            )
        }
        Spacer(Modifier.width(10.dp))
        BasicText(
            AppName,
            modifier = Modifier.weight(1f, fill = false),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = FluxOnSurface, fontSize = if (touch) 20.sp else 24.sp, fontWeight = FontWeight.Bold)
        )
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        StepDots(step, line = if (touch) 18.dp else 28.dp)
        Spacer(Modifier.width(if (touch) 8.dp else 12.dp))
        BasicText(
            "Step $step of $STEPS",
            maxLines = 1,
            softWrap = false,
            style = TextStyle(color = FluxMuted, fontSize = if (touch) 14.sp else 16.sp)
        )
    }
}

/** A dot per step joined by a line, filled up to the step reached; the step reached is larger. */
@Composable
private fun StepDots(step: Int, line: Dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        for (i in 1..STEPS) {
            val reached = i <= step
            Box(
                Modifier
                    .size(if (i == step) 16.dp else 12.dp)
                    .clip(CircleShape)
                    .background(if (reached) FluxAccent else Color.Transparent)
                    .border(2.dp, if (reached) FluxAccent else FluxMuted.copy(alpha = 0.6f), CircleShape)
            )
            if (i < STEPS) {
                Box(
                    Modifier
                        .width(line)
                        .height(3.dp)
                        .background(if (i < step) FluxAccent else FluxMuted.copy(alpha = 0.35f))
                )
            }
        }
    }
}

// ---- a TV ----

/**
 * The TV's first screen: the phone's code at once, with the three steps beside it, so that the phone
 * is the whole of the setup, and one button, *Use the remote instead*, which has the focus (or, when
 * the code cannot show, the button that brings it back). The demo is a screen further, beside what a
 * provider sends, so that no one with a provider takes it for a step.
 */
@Composable
private fun TvStart(state: UiState, vm: AppViewModel, onRemote: () -> Unit) {
    val setup = state.phoneSetup
    val address = setup?.address?.takeIf { !setup.ended }
    val needsCode = setup != null && !setup.starting && address == null
    val first = remember { FocusRequester() }
    LaunchedEffect(needsCode) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        PageTitle("Welcome to $AppName")
        Spacer(Modifier.height(4.dp))
        Subtitle("Add your TV service with your phone. It takes about two minutes.")
        Spacer(Modifier.height(18.dp))
        Row(Modifier.widthIn(max = 860.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.width(QR_SIZE), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PhoneCode(setup, Modifier.size(QR_SIZE))
                if (setup != null && address != null && setup.typedAddress != null) {
                    BasicText(
                        "No camera? Open ${setup.typedAddress} in the phone's browser, then type the code ${setup.tvCode}.",
                        style = TextStyle(color = FluxMuted, fontSize = 14.sp)
                    )
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    setup == null || setup.starting -> BodyText("Preparing the code…")
                    setup.ended -> {
                        BodyText("This code has stopped working, for safety. Show a new one, then scan it.")
                        FluxButton("Show a new code", focusRequester = first, icon = rememberVectorPainter(Icons.Filled.Refresh)) {
                            vm.startPhoneSetup()
                        }
                    }
                    address == null -> {
                        BodyText(
                            "This TV is not connected to a network, so a phone cannot reach it. Connect it to your " +
                                "Wi-Fi or a network cable: the code shows here by itself once it is connected."
                        )
                        FluxButton("Try again", focusRequester = first, icon = rememberVectorPainter(Icons.Filled.Refresh)) {
                            vm.startPhoneSetup()
                        }
                    }
                    else -> {
                        StepLine(1, "Scan the code with your phone's camera.")
                        StepLine(2, "Paste what your provider sent you, or type it.")
                        StepLine(3, "Press Send to TV. Your channels start here.")
                        BasicText(
                            "Your phone must be on the same Wi-Fi as this TV  ·  ${setup.tvName}, code ${setup.tvCode}",
                            style = TextStyle(color = FluxMuted, fontSize = 16.sp)
                        )
                        if (state.addStatus is AddStatus.Failed) Failure(state) else Waiting("Waiting for your phone…")
                    }
                }
                Spacer(Modifier.height(2.dp))
                FluxButton(
                    "Use the remote instead",
                    focusRequester = if (needsCode) null else first,
                    icon = rememberVectorPainter(Icons.Filled.Edit),
                    onClick = onRemote
                )
            }
        }
    }
}

/**
 * After *Use the remote instead*: the two things a provider sends, as large cards, the sign-in first (it
 * brings films and series too, and is less to type than most links), and the demo for whoever has no
 * provider yet. A file, a name and the rest are in Settings, one button away.
 */
@Composable
private fun TvChoose(state: UiState, vm: AppViewModel, onSignIn: () -> Unit, onLink: () -> Unit, onPhone: () -> Unit) {
    // The demo has no form of its own, so its add is answered here: a failure is said under the
    // cards, and OK waits on the demo card to try again. Anything else keeps its own place —
    // loading and All set take the whole screen, a refused sign-in or link comes back in its form.
    val choose = chooseState(state.addStatus)
    val first = remember { FocusRequester() }
    val demo = remember { FocusRequester() }
    LaunchedEffect(choose) {
        runCatching {
            if (choose is ChooseState.Failed) demo.requestFocus() else first.requestFocus()
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PageTitle("What did your provider send you?")
        Spacer(Modifier.height(4.dp))
        Subtitle("You will type it with the remote.")
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.widthIn(max = 860.dp).fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            val card = Modifier.weight(1f).fillMaxHeight()
            ChoiceCard(
                painterResource(R.drawable.ic_key),
                "A user name and password",
                "Brings live TV, films and series.",
                sample = "server · user · pass",
                modifier = card,
                focusRequester = first,
                onClick = onSignIn
            )
            ChoiceCard(
                painterResource(R.drawable.ic_link),
                "A link",
                "Brings live TV.",
                sample = "http://…/list.m3u",
                modifier = card,
                onClick = onLink
            )
            ChoiceCard(
                rememberVectorPainter(Icons.Filled.PlayArrow),
                "No provider yet",
                "Free test channels, to see how $AppName works.",
                sample = null,
                modifier = card.then(if (choose is ChooseState.Failed) Modifier.focusRequester(demo) else Modifier)
            ) { addDemo(vm) }
        }
        if (choose is ChooseState.Failed) {
            Spacer(Modifier.height(16.dp))
            Failure(state)
        }
        Spacer(Modifier.height(20.dp))
        ButtonRow(spacing = 14.dp) {
            FluxButton("Use my phone instead", icon = painterResource(R.drawable.ic_qr_code), onClick = onPhone)
            FluxButton("More options in Settings", icon = rememberVectorPainter(Icons.Filled.Settings)) {
                vm.openSettingsFromWelcome()
            }
        }
    }
}

/** One way to add, as a card: filled with the accent, and outlined, while it has the focus. [sample]: what it looks like in a provider's message. */
@Composable
private fun ChoiceCard(
    icon: Painter,
    title: String,
    text: String,
    sample: String?,
    modifier: Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val ink = if (focused) FluxOnAccent else FluxOnSurface
    Column(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (focused) FluxAccent else FluxSurfaceVariant)
            .border(3.dp, if (focused) FluxFocus else Color.Transparent, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconTile(icon, size = 46.dp, iconSize = 26.dp, onAccent = focused)
        BasicText(title, style = TextStyle(color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold))
        BasicText(text, style = TextStyle(color = if (focused) FluxOnAccent else FluxMuted, fontSize = 17.sp))
        if (sample != null) {
            Spacer(Modifier.weight(1f))
            BasicText(
                sample,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (focused) FluxOnAccent.copy(alpha = 0.12f) else SampleBackground)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = if (focused) FluxOnAccent else FluxMuted, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
            )
        }
    }
}

// ---- a phone or tablet ----

/**
 * A phone's first screen: the paste box first and largest, as copying the provider's message is what a
 * phone does best; what it found, with Add; and under them, typing either, another phone, and the demo.
 */
@Composable
private fun TouchStart(
    state: UiState,
    vm: AppViewModel,
    draft: Draft,
    onSignIn: () -> Unit,
    onLink: () -> Unit,
    onPhone: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val paste: () -> Unit = {
        val text = clipboard.getText()?.text.orEmpty()
        vm.clearPlaylistMessages()
        draft.pasted = null
        draft.pasteProblem = null
        when (val pasted = Pasted.read(text)) {
            null -> draft.pasteProblem =
                if (text.isBlank()) "Nothing to paste. Copy your provider's message first, then tap the box again."
                else "No link, server address, user name or password in what you copied. Copy your provider's whole message, then tap the box again."
            // Part of a sign-in: the rest is typed, beside what was found.
            is Pasted.Partial -> {
                draft.fill(pasted.found)
                onSignIn()
            }
            else -> draft.pasted = pasted
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PageTitle("Welcome to $AppName")
            Subtitle("Add your TV service. It takes about two minutes.")
        }
        PasteCard(onClick = paste)
        draft.pasteProblem?.let { PasteProblem(it) }
        draft.pasted?.let { pasted ->
            FoundCard(pasted) {
                when (pasted) {
                    is Pasted.Link -> vm.addTypedPlaylist(pasted.link, "", "url")
                    is Pasted.SignIn -> vm.addTypedPlaylist(pasted.login.link(), "", "url")
                    is Pasted.Partial -> Unit
                }
            }
        }
        Failure(state)
        OrTypeThem()
        OptionRow(painterResource(R.drawable.ic_key), "A user name and password", "Live TV, films and series", onSignIn)
        OptionRow(painterResource(R.drawable.ic_link), "A playlist link", "Live TV", onLink)
        OptionRow(painterResource(R.drawable.ic_qr_code), "Send it from another phone", "Scan this phone's code with it", onPhone)
        Column {
            DemoButton(vm)
            QuietButton("More options in Settings", rememberVectorPainter(Icons.Filled.Settings)) { vm.openSettingsFromWelcome() }
        }
    }
}

/** The paste box: the one thing a phone's first screen is for, so filled with the accent. */
@Composable
private fun PasteCard(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .background(FluxAccent)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(painterResource(R.drawable.ic_paste), size = 52.dp, iconSize = 28.dp, onAccent = true)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                "Paste what your provider sent",
                style = TextStyle(color = FluxOnAccent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                "Copy their whole message, or just the link, then tap here.",
                style = TextStyle(color = FluxOnAccent, fontSize = 15.sp)
            )
        }
    }
}

/**
 * What the paste box found whole, with what it brings and the one button that adds it. Nothing is
 * added before that button: it shows what will be.
 */
@Composable
private fun FoundCard(pasted: Pasted, onAdd: () -> Unit) {
    val login = when (pasted) {
        is Pasted.SignIn -> pasted.login
        is Pasted.Link -> if (pasted.account) XtreamLogin.fromLink(pasted.link) else null
        is Pasted.Partial -> null
    }
    val title = if (login != null) "Found your provider's sign-in" else "Found a playlist link"
    val detail = when {
        login != null -> "${login.serverLabel}  ·  ${login.username}"
        pasted is Pasted.Link -> pasted.link.toHttpUrlOrNull()?.host ?: pasted.link
        else -> ""
    }
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FluxSurface)
            .border(2.dp, FluxAccent.copy(alpha = 0.6f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(painterResource(if (login != null) R.drawable.ic_key else R.drawable.ic_link), size = 46.dp, iconSize = 24.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(title, style = TextStyle(color = FluxOnSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold))
                BasicText(detail, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = FluxMuted, fontSize = 15.sp))
                BasicText(
                    if (login != null) "Brings live TV, films and series" else "Brings live TV",
                    style = TextStyle(color = FluxAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
        FluxButton(
            "Add and start watching",
            modifier = Modifier.fillMaxWidth(),
            icon = rememberVectorPainter(Icons.Filled.PlayArrow),
            primary = true,
            onClick = onAdd
        )
    }
}

/** Another way to add, as a row the width of the screen. */
@Composable
private fun OptionRow(icon: Painter, title: String, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .background(FluxSurface)
            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(icon, size = 42.dp, iconSize = 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, style = TextStyle(color = FluxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold))
            BasicText(text, style = TextStyle(color = FluxMuted, fontSize = 14.sp))
        }
        Image(
            rememberVectorPainter(Icons.AutoMirrored.Filled.KeyboardArrowRight),
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            colorFilter = ColorFilter.tint(FluxMuted)
        )
    }
}

/**
 * Another phone sends it, by this one's code (a tablet, typically, filled in from a phone). The session
 * is [PhoneSession]'s, which lasts while this screen is chosen, through the loading too.
 */
@Composable
private fun TouchPhonePage(state: UiState, onBack: () -> Unit, onNewCode: () -> Unit) {
    val setup = state.phoneSetup
    val address = setup?.address?.takeIf { !setup.ended }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TouchBackButton("Back", onClick = onBack)
        PageTitle("Send it from another phone")
        PhoneCode(setup, Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally))
        when {
            setup == null || setup.starting -> BodyText("Preparing the code…")
            setup.ended -> {
                BodyText("This code has stopped working, for safety. Show a new one, then scan it.")
                FluxButton("Show a new code", icon = rememberVectorPainter(Icons.Filled.Refresh), primary = true, onClick = onNewCode)
            }
            address == null -> {
                BodyText("This device is not connected to a network, so another phone cannot reach it. Connect it to your Wi-Fi.")
                FluxButton("Try again", icon = rememberVectorPainter(Icons.Filled.Refresh), primary = true, onClick = onNewCode)
            }
            else -> {
                StepLine(1, "Scan this code with the other phone's camera.")
                StepLine(2, "Paste what your provider sent, or type it.")
                StepLine(3, "Press Send to Device. The channels start here.")
                BasicText(
                    "Both must be on the same Wi-Fi  ·  ${setup.tvName}, code ${setup.tvCode}",
                    style = TextStyle(color = FluxMuted, fontSize = 15.sp)
                )
                if (state.addStatus is AddStatus.Failed) Failure(state) else Waiting("Waiting for the other phone…")
                BasicText(
                    "No camera? Open ${setup.typedAddress} in its browser, then type the code ${setup.tvCode}.",
                    style = TextStyle(color = FluxMuted, fontSize = 14.sp)
                )
            }
        }
    }
}

// ---- typing it: a TV's remote, or a phone ----

/**
 * The provider's sign-in, typed: its three fields and nothing else (a name for it can be given in
 * Settings later). Back from a sign-in that did not work, the fields are as they were, and with a remote
 * the focus is on Sign in, to try again once corrected.
 */
@Composable
private fun SignInPage(state: UiState, vm: AppViewModel, draft: Draft, onBack: () -> Unit) {
    val touch = LocalTouchUi.current
    val first = remember { FocusRequester() }
    val submit = remember { FocusRequester() }
    val retry = remember { state.addStatus is AddStatus.Failed }
    LaunchedEffect(Unit) { if (!touch) runCatching { (if (retry) submit else first).requestFocus() } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 12.dp)
    ) {
        if (touch) TouchBackButton("Back", onClick = onBack)
        PageTitle("Your provider's sign-in", center = false)
        Subtitle("The server address, user name and password your provider sent you.", center = false)
        draft.found?.let { PastedBanner(it.said, all = it.complete, onUndo = draft::undoFill) }
        SignInFields(
            server = draft.server,
            onServer = { draft.server = it },
            username = draft.username,
            onUsername = { draft.username = it },
            password = draft.password,
            onPassword = { draft.password = it },
            showPassword = draft.showPassword,
            onShowPassword = { draft.showPassword = it },
            focusRequester = first
        )
        Failure(state)
        ButtonRow {
            FluxButton(
                "Sign in",
                focusRequester = submit,
                icon = painterResource(R.drawable.ic_login),
                primary = true
            ) { vm.addSignIn(draft.server, draft.username, draft.password, "") }
        }
    }
}

/**
 * A playlist link, typed (or pasted on a phone, where a paste that holds a sign-in goes to the sign-in,
 * filled in). Only the link: a name, and a file in place of a link, are in Settings.
 */
@Composable
private fun LinkPage(state: UiState, vm: AppViewModel, draft: Draft, onSignIn: () -> Unit, onBack: () -> Unit) {
    val touch = LocalTouchUi.current
    val first = remember { FocusRequester() }
    val submit = remember { FocusRequester() }
    val retry = remember { state.addStatus is AddStatus.Failed }
    LaunchedEffect(Unit) { if (!touch) runCatching { (if (retry) submit else first).requestFocus() } }
    val clipboard = LocalClipboardManager.current
    var problem by remember { mutableStateOf<String?>(null) }
    val paste: () -> Unit = {
        val text = clipboard.getText()?.text.orEmpty()
        problem = null
        when (val pasted = Pasted.read(text)) {
            is Pasted.Link -> draft.link = pasted.link
            is Pasted.SignIn -> {
                draft.fill(FoundSignIn(pasted.login.serverLabel, pasted.login.username, pasted.login.password))
                onSignIn()
            }
            is Pasted.Partial -> {
                draft.fill(pasted.found)
                onSignIn()
            }
            null -> problem = if (text.isBlank()) "Nothing to paste. Copy the link first, then tap Paste." else "No link in what you copied."
        }
    }
    val isLogin = remember(draft.link) { XtreamLogin.fromLink(draft.link) != null }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (touch) 14.dp else 12.dp)
    ) {
        if (touch) TouchBackButton("Back", onClick = onBack)
        PageTitle("Your playlist link", center = false)
        Subtitle("The address your provider sent you, starting with http.", center = false)
        FluxTextField(
            label = "Playlist link",
            value = draft.link,
            onValueChange = {
                draft.link = it
                problem = null
            },
            modifier = Modifier.formWidth(0.9f),
            placeholder = "http://provider.example/list.m3u",
            focusRequester = first,
            keyboardType = KeyboardType.Uri,
            autoCorrect = false,
            icon = painterResource(R.drawable.ic_link),
            trailing = if (touch) {
                { PasteButton(onClick = paste) }
            } else {
                null
            }
        )
        problem?.let { PasteProblem(it) }
        LinkKindHint(isLogin)
        Failure(state)
        ButtonRow {
            FluxButton(
                "Add the link",
                focusRequester = submit,
                icon = rememberVectorPainter(Icons.Filled.Check),
                primary = true
            ) { vm.addTypedPlaylist(draft.link, "", "url") }
        }
    }
}

// ---- step 2 and step 3 ----

/** The channels loading, which is all there is to see meanwhile: TV follows by itself. */
@Composable
private fun Loading(state: UiState) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PageTitle("Loading your channels", center = true)
            Subtitle("A large TV service can take a minute or two. TV starts by itself when they are ready.", center = true)
            Spacer(Modifier.height(4.dp))
            LoadProgressLine(state.loadProgress, fallback = "Checking your TV service…", appearAfterMs = 0)
        }
    }
}

/**
 * All set: what the TV service brought, and TV in a few seconds ([rememberAutoStart], as after the
 * first playlist in Settings), *Watch live TV* to go at once. A login brings films and series too, and
 * goes straight to them from here; with a remote, moving to them stops the count.
 */
@Composable
private fun AllSet(state: UiState, vm: AppViewModel, added: AddStatus.Added) {
    val touch = LocalTouchUi.current
    val saved = state.settings.playlists.firstOrNull { it.id == added.playlistId }
    val login = saved != null && playlistKind(saved) == PlaylistKind.LOGIN
    val watch = remember { FocusRequester() }
    LaunchedEffect(added.playlistId) { if (!touch) runCatching { watch.requestFocus() } }
    val auto = rememberAutoStart(key = added.playlistId, eligible = added.count > 0, onStart = vm::finishWelcome)
    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (touch) 16.dp else 12.dp)
        ) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(Success),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    rememberVectorPainter(Icons.Filled.Check),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    colorFilter = ColorFilter.tint(OnSuccess)
                )
            }
            PageTitle("All set!", center = true)
            Subtitle("Your TV service is ready.", center = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CountTile(
                    painterResource(R.drawable.ic_live_tv),
                    NumberFormat.getIntegerInstance().format(added.count),
                    if (added.count == 1) "Live channel" else "Live channels"
                )
                if (login) {
                    CountTile(painterResource(R.drawable.ic_movies), "Films", "Included")
                    CountTile(painterResource(R.drawable.ic_series), "Series", "Included")
                }
            }
            if (auto.active) {
                Box(Modifier.widthIn(max = 420.dp).fillMaxWidth()) { StartingSoon(remainingMs = auto.remainingMs, remote = false) }
            }
            ButtonRow(spacing = 14.dp) {
                var focused by remember { mutableStateOf(false) }
                FluxButton(
                    if (auto.active) "Watch live TV now" else "Watch live TV",
                    modifier = Modifier.onFocusChanged {
                        // With a remote, moving off it is taking over: TV waits.
                        if (focused && !it.isFocused) auto.stay()
                        focused = it.isFocused
                    },
                    focusRequester = watch,
                    icon = rememberVectorPainter(Icons.Filled.PlayArrow),
                    primary = true
                ) { vm.finishWelcome() }
                if (login && state.libraryAvailable) {
                    FluxButton("Films", icon = painterResource(R.drawable.ic_movies)) { vm.openLibrary(LibraryKind.MOVIES) }
                    FluxButton("Series", icon = painterResource(R.drawable.ic_series)) { vm.openLibrary(LibraryKind.SERIES) }
                }
            }
            BasicText(
                "Favorites, categories and preferences are in Settings, whenever you want them.",
                style = TextStyle(color = FluxMuted, fontSize = 15.sp, textAlign = TextAlign.Center)
            )
        }
    }
    if (touch) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() }
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
    }
}

/** What came with the TV service: its live channels counted, and for a login its films and series. */
@Composable
private fun CountTile(icon: Painter, value: String, label: String) {
    Column(
        Modifier
            .widthIn(min = 120.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(FluxSurface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Image(icon, contentDescription = null, modifier = Modifier.size(26.dp), colorFilter = ColorFilter.tint(FluxAccent))
        BasicText(value, maxLines = 1, style = TextStyle(color = FluxOnSurface, fontSize = 22.sp, fontWeight = FontWeight.Bold))
        BasicText(label, maxLines = 1, style = TextStyle(color = FluxMuted, fontSize = 14.sp))
    }
}

// ---- small pieces ----

/** The QR code a phone scans, on white, or in words why there is none yet. */
@Composable
private fun PhoneCode(setup: PhoneSetup?, modifier: Modifier) {
    val address = setup?.address?.takeIf { !setup.ended }
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(if (address != null) Color.White else FluxSurface),
        contentAlignment = Alignment.Center
    ) {
        if (address != null) {
            QrCode(address, Modifier.fillMaxSize().padding(10.dp))
        } else {
            BasicText(
                when {
                    setup == null || setup.starting -> "Preparing the code…"
                    setup.ended -> "Code stopped"
                    else -> "No network"
                },
                modifier = Modifier.padding(20.dp),
                style = TextStyle(color = FluxMuted, fontSize = 18.sp, textAlign = TextAlign.Center)
            )
        }
    }
}

/** One of the numbered steps beside a code: its number in a circle, then what to do. */
@Composable
private fun StepLine(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(AccentFaint),
            contentAlignment = Alignment.Center
        ) {
            BasicText("$number", style = TextStyle(color = FluxAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(14.dp))
        BasicText(text, style = TextStyle(color = FluxOnSurface, fontSize = 19.sp))
    }
}

/** What the setup waits for, breathing gently, so that it is plain nothing is stuck. */
@Composable
private fun Waiting(text: String) {
    val transition = rememberInfiniteTransition(label = "waiting")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha"
    )
    BasicText(
        text,
        modifier = Modifier.alpha(alpha),
        style = TextStyle(color = FluxAccent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    )
}

/** Why the TV service was not added, in the warning colour and in words, and that nothing changed. */
@Composable
private fun Failure(state: UiState) {
    val failed = state.addStatus as? AddStatus.Failed ?: return
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .formWidth(0.8f)
            .clip(shape)
            .background(FluxSurface)
            .border(2.dp, FluxWarning.copy(alpha = 0.7f), shape)
            .padding(14.dp)
    ) {
        Image(
            rememberVectorPainter(Icons.Filled.Warning),
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            colorFilter = ColorFilter.tint(FluxWarning)
        )
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText("Not added", style = TextStyle(color = FluxWarning, fontSize = 19.sp, fontWeight = FontWeight.Bold))
            BasicText("${failed.message} Nothing was changed.", style = TextStyle(color = FluxOnSurface, fontSize = 17.sp))
        }
    }
}

/**
 * The demo channels on a phone, for someone with no provider yet (and for reviewers): a quiet line at
 * the foot of the first screen. On a TV, a card beside what a provider sends ([TvChoose]).
 */
@Composable
private fun DemoButton(vm: AppViewModel) {
    QuietButton("No provider yet? Try the demo channels", rememberVectorPainter(Icons.Filled.PlayArrow)) { addDemo(vm) }
}

/** The sample playlist (on MotionTV, openly licensed test streams: play/demo-playlist.m3u). */
private fun addDemo(vm: AppViewModel) =
    vm.addTypedPlaylist(BuildConfig.SAMPLE_PLAYLIST_URL, BuildConfig.SAMPLE_PLAYLIST_NAME, "url")

/** A small button in the accent's colour, with no fill, for what is not the way most people go. */
@Composable
private fun QuietButton(text: String, icon: Painter, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(icon, contentDescription = null, modifier = Modifier.size(20.dp), colorFilter = ColorFilter.tint(FluxAccent))
        Spacer(Modifier.width(8.dp))
        BasicText(text, style = TextStyle(color = FluxAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
    }
}

/** An icon on a rounded square of the accent, faint (or of the dark of text, on the accent). */
@Composable
private fun IconTile(icon: Painter, size: Dp, iconSize: Dp, onAccent: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(if (onAccent) FluxOnAccent.copy(alpha = 0.14f) else AccentFaint),
        contentAlignment = Alignment.Center
    ) {
        Image(icon, contentDescription = null, modifier = Modifier.size(iconSize), colorFilter = ColorFilter.tint(if (onAccent) FluxOnAccent else FluxAccent))
    }
}

/** A screen's title: centred on a TV, as a 16:9 screen reads best; at the start on a phone. */
@Composable
private fun PageTitle(text: String, center: Boolean = !LocalTouchUi.current) {
    BasicText(
        text,
        modifier = Modifier.fillMaxWidth(),
        style = TextStyle(
            color = FluxOnSurface,
            fontSize = if (LocalTouchUi.current) 28.sp else 30.sp,
            fontWeight = FontWeight.Bold,
            textAlign = if (center) TextAlign.Center else TextAlign.Start
        )
    )
}

/** The line under a title. */
@Composable
private fun Subtitle(text: String, center: Boolean = !LocalTouchUi.current) {
    BasicText(
        text,
        modifier = Modifier.fillMaxWidth(),
        style = TextStyle(color = FluxMuted, fontSize = 18.sp, textAlign = if (center) TextAlign.Center else TextAlign.Start)
    )
}

@Composable
private fun BodyText(text: String) {
    BasicText(text, style = TextStyle(color = FluxOnSurface, fontSize = 19.sp))
}

/** The size of the TV's code: large enough for a phone across a living room to read quickly. */
private val QR_SIZE = 230.dp

/** The dark of text on the accent, as the theme's onPrimary. */

/** The background of an icon in the accent: the accent, faint. */
private val AccentFaint = FluxAccent.copy(alpha = 0.16f)

/** Where an example of what a provider sends is written, darker than the card it is on. */
private val SampleBackground = Color(0xFF0B1118)

/** All set's tick: the green that says done, in every culture's traffic lights. */
private val Success = Color(0xFF4ADE80)
private val OnSuccess = Color(0xFF04210F)

/** The quick setup's background: a deep blue, darkening to black at the foot. */
private val Backdrop = Brush.verticalGradient(listOf(Color(0xFF0E1928), Color(0xFF03060A)))
