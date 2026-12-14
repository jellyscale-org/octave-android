package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.grid.Icon
import dev.octave.tv.title.stage.OnFill
import dev.octave.tv.title.stage.WithoutMarks
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

private const val ICON_SIZE = 36
private const val REST_FILL = 0.5f
private const val FOCUS_FILL = 0.92f
private val HAIRLINE = 2.tvDp

// The caption: a control's words, semibold.
private val CAPTION = OctaveType.meta.copy(fontWeight = FontWeight.SemiBold)

// A title's secondary action: a round icon button, see-through at rest (the control tone at 50% with a hairline
// edge), filling to 92% with focus and naming itself in a caption under it. The caption takes no room in the layout,
// which keeps that room clear, so nothing moves as focus comes and goes. With `on`, it is a toggle, its icon in rose
// on the rose tint while on. `filled`, it is filled in the text tone, as More is while its menu is open.
@Composable
internal fun RoundButton(
    icon: Int,
    caption: String,
    spoken: String,
    requester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    on: Boolean? = null,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
    // Whether the button draws its ring, lift and caption, from whether it has focus: Home keeps them on the control
    // focus left while its page glides.
    drawsFocus: (focused: Boolean) -> Boolean = { it },
) {
    var hasFocus by remember { mutableStateOf(false) }
    val focused = drawsFocus(hasFocus)
    val colors = OctaveColors
    val size = if (isLargeText()) Tokens.sysLargeTextControl.tvDp else Tokens.sysSizeControl.tvDp
    val lit = on == true
    val fill = when {
        filled -> colors.textPrimary
        lit -> colors.accentTint
        else -> colors.surfaceControl.copy(alpha = if (focused) FOCUS_FILL else REST_FILL)
    }
    val iconColor = when {
        filled -> tokenColor(Tokens.refColorAmbientNeutralGround)
        lit -> colors.textAccent
        else -> colors.textPrimary
    }
    // Over a picture, the icon is held to its contrast on the fill it has at rest. The scrim's rule takes a control
    // tone at its brightest in any title's color, so the neutral one stands for all and a color arriving moves nothing.
    val neutralControl = tokenColor(OctaveTokens.refColorAmbientNeutralControl)
    val restFill = if (lit) colors.accentTint else neutralControl.copy(alpha = REST_FILL)
    val acts = if (on == null) {
        Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
    } else {
        Modifier.toggleable(on, interactionSource = null, indication = null, role = Role.Switch) { onClick() }
    }
    Layout(
        contents = listOf(
            {
                Box(
                    Modifier
                        .size(size)
                        .focusRequester(requester)
                        .onFocusChanged {
                            hasFocus = it.isFocused
                            if (it.isFocused) onFocused()
                        }
                        .semantics { contentDescription = spoken }
                        .then(acts)
                        .then(modifier)
                        .focusLift(focused, BUTTON_LIFT)
                        .focusRing(focused, colors.focusRing, corner = size)
                        .background(fill, CircleShape)
                        .border(HAIRLINE, if (lit) Color.Transparent else colors.lineHairline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    OnFill(restFill) {
                        Icon(icon, scaled(ICON_SIZE), iconColor)
                    }
                }
            },
            {
                // The button already says its name; the caption is for the eye. Its place reports its mark, at rest
                // too, so focus coming and going changes nothing under it.
                if (focused) {
                    WithoutMarks { OctaveText(caption, CAPTION, Modifier.semantics { hideFromAccessibility() }) }
                }
            },
            { CaptionPlace(caption) },
        ),
    ) { (button, words, place), constraints ->
        val placedButton = button.single().measure(constraints)
        val placedWords = (words + place).map { it.measure(Constraints()) }
        val gap = Tokens.sysSpaceXs.tvDp.roundToPx()
        layout(placedButton.width, placedButton.height) {
            placedButton.place(0, 0)
            placedWords.forEach { it.place(0, placedButton.height + gap) }
        }
    }
}

// Where the caption shows, drawn or not: over a picture it is held to its contrast before focus brings it, so focus
// moving changes nothing under it.
@Composable
private fun CaptionPlace(caption: String) {
    val measurer = rememberTextMeasurer()
    val size = remember(caption, measurer) { measurer.measure(caption, CAPTION).size }
    val density = LocalDensity.current
    Box(
        Modifier
            .size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() })
            .wordsMark(OctaveColors.textPrimary),
    )
}
