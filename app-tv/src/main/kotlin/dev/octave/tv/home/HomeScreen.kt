package dev.octave.tv.home

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import dev.octave.tv.NoChasing
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.title.STAGE_WORDS_UNPLACED
import dev.octave.tv.title.TitleColored
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.TitleSubject
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// Keeps the lazy list's item this is in composed while it is off screen, so that focus can still be asked for in it.
@Composable
internal fun KeepComposed() {
    val container = LocalPinnableContainer.current
    DisposableEffect(container) {
        val pin = container?.pin()
        onDispose { pin?.release() }
    }
}

// What decides a row's picture size, read together so a step is judged on one measurement.
private data class Fit(val focused: Boolean, val room: Int, val height: Int, val measuredSteps: Int, val steps: Int)

// Above the default text size the focused row's captions could pass the safe area. Its pictures then give way at
// once, a step at a time, and grow back a step at a time once the page has settled and the larger size fits again,
// so they end at the largest that keeps the words on screen.
// shortcut: words keep the card's width. Enough for the sample titles up to 129%; narrow the words if real titles
// need it.
@Composable
private fun ShrinkPicturesToFit(list: LazyListState, row: RowState, isFocusedRow: () -> Boolean) {
    val density = LocalDensity.current
    if (density.fontScale <= 1f) return
    val safe = with(density) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    // How much taller the row is one step larger, rounded up.
    val stepTaller = with(density) { (pictureHeight(pictureWidth(row.row.wide), row.row.wide) / 8).roundToPx() + 1 }
    val tokens = OctaveTokens
    val settle = (tokens.sysMotionDurationDwell + tokens.sysMotionDurationCrossfade).toLong()
    LaunchedEffect(list, row, stepTaller, settle) {
        snapshotFlow {
            val room = list.layoutInfo.viewportSize.height - 2 * safe
            Fit(isFocusedRow(), room, row.height, row.heightSteps, row.shrinkSteps)
        }.collectLatest { fit ->
            // Judged only on a height measured since the last step.
            if (!fit.focused || fit.room <= 0 || fit.measuredSteps != fit.steps) return@collectLatest
            if (fit.height > fit.room) {
                if (fit.steps < MOST_SHRINK_STEPS) row.shrinkSteps = fit.steps + 1
                return@collectLatest
            }
            if (fit.steps == 0 || fit.height + stepTaller > fit.room) return@collectLatest
            // A page still moving can leave the row taller for a moment: grow only once nothing has moved for a while.
            delay(settle)
            row.shrinkSteps = fit.steps - 1
        }
    }
}

// Home: the lead on its picture, then the rows. The screen takes the lead's color.
@Composable
internal fun HomeScreen(
    home: HomeState,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    // Whether Home takes focus as it is drawn.
    takesFocus: () -> Boolean = { true },
    // Try again on Continue watching, where it didn't load; none where it did.
    onRetryContinue: RetryContinue? = null,
) {
    val lead = home.lead
    if (lead == null) {
        HomePage(home, onOpen, onPlay, takesFocus, onRetryContinue)
        return
    }
    key(lead.id) {
        TitleColored(TitleSubject(lead.title, lead.art)) { HomePage(home, onOpen, onPlay, takesFocus, onRetryContinue) }
    }
}

@Composable
private fun HomePage(
    home: HomeState,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    takesFocus: () -> Boolean,
    onRetryContinue: RetryContinue?,
) {
    val large = isLargeText()
    val reducedMotion by rememberUpdatedState(isReducedMotion())
    home.reducedMotion = reducedMotion
    home.measures = with(LocalDensity.current) {
        PageMeasures(
            Tokens.sysSpaceInsetY.tvDp.roundToPx(),
            ringReach.roundToPx(),
            Tokens.sysSpaceM.tvDp.roundToPx(),
            rowsAtTop = large,
        )
    }

    // Opening focus: the lead's Play, or without a lead the first row's first card; coming back, the place left.
    LaunchedEffect(home) { if (takesFocus()) home.focusTopRow() }
    // After a move between rows the page glides to its place, following it there if what is drawn changes height on
    // the way; with reduced motion it jumps. Otherwise, where what is drawn changes height, it is put back there at
    // once.
    val tokens = OctaveTokens
    val glideMillis = tokens.sysMotionDurationEnter
    val easing = remember(tokens.sysMotionEasingEnter) {
        tokens.sysMotionEasingEnter.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    }
    LaunchedEffect(home, glideMillis, easing) {
        var moves = home.rowMoves
        var glide: Job? = null
        snapshotFlow { home.rowMoves to home.pagePlace() }.collect { (rowMoves, place) ->
            val moved = rowMoves != moves
            moves = rowMoves
            if (moved && !reducedMotion) {
                glide?.cancel()
                glide = launch { home.glideToPlace(glideMillis, easing) }
                return@collect
            }
            if (glide?.isActive == true) return@collect
            // A jump waits for the next layout: forcing one here would lay a row out before it is composed in its
            // new layout, and lose the place that row asks for.
            home.list.requestScrollToItem(place.first, place.second)
        }
    }

    val marks = remember { StageMarks() }
    var words by remember { mutableStateOf(STAGE_WORDS_UNPLACED) }
    var ringTop by remember { mutableStateOf<Float?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        home.lead?.let { LeadPicture(it, words, ringTop, marks) }
        OnStage(marks) {
            // Every row but the first sits from the top of the safe area.
            HomeList(
                home,
                large,
                listHeight = maxHeight - Tokens.sysSpaceInsetY.tvDp,
                onOpen,
                onPlay,
                onRetryContinue,
                onRingTopPlaced = { ringTop = it },
            ) { words = it }
        }
    }
}

// The page scrolls a whole row at a time, to the focused one.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeList(
    home: HomeState,
    large: Boolean,
    listHeight: Dp,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    onRetryContinue: RetryContinue?,
    // Where the top of the first row's lifted ring is on the screen, in canvas pixels.
    onRingTopPlaced: (Float) -> Unit,
    onWordsPlaced: (Rect) -> Unit,
) {
    // The first row's heading sits a section's gap under the lead's buttons.
    val firstGap = sectionGap()
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
        LazyColumn(state = home.list, modifier = Modifier.fillMaxSize()) {
            item {
                // Right from the rail reaches Play, drawn or not.
                KeepComposed()
                HomeHead(home, onOpen, onPlay, onRetryContinue, onWordsPlaced)
            }
            itemsIndexed(home.rows) { rowIndex, rowState ->
                val first = rowIndex == 0
                // The last row needs the height below it to sit at the top of the safe area.
                val isLast = rowIndex == home.rows.lastIndex
                val size = if (isLast) Modifier.fillParentMaxHeight() else Modifier
                val apart = if (first) Modifier else Modifier.padding(top = Tokens.sysSpaceM.tvDp)
                val headingPlace = if (first) Modifier.capLineBelow(firstGap, ROW_HEADING) else Modifier
                // A row keeping the ring keeps its captions, and at large text its large cards, until it lets go. The
                // first row shows its captions under the lead too, as the board draws it, where they fit inside the
                // safe area; otherwise only its pictures show there. At large text its captions come only with its
                // large cards, which need the top of the safe area, so it shows its pictures alone under the lead.
                val captioned = remember(home, first, large) {
                    {
                        rowIndex <= home.topRow || home.ringKept == rowIndex ||
                            first && !large && home.firstRowFitsUnderLead()
                    }
                }
                // Down from the lead goes to the first row even before the page has moved to it.
                if (first) {
                    KeepComposed()
                }
                val measured = Modifier.onSizeChanged { rowState.measured(it.height) }
                if (!large) {
                    ShrinkPicturesToFit(home.list, rowState) { home.topRow == rowIndex }
                }
                // The box is stretched for the last row; the row inside it keeps its own height.
                Box(size.then(apart)) {
                    HomeRow(
                        state = rowState,
                        above = home.rows.getOrNull(rowIndex - 1),
                        large = large,
                        captioned = captioned,
                        listHeight = listHeight,
                        onFocus = { home.showRow(rowIndex) },
                        onOpen = onOpen,
                        onPlay = onPlay,
                        modifier = measured,
                        headingPlace = headingPlace,
                        ring = remember(home) { RowRing(home, rowIndex) },
                        onRingTopPlaced = if (first) onRingTopPlaced else null,
                    )
                }
            }
        }
    }
}
