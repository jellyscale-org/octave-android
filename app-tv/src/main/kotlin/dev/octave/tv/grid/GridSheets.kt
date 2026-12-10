package dev.octave.tv.grid

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import dev.octave.tv.R
import dev.octave.tv.home.clockTime
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.endsOnBaseline
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val SHEET_START_PADDING = 48.tvDp
private val ROW_PADDING_X = 20.tvDp
private val CHECK_SIZE = 30.tvDp

// The subtle line along the sheet's open edge.
private val EDGE = 2.tvDp

// Times read as numbers that do not shift.
private val timeLabel = OctaveType.label.copy(fontFeatureSettings = "ss05, tnum")

// The grid's two side sheets, drawn over the whole screen. Both are always there, unseen and unfocusable while closed,
// so that focus can move into one in the same step as it opens.
@Composable
internal fun GridSheets(grid: GridState) {
    SideSheet(Sheet.Sort, stringResource(SharedR.string.action_sort_by), grid) { open ->
        Sort.entries.forEach { order ->
            SheetRow(
                label = stringResource(order.words),
                chosen = order == grid.sort,
                requester = grid.sortRows.getValue(order),
                open = open,
                grid = grid,
            ) { grid.chooseSort(order) }
        }
    }
    SideSheet(Sheet.FinishBy, stringResource(R.string.finish_by_heading), grid) { open ->
        val tonight = grid.tonight
        SheetRow(
            label = stringResource(R.string.finish_by_any_time),
            chosen = tonight.finishBy == null,
            requester = grid.finishRows.first(),
            open = open,
            grid = grid,
        ) { grid.chooseFinishBy(null) }
        tonight.times.forEachIndexed { index, time ->
            SheetRow(
                label = clockTime(time),
                chosen = time == tonight.finishBy,
                requester = grid.finishRows[index + 1],
                open = open,
                grid = grid,
                style = timeLabel,
            ) { grid.chooseFinishBy(time) }
        }
    }
}

// A sheet from the right over a scrim, fading in and out. Focus stays inside it while it is open.
@Composable
private fun SideSheet(
    which: Sheet,
    heading: String,
    grid: GridState,
    rows: @Composable (open: () -> Boolean) -> Unit,
) {
    val open = grid.sheet == which
    val tokens = OctaveTokens
    val duration = if (open) tokens.sysMotionDurationEnter else tokens.sysMotionDurationExit
    val easing = if (open) tokens.sysMotionEasingEnter else tokens.sysMotionEasingExit
    val shown by animateFloatAsState(
        if (open) 1f else 0f,
        tween(duration, easing = CubicBezierEasing(easing[0], easing[1], easing[2], easing[3])),
        label = "sheet",
    )
    val width = if (isLargeText()) Tokens.sysLargeTextSheetWidth else Tokens.sysSizeSheetWidth
    val colors = OctaveColors
    // Closed, it is not read out; open, a screen reader names it as it appears. Focus stays inside it, so what is
    // behind the scrim is not reached.
    val hidden = if (open) Modifier.semantics { paneTitle = heading } else Modifier.clearAndSetSemantics {}
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .then(hidden)
            .background(colors.scrim),
        contentAlignment = Alignment.TopEnd,
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(width.tvDp)
                .background(colors.sheetFill)
                .drawBehind {
                    val line = EDGE.toPx()
                    drawLine(colors.lineSubtle, Offset(line / 2, 0f), Offset(line / 2, size.height), line)
                }
                .focusProperties { onExit = { if (grid.sheet == which) cancelFocusChange() } }
                .focusGroup()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = SHEET_START_PADDING,
                    end = Tokens.sysSpaceInsetX.tvDp,
                    top = Tokens.sysSpaceInsetY.tvDp,
                    bottom = Tokens.sysSpaceInsetY.tvDp,
                ),
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
        ) {
            // `l` from the heading's baseline to the first row.
            OctaveText(
                heading,
                OctaveType.heading,
                Modifier
                    .padding(bottom = Tokens.sysSpaceL.tvDp - Tokens.sysSpaceXs.tvDp)
                    .endsOnBaseline()
                    .semantics { heading() },
            )
            // Read as focus moves, not as last drawn, so a row can take focus as the sheet opens.
            rows { grid.sheet == which }
        }
    }
}

// A choice in a sheet: its words, and a rose check on the one in use. Focus is the ring round the whole row.
@Composable
private fun SheetRow(
    label: String,
    chosen: Boolean,
    requester: FocusRequester,
    open: () -> Boolean,
    grid: GridState,
    style: TextStyle = OctaveType.label,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val height = if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeTargetMin
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = height.tvDp)
            .focusRequester(requester)
            .focusProperties { canFocus = open() }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) grid.focused(Spot.InSheet)
            }
            .semantics { selected = chosen }
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .focusRing(focused, OctaveColors.focusRing)
            .padding(horizontal = ROW_PADDING_X),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OctaveText(label, style, Modifier.weight(1f))
        // The check grows with the words beside it.
        if (chosen) Icon(SharedR.drawable.ic_check, CHECK_SIZE * LocalDensity.current.fontScale, OctaveColors.textAccent)
    }
}
