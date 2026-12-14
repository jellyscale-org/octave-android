package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.octave.tv.CONTENT_START
import dev.octave.tv.home.runningTime
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sharedWords
import dev.octave.tv.title.stage.OnFill
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR
import dev.octave.design.OctaveTokensTvDark as Tokens

// An episode as a text tile, in canvas pixels at the default text size: the server gives episodes no picture.
private const val TILE_WIDTH = 400
private const val TILE_HEIGHT = 152
private const val TILE_CORNER = 12
private const val TILE_PADDING = 24
private const val TITLE_LINES = 2
private const val EDGE = 2
private const val NOT_READY_EDGE = 0.28f
private const val RING_REACH = 8

// The open season's episodes in a row of tiles from x 120, `gutter` apart, cut at the screen's right edge. Focus
// scrolls the row only as far as it must for the focused tile and its lifted ring to be whole inside the safe area.
@Composable
internal fun EpisodeTiles(state: ShowPageState, modifier: Modifier) {
    val season = state.season
    // The safe area's side, and the lift past a tile's edge; the ring's own reach is the spec's.
    val room = (Tokens.sysSpaceInsetX + liftedRingReach(TILE_WIDTH, BUTTON_LIFT)).tvDp
    val ringRoom = rememberRingInView(room)
    key(season) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides ringRoom) {
            Row(
                modifier
                    .fillMaxWidth()
                    .horizontalScroll(state.row(season))
                    // The last tile scrolls in as far as the first stands, its lifted ring inside the safe area.
                    .padding(start = CONTENT_START.tvDp, end = room + RING_REACH.tvDp),
                horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
            ) {
                state.page.seasons[season].episodes.forEachIndexed { index, facts ->
                    EpisodeTile(state, EpisodeAt(season, index), facts)
                }
            }
        }
    }
}

// The episode's number and name, two lines at most, over its running time at the tile's foot; the control tone,
// the ring and a lift of 1.04 with focus. Select plays it; one not ready yet reads so and doesn't play.
@Composable
private fun EpisodeTile(state: ShowPageState, at: EpisodeAt, facts: SampleEpisodeFacts) {
    var focused by remember { mutableStateOf(false) }
    val title = tileTitle(facts)
    val length = tileFoot(facts)
    val spoken = listOfNotNull(facts.number.toString(), episodeTitle(facts), length).joinToString(", ")
    val shape = cornerShape(TILE_CORNER.tvDp)
    val look = tileLook(facts.ready)
    Column(
        Modifier
            .drawnOnlyWhole()
            .width(scaled(TILE_WIDTH))
            .heightIn(min = scaled(TILE_HEIGHT))
            .focusRequester(state.episode(at))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ShowSpot.Episode(at))
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { state.playEpisode(at) }
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, OctaveColors.focusRing, corner = TILE_CORNER.tvDp)
            .background(look.fill, shape)
            .border(EDGE.tvDp, look.edge, shape)
            .padding(TILE_PADDING.tvDp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // A ready tile's words lie on its own fill; a see-through tile's are held to the picture's scrim.
        if (facts.ready) {
            OnFill(look.fill) { TileWords(title, length, OctaveColors.textPrimary) }
        } else {
            TileWords(title, length, OctaveColors.textSecondary)
        }
    }
}

// The title, two lines at most, over the running time or "Not ready yet".
@Composable
private fun TileWords(title: String, foot: String?, titleColor: Color) {
    OctaveText(title, OctaveType.body.copy(fontWeight = FontWeight.SemiBold), color = titleColor, maxLines = TITLE_LINES)
    foot?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
}

// A ready tile on the control tone; one not ready yet see-through, with an edge in the text tone at 28%.
private class TileLook(val fill: Color, val edge: Color)

@Composable
private fun tileLook(ready: Boolean): TileLook {
    if (ready) return TileLook(OctaveColors.surfaceControl, Color.Transparent)
    return TileLook(Color.Transparent, OctaveColors.textPrimary.copy(alpha = NOT_READY_EDGE))
}

// The running time at the tile's foot, or "Not ready yet"; nothing where the server gives no running time.
@Composable
private fun tileFoot(facts: SampleEpisodeFacts): String? {
    if (!facts.ready) return sharedWords(SharedR.string.episode_not_ready)
    return facts.minutes?.let { runningTime(it) }
}

// "2 · Low Tide"; "Episode 1" for one known by its number alone.
@Composable
private fun tileTitle(facts: SampleEpisodeFacts): String {
    val name = facts.title ?: return episodeTitle(facts)
    return factPair(facts.number.toString(), name)
}
