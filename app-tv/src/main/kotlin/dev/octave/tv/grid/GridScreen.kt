package dev.octave.tv.grid

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import dev.octave.tv.NoChasing
import dev.octave.tv.moveToItem
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.tv.showsWhole
import dev.octave.tv.title.TitleKind
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import dev.octave.design.OctaveTokensTvDark as Tokens

private const val GRID_READ_AFTER_LETTERS = 2f

// The letters sit this far from the screen's edge, and the grid's controls end this far before them.
private val INDEX_END = 104.tvDp
private val INDEX_GAP = 32.tvDp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GridScreen(
    grid: GridState,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    takesFocus: () -> Boolean = { true },
) {
    val large = isLargeText()
    val reducedMotion = isReducedMotion()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Measured from the design's worst case, so that focus never changes it.
        val fit = gridFit(maxHeight)
        val columns = fit.columns
        // Read inside the list's content, so that a list laid out at once after an order change has its new titles.
        val rows by remember(grid, columns) { derivedStateOf { grid.shown.chunked(columns) } }
        // One title a line: the sort line heads the list and scrolls away above the first title.
        val controlsInList = fit.layout == GridLayout.Lines
        val controlItems = if (controlsInList) 1 else 0

        // The item at the top of the list while a row has focus. The first row keeps the controls above it.
        fun topItem(row: Int): Int {
            if (row == 0) return 0
            return row + controlItems
        }

        val list = remember(grid, columns) { LazyListState(topItem(grid.place / columns)) }
        val scope = rememberCoroutineScope()
        val scroller = remember(list) { RowScroller(list, scope, ::topItem) }
        val mover = remember(scroller, columns, controlsInList, reducedMotion) {
            ScreenMover(scroller, columns, controlsInList, reducedMotion, ::topItem)
        }
        SideEffect { grid.mover = mover }

        LaunchedEffect(grid) { if (takesFocus()) grid.focusPlace() }
        LaunchedEffect(scroller, scroller.moves) {
            val focusedRow = grid.place / columns
            scroller.follow(focusedRow, reducedMotion, this)
            // A first row too tall to fit under the controls takes their place.
            if (controlsInList && focusedRow == 0 && !list.showsWhole(controlItems)) {
                list.moveToItem(controlItems, reducedMotion)
            }
        }

        // The plate follows focus once it has rested: a held key passes titles without changing it, and the screen
        // takes the colour of the title it shows.
        val focused = grid.shown.getOrNull(grid.place)
        val tokens = OctaveTokens
        LaunchedEffect(focused) {
            val showing = focused ?: return@LaunchedEffect
            if (showing.id == grid.resting?.id) return@LaunchedEffect
            delay(tokens.sysMotionDurationDwell.toLong())
            grid.restOn(showing)
        }

        val label = stringResource(grid.collection.heading)
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).padding(end = INDEX_GAP)) {
                if (fit.layout == GridLayout.Plated) GridHeader(grid, fit.plateRoom)
                CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
                    LazyColumn(
                        state = list,
                        modifier = Modifier
                            .weight(1f)
                            .onPreviewKeyEvent {
                                if (it.isVerticalPress()) scroller.catchUp()
                                false
                            }
                            .semantics {
                                contentDescription = label
                                collectionInfo = CollectionInfo(rows.size, columns)
                                // Read after the letters: a grid that keeps loading would leave them out of reach.
                                traversalIndex = GRID_READ_AFTER_LETTERS
                            },
                        // The room above each row, and above the grid, is the lifted ring plus its ground; the
                        // padding keeps it above the row at the list's top through every scroll.
                        contentPadding = PaddingValues(top = fit.roomAbove, bottom = Tokens.sysSpaceInsetY.tvDp),
                        verticalArrangement = Arrangement.spacedBy(fit.roomAbove),
                    ) {
                        if (controlsInList) {
                            item { FilterLine(grid) }
                        }
                        gridRows(grid, { rows }, columns, fit.layout, list, controlItems, scroller, fit.posterWidth, onOpen)
                        // Room for the last row to scroll up to where every focused row sits.
                        item { Spacer(Modifier.fillParentMaxHeight()) }
                    }
                }
                PrefetchUpcoming(grid, rows, columns, list, controlItems, fit.posterWidth)
            }
            LetterIndex(grid, Modifier.indexPlacement(large))
        }
    }
}

// The sort line, then the plate of the focused title under it.
@Composable
private fun GridHeader(grid: GridState, plateRoom: androidx.compose.ui.unit.Dp) {
    Column(Modifier.height(plateRoom).fillMaxWidth()) {
        FilterLine(grid)
        grid.resting?.let { GridPlate(it) }
    }
}

// The letters run down the trailing edge from the sort line's top to the safe area's foot; at large text they sit
// beside the grid from its top.
private fun Modifier.indexPlacement(large: Boolean): Modifier {
    if (large) return padding(end = Tokens.sysSpaceInsetX.tvDp)
    return padding(end = INDEX_END, bottom = Tokens.sysSpaceInsetY.tvDp)
}

internal fun KeyEvent.isVerticalPress(): Boolean = type == KeyEventType.KeyDown &&
    (key == Key.DirectionUp || key == Key.DirectionDown)
