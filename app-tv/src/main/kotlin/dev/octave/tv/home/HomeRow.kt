package dev.octave.tv.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.leaveForRail
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import dev.octave.tv.NoChasing
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.prefetchWindow
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sharedWords
import dev.octave.tv.showsWhole
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.titleKind
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt

private const val PREFETCH_AHEAD = 6

private fun KeyEvent.isSidewaysPress(): Boolean =
    type == KeyEventType.KeyDown && (key == Key.DirectionLeft || key == Key.DirectionRight)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LazyItemScope.HomeRow(
    state: RowState,
    // The row Up goes to; none above the first.
    above: RowState?,
    large: Boolean,
    // Rows below the one with focus show their pictures only.
    captioned: () -> Boolean,
    // The height a large card's words may take: from under the row's heading to the foot of the safe area.
    listHeight: Dp,
    onFocus: () -> Unit,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    modifier: Modifier = Modifier,
    // Where the heading sits in the row's room.
    headingPlace: Modifier = Modifier,
    // Which card draws the ring while the page glides between rows.
    ring: RowRing? = null,
    // Hears where the top of a lifted card's ring is on the screen, in canvas pixels.
    onRingTopPlaced: ((Float) -> Unit)? = null,
) {
    val heading = stringResource(state.row.heading)
    val cards = state.row.cards
    val wide = state.row.wide
    val railEntry = LocalRailEntry.current
    val scope = rememberCoroutineScope()
    // Read as the screen is composed at large text, where a row changes how it is laid out when it gains or loses
    // focus; below it only drawing reads it, so captions change without composing anything again.
    val layout = when {
        !large -> CardLayout.Card
        captioned() -> CardLayout.Large
        else -> CardLayout.Peeking
    }
    // Where its cards stand, and how big the picture at a card's start is, which carries its ring.
    val place = rowPlace(wide, layout, state.shrinkSteps)
    val picture = place.picture
    // While gliding, the follower keeps that much of the picture in view: a card row's lifted ring reach; a large
    // card's picture stands that far inside its card besides, so both count there.
    val pictureReachCanvas = liftedRingReach(picture, PICTURE_LIFT)
    val leastCanvas = when (layout) {
        CardLayout.Card -> pictureReachCanvas
        CardLayout.Large -> pictureReachCanvas
        CardLayout.Peeking -> Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth
    }
    val (leastInView, pictureWidth) = with(LocalDensity.current) { leastCanvas.tvDp.toPx() to picture.toPx() }
    val reducedMotion by rememberUpdatedState(isReducedMotion())
    val follower = remember(state, scope, leastInView, pictureWidth) {
        FocusFollower(state.scroll, scope, leastInView, pictureWidth) { reducedMotion }
    }
    val wordsHeight = largeWordsHeight(heading, listHeight, place.above)
    val density = LocalDensity.current
    val unit = with(density) { 1.tvDp.toPx() }
    // From the row's pictures' room down to the end of a full caption, in pixels.
    val tall = pictureHeight(picture, wide)
    val captionedBelowHeading = with(density) { (place.above + tall).roundToPx() } + fullCaptionReach(tall)
    val prefetchPixels = with(density) { picture.roundToPx() to tall.roundToPx() }
    PrefetchUpcomingCards(state, cards, wide, layout, prefetchPixels.first, prefetchPixels.second)
    RestAtPlaceWhenRelaidOut(state, layout)
    Column(modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) onFocus() }) {
        RowHeading(state, heading, layout, headingPlace)
        // The follower scrolls the row, not Compose's own bring-into-view.
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
            LazyRow(
                state = state.scroll,
                // Full width, so that a short row is still the one below a card far to the right.
                modifier = Modifier
                    .fillMaxWidth()
                    // The room above the pictures holds their lifted ring, `s` under the row's top.
                    .onGloballyPositioned { row ->
                        onRingTopPlaced?.invoke(row.positionInRoot().y / unit + Tokens.sysSpaceS)
                        state.captionedHeight = row.positionInParent().y.roundToInt() + captionedBelowHeading
                    }
                    .focusProperties {
                        // A row is entered at the card it last had, drawn since then or not.
                        onEnter = { state.focusPlace() }
                        // Right stops at the row's end, never jumping to another row; Left from its first card
                        // reaches the rail. Up goes to the row above by name, not by which control is drawn
                        // nearest: the lead, kept composed off screen, stays where the page last measured it, which
                        // can be nearer than that row.
                        onExit = {
                            if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                            if (requestedFocusDirection == FocusDirection.Left) leaveForRail(railEntry)
                            if (requestedFocusDirection == FocusDirection.Up) above?.focusPlace()
                        }
                    }
                    .focusGroup()
                    .onPreviewKeyEvent {
                        if (it.isSidewaysPress()) follower.catchUp(state.place)
                        false
                    }
                    .semantics {
                        contentDescription = heading
                        // In place of the row's own: a screen reader scrolls the row, and shows a card, through it.
                        scrollBy { x, _ -> follower.scrollFromOutside(state.place, x) }
                    },
                contentPadding = PaddingValues(start = place.start, end = place.end, top = place.above),
                horizontalArrangement = Arrangement.spacedBy(place.gutter),
            ) {
                itemsIndexed(cards) { index, card ->
                    // Up or Down can come back to the row's place before the row has scrolled to it.
                    if (index == state.place) KeepComposed()
                    var focused by remember { mutableStateOf(false) }
                    val isPlace = index == state.place
                    // Ring, lift and play mark: on the focused card, unless another keeps them while the page glides.
                    val ringed = ring?.drawn(focused, isPlace) ?: focused
                    val placed = Modifier.onGloballyPositioned { picture ->
                        val top = picture.positionInRoot().y
                        ring?.placed(focused, index == state.place, top, top + picture.size.height)
                    }
                    // Keyed by the row's state: choosing Home again brings a new one to the same item.
                    val whole by remember(state) { derivedStateOf { state.scroll.showsWhole(index) } }
                    val name = cardName(card, wide, withNote = layout == CardLayout.Large)
                    // On Continue watching, Select resumes, or plays a title not yet started.
                    val action = card.progress?.let { stringResource(continueAction(it)) }
                    // One focus target for the card whatever its layout, so focus stays on it as the layout changes.
                    val size = if (layout == CardLayout.Large) Modifier.fillParentMaxWidth() else Modifier
                    Box(
                        size
                            .focusRequester(state.cards[index])
                            .onFocusChanged {
                                focused = it.isFocused
                                if (!it.isFocused) return@onFocusChanged
                                state.place = index
                                follower.follow(index)
                            }
                            .semantics { contentDescription = name }
                            // Select resumes a card with a place, and opens any other's page.
                            .clickable(interactionSource = null, indication = null, onClickLabel = action) {
                                if (card.progress == null) {
                                    onOpen(card.id, card.title, card.kind.titleKind())
                                    return@clickable
                                }
                                onPlay(playAsk(card))
                            },
                    ) {
                        when (layout) {
                            CardLayout.Card -> HomeCard(card, wide, state.shrinkSteps, ringed, captioned, placed)
                            // Nothing at large text is outside the safe area: a large card's words show once it is
                            // whole inside it.
                            CardLayout.Large -> LargeHomeCard(card, wide, ringed, wordsHeight, placed) { whole }
                            CardLayout.Peeking -> PeekingCard(card, wide)
                        }
                    }
                }
            }
        }
    }
}

// The card's name for a screen reader. At large text it carries the note, which only that layout puts on the card.
@Composable
private fun cardName(card: SampleCard, wide: Boolean, withNote: Boolean): String {
    val spoken = spokenName(card, wide)
    val note = card.note
    if (!withNote || note == null) return spoken
    return "$spoken. $note"
}

// A row whose layout changes, gaining or losing focus at large text, rests at its place in the new one, where the
// place's card is the first: the follower knew only the old layout.
@Composable
private fun RestAtPlaceWhenRelaidOut(state: RowState, layout: CardLayout) {
    val laidOut = remember(state) { arrayOf(layout) }
    SideEffect {
        if (laidOut[0] == layout) return@SideEffect
        laidOut[0] = layout
        state.scroll.requestScrollToItem(state.place)
    }
}

// A row's heading: 28 SemiBold, in the secondary tone.
internal val ROW_HEADING = OctaveType.body.copy(fontWeight = FontWeight.SemiBold)

// What the row holds. At large text the focused row also gives the focused card's place, and a row below gives none.
@Composable
private fun RowHeading(state: RowState, heading: String, layout: CardLayout, place: Modifier) {
    val position = sharedWords(
        SharedR.string.home_card_position,
        "position" to state.place + 1,
        "count" to state.row.cards.size,
    ).takeIf { layout == CardLayout.Large }
    Row(
        place.padding(start = CONTENT_START.tvDp, end = Tokens.sysSpaceInsetX.tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
    ) {
        val secondary = OctaveColors.textSecondary
        OctaveText(heading, ROW_HEADING, Modifier.alignByBaseline().semantics { heading() }, secondary)
        position?.let { OctaveText(it, OctaveType.meta, Modifier.alignByBaseline(), secondary) }
    }
}

// The list's height less the row's heading above a large card, the room over the card for its ring (`topRoom`) and
// the foot of the safe area.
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
