package dev.octave.tv.grid

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.prefetchWindow
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.showsWhole
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.WatchedMenuItem
import dev.octave.tv.title.titleKind
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isScreenReaderOn
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.LocalTakesOver
import dev.octave.design.OctaveTokensTvDark as Tokens

private const val GRID_PREFETCH_AHEAD = 6

// The grid's rows: a row of posters with their captions, or at the largest text one title a line with its words beside
// its poster. Each row is one item of the list, keyed by its titles.
internal fun LazyListScope.gridRows(
    grid: GridState,
    rows: () -> List<List<SampleTitle>>,
    columns: Int,
    layout: GridLayout,
    list: LazyListState,
    controlItems: Int,
    scroller: RowScroller,
    posterWidth: Int,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    watchedOverrides: Map<String, Boolean> = emptyMap(),
    onHoldWatched: ((WatchedMenuItem, openedByHold: Boolean) -> Unit)? = null,
) {
    val shown = rows()
    if (shown.isEmpty()) return
    // Each row is known by its titles, so that a row changed by an order is a new item, composed with its titles as
    // soon as the list lays out, and its cards can take focus in the same step.
    itemsIndexed(shown, key = { _, titles -> titles.joinToString("\n") { it.id } }) { rowIndex, titles ->
        // A row that peeks past the safe area shows its pictures only, but the row with focus keeps its words:
        // focus rests only on a card in view, and its words are never hidden while the grid comes to rest.
        val whole by remember(list) { derivedStateOf { list.showsWhole(rowIndex + controlItems) } }
        GridRow(
            grid = grid,
            titles = titles,
            rowIndex = rowIndex,
            columns = columns,
            layout = layout,
            posterWidth = posterWidth,
            showWords = { whole || rowIndex == grid.place / columns },
            // Told before the grid's place moves to this row.
            onFocusRow = {
                val rowAtTop = (list.firstVisibleItemIndex - controlItems).coerceAtLeast(0)
                scroller.move(from = grid.place / columns, to = rowIndex, rowAtTop = rowAtTop)
            },
            onOpen = onOpen,
            watchedOverrides = watchedOverrides,
            onHoldWatched = onHoldWatched,
        )
    }
}

// Where a row's first poster starts and the gap between posters: a poster's lifted ring takes its reach from the safe
// area's edge and gives it back from the gaps, spread over them, so that a row still ends at the grid's right edge.
// A row's placeholders stand where its posters will (`GridLoading`).
internal class GridRowPlace(val start: Dp, val gutter: Dp)

internal fun gridRowPlace(posterWidth: Int, columns: Int, fullPicture: Boolean = false): GridRowPlace {
    if (fullPicture) {
        return GridRowPlace(start = CONTENT_START.tvDp, gutter = GRID_FULL_POSTER_GAP.tvDp)
    }
    val reach = liftedRingReach(posterWidth, PICTURE_LIFT)
    val gutter = if (columns < 2) Tokens.sysSpaceGutter else Tokens.sysSpaceGutter - (reach + columns - 2) / (columns - 1)
    return GridRowPlace(start = (CONTENT_START + reach).tvDp, gutter = gutter.tvDp)
}

@Composable
private fun GridRow(
    grid: GridState,
    titles: List<SampleTitle>,
    rowIndex: Int,
    columns: Int,
    layout: GridLayout,
    posterWidth: Int,
    showWords: () -> Boolean,
    onFocusRow: () -> Unit,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    watchedOverrides: Map<String, Boolean> = emptyMap(),
    onHoldWatched: ((WatchedMenuItem, openedByHold: Boolean) -> Unit)? = null,
) {
    // The first poster's lifted ring reach: the row starts that far past the content's start, so a lifted first
    // poster and its whole ring stay clear of the rail.
    val place = gridRowPlace(posterWidth, columns, fullPicture = layout == GridLayout.FullPicture)
    val start = place.start
    if (layout == GridLayout.Lines) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = start)
                .focusGroup(),
        ) {
            GridCard(grid, titles.first(), rowIndex, 0, 0, columns, layout, posterWidth, showWords, onFocusRow, watchedOverrides, onHoldWatched) {
                onOpen(titles.first().id, titles.first().title, titles.first().titleKind())
            }
        }
        return
    }
    // The reach is given back from the gaps between posters, spread over them, so the row still ends at the grid's
    // right edge.
    val gutter = place.gutter
    Row(
        Modifier
            // Every row is one full-width group. So a short last row is still the one below a card far to the
            // right, and Left and Right stop at a row's ends: no other row lies to either side.
            .fillMaxWidth()
            .padding(start = start)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(gutter),
    ) {
        titles.forEachIndexed { column, title ->
            // A card keeps its node, and so its focus, as titles move along the row.
            key(title.id) {
                GridCard(grid, title, rowIndex, column, titles.lastIndex, columns, layout, posterWidth, showWords, onFocusRow, watchedOverrides, onHoldWatched) {
                    onOpen(title.id, title.title, title.titleKind())
                }
            }
        }
    }
}

@Composable
private fun RowScope.GridCard(
    grid: GridState,
    title: SampleTitle,
    rowIndex: Int,
    column: Int,
    lastColumn: Int,
    columns: Int,
    layout: GridLayout,
    posterWidth: Int,
    showWords: () -> Boolean,
    onFocusRow: () -> Unit,
    watchedOverrides: Map<String, Boolean> = emptyMap(),
    onHoldWatched: ((WatchedMenuItem, openedByHold: Boolean) -> Unit)? = null,
    onSelect: () -> Unit,
) {
    val index = rowIndex * columns + column
    val railEntry = LocalRailEntry.current
    val modifier = Modifier
        .focusRequester(grid.cards.getValue(title.id))
        .onPreviewKeyEvent {
            // Up from the first row reaches the sort line, brought into view first.
            if (rowIndex != 0 || !it.isPress(Key.DirectionUp)) return@onPreviewKeyEvent false
            grid.focusLine()
            true
        }
        .focusProperties {
            // Right from the last card of a row, even a short last row's, reaches the letters. Left from the first
            // card reaches the rail.
            if (column == 0) left = railEntry ?: FocusRequester.Cancel
            if (column == lastColumn) right = grid.indexEntry() ?: FocusRequester.Cancel
        }
        .onFocusChanged {
            if (!it.isFocused) return@onFocusChanged
            onFocusRow()
            grid.focusedCard(index)
        }
        .semantics { collectionItemInfo = CollectionItemInfo(rowIndex, 1, column, 1) }
    val holdRingIndex = if (isScreenReaderOn()) grid.letterHold.holdRingIndex else null
    val takesOver = (LocalTakesOver.current && grid.spot == Spot.Card && index == grid.place) || index == holdRingIndex
    val suppressOwnRing = holdRingIndex != null && index != holdRingIndex
    if (layout == GridLayout.Lines) {
        LineCard(title, posterWidth, showWords, onSelect, modifier.weight(1f), takesOver)
    } else {
        PosterCard(
            title,
            posterWidth,
            showWords,
            onSelect,
            modifier,
            takesOver = takesOver,
            showCaption = layout != GridLayout.FullPicture,
            suppressFocusRing = suppressOwnRing,
            watchedState = watchedOverrides[title.id],
            onHoldWatched = onHoldWatched,
        )
    }
}

// How the screen brings rows into view for the grid's state.
internal class ScreenMover(
    private val scroller: RowScroller,
    private val columns: Int,
    private val controlsInList: Boolean,
    private val reducedMotion: Boolean,
    private val topItem: (row: Int) -> Int,
) : GridMover {
    override fun showTitle(index: Int) {
        val row = index / columns
        scroller.jumpTo(topItem(row))
        // Where the sort line heads the list, a first row too tall to fit under it takes its place.
        if (controlsInList && row == 0 && !scroller.list.showsWhole(1)) scroller.jumpTo(1)
    }

    override fun previewTitle(index: Int) = scroller.glideTo(topItem(index / columns), reducedMotion)

    override fun showControls() {
        if (controlsInList) scroller.jumpTo(0)
    }

    override fun isTitleVisible(index: Int): Boolean {
        val targetItem = topItem(index / columns)
        return scroller.list.layoutInfo.visibleItemsInfo.any { it.index == targetItem }
    }
}

@Composable
internal fun PrefetchUpcoming(
    grid: GridState,
    rows: List<List<SampleTitle>>,
    columns: Int,
    list: LazyListState,
    controlItems: Int,
    posterWidth: Int,
) {
    val source = LocalPictureSource.current
    val density = LocalDensity.current
    val width = posterWidth.tvDp
    val height = pictureHeight(width, wide = false)
    val pixels = with(density) { width.roundToPx() to height.roundToPx() }
    LaunchedEffect(source.server, grid, rows, columns, list, controlItems, pixels) {
        if (rows.isEmpty() || columns <= 0) return@LaunchedEffect
        val wanted = snapshotFlow {
            val focusedRow = grid.place / columns
            val lastVisibleRow = ((list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: (focusedRow + controlItems)) - controlItems)
                .coerceAtLeast(focusedRow)
            buildSet {
                for (title in rows.drop(lastVisibleRow + 1).flatten().take(GRID_PREFETCH_AHEAD)) {
                    val poster = title.poster ?: continue
                    add(DrawnPicture(poster, pixels.first, pixels.second))
                }
            }
        }
        prefetchWindow(source, wanted)
    }
}

private fun KeyEvent.isPress(pressed: Key): Boolean = type == KeyEventType.KeyDown && key == pressed
