package dev.octave.tv.home

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import dev.octave.tv.CONTENT_START
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.title.LARGEST_TEXT
import dev.octave.tv.title.TitleColoredFor
import dev.octave.tv.title.TitleKind
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import kotlin.math.roundToInt

private const val UNSET_NANOS = -1L
private const val NANOS_PER_MILLI = 1_000_000f

// One frame at 60 Hz: the key arrived roughly a frame before the glide's first frame, so the first frame already moves
// and the glide finishes about `sysMotionDurationEnter` ms after the key.
private const val FRAME_NANOS = 16_666_667L

// The heading canvas Y for the row being focused, used as the glide distance when moving between Home's slots.
private fun headingTopFor(zone: HomeZone, hasContinueRow: Boolean, continueFailed: Boolean, large: Boolean): Int = when {
    large && zone == HomeZone.Continue -> CW_HEADING_TOP
    large -> Tokens.sysSpaceInsetY
    zone == HomeZone.Continue && hasContinueRow -> CW_HEADING_TOP
    zone == HomeZone.Continue && continueFailed -> CW_NEXT_HEADING_TOP
    zone == HomeZone.Continue -> CW_HEADING_TOP
    else -> POSTER_HEADING_TOP
}

// Keeps a lazy row's item composed while off screen so focus can still be asked for in it.
@Composable
internal fun KeepComposed() {
    val container = LocalPinnableContainer.current
    DisposableEffect(container) {
        val pin = container?.pin()
        onDispose { pin?.release() }
    }
}

// Home: one row at a time over the focused title's full-screen artwork (or ambient ground from 130% text).
// Never wraps the whole page in `key(title)`, so focus, scroll, and glide stay intact while the words, picture,
// ambient ground, and fixed-place shade follow focus.
@Composable
internal fun HomeScreen(
    home: HomeState,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    takesFocus: () -> Boolean = { true },
    onRetryContinue: RetryContinue? = null,
) {
    val large = isLargeText()
    val reducedMotion by rememberUpdatedState(isReducedMotion())
    val higherContrast = isHigherContrast()
    home.reducedMotion = reducedMotion

    val heldKeys = LocalHeldDirectionKeys.current
    val backdrop = rememberHomeBackdrop(home, heldKeys, large, reducedMotion)

    // Opening focus / return from page, player, rail, or recreation. If the target card isn't composed yet (e.g., after
    // font-scale recreation into large text), scroll to it, wait one frame, and focus it.
    LaunchedEffect(home) {
        if (!takesFocus()) return@LaunchedEffect
        if (home.focusTopRow()) return@LaunchedEffect
        val row = home.rows.getOrNull(home.topRow) ?: return@LaunchedEffect
        row.scroll.scrollToItem(row.place)
        withFrameNanos {}
        if (takesFocus()) row.focusPlace()
    }
    // Handle programmatic focus requests (e.g. after Continue watching retry succeeds).
    LaunchedEffect(home.pendingFocus) {
        if (home.pendingFocus > 0) home.focusTopRow()
    }

    var retryWaiting by remember { mutableStateOf(false) }
    LaunchedEffect(home.continueFailed, home.continueFailureCount) {
        retryWaiting = false
    }
    val wrappedRetry: RetryContinue? = onRetryContinue?.let { retry ->
        { focusWaits ->
            retryWaiting = true
            retry(focusWaits)
        }
    }
    val tokens = OctaveTokens
    val easing = remember(tokens.sysMotionEasingEnter) {
        tokens.sysMotionEasingEnter.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    }
    val density = LocalDensity.current
    var fromZone by remember { mutableStateOf(home.activeZone) }
    var fromSlot by remember { mutableStateOf(home.activeSlot) }
    var lastHeadingTop by remember {
        mutableIntStateOf(headingTopFor(home.activeZone, home.hasContinueRow, home.continueFailed, large))
    }
    var glideStartOffsetPx by remember { mutableIntStateOf(0) }
    var glideProgress by remember { mutableFloatStateOf(1f) }
    val targetZone = home.activeZone
    val targetSlot = home.activeSlot
    val targetHeadingTop = headingTopFor(targetZone, home.hasContinueRow, home.continueFailed, large)
    val slideOffsetPx = when {
        reducedMotion || tokens.sysMotionDurationEnter <= 0 -> 0
        fromZone != targetZone || fromSlot != targetSlot -> {
            val deltaPx = with(density) { (lastHeadingTop - targetHeadingTop).tvDp.toPx() }
            val startOffset = if (glideProgress < 1f) glideStartOffsetPx else deltaPx.roundToInt()
            if (glideProgress < 1f) {
                (startOffset * (1f - glideProgress)).roundToInt()
            } else {
                // On the very first frame after the key, already start at the eased step (~1 frame into the glide).
                val initial = easing.transform((FRAME_NANOS / NANOS_PER_MILLI / tokens.sysMotionDurationEnter).coerceAtMost(1f))
                (deltaPx * (1f - initial)).roundToInt()
            }
        }
        glideProgress < 1f -> (glideStartOffsetPx * (1f - glideProgress)).roundToInt()
        else -> 0
    }
    LaunchedEffect(home, tokens.sysMotionDurationEnter, easing, reducedMotion, large) {
        snapshotFlow { home.activeZone to home.activeSlot }
            .distinctUntilChanged()
            .collectLatest { (nextZone, nextSlot) ->
                val currentHeading = headingTopFor(nextZone, home.hasContinueRow, home.continueFailed, large)
                if (fromZone == nextZone && fromSlot == nextSlot) {
                    lastHeadingTop = currentHeading
                    return@collectLatest
                }
                if (reducedMotion || tokens.sysMotionDurationEnter <= 0) {
                    fromZone = nextZone
                    fromSlot = nextSlot
                    lastHeadingTop = currentHeading
                    glideStartOffsetPx = 0
                    glideProgress = 1f
                    return@collectLatest
                }
                val currentVisualOffset = if (glideProgress < 1f) {
                    (glideStartOffsetPx * (1f - glideProgress)).roundToInt()
                } else {
                    0
                }
                val newDeltaPx = with(density) { (lastHeadingTop - currentHeading).tvDp.roundToPx() }
                glideStartOffsetPx = newDeltaPx + currentVisualOffset
                lastHeadingTop = currentHeading
                glideProgress = 0f
                var start = UNSET_NANOS
                while (glideProgress < 1f) {
                    withFrameNanos { now ->
                        // The first frame after the key draws at ~1 frame in before this effect's first vsync.
                        if (start == UNSET_NANOS) start = now - 2 * FRAME_NANOS
                        val t = ((now - start) / NANOS_PER_MILLI / tokens.sysMotionDurationEnter).coerceIn(0f, 1f)
                        glideProgress = easing.transform(t)
                    }
                }
                fromZone = nextZone
                fromSlot = nextSlot
                glideStartOffsetPx = 0
            }
    }

    // Wrap the page in TitleColoredFor driven by the settled backdrop color so picture, ground, and shade crossfade
    // together after the 300 ms rest (including from 130% text where the picture gives way to the ground).
    TitleColoredFor(backdrop.shown.color) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val listHeight = maxHeight - Tokens.sysSpaceInsetY.tvDp
            HomeBackdrop(
                controller = backdrop,
                fromZone = { fromZone },
                toZone = { targetZone },
                glideProgress = { glideProgress },
                largeText = large,
                higherContrast = higherContrast,
            )

            val slot = home.activeSlot
            val activeZone = home.activeZone

            if (large) {
                LargeHomeContent(home, listHeight, slideOffsetPx, onOpen, onPlay, wrappedRetry)
            } else {
                Box(Modifier.fillMaxSize().offset { IntOffset(0, slideOffsetPx) }) {
                    // Words above the active row (immediate update on focus change). Keep HomeLeadBlock composed even
                    // while on a poster row so Up from Recently added focuses Play synchronously on the same frame.
                    val showLeadWords = activeZone == HomeZone.Continue
                    home.headCard?.let { card ->
                        val leadModifier = if (showLeadWords) {
                            Modifier.fillMaxSize().alignBottomAt(CW_BUTTONS_FOOT)
                        } else {
                            Modifier.fillMaxSize().offset { IntOffset(0, -10_000) }.clearAndSetSemantics {}
                        }
                        Box(leadModifier) {
                            HomeLeadBlock(home, card, onOpen, onPlay)
                        }
                    }
                    if (!showLeadWords) {
                        home.rows.getOrNull(slot)?.focusedCard?.let { card ->
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .alignBottomAt(POSTER_FACTS_FOOT),
                            ) {
                                HomePosterTitleBlock(card)
                            }
                        }
                    }

                    // Active row + optional peeking next row at exact fixed coordinates.
                    // Render every visible row through ONE single `for` loop keyed by heading so transitioning between
                    // Empty CW (660/732) and Poster row (508/586) updates coordinates in place without disposing
                    // HomeRow or dropping focus.
                    val failedCw = activeZone == HomeZone.Continue && home.continueFailed && wrappedRetry != null
                    if (failedCw) {
                        val cwHeading = androidx.compose.ui.res.stringResource(HOME_CONTINUE_HEADING)
                        dev.octave.tv.ui.theme.OctaveText(
                            cwHeading,
                            ROW_HEADING,
                            Modifier
                                .offset { IntOffset(0, CW_HEADING_TOP.tvDp.roundToPx()) }
                                .padding(start = CONTENT_START.tvDp),
                            dev.octave.tv.ui.theme.OctaveColors.textPrimary,
                        )
                        ContinueProblem(
                            home = home,
                            onRetry = wrappedRetry,
                            modifier = Modifier
                                .offset { IntOffset(0, CW_CARDS_TOP.tvDp.roundToPx()) }
                                .padding(start = CONTENT_START.tvDp),
                        )
                    }

                    data class RowSlot(
                        val rowIndex: Int,
                        val state: RowState,
                        val headingTop: Int,
                        val cardsTop: Int?,
                        val interactive: Boolean,
                        val offscreen: Boolean = false,
                    )

                    val visibleSlots = buildList {
                        when {
                            failedCw -> {
                                home.rows.firstOrNull()?.let { recentRow ->
                                    add(RowSlot(0, recentRow, CW_NEXT_HEADING_TOP, CW_NEXT_POSTERS_TOP, interactive = false))
                                }
                            }
                            activeZone == HomeZone.Continue -> {
                                home.rows.firstOrNull()?.let { firstRow ->
                                    add(RowSlot(0, firstRow, CW_HEADING_TOP, CW_CARDS_TOP, interactive = true))
                                }
                                if (home.hasContinueRow) {
                                    home.rows.getOrNull(1)?.let { nextRow ->
                                        add(RowSlot(1, nextRow, CW_NEXT_HEADING_TOP, CW_NEXT_POSTERS_TOP, interactive = false))
                                    }
                                }
                            }
                            else -> {
                                // Keep the row immediately above composed offscreen so Up focuses its saved card
                                // synchronously on the same frame without waiting on pendingFocus.
                                if (slot > 0) {
                                    home.rows.getOrNull(slot - 1)?.let { prevRow ->
                                        add(RowSlot(slot - 1, prevRow, CW_HEADING_TOP, CW_CARDS_TOP, interactive = true, offscreen = true))
                                    }
                                }
                                home.rows.getOrNull(slot)?.let { activeRow ->
                                    add(RowSlot(slot, activeRow, POSTER_HEADING_TOP, POSTER_CARDS_TOP, interactive = true))
                                }
                                home.rows.getOrNull(slot + 1)?.let { nextRow ->
                                    add(RowSlot(slot + 1, nextRow, POSTER_NEXT_HEADING_TOP, null, interactive = false))
                                }
                            }
                        }
                    }

                    visibleSlots.forEach { entry ->
                        key(entry.state.row.heading) {
                            val rowModifier = if (entry.offscreen) {
                                Modifier.offset { IntOffset(0, -10_000) }.clearAndSetSemantics {}
                            } else {
                                Modifier
                            }
                            HomeRow(
                                state = entry.state,
                                rowIndex = entry.rowIndex,
                                home = home,
                                headingTop = entry.headingTop,
                                cardsTop = entry.cardsTop,
                                large = false,
                                interactive = entry.interactive,
                                showPosition = false,
                                listHeight = listHeight,
                                onOpen = onOpen,
                                onPlay = onPlay,
                                modifier = rowModifier,
                            )
                        }
                    }
                }
            }
        }
    }
}

// Large-text layout (130%+): picture gives way to ambient ground; keeps lead and row 0 composed so Down/Up
// stay synchronous even for rapid presses.
@Composable
private fun LargeHomeContent(
    home: HomeState,
    listHeight: androidx.compose.ui.unit.Dp,
    slideOffsetPx: Int,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    onRetryContinue: RetryContinue?,
) {
    val slot = home.activeSlot
    val onLead = home.topRow < 0 && home.headCard != null
    val topInset = if (LocalDensity.current.fontScale >= LARGEST_TEXT) Tokens.sysSpaceInsetY else 150
    Box(Modifier.fillMaxSize()) {
        if (home.headCard != null) {
            home.headCard?.let { card ->
                val leadModifier = if (onLead) {
                    Modifier.padding(top = topInset.tvDp)
                } else {
                    Modifier.offset { IntOffset(0, -10_000) }.clearAndSetSemantics {}
                }
                HomeLeadBlock(home, card, onOpen, onPlay, modifier = leadModifier)
            }
            if (onLead && home.continueFailed && onRetryContinue != null) {
                ContinueProblem(
                    home,
                    onRetryContinue,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = CONTENT_START.tvDp, bottom = 180.tvDp),
                )
            }
        }
        val shownRow = if (onLead) home.rows.firstOrNull() else home.rows.getOrNull(slot)
        val shownRowIndex = if (onLead) 0 else slot
        shownRow?.let { row ->
            key(row.row.heading) {
                HomeRow(
                    state = row,
                    rowIndex = shownRowIndex,
                    home = home,
                    headingTop = if (onLead) 660 else Tokens.sysSpaceInsetY,
                    cardsTop = if (onLead) 732 else Tokens.sysSpaceInsetY + 64,
                    large = true,
                    interactive = !onLead,
                    showPosition = !onLead,
                    listHeight = listHeight,
                    onOpen = onOpen,
                    onPlay = onPlay,
                    modifier = Modifier.offset { IntOffset(0, slideOffsetPx) },
                )
            }
        }
    }
}

// Places a child so its bottom edge sits at exact canvas pixel `footY`.
private fun Modifier.alignBottomAt(footY: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val top = (footY.tvDp.roundToPx() - placeable.height).coerceAtLeast(0)
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place(0, top)
    }
}
