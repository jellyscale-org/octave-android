package dev.octave.tv.grid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.LocalRailEntry
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The sort pill's height and its words' room either side, in canvas pixels, and its chevron.
internal const val SORT_PILL_HEIGHT = 56
internal const val SORT_WORDS_TAG = "sort-words"
internal const val SORT_CARET_TAG = "sort-caret"
private const val PILL_PADDING = 26
private const val CHEVRON_SIZE = 24

// The line above the grid: Sort, showing the order in use, and how many titles the grid lists. In the full-picture
// layout the count is not drawn (screen readers still announce it).
@Composable
internal fun FilterLine(grid: GridState, modifier: Modifier = Modifier, fullPicture: Boolean = false) {
    val count = countWords(grid)
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = CONTENT_START.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SortPill(grid)
        if (fullPicture) {
            Spacer(
                Modifier
                    .size(0.dp)
                    .semantics {
                        contentDescription = count
                        liveRegion = LiveRegionMode.Polite
                    },
            )
        } else {
            Spacer(Modifier.width(Tokens.sysSpaceS.tvDp))
            OctaveText(
                count,
                OctaveType.meta,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                OctaveColors.textSecondary,
            )
        }
    }
}

// Sort is the line's one control: a full-round pill on the control tone naming the order in use, its chevron saying
// it opens a list. It takes the ring alone, and its name says what it does, so the order is not read twice. While its
// menu is open it is filled in the text tone, as a TV menu's button is.
@Composable
private fun SortPill(grid: GridState) {
    var focused by remember { mutableStateOf(false) }
    val railEntry = LocalRailEntry.current
    val order = stringResource(grid.sort.words)
    val name = sharedWords(SharedR.string.sort_current, "order" to order)
    val open = grid.sortOpen
    Row(
        Modifier
            .height(SORT_PILL_HEIGHT.tvDp)
            // The menu hangs 16 px under this pill, from the pill's own place on the screen.
            .onGloballyPositioned { grid.pillAt(it.boundsInRoot()) }
            .focusRequester(grid.sortButton)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) grid.focused(Spot.SortButton)
            }
            .onPreviewKeyEvent { sortKey(it, grid, railEntry) }
            .semantics {
                contentDescription = name
                // A menu button: it says it opens a list, and whether that list is open.
                if (grid.sortOpen) {
                    collapse { grid.closeSheet(); true }
                } else {
                    expand { grid.openSheet(); true }
                }
            }
            .clickable(interactionSource = null, indication = null, role = Role.DropdownList) { grid.openSheet() }
            .focusRing(focused, OctaveColors.focusRing, corner = SORT_PILL_HEIGHT.tvDp / 2)
            .then(Modifier.SortPillLook(open = open)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SortPillWords(order, open = open)
    }
}

// The pill's own look, for the line above a grid that has no titles yet: its fill, its words and its chevron. While the
// menu is open, and so only where there is a menu, the pill is filled in the text tone.
@Composable
internal fun Modifier.SortPillLook(open: Boolean = false): Modifier {
    val fill = if (open) OctaveColors.textPrimary else OctaveColors.surfaceControl
    return background(fill, CircleShape).padding(horizontal = PILL_PADDING.tvDp)
}

@Composable
internal fun SortPillWords(order: String, open: Boolean = false) {
    // The open pill is filled in the text tone, so its words take the neutral ground, as More's do.
    val words = if (open) tokenColor(Tokens.refColorAmbientNeutralGround) else OctaveColors.textPrimary
    OctaveText(order, OctaveType.label, Modifier.clearAndSetSemantics { testTag = SORT_WORDS_TAG }, words)
    Spacer(Modifier.width(Tokens.sysSpaceXs.tvDp))
    Icon(SharedR.drawable.ic_down, CHEVRON_SIZE.tvDp, words, Modifier.semantics { testTag = SORT_CARET_TAG })
}

// Sort is the line's only stop: Right and Up stay on it, Down returns to the card left, and Left leaves the line for
// the rail.
private fun sortKey(event: KeyEvent, grid: GridState, railEntry: FocusRequester?): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when (event.key) {
        Key.DirectionUp, Key.DirectionRight -> Unit
        Key.DirectionDown -> grid.focusCard(grid.place)
        Key.DirectionLeft -> railEntry?.requestFocus()
        else -> return false
    }
    return true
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
