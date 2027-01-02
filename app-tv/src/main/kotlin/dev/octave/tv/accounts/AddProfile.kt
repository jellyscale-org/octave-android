package dev.octave.tv.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import dev.octave.session.SignedInServer
import dev.octave.tv.LocalKeyGate
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.shownPlainly
import dev.octave.tv.signin.BackBehindGate
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.FIELD_HEIGHT
import dev.octave.tv.signin.FIELD_WIDTH
import dev.octave.tv.signin.FieldLabel
import dev.octave.tv.signin.Ground
import dev.octave.tv.signin.KeyboardField
import dev.octave.tv.signin.LARGE_TEXT_TOP
import dev.octave.tv.signin.LINE_GAP
import dev.octave.tv.signin.Question
import dev.octave.tv.signin.Refusal
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.signin.keyboardHeight
import dev.octave.tv.signin.nameKeyboard
import dev.octave.tv.title.DIM
import dev.octave.tv.title.MENU_PADDING
import dev.octave.tv.title.MENU_ROW_GAP
import dev.octave.tv.title.MenuPanel
import dev.octave.tv.title.MenuRow
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The places the approved frame draws, in canvas pixels, where no token holds them.
private val FURTHER_IN = 32.tvDp
private val BODY_WIDTH = 1000.tvDp
private val LABEL_ABOVE = 28.tvDp
private val FIELD_ABOVE = Tokens.sysSpaceXs.tvDp
private val APART = Tokens.sysSpaceM.tvDp
private val MENU_WIDTH = 560.tvDp

// How far adding a profile has got on Who's watching?.
internal sealed interface AddingProfile {
    // With several accounts, the menu that asks which one it is for.
    data object WhichAccount : AddingProfile

    data class Name(val profile: NewProfile) : AddingProfile
}

// What came of the last press of Add.
private sealed interface AddStep {
    data object Typing : AddStep

    data object Asking : AddStep

    data class Refused(val name: RefusedName) : AddStep
}

// Add a profile, full screen: its name, focused with the keyboard up, then Add and Cancel. A refused name stays in the
// field, with the reason under it. `onAdded` opens the profile, this screen staying as it is meanwhile.
@Composable
internal fun AddProfile(profile: NewProfile, onAdded: (AccountProfile) -> Unit, onLeave: () -> Unit) {
    val typed = remember { TextFieldState() }
    val field = remember { FocusRequester() }
    val addButton = remember { FocusRequester() }
    val cancelButton = remember { FocusRequester() }
    var step by remember { mutableStateOf<AddStep>(AddStep.Typing) }
    val scope = rememberCoroutineScope()
    val openGate = rememberOpenGate()
    LaunchedEffect(Unit) {
        field.requestFocus()
        withFrameNanos {}
        openGate()
    }
    BackBehindGate(LocalKeyGate.current) {
        onLeave()
        true
    }

    fun add() {
        if (step == AddStep.Asking) return
        val name = typed.text.toString()
        step = AddStep.Asking
        scope.launch {
            when (val named = profile.add(name)) {
                is Named.As -> onAdded(named.profile)
                is Named.Refused -> step = AddStep.Refused(RefusedName(name, named.why))
            }
        }
    }

    // Down reaches Add, as does Right once the cursor has come to the name's end. While the keyboard is open, Right is
    // its own cursor key and stays in the name.
    val keyboardOpen = keyboardHeight() > 0
    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val atEnd = typed.selection.end == typed.text.length
        val toAdd = event.key == Key.DirectionDown || event.key == Key.DirectionRight && atEnd && !keyboardOpen
        return toAdd && addButton.requestFocus()
    }

    val label = stringResource(R.string.profile_name)
    val refusal = (step as? AddStep.Refused)?.let { refusalWords(it.name, R.string.profile_add_failed) }
    Ground(Modifier.padding(start = FURTHER_IN), top = LARGE_TEXT_TOP) {
        Question(stringResource(R.string.profile_add))
        OctaveText(
            stringResource(R.string.profile_add_body),
            OctaveType.body,
            Modifier.padding(top = APART, bottom = LABEL_ABOVE).widthIn(max = BODY_WIDTH),
            color = OctaveColors.textSecondary,
        )
        FieldLabel(label, FIELD_ABOVE)
        Row(horizontalArrangement = Arrangement.spacedBy(APART)) {
            Column {
                KeyboardField(
                    typed,
                    label,
                    refusal,
                    field,
                    nameKeyboard(ImeAction.Go),
                    onAction = ::add,
                    modifier = Modifier.onPreviewKeyEvent(::onKey),
                    opensWithFocus = true,
                )
                if (refusal != null) Refusal(refusal, Modifier.padding(top = LINE_GAP).width(FIELD_WIDTH))
            }
            SignInButton(
                stringResource(R.string.profile_add_action),
                addButton,
                if (step == AddStep.Asking) ButtonLook.Busy else ButtonLook.Primary,
                Modifier.heightIn(min = FIELD_HEIGHT),
                roomForLift = false,
                onClick = ::add,
            )
            SignInButton(
                sharedWords(SharedR.string.action_cancel),
                cancelButton,
                ButtonLook.Secondary,
                Modifier.heightIn(min = FIELD_HEIGHT),
                roomForLift = false,
                onClick = onLeave,
            )
        }
    }
}

// Why a name wasn't kept; `otherwise` where nothing more is known.
@Composable
internal fun refusalWords(refused: RefusedName, otherwise: Int): String = when (refused.why) {
    NameRefusal.Empty -> stringResource(R.string.profile_name_empty)
    NameRefusal.Taken -> stringResource(R.string.profile_name_taken, shownPlainly(refused.typed))
    NameRefusal.TooMany -> stringResource(R.string.profile_too_many)
    NameRefusal.Other -> stringResource(otherwise)
}

// Which account the new profile is for, by the label of each, in a menu hung by `disc`, Add a profile's. Presses wait
// until its first row has focus; focus then stays in it while it `isOpen`.
@Composable
internal fun WhichAccountMenu(
    disc: Rect,
    labels: Map<SignedInServer, AccountLabel>,
    isOpen: () -> Boolean,
    onChoose: (SignedInServer) -> Unit,
    onClose: () -> Unit,
) {
    val accounts = labels.keys.toList()
    val rows = remember(accounts) { accounts.map { FocusRequester() } }
    val openGate = rememberOpenGate()
    LaunchedEffect(accounts) {
        try {
            withFrameNanos {}
            rows.first().requestFocus()
        } finally {
            openGate()
        }
    }
    BackBehindGate(LocalKeyGate.current) {
        onClose()
        true
    }
    Box(Modifier.fillMaxSize().background(DIM).clearAndSetSemantics {})
    MenuPanel(
        insideTheSafeArea(disc),
        Offset.Zero,
        MENU_WIDTH,
        stringResource(R.string.profile_add),
        PaddingValues(MENU_PADDING),
        arrangement = Arrangement.spacedBy(MENU_ROW_GAP),
        holdsFocus = isOpen,
    ) {
        accounts.forEachIndexed { index, account ->
            val label = labels.getValue(account).whole
            MenuRow(rows[index], label, onFocused = {}, onClick = { onChoose(account) }) {
                OctaveText(label, OctaveType.body)
            }
        }
    }
}

// A menu starts where its button does: moved left where the menu would pass the safe area's right edge.
@Composable
private fun insideTheSafeArea(button: Rect): Rect {
    val screen = LocalWindowInfo.current.containerSize.width
    val furthest = with(LocalDensity.current) { screen - (MENU_WIDTH + Tokens.sysSpaceInsetX.tvDp).toPx() }
    return button.copy(left = button.left.coerceAtMost(furthest))
}
