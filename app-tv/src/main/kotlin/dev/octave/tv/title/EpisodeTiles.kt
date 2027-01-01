package dev.octave.tv.title

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import dev.octave.tv.CONTENT_START
import dev.octave.tv.MarkedMetaText
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.spokenWithPictureMark
import dev.octave.tv.startRoom
import dev.octave.tv.home.PICTURE_TAG
import dev.octave.tv.home.runningTime
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.PictureState
import dev.octave.tv.pictures.rememberPictureState
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.EDGE_RATIO
import dev.octave.tv.title.stage.OnFill
import dev.octave.tv.title.stage.WORDS_RATIO
import dev.octave.tv.title.stage.WithoutMarks
import dev.octave.tv.title.stage.episodeMark
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR
import dev.octave.design.OctaveTokensTvDark as Tokens

// An episode as a text tile, in canvas pixels at the default text size, in a season whose episodes have no stills.
private const val TILE_WIDTH = 400
private const val TILE_HEIGHT = 152
private const val TILE_CORNER = 12
private const val TILE_PADDING = 24
private const val TITLE_LINES = 2
private const val EDGE = 2
private const val NOT_READY_EDGE = 0.28f
private val RING_REACH = FOCUS_RING_REACH

// The worst-case lines under a still card: title (2), length (1), and note (2).
private const val STILL_TITLE_LINES = 2
private const val STILL_NOTE_LINES = 2

// An episode as a still card, in canvas pixels, in a season where any episode has a still: the 16:9 still, lifting as
// a picture does, then its words `l` under it.
private const val STILL_WIDTH = 480
private const val STILL_HEIGHT = 270
private const val STILL_CORNER = 12
private const val NOTE_LINES = 2
private const val FALLBACK_EDGE = 0.14f
private const val FALLBACK_LINE = 1
private const val FALLBACK_PADDING = 24
private const val WATCHED_DISC_SIZE = 36
private const val WATCHED_ICON_SIZE = 22
private val WATCHED_DISC_FILL = Color.Black.copy(alpha = 0.72f)

// The open season's episodes in a row from x 120, `gutter` apart, cut at the screen's right edge: still cards where any
// episode in the season has a still, so the season keeps one shape, else text tiles. Focus scrolls the row only as far
// as it must for the focused episode and its lifted ring to be whole inside the safe area.
@Composable
internal fun EpisodeTiles(state: ShowPageState, modifier: Modifier) {
    val season = state.season
    val episodes = state.page.seasons[season].episodes
    val stills = state.page.seasons[season].hasStills
    // The safe area's side, and the lift past an episode's edge; the ring's own reach is the spec's.
    val reach = if (stills) liftedRingReach(STILL_WIDTH, PICTURE_LIFT) else liftedRingReach(TILE_WIDTH, BUTTON_LIFT)
    val room = (Tokens.sysSpaceInsetX + reach).tvDp
    val ringRoom = rememberRingInView(room)
    val stillRing = liftedRingReach(STILL_HEIGHT, PICTURE_LIFT).tvDp
    val tileRing = liftedRingReach(TILE_HEIGHT, BUTTON_LIFT).tvDp
    val tileHeight = scaled(TILE_HEIGHT)
    val density = LocalDensity.current
    val stillWordsHeight = remember(density) {
        with(density) {
            val bodyLine = OctaveType.body.fontSize.toPx() * OctaveType.body.lineHeight.value
            val metaLine = OctaveType.meta.fontSize.toPx() * OctaveType.meta.lineHeight.value
            (STILL_TITLE_LINES * bodyLine + (1 + STILL_NOTE_LINES) * metaLine).toDp()
        }
    }
    val ringMark = if (state.hasStills) {
        Modifier.episodeMark(OctaveColors.focusRing, EDGE_RATIO, -stillRing, STILL_HEIGHT.tvDp + stillRing)
    } else {
        Modifier.episodeMark(OctaveColors.focusRing, EDGE_RATIO, -tileRing, tileHeight + tileRing)
    }
    val wordsMark = when {
        state.hasStills -> Modifier.episodeMark(
            OctaveColors.textPrimary,
            WORDS_RATIO,
            if (state.hasNotReadyEpisodes) 0.tvDp else STILL_HEIGHT.tvDp + Tokens.sysSpaceL.tvDp,
            STILL_HEIGHT.tvDp + Tokens.sysSpaceL.tvDp + stillWordsHeight,
        )
        state.hasNotReadyEpisodes -> Modifier.episodeMark(
            OctaveColors.textPrimary,
            WORDS_RATIO,
            0.tvDp,
            tileHeight,
        )
        else -> Modifier
    }
    key(season) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides ringRoom) {
            Row(
                modifier
                    .fillMaxWidth()
                    // The outer row reports the full episode band (rings and any words over the picture), so scrolling
                    // sideways or switching seasons never changes the shade.
                    .then(ringMark)
                    .then(wordsMark)
                    .horizontalScroll(state.row(season))
                    // The first episode stands as far in as its lifted ring needs to stay inside the safe area, and
                    // the last scrolls in as far as the first stands.
                    .padding(start = (CONTENT_START + startRoom(reach)).tvDp, end = room + RING_REACH.tvDp),
                horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
            ) {
                WithoutMarks {
                    episodes.forEachIndexed { index, facts ->
                        val at = EpisodeAt(season, index)
                        if (stills) StillCard(state, at, facts) else EpisodeTile(state, at, facts)
                    }
                }
            }
        }
    }
}

// The episode's number and name, two lines at most, over its running time at the tile's foot; the control tone,
// the ring and a lift of 1.04 with focus. Select plays it; one not ready yet reads so and doesn't play.
@Composable
internal fun EpisodeTileFace(facts: SampleEpisodeFacts, watched: Boolean, focused: Boolean, modifier: Modifier = Modifier) {
    val title = tileTitle(facts)
    val length = tileFoot(facts, watched)
    val markId = if (facts.ready && !watched && facts.minutes != null) facts.id else null
    val footWidthPx = with(LocalDensity.current) { (scaled(TILE_WIDTH) - TILE_PADDING.tvDp * 2).roundToPx() }
    val shape = cornerShape(TILE_CORNER.tvDp)
    val look = tileLook(facts.ready)
    Column(
        modifier
            .width(scaled(TILE_WIDTH))
            .heightIn(min = scaled(TILE_HEIGHT))
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, OctaveColors.focusRing, corner = TILE_CORNER.tvDp)
            .background(look.fill, shape)
            .border(EDGE.tvDp, look.edge, shape)
            .padding(TILE_PADDING.tvDp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // A ready tile's words lie on its own fill; a see-through tile's sit straight over the picture in primary text.
        if (facts.ready) {
            OnFill(look.fill) { TileWords(title, length, markId, footWidthPx, OctaveColors.textPrimary, OctaveColors.textSecondary) }
        } else {
            TileWords(title, length, markId, footWidthPx, OctaveColors.textPrimary, OctaveColors.textPrimary)
        }
    }
}

@Composable
private fun EpisodeTile(state: ShowPageState, at: EpisodeAt, facts: SampleEpisodeFacts) {
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val watched = state.isEpisodeWatched(at)
    val length = tileFoot(facts, watched)
    val mark = if (facts.ready && !watched && facts.minutes != null) LocalPictureMarks.current?.markOf(facts.id) else null
    val spoken = spokenWithPictureMark(
        listOfNotNull(facts.number.toString(), episodeTitle(facts), length).joinToString(", "),
        mark,
    )
    val episodeId = facts.id
    val hasWatchedMenu = state.offersWatched && facts.ready && episodeId != null
    val actionLabel = stringResource(if (watched) SharedR.string.action_mark_not_watched else SharedR.string.action_mark_watched)
    EpisodeTileFace(
        facts = facts,
        watched = watched,
        focused = focused,
        modifier = Modifier
            .drawnOnlyWhole()
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .focusRequester(state.episode(at))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ShowSpot.Episode(at))
            }
            .holdSelectWatchedMenu(
                enabled = hasWatchedMenu,
                boundsProvider = { bounds },
                onShortPress = { state.playEpisode(at) },
                onHold = { rect ->
                    episodeId?.let { state.episodeMenu.open(WatchedMenuItem(it, actionLabel, watched, rect), openedByHold = true) }
                },
            )
            .semantics {
                contentDescription = spoken
                if (hasWatchedMenu) {
                    customActions = listOf(
                        CustomAccessibilityAction(actionLabel) {
                            state.episodeMenu.open(WatchedMenuItem(episodeId, actionLabel, watched, bounds))
                            true
                        },
                    )
                }
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { state.playEpisode(at) },
    )
}

// The title, two lines at most, over the running time or "Not ready yet".
@Composable
private fun TileWords(
    title: String,
    foot: String?,
    markId: String?,
    footWidthPx: Int,
    titleColor: Color,
    footColor: Color,
) {
    OctaveText(title, OctaveType.body.copy(fontWeight = FontWeight.SemiBold), color = titleColor, maxLines = TITLE_LINES)
    foot?.let {
        if (markId != null) {
            MarkedMetaText(markId, it, OctaveType.meta, footColor, footWidthPx, knownMaxLines = Int.MAX_VALUE)
        } else {
            OctaveText(it, OctaveType.meta, color = footColor)
        }
    }
}

// A ready tile on the control tone; one not ready yet see-through, with an edge in the text tone at 28%.
private class TileLook(val fill: Color, val edge: Color)

@Composable
private fun tileLook(ready: Boolean): TileLook {
    if (ready) return TileLook(OctaveColors.surfaceControl, Color.Transparent)
    return TileLook(Color.Transparent, OctaveColors.textPrimary.copy(alpha = NOT_READY_EDGE))
}

// The running time at the tile's foot, "Watched" when watched, or "Not ready yet"; nothing where none applies.
@Composable
private fun tileFoot(facts: SampleEpisodeFacts, watched: Boolean = facts.watched): String? {
    if (!facts.ready) return sharedWords(SharedR.string.episode_not_ready)
    if (watched) return stringResource(SharedR.string.state_watched)
    return facts.minutes?.let { runningTime(it) }
}

// "2 · Low Tide"; "Episode 1" for one known by its number alone.
@Composable
internal fun tileTitle(facts: SampleEpisodeFacts): String {
    val name = facts.title ?: return episodeTitle(facts)
    return factPair(facts.number.toString(), name)
}

// The episode's still, then its number and name, two lines at most, its running time and its description, two lines at
// most, each where reported. The still lifts 1.08 with the ring, as a picture does, the gap between them solid, as the
// page's shade has faded out behind the row's right; the words stay. Select plays it; one not ready yet reads so and
// doesn't play. At rest the row stands cut at the safe area's foot, as the boards draw it;
// focus moves the page until the card and its words are whole.
@Composable
internal fun StillCardFace(facts: SampleEpisodeFacts, watched: Boolean, focused: Boolean, modifier: Modifier = Modifier) {
    val title = tileTitle(facts)
    val length = tileFoot(facts, watched)
    val markId = if (facts.ready && !watched && facts.minutes != null) facts.id else null
    val footWidthPx = with(LocalDensity.current) { STILL_WIDTH.tvDp.roundToPx() }
    Column(modifier.width(STILL_WIDTH.tvDp)) {
        Still(
            facts,
            watched,
            Modifier
                .focusLift(focused, PICTURE_LIFT)
                .focusRing(focused, OctaveColors.focusRing, corner = STILL_CORNER.tvDp, gap = OctaveColors.ground),
        )
        Column(Modifier.padding(top = Tokens.sysSpaceL.tvDp)) {
            OctaveText(title, OctaveType.body.copy(fontWeight = FontWeight.SemiBold), color = OctaveColors.textPrimary, maxLines = TITLE_LINES)
            length?.let {
                if (markId != null) {
                    MarkedMetaText(markId, it, OctaveType.meta, OctaveColors.textPrimary, footWidthPx, knownMaxLines = Int.MAX_VALUE)
                } else {
                    OctaveText(it, OctaveType.meta, color = OctaveColors.textPrimary)
                }
            }
            facts.note?.let {
                OctaveText(it, OctaveType.meta.unhyphenated(), color = OctaveColors.textPrimary, maxLines = NOTE_LINES)
            }
        }
    }
}

@Composable
private fun StillCard(state: ShowPageState, at: EpisodeAt, facts: SampleEpisodeFacts) {
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val watched = state.isEpisodeWatched(at)
    val length = tileFoot(facts, watched)
    val named = sharedWords(SharedR.string.format_episode_untitled, "episode" to facts.number.toString())
    val about = listOfNotNull(facts.title, length).joinToString(", ")
    val mark = if (facts.ready && !watched && facts.minutes != null) LocalPictureMarks.current?.markOf(facts.id) else null
    val baseSpoken = if (about.isEmpty()) named else stringResource(R.string.a11y_episode_card, named, about)
    val spoken = spokenWithPictureMark(baseSpoken, mark)
    val episodeId = facts.id
    val hasWatchedMenu = state.offersWatched && facts.ready && episodeId != null
    val actionLabel = stringResource(if (watched) SharedR.string.action_mark_not_watched else SharedR.string.action_mark_watched)
    StillCardFace(
        facts = facts,
        watched = watched,
        focused = focused,
        modifier = Modifier
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .focusRequester(state.episode(at))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ShowSpot.Episode(at))
            }
            .holdSelectWatchedMenu(
                enabled = hasWatchedMenu,
                boundsProvider = { bounds },
                onShortPress = { state.playEpisode(at) },
                onHold = { rect ->
                    episodeId?.let { state.episodeMenu.open(WatchedMenuItem(it, actionLabel, watched, rect), openedByHold = true) }
                },
            )
            .semantics {
                contentDescription = spoken
                if (hasWatchedMenu) {
                    customActions = listOf(
                        CustomAccessibilityAction(actionLabel) {
                            state.episodeMenu.open(WatchedMenuItem(episodeId, actionLabel, watched, bounds))
                            true
                        },
                    )
                }
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { state.playEpisode(at) },
    )
}

// The still, or where the episode has none or it can't be shown, a quiet tile in its place that names the episode:
// never a broken picture. Watched episodes carry a filled check on a dark disc at the top right.
@Composable
private fun Still(facts: SampleEpisodeFacts, watched: Boolean, modifier: Modifier) {
    val (width, height) = with(LocalDensity.current) { STILL_WIDTH.tvDp.roundToPx() to STILL_HEIGHT.tvDp.roundToPx() }
    val state = rememberPictureState(facts.still?.takeIf { it.isNotBlank() }?.let { DrawnPicture(it, width, height) })
    val shape = cornerShape(STILL_CORNER.tvDp)
    val slot = modifier
        .size(STILL_WIDTH.tvDp, STILL_HEIGHT.tvDp)
        .clip(shape)
        .semantics { testTag = PICTURE_TAG }
    Box(slot) {
        when (state) {
            is PictureState.Shown -> Image(state.picture, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            PictureState.Loading -> Box(Modifier.matchParentSize().background(OctaveColors.placeholder))
            PictureState.Missing -> StillInPlace(
                facts,
                Modifier
                    .matchParentSize()
                    .border(FALLBACK_LINE.tvDp, OctaveColors.textPrimary.copy(alpha = FALLBACK_EDGE), shape),
            )
        }
        if (watched) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.tvDp)
                    .size(WATCHED_DISC_SIZE.tvDp)
                    .background(WATCHED_DISC_FILL, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(SharedR.drawable.ic_mark_watched_fill, WATCHED_ICON_SIZE.tvDp, OctaveColors.textPrimary)
            }
        }
    }
}

// "Episode 4" in quiet words at the foot of a tile on the words-only tiles' own ground, which nothing shows through,
// so it never reads as a picture.
@Composable
private fun StillInPlace(facts: SampleEpisodeFacts, modifier: Modifier) {
    val fill = OctaveColors.surfaceControl
    Box(
        modifier
            .background(fill)
            .padding(FALLBACK_PADDING.tvDp),
        contentAlignment = Alignment.BottomStart,
    ) {
        OnFill(fill) {
            OctaveText(
                sharedWords(SharedR.string.format_episode_untitled, "episode" to facts.number.toString()),
                OctaveType.meta,
                color = OctaveColors.textSecondary,
            )
        }
    }
}
