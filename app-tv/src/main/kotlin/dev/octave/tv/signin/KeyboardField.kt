package dev.octave.tv.signin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import java.text.BreakIterator

// A field 760 by 88, in canvas pixels, as the frames draw it.
internal val FIELD_WIDTH = 760.tvDp
internal val FIELD_HEIGHT = 88.tvDp
private val FIELD_CORNER = OctaveCorners.poster
private val FIELD_PADDING = 28.tvDp

// The field's words: 32 canvas pixels, between the body and the lead.
internal val FIELD_TEXT = OctaveType.body.copy(fontSize = 16.sp)
private val SELECT_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

// The system keyboard's own two cursor keys arrive as the remote's Left and Right, which Compose leaves a field by.
internal val CURSOR_KEYS = setOf(Key.DirectionLeft, Key.DirectionRight)

// The height at 1080p of the panel Gboard for Android TV floats on the screen. That keyboard covers the whole window
// with a transparent one and draws its panel inside it, so Android reports no keyboard height at all; measured at
// 482 px on the emulator run of Android 16 with Gboard for Android TV 175783352.
// shortcut: a floating keyboard of another size leaves the hint behind it, upgrade when a keyboard that reports no
// height stops drawing this panel.
private const val FLOATING_KEYBOARD_HEIGHT = 482

// The system keyboard asks to sit at the start, under the column, rather than in the middle of the screen.
private const val KEYBOARD_AT_START = "horizontalAlignment=left"

// What the keyboard opens as for a profile's name, its own action key `action`.
internal fun nameKeyboard(action: ImeAction) = KeyboardOptions(
    capitalization = KeyboardCapitalization.Words,
    autoCorrectEnabled = false,
    imeAction = action,
)

// One line of text that the system keyboard types into; its action key closes the keyboard, then does `onAction`.
// Focus alone doesn't open the keyboard; the first Select does, unless it `opensWithFocus` the first time it has it.
// Compose connects a field to the keyboard only on focus or a touch, so Select lets it connect on focus, which opens the
// keyboard and gives the phone remote's keyboard a field to type into. Once connected, Compose's own Select reopens a
// closed keyboard and Enter does the action. Back closes the keyboard, as it does on the phones, and leaves focus where
// the viewer was typing.
@Composable
internal fun KeyboardField(
    typed: TextFieldState,
    label: String,
    refusal: String?,
    requester: FocusRequester,
    keyboardOptions: KeyboardOptions,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    opensWithFocus: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardOpen = keyboardHeight() > 0
    var focused by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(opensWithFocus) }
    // The release of a Select pressed elsewhere, which brought focus here, opens nothing.
    var pressed by remember { mutableStateOf(false) }

    fun onKey(event: KeyEvent): Boolean {
        if (keyboardOpen && event.key == Key.Back) {
            if (event.type == KeyEventType.KeyDown) keyboard?.hide()
            return true
        }
        if (keyboardOpen && event.key in CURSOR_KEYS) {
            if (event.type == KeyEventType.KeyDown) typed.moveCursor(forward = event.key == Key.DirectionRight)
            return true
        }
        if (event.key !in SELECT_KEYS || typing) return false
        if (event.type == KeyEventType.KeyUp && pressed) typing = true
        pressed = event.type == KeyEventType.KeyDown
        return true
    }

    BasicTextField(
        state = typed,
        modifier = modifier
            .focusRequester(requester)
            .onFocusChanged {
                // Heard once before the field has ever had focus, too.
                if (focused && !it.isFocused) typing = false
                focused = it.isFocused
            }
            .onPreviewKeyEvent(::onKey)
            // An editable field is named by its hint: Compose gives a field's description to no one.
            .semantics {
                hintText = label
                refusal?.let { error(it) }
            },
        textStyle = FIELD_TEXT.copy(color = OctaveColors.textPrimary),
        keyboardOptions = keyboardOptions.copy(
            platformImeOptions = PlatformImeOptions(privateImeOptions = KEYBOARD_AT_START),
            showKeyboardOnFocus = typing,
        ),
        onKeyboardAction = {
            keyboard?.hide()
            onAction()
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(OctaveColors.focusRing),
        decorator = { inner ->
            Box(Modifier.fieldLook(focused), contentAlignment = Alignment.CenterStart) { inner() }
        },
    )
}

// One letter along, an accent or an emoji counting as part of its letter.
// shortcut: Left goes back in a right-to-left name too, upgrade when Octave is offered in such a language.
private fun TextFieldState.moveCursor(forward: Boolean) {
    val letters = BreakIterator.getCharacterInstance()
    letters.setText(text.toString())
    val to = if (forward) letters.following(selection.end) else letters.preceding(selection.start)
    if (to != BreakIterator.DONE) edit { placeCursorBeforeCharAt(to) }
}

// A field's name, `gap` over it.
@Composable
internal fun FieldLabel(text: String, gap: Dp) {
    OctaveText(text, OctaveType.meta.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(bottom = gap))
}

// How far up the screen the system keyboard reaches, in pixels: the height Android reports, and where it reports none,
// the panel Gboard for Android TV floats over the window while it is up.
@Composable
internal fun keyboardHeight(): Int {
    val density = LocalDensity.current
    val reported = WindowInsets.ime.getBottom(density)
    if (reported > 0) return reported
    if (!WindowInsets.isImeVisible) return 0
    return with(density) { FLOATING_KEYBOARD_HEIGHT.tvDp.roundToPx() }
}

// The control tone, edged in the text tone at 28%: the text tone itself would read as words. An error is said in
// words under the field, never in a colour of its own.
@Composable
internal fun Modifier.fieldLook(focused: Boolean): Modifier {
    val colors = OctaveColors
    val shape = cornerShape(FIELD_CORNER)
    return this
        .width(FIELD_WIDTH)
        .heightIn(min = FIELD_HEIGHT)
        .focusRing(focused, colors.focusRing, corner = FIELD_CORNER)
        .background(colors.surfaceControl, shape)
        .border(2.tvDp, colors.textPrimary.copy(alpha = 0.28f), shape)
        .padding(horizontal = FIELD_PADDING)
}
