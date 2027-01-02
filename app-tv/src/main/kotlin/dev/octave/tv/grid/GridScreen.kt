package dev.octave.tv.grid

import android.view.KeyEvent as AndroidKeyEvent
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.octave.tv.NoChasing
import dev.octave.tv.R
import dev.octave.tv.home.LocalHeldDirectionKeys
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.library.nextFilmMarkBatch
import dev.octave.tv.moveToItem
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.sharedWords
import dev.octave.tv.showsWhole
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.SingleWatchedMenuOverlay
import dev.octave.tv.title.SingleWatchedMenuState
import dev.octave.tv.title.TitleColoredFor
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.WatchedMenuItem
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.isScreenReaderOn
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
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
    server: String? = null,
) {
    val large = isLargeText()
    val reducedMotion = isReducedMotion()
    val screenReader = isScreenReaderOn()
    val heldKeys = LocalHeldDirectionKeys.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val backdrop = rememberGridBackdrop(grid, largeText = large, reducedMotion = reducedMotion)
    val pictureMarks = LocalPictureMarks.current
    val pictureLimit = LocalPictureLimit.current()
    if (grid.collection == Collection.Films && pictureMarks != null) {
        val visitTried = remember(grid) { mutableSetOf<String>() }
        LaunchedEffect(grid, pictureMarks, pictureMarks.contextVersion, pictureLimit) {
            if (pictureLimit != null) return@LaunchedEffect
            snapshotFlow { grid.place to grid.shown }
                .conflate()
                .collect { (place, shown) ->
                    val batch = nextFilmMarkBatch(shown, place, shouldSkip = { pictureMarks.shouldSkip(it, visitTried) })
                    if (batch.isNotEmpty()) pictureMarks.request(batch, visitTried)
                }
        }
    }
    val setWatched = LocalSetTitleWatched.current
    val filmMenu = remember(grid) { SingleWatchedMenuState() }
    val watchedOverrides = remember(grid, grid.list.answers) { mutableStateMapOf<String, Boolean>() }
    var menuClosedFocus by remember(grid) { mutableIntStateOf(0) }
    LaunchedEffect(menuClosedFocus) {
        if (menuClosedFocus == 0) return@LaunchedEffect
        withFrameNanos {}
        grid.focusPlace()
    }
    val onHoldFilm: ((WatchedMenuItem, Boolean) -> Unit)? = if (setWatched != null && grid.collection == Collection.Films) {
        { item, byHold -> filmMenu.open(item, openedByHold = byHold) }
    } else {
        null
    }
    var heldPosterWidth by remember(grid) { mutableIntStateOf(GRID_FULL_POSTER_WIDTH) }
    Box(Modifier.fillMaxSize()) {

    TitleColoredFor(backdrop.shown.color) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Measured from the design's worst case, so that focus never changes it.
            // Large-text layouts keep the top safe inset outside their fit height (as the screen itself is padded).
            val fit = gridFit(if (large) maxHeight - Tokens.sysSpaceInsetY.tvDp else maxHeight)
            val fullPicture = fit.layout == GridLayout.FullPicture
            val columns = fit.columns
            val letterHoldEnabled = fit.layout != GridLayout.Lines && grid.sort.byTitle
            SideEffect { heldPosterWidth = fit.posterWidth }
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
            LaunchedEffect(grid, grid.list.answers) { grid.answered(takesFocus) }
            LaunchedEffect(scroller, scroller.moves) {
                val focusedRow = grid.place / columns
                scroller.follow(focusedRow, reducedMotion, this)
                // A first row too tall to fit under the controls takes their place.
                if (controlsInList && focusedRow == 0 && !list.showsWhole(controlItems)) {
                    list.moveToItem(controlItems, reducedMotion)
                }
            }

            val currentReduced by rememberUpdatedState(reducedMotion)
            val currentReader by rememberUpdatedState(screenReader)
            val currentColumns by rememberUpdatedState(columns)
            LaunchedEffect(grid, grid.letterHold.needsClock) {
                if (!grid.letterHold.needsClock) return@LaunchedEffect
                while (grid.letterHold.needsClock) {
                    withFrameMillis { frameMs ->
                        grid.letterHold.onFrame(frameMs) { direction ->
                            grid.stepLetterByHold(direction, currentColumns, currentReduced, currentReader)
                        }
                    }
                }
            }

            // Focus after a deferred screen-reader announcement so the letter and count read before the title.
            LaunchedEffect(grid, grid.letterHold.pendingFocusIndex) {
                val target = grid.letterHold.pendingFocusIndex ?: return@LaunchedEffect
                withFrameNanos {}
                grid.letterHold.consumePendingFocus()
                grid.focusCard(target)
            }

            // Releases a hold if the original card scrolled off screen while a screen reader was active.
            var sawKeyHeld by remember { mutableStateOf(false) }
            LaunchedEffect(heldKeys.isHeld, grid.letterHold.phase) {
                val phase = grid.letterHold.phase
                val active = phase is LetterHoldPhase.Pending ||
                    phase is LetterHoldPhase.Holding ||
                    phase is LetterHoldPhase.AtEnd
                if (!active) {
                    sawKeyHeld = false
                    return@LaunchedEffect
                }
                if (heldKeys.isHeld) {
                    sawKeyHeld = true
                } else if (sawKeyHeld) {
                    sawKeyHeld = false
                    grid.letterHold.release(screenReader = currentReader)
                }
            }

            DisposableEffect(lifecycle, grid) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE) grid.letterHold.cancel()
                }
                lifecycle.addObserver(observer)
                onDispose {
                    lifecycle.removeObserver(observer)
                    grid.letterHold.cancel()
                }
            }

            // Large-text plate follows focus once it has rested; full-picture title and year change immediately.
            val focused = grid.shown.getOrNull(grid.place)
            val heldLetter = grid.letterHold.shownLetter
            val tokens = OctaveTokens
            LaunchedEffect(focused) {
                val showing = focused ?: return@LaunchedEffect
                if (showing.id == grid.resting?.id) return@LaunchedEffect
                if (grid.resting != null) delay(tokens.sysMotionDurationDwell.toLong())
                grid.restOn(showing)
            }

            if (fullPicture) GridBackdrop(backdrop, largeText = false)

            val label = stringResource(grid.collection.heading)
            val contentTop = if (fullPicture) Modifier else Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp)
            Row(Modifier.fillMaxSize().then(contentTop)) {
                Column(Modifier.weight(1f).padding(end = INDEX_GAP)) {
                    if (fullPicture) {
                        Box(Modifier.height(fit.plateRoom).fillMaxWidth()) {
                            FilterLine(grid, Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp))
                            LetterAnnouncementNode(grid)
                            focused?.let {
                                FullPictureTitleBlock(
                                    it,
                                    Modifier.gridWordsFoot(GRID_FULL_WORDS_FOOT),
                                    heldLetter = heldLetter,
                                    countWordsRes = grid.collection.countWords,
                                )
                            }
                        }
                    } else if (fit.layout == GridLayout.Plated) {
                        LetterAnnouncementNode(grid)
                        GridHeader(grid, fit.plateRoom, heldLetter)
                    }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
                        LazyColumn(
                            state = list,
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { event ->
                                    handleGridKey(event, grid, columns, letterHoldEnabled, reducedMotion, screenReader, scroller)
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
                            if (grid.shown.isEmpty()) {
                                if (grid.isLoading) item { GridPlaceholders(fit) }
                                return@LazyColumn
                            }
                            gridRows(
                                grid,
                                { rows },
                                columns,
                                fit.layout,
                                list,
                                controlItems,
                                scroller,
                                fit.posterWidth,
                                onOpen,
                                watchedOverrides = watchedOverrides,
                                onHoldWatched = onHoldFilm,
                            )
                            // Room for the last row to scroll up to where every focused row sits.
                            item { Spacer(Modifier.fillParentMaxHeight()) }
                        }
                    }
                    PrefetchUpcoming(grid, rows, columns, list, controlItems, fit.posterWidth)
                }
                if (grid.shown.isNotEmpty()) {
                    LetterIndex(
                        grid,
                        Modifier.indexPlacement(large, topInset = fullPicture),
                        overPicture = fullPicture && grid.showsPicture,
                    )
                }
            }
            NoTitles(grid, server, lineTop = if (controlsInList) fit.roomAbove else 0.dp)
        }
    }
    if (setWatched != null && grid.collection == Collection.Films) {
        SingleWatchedMenuOverlay(
            menu = filmMenu,
            onSetWatched = setWatched,
            onSucceeded = { id, watched -> watchedOverrides[id] = watched },
            onClose = {
                filmMenu.close()
                menuClosedFocus++
            },
            heldContent = { item ->
                val title = grid.shown.firstOrNull { it.id == item.id } ?: return@SingleWatchedMenuOverlay
                Poster(title, heldPosterWidth.tvDp, focused = true, showTitle = { true })
            },
        )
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

// Polite live region announcing the landed letter and title count once on release or media-key step.
@Composable
private fun LetterAnnouncementNode(grid: GridState) {
    val spoken = grid.letterHold.announcement ?: return
    val countText = sharedWords(grid.collection.countWords, "count" to spoken.count)
    val words = stringResource(R.string.format_two_facts, spoken.letter.toString(), countText)
    key(spoken.seq) {
        Spacer(
            Modifier
                .size(0.dp)
                .semantics {
                    contentDescription = words
                    liveRegion = LiveRegionMode.Polite
                },
        )
    }
}

private fun handleGridKey(
    event: KeyEvent,
    grid: GridState,
    columns: Int,
    letterHoldEnabled: Boolean,
    reducedMotion: Boolean,
    screenReader: Boolean,
    scroller: RowScroller,
): Boolean {
    val hold = grid.letterHold
    val native = event.nativeKeyEvent
    if (letterHoldEnabled && (event.key == Key.MediaRewind || event.key == Key.MediaFastForward)) {
        if (event.type != KeyEventType.KeyDown) return true
        if (native.repeatCount > 0) return true
        val direction = if (event.key == Key.MediaFastForward) 1 else -1
        return grid.stepLetterByMediaKey(direction, reducedMotion, screenReader)
    }
    if (event.type == KeyEventType.KeyUp) {
        if (!hold.isHoldingKey(event.key)) return false
        val cancelled = (native.flags and AndroidKeyEvent.FLAG_CANCELED) != 0
        hold.release(key = event.key, cancelled = cancelled, screenReader = screenReader)
        return true
    }
    if (event.type != KeyEventType.KeyDown) return false
    val isVertical = event.key == Key.DirectionUp || event.key == Key.DirectionDown
    if (isVertical && letterHoldEnabled) {
        // Remote repeats never move rows in a title order; letter stepping runs on the frame clock.
        if (native.repeatCount > 0) return true
        val direction = if (event.key == Key.DirectionDown) 1 else -1
        scroller.catchUp()
        // Up from the first row leaves for the sort line instead of starting a hold.
        if (direction < 0 && grid.place / columns == 0) {
            hold.cancel()
            return false
        }
        hold.startPending(event.key, direction)
        return false
    }
    if (isVertical) {
        scroller.catchUp()
        return false
    }
    if (native.repeatCount == 0 && (hold.phase is LetterHoldPhase.Pending || hold.phase is LetterHoldPhase.Holding || hold.phase is LetterHoldPhase.AtEnd)) {
        hold.cancel()
    }
    return false
}

// The sort line, then the plate of the focused title under it.
@Composable
private fun GridHeader(grid: GridState, plateRoom: androidx.compose.ui.unit.Dp, heldLetter: HeldLetter? = null) {
    Column(Modifier.height(plateRoom).fillMaxWidth()) {
        FilterLine(grid)
        grid.resting?.let { GridPlate(it, heldLetter = heldLetter, countWordsRes = grid.collection.countWords) }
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
