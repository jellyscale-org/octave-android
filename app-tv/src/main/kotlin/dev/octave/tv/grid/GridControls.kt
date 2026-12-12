package dev.octave.tv.grid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// A quick filter's height, and how much it grows with the text: canvas pixels.
private const val CHIP_HEIGHT = 64
private const val CHIP_GROWTH = 32

// The room a chosen filter's check takes: the check, the gap after it, and the padding either side.
private const val CHECK_SIZE = 28
private const val CHECK_GAP = 10
private const val CHIP_PADDING = 9
private const val CHIP_PADDING_GROWTH = 14
private const val CHEVRON_SIZE = 26
private const val CHEVRON_GAP = 2
private val OUTLINE = 2.tvDp

private fun KeyEvent.isDown() = type == KeyEventType.KeyDown

// Canvas pixels, as `tvDp` gives them, for sizes worked out from the text size.
private fun canvas(pixels: Float): Dp = (pixels / 2f).dp

// The line above the grid: the quick filters, the count, then Sort, its right edge on the grid's. While focus is in
// the grid, the plate's summary line takes its place; the line's words start on the safe edge and Sort is a
// filter's shape, so every stop on it reads as one line.
@Composable
internal fun FilterLine(grid: GridState, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (isLargeText()) {
            // Above the default size the filters wrap, with the count and Sort on a line of their own that ends on
            // the grid's right edge.
            QuickFilters(grid)
            CountAndSort(grid, Modifier.fillMaxWidth().padding(top = Tokens.sysSpaceS.tvDp), Arrangement.End)
        } else {
            // The filters keep the width the count and Sort leave them; the line ends on the grid's right edge.
            // Space between, not a weighted box: the count and Sort are measured at their own width, so Sort's
            // reported bounds are the pill drawn.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuickFilters(grid)
                CountAndSort(grid)
            }
        }
        grid.switchedFor?.let { letter ->
            OctaveText(
                sharedWords(SharedR.string.letters_switched_to_title, "letter" to letter.toString()),
                OctaveType.meta,
                Modifier
                    .padding(top = Tokens.sysSpaceS.tvDp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                OctaveColors.textSecondary,
            )
        }
    }
}

// The count of what the filters leave, read as it changes, then Sort at the line's end.
@Composable
private fun CountAndSort(
    grid: GridState,
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Horizontal = Arrangement.Start,
) {
    Row(modifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
        OctaveText(
            countWords(grid),
            OctaveType.meta,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            OctaveColors.textSecondary,
        )
        Spacer(Modifier.width(Tokens.sysSpaceS.tvDp))
        SortButton(grid)
    }
}

@Composable
private fun SortButton(grid: GridState) {
    val order = sharedWords(SharedR.string.sort_current, "order" to stringResource(grid.sort.words))
    // A quick filter's shape, opening the sheet as Finish by does; it is never chosen, so it has no check.
    FilterChip(
        label = order,
        on = false,
        isMenu = true,
        menuOpen = grid.sheet == Sheet.Sort,
        closeMenu = grid::closeSheet,
        labelWidth = null,
        modifier = Modifier
            .focusRequester(grid.sortButton)
            .onFocusChanged { if (it.isFocused) grid.focused(Spot.SortButton) }
            .onPreviewKeyEvent { sortKey(it, grid) },
    ) { grid.openSheet(Sheet.Sort) }
}

// Sort ends the filter line: Left reaches the last filter, Right stops, and Down the card left. Up leaves the line for
// the top bar, as from any filter.
private fun sortKey(event: KeyEvent, grid: GridState): Boolean {
    if (!event.isDown()) return false
    when (event.key) {
        Key.DirectionLeft -> grid.chips.getValue(Chip.entries.last()).requestFocus()
        Key.DirectionRight -> Unit
        Key.DirectionDown -> grid.focusCard(grid.place)
        else -> return false
    }
    return true
}

// All, Not watched yet, In progress and Finish by, in one row that wraps at large text.
@Composable
internal fun QuickFilters(grid: GridState, modifier: Modifier = Modifier) {
    // Each filter's line, so that Up and Down leave the row only from its first and last lines.
    val lines = remember(grid) { mutableMapOf<Chip, Float>() }
    val finishLabel = finishByLabel(grid.tonight.finishBy)
    val finishWidth = widestFinishByLabel(grid.tonight)
    FlowRow(
        // One group for screen readers.
        modifier.semantics { isTraversalGroup = true },
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        Chip.entries.forEach { chip ->
            val label = when (chip) {
                Chip.All -> stringResource(SharedR.string.filter_all)
                Chip.NotWatched -> stringResource(SharedR.string.filter_not_watched)
                Chip.InProgress -> stringResource(SharedR.string.filter_in_progress)
                Chip.FinishBy -> finishLabel
            }
            FilterChip(
                label = label,
                on = grid.isOn(chip),
                isMenu = chip == Chip.FinishBy,
                menuOpen = grid.sheet == Sheet.FinishBy,
                closeMenu = grid::closeSheet,
                labelWidth = if (chip == Chip.FinishBy) finishWidth else null,
                modifier = Modifier
                    .focusRequester(grid.chips.getValue(chip))
                    .onPlaced { lines[chip] = it.positionInParent().y }
                    .onFocusChanged { if (it.isFocused) grid.focused(Spot.Filter(chip)) }
                    .onPreviewKeyEvent { chipKey(it, grid, chip, lines) },
            ) { grid.choose(chip) }
        }
    }
}

// Left and Right go through the filters in order, across lines, and stop at the ends: Right from the last filter
// reaches Sort. Down from the last line, the card last focused; Up leaves the line for the top bar.
private fun chipKey(event: KeyEvent, grid: GridState, chip: Chip, lines: Map<Chip, Float>): Boolean {
    if (!event.isDown()) return false
    val order = Chip.entries
    val line = lines[chip]
    when (event.key) {
        Key.DirectionLeft -> order.getOrNull(chip.ordinal - 1)?.let { grid.chips.getValue(it).requestFocus() }
        Key.DirectionRight -> nextFilter(grid, order.getOrNull(chip.ordinal + 1))
        Key.DirectionDown -> {
            if (line != lines.values.maxOrNull()) return false
            grid.focusCard(grid.place)
        }
        else -> return false
    }
    return true
}

// The filter after this one, or Sort where no filter follows.
private fun nextFilter(grid: GridState, next: Chip?) {
    if (next == null) {
        grid.sortButton.requestFocus()
        return
    }
    grid.chips.getValue(next).requestFocus()
}

// Finish by keeps one width, its longest label's, so choosing a time moves nothing on the row.
@Composable
private fun widestFinishByLabel(tonight: Tonight): Dp {
    val measurer = rememberTextMeasurer()
    val labels = listOf(finishByLabel(null)) + tonight.times.map { finishByLabel(it) }
    val widest = labels.maxOf { measurer.measure(it, OctaveType.label).size.width }
    return with(LocalDensity.current) { widest.toDp() }
}

// A quick filter pill: on the control tone at rest, outlined. Chosen on the TV it is filled in the text tone with
// dark words and a check, because rose means focus here; it keeps its width, the check's room split either side of
// the label while unchosen.
@Composable
private fun FilterChip(
    label: String,
    on: Boolean,
    isMenu: Boolean,
    menuOpen: Boolean,
    closeMenu: () -> Unit,
    labelWidth: Dp?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale = LocalDensity.current.fontScale
    val height = canvas(CHIP_HEIGHT + CHIP_GROWTH * (scale - 1f))
    val check = canvas(CHECK_SIZE * scale)
    val padding = canvas(CHIP_PADDING + CHIP_PADDING_GROWTH * scale)
    val checkRoom = check + CHECK_GAP.tvDp
    val colors = OctaveColors
    val words = if (on) colors.ground else colors.textPrimary
    val action = if (isMenu) {
        // A menu button: it says it opens a menu, and whether that menu is open.
        Modifier
            .semantics {
                if (menuOpen) {
                    collapse { closeMenu(); true }
                } else {
                    expand { onClick(); true }
                }
            }
            .clickable(interactionSource = null, indication = null, role = Role.DropdownList, onClick = onClick)
    } else {
        Modifier.toggleable(on, interactionSource = null, indication = null, role = Role.Checkbox) { onClick() }
    }
    Row(
        modifier
            .heightIn(min = height)
            .onFocusChanged { focused = it.isFocused }
            .then(action)
            .focusRing(focused, colors.focusRing, corner = height / 2)
            .background(if (on) colors.textPrimary else colors.surfaceControl, CircleShape)
            .border(OUTLINE, if (on) colors.textPrimary else colors.lineStrong, CircleShape)
            .padding(horizontal = if (on) padding else padding + checkRoom / 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) {
            Icon(SharedR.drawable.ic_check, check, words)
            Spacer(Modifier.width(CHECK_GAP.tvDp))
        }
        Box(Modifier.widthIn(min = labelWidth ?: 0.tvDp), contentAlignment = Alignment.Center) {
            OctaveText(label, OctaveType.label, color = words)
        }
        if (isMenu) {
            Spacer(Modifier.width(CHEVRON_GAP.tvDp))
            Icon(SharedR.drawable.ic_down, canvas(CHEVRON_SIZE * scale), words)
        }
    }
}

@Composable
internal fun Icon(drawable: Int, size: Dp, color: Color, modifier: Modifier = Modifier) {
    Image(
        painterResource(drawable),
        contentDescription = null,
        modifier = modifier
            .wordsMark(color)
            .size(size),
        colorFilter = ColorFilter.tint(color),
    )
}
