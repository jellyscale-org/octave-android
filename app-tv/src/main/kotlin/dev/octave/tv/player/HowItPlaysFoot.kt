package dev.octave.tv.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.grid.Icon
import dev.octave.tv.settings.limitName
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

internal val FOOT_ROW_PADDING_X = 24.tvDp
private val FOOT_ROWS_GAP = 16.tvDp
private val FOOT_ROW_HEIGHT = Tokens.sysSizeControl.tvDp
private val VALUE_PADDING_X = 16.tvDp
private val CARET_SIZE = 32.tvDp

// The foot of How it plays: the picture limit and Technical details share a line, in equal halves, while the limit's
// name and value fit on one line in a half. With larger text they stack, the limit first.
@Composable
internal fun FootRows(controls: PlayerControls, technicalTitle: String, visible: Boolean) {
    Layout(
        content = {
            PictureLimitRow(controls, visible)
            TechnicalDetailsRow(controls, technicalTitle, visible)
        },
    ) { (limit, details), constraints ->
        val gap = FOOT_ROWS_GAP.roundToPx()
        val half = (constraints.maxWidth - gap) / 2
        val stacked = limit.maxIntrinsicWidth(Constraints.Infinity) > half
        controls.limitRow.stacked = stacked
        val width = if (stacked) constraints.maxWidth else half
        val first = limit.measure(Constraints.fixedWidth(width))
        val second = details.measure(Constraints.fixedWidth(width))
        if (stacked) {
            val below = first.height + HOW_RING_REACH.roundToPx()
            return@Layout layout(constraints.maxWidth, below + second.height) {
                first.place(0, 0)
                second.place(0, below)
            }
        }
        // Placed by the screen's left and right, as the remote's Left and Right are.
        layout(constraints.maxWidth, maxOf(first.height, second.height)) {
            first.place(0, 0)
            second.place(width + gap, 0)
        }
    }
}

@Composable
private fun PictureLimitRow(controls: PlayerControls, visible: Boolean) {
    val menu = controls.limitRow
    val name = sharedWords(SharedR.string.settings_picture_limit)
    val value = limitName(controls.pictureLimit())
    FootRow(
        words = name,
        value = value,
        spoken = "$name, $value",
        visible = visible,
        modifier = Modifier
            .focusRequester(menu.row)
            // Focus stays on it until the menu over it is drawn.
            .focusProperties { canFocus = controls.infoOpen && controls.infoLevel != InfoLevel.Technical }
            .onGloballyPositioned { menu.bounds = it.boundsInRoot() },
        onClick = controls::openLimitMenu,
    )
}

@Composable
private fun TechnicalDetailsRow(controls: PlayerControls, label: String, visible: Boolean) {
    FootRow(
        words = label,
        spoken = label,
        visible = visible,
        modifier = Modifier
            .focusRequester(controls.infoDetailsRequester)
            .focusProperties { canFocus = controls.infoOpen && controls.infoLevel == InfoLevel.Summary },
        onClick = controls::openTechnicalDetails,
    )
}

// One quiet focusable row: panel row ring, no lift.
@Composable
private fun FootRow(
    words: String,
    spoken: String,
    visible: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    value: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = FOOT_ROW_HEIGHT)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = spoken
                if (!visible) hideFromAccessibility()
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .focusRing(focused, colors.focusRing)
            .padding(horizontal = FOOT_ROW_PADDING_X),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FootRowFace(words, colors.textPrimary, quiet = colors.textSecondary, value = value, visible = visible)
    }
}

// A foot row's words, what it is set to where it has a value, and the caret after them.
@Composable
internal fun RowScope.FootRowFace(
    words: String,
    color: Color,
    quiet: Color = color,
    value: String? = null,
    visible: Boolean = true,
) {
    val spoken = if (visible) Modifier else Modifier.clearAndSetSemantics {}
    if (value == null) {
        OctaveText(words, OctaveType.body, Modifier.weight(1f).then(spoken), color = color)
    } else {
        OctaveText(words, OctaveType.body, spoken, color = color)
        val atTheEnd = Modifier.weight(1f).padding(horizontal = VALUE_PADDING_X).wrapContentWidth(Alignment.End)
        OctaveText(value, OctaveType.body, atTheEnd.then(spoken), color = quiet)
    }
    Icon(SharedR.drawable.ic_next, CARET_SIZE, quiet)
}
