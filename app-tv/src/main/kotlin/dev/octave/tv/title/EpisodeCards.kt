package dev.octave.tv.title

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.NoChasing
import dev.octave.tv.home.Artwork
import dev.octave.tv.home.PlaceLine
import dev.octave.tv.home.captionLines
import dev.octave.tv.home.runningTime
import dev.octave.tv.home.timeLeft
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import kotlin.math.roundToInt

// An episode card's still, in canvas pixels.
internal const val EPISODE_PICTURE = "episode-picture"
internal const val EPISODE_ROW = "episode-row"
internal const val CARD_WIDTH = 344
internal const val CARD_HEIGHT = 194

// Above the default text size the cards grow with the text, so their words stay whole.
internal class CardSize(val width: Int, val height: Int)

internal fun cardSize(fontScale: Float): CardSize = when {
    fontScale >= 2f -> CardSize(620, 349)
    fontScale > 1f -> CardSize(447, 252)
    else -> CardSize(CARD_WIDTH, CARD_HEIGHT)
}

// A card's description runs one line, two above the default text size.
private const val DESCRIPTION_LINES = 1
private const val LARGER_DESCRIPTION_LINES = 2

// The open season's episodes as a row of cards, cut by the screen's edges. Changing season crossfades the row, at
// once where the season was entered before it showed.
@Composable
internal fun EpisodeCards(state: ShowPageState, modifier: Modifier) {
    val seasonChange = if (state.seasonAtOnce) 0 else OctaveTokens.sysMotionDurationCrossfade
    FocusEnteredSeason(state)
    Crossfade(state.season, modifier, tween(seasonChange), label = "season") { season ->
        val episodes = state.page.seasons[season].episodes
        if (episodes.isEmpty()) {
            EmptySeason()
        } else {
            CardRow(state, season, episodes)
        }
    }
}

// A season entered before it showed takes focus at its card once drawn, and the presses that waited go on.
@Composable
private fun FocusEnteredSeason(state: ShowPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state, state.season) {
        withFrameNanos {}
        if (!state.focusPendingRow()) return@LaunchedEffect
        withFrameNanos {}
        openGate()
    }
}

@Composable
private fun EmptySeason() {
    Column(Modifier.padding(start = CONTENT_START.tvDp)) {
        OctaveText(sharedWords(SharedR.string.empty_season_title), OctaveType.subheading)
        OctaveText(
            sharedWords(SharedR.string.empty_season_body),
            OctaveType.body,
            Modifier.capLineBelow(Tokens.sysSpaceS.tvDp, OctaveType.body),
            OctaveColors.textSecondary,
        )
    }
}

// The cards `gutter` apart from the left safe edge. Left or Right scrolls the row as focus moves, just far enough
// that the focused card is whole inside the safe area; above the default text size it moves by whole cards and
// the cards that scrolled past the left edge are hidden, leaving the ring's reach. With reduced motion it
// jumps.
@Composable
private fun CardRow(state: ShowPageState, season: Int, episodes: List<SampleEpisodeFacts>) {
    val scroll = state.cardRow(season)
    FollowFocusedCard(state, season, scroll)
    val whole = LocalDensity.current.fontScale > 1f
    // The row's viewport starts the lifted ring's reach left of the safe edge, and the first card rests that
    // reach inside it again, so a lifted first card's whole ring is inside the safe area and clear of the clip;
    // the row's end takes the same reach, so the last card's ring is inside at the far end too.
    val cardWidth = cardSize(LocalDensity.current.fontScale).width
    val reach = liftedRingReach(cardWidth, PICTURE_LIFT).tvDp
    // The row scrolls itself, rather than to whatever focus asks to bring into view.
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = CONTENT_START.tvDp - reach)
                .then(if (whole) Modifier.horizontallyClipped() else Modifier),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag(EPISODE_ROW)
                    .horizontalScroll(scroll, enabled = false)
                    .padding(start = reach * 2, end = Tokens.sysSpaceInsetX.tvDp + reach),
                horizontalArrangement = Arrangement.spacedBy(cardGap(cardWidth).tvDp),
            ) {
                episodes.forEachIndexed { index, facts -> EpisodeCard(state, EpisodeAt(season, index), facts) }
            }
        }
    }
}

@Composable
private fun FollowFocusedCard(state: ShowPageState, season: Int, scroll: ScrollState) {
    val reducedMotion = isReducedMotion()
    val density = LocalDensity.current
    val width = cardSize(density.fontScale).width
    val wholeCards = density.fontScale > 1f
    LaunchedEffect(state, season, reducedMotion, width) {
        val row = with(density) {
            // Both insets carry the lifted ring's reach: a card rests whole with its lifted shape and ring
            // inside the safe area at either end.
            CardRowGeometry(
                width = width.tvDp.roundToPx(),
                stride = (width + cardGap(width)).tvDp.roundToPx(),
                insets = (CONTENT_START + Tokens.sysSpaceInsetX + 2 * liftedRingReach(width, PICTURE_LIFT)).tvDp.roundToPx(),
                screen = STAGE_WIDTH.tvDp.roundToPx(),
                wholeCards = wholeCards,
            )
        }
        snapshotFlow { state.listFocus()?.takeIf { it.season == season } }
            .filterNotNull()
            .collectLatest { at ->
                val target = row.restFor(at.episode, scroll.value).coerceIn(0, scroll.maxValue)
                if (reducedMotion) scroll.scrollTo(target) else scroll.animateScrollTo(target)
            }
    }
}

// The gap between cards, in canvas pixels: the gutter, or where a large card's lifted ring would reach its
// neighbor, a pixel past that ring, so the lifted card and its ring touch nothing.
private fun cardGap(cardWidth: Int): Int = maxOf(Tokens.sysSpaceGutter, liftedRingReach(cardWidth, PICTURE_LIFT) + 1)

// Clips the row at its left edge only, so the ring round a card at that edge still draws its reach.
private fun Modifier.horizontallyClipped(): Modifier = drawWithContent {
    val contents = { drawContent() }
    clipRect(top = -size.height, bottom = 2 * size.height) { contents() }
}

// A row of cards all one width, in pixels along it.
private class CardRowGeometry(
    val width: Int,
    val stride: Int,
    // The room the row keeps at its two ends together: from the content's start, and to the safe area's end.
    val insets: Int,
    val screen: Int,
    val wholeCards: Boolean,
) {
    // Where the row rests to show the card wholly inside the safe area: moving as little as it can, or above
    // the default text size on a whole card, the least offset that does.
    fun restFor(card: Int, from: Int): Int {
        val start = card * stride
        val least = from.coerceAtLeast(start + width + insets - screen).coerceIn(0, start)
        if (!wholeCards) return least
        return (least + stride - 1) / stride * stride
    }
}

// A card: its still with the viewer's place on its foot, one meta line, its name and its description. No button and
// no hint: Select plays it; holding Select, the Menu key or an accessibility action opens its menu
// (ShowPageState.key). Focus changes only the ring round the still.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeCard(state: ShowPageState, at: EpisodeAt, facts: SampleEpisodeFacts) {
    var focused by remember { mutableStateOf(false) }
    val shown = facts.copy(watched = state.isWatched(at))
    val now = currentMinute()
    val listed = { state.season == at.season }
    val title = episodeTitle(facts)
    SideEffect { state.named(at, title) }
    val name = listOfNotNull(spokenEpisode(shown, now), facts.note).joinToString(", ")
    val actions = rowActions(state, at, title)
    val openMenu = stringResource(SharedR.string.a11y_open_episode_menu)
    val gap = stageGaps().lines
    val lines = if (LocalDensity.current.fontScale > 1f) LARGER_DESCRIPTION_LINES else DESCRIPTION_LINES
    val size = cardSize(LocalDensity.current.fontScale)
    Column(
        Modifier
            .width(size.width.tvDp)
            .focusRequester(state.episode(at))
            // Only the open season's cards, not one fading out.
            .focusProperties { canFocus = listed() }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ShowSpot.Episode(at))
            }
            .semantics {
                contentDescription = name
                customActions = actions
            }
            // For accessibility services: the remote's Select and Menu come through the page (ShowPageState.key).
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onLongClickLabel = openMenu,
                onLongClick = { state.openEpisodeMenu(at, title) },
            ) { state.playEpisode(at, fromPlace = true) },
    ) {
        CardStill(facts.still, placeShown(facts, shown.watched), focused, size.width, size.height)
        // The still sits `l` above its caption, so its lift and ring clear the words.
        OctaveText(cardMeta(shown), OctaveType.time, Modifier.capLineBelow(Tokens.sysSpaceL.tvDp, OctaveType.time), OctaveColors.textSecondary, 1)
        OctaveText(title, OctaveType.cardTitle, Modifier.capLineBelow(gap, OctaveType.cardTitle), maxLines = captionLines())
        facts.note?.let {
            OctaveText(it, OctaveType.meta, Modifier.capLineBelow(gap, OctaveType.meta), OctaveColors.textSecondary, lines)
        }
    }
}

// The episode menu's actions, each its own accessibility action on the card.
@Composable
internal fun rowActions(state: ShowPageState, at: EpisodeAt, title: String): List<CustomAccessibilityAction> {
    return episodeActions(state, at).map { action ->
        CustomAccessibilityAction(stringResource(action.words)) {
            actFromRow(state, at, title, action)
            true
        }
    }
}

// The rose bar on a card's foot: full for a watched episode, to the viewer's place for one under way, none otherwise.
internal fun placeShown(facts: SampleEpisodeFacts, watched: Boolean): Float? {
    if (watched) return 1f
    return facts.place?.watched
}

// The still, or the placeholder tone where there is none, with the place bar on its foot and the ring round it.
// The bar keeps to the still's rounded corners: square ends would touch the ring's corners, the same rose.
@Composable
internal fun CardStill(still: String?, place: Float?, focused: Boolean, width: Int, height: Int) {
    val size = Modifier.size(width.tvDp, height.tvDp).testTag(EPISODE_PICTURE)
    val ringed = size.focusLift(focused, PICTURE_LIFT).focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.poster)
    // Clipped after the ring, so the ring drawn outside the still stays whole.
    Box(ringed.clip(cornerShape(OctaveCorners.poster))) {
        if (still == null) {
            Box(size.background(OctaveColors.placeholder, cornerShape(OctaveCorners.poster)))
        } else {
            Artwork("", SampleArt(wide = still), wide = true, width.tvDp, height.tvDp)
        }
        place?.let { PlaceLine(it, width.tvDp, Modifier.align(Alignment.BottomStart)) }
    }
}

// "Episode 4 · 22 min left"; "Episode 2 · 49 min · Watched"; "Episode 1 · New · 50 min".
@Composable
private fun cardMeta(facts: SampleEpisodeFacts): String {
    val number = sharedWords(SharedR.string.format_episode_untitled, "episode" to facts.number.toString())
    val place = facts.place?.takeIf { !facts.watched }
    val time = if (place != null) timeLeft(place.minutesLeft) else facts.minutes?.let { runningTime(it) }
    val new = stringResource(SharedR.string.state_new).takeIf { facts.isNew && !facts.watched && place == null }
    val watched = stringResource(SharedR.string.state_watched).takeIf { facts.watched }
    return listOfNotNull(number, new, time, watched).reduce { first, second -> twoFacts(first, second) }
}
