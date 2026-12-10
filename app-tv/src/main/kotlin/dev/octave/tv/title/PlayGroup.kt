package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toSize
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.hangsOut
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val ROW_GAP = 16.tvDp
private val ROWS_GAP = 8.tvDp
private const val NAME_WIDTH = 154
private const val CHEVRON = 26

// A row is as tall as a small control.
private const val CHOICE_ROW_HEIGHT = 56

// A bare choice's value, a control's words: semibold.
private val BARE_VALUE = OctaveType.meta.copy(fontWeight = FontWeight.SemiBold)
private const val BARE_CHEVRON = 22
private val CAPSULE = RoundedCornerShape(percent = 50)

// A row's name: the label's size in the body's weight.
private val NAME_STYLE = OctaveType.label.copy(fontWeight = OctaveType.body.fontWeight)

// The choice rows on the ground, with no box: each gives its name and the value that will play, with a down chevron.
// Select opens its menu. At large text the value wraps under the name.
@Composable
internal fun ChoiceRows(
    menus: ChoiceMenus,
    source: ChoiceSource,
    modifier: Modifier = Modifier,
    onFocused: (ChoiceKind) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ROWS_GAP)) {
        menus.choices.forEach { choice ->
            val name = choiceName(choice.kind)
            val value = choiceValue(source, choice)
            ChoiceRow(choice, name, value, onFocused = { onFocused(choice.kind) }, onOpen = { menus.open(choice) })
        }
    }
}

@Composable
private fun ChoiceRow(choice: Choice, name: String, value: String, onFocused: () -> Unit, onOpen: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val spoken = twoFacts(name, value)
    Row(
        Modifier
            .fillMaxWidth()
            .drawnOnlyWhole()
            .heightIn(min = scaled(CHOICE_ROW_HEIGHT))
            .onGloballyPositioned { choice.rowBounds = Rect(it.positionInRoot(), it.size.toSize()) }
            .focusRequester(choice.row)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.DropdownList, onClick = onOpen)
            .focusRing(focused, colors.focusRing),
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isLargeText()) {
            Column(Modifier.weight(1f)) {
                OctaveText(name, NAME_STYLE, color = colors.textSecondary)
                OctaveText(value, OctaveType.label)
            }
        } else {
            OctaveText(name, NAME_STYLE, Modifier.width(scaled(NAME_WIDTH)), colors.textSecondary)
            OctaveText(value, OctaveType.label, Modifier.weight(1f))
        }
        Icon(SharedR.drawable.ic_down, scaled(CHEVRON), colors.textSecondary)
    }
}

// The choices on one quiet row under the actions, wrapping rather than passing the words' column: each bare words at
// rest, its name in secondary text and its value semibold with a down chevron. Each keeps a focus room a control tall
// with `s` to each side, the first room hanging `s` into the margin so its words start on the words' edge; with focus
// the room fills with the control tone and takes the ring, so nothing moves. Select opens its menu.
@Composable
internal fun ChoicesRow(
    menus: ChoiceMenus,
    source: ChoiceSource,
    modifier: Modifier = Modifier,
    onFocused: (ChoiceKind) -> Unit,
) {
    val room = Tokens.sysSpaceS.tvDp
    // Wrapped lines sit `xl` from one line's baseline to the next one's cap line, which rooms `xs` apart give.
    val apart = Tokens.sysSpaceXs.tvDp
    FlowRow(
        modifier.hangsOut(room),
        horizontalArrangement = Arrangement.spacedBy(apart),
        verticalArrangement = Arrangement.spacedBy(apart),
    ) {
        menus.choices.forEach { choice ->
            val name = choiceName(choice.kind)
            val value = choiceValue(source, choice)
            BareChoice(choice, name, value, onFocused = { onFocused(choice.kind) }, onOpen = { menus.open(choice) })
        }
    }
}

@Composable
private fun BareChoice(choice: Choice, name: String, value: String, onFocused: () -> Unit, onOpen: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val spoken = twoFacts(name, value)
    Row(
        Modifier
            .heightIn(min = Tokens.sysSizeControl.tvDp)
            .onGloballyPositioned { choice.rowBounds = Rect(it.positionInRoot(), it.size.toSize()) }
            .focusRequester(choice.row)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.DropdownList, onClick = onOpen)
            // A capsule: the ring's corner is held to half the room's height, whatever its height.
            .focusRing(focused, colors.focusRing, Dp.Infinity)
            .background(if (focused) colors.surfaceControl else Color.Transparent, CAPSULE)
            .padding(horizontal = Tokens.sysSpaceS.tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OctaveText(name, OctaveType.meta, color = colors.textSecondary)
        OctaveText(value, BARE_VALUE)
        Icon(SharedR.drawable.ic_down, scaled(BARE_CHEVRON), colors.textSecondary)
    }
}
