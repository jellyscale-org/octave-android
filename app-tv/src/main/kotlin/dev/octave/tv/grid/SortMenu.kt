package dev.octave.tv.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Decision 55's TV menu: 560 wide, corners 28, padding 40, rows 72 tall and 4 apart, on the raised tone over a 30%
// black dim, hanging 16 under the pill that opens it. It has no heading and no Close: Back closes it.
private val MENU_WIDTH = 560.tvDp
private val MENU_CORNERS = 28.tvDp
private val MENU_PADDING = Tokens.sysSpaceL.tvDp
private val MENU_TOP_GAP = Tokens.sysSpaceS.tvDp
private val ROW_GAP = 4.tvDp
private val ROW_HEIGHT = Tokens.sysSizeControl.tvDp
private val DIM = Color.Black.copy(alpha = 0.3f)

// The orders Sort offers, in the menu under its pill: the one in use checked, focus on it when the menu opens. It
// stays composed while closed, so that a press that opens it can move focus into it in the same step.
@Composable
internal fun SortMenu(grid: GridState) {
    val open = grid.sortOpen
    val pill = grid.sortPill
    if (pill == null) return
    val title = stringResource(SharedR.string.action_sort_by)
    val density = LocalDensity.current.density
    // The menu is placed in the screen's pixels, from where the pill sits in it.
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        if (open) {
            // The dim takes no focus: it only darkens what the menu lies over.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(DIM)
                    .clearAndSetSemantics {},
            )
            // The pill's own place lies under that dim. Draw its open face above the dim and under the menu, so its
            // text-tone fill reaches the eye whole, as the title page's More button does.
            Row(
                Modifier
                    .offset(
                        x = ((pill.left - origin.x) / density).dp,
                        y = ((pill.top - origin.y) / density).dp,
                    )
                    .height(SORT_PILL_HEIGHT.tvDp)
                    .clearAndSetSemantics {}
                    .then(Modifier.SortPillLook(open = true)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SortPillWords(stringResource(grid.sort.words), open = true)
            }
        }
        Column(
            Modifier
                .offset(
                    x = ((pill.left - origin.x) / density).dp,
                    y = ((pill.bottom - origin.y) / density).dp + MENU_TOP_GAP,
                )
                .width(MENU_WIDTH)
                .graphicsLayer { alpha = if (open) 1f else 0f }
                .then(if (open) Modifier.semantics { paneTitle = title } else Modifier.clearAndSetSemantics {})
                .clip(cornerShape(MENU_CORNERS))
                .background(OctaveColors.surfaceRaised)
                .focusProperties { onExit = { if (grid.sortOpen) cancelFocusChange() } }
                .focusGroup()
                .padding(MENU_PADDING),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            Sort.entries.forEach { order ->
                SortMenuRow(grid, order)
            }
        }
    }
}

// A row of the menu: its order's name, and a check in the text tone on the one in use. Focus is the ring round it.
@Composable
private fun SortMenuRow(grid: GridState, order: Sort) {
    var focused by remember { mutableStateOf(false) }
    val chosen = order == grid.sort
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .focusRequester(grid.sortRows.getValue(order))
            .focusProperties { canFocus = grid.sortOpen }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) grid.focused(Spot.InSheet)
            }
            .semantics { selected = chosen }
            // Closed, the menu takes no input at all, touch included: a tap answers only while it is open. The row
            // stays composed and focusable for the request that opens the menu.
            .clickable(interactionSource = null, indication = null) { if (grid.sortOpen) grid.chooseSort(order) }
            .focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.small)
            .padding(horizontal = Tokens.sysSpaceM.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = if (chosen) OctaveType.body.copy(fontWeight = FontWeight.SemiBold) else OctaveType.body
        OctaveText(stringResource(order.words), style, Modifier.weight(1f))
        if (chosen) Icon(SharedR.drawable.ic_check, CHECK_SIZE, OctaveColors.textPrimary)
    }
}

private val CHECK_SIZE: Dp = 30.tvDp
