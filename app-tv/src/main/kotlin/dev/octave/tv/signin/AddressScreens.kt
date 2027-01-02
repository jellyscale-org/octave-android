package dev.octave.tv.signin

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import kotlin.math.roundToInt

// The sizes the approved TV sign-in frame draws, in canvas pixels, where no token holds them: one column from
// x 120, its question 286 down the canvas, and a field 760 by 88.
internal val COLUMN_LEFT = (Tokens.sysSpaceInsetX + Tokens.sysSpaceM).tvDp
private val COLUMN_TOP = 286.tvDp

// At larger text the column starts higher, as the approved TV reflow boards do, so the ring round the last button
// still clears the safe foot.
private val LARGE_TEXT_TOP = Tokens.sysSpace2xl.tvDp
private val COLUMN_WIDTH = 900.tvDp
private val FIELD_WIDTH = 760.tvDp
private val FIELD_HEIGHT = 88.tvDp
private val FIELD_CORNER = OctaveCorners.poster
private val FIELD_PADDING = 28.tvDp
private val LABEL_GAP = 56.tvDp
private val LINE_GAP = 16.tvDp
internal val BUTTON_GAP = 48.tvDp
internal val BUTTONS_APART = 32.tvDp
internal val BUTTON_MIN_WIDTH = 300.tvDp

// The room a lifted pill's ring needs past its edge, measured for the narrowest pill and a step up for larger text.
private val RING_ROOM = Tokens.sysSpaceS.tvDp + liftedRingReach(BUTTON_MIN_WIDTH, BUTTON_LIFT).tvDp

// The alert icon above a warning: 64 canvas pixels, as the error frames draw it.
internal val ALERT_SIZE = 64.tvDp

// An untrusted address as words: at most this many characters, then an ellipsis, so a long one can never run a
// sentence round the screen and push what can be pressed out of the safe area.
private const val ADDRESS_WORDS = 40

// While the system keyboard is open, the page rises so the hint under the field sits this many canvas pixels above
// the keyboard's top edge, as the frames draw it.
private const val HINT_ABOVE_KEYBOARD = 24

// The height at 1080p of the panel Gboard for Android TV floats on the screen. That keyboard covers the whole window
// with a transparent one and draws its panel inside it, so Android reports no keyboard height at all; measured at
// 482 px on the emulator run of Android 16 with Gboard for Android TV 175783352.
// shortcut: a floating keyboard of another size leaves the hint behind it, upgrade when a keyboard that reports no
// height stops drawing this panel.
private const val FLOATING_KEYBOARD_HEIGHT = 482

// The system keyboard asks to sit at the start, under the column, rather than in the middle of the screen.
private const val KEYBOARD_AT_START = "horizontalAlignment=left"

// The field's words: 32 canvas pixels, between the body and the lead.
private val FIELD_TEXT = OctaveType.body.copy(fontSize = 16.sp)
private val SELECT_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

// "Where is your server?": one column on the neutral ground with the field focused, for an address not yet written;
// an address already there puts Continue in front, to go on from. Select on the field opens the system keyboard,
// whose own action key continues; Down reaches Continue, and Back closes the keyboard and stays. A refused address is
// said under the field, which keeps focus so the viewer can change it. While the keyboard is open the page rises so
// the hint under the field sits just above it, and drops back when it closes.
@Composable
internal fun AddressStep(model: SignInModel, step: Step.Address, opening: FocusRequester) {
    val field = remember { FocusRequester() }
    val continueButton = remember { FocusRequester() }
    val goOn = remember(step) { step.problem == null && model.typed.text.isNotEmpty() }
    // Where the hint comes to rest while the keyboard is closed. The page reads it back only there, so the rise it
    // gives the page can never chase itself.
    var hintFoot by remember { mutableIntStateOf(0) }
    val rise = riseAboveKeyboard(hintFoot)
    Ground(Modifier.offset { IntOffset(0, -rise.value) }) {
        Question(sharedWords(SharedR.string.sign_in_where_is_server))
        Line(sharedWords(SharedR.string.sign_in_where_is_server_body))
        AddressField(
            model,
            problemWords(step.problem),
            if (goOn) field else opening,
            continueButton,
        ) { coordinates -> if (rise.value == 0) hintFoot = coordinates.foot() }
        Box(Modifier.padding(top = BUTTON_GAP)) {
            SignInButton(
                sharedWords(SharedR.string.action_continue),
                if (goOn) opening else continueButton,
                ButtonLook.Primary,
                Modifier.widthIn(min = BUTTON_MIN_WIDTH),
                roomForLift = false,
                onClick = model::submit,
            )
        }
    }
}

// "Connecting to media.example.com…": the address as typed, and a Continue that can't be pressed.
@Composable
internal fun ConnectingStep(step: Step.Connecting, opening: FocusRequester) {
    Ground {
        Question(sharedWords(SharedR.string.sign_in_where_is_server))
        Line(
            sharedWords(SharedR.string.state_connecting, "address" to addressWords(step.server.shown)),
            Modifier.announced(),
        )
        Column(Modifier.padding(top = LABEL_GAP)) {
            FieldLabel()
            AddressShown(step.server.shown)
            FieldHint()
        }
        Box(Modifier.padding(top = BUTTON_GAP)) {
            SignInButton(
                sharedWords(SharedR.string.state_connecting_short),
                opening,
                ButtonLook.Busy,
                Modifier.widthIn(min = BUTTON_MIN_WIDTH),
                roomForLift = false,
                onClick = {},
            )
        }
    }
}

// No answer: Try again has focus; Octave asks again every 15 seconds while this shows.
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
            Body(mayBeOffWords(left))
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
internal fun retryWords(secondsLeft: Int): String {
    if (secondsLeft <= 0) return sharedWords(SharedR.string.state_trying_again)
    val wait = sharedWords(SharedR.string.format_wait_seconds, "count" to secondsLeft)
    return sharedWords(SharedR.string.sign_in_retry_in, "wait" to wait)
}

// What may be wrong when a server doesn't answer, and when Octave asks it again.
@Composable
internal fun mayBeOffWords(secondsLeft: Int): String {
    if (secondsLeft <= 0) return stringResource(R.string.who_may_be_off_trying)
    return stringResource(R.string.who_may_be_off, sharedWords(SharedR.string.format_wait_seconds, "count" to secondsLeft))
}

// A plain http address on this device or the home network: the alert icon and the warning, Change the address
// (focused), with Continue anyway beside it.
@Composable
internal fun PlainWarningStep(model: SignInModel, step: Step.PlainWarning, opening: FocusRequester) {
    val carryOn = remember { FocusRequester() }
    Ground {
        Icon(SharedR.drawable.ic_alert, ALERT_SIZE, OctaveColors.textPrimary)
        Warning(sharedWords(SharedR.string.sign_in_plain_http_title))
        Line(sharedWords(SharedR.string.sign_in_plain_http_body_tv))
        Small(addressWords(step.server.shown))
        Row(
            Modifier.padding(top = BUTTON_GAP),
            horizontalArrangement = Arrangement.spacedBy(BUTTONS_APART),
        ) {
            SignInButton(
                sharedWords(SharedR.string.action_change_address),
                opening,
                ButtonLook.Primary,
                Modifier.widthIn(min = BUTTON_MIN_WIDTH),
                roomForLift = false,
                onClick = model::useAnotherServer,
            )
            SignInButton(
                sharedWords(SharedR.string.sign_in_plain_http_continue),
                carryOn,
                ButtonLook.Secondary,
                Modifier.widthIn(min = BUTTON_MIN_WIDTH),
                roomForLift = false,
                onClick = model::continuePlain,
            )
        }
    }
}

// The warning's heading, `m` under the alert icon above it.
@Composable
internal fun Warning(text: String) {
    OctaveText(
        text,
        OctaveType.heading.copy(fontWeight = FontWeight.SemiBold),
        Modifier.padding(top = Tokens.sysSpaceL.tvDp).semantics { heading() },
        color = OctaveColors.textDisplay,
    )
}

// The sign-in ground: the question, what the viewer reads, and what they can press, in one column down the canvas.
// Larger text and longer refusals may run past the foot, so the column scrolls to whatever takes focus; it stops a
// ring's width above the safe foot, so a focused control and the whole of its rose ring stay inside it.
@Composable
internal fun Ground(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val top = if (isLargeText()) LARGE_TEXT_TOP else COLUMN_TOP
    Column(
        modifier
            .fillMaxSize()
            .padding(bottom = Tokens.sysSpaceInsetY.tvDp + RING_ROOM)
            .verticalScroll(rememberScrollState())
            .padding(
                start = COLUMN_LEFT,
                top = top,
                end = Tokens.sysSpaceInsetX.tvDp,
                bottom = Tokens.sysSpaceInsetY.tvDp,
            ),
        content = content,
    )
}

// The line under the question, set as body text.
@Composable
internal fun Line(text: String, modifier: Modifier = Modifier) {
    OctaveText(
        text,
        OctaveType.body,
        modifier.padding(top = LINE_GAP).widthIn(max = COLUMN_WIDTH),
        color = OctaveColors.textSecondary,
    )
}

@Composable
private fun problemWords(problem: AddressProblem?): String? = when (problem) {
    null -> null
    AddressProblem.Invalid -> sharedWords(SharedR.string.sign_in_address_invalid)
    AddressProblem.PlainHttpRefused -> sharedWords(SharedR.string.sign_in_plain_http_refused)
    is AddressProblem.NotOctave -> listOf(
        sharedWords(SharedR.string.sign_in_not_octave_server, "address" to addressWords(problem.shown)),
        sharedWords(SharedR.string.sign_in_not_octave_server_hint),
    ).joinToString(" ")
}

// An address as words in a sentence: cut at its end where it is longer than any address a viewer would type, so its
// line count is bounded whatever the server was asked about.
private fun addressWords(shown: String): String =
    if (shown.length <= ADDRESS_WORDS) shown else shown.take(ADDRESS_WORDS) + "…"

@Composable
private fun AddressField(
    model: SignInModel,
    refusal: String?,
    requester: FocusRequester,
    continueButton: FocusRequester,
    onHintPlaced: (LayoutCoordinates) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardOpen = keyboardHeight() > 0
    var focused by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val label = sharedWords(SharedR.string.sign_in_address_label)

    // Focus alone doesn't open the keyboard; the first Select does. Compose connects a field to the keyboard only on
    // focus or a touch, so Select lets it connect on focus, which opens the keyboard and gives the phone remote's
    // keyboard a field to type into. Once connected, Compose's own Select reopens a closed keyboard and Enter continues.
    // Back closes the keyboard, as it does on the phones, and leaves focus where the viewer was typing; Down reaches
    // Continue.
    fun onKey(event: KeyEvent): Boolean {
        if (keyboardOpen && event.key == Key.Back) {
            if (event.type == KeyEventType.KeyDown) keyboard?.hide()
            return true
        }
        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) return continueButton.requestFocus()
        if (event.key !in SELECT_KEYS || typing) return false
        if (event.type == KeyEventType.KeyUp) typing = true
        return true
    }

    Column(Modifier.padding(top = LABEL_GAP)) {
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
                platformImeOptions = PlatformImeOptions(privateImeOptions = KEYBOARD_AT_START),
                showKeyboardOnFocus = typing,
            ),
            onKeyboardAction = {
                keyboard?.hide()
                model.submit()
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(OctaveColors.focusRing),
            decorator = { inner ->
                Box(Modifier.fieldLook(focused), contentAlignment = Alignment.CenterStart) { inner() }
            },
        )
        if (refusal == null) {
            FieldHint(onHintPlaced)
            return@Column
        }
        Refusal(refusal, Modifier.padding(top = LINE_GAP).width(FIELD_WIDTH))
    }
}

// The address as the field shows it while it can't be typed in.
@Composable
private fun AddressShown(shown: String) {
    Box(Modifier.fieldLook(focused = false), contentAlignment = Alignment.CenterStart) {
        OctaveText(shown, FIELD_TEXT, maxLines = 1)
    }
}

// The hint under the field. `onPlaced` tells the caller where it came to rest, which the page lifts by.
@Composable
private fun FieldHint(onHintPlaced: (LayoutCoordinates) -> Unit = {}) {
    OctaveText(
        sharedWords(SharedR.string.sign_in_address_hint),
        OctaveType.meta,
        Modifier
            .padding(top = LINE_GAP)
            .width(FIELD_WIDTH)
            .onGloballyPositioned { onHintPlaced(it) },
        color = OctaveColors.textSecondary,
    )
}

@Composable
private fun FieldLabel() {
    OctaveText(
        sharedWords(SharedR.string.sign_in_address_label),
        OctaveType.meta.copy(fontWeight = FontWeight.SemiBold),
        Modifier.padding(bottom = LINE_GAP),
    )
}

// How far up the screen the system keyboard reaches, in pixels: the height Android reports, and where it reports none,
// the panel Gboard for Android TV floats over the window while it is up.
@Composable
private fun keyboardHeight(): Int {
    val density = LocalDensity.current
    val reported = WindowInsets.ime.getBottom(density)
    if (reported > 0) return reported
    if (!WindowInsets.isImeVisible) return 0
    return with(density) { FLOATING_KEYBOARD_HEIGHT.tvDp.roundToPx() }
}

// How far the page must rise, in pixels, to keep the hint that sits `hintFoot` down the canvas above the system
// keyboard while it is open: just enough, and nothing while it is closed. The rise follows the keyboard over the
// enter motion, whose tokens are already nothing where the device asks for stillness.
@Composable
private fun riseAboveKeyboard(hintFoot: Int): State<Int> {
    val height = keyboardHeight()
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val clearance = with(LocalDensity.current) { HINT_ABOVE_KEYBOARD.tvDp.roundToPx() }
    val rise = if (height == 0 || windowHeight == 0 || hintFoot == 0) {
        0
    } else {
        hintFoot - (windowHeight - height) + clearance
    }
    val tokens = OctaveTokens
    val easing = remember(tokens) {
        tokens.sysMotionEasingEnter.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    }
    val motion = tween<Int>(tokens.sysMotionDurationEnter, easing = easing)
    return animateIntAsState(rise.coerceAtLeast(0), motion, label = "riseAboveKeyboard")
}

// The foot of a part of the page, in the pixels of the screen.
private fun LayoutCoordinates.foot(): Int = (positionInRoot().y + size.height).roundToInt()

// The control tone, edged in the text tone at 28%: the text tone itself would read as words. An error is said in
// words under the field, never in a colour of its own.
@Composable
private fun Modifier.fieldLook(focused: Boolean): Modifier {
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
