package dev.octave.tv.who

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.Wordmark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Who's watching? with the person signed in on this TV:
// every start after the first approval opens here, even with one person, and shows nothing of their library until
// they are chosen. Their tile has focus; Select opens their Home. Back is the system's: it leaves Octave.
// shortcut: one person, named "This account", with no Options, menu or Add a person beside them: jellyscale names no
// account and gives no stable id, so the TV can't name a person or hold a second one apart. Build the rest of screen
// 09 once it does.
@Composable
internal fun PersonHere(onChoose: () -> Unit) {
    val tile = remember { FocusRequester() }
    val openGate = rememberOpenGate()
    LaunchedEffect(Unit) {
        tile.requestFocus()
        withFrameNanos {}
        openGate()
    }
    val large = isLargeText()
    Box(Modifier.fillMaxSize().background(OctaveColors.ground)) {
        Wordmark()
        // The rhythm of Who's watching? with nobody: the heading, `l`, the tile, `s`, its name, `xl`, the line.
        Column(
            Modifier
                .fillMaxSize()
                .padding(
                    start = Tokens.sysSpaceInsetX.tvDp,
                    end = Tokens.sysSpaceInsetX.tvDp,
                    top = Tokens.sysSpaceInsetY.tvDp + WORDMARK_HEIGHT +
                        if (large) Tokens.sysSpaceL.tvDp else Tokens.sysSpace2xl.tvDp,
                ),
        ) {
            OctaveText(
                sharedWords(SharedR.string.who_title),
                OctaveType.title,
                Modifier.semantics { heading() },
                OctaveColors.textDisplay,
            )
            Spacer(Modifier.height(Tokens.sysSpaceL.tvDp))
            Person(tile, if (large) LARGE_TILE else TILE, onChoose)
            Spacer(Modifier.height(Tokens.sysSpaceXl.tvDp))
            OctaveText(
                sharedWords(SharedR.string.who_no_lock),
                OctaveType.body,
                Modifier.widthIn(max = LINES_MEASURE),
                OctaveColors.textSecondary,
            )
        }
    }
}

// The person's tile (components, Person plate): the raised square, then their name centered beneath. No account name
// is given, so the square holds the account icon, as the account button does, never an invented initial. Focus is the
// ring on the square.
@Composable
private fun Person(requester: FocusRequester, size: DpSize, onChoose: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val name = sharedWords(SharedR.string.who_this_account)
    val select = remember(onChoose) { SelectPress(onChoose) }
    val colors = OctaveColors
    // The tile stands its lifted ring's reach inside the safe edge it starts on, so the lifted square and its
    // whole ring stay inside it.
    val tileRoom = liftedRingReach(with(LocalDensity.current) { size.width.roundToPx() }, PICTURE_LIFT).tvDp
    // The tile and its name are one control, read as its name; the ring goes round the square.
    Column(
        Modifier
            .offset(x = tileRoom)
            .width(size.width)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event -> select.key(event.nativeKeyEvent) }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onChoose)
            .clearAndSetSemantics {
                contentDescription = name
                role = Role.Button
                onClick { onChoose(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        Box(
            Modifier
                .size(size)
                .testTag("card-picture")
                .focusLift(focused, PICTURE_LIFT)
                .focusRing(focused, colors.focusRing, OctaveCorners.large)
                .background(colors.surfaceRaised, cornerShape(OctaveCorners.large)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(SharedR.drawable.ic_account, minOf(size.width, size.height) / 3, colors.textPrimary)
        }
        OctaveText(name, OctaveType.subheading.copy(textAlign = TextAlign.Center), color = colors.textPrimary)
    }
}

// The remote's Select on the person: a press chooses them as Select comes up. Holding Select is the press that opens a
// name's menu, which this TV doesn't have yet, so a hold chooses nothing, the rest of the hold included; it must never
// open anyone's Home.
private class SelectPress(private val onChoose: () -> Unit) {
    private var down = false
    private var held = false

    // Answers whether the key was Select, which the tile always takes.
    fun key(event: AndroidKeyEvent): Boolean {
        if (event.keyCode !in SELECT_KEYS) return false
        if (event.action == AndroidKeyEvent.ACTION_UP) return up()
        if (event.repeatCount == 0) {
            down = true
            held = false
            return true
        }
        held = true
        return true
    }

    private fun up(): Boolean {
        val pressed = down && !held
        down = false
        held = false
        if (pressed) onChoose()
        return true
    }
}

private val SELECT_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
)
