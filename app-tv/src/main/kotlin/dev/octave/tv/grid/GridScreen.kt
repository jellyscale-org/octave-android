package dev.octave.tv.grid

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.rememberTextMeasurer
import dev.octave.tv.NoChasing
import dev.octave.tv.home.captionLines
import dev.octave.tv.moveToItem
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.tv.showsWhole
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private const val LARGE_TEXT_COLUMNS = 2
private const val GRID_READ_AFTER_LETTERS = 2f

// The 1920 by 1080 canvas the design measures on.
private const val CANVAS_HEIGHT = 1080

// The letters sit this far from the screen's edge, and the grid's controls end this far before them.
private val INDEX_END = 104.tvDp
private val INDEX_GAP = 32.tvDp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GridScreen(grid: GridState, onOpen: (id: String, name: String) -> Unit) {
    val large = isLargeText()
    val reducedMotion = isReducedMotion()
    val columns = if (large) LARGE_TEXT_COLUMNS else Tokens.sysLayoutColumns
    // Read inside the list's content, so that a list laid out at once after a filter has its new titles.
    val rows by remember(grid, columns) { derivedStateOf { grid.shown.chunked(columns) } }
    // At large text the controls are the list's first item, so that they can scroll away.
    val controlItems = if (large) 1 else 0

    // The item at the top of the list while a row has focus. The first row keeps the controls above it.
    fun topItem(row: Int): Int {
        if (row == 0) return 0
        return row + controlItems
    }

    // The plate heads the grid below large text, where the filters take its place above the grid instead; where nothing
    // fits, the plate gives way and the filters head the grid at 115% and above.
    val plated = !large
    val fit = if (plated) plateFit(grid, columns, rows) else null
    // A row comes to rest `m` under the plate's foot; under the filter line, a step's `l` above the first row.
    val firstGap = if (fit != null || large) Tokens.sysSpaceM else Tokens.sysSpaceL

    val list = remember(grid, columns) { LazyListState(topItem(grid.place / columns)) }
    val scope = rememberCoroutineScope()
    val scroller = remember(list) { RowScroller(list, scope, ::topItem) }
    val mover = remember(scroller, columns, large, reducedMotion) {
        ScreenMover(scroller, columns, large, reducedMotion, ::topItem)
    }
    SideEffect { grid.mover = mover }

    LaunchedEffect(grid) { grid.focusPlace() }
    LaunchedEffect(scroller, scroller.moves) {
        val focusedRow = grid.place / columns
        scroller.follow(focusedRow, reducedMotion, this)
        // A first row too tall to fit under the controls takes their place.
        if (large && focusedRow == 0 && !list.showsWhole(controlItems)) {
            list.moveToItem(controlItems, reducedMotion)
        }
    }
    // The clock moves on a minute at a time; with a time to finish by chosen, titles that no longer fit go.
    LaunchedEffect(grid) {
        while (true) {
            val before = grid.shown
            grid.tonight.tick()
            if (grid.shown != before) grid.keepPlace(before)
            delay(MINUTE_MILLIS - TonightClock.now() % MINUTE_MILLIS)
        }
    }

    // The plate follows focus once it has rested: a held key passes titles without changing it.
    val focused = grid.shown.getOrNull(grid.place)
    val tokens = OctaveTokens
    LaunchedEffect(focused) {
        val showing = focused ?: return@LaunchedEffect
        if (showing.id == grid.resting?.id) return@LaunchedEffect
        delay(tokens.sysMotionDurationDwell.toLong())
        grid.restOn(showing)
    }
    val plateShown = plated && grid.shown.isNotEmpty() && !grid.atControls

    val label = stringResource(grid.collection.heading)
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).padding(end = INDEX_GAP)) {
            if (fit != null) {
                GridHeader(grid, fit, plateShown)
            } else if (!large) {
                FilterLine(grid, Modifier.padding(start = Tokens.sysSpaceInsetX.tvDp))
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
                    // The gap above the first row, `m` under the plate; each row then sits `l` under the one above,
                    // and a row brought to the list's top keeps that same gap through the scroll.
                    contentPadding = PaddingValues(top = firstGap.tvDp, bottom = Tokens.sysSpaceInsetY.tvDp),
                    verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp),
                ) {
                    if (large) {
                        item { LargeTextControls(grid) }
                    }
                    gridRows(grid, { rows }, columns, list, controlItems, scroller, fit?.posterWidth, onOpen)
                    // Room for the last row to scroll up to where every focused row sits.
                    item { Spacer(Modifier.fillParentMaxHeight()) }
                }
            }
        }
        LetterIndex(grid, Modifier.indexPlacement(large))
    }
}

// What the plate and the grid take above the default text size, measured from the plate's words and the focused
// row's captions. At the default size the plate is its picture's height and the posters keep their width. Nothing when
// the row's captions pass the safe area even at three-quarter posters and three note lines: the plate gives way.
@Composable
private fun plateFit(grid: GridState, columns: Int, rows: List<List<SampleTitle>>): GridFit? {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val resting = grid.resting
    val captions = rows.getOrNull(grid.place / columns).orEmpty().map { title ->
        Caption(
            title = title.title,
            meta = metaLine(title, grid.tonight),
            metaStyle = metaStyle(title, grid.tonight),
            metaLines = metaLines(grid.tonight),
            hasPlace = title.place != null,
        )
    }
    val words = PlateWords(
        summary = summaryLine(grid),
        title = resting?.title.orEmpty(),
        facts = resting?.let { plateFacts(it, grid.tonight) }.orEmpty(),
        note = resting?.note,
    )
    val cardCaptionLines = captionLines()
    val plateMinHeight = with(density) { PLATE_HEIGHT.roundToPx() }
    val safeFoot = with(density) { (CANVAS_HEIGHT - Tokens.sysSpaceInsetY).tvDp.roundToPx() }
    return remember(captions, words, density.fontScale, density.density) {
        if (density.fontScale <= 1f) {
            GridFit(plateMinHeight, Tokens.sysSizePosterWidth, PLATE_NOTE_LINES)
        } else {
            fitPlateAndGrid(
                measurer = measurer,
                density = density,
                words = words,
                captions = captions,
                captionLines = cardCaptionLines,
                plateMinHeight = plateMinHeight,
                gapAboveGrid = Tokens.sysSpaceM,
                safeFoot = safeFoot,
            )
        }
    }
}

// The plate above the grid, or the filter line while one of its controls has focus. The line stays composed and
// readable while it is unseen, so that Up from the grid reaches it in the same step and a screen reader can reach the
// filters whenever it can reach them with the plate away.
@Composable
private fun GridHeader(grid: GridState, fit: GridFit, plateShown: Boolean) {
    Box(Modifier.heightIn(min = fit.plateHeight.tvDp)) {
        if (plateShown) grid.resting?.let { GridPlate(grid, it, fit.noteLines) }
        val hidden = if (plateShown) {
            Modifier.graphicsLayer { alpha = 0f }
        } else {
            Modifier
        }
        FilterLine(grid, hidden.padding(start = Tokens.sysSpaceInsetX.tvDp))
    }
}

// The letters run down the trailing edge from the filter line's top, beside the plate's picture, to the safe area's
// foot; at large text they sit beside the grid from its top.
private fun Modifier.indexPlacement(large: Boolean): Modifier {
    if (large) return padding(end = Tokens.sysSpaceInsetX.tvDp)
    return padding(end = INDEX_END, bottom = Tokens.sysSpaceInsetY.tvDp)
}

// At large text: the filter line, which scrolls away above the first title.
@Composable
private fun LargeTextControls(grid: GridState) {
    FilterLine(grid, Modifier.padding(start = Tokens.sysSpaceInsetX.tvDp))
}

private fun LazyListScope.gridRows(
    grid: GridState,
    rows: () -> List<List<SampleTitle>>,
    columns: Int,
    list: LazyListState,
    controlItems: Int,
    scroller: RowScroller,
    posterWidth: Int?,
    onOpen: (id: String, name: String) -> Unit,
) {
    val shown = rows()
    if (shown.isEmpty()) {
        item { NothingMatches(grid) }
        return
    }
    // Each row is known by its titles, so that a row changed by a filter or an order is a new item, composed with its
    // titles as soon as the list lays out, and its cards can take focus in the same step.
    itemsIndexed(shown, key = { _, titles -> titles.joinToString("\n") { it.id } }) { rowIndex, titles ->
        // A row that peeks past the safe area shows its pictures only.
        // shortcut: a large-text row taller than the safe area would show no words at all. No title comes near
        // that; scroll such a row by lines when real titles can.
        val whole by remember(list) { derivedStateOf { list.showsWhole(rowIndex + controlItems) } }
        GridRow(
            grid = grid,
            titles = titles,
            rowIndex = rowIndex,
            columns = columns,
            posterWidth = posterWidth,
            showWords = { whole },
            // Told before the grid's place moves to this row.
            onFocusRow = {
                val rowAtTop = (list.firstVisibleItemIndex - controlItems).coerceAtLeast(0)
                scroller.move(from = grid.place / columns, to = rowIndex, rowAtTop = rowAtTop)
            },
            onOpen = onOpen,
        )
    }
}

// A filter that finds nothing says so; All, the way back to everything, has focus.
@Composable
private fun NothingMatches(grid: GridState) {
    OctaveText(
        sharedWords(SharedR.string.empty_filtered, "kind" to grid.collection.kind),
        OctaveType.lead,
        Modifier.padding(start = Tokens.sysSpaceInsetX.tvDp, top = Tokens.sysSpaceM.tvDp),
    )
}

private fun KeyEvent.isVerticalPress(): Boolean = isPress(Key.DirectionUp) || isPress(Key.DirectionDown)

private fun KeyEvent.isPress(pressed: Key): Boolean = type == KeyEventType.KeyDown && key == pressed

@Composable
private fun GridRow(
    grid: GridState,
    titles: List<SampleTitle>,
    rowIndex: Int,
    columns: Int,
    posterWidth: Int?,
    showWords: () -> Boolean,
    onFocusRow: () -> Unit,
    onOpen: (id: String, name: String) -> Unit,
) {
    val large = columns == LARGE_TEXT_COLUMNS
    // The first poster's lifted ring reach: the row starts that far inside the safe area, so a lifted first
    // poster and its whole ring stay inside it. The reach is given back from the gaps between posters, spread
    // over them, so the row still ends at the grid's right edge.
    val posterCanvas = if (large) Tokens.sysLargeTextCardPosterWidth else (posterWidth ?: Tokens.sysSizePosterWidth)
    val reach = liftedRingReach(posterCanvas, PICTURE_LIFT)
    val gutter = Tokens.sysSpaceGutter - (reach + columns - 2) / (columns - 1)
    Row(
        Modifier
            // Every row is one full-width group. So a short last row is still the one below a card far to the
            // right, and Left and Right stop at a row's ends: no other row lies to either side.
            .fillMaxWidth()
            .padding(start = Tokens.sysSpaceInsetX.tvDp + reach.tvDp)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(gutter.tvDp),
    ) {
        titles.forEachIndexed { column, title ->
            // A card keeps its node, and so its focus, as titles move along the row.
            key(title.id) {
                GridCard(grid, title, rowIndex, column, titles.lastIndex, columns, posterWidth, showWords, onFocusRow) {
                    onOpen(title.id, title.title)
                }
            }
        }
        // At large text a lone last card keeps to its half of the row.
        if (large) {
            repeat(columns - titles.size) { Spacer(Modifier.weight(1f)) }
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
    posterWidth: Int?,
    showWords: () -> Boolean,
    onFocusRow: () -> Unit,
    onSelect: () -> Unit,
) {
    val index = rowIndex * columns + column
    val modifier = Modifier
        .focusRequester(grid.cards.getValue(title.id))
        .onPreviewKeyEvent {
            // Up from the first row reaches the quick filters, brought into view first.
            if (rowIndex != 0 || !it.isPress(Key.DirectionUp)) return@onPreviewKeyEvent false
            grid.focusFilters()
            true
        }
        .focusProperties {
            // Right from the last card of a row, even a short last row's, reaches the letters.
            if (column == 0) left = FocusRequester.Cancel
            if (column == lastColumn) right = grid.indexEntry() ?: FocusRequester.Cancel
        }
        .onFocusChanged {
            if (!it.isFocused) return@onFocusChanged
            onFocusRow()
            grid.focusedCard(index)
        }
        .semantics { collectionItemInfo = CollectionItemInfo(rowIndex, 1, column, 1) }
    if (columns == LARGE_TEXT_COLUMNS) {
        LargePosterCard(title, grid.tonight, showWords, onSelect, modifier.weight(1f))
    } else {
        PosterCard(title, grid.tonight, posterWidth, showWords, onSelect, modifier)
    }
}

// How the screen brings rows into view for the grid's state.
private class ScreenMover(
    private val scroller: RowScroller,
    private val columns: Int,
    private val large: Boolean,
    private val reducedMotion: Boolean,
    private val topItem: (row: Int) -> Int,
) : GridMover {
    override fun showTitle(index: Int) {
        val row = index / columns
        scroller.jumpTo(topItem(row))
        // At large text a first row too tall to fit under the controls takes their place.
        if (large && row == 0 && !scroller.list.showsWhole(1)) scroller.jumpTo(1)
    }

    override fun previewTitle(index: Int) = scroller.glideTo(topItem(index / columns), reducedMotion)

    override fun showControls() {
        if (large) scroller.jumpTo(0)
    }
}
