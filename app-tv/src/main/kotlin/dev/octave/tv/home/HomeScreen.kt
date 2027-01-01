package dev.octave.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.octave.tv.CONTENT_START
import dev.octave.tv.R
import dev.octave.tv.library.Loaded
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.title.LARGEST_TEXT
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.SingleWatchedMenuOverlay
import dev.octave.tv.title.SingleWatchedMenuState
import dev.octave.tv.title.TitleColoredFor
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.WatchedMenuItem
import dev.octave.tv.title.titleKind
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// Row-change timing from the approved choreography: the leaving row and heading disappear within 80 ms; on Up, the
// arriving row (and Continue watching's heading and buttons) appear in the second half (100..200 ms) so nothing
// overlaps while the whole move stays 200 ms.
private const val LEAVE_FADE_MS = 80
private const val ENTER_DELAY_MS = 100
private const val ENTER_FADE_MS = 100

// Describes one Home row slot on screen (or kept offscreen above for synchronous Up focus).
private data class RowSlot(
    val rowIndex: Int,
    val state: RowState,
    val headingTop: Int,
    val cardsTop: Int?,
    val interactive: Boolean,
    val offscreen: Boolean = false,
)

// Tracks the last rendered zone/slot synchronously during composition so Down and Up transitions pick the right
// choreography even if Compose recomposes more than once before effects run.
private class SlotTransition(var zone: HomeZone, var slot: Int, var movingUp: Boolean = false)

// Keeps per-row layout/draw animations alive across slot changes so arriving rows glide from where they actually
// stood, poster offset glides with the row (no 22 px jump), and leaving rows fade out where they stood without
// per-frame recomposition.
private class RowMotion(initialTopPx: Float, initialAlpha: Float, initialCardsOffsetPx: Float) {
    val top = Animatable(initialTopPx)
    val alpha = Animatable(initialAlpha)
    val cardsOffset = Animatable(initialCardsOffsetPx)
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
    continueActions: ContinueCardActions? = null,
    onVisiblePicturesReady: (() -> Unit)? = null,
) {
    val large = isLargeText()
    val reducedMotion by rememberUpdatedState(isReducedMotion())
    home.reducedMotion = reducedMotion
    val cardMenu = remember(home) { ContinueCardMenuState() }
    val filmMenu = remember(home) { SingleWatchedMenuState() }
    val setWatched = LocalSetTitleWatched.current
    val menuScope = rememberCoroutineScope()
    var menuClosedFocus by remember(home) { mutableIntStateOf(0) }
    val restoreAfterMenu = {
        cardMenu.close()
        filmMenu.close()
        menuClosedFocus++
    }
    LaunchedEffect(menuClosedFocus) {
        if (menuClosedFocus > 0) {
            withFrameNanos {}
            home.focusTopRow()
        }
    }
    val runMarkWatched: (SampleCard, Boolean) -> Unit = { card, openOnError ->
        val actions = continueActions
        if (actions != null && !cardMenu.busy) {
            cardMenu.startBusy()
            menuScope.launch {
                val result = actions.onMarkWatched(continueActionTargetId(card))
                if (result is Loaded.Ready) {
                    restoreAfterMenu()
                } else {
                    if (openOnError && !cardMenu.isOpen) cardMenu.open(card, cardMenu.cardBounds)
                    cardMenu.showError(R.string.error_mark_watched)
                }
            }
        }
    }
    val runRemoveContinue: (SampleCard, Boolean) -> Unit = { card, openOnError ->
        val actions = continueActions
        if (actions != null && !cardMenu.busy) {
            cardMenu.startBusy()
            menuScope.launch {
                val result = actions.onRemove(continueActionTargetId(card))
                if (result is Loaded.Ready) {
                    restoreAfterMenu()
                } else {
                    if (openOnError && !cardMenu.isOpen) cardMenu.open(card, cardMenu.cardBounds)
                    cardMenu.showError(R.string.error_remove_continue)
                }
            }
        }
    }

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val buttonsRight = remember(density, measurer) {
        if (large) HOME_BUTTONS_RIGHT_FALLBACK else computeButtonsShadeRight(measurer, density)
    }

    val heldKeys = LocalHeldDirectionKeys.current
    val backdrop = rememberHomeBackdrop(home, heldKeys, large, reducedMotion, buttonsRight)

    // Opening focus / return from page, player, rail, or recreation. If the target card isn't composed yet (for
    // example after font-scale recreation into large text), scroll to it, wait one frame, and focus it.
    LaunchedEffect(home) {
        if (!takesFocus()) return@LaunchedEffect
        if (home.focusTopRow()) return@LaunchedEffect
        val row = home.rows.getOrNull(home.topRow) ?: return@LaunchedEffect
        row.scroll.scrollToItem(row.place)
        withFrameNanos {}
        if (takesFocus()) row.focusPlace()
    }
    LaunchedEffect(home.pendingFocus) {
        if (home.pendingFocus > 0) home.focusTopRow()
    }
    if (onVisiblePicturesReady != null) {
        LaunchedEffect(home, onVisiblePicturesReady) {
            // Wait two frames so child artwork effects (including Recently added peeking posters) have registered
            // with PictureSlots before waiting for initial visible pictures to finish their first attempt.
            withFrameNanos {}
            withFrameNanos {}
            Pictures.awaitVisibleIdle()
            onVisiblePicturesReady()
        }
    }

    val tokens = OctaveTokens
    val easing = remember(tokens.sysMotionEasingEnter) {
        tokens.sysMotionEasingEnter.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    }
    val glideDuration = if (reducedMotion) 0 else tokens.sysMotionDurationEnter
    val leaveDuration = if (reducedMotion) 0 else LEAVE_FADE_MS
    val enterDelay = if (reducedMotion) 0 else ENTER_DELAY_MS
    val enterDuration = if (reducedMotion) 0 else ENTER_FADE_MS

    val activeZone = home.activeZone
    val slot = home.activeSlot
    val failedCw = activeZone == HomeZone.Continue && home.continueFailed && onRetryContinue != null
    val isEmptyCw = !home.hasContinueRow && !home.continueFailed
    val showLeadWords = activeZone == HomeZone.Continue

    // Smoothly interpolate shade region geometry between Continue (0f) and Poster (1f) in the draw phase so regions
    // never jump in a single frame on Down/Up.
    val targetPosterProgress = if (activeZone == HomeZone.Poster) 1f else 0f
    val posterProgress = remember { Animatable(targetPosterProgress) }
    LaunchedEffect(targetPosterProgress, glideDuration) {
        if (glideDuration <= 0) {
            posterProgress.snapTo(targetPosterProgress)
        } else {
            posterProgress.animateTo(targetPosterProgress, tween(glideDuration, easing = easing))
        }
    }

    // Track last active slot synchronously so Down moves (arriving row glides up from its peeking place) are
    // distinguished from Up moves (leaving row fades out in 80 ms; arriving slot fades in during 100..200 ms).
    val transition = remember(home) { SlotTransition(activeZone, slot) }
    if (activeZone != transition.zone || slot != transition.slot) {
        transition.movingUp = (activeZone == HomeZone.Continue && transition.zone == HomeZone.Poster) ||
            (activeZone == HomeZone.Poster && transition.zone == HomeZone.Poster && slot < transition.slot)
        transition.zone = activeZone
        transition.slot = slot
    }
    val movingUp = transition.movingUp

    // Lead buttons fade out in 80 ms on Down to a poster row and fade in during the second half (100..200 ms) on Up
    // back to Continue watching. On Empty CW (where Recently added glides below Play), keep Play visible throughout.
    val targetLeadAlpha = if (showLeadWords) 1f else 0f
    val leadAlpha = remember(home) { Animatable(targetLeadAlpha) }
    val posterTitleAlpha = remember(home) { Animatable(if (showLeadWords) 0f else 1f) }
    LaunchedEffect(showLeadWords, isEmptyCw, glideDuration) {
        if (glideDuration <= 0 || isEmptyCw) {
            leadAlpha.snapTo(targetLeadAlpha)
            posterTitleAlpha.snapTo(if (showLeadWords) 0f else 1f)
        } else if (showLeadWords) {
            posterTitleAlpha.snapTo(0f)
            leadAlpha.snapTo(0f)
            leadAlpha.animateTo(1f, tween(enterDuration, delayMillis = enterDelay, easing = easing))
        } else {
            leadAlpha.animateTo(0f, tween(leaveDuration, easing = easing))
            posterTitleAlpha.snapTo(0f)
            posterTitleAlpha.animateTo(1f, tween(enterDuration, delayMillis = 20, easing = easing))
        }
    }

    val openHoldMenu: ((SampleCard, androidx.compose.ui.geometry.Rect) -> Unit)? = if (continueActions != null) {
        { card, bounds -> cardMenu.open(card, bounds, openedByHold = true) }
    } else {
        null
    }
    val a11yMarkWatched: ((SampleCard, androidx.compose.ui.geometry.Rect) -> Unit)? = if (continueActions != null) {
        { card, bounds ->
            cardMenu.open(card, bounds)
            cardMenu.close()
            runMarkWatched(card, true)
        }
    } else {
        null
    }
    val a11yRemoveContinue: ((SampleCard, androidx.compose.ui.geometry.Rect) -> Unit)? = if (continueActions != null) {
        { card, bounds ->
            cardMenu.open(card, bounds)
            cardMenu.close()
            runRemoveContinue(card, true)
        }
    } else {
        null
    }

    val onHoldFilmPoster: ((WatchedMenuItem, Boolean) -> Unit)? = if (setWatched != null) {
        { item, byHold -> filmMenu.open(item, openedByHold = byHold) }
    } else {
        null
    }

    // Wrap the page in TitleColoredFor driven by the settled backdrop color so picture, ground, and shade crossfade
    // together after the 300 ms rest (including from 130% text where the picture gives way to the ground).
    TitleColoredFor(backdrop.shown.color) {
        BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { home.hasFocus = it.hasFocus }) {
            val listHeight = maxHeight - Tokens.sysSpaceInsetY.tvDp
            HomeBackdrop(
                controller = backdrop,
                posterProgress = { posterProgress.value },
                buttonsRight = buttonsRight,
                largeText = large,
            )

            if (large) {
                LargeHomeContent(
                    home = home,
                    listHeight = listHeight,
                    glideDuration = glideDuration,
                    easing = easing,
                    onOpen = onOpen,
                    onPlay = onPlay,
                    onRetryContinue = onRetryContinue,
                    onOpenCardMenu = openHoldMenu,
                    onA11yMarkWatched = a11yMarkWatched,
                    onA11yRemoveContinue = a11yRemoveContinue,
                    onHoldFilmPoster = onHoldFilmPoster,
                )
            } else {
                // Words above the poster row (immediate update on sideways focus change; enters after the lead clears on Down).
                if (!showLeadWords) {
                    home.rows.getOrNull(slot)?.focusedCard?.let { card ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = posterTitleAlpha.value }
                                .alignBottomAt(POSTER_FACTS_FOOT),
                        ) {
                            HomePosterTitleBlock(card)
                        }
                    }
                }

                if (failedCw) {
                    val cwHeading = stringResource(HOME_CONTINUE_HEADING)
                    OctaveText(
                        cwHeading,
                        ROW_HEADING,
                        Modifier
                            .offset { IntOffset(0, CW_HEADING_TOP.tvDp.roundToPx()) }
                            .padding(start = CONTENT_START.tvDp),
                        OctaveColors.textPrimary,
                    )
                    ContinueProblem(
                        home = home,
                        onRetry = onRetryContinue,
                        modifier = Modifier
                            .offset { IntOffset(0, CW_CARDS_TOP.tvDp.roundToPx()) }
                            .padding(start = CONTENT_START.tvDp),
                    )
                }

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

                val motions = remember(home) { mutableMapOf<String, RowMotion>() }
                visibleSlots.forEach { entry ->
                    key(entry.state.row.key) {
                        val headingKey = entry.state.row.key
                        val reservedRelativeCardsTop = if (entry.state.row.wide) {
                            CW_CARDS_TOP - CW_HEADING_TOP
                        } else {
                            POSTER_CARDS_TOP - POSTER_HEADING_TOP
                        }
                        val targetRelativeCardsTop = entry.cardsTop?.let { it - entry.headingTop } ?: reservedRelativeCardsTop
                        val targetCardsOffsetPx = with(density) { (targetRelativeCardsTop - reservedRelativeCardsTop).tvDp.toPx() }
                        val targetTopPx = with(density) { entry.headingTop.tvDp.toPx() }
                        val targetAlpha = if (entry.offscreen) 0f else 1f
                        val motion = motions.getOrPut(headingKey) {
                            RowMotion(initialTopPx = targetTopPx, initialAlpha = targetAlpha, initialCardsOffsetPx = targetCardsOffsetPx)
                        }
                        val isSecondHalfEnter = !entry.offscreen && movingUp && !isEmptyCw && entry.interactive
                        val isLeavingToPeek = !entry.offscreen && movingUp && !isEmptyCw && !entry.interactive
                        LaunchedEffect(motion, targetTopPx, targetAlpha, targetCardsOffsetPx, glideDuration, isSecondHalfEnter, isLeavingToPeek) {
                            if (glideDuration <= 0) {
                                motion.top.snapTo(targetTopPx)
                                motion.alpha.snapTo(targetAlpha)
                                motion.cardsOffset.snapTo(targetCardsOffsetPx)
                                return@LaunchedEffect
                            }
                            if (entry.offscreen) {
                                // Fade the leaving row and its heading out in 80 ms where it stands, then park offscreen.
                                motion.alpha.animateTo(0f, tween(leaveDuration, easing = easing))
                                motion.top.snapTo(targetTopPx)
                                motion.cardsOffset.snapTo(targetCardsOffsetPx)
                            } else if (isLeavingToPeek) {
                                // On Up, fade the leaving poster row out where it stood (80 ms), then place it at its
                                // peeking slot and fade it back in during the second half with the arriving slot.
                                if (motion.top.value != targetTopPx && motion.alpha.value > 0f) {
                                    motion.alpha.animateTo(0f, tween(leaveDuration, easing = easing))
                                } else {
                                    motion.alpha.snapTo(0f)
                                }
                                motion.top.snapTo(targetTopPx)
                                motion.cardsOffset.snapTo(targetCardsOffsetPx)
                                motion.alpha.animateTo(1f, tween(enterDuration, delayMillis = enterDelay, easing = easing))
                            } else if (isSecondHalfEnter) {
                                // Going Up, reveal the arriving row only after the leaving posters have cleared.
                                motion.top.snapTo(targetTopPx)
                                motion.cardsOffset.snapTo(targetCardsOffsetPx)
                                motion.alpha.snapTo(0f)
                                motion.alpha.animateTo(1f, tween(enterDuration, delayMillis = enterDelay, easing = easing))
                            } else {
                                val spec = tween<Float>(glideDuration, easing = easing)
                                launch { motion.top.animateTo(targetTopPx, spec) }
                                launch { motion.cardsOffset.animateTo(targetCardsOffsetPx, spec) }
                                launch { motion.alpha.animateTo(1f, spec) }
                            }
                        }
                        val rowModifier = if (entry.offscreen) {
                            Modifier
                                .offset {
                                    val y = if (motion.alpha.value > 0f) motion.top.value.roundToInt() else -10_000
                                    IntOffset(0, y)
                                }
                                .graphicsLayer { alpha = motion.alpha.value }
                                .clearAndSetSemantics {}
                        } else {
                            Modifier
                                .offset { IntOffset(0, motion.top.value.roundToInt()) }
                                .graphicsLayer { alpha = motion.alpha.value }
                        }
                        HomeRow(
                            state = entry.state,
                            rowIndex = entry.rowIndex,
                            home = home,
                            headingTop = 0,
                            cardsTop = entry.cardsTop?.let { reservedRelativeCardsTop },
                            large = false,
                            interactive = entry.interactive,
                            showPosition = false,
                            listHeight = listHeight,
                            onOpen = onOpen,
                            onPlay = onPlay,
                            modifier = rowModifier,
                            cardsTopDeltaPx = { motion.cardsOffset.value },
                            onOpenCardMenu = if (entry.state.row.wide) openHoldMenu else null,
                            onA11yMarkWatched = if (entry.state.row.wide) a11yMarkWatched else null,
                            onA11yRemoveContinue = if (entry.state.row.wide) a11yRemoveContinue else null,
                            onHoldFilmPoster = if (!entry.state.row.wide) onHoldFilmPoster else null,
                        )
                    }
                }

                // Draw HomeLeadBlock above the gliding row so a departing row never covers Play's focus ring on Up.
                // Keep it composed offscreen on poster rows so Up focuses Play synchronously on the same frame.
                home.headCard?.let { card ->
                    val leadModifier = if (showLeadWords) {
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = leadAlpha.value }
                            .alignBottomAt(CW_BUTTONS_FOOT)
                    } else {
                        Modifier
                            .fillMaxSize()
                            .offset {
                                val y = if (leadAlpha.value > 0f) 0 else -10_000
                                IntOffset(0, y)
                            }
                            .graphicsLayer { alpha = leadAlpha.value }
                            .alignBottomAt(CW_BUTTONS_FOOT)
                            .clearAndSetSemantics {}
                    }
                    Box(leadModifier) {
                        HomeLeadBlock(home, card, onOpen, onPlay, printed = { backdrop.printedTitle(card) })
                    }
                }
            }
            if (continueActions != null) {
                ContinueCardMenuOverlay(
                    menu = cardMenu,
                    onDetails = { card ->
                        cardMenu.close()
                        onOpen(card.id, card.title, card.kind.titleKind())
                    },
                    onMarkWatched = { card -> runMarkWatched(card, false) },
                    onRemove = { card -> runRemoveContinue(card, false) },
                    onClose = { _ -> restoreAfterMenu() },
                )
            }
            if (setWatched != null) {
                SingleWatchedMenuOverlay(
                    menu = filmMenu,
                    onSetWatched = setWatched,
                    onSucceeded = { _, _ -> },
                    onClose = { restoreAfterMenu() },
                    heldContent = { item ->
                        val heldCard = home.rows.asSequence()
                            .filter { !it.row.wide }
                            .flatMap { it.row.cards }
                            .firstOrNull { it.id == item.id }
                            ?: return@SingleWatchedMenuOverlay
                        HomeCard(heldCard, wide = false, focused = true)
                    },
                )
            }
        }
    }
}

// Large-text layout (130%+): picture gives way to ambient ground; keeps lead and row composed so Down/Up stay
// synchronous, and glides only the row so Play stays visible throughout.
@Composable
private fun LargeHomeContent(
    home: HomeState,
    listHeight: Dp,
    glideDuration: Int,
    easing: CubicBezierEasing,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    onRetryContinue: RetryContinue?,
    onOpenCardMenu: ((SampleCard, androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onA11yMarkWatched: ((SampleCard, androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onA11yRemoveContinue: ((SampleCard, androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    onHoldFilmPoster: ((WatchedMenuItem, Boolean) -> Unit)? = null,
) {
    val slot = home.activeSlot
    val onLead = home.topRow < 0 && home.headCard != null
    val topInset = if (LocalDensity.current.fontScale >= LARGEST_TEXT) Tokens.sysSpaceInsetY else 150
    val density = LocalDensity.current
    val headingTop = if (onLead) CW_HEADING_TOP else Tokens.sysSpaceInsetY
    val relativeCardsTop = if (onLead) CW_CARDS_TOP - CW_HEADING_TOP else 64
    val targetTopPx = with(density) { headingTop.tvDp.toPx() }
    val rowTop = remember { Animatable(targetTopPx) }
    LaunchedEffect(targetTopPx, glideDuration) {
        if (glideDuration <= 0) {
            rowTop.snapTo(targetTopPx)
        } else {
            rowTop.animateTo(targetTopPx, tween(glideDuration, easing = easing))
        }
    }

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
            key(row.row.key) {
                HomeRow(
                    state = row,
                    rowIndex = shownRowIndex,
                    home = home,
                    headingTop = 0,
                    cardsTop = relativeCardsTop,
                    large = true,
                    interactive = !onLead,
                    showPosition = !onLead,
                    listHeight = listHeight,
                    onOpen = onOpen,
                    onPlay = onPlay,
                    modifier = Modifier.offset { IntOffset(0, rowTop.value.roundToInt()) },
                    onOpenCardMenu = if (row.row.wide) onOpenCardMenu else null,
                    onA11yMarkWatched = if (row.row.wide) onA11yMarkWatched else null,
                    onA11yRemoveContinue = if (row.row.wide) onA11yRemoveContinue else null,
                    onHoldFilmPoster = if (!row.row.wide) onHoldFilmPoster else null,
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
