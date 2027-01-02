package dev.octave.tv.grid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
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
import dev.octave.tv.LocalKeyGate
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.R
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

// A pill's height and its words' room either side, in canvas pixels, and its chevron.
internal const val SORT_PILL_HEIGHT = 56
internal const val SORT_WORDS_TAG = "sort-words"
internal const val SORT_CARET_TAG = "sort-caret"
private const val PILL_PADDING = 26
private const val CHEVRON_SIZE = 24

// The gap between the filters, and the wider one that sets Sort apart from them.
private const val FILTER_GAP = 14
private const val SORT_GAP = 46

// The line above the grid: Not watched yet, Genre where the library has genres, and Sort. How many titles the grid
// lists isn't drawn: a screen reader says it once it is known.
@Composable
internal fun FilterLine(grid: GridState, modifier: Modifier = Modifier) {
    val count = countWords(grid)
    PillLine(
        modifier,
        hasGenres = grid.list.genres.isNotEmpty(),
        notWatched = { NotWatchedPill(grid) },
        genre = { GenrePill(grid, it) },
        sort = { SortPill(grid) },
    )
    Spacer(
        Modifier
            .size(0.dp)
            .semantics {
                contentDescription = count
                liveRegion = LiveRegionMode.Polite
            },
    )
}

// The pills where they stand. A genre whose name is too long for the line gives way, never Sort.
@Composable
internal fun PillLine(
    modifier: Modifier,
    hasGenres: Boolean,
    notWatched: @Composable () -> Unit,
    genre: @Composable (Modifier) -> Unit,
    sort: @Composable () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = CONTENT_START.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        notWatched()
        if (hasGenres) {
            Spacer(Modifier.width(FILTER_GAP.tvDp))
            genre(Modifier.weight(1f, fill = false))
        }
        Spacer(Modifier.width(SORT_GAP.tvDp))
        sort()
    }
}

// Hides the titles watched to the end. Select turns it on and off and focus stays on it; on, it is filled.
@Composable
private fun NotWatchedPill(grid: GridState) {
    val words = sharedWords(SharedR.string.filter_not_watched)
    val on = grid.list.filters.notWatched
    val acts = Modifier.toggleable(on, interactionSource = null, indication = null, role = Role.Switch) {
        grid.toggleNotWatched()
    }
    LinePill(grid, Pill.NotWatched, spoken = words, filled = on, acts) { PillWords(words, filled = on) }
}

// Opens the library's genres, and carries the name of the one in use, filled. It says which that is.
@Composable
private fun GenrePill(grid: GridState, modifier: Modifier) {
    val chosen = grid.list.filters.genre
    val spoken = if (chosen == null) stringResource(R.string.a11y_any_genre) else stringResource(R.string.a11y_genre, chosen)
    val gate = LocalKeyGate.current
    // Presses wait until the menu is drawn and has focus.
    val open = {
        gate.close()
        grid.openGenres()
    }
    LinePill(
        grid,
        Pill.Genre,
        spoken,
        filled = chosen != null || grid.openMenu == Pill.Genre,
        modifier.opensMenu(grid, Pill.Genre, open),
    ) {
        GenrePillWords(chosen, filled = chosen != null || grid.openMenu == Pill.Genre)
    }
}

@Composable
internal fun RowScope.GenrePillWords(chosen: String?, filled: Boolean) {
    PillWords(chosen ?: sharedWords(SharedR.string.details_genre), filled, Modifier.weight(1f, fill = false))
    PillCaret(filled)
}

// Names the order in use. Its name says what it does, so the order is not read twice. While its menu is open it is
// filled in the text tone, as a TV menu's button is.
@Composable
private fun SortPill(grid: GridState) {
    val order = stringResource(grid.sort.words)
    val name = sharedWords(SharedR.string.sort_current, "order" to order)
    val open = grid.openMenu == Pill.Sort
    LinePill(grid, Pill.Sort, name, filled = open, Modifier.opensMenu(grid, Pill.Sort, grid::openSort)) {
        SortPillWords(order, open)
    }
}

// A menu button: it says it opens a list, and whether that list is open.
private fun Modifier.opensMenu(grid: GridState, pill: Pill, open: () -> Unit): Modifier = this
    .semantics {
        if (grid.openMenu == pill) {
            collapse { grid.closeMenu(); true }
        } else {
            expand { open(); true }
        }
    }
    .clickable(interactionSource = null, indication = null, role = Role.DropdownList, onClick = open)

// One control of the line: a full-round pill that takes the ring alone. `acts` is what it does.
@Composable
private fun LinePill(
    grid: GridState,
    pill: Pill,
    spoken: String,
    filled: Boolean,
    acts: Modifier,
    words: @Composable RowScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val railEntry = LocalRailEntry.current
    Row(
        Modifier
            .height(SORT_PILL_HEIGHT.tvDp)
            // Its menu hangs 16 px under this pill, from the pill's own place on the screen.
            .onGloballyPositioned { grid.pillAt(pill, it.boundsInRoot()) }
            .focusRequester(grid.pills.getValue(pill))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) grid.focusedPill(pill)
            }
            .onPreviewKeyEvent { lineKey(it, grid, pill, railEntry) }
            .semantics { contentDescription = spoken }
            .then(acts)
            .focusRing(focused, OctaveColors.focusRing, corner = SORT_PILL_HEIGHT.tvDp / 2)
            .pillLook(filled),
        verticalAlignment = Alignment.CenterVertically,
        content = words,
    )
}

// A pill's own look: on the control tone at rest, in the text tone while its filter is on or its menu is open.
@Composable
internal fun Modifier.pillLook(filled: Boolean = false): Modifier {
    val fill = if (filled) OctaveColors.textPrimary else OctaveColors.surfaceControl
    return background(fill, CircleShape).padding(horizontal = PILL_PADDING.tvDp)
}

@Composable
internal fun SortPillWords(order: String, filled: Boolean = false) {
    PillWords(order, filled, tag = SORT_WORDS_TAG)
    PillCaret(filled, tag = SORT_CARET_TAG)
}

@Composable
internal fun PillWords(words: String, filled: Boolean, modifier: Modifier = Modifier, tag: String = "") {
    OctaveText(words, OctaveType.label, modifier.clearAndSetSemantics { testTag = tag }, pillInk(filled), maxLines = 1)
}

@Composable
private fun PillCaret(filled: Boolean, tag: String = "") {
    Spacer(Modifier.width(Tokens.sysSpaceXs.tvDp))
    Icon(SharedR.drawable.ic_down, CHEVRON_SIZE.tvDp, pillInk(filled), Modifier.semantics { testTag = tag })
}

// A pill filled in the text tone has its words in the neutral ground, as More's do.
@Composable
private fun pillInk(filled: Boolean): Color =
    if (filled) tokenColor(Tokens.refColorAmbientNeutralGround) else OctaveColors.textPrimary

// Left and Right move along the line, Right stopping at its end and Left going on to the rail; Up stays, and Down goes
// to the card left.
private fun lineKey(event: KeyEvent, grid: GridState, pill: Pill, railEntry: FocusRequester?): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when (event.key) {
        Key.DirectionUp -> grid.stayInLine()
        Key.DirectionDown -> grid.leaveLineDown()
        Key.DirectionLeft -> (grid.pillBeside(pill, -1)?.let(grid.pills::getValue) ?: railEntry)?.requestFocus()
        Key.DirectionRight -> grid.pillBeside(pill, 1)?.let(grid.pills::getValue)?.requestFocus()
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
