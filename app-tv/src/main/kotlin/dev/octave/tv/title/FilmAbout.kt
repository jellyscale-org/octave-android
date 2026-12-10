package dev.octave.tv.title

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.verticalScrollAxisRange
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

private val PARTS_GAP = 40.tvDp
private const val DESCRIPTION_STOP = "description"

// About, from the description's More: a side sheet over the page with the whole description, the facts, everyone in
// the cast and crew, and where the facts come from. It takes focus as one reading block, which Up and Down scroll by
// whole lines and whole rows of people; the page behind doesn't move.
@Composable
internal fun AboutSheet(state: FilmPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.aboutOpened) {
        if (!state.aboutOpen) return@LaunchedEffect
        state.about.requestFocus()
        withFrameNanos {}
        if (state.aboutAtPeople) state.scrollAboutToPeople()
        openGate()
    }
    if (!state.aboutOpen) return
    PageSheet(true, state.page.film.title, { state.aboutOpen }, width = WIDE_SHEET) { AboutBlock(state) }
}

@Composable
private fun ColumnScope.AboutBlock(state: FilmPageState) {
    val facts = aboutFacts(state)
    val sources = stringResource(SharedR.string.details_sources_note)
    val spoken = spokenAbout(state, facts, sources)
    val line = with(LocalDensity.current) { OctaveType.body.fontSize.toPx() * OctaveType.body.lineHeight.value }
    SideEffect { state.lineHeight = line }
    // Only whole items show as it scrolls.
    val shown = remember { ShownArea() }
    CompositionLocalProvider(LocalShownArea provides shown) { AboutColumn(state, shown, spoken, facts, sources) }
}

@Composable
private fun ColumnScope.AboutColumn(
    state: FilmPageState,
    shown: ShownArea,
    spoken: String,
    facts: List<Fact>,
    sources: String,
) {
    var focused by remember { mutableStateOf(false) }
    val content = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val people = state.page.extras?.people.orEmpty()
    Column(
        Modifier
            .weight(1f, fill = false)
            .fillMaxWidth()
            .focusRequester(state.about)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            // Read as one block, in the order it is drawn, and how far it has scrolled.
            .clearAndSetSemantics {
                contentDescription = spoken
                verticalScrollAxisRange = ScrollAxisRange({ state.aboutScroll.value.toFloat() }, {
                    state.aboutScroll.maxValue.toFloat()
                })
            }
            .focusRing(focused, OctaveColors.focusRing)
            .showsItemsIn(shown)
            .verticalScroll(state.aboutScroll, enabled = false)
            .onPlaced { content[0] = it },
        verticalArrangement = Arrangement.spacedBy(PARTS_GAP),
    ) {
        val stop = { key: Any, tops: List<Int> -> state.aboutStops[key] = tops }
        state.page.note?.let { note ->
            WholeDescription(note) { coordinates, tops ->
                stop(DESCRIPTION_STOP, tops.map { topIn(content, coordinates) + it })
            }
        }
        Facts(facts)
        if (people.isNotEmpty()) People(people) { row, coordinates -> stop(row, listOf(topIn(content, coordinates))) }
        OctaveText(sources, OctaveType.meta, Modifier.drawnOnlyWhole(), OctaveColors.textSecondary)
    }
}

@Composable
private fun WholeDescription(note: String, onPlaced: (LayoutCoordinates, List<Int>) -> Unit) {
    var lineTops by remember { mutableStateOf(emptyList<Int>()) }
    BasicText(
        note,
        Modifier.onPlaced { onPlaced(it, lineTops) },
        style = OctaveType.body.copy(color = OctaveColors.textPrimary),
        onTextLayout = { layout -> lineTops = (0 until layout.lineCount).map { layout.getLineTop(it).toInt() } },
    )
}

private fun topIn(content: Array<LayoutCoordinates?>, coordinates: LayoutCoordinates): Int {
    val scrolled = content[0] ?: return 0
    if (!scrolled.isAttached || !coordinates.isAttached) return 0
    return scrolled.localPositionOf(coordinates, Offset.Zero).y.toInt()
}

// Everything About shows, for a screen reader: the description, the facts, the people and where they come from.
@Composable
private fun spokenAbout(state: FilmPageState, facts: List<Fact>, sources: String): String {
    val people = state.page.extras?.people.orEmpty()
    val cast = if (people.isEmpty()) emptyList() else listOf(stringResource(SharedR.string.heading_cast_and_crew))
    val named = people.map { spokenPerson(it) }
    return (listOfNotNull(state.page.note) + facts.map { "${it.name}, ${it.value}" } + cast + named + sources)
        .joinToString(". ")
}
