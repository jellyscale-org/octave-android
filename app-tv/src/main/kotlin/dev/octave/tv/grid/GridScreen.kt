package dev.octave.tv.grid

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.NoChasing
import dev.octave.tv.home.captionLines
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.moveToItem
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.tv.showsWhole
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.capTopBelow
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private const val LARGE_TEXT_COLUMNS = 2
private const val GRID_READ_AFTER_LETTERS = 2f

// The 1920 by 1080 canvas the design measures on.
internal const val CANVAS_WIDTH = 1920

// The sort line is its pill's height, which the plate's room is measured over.
internal val SORT_LINE_HEIGHT = SORT_PILL_HEIGHT.tvDp

// The letters sit this far from the screen's edge, and the grid's controls end this far before them.
private val INDEX_END = 104.tvDp
private val INDEX_GAP = 32.tvDp

// The ground a focused picture's lifted ring keeps from anything above it, the plate's words included: the design's
// 16 px of the 1920 by 1080 canvas, reserved so that nothing above moves.
internal const val LIFT_CLEARANCE = 16

// The room a card's caption takes under its picture at the default text size: `l` to the title's cap line, up to two
// lines of the title, `s` to the year's cap line, and the year's line ending on its last baseline.
internal val CAPTION_ROOM = (Tokens.sysSpaceL +
    (2 * Tokens.sysTypeCardTitleFontSize * Tokens.sysTypeCardTitleLineHeight).roundToInt() +
    Tokens.sysSpaceS +
    (Tokens.sysTypeMetaFontSize * Tokens.sysTypeMetaLineHeight).roundToInt()).tvDp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GridScreen(grid: GridState, onOpen: (id: String, name: String) -> Unit) {
    val large = isLargeText()
    val reducedMotion = isReducedMotion()
    val columns = if (large) LARGE_TEXT_COLUMNS else Tokens.sysLayoutColumns
    // Read inside the list's content, so that a list laid out at once after an order change has its new titles.
    val rows by remember(grid, columns) { derivedStateOf { grid.shown.chunked(columns) } }
    // At large text the controls are the list's first item, so that they can scroll away.
    val controlItems = if (large) 1 else 0

    // The item at the top of the list while a row has focus. The first row keeps the controls above it.
    fun topItem(row: Int): Int {
        if (row == 0) return 0
        return row + controlItems
    }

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

    // The plate follows focus once it has rested: a held key passes titles without changing it, and the screen takes
    // the colour of the title it shows.
    val focused = grid.shown.getOrNull(grid.place)
    val tokens = OctaveTokens
    LaunchedEffect(focused) {
        val showing = focused ?: return@LaunchedEffect
        if (showing.id == grid.resting?.id) return@LaunchedEffect
        delay(tokens.sysMotionDurationDwell.toLong())
        grid.restOn(showing)
    }

    val label = stringResource(grid.collection.heading)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fit = rowFit(grid, rows, maxHeight, large)
        // The room every row keeps above its pictures, so a lifted poster at the list's top draws its whole ring.
        val ringRoom = fit.ringRoom
        // At large text there is no plate: the sort line heads the grid, and scrolls away with the first row.
        val plateRoom = if (large) {
            0.dp
        } else {
            (maxHeight - Tokens.sysSpaceInsetY.tvDp - fit.ringRoom - fit.rowHeight).coerceAtLeast(0.dp)
        }
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).padding(end = INDEX_GAP)) {
                if (!large) GridHeader(grid, plateRoom)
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
                        // Each row sits `l` under the one above; above the row at the list's top is the room a
                        // lifted picture and its ring take, which the padding keeps at every scroll.
                        contentPadding = PaddingValues(top = ringRoom, bottom = Tokens.sysSpaceInsetY.tvDp),
                        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp),
                    ) {
                        if (large) {
                            item { FilterLine(grid, Modifier.padding(start = Tokens.sysSpaceInsetX.tvDp)) }
                        }
                                        gridRows(grid, { rows }, columns, list, controlItems, scroller, fit.posterWidth, onOpen)
                        // Room for the last row to scroll up to where every focused row sits.
                        item { Spacer(Modifier.fillParentMaxHeight()) }
                    }
                }
            }
            LetterIndex(grid, Modifier.indexPlacement(large))
        }
    }
}

// How one row of the grid is drawn: the poster width it takes and the room its pictures and captions take.
private data class RowFit(val posterWidth: Int, val rowHeight: Dp, val ringRoom: Dp)

// A card's caption as the row draws it.
private data class RowCaption(val title: String, val meta: String)

// The poster width and row height above the default text size: the largest of the even widths from the design's down to
// three quarters that keeps the focused row's pictures and captions inside the safe foot under the plate. At the
// default size the posters keep the design's width, and the row keeps room for a second line of its title.
@Composable
private fun rowFit(grid: GridState, rows: List<List<SampleTitle>>, height: Dp, large: Boolean): RowFit {
    val density = LocalDensity.current
    val full = if (large) Tokens.sysLargeTextCardPosterWidth else Tokens.sysSizePosterWidth
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val lines = captionLines()
    val captions = if (large) {
        emptyList()
    } else {
        rows.getOrNull(grid.place / Tokens.sysLayoutColumns).orEmpty().map { RowCaption(it.title, metaLine(it)) }
    }
    val safeFoot = with(density) { (height - Tokens.sysSpaceInsetY.tvDp).roundToPx() }
    val plateNeeds = with(density) { SORT_LINE_HEIGHT.roundToPx() } +
        plateWordsBottom(grid.resting, measurer, density)
    val clearance = with(density) { LIFT_CLEARANCE.tvDp.roundToPx() }
    val narrowest = full * 3 / 4
    val poster = remember(captions, lines, safeFoot, plateNeeds, density.fontScale, full) {
        if (large || density.fontScale <= 1f) return@remember full
        (full downTo narrowest step 2).firstOrNull { candidate ->
            val ring = with(density) { ringRoomCanvas(candidate).tvDp.roundToPx() }
            // One canvas pixel more than the rule asks keeps it whole through the rounding of the laid-out heights.
            plateNeeds + clearance + ring + rowHeight(candidate, captions, lines, measurer, density) <= safeFoot - 1
        } ?: narrowest
    }
    val ring = with(density) { ringRoomCanvas(poster) }
    val row = remember(poster, captions, lines, density.fontScale) {
        if (large) return@remember 0
        if (density.fontScale <= 1f) {
            // Room for the title's second line is kept whether or not this row needs it, so a row never moves.
            with(density) { (pictureHeight(poster.tvDp, wide = false) + CAPTION_ROOM).roundToPx() }
        } else {
            rowHeight(poster, captions, lines, measurer, density)
        }
    }
    return RowFit(
        posterWidth = poster,
        rowHeight = with(density) { row.toDp() },
        ringRoom = ring.tvDp,
    )
}

// How far a lifted poster `posterWidth` wide and its ring reach above the row's pictures, in canvas pixels.
private fun Density.ringRoomCanvas(posterWidth: Int): Int =
    liftedRingReach(pictureHeight(posterWidth.tvDp, wide = false), PICTURE_LIFT)

// A row's pictures and the tallest caption under them, in pixels.
private fun rowHeight(
    posterWidth: Int,
    captions: List<RowCaption>,
    lines: Int,
    measurer: TextMeasurer,
    density: Density,
): Int {
    val picture = with(density) { pictureHeight(posterWidth.tvDp, wide = false).roundToPx() }
    val caption = captions.maxOfOrNull { captionHeight(it, posterWidth, lines, measurer, density) } ?: 0
    return picture + caption
}

// A caption as a card draws it: `l` to the title's cap line, up to its lines of title, `s` to the year's, ending on the
// year's last baseline.
private fun captionHeight(caption: RowCaption, width: Int, lines: Int, measurer: TextMeasurer, density: Density): Int {
    val bounds = Constraints(maxWidth = width)
    val title = measurer.measure(caption.title, OctaveType.cardTitle, maxLines = lines, constraints = bounds)
    val meta = measurer.measure(caption.meta, OctaveType.meta, constraints = bounds)
    return boxHeight(density, Tokens.sysSpaceL.tvDp, OctaveType.cardTitle, title) +
        boxHeight(density, Tokens.sysSpaceS.tvDp, OctaveType.meta, meta)
}

// How far the plate's words reach under the sort line, as the plate draws them: `xl` to the title's cap line, the
// title at the step it takes, the facts beside it on its baseline, in pixels.
@Composable
private fun plateWordsBottom(resting: SampleTitle?, measurer: TextMeasurer, density: Density): Int {
    if (resting == null) return 0
    val room = with(density) { (CANVAS_WIDTH - 2 * Tokens.sysSpaceInsetX).tvDp.roundToPx() }
    val facts = measurer.measure(plateFacts(resting), OctaveType.body, maxLines = 1, constraints = Constraints(maxWidth = room))
    val gap = with(density) { (Tokens.sysSpaceL + Tokens.sysSpaceL).tvDp.roundToPx() }
    val titleRoom = (room - facts.size.width - gap).coerceAtLeast(room / 2)
    val style = plateTitleStyle(resting.title, OctaveType.hero, measurer, titleRoom)
    val title = measurer.measure(resting.title, style, maxLines = 1, constraints = Constraints(maxWidth = titleRoom))
    // The facts' cap line sits as far above their baseline as the title's does above theirs, so both baselines meet;
    // their line's leading reaches lower than the title's, so either box may be the lower one.
    val factsGap = PLATE_WORDS_GAP + with(density) { capHeightCanvas(style) - capHeightCanvas(OctaveType.body) }.tvDp
    val titleBottom = density.capTopBelow(PLATE_WORDS_GAP, style, title.firstBaseline.roundToInt()) + title.size.height
    val factsBottom = density.capTopBelow(factsGap, OctaveType.body, facts.firstBaseline.roundToInt()) + facts.size.height
    return maxOf(titleBottom, factsBottom)
}

// A text's box as `capLineBelow` lays it out: `gap` over its cap line, ending on its last baseline.
private fun boxHeight(density: Density, gap: Dp, style: TextStyle, text: androidx.compose.ui.text.TextLayoutResult): Int {
    val top = density.capTopBelow(gap, style, text.firstBaseline.roundToInt())
    return top + text.lastBaseline.roundToInt()
}

// The sort line, then the plate of the focused title under it.
@Composable
private fun GridHeader(grid: GridState, height: Dp) {
    Column(Modifier.height(height).fillMaxWidth()) {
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

private fun LazyListScope.gridRows(
    grid: GridState,
    rows: () -> List<List<SampleTitle>>,
    columns: Int,
    list: LazyListState,
    controlItems: Int,
    scroller: RowScroller,
    posterWidth: Int,
    onOpen: (id: String, name: String) -> Unit,
) {
    val shown = rows()
    if (shown.isEmpty()) return
    // Each row is known by its titles, so that a row changed by an order is a new item, composed with its titles as
    // soon as the list lays out, and its cards can take focus in the same step.
    itemsIndexed(shown, key = { _, titles -> titles.joinToString("\n") { it.id } }) { rowIndex, titles ->
        // A row that peeks past the safe area shows its pictures only, but the row with focus keeps its captions:
        // focus rests only on a card in view, and its words are never hidden while the grid comes to rest.
        // shortcut: a large-text row taller than the safe area would show no words at all. No title comes near
        // that; scroll such a row by lines when real titles can.
        val whole by remember(list) { derivedStateOf { list.showsWhole(rowIndex + controlItems) } }
        GridRow(
            grid = grid,
            titles = titles,
            rowIndex = rowIndex,
            columns = columns,
            posterWidth = posterWidth,
            showWords = { whole || rowIndex == grid.place / columns },
            // Told before the grid's place moves to this row.
            onFocusRow = {
                val rowAtTop = (list.firstVisibleItemIndex - controlItems).coerceAtLeast(0)
                scroller.move(from = grid.place / columns, to = rowIndex, rowAtTop = rowAtTop)
            },
            onOpen = onOpen,
        )
    }
}

private fun KeyEvent.isVerticalPress(): Boolean = isPress(Key.DirectionUp) || isPress(Key.DirectionDown)

private fun KeyEvent.isPress(pressed: Key): Boolean = type == KeyEventType.KeyDown && key == pressed

@Composable
private fun GridRow(
    grid: GridState,
    titles: List<SampleTitle>,
    rowIndex: Int,
    columns: Int,
    posterWidth: Int,
    showWords: () -> Boolean,
    onFocusRow: () -> Unit,
    onOpen: (id: String, name: String) -> Unit,
) {
    val large = columns == LARGE_TEXT_COLUMNS
    // The first poster's lifted ring reach: the row starts that far inside the safe area, so a lifted first
    // poster and its whole ring stay inside it. The reach is given back from the gaps between posters, spread
    // over them, so the row still ends at the grid's right edge.
    val reach = liftedRingReach(posterWidth, PICTURE_LIFT)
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
    posterWidth: Int,
    showWords: () -> Boolean,
    onFocusRow: () -> Unit,
    onSelect: () -> Unit,
) {
    val index = rowIndex * columns + column
    val modifier = Modifier
        .focusRequester(grid.cards.getValue(title.id))
        .onPreviewKeyEvent {
            // Up from the first row reaches the sort line, brought into view first.
            if (rowIndex != 0 || !it.isPress(Key.DirectionUp)) return@onPreviewKeyEvent false
            grid.focusLine()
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
        LargePosterCard(title, showWords, onSelect, modifier.weight(1f))
    } else {
        PosterCard(title, posterWidth, showWords, onSelect, modifier)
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
