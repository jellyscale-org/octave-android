package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.NoChasing
import dev.octave.tv.leaveForRail
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.library.pictureMarkIdOf
import dev.octave.tv.spokenWithPictureMark
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.prefetchWindow
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sharedWords
import dev.octave.tv.showsWhole
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.WatchedMenuItem
import dev.octave.tv.title.holdSelectWatchedMenu
import dev.octave.tv.title.titleKind
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private const val PREFETCH_AHEAD = 6

internal val ROW_HEADING = OctaveType.body.copy(fontWeight = FontWeight.SemiBold)

// Keeps LazyRow item keys unique even if a server list repeats the exact same title card twice in one row.
internal fun uniqueCardKeys(cards: List<SampleCard>): List<String> {
    val seen = mutableMapOf<String, Int>()
    return cards.map { card ->
        val base = card.cardKey().encode()
        val count = seen.getOrDefault(base, 0)
        seen[base] = count + 1
        if (count == 0) base else "$base\u001f#$count"
    }
}

private fun KeyEvent.isSidewaysPress(): Boolean =
    type == KeyEventType.KeyDown && (key == Key.DirectionLeft || key == Key.DirectionRight)

// One horizontal row on Home, positioned at exact canvas coordinates (`headingTop` and `cardsTop` in canvas px).
// `LazyRow` uses `padding` + vertical ring room so the row's layout box contains the heading, cards, and full lifted
// focus ring — preventing alpha layers from clipping cards or rings while fading. When `interactive` is false
// (peeking at the foot), nothing in the row can receive focus or be read by screen readers.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRow(
    state: RowState,
    rowIndex: Int,
    home: HomeState,
    headingTop: Int,
    cardsTop: Int?,
    large: Boolean,
    interactive: Boolean,
    showPosition: Boolean,
    listHeight: Dp,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    modifier: Modifier = Modifier,
    cardsTopDeltaPx: () -> Float = { 0f },
    onOpenCardMenu: ((SampleCard, Rect) -> Unit)? = null,
    onA11yMarkWatched: ((SampleCard, Rect) -> Unit)? = null,
    onA11yRemoveContinue: ((SampleCard, Rect) -> Unit)? = null,
    onHoldFilmPoster: ((WatchedMenuItem, openedByHold: Boolean) -> Unit)? = null,
) {
    val heading = state.row.genre?.let { stringResource(state.row.heading, it) } ?: stringResource(state.row.heading)
    val cards = state.row.cards
    val wide = state.row.wide
    val railEntry = LocalRailEntry.current
    val scope = rememberCoroutineScope()
    val layout = when {
        !large -> CardLayout.Card
        interactive -> CardLayout.Large
        else -> CardLayout.Peeking
    }
    val place = rowPlace(wide, layout)
    val pictureReachCanvas = liftedRingReach(place.pictureWidth, PICTURE_LIFT)
    val verticalRingCanvas = if (layout == CardLayout.Peeking) 0 else liftedRingReach(place.pictureHeight, PICTURE_LIFT)
    val verticalRingDp = verticalRingCanvas.tvDp
    val leastCanvas = when (layout) {
        CardLayout.Card, CardLayout.Large -> pictureReachCanvas
        CardLayout.Peeking -> Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth
    }
    val (leastInView, pictureWidthPx) = with(LocalDensity.current) { leastCanvas.tvDp.toPx() to place.pictureWidth.toPx() }
    val reducedMotion by rememberUpdatedState(isReducedMotion())
    val follower = remember(state, scope, leastInView, pictureWidthPx) {
        FocusFollower(state.scroll, scope, leastInView, pictureWidthPx) { reducedMotion }
    }
    val density = LocalDensity.current
    val prefetchPixels = with(density) { place.pictureWidth.roundToPx() to place.pictureHeight.roundToPx() }
    if (interactive) {
        PrefetchUpcomingCards(state, cards, wide, layout, prefetchPixels.first, prefetchPixels.second)
    }
    RestAtPlaceWhenRelaidOut(state, layout)
    val wordsHeight = largeWordsHeight(heading, listHeight, place.above)
    val itemKeys = remember(cards) { uniqueCardKeys(cards) }
    // On Empty CW, row 0 sits directly below Play/Details and must stay focusable synchronously for rapid Down/Up
    // combos; peeking rows under another row (e.g. row 1 under CW or next poster row at y 990) cannot be focused
    // and are hidden from screen readers.
    val allowFocus = interactive || (rowIndex == 0 && !home.hasContinueRow && !home.continueFailed)
    val peekingModifier = if (!allowFocus) {
        Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {}
    } else {
        Modifier
    }

    Box(modifier.fillMaxWidth().then(peekingModifier)) {
        // Heading placed at exact canvas y (`headingTop`).
        RowHeading(
            state = state,
            heading = heading,
            showPosition = showPosition && large && interactive,
            modifier = Modifier.padding(top = headingTop.tvDp),
        )
        // Cards row padded inside the Box (plus ring room above and below) so alpha fading never clips any card or ring.
        if (cardsTop != null) {
            val topPadding = (cardsTop.tvDp - verticalRingDp).coerceAtLeast(0.dp)
            CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
                LazyRow(
                    state = state.scroll,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = topPadding)
                        .offset { IntOffset(0, cardsTopDeltaPx().roundToInt()) }
                        .focusProperties {
                            onEnter = {
                                if (!allowFocus) {
                                    cancelFocusChange()
                                } else if (!state.focusPlace()) {
                                    state.scroll.jumpToRest(state.place)
                                    if (!state.focusPlace()) cancelFocusChange()
                                }
                            }
                            onExit = {
                                if (!allowFocus) {
                                    cancelFocusChange()
                                } else {
                                    if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                                    if (requestedFocusDirection == FocusDirection.Left) leaveForRail(railEntry)
                                }
                            }
                        }
                        .focusGroup()
                        .onPreviewKeyEvent {
                            if (!allowFocus) return@onPreviewKeyEvent false
                            if (it.isSidewaysPress()) follower.catchUp(state.place)
                            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (it.nativeKeyEvent.keyCode) {
                                AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (home.topRow == ON_LEAD) home.focusDownFromLead() else home.focusDownFromRow(rowIndex)
                                }
                                AndroidKeyEvent.KEYCODE_DPAD_UP -> home.focusUpFromRow(rowIndex)
                                else -> false
                            }
                        }
                        .semantics {
                            contentDescription = heading
                            scrollBy { x, _ -> if (interactive) follower.scrollFromOutside(state.place, x) else false }
                        },
                    contentPadding = PaddingValues(
                        start = place.start,
                        end = place.end,
                        top = verticalRingDp,
                        bottom = verticalRingDp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(place.gutter),
                ) {
                    itemsIndexed(
                        items = cards,
                        key = { index, _ -> itemKeys[index] },
                    ) { index, card ->
                        val cardKey = card.cardKey()
                        if (index == state.place && allowFocus) KeepComposed()
                        var focused by remember { mutableStateOf(false) }
                        val whole by remember(state) { derivedStateOf { state.scroll.showsWhole(index) } }
                        val name = cardName(card, wide, withNote = layout == CardLayout.Large)
                        val action = card.progress?.let { stringResource(continueAction(it)) }
                        val hasHoldMenu = wide && allowFocus && onOpenCardMenu != null
                        val hasFilmWatchedMenu = !wide && allowFocus && card.kind is SampleKind.Film && onHoldFilmPoster != null
                        val detailsLabel = if (hasHoldMenu) stringResource(SharedR.string.action_details) else ""
                        val markLabel = when {
                            hasHoldMenu -> markWatchedLabel(card)
                            hasFilmWatchedMenu -> stringResource(SharedR.string.action_mark_watched)
                            else -> ""
                        }
                        val removeLabel = if (hasHoldMenu) stringResource(SharedR.string.action_remove_from_continue) else ""
                        var cardBounds by remember { mutableStateOf(Rect.Zero) }
                        var holdJob by remember { mutableStateOf<Job?>(null) }
                        var holdOpened by remember { mutableStateOf(false) }
                        val size = if (layout == CardLayout.Large) Modifier.fillParentMaxWidth() else Modifier
                        val activate = {
                            if (card.progress == null) {
                                onOpen(card.id, card.title, card.kind.titleKind())
                            } else {
                                onPlay(playAsk(card))
                            }
                        }
                        Box(
                            size
                                .focusRequester(state.requesterFor(cardKey))
                                .focusProperties { canFocus = allowFocus }
                                .onGloballyPositioned { coords ->
                                    cardBounds = Rect(
                                        coords.positionInRoot(),
                                        Size(coords.size.width.toFloat(), coords.size.height.toFloat()),
                                    )
                                }
                                .onFocusChanged {
                                    focused = it.isFocused
                                    if (!it.isFocused) {
                                        holdJob?.cancel()
                                        holdJob = null
                                        holdOpened = false
                                        return@onFocusChanged
                                    }
                                    if (!allowFocus) return@onFocusChanged
                                    home.cardFocused(rowIndex, index)
                                    follower.follow(index)
                                }
                                .holdSelectWatchedMenu(
                                    enabled = hasFilmWatchedMenu,
                                    boundsProvider = { cardBounds },
                                    onShortPress = activate,
                                    onHold = { rect ->
                                        onHoldFilmPoster!!(WatchedMenuItem(card.id, markLabel, watched = false, rect), true)
                                    },
                                )
                                .onPreviewKeyEvent { event ->
                                    if (!hasHoldMenu) return@onPreviewKeyEvent false
                                    val code = event.nativeKeyEvent.keyCode
                                    val isSelect = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER
                                    if (!isSelect) return@onPreviewKeyEvent false
                                    when (event.nativeKeyEvent.action) {
                                        AndroidKeyEvent.ACTION_DOWN -> {
                                            if (event.nativeKeyEvent.repeatCount == 0 && holdJob == null) {
                                                holdOpened = false
                                                holdJob = scope.launch {
                                                    delay(HOLD_SELECT_MS)
                                                    holdOpened = true
                                                    onOpenCardMenu(card, cardBounds)
                                                }
                                            }
                                            true
                                        }
                                        AndroidKeyEvent.ACTION_UP -> {
                                            holdJob?.cancel()
                                            holdJob = null
                                            if (holdOpened) {
                                                holdOpened = false
                                            } else {
                                                activate()
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                .semantics {
                                    contentDescription = name
                                    if (hasHoldMenu) {
                                        customActions = buildList {
                                            add(CustomAccessibilityAction(detailsLabel) { onOpen(card.id, card.title, card.kind.titleKind()); true })
                                            if (onA11yMarkWatched != null) {
                                                add(CustomAccessibilityAction(markLabel) { onA11yMarkWatched(card, cardBounds); true })
                                            }
                                            if (onA11yRemoveContinue != null) {
                                                add(CustomAccessibilityAction(removeLabel) { onA11yRemoveContinue(card, cardBounds); true })
                                            }
                                        }
                                    } else if (hasFilmWatchedMenu) {
                                        customActions = listOf(
                                            CustomAccessibilityAction(markLabel) {
                                                onHoldFilmPoster!!(WatchedMenuItem(card.id, markLabel, watched = false, cardBounds), false)
                                                true
                                            },
                                        )
                                    }
                                }
                                .clickable(
                                    enabled = allowFocus,
                                    interactionSource = null,
                                    indication = null,
                                    onClickLabel = action,
                                    onClick = activate,
                                ),
                        ) {
                            when (layout) {
                                CardLayout.Card -> HomeCard(card, wide, focused = focused && interactive)
                                CardLayout.Large -> LargeHomeCard(card, wide, focused && interactive, wordsHeight) { whole }
                                CardLayout.Peeking -> PeekingCard(card, wide)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun cardName(card: SampleCard, wide: Boolean, withNote: Boolean): String {
    val mark = LocalPictureMarks.current?.markOf(pictureMarkIdOf(card))
    val spoken = spokenWithPictureMark(spokenName(card, wide), mark)
    val note = card.note
    if (!withNote || note == null) return spoken
    return "$spoken. $note"
}

@Composable
private fun RestAtPlaceWhenRelaidOut(state: RowState, layout: CardLayout) {
    val laidOut = remember(state) { arrayOf(layout) }
    SideEffect {
        if (laidOut[0] == layout) return@SideEffect
        laidOut[0] = layout
        state.scroll.requestScrollToItem(state.place)
    }
}

@Composable
private fun RowHeading(state: RowState, heading: String, showPosition: Boolean, modifier: Modifier = Modifier) {
    val position = sharedWords(
        SharedR.string.home_card_position,
        "position" to state.place + 1,
        "count" to state.row.cards.size,
    ).takeIf { showPosition }
    Row(
        modifier.padding(start = CONTENT_START.tvDp, end = Tokens.sysSpaceInsetX.tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
    ) {
        val color = OctaveColors.textPrimary
        OctaveText(heading, ROW_HEADING, Modifier.alignByBaseline().semantics { heading() }, color)
        position?.let { OctaveText(it, OctaveType.meta, Modifier.alignByBaseline(), OctaveColors.textSecondary) }
    }
}

@Composable
private fun largeWordsHeight(heading: String, listHeight: Dp, topRoom: Dp): Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val headingHeight = remember(heading, density) {
        with(density) { measurer.measure(heading, ROW_HEADING).size.height.toDp() }
    }
    val room = listHeight - headingHeight - topRoom - Tokens.sysSpaceInsetY.tvDp
    return max(room, Tokens.sysSpaceS.tvDp)
}

@Composable
private fun PrefetchUpcomingCards(
    state: RowState,
    cards: List<SampleCard>,
    wide: Boolean,
    layout: CardLayout,
    pictureWidth: Int,
    pictureHeight: Int,
) {
    val source = LocalPictureSource.current
    LaunchedEffect(source.server, state, cards, wide, layout, pictureWidth, pictureHeight) {
        if (layout == CardLayout.Peeking) return@LaunchedEffect
        val wanted = snapshotFlow {
            val place = state.place
            if (place <= 0) return@snapshotFlow emptySet()
            val lastVisible = state.scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: place
            val start = (lastVisible + 1).coerceAtLeast(place + 1)
            val end = (start + PREFETCH_AHEAD).coerceAtMost(cards.size)
            buildSet {
                for (index in start until end) {
                    val card = cards[index]
                    val name = (if (wide) card.art.wide else card.art.poster) ?: continue
                    add(DrawnPicture(name, pictureWidth, pictureHeight))
                }
            }
        }
        prefetchWindow(source, wanted)
    }
}
