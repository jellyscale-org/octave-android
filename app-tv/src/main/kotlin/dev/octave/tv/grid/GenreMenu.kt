package dev.octave.tv.grid

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import dev.octave.tv.R
import dev.octave.tv.rememberKeptWhole
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.title.HEADING_SIZE
import dev.octave.tv.title.HIDDEN_FADE
import dev.octave.tv.title.MENU_HEADING_GAP
import dev.octave.tv.title.MENU_ICON_SIZE
import dev.octave.tv.title.MENU_PADDING
import dev.octave.tv.title.MENU_RING_REACH
import dev.octave.tv.title.MENU_ROW_GAP
import dev.octave.tv.title.MenuPanel
import dev.octave.tv.title.MenuRow
import dev.octave.tv.title.fadesWhereHidden
import dev.octave.tv.title.menuPlace
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp

private const val GENRES_WIDTH = 560
private val GENRE_ROW_HEIGHT = Tokens.sysSizeControl.tvDp

// Where the menu is cut, it ends this far below the middle of a row's words, so the cut row shows that more follow.
private val PAST_MIDDLE = 12.tvDp

private val headingStyle = OctaveType.body.copy(fontSize = (HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold)
private val chosenStyle = OctaveType.body.copy(fontWeight = FontWeight.SemiBold)

// The library's genres, in the menu under their pill: Any genre, then each in the server's order, the one in use checked
// and focused as the menu opens. Presses wait until then.
@Composable
internal fun GenreMenu(grid: GridState) {
    if (grid.openMenu != Pill.Genre) return
    val pill = grid.boundsOf(Pill.Genre) ?: return
    val genres = remember(grid) { listOf(null) + grid.list.genres }
    val rows = remember(genres) { genres.map { FocusRequester() } }
    val chosen = genres.indexOf(grid.list.filters.genre).coerceAtLeast(0)
    val openGate = rememberOpenGate()
    LaunchedEffect(grid) {
        try {
            withFrameNanos {}
            rows[chosen].requestFocus()
        } finally {
            openGate()
        }
    }
    val heading = sharedWords(SharedR.string.details_genre)
    val names = genres.map { it ?: stringResource(R.string.filter_any_genre) }
    val opening = menuOpening(pill, heading, names, chosen)
    UnderPill(pill, open = true, face = { GenrePillWords(grid.list.filters.genre, filled = true) }) { origin ->
        MenuPanel(
            pill,
            origin,
            GENRES_WIDTH.tvDp,
            heading,
            PaddingValues(start = MENU_PADDING, top = MENU_PADDING, end = MENU_PADDING),
            holdsFocus = { grid.openMenu == Pill.Genre },
        ) {
            OctaveText(
                heading,
                headingStyle,
                Modifier
                    .padding(start = Tokens.sysSpaceM.tvDp, bottom = MENU_HEADING_GAP - MENU_RING_REACH)
                    .semantics { heading() },
            )
            GenreRows(opening) {
                names.forEachIndexed { index, name ->
                    val inUse = index == chosen
                    MenuRow(
                        rows[index],
                        name,
                        onFocused = { grid.focused(Spot.InMenu) },
                        onClick = { grid.chooseGenre(genres[index]) },
                        selected = inUse,
                    ) {
                        OctaveText(name, if (inUse) chosenStyle else OctaveType.body, Modifier.weight(1f))
                        if (inUse) Icon(SharedR.drawable.ic_check, MENU_ICON_SIZE.tvDp, OctaveColors.textPrimary)
                    }
                }
            }
        }
    }
}

// The rows, as tall and scrolled as far as the menu opened. They run to its foot, its bottom padding within the scroll.
// Moving past the last whole row scrolls one row, so the foot always cuts the next one at the same place.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GenreRows(opening: MenuOpening, rows: @Composable () -> Unit) {
    val density = LocalDensity.current
    val scroll = rememberScrollState(opening.scroll)
    val roomBelow = MENU_ROW_GAP + GENRE_ROW_HEIGHT / 2 + PAST_MIDDLE
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberKeptWhole(HIDDEN_FADE, roomBelow)) {
        Column(
            Modifier
                .heightIn(max = with(density) { opening.height.toDp() })
                .fadesWhereHidden(scroll, OctaveColors.surfaceRaised)
                .verticalScroll(scroll)
                .padding(top = MENU_RING_REACH, bottom = MENU_PADDING),
            verticalArrangement = Arrangement.spacedBy(MENU_ROW_GAP),
        ) { rows() }
    }
}

// How the menu opens under its pill, from the room there and how tall each name stands at this text size.
@Composable
private fun menuOpening(pill: Rect, heading: String, names: List<String>, chosen: Int): MenuOpening {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(pill, heading, names, chosen, density) {
        with(density) {
            val rowWidth = GENRES_WIDTH.tvDp - MENU_PADDING * 2 - Tokens.sysSpaceM.tvDp * 2
            val rows = names.mapIndexed { index, name ->
                val inUse = index == chosen
                val width = if (inUse) rowWidth - MENU_ICON_SIZE.tvDp else rowWidth
                val words = measurer.measure(
                    name,
                    if (inUse) chosenStyle else OctaveType.body,
                    constraints = Constraints(maxWidth = width.roundToPx()),
                )
                val height = maxOf(words.size.height, GENRE_ROW_HEIGHT.roundToPx())
                val firstLine = (words.getLineTop(0) + words.getLineBottom(0)).toInt() / 2
                MenuRowSize(height, (height - words.size.height) / 2 + firstLine)
            }
            val headingHeight = measurer.measure(heading, headingStyle).size.height +
                (MENU_PADDING + MENU_HEADING_GAP - MENU_RING_REACH).roundToPx()
            openingOf(
                rows,
                chosen,
                room = menuPlace(pill, tallest = 0f).room.toInt() - headingHeight,
                top = MENU_RING_REACH.roundToPx(),
                gap = MENU_ROW_GAP.roundToPx(),
                foot = MENU_PADDING.roundToPx(),
                pastMiddle = PAST_MIDDLE.roundToPx(),
                oneLineRow = GENRE_ROW_HEIGHT.roundToPx(),
            )
        }
    }
}
