package dev.octave.tv.grid

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import dev.octave.tv.NoChasing
import dev.octave.tv.moveToItem
import dev.octave.tv.showsWhole
import dev.octave.tv.title.TitleColoredFor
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
    val backdrop = rememberGridBackdrop(grid, largeText = large, reducedMotion = reducedMotion)

    TitleColoredFor(backdrop.shown.color) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Measured from the design's worst case, so that focus never changes it.
            // Large-text layouts keep the top safe inset outside their fit height (as the screen itself is padded).
            val fit = gridFit(if (large) maxHeight - Tokens.sysSpaceInsetY.tvDp else maxHeight)
            val fullPicture = fit.layout == GridLayout.FullPicture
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

            // Large-text plate follows focus once it has rested; full-picture title and year change immediately.
            val focused = grid.shown.getOrNull(grid.place)
            val tokens = OctaveTokens
            LaunchedEffect(focused) {
                val showing = focused ?: return@LaunchedEffect
                if (showing.id == grid.resting?.id) return@LaunchedEffect
                delay(tokens.sysMotionDurationDwell.toLong())
                grid.restOn(showing)
            }

            if (fullPicture) GridBackdrop(backdrop, largeText = false)

            val label = stringResource(grid.collection.heading)
            val contentTop = if (fullPicture) Modifier else Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp)
            Row(Modifier.fillMaxSize().then(contentTop)) {
                Column(Modifier.weight(1f).padding(end = INDEX_GAP)) {
                    if (fullPicture) {
                        Box(Modifier.height(fit.plateRoom).fillMaxWidth()) {
                            FilterLine(grid, Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp), fullPicture = true)
                            focused?.let {
                                FullPictureTitleBlock(it, Modifier.gridWordsFoot(GRID_FULL_WORDS_FOOT))
                            }
                        }
                    } else if (fit.layout == GridLayout.Plated) {
                        GridHeader(grid, fit.plateRoom)
                    }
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
                LetterIndex(
                    grid,
                    Modifier.indexPlacement(large, topInset = fullPicture),
                    overPicture = fullPicture && grid.showsPicture,
                )
            }
        }
    }
}

// Places the title and year block so its bottom sits at `footOffset` canvas px inside the header slot.
private fun Modifier.gridWordsFoot(footOffset: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val top = (footOffset.tvDp.roundToPx() - placeable.height).coerceAtLeast(0)
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place(0, top)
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
private fun Modifier.indexPlacement(large: Boolean, topInset: Boolean = false): Modifier {
    if (large) return padding(end = Tokens.sysSpaceInsetX.tvDp)
    val top = if (topInset) Tokens.sysSpaceInsetY.tvDp else 0.tvDp
    return padding(top = top, end = INDEX_END, bottom = Tokens.sysSpaceInsetY.tvDp)
}

internal fun KeyEvent.isVerticalPress(): Boolean = type == KeyEventType.KeyDown &&
    (key == Key.DirectionUp || key == Key.DirectionDown)
