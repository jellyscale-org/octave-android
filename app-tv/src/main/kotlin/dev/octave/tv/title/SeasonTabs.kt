package dev.octave.tv.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.CONTENT_START
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.title.stage.InTabs
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// A tab's room as the boards draw it: its words between padding, at least this tall, and a control's at large text.
private val TAB_HEIGHT = 54.tvDp
private val TAB_PADDING_Y = 10.tvDp

// Each season's tab, Specials last, the open one in the text color and underlined in rose; with one season, its
// heading alone. Each tab's words sit `l` apart, its focus room `s` past them, the first room hanging into the margin
// so its words start on the safe edge. A tab with focus opens its season at once. More tabs than fit slide sideways as
// the episodes do, and stand with the open season's in view as the page opens.
@Composable
internal fun SeasonTabs(state: ShowPageState) {
    val seasons = state.page.seasons
    if (seasons.size == 1) {
        val heading = Modifier.padding(start = CONTENT_START.tvDp).semantics { heading() }.drawnOnlyWhole()
        OctaveText(tabName(seasons.single()), OctaveType.label, heading)
        return
    }
    val room = Tokens.sysSpaceS.tvDp
    val start = CONTENT_START.tvDp - room
    val atRest = rememberRingInView(Tokens.sysSpaceInsetX.tvDp)
    val apart = Tokens.sysSpaceL.tvDp - room * 2
    val onScreen = rememberRingInView()
    val density = LocalDensity.current
    val slide = remember(density, atRest, onScreen) {
        with(density) { TabSlide(state.tabs, seasons.size, start.toPx(), apart.roundToPx(), atRest, onScreen) }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides atRest) {
        Row(
            Modifier
                .fillMaxWidth()
                .drawnOnlyWhole()
                .semantics { isTraversalGroup = true }
                .layout { row, bounds ->
                    val measured = row.measure(bounds)
                    // Read unobserved, so that no season opened and no slide measures the row again.
                    Snapshot.withoutReadObservation { slide.openAt(state.season) }
                    layout(measured.width, measured.height) { measured.place(0, 0) }
                }
                .horizontalScroll(state.tabs)
                .padding(start = start, end = Tokens.sysSpaceInsetX.tvDp + SHEET_RING_ROOM),
            horizontalArrangement = Arrangement.spacedBy(apart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InTabs(state.tabs) {
                seasons.forEachIndexed { index, season -> SeasonTab(state, index, tabName(season), slide) }
            }
        }
    }
}

// Moves the row at once, by as little as it takes: to where the open season's tab rests, as the page opens; and, as a
// tab takes focus, to where its ring is just on the screen, as the glide to its rest trails a held key.
@OptIn(ExperimentalFoundationApi::class)
private class TabSlide(
    private val row: ScrollState,
    tabs: Int,
    private val start: Float,
    private val apart: Int,
    private val atRest: BringIntoViewSpec,
    private val onScreen: BringIntoViewSpec,
) {
    // Each tab's width, as measured.
    val widths = IntArray(tabs)
    private var opened = false

    // Between the row's first measuring and its placing: moved any later, it is drawn for a frame where it was.
    fun openAt(season: Int) {
        if (opened) return
        opened = true
        slide(start + widths.take(season).sum() + season * apart, widths[season], atRest)
    }

    fun ontoTheScreen(tab: LayoutCoordinates) = slide(start + tab.positionInParent().x, tab.size.width, onScreen)

    private fun slide(left: Float, width: Int, spec: BringIntoViewSpec) {
        row.dispatchRawDelta(spec.calculateScrollDistance(left - row.value, width.toFloat(), row.viewportSize.toFloat()))
    }
}

// Words alone at rest; the ring with focus. Select enters the season's episodes, as Down does.
@Composable
private fun SeasonTab(state: ShowPageState, index: Int, name: String, slide: TabSlide) {
    var focused by remember { mutableStateOf(false) }
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null) }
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
                if (!it.isFocused) return@onFocusChanged
                placed?.let(slide::ontoTheScreen)
                state.focused(ShowSpot.Season(index))
            }
            .onSizeChanged { slide.widths[index] = it.width }
            .onPlaced { placed = it }
            .semantics { selected = open }
            .clickable(interactionSource = null, indication = null, role = Role.Tab) { state.enterEpisodes() }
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
