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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.octave.tv.CONTENT_START
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.title.LARGEST_TEXT
import dev.octave.tv.title.TitleColoredFor
import dev.octave.tv.title.TitleKind
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// Describes one Home row slot on screen (or kept offscreen above for synchronous Up focus).
private data class RowSlot(
    val rowIndex: Int,
    val state: RowState,
    val headingTop: Int,
    val cardsTop: Int?,
    val interactive: Boolean,
    val offscreen: Boolean = false,
)

// Keeps per-row layout/draw animations alive across slot changes so arriving rows glide from where they actually
// stood and leaving rows fade out where they stood without per-frame recomposition.
private class RowMotion(initialTopPx: Float, initialAlpha: Float) {
    val top = Animatable(initialTopPx)
    val alpha = Animatable(initialAlpha)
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
    home.reducedMotion = reducedMotion

    val heldKeys = LocalHeldDirectionKeys.current
    val backdrop = rememberHomeBackdrop(home, heldKeys, large, reducedMotion)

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

    val tokens = OctaveTokens
    val easing = remember(tokens.sysMotionEasingEnter) {
        tokens.sysMotionEasingEnter.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    }
    val density = LocalDensity.current
    val glideDuration = if (reducedMotion) 0 else tokens.sysMotionDurationEnter

    // Wrap the page in TitleColoredFor driven by the settled backdrop color so picture, ground, and shade crossfade
    // together after the 300 ms rest (including from 130% text where the picture gives way to the ground).
    TitleColoredFor(backdrop.shown.color) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val listHeight = maxHeight - Tokens.sysSpaceInsetY.tvDp
            HomeBackdrop(
                controller = backdrop,
                displayZone = { home.activeZone },
                largeText = large,
            )

            if (large) {
                LargeHomeContent(home, listHeight, glideDuration, easing, onOpen, onPlay, onRetryContinue)
            } else {
                val slot = home.activeSlot
                val activeZone = home.activeZone
                val failedCw = activeZone == HomeZone.Continue && home.continueFailed && onRetryContinue != null

                // Words above the poster row (immediate update on focus change).
                val showLeadWords = activeZone == HomeZone.Continue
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

                val motions = remember(home) { mutableMapOf<Int, RowMotion>() }
                visibleSlots.forEach { entry ->
                    key(entry.state.row.heading) {
                        val headingKey = entry.state.row.heading
                        val targetTopPx = with(density) { entry.headingTop.tvDp.toPx() }
                        val targetAlpha = if (entry.offscreen) 0f else 1f
                        val motion = motions.getOrPut(headingKey) {
                            RowMotion(initialTopPx = targetTopPx, initialAlpha = targetAlpha)
                        }
                        LaunchedEffect(motion, targetTopPx, targetAlpha, glideDuration) {
                            if (glideDuration <= 0) {
                                motion.top.snapTo(targetTopPx)
                                motion.alpha.snapTo(targetAlpha)
                                return@LaunchedEffect
                            }
                            val spec = tween<Float>(glideDuration, easing = easing)
                            if (entry.offscreen) {
                                // Fade the leaving row out where it stands instead of snapping it off screen.
                                motion.alpha.animateTo(0f, spec)
                                motion.top.snapTo(targetTopPx)
                            } else {
                                launch { motion.top.animateTo(targetTopPx, spec) }
                                launch { motion.alpha.animateTo(1f, spec) }
                            }
                        }
                        val relativeCardsTop = entry.cardsTop?.let { it - entry.headingTop }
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
                            cardsTop = relativeCardsTop,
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

                // Draw HomeLeadBlock above the gliding row so a departing row never covers Play's focus ring on Up.
                // Keep it composed offscreen on poster rows so Up focuses Play synchronously on the same frame.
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
            key(row.row.heading) {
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
