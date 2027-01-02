package dev.octave.tv.grid

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.ProblemMessage
import dev.octave.tv.R
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp

// Where the words start under the line above the grid, in canvas pixels: a refusal's where every failed list's do.
private const val REFUSAL_UNDER_LINE = 90
private const val WORDS_UNDER_LINE = 66

// The sizes of the heading and its line, the gaps under each, and the button's room either side of its words.
private val headingStyle = OctaveType.label.copy(fontSize = 16.sp)
private val lineStyle = OctaveType.lead.copy(fontSize = 13.sp)
private const val LINE_GAP = 11
private const val BUTTON_GAP = 36
private const val BUTTON_PADDING = 40

// What stands under the line where there are no titles to show: why the list couldn't be loaded, or that the filters
// left none. Its one button asks again, or turns both filters off. `lineTop` is the room above the line.
@Composable
internal fun NoTitles(grid: GridState, server: String?, lineTop: Dp) {
    val titles = grid.list.titles
    if (titles == Loaded.Loading || grid.shown.isNotEmpty()) return
    val railEntry = LocalRailEntry.current
    val underLine = if (titles is Loaded.Problem) REFUSAL_UNDER_LINE else WORDS_UNDER_LINE
    Box(
        Modifier
            .padding(
                start = CONTENT_START.tvDp,
                top = (Tokens.sysSpaceInsetY + SORT_PILL_HEIGHT + underLine).tvDp + lineTop,
                end = Tokens.sysSpaceInsetX.tvDp,
            )
            .onFocusChanged { if (it.hasFocus) grid.focused(Spot.Action) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> grid.focusLine()
                    Key.DirectionLeft -> railEntry?.requestFocus()
                    Key.DirectionDown, Key.DirectionRight -> Unit
                    else -> return@onPreviewKeyEvent false
                }
                true
            },
    ) {
        if (titles is Loaded.Problem) {
            ProblemMessage(titles, server, grid.action, grid::retry)
        } else {
            NothingLeft(grid)
        }
    }
}

@Composable
private fun NothingLeft(grid: GridState) {
    val filters = grid.list.filters
    val words = if (grid.collection == Collection.Films) filmWords else showWords
    Column {
        OctaveText(nothingHeading(words, filters), headingStyle, Modifier.semantics { heading() })
        if (filters.notWatched) {
            Spacer(Modifier.height(LINE_GAP.tvDp))
            OctaveText(stringResource(R.string.empty_all_watched), lineStyle, color = OctaveColors.textSecondary)
        }
        Spacer(Modifier.height(BUTTON_GAP.tvDp))
        ShowAllButton(stringResource(words.showAll), grid)
    }
}

// As tall as the pills of the line above, and like them takes the ring alone.
@Composable
private fun ShowAllButton(words: String, grid: GridState) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .heightIn(min = SORT_PILL_HEIGHT.tvDp)
            .focusRequester(grid.action)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = words }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = grid::showAll)
            .focusRing(focused, OctaveColors.focusRing, corner = SORT_PILL_HEIGHT.tvDp / 2)
            .background(OctaveColors.surfaceControl, CircleShape)
            .padding(horizontal = BUTTON_PADDING.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillWords(words, filled = false)
    }
}

@Composable
private fun nothingHeading(words: NothingWords, filters: ListFilters): String {
    val genre = filters.genre ?: return stringResource(words.noneLeft)
    return stringResource(if (filters.notWatched) words.noneLeftInGenre else words.noneInGenre, genre)
}

private class NothingWords(
    @StringRes val noneLeft: Int,
    @StringRes val noneLeftInGenre: Int,
    @StringRes val noneInGenre: Int,
    @StringRes val showAll: Int,
)

private val filmWords = NothingWords(
    R.string.empty_films_left,
    R.string.format_empty_genre_films_left,
    R.string.format_empty_genre_films,
    R.string.action_show_all_films,
)
private val showWords = NothingWords(
    R.string.empty_shows_left,
    R.string.format_empty_genre_shows_left,
    R.string.format_empty_genre_shows,
    R.string.action_show_all_shows,
)
