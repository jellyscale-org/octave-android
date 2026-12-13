package dev.octave.tv.signin

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The sizes the approved TV sign-in frames draw, in canvas pixels, where no token holds them.
private val LEFT_PANE_WIDTH = 780.tvDp
private val RIGHT_PANE_START = 1000.tvDp
private val WORDMARK_WIDTH = 168.tvDp
private val WORDMARK_HEIGHT = 40.tvDp
private val LARGE_TOP = 150.tvDp
private val BUTTON_PADDING_X = 44.tvDp
private val QUIET_PADDING_X = 20.tvDp
internal val STACK_GAP = 16.tvDp
internal val BUTTON_STACK_WIDTH = 560.tvDp

// The wordmark, set very large and faint off the screen's bottom right: a screen with no title has this as its only
// decoration, and it never sits under a word.
@Composable
internal fun BoxScope.GroundWordmark() {
    Image(
        painterResource(SharedR.drawable.wordmark),
        contentDescription = null,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .offset(GROUND_WORDMARK_HANG_X.tvDp, GROUND_WORDMARK_HANG_Y.tvDp)
            .size(GROUND_WORDMARK_WIDTH.tvDp, GROUND_WORDMARK_HEIGHT.tvDp)
            .alpha(GROUND_WORDMARK_OPACITY),
        colorFilter = ColorFilter.tint(OctaveColors.textPrimary),
    )
}

// How the frames draw it, in canvas pixels: 1240 by 304, bleeding off the corner.
private val GROUND_WORDMARK_WIDTH = 1240
private val GROUND_WORDMARK_HEIGHT = 304
private val GROUND_WORDMARK_HANG_X = 110
private val GROUND_WORDMARK_HANG_Y = 78
private const val GROUND_WORDMARK_OPACITY = 0.07f

// The wordmark, at the top left inside the safe area.
@Composable
internal fun BoxScope.Wordmark() {
    Image(
        painterResource(SharedR.drawable.wordmark),
        contentDescription = null,
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset(Tokens.sysSpaceInsetX.tvDp, Tokens.sysSpaceInsetY.tvDp)
            .size(WORDMARK_WIDTH, WORDMARK_HEIGHT),
        colorFilter = ColorFilter.tint(OctaveColors.textPrimary),
    )
}

// Android TV's actions layout: the words on the left, what can be pressed on the right, each centred down the screen.
// From 130% one column, what can be pressed under the words, scrolled to whatever has focus.
@Composable
internal fun Panes(left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit) {
    if (isLargeText()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = Tokens.sysSpaceInsetX.tvDp, end = Tokens.sysSpaceInsetX.tvDp, top = LARGE_TOP)
                .padding(bottom = Tokens.sysSpaceInsetY.tvDp),
        ) {
            left()
            Column(Modifier.padding(top = Tokens.sysSpaceL.tvDp), content = right)
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .offset(x = Tokens.sysSpaceInsetX.tvDp)
                .width(LEFT_PANE_WIDTH)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
            content = left,
        )
        Column(
            Modifier
                .padding(start = RIGHT_PANE_START, end = Tokens.sysSpaceInsetX.tvDp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
            content = right,
        )
    }
}

// The question or outcome, set as a page heading: 64 px Geist SemiBold, never the serif a title takes. Its line box
// is the heading role's own, which Android would otherwise set taller than the frames draw it, so the screen's
// rhythm follows the role. Read first and as a heading.
@Composable
internal fun Question(text: String, modifier: Modifier = Modifier, live: Boolean = false) {
    TightText(
        text,
        OctaveType.heading.copy(fontWeight = FontWeight.SemiBold),
        modifier.semantics {
            heading()
            if (live) liveRegion = LiveRegionMode.Polite
        },
        color = OctaveColors.textDisplay,
    )
}

// The server's address beneath its heading.
@Composable
internal fun AddressLine(text: String) {
    OctaveText(text, OctaveType.body, Modifier.padding(top = 14.tvDp), color = OctaveColors.textSecondary)
}

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier) {
    OctaveText(text, OctaveType.body, modifier.padding(top = Tokens.sysSpaceM.tvDp).widthIn(max = 840.tvDp))
}

@Composable
internal fun Small(text: String, modifier: Modifier = Modifier) {
    OctaveText(
        text,
        OctaveType.meta,
        modifier.padding(top = 20.tvDp).widthIn(max = 816.tvDp),
        color = OctaveColors.textSecondary,
    )
}

// The words of a refusal under what it refuses, with the alert icon and in the text tone, never a colour of their own:
// what happened stands out by weight, read as it appears.
@Composable
internal fun Refusal(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics { liveRegion = LiveRegionMode.Assertive },
        horizontalArrangement = Arrangement.spacedBy(12.tvDp),
    ) {
        Icon(SharedR.drawable.ic_alert, 28.tvDp, OctaveColors.textPrimary, Modifier.padding(top = 2.tvDp))
        OctaveText(text, OctaveType.meta.copy(fontWeight = FontWeight.SemiBold), color = OctaveColors.textPrimary)
    }
}

internal enum class ButtonLook { Primary, Secondary, Busy, Quiet }

// A pill-shaped button as the frames draw it: the primary filled in the words' colour, the others on the control
// tone, the quiet one underlined on the ground; a busy one can take focus but does nothing. Focus is the ring outside.
// `roomForLift` is for a button standing on the safe area's edge, where its lifted ring needs room at its start; a
// button further in takes none, so its words line up with what is above it.
@Composable
internal fun SignInButton(
    label: String,
    requester: FocusRequester,
    look: ButtonLook,
    modifier: Modifier = Modifier,
    roomForLift: Boolean = true,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val height = if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl
    val pill = RoundedCornerShape(50)
    val fill = when (look) {
        ButtonLook.Primary -> colors.textPrimary
        ButtonLook.Secondary, ButtonLook.Busy -> colors.surfaceControl
        ButtonLook.Quiet -> colors.ground
    }
    val words = when (look) {
        ButtonLook.Primary -> colors.ground
        ButtonLook.Busy -> colors.textSecondary
        ButtonLook.Secondary, ButtonLook.Quiet -> colors.textPrimary
    }
    val padding = if (look == ButtonLook.Quiet) QUIET_PADDING_X else BUTTON_PADDING_X
    val style = OctaveType.label.copy(
        textDecoration = if (look == ButtonLook.Quiet) TextDecoration.Underline else null,
    )
    Box(
        modifier
            .then(if (roomForLift) Modifier.liftRoom() else Modifier)
            .heightIn(min = height.tvDp)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = label
                if (look == ButtonLook.Busy) disabled()
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button) {
                if (look != ButtonLook.Busy) onClick()
            }
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, colors.focusRing, corner = height.tvDp)
            .background(fill, pill)
            .padding(horizontal = padding),
        contentAlignment = Alignment.Center,
    ) {
        OctaveText(label, style, color = words)
    }
}

// Gives a button `liftedRingReach` of room at its start, by its measured width, so its lifted ring clears the
// safe area's edge it stands on. The button keeps its measured width and overflows at its end by the room, so
// a stack places it as wide as before.
private fun Modifier.liftRoom(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val room = liftedRingReach(placeable.width.toDp(), BUTTON_LIFT).tvDp.roundToPx()
    layout(placeable.width, placeable.height) { placeable.place(room, 0) }
}

// Buttons one above the other, each as wide as the stack.
@Composable
internal fun ButtonStack(width: Dp = BUTTON_STACK_WIDTH, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = width).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(STACK_GAP),
        content = content,
    )
}

// What fills a stacked button's width.
internal val Stacked = Modifier.fillMaxWidth()

// A part that a screen reader reads once as it appears or changes.
internal fun Modifier.announced(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }
