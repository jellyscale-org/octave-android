package dev.octave.tv.title

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.hangsOut
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// A tab's room as the boards draw it: its words between padding, at least this tall, and a control's at large text.
private val TAB_HEIGHT = 54.tvDp
private val TAB_PADDING_Y = 10.tvDp

// Each season's tab, Specials last, the open one in the text color and underlined in rose; with one season, its
// heading alone. Each tab's words sit `l` apart, its focus room `s` past them, the first room hanging into the margin
// so its words start on the safe edge. A tab with focus opens its season at once.
@Composable
internal fun SeasonTabs(state: ShowPageState, modifier: Modifier) {
    val seasons = state.page.seasons
    if (seasons.size == 1) {
        OctaveText(tabName(seasons.single()), OctaveType.label, modifier.semantics { heading() }.drawnOnlyWhole())
        return
    }
    val room = Tokens.sysSpaceS.tvDp
    Row(
        modifier
            .hangsOut(room)
            .drawnOnlyWhole()
            .semantics { isTraversalGroup = true },
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp - room * 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        seasons.forEachIndexed { index, season -> SeasonTab(state, index, tabName(season)) }
    }
}

// Words alone at rest; the ring with focus. Select enters the season's episodes, as Down does.
@Composable
private fun SeasonTab(state: ShowPageState, index: Int, name: String) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val open = state.season == index
    val room = Tokens.sysSpaceS.tvDp
    val height = if (isLargeText()) Tokens.sysLargeTextControl.tvDp else TAB_HEIGHT
    Box(
        Modifier
            .heightIn(min = height)
            .focusRequester(state.seasons[index])
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ShowSpot.Season(index))
            }
            .semantics { selected = open }
            .clickable(interactionSource = null, indication = null, role = Role.Tab) { state.focusEpisodes(index) }
            .focusRing(focused, colors.focusRing)
            .drawBehind {
                if (!open) return@drawBehind
                // Under the words, inside the room's foot, clear of the ring's gap.
                val bar = Tokens.sysFocusRingWidth.tvDp.toPx()
                val inset = room.toPx()
                drawRoundRect(
                    colors.tabIndicator,
                    Offset(inset, size.height - bar),
                    Size(size.width - 2 * inset, bar),
                    CornerRadius(bar / 2),
                )
            }
            .padding(horizontal = room, vertical = TAB_PADDING_Y),
        contentAlignment = Alignment.Center,
    ) {
        OctaveText(
            name,
            OctaveType.label,
            // Any tab may be at rest, in the dimmer color, once another season opens.
            Modifier.wordsMark(colors.tabTextRest),
            color = if (open) colors.tabTextSelected else colors.tabTextRest,
        )
    }
}

// The season's own non-blank name where the server gives one ("The Last Winter"), else "Season 2" or "Specials".
@Composable
private fun tabName(season: SampleSeason): String =
    season.name?.takeIf { it.isNotBlank() } ?: seasonName(season.number)
