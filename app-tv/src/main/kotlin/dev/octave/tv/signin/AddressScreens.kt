package dev.octave.tv.signin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val FIELD_WIDTH = 640.tvDp
private val FIELD_HEIGHT = 88.tvDp
private val FIELD_GAP = 36.tvDp

// The field's words: 32 canvas pixels, between the body and the lead.
private val FIELD_TEXT = OctaveType.body.copy(fontSize = 16.sp)
private val SELECT_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

// "Where is your server?" (screen 01, B1, B2 and B5): the field has focus; Select on it opens the system keyboard,
// whose own action key continues; Down reaches Continue. A refused address is said under the field, which keeps focus.
@Composable
internal fun AddressStep(model: SignInModel, step: Step.Address, opening: FocusRequester) {
    val continueButton = remember { FocusRequester() }
    Panes(
        left = { Question(sharedWords(SharedR.string.sign_in_where_is_server)) },
        right = {
            Column(verticalArrangement = Arrangement.spacedBy(FIELD_GAP)) {
                AddressField(model, problemWords(step.problem), opening, continueButton)
                ButtonStack(FIELD_WIDTH) {
                    SignInButton(
                        sharedWords(SharedR.string.action_continue),
                        continueButton,
                        ButtonLook.Primary,
                        Stacked,
                        onClick = model::submit,
                    )
                }
            }
        },
    )
}

// "Connecting to media.example.com…": the address as typed, and a Continue that can't be pressed.
@Composable
internal fun ConnectingStep(step: Step.Connecting, opening: FocusRequester) {
    Panes(
        left = {
            Question(sharedWords(SharedR.string.sign_in_where_is_server))
            Body(sharedWords(SharedR.string.state_connecting, "address" to step.server.shown), Modifier.announced())
        },
        right = {
            Column(verticalArrangement = Arrangement.spacedBy(FIELD_GAP)) {
                Column {
                    FieldLabel()
                    Box(Modifier.fieldLook(focused = false, refused = false), contentAlignment = Alignment.CenterStart) {
                        OctaveText(step.server.shown, FIELD_TEXT, maxLines = 1)
                    }
                    FieldHint()
                }
                ButtonStack(FIELD_WIDTH) {
                    SignInButton(
                        sharedWords(SharedR.string.state_connecting_short),
                        opening,
                        ButtonLook.Busy,
                        Stacked,
                        onClick = {},
                    )
                }
            }
        },
    )
}

// No answer (screen 01, B4): Try again has focus; Octave asks again every 15 seconds while this shows.
@Composable
internal fun CantReachStep(model: SignInModel, step: Step.CantReach, opening: FocusRequester) {
    val change = remember { FocusRequester() }
    val left = step.secondsLeft
    Panes(
        left = {
            Question(
                sharedWords(
                    SharedR.string.reason_octave_no_answer_title,
                    "serverNamed" to "address",
                    "address" to step.server.shown,
                ),
            )
            Body(sharedWords(SharedR.string.reason_octave_no_answer_body))
            Small(retryWords(left))
        },
        right = {
            ButtonStack {
                SignInButton(
                    sharedWords(SharedR.string.action_try_again),
                    opening,
                    ButtonLook.Primary,
                    Stacked,
                    onClick = model::tryAgain,
                )
                SignInButton(
                    sharedWords(SharedR.string.action_change_address),
                    change,
                    ButtonLook.Secondary,
                    Stacked,
                    onClick = model::useAnotherServer,
                )
            }
        },
    )
}

@Composable
private fun retryWords(secondsLeft: Int): String {
    if (secondsLeft <= 0) return sharedWords(SharedR.string.state_trying_again)
    val wait = sharedWords(SharedR.string.format_wait_seconds, "count" to secondsLeft)
    return sharedWords(SharedR.string.sign_in_retry_in, "wait" to wait)
}

// A plain http address on this device or the home network (screen 01, B5): the warning, Cancel has focus.
@Composable
internal fun PlainWarningStep(model: SignInModel, step: Step.PlainWarning, opening: FocusRequester) {
    val carryOn = remember { FocusRequester() }
    Panes(
        left = {
            Question(sharedWords(SharedR.string.sign_in_plain_http_title))
            Body(sharedWords(SharedR.string.sign_in_plain_http_body_tv))
            Small(step.server.shown)
        },
        right = {
            ButtonStack {
                SignInButton(
                    sharedWords(SharedR.string.action_cancel),
                    opening,
                    ButtonLook.Primary,
                    Stacked,
                    onClick = model::useAnotherServer,
                )
                SignInButton(
                    sharedWords(SharedR.string.sign_in_plain_http_continue),
                    carryOn,
                    ButtonLook.Secondary,
                    Stacked,
                    onClick = model::continuePlain,
                )
            }
        },
    )
}

@Composable
private fun problemWords(problem: AddressProblem?): String? = when (problem) {
    null -> null
    AddressProblem.Invalid -> sharedWords(SharedR.string.sign_in_address_invalid)
    AddressProblem.PlainHttpRefused -> sharedWords(SharedR.string.sign_in_plain_http_refused)
    is AddressProblem.NotOctave -> listOf(
        sharedWords(SharedR.string.sign_in_not_octave_server, "address" to problem.shown),
        sharedWords(SharedR.string.sign_in_not_octave_server_hint),
    ).joinToString(" ")
}

@Composable
private fun AddressField(
    model: SignInModel,
    refusal: String?,
    requester: FocusRequester,
    continueButton: FocusRequester,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val label = sharedWords(SharedR.string.sign_in_address_label)

    // Focus alone doesn't open the keyboard; the first Select does. Compose connects a field to the keyboard only on
    // focus or a touch, so Select lets it connect on focus, which opens the keyboard and gives the phone remote's
    // keyboard a field to type into. Once connected, Compose's own Select reopens a closed keyboard and Enter continues.
    fun onKey(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) return continueButton.requestFocus()
        if (event.key !in SELECT_KEYS || typing) return false
        if (event.type == KeyEventType.KeyUp) typing = true
        return true
    }

    Column {
        FieldLabel()
        BasicTextField(
            state = model.typed,
            modifier = Modifier
                .focusRequester(requester)
                .onFocusChanged {
                    focused = it.isFocused
                    if (!it.isFocused) typing = false
                }
                .onPreviewKeyEvent(::onKey)
                // An editable field is named by its hint: Compose gives a field's description to no one.
                .semantics {
                    hintText = label
                    refusal?.let { error(it) }
                },
            textStyle = FIELD_TEXT.copy(color = OctaveColors.textPrimary),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
                showKeyboardOnFocus = typing,
            ),
            onKeyboardAction = {
                keyboard?.hide()
                model.submit()
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(OctaveColors.focusRing),
            decorator = { inner ->
                Box(Modifier.fieldLook(focused, refused = refusal != null), contentAlignment = Alignment.CenterStart) { inner() }
            },
        )
        if (refusal == null) {
            FieldHint()
            return@Column
        }
        Refusal(refusal, Modifier.padding(top = 12.tvDp).width(FIELD_WIDTH))
    }
}

@Composable
private fun FieldHint() {
    OctaveText(
        sharedWords(SharedR.string.sign_in_address_hint),
        OctaveType.meta,
        Modifier.padding(top = 12.tvDp).width(FIELD_WIDTH),
        color = OctaveColors.textSecondary,
    )
}

@Composable
private fun FieldLabel() {
    OctaveText(
        sharedWords(SharedR.string.sign_in_address_label),
        OctaveType.meta.copy(fontWeight = FontWeight.SemiBold),
        Modifier.padding(bottom = 12.tvDp),
    )
}

@Composable
private fun Modifier.fieldLook(focused: Boolean, refused: Boolean): Modifier {
    val colors = OctaveColors
    val shape = cornerShape(OctaveCorners.small)
    val rule = if (refused) colors.fieldRuleError else colors.fieldRule
    return this
        .width(FIELD_WIDTH)
        .heightIn(min = FIELD_HEIGHT)
        .focusRing(focused, colors.focusRing)
        .background(colors.fieldFill, shape)
        .border(2.tvDp, rule, shape)
        .padding(horizontal = Tokens.sysSpaceM.tvDp)
}
