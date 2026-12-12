package dev.octave.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.title.drawnOnlyWhole
import dev.octave.tv.title.scaled
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

internal val ROW_PADDING_X = 20.tvDp
private val ROW_PADDING_Y = 14.tvDp
private val TRAILING_GAP = 16.tvDp
private val SWITCH_GAP = 16.tvDp
private val SWITCH_EDGE = 2.tvDp
private const val CHEVRON = 32
private const val CHECK = 30

// The switch is drawn to the label's size, as on the web: 2.75 by 1.5 of it, its thumb one.
private const val SWITCH_WIDTH = 77
private const val SWITCH_HEIGHT = 42
private const val THUMB = 28
private const val THUMB_INSET = 5

// What a row shows after its name.
internal sealed interface Trailing {
    data object None : Trailing

    data class Value(val words: String, val opens: Boolean) : Trailing

    data class Switch(val on: Boolean) : Trailing

    data object Opens : Trailing

    // A choice: the check on the one in use.
    data class Choice(val chosen: Boolean) : Trailing
}

// One row of the panel. `spoken` is what a screen reader says, from the name on; `under` is what the row does, or a
// licence's name, under its own.
@Composable
internal fun SettingRow(
    state: SettingsState,
    key: String,
    name: String,
    trailing: Trailing,
    spoken: String,
    focusable: Boolean,
    under: String? = null,
    role: Role = Role.Button,
    // A row whose words take more than one line, drawn at least a full touch target tall, so the bounds
    // reported for it are the bounds its ring is drawn round.
    wholeTarget: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val accent = (trailing as? Trailing.Choice)?.chosen == true
    val nameColor = if (accent) colors.textAccent else colors.textPrimary
    val large = isLargeText()
    val shown = Modifier
        .fillMaxWidth()
        .drawnOnlyWhole()
        .heightIn(min = if (under != null || wholeTarget) maxOf(Tokens.sysSizeControl.tvDp, 48.dp) else Tokens.sysSizeControl.tvDp)
        .focusRequester(state.requester(key))
        .focusProperties { canFocus = focusable }
        .onFocusChanged { focused = it.isFocused }
        // The remote's Select comes through the panes' own key handling; this is for accessibility services.
        .clickable(interactionSource = null, indication = null, enabled = focusable, role = role) {
            state.press(Key.DirectionCenter)
        }
        // After the click, so a row keeps its state and actions and is read as one, by its name first.
        .clearAndSetSemantics {
            contentDescription = spoken
            // A choice says whether it is the one in use.
            if (trailing is Trailing.Choice) selected = trailing.chosen
        }
        .focusRing(focused, colors.focusRing)
        .padding(horizontal = ROW_PADDING_X, vertical = ROW_PADDING_Y)
    if (large) {
        // At large text, values move under their names.
        Column(shown, verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Leading(trailing)
                Words(name, under, nameColor, Modifier.weight(1f))
                if (trailing.opensChevron) Chevron()
            }
            Row(verticalAlignment = Alignment.CenterVertically) { TrailingParts(trailing, chevron = false, gap = 0.dp) }
        }
        return
    }
    Row(shown, verticalAlignment = Alignment.CenterVertically) {
        Leading(trailing)
        Words(name, under, nameColor, Modifier.weight(1f))
        TrailingParts(trailing, chevron = true, gap = TRAILING_GAP)
    }
}

private val Trailing.opensChevron: Boolean
    get() = this is Trailing.Opens || (this is Trailing.Value && opens)

// A choice's check comes before its words, as in the TV's menus.
@Composable
private fun RowScope.Leading(trailing: Trailing) {
    if (trailing !is Trailing.Choice) return
    Box(Modifier.padding(end = TRAILING_GAP).size(scaled(CHECK))) {
        if (trailing.chosen) Icon(SharedR.drawable.ic_check, scaled(CHECK), OctaveColors.textAccent)
    }
}

@Composable
private fun Words(name: String, under: String?, color: Color, modifier: Modifier) {
    Column(modifier) {
        OctaveText(name, OctaveType.label, color = color)
        under?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
    }
}

// `gap` parts the value from the name beside it; under it, at large text, there is none.
@Composable
private fun TrailingParts(trailing: Trailing, chevron: Boolean, gap: Dp) {
    when (trailing) {
        Trailing.None, is Trailing.Choice -> Unit
        Trailing.Opens -> if (chevron) Chevron()
        is Trailing.Value -> {
            OctaveText(trailing.words, OctaveType.label, Modifier.padding(start = gap), OctaveColors.textSecondary)
            if (chevron && trailing.opens) Chevron()
        }
        is Trailing.Switch -> SwitchParts(trailing.on, gap)
    }
}

@Composable
private fun Chevron() {
    Icon(SharedR.drawable.ic_next, scaled(CHEVRON), OctaveColors.textSecondary, Modifier.padding(start = TRAILING_GAP))
}

// The word On or Off, then the switch drawn after it (components, Switch).
@Composable
private fun SwitchParts(on: Boolean, gap: Dp) {
    val colors = OctaveColors
    val word = sharedWords(if (on) SharedR.string.state_on else SharedR.string.state_off)
    OctaveText(word, OctaveType.label, Modifier.padding(start = gap, end = SWITCH_GAP), colors.textPrimary)
    val track = if (on) colors.accentMark else colors.lineStrong
    val fill = if (on) colors.accentTint else Color.Transparent
    Box(
        Modifier
            .size(scaled(SWITCH_WIDTH), scaled(SWITCH_HEIGHT))
            .background(fill, CircleShape)
            .border(SWITCH_EDGE, track, CircleShape)
            .padding(horizontal = scaled(THUMB_INSET)),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(scaled(THUMB)).background(if (on) colors.accentFill else colors.textSecondary, CircleShape))
    }
}

// Why a choice wasn't kept, under the list.
@Composable
internal fun UnderTheList(words: String) {
    Row(
        Modifier.padding(horizontal = ROW_PADDING_X).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TRAILING_GAP),
    ) {
        Icon(SharedR.drawable.ic_alert, scaled(CHECK), OctaveColors.textAccent)
        OctaveText(words, OctaveType.body, color = OctaveColors.textPrimary)
    }
}
