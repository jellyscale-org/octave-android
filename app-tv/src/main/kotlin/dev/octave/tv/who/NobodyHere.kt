package dev.octave.tv.who

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.NoteInPlace
import dev.octave.tv.signin.RememberedServer
import dev.octave.tv.signin.Wordmark
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// What Who's watching? with nobody says above Add a person: that the viewer just signed out, or that a build which
// can't keep a sign-in has restarted (the TV's sign-in, SI5).
internal enum class NobodyNotice { SignedOut, Restarted }

// Who's watching? with nobody signed in (screen 09, N1 to N10; the TV's shared screens, W5, W6 and W9), for the server
// this TV keeps: Add a person alone, focused, opening the code screen. With no server kept there is nobody to add yet,
// so `onNoServer` opens the address step. Back is the system's: this is the first screen, and it leaves Octave (N9).
@Composable
internal fun NobodyHere(notice: NobodyNotice?, onAddPerson: () -> Unit, onNoServer: () -> Unit) {
    val context = LocalContext.current
    val noServer by rememberUpdatedState(onNoServer)
    var address by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val kept = RememberedServer.of(context).read()?.let(::keptAddress)
        if (kept == null) noServer() else address = kept
    }
    Box(Modifier.fillMaxSize().background(OctaveColors.ground)) {
        Wordmark()
        val shown = address ?: return@Box
        Nobody(shown, notice, onAddPerson)
    }
}

// The kept address as the sign-in screens show it, or null where the address rules would now refuse it.
private fun keptAddress(kept: String): String? = when (val parsed = ServerAddress.parse(kept)) {
    is ParsedAddress.Ready -> shownAddress(parsed.address)
    is ParsedAddress.NeedsWarning -> shownAddress(parsed.address)
    ParsedAddress.PublicPlainHttp, ParsedAddress.Invalid -> null
}

// The rhythm of W2a: the wordmark, `2xl`, the heading, `l`, any notice and `l`, the tile, `s`, its name, `xl`, the
// lines. jellyscale gives no server name, so the next line is always the unnamed one, with the address beneath.
@Composable
private fun Nobody(address: String, notice: NobodyNotice?, onAddPerson: () -> Unit) {
    val tile = remember { FocusRequester() }
    val openGate = rememberOpenGate()
    LaunchedEffect(Unit) {
        tile.requestFocus()
        withFrameNanos {}
        openGate()
    }
    val nobody = stringResource(R.string.who_nobody)
    val next = stringResource(R.string.who_nobody_next_unnamed)
    val large = isLargeText()
    Column(
        Modifier
            .fillMaxSize()
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp,
                top = Tokens.sysSpaceInsetY.tvDp + WORDMARK_HEIGHT + if (large) Tokens.sysSpaceL.tvDp else Tokens.sysSpace2xl.tvDp,
            ),
    ) {
        OctaveText(
            sharedWords(SharedR.string.who_title),
            OctaveType.title,
            Modifier.semantics { heading() },
            OctaveColors.textDisplay,
        )
        notice?.let {
            Spacer(Modifier.height(Tokens.sysSpaceL.tvDp))
            Notice(it)
        }
        Spacer(Modifier.height(Tokens.sysSpaceL.tvDp))
        AddPerson(tile, if (large) LARGE_TILE else TILE, "$nobody $next $address", onAddPerson)
        Spacer(Modifier.height(Tokens.sysSpaceXl.tvDp))
        // Read with Add a person as focus lands; they take no focus at any size (N2).
        Column(
            Modifier.widthIn(max = LINES_MEASURE),
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
        ) {
            OctaveText(nobody, OctaveType.body, color = OctaveColors.textSecondary)
            OctaveText(next, OctaveType.body, color = OctaveColors.textSecondary)
            OctaveText(address, OctaveType.meta, color = OctaveColors.textSecondary)
        }
    }
}

@Composable
private fun Notice(notice: NobodyNotice) {
    val modifier = Modifier.widthIn(max = LINES_MEASURE)
    when (notice) {
        // The TV shows the title only: it has no sign-in page that may still remember anyone (screen 09, Words).
        NobodyNotice.SignedOut ->
            NoteInPlace(sharedWords(SharedR.string.sign_in_signed_out_title), null, LiveRegionMode.Polite, modifier)
        NobodyNotice.Restarted -> NoteInPlace(
            sharedWords(SharedR.string.sign_in_restart_title),
            sharedWords(SharedR.string.sign_in_restart_body),
            LiveRegionMode.Polite,
            modifier,
        )
    }
}

// Add a person (components, Person plate): the square outlined, a plus in it, its name centered beneath. Focus is the
// ring on the square, as on a card. `described` is read after its name.
@Composable
private fun AddPerson(requester: FocusRequester, size: DpSize, described: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val name = sharedWords(SharedR.string.who_add_person)
    val colors = OctaveColors
    // The tile and its name are one control, read as one; the ring goes round the square.
    Column(
        Modifier
            .width(size.width)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = name
                stateDescription = described
                role = Role.Button
                onClick { onClick(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        Box(
            Modifier
                .size(size)
                .focusRing(focused, colors.focusRing, OctaveCorners.large)
                .border(EDGE, colors.lineStrong, cornerShape(OctaveCorners.large))
                .drawBehind {
                    val arm = minOf(this.size.width, this.size.height) / 6
                    val stroke = PLUS_STROKE.toPx()
                    val middle = center
                    drawLine(colors.textPrimary, middle - Offset(arm, 0f), middle + Offset(arm, 0f), stroke, StrokeCap.Round)
                    drawLine(colors.textPrimary, middle - Offset(0f, arm), middle + Offset(0f, arm), stroke, StrokeCap.Round)
                },
        )
        OctaveText(name, OctaveType.subheading.copy(textAlign = TextAlign.Center), color = colors.textPrimary)
    }
}

internal val WORDMARK_HEIGHT = 40.tvDp

// A person's square, at the size this screen has always drawn it: the grid's poster width is not its measure.
private val TILE_WIDTH = 240.tvDp
internal val TILE = DpSize(TILE_WIDTH, TILE_WIDTH)

// At large text a tile is wider and lower, a quarter of the row, so its name and the lines under it stay whole: the
// picture gives way before words (screen 09, Accessibility).
internal val LARGE_TILE = DpSize(400.tvDp, 120.tvDp)
private val EDGE = 2.tvDp
private val PLUS_STROKE = 4.tvDp
internal val LINES_MEASURE = 780.tvDp
