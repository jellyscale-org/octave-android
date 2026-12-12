package dev.octave.tv.title

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.STAGE_HEIGHT
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.capTopBelow
import dev.octave.tv.ui.theme.endsOnBaseline
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The words on the stage, in canvas pixels: at most 1,040 wide from the left safe edge, ending at y 868 and growing
// upward; the title in lines of at most the words' column, so a stage title set at 128 stays on one line where it
// can. At 200% the words may run wider, and a poster's place gives way.
internal const val STAGE_WORDS_WIDTH = 1040
internal const val LARGEST_WORDS_WIDTH = 1416
internal const val STAGE_WORDS_END = 868
private const val TITLE_WIDTH = 1040
private const val TITLE_LINES = 1
internal const val STAGE_DESCRIPTION_LINES = 2
internal const val LARGEST_TEXT = 2f

private const val CANVAS_HEIGHT = 1080
private const val STAGE_WIDTH_HALF = 960f

// The heading under the stage, Cast and crew or a show's season tabs, has its cap line at y 964.
internal const val UNDER_STAGE_CAP_LINE = 964

// A poster's place keeps `gutter` between it and the words' column.
private const val POSTER_GAP = 48

// Where the words and a lone poster's place meet, in canvas pixels: the column the words may take and the 2:3 place
// left for a poster. The place is worked out from the stage's height by design, so a grown stage never widens the
// column back: the poster keeps the size the design gives it.
internal class WordsPlace(val words: Int, val posterWidth: Int, val posterHeight: Int)

internal fun pagePlace(wanted: Int): WordsPlace {
    val inset = Tokens.sysSpaceInsetX
    val full = STAGE_HEIGHT - Tokens.sysSpaceInsetY
    val room = (STAGE_WIDTH - 2 * inset - wanted - POSTER_GAP) * 3 / 2
    val tall = max(minOf(full, room), full / 2)
    val posterWidth = tall * 2 / 3
    val words = minOf(wanted, STAGE_WIDTH - 2 * inset - POSTER_GAP - posterWidth)
    return WordsPlace(words, posterWidth, tall)
}

// A control's words, semibold.
private val MORE_WORDS = OctaveType.label.copy(fontWeight = FontWeight.SemiBold)

// A film's or an episode's page below 130%: the stage, the words at its foot, and Cast and crew below it. Down from
// the choices moves the page up as one piece to Cast and crew, and Up moves it back; with reduced motion it jumps.
@Composable
internal fun FilmStage(state: FilmPageState) {
    // Where the words are, for the scrim; until they are laid out it covers the leading half.
    var words by remember { mutableStateOf(STAGE_WORDS_UNPLACED) }
    val marks = remember { StageMarks() }
    var castFoot by remember { mutableIntStateOf(0) }
    val shift = pageShift(state.pageMovedUp, clearOfTheFoot(castFoot))
    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, -shift) },
    ) {
        Stage(state.page.film.title, state.page.art, words, marks)
        OnStage(marks) {
            StageWords(
                state,
                stageGaps(),
                Modifier
                    .endingAt(STAGE_WORDS_END)
                    .padding(start = Tokens.sysSpaceInsetX.tvDp)
                    .placedOnCanvas { words = it }
                    .widthIn(max = STAGE_WORDS_WIDTH.tvDp),
            )
        }
        CastAndCrew(state, STAGE_HEIGHT, Modifier.padding(top = STAGE_HEIGHT.tvDp)) { castFoot = it }
    }
}

// Where the words are before they are laid out: the scrim covers the leading half.
internal val STAGE_WORDS_UNPLACED = Rect(0f, 0f, STAGE_WIDTH_HALF, 0f)

// Hears where it is placed in its parent, in canvas pixels.
@Composable
internal fun Modifier.placedOnCanvas(onPlaced: (Rect) -> Unit): Modifier {
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    return onPlaced {
        val at = it.positionInParent()
        onPlaced(Rect(at.x / unit, at.y / unit, (at.x + it.size.width) / unit, (at.y + it.size.height) / unit))
    }
}

// How far the page must move up, in pixels, so that what ends `foot` pixels from the screen's top, with a ring round
// it, ends inside the safe area.
@Composable
internal fun clearOfTheFoot(foot: Int): Int {
    val safeFoot = with(LocalDensity.current) { (CANVAS_HEIGHT - Tokens.sysSpaceInsetY).tvDp.roundToPx() }
    val ring = with(LocalDensity.current) { (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp.roundToPx() }
    return max(0, foot + ring - safeFoot)
}

// How far the page is moved up: `distance` pixels while `moved`. It eases there and back; with reduced motion it
// jumps.
@Composable
internal fun pageShift(moved: Boolean, distance: Int): Int {
    val target = if (moved) distance else 0
    val tokens = OctaveTokens
    val easing = tokens.sysMotionEasingEnter
    val shift by animateIntAsState(
        target,
        tween(tokens.sysMotionDurationEnter, easing = CubicBezierEasing(easing[0], easing[1], easing[2], easing[3])),
        label = "page",
    )
    return shift
}

// The gaps inside a page's words, measured as seen: one step up from 130% text, and at 200% a step up again
// inside a group, so lines stay wider than their own leading.
internal class StageGaps(val title: Dp, val lines: Dp, val actions: Dp, val choices: Dp)

@Composable
internal fun stageGaps(): StageGaps {
    val large = isLargeText()
    val largest = LocalDensity.current.fontScale >= LARGEST_TEXT
    val lines = when {
        largest -> Tokens.sysSpaceL
        large -> Tokens.sysSpaceM
        else -> Tokens.sysSpaceS
    }
    return StageGaps(
        title = (if (large) Tokens.sysSpaceXl else Tokens.sysSpaceL).tvDp,
        lines = lines.tvDp,
        actions = (if (large) Tokens.sysSpaceXl else Tokens.sysSpaceL).tvDp,
        choices = (if (largest) Tokens.sysSpace2xl else Tokens.sysSpaceXl).tvDp,
    )
}

// At 200% a note may run wider than the words' column, as a film's description does.
internal const val LARGEST_NOTE_WIDTH = 1300

// The chevron's tag, so a test can tell the affordance is shown.
internal const val NOTE_CHEVRON = "note-chevron"

// The note's block shows one whole line at rest until the layout works out how many fit.
private const val NOTE_LINES_AT_REST = 1

// The chevron under a note cut short, and the gap above it.
private val CHEVRON_GAP = Tokens.sysSpaceXs.tvDp

// At 200% the words of a title's page: the heading; the note as one block, the whole lines that leave the action on
// the first screen, with a chevron where more follow; the actions; then the choices. Each gap is the design's, from a
// baseline to the next cap line as it is seen. `onLineHeight` hears the height of one line of the note, which Up and
// Down scroll the block by.
@Composable
internal fun StageWordStack(
    note: String?,
    gaps: StageGaps,
    onLineHeight: (Float) -> Unit,
    heading: @Composable () -> Unit,
    description: @Composable (lines: IntState, cut: Boolean) -> Unit,
    actions: @Composable () -> Unit,
    choices: @Composable () -> Unit,
    modifier: Modifier,
) {
    val line = with(LocalDensity.current) { OctaveType.body.fontSize.toPx() * OctaveType.body.lineHeight.value }
    SideEffect { onLineHeight(line) }
    val linePx = line.toInt()
    val actionsGapPx = with(LocalDensity.current) { gaps.actions.roundToPx() }
    val shownLines = remember { mutableIntStateOf(NOTE_LINES_AT_REST) }
    val cut = noteHasMoreLines(note, shownLines.intValue)
    // The note's first baseline, measured as it is drawn, so its cap line sits the design's gap under the heading.
    val measurer = rememberTextMeasurer()
    val noteWidth = with(LocalDensity.current) { LARGEST_NOTE_WIDTH.tvDp.roundToPx() }
    val noteBaseline = note?.let { words ->
        remember(words, noteWidth, measurer) {
            measurer.measure(words, OctaveType.body, constraints = Constraints(maxWidth = noteWidth))
                .firstBaseline.roundToInt()
        }
    }
    val noteShift = noteBaseline?.let { baseline ->
        with(LocalDensity.current) { capTopBelow(gaps.lines, OctaveType.body, baseline) }
    } ?: 0
    val chevron = @Composable {
        Box(if (cut) Modifier.testTag(NOTE_CHEVRON) else Modifier) { MoreBelow(shown = cut) }
    }
    val block = @Composable { description(shownLines, cut) }
    val contents = if (note != null) {
        listOf(heading, block, chevron, actions, choices)
    } else {
        listOf(heading, actions, choices)
    }
    val actionsAt = if (note != null) 3 else 1
    Layout(contents = contents, modifier = modifier) { children, constraints ->
        val width = constraints.maxWidth
        val placedHeading = children[0].single().measure(Constraints(maxWidth = width))
        val placedActions = children[actionsAt].single().measure(Constraints(maxWidth = width))
        val placedChoices = children[actionsAt + 1].single().measure(Constraints(maxWidth = width))
        val placedChevron = if (note != null) children[2].single().measure(Constraints()) else null
        // The room the words have on the first screen, from `l` under the safe edge to `l` above the stage's foot.
        val room = STAGE_WORDS_END - (Tokens.sysSpaceInsetY + Tokens.sysSpaceL)
        // The heading ends on its last baseline, and the nodes that follow carry their own gap: the note reaches its
        // cap line by the measured baseline, the choices by `capLineBelow`, the rest by the actions' step.
        val aboveDescription = placedHeading.height + noteShift
        val belowDescription = actionsGapPx + placedActions.height + placedChoices.height +
            (if (note != null) CHEVRON_GAP.roundToPx() + (placedChevron?.height ?: 0) else 0)
        val lines = floor((room - aboveDescription - belowDescription).toFloat() / line).toInt().coerceAtLeast(1)
        shownLines.intValue = lines
        val placedDescription = if (note != null) {
            children[1].single().measure(Constraints(maxWidth = width, maxHeight = lines * linePx))
        } else {
            null
        }
        val height = aboveDescription + belowDescription + (placedDescription?.height ?: 0)
        layout(width, height) {
            var y = 0
            placedHeading.place(0, y)
            if (placedDescription != null) {
                y += placedHeading.height + noteShift
                placedDescription.place(0, y)
                y += placedDescription.height + CHEVRON_GAP.roundToPx()
                placedChevron?.place(0, y)
                y += placedChevron?.height ?: 0
            }
            y += actionsGapPx
            placedActions.place(0, y)
            y += placedActions.height
            placedChoices.place(0, y)
        }
    }
}

// Whether the note has more lines than its block shows at rest, measured at the width its words take.
@Composable
internal fun noteHasMoreLines(note: String?, lines: Int): Boolean {
    if (note == null) return false
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { LARGEST_NOTE_WIDTH.tvDp.roundToPx() }
    return remember(note, lines, width, measurer) {
        measurer.measure(note, OctaveType.body, constraints = Constraints(maxWidth = width)).lineCount > lines
    }
}

// From the top: an episode's show line, the title, the fact line, the description and its More, the actions, then
// the choices, each gap measured as seen (the rhythm). The words' foot is the choices' last baseline.
@Composable
internal fun StageWords(state: FilmPageState, gaps: StageGaps, modifier: Modifier) {
    Column(modifier) {
        StageHeading(state, gaps)
        StageDescription(state.page.note, filmMore(state), Modifier.capLineBelow(gaps.lines, OctaveType.body))
        StageActions(state, Modifier.padding(top = gaps.actions))
        if (state.menus.choices.isNotEmpty()) {
            ChoicesRow(state.menus, state.source, Modifier.capLineBelow(gaps.choices, OctaveType.meta)) {
                state.focused(FilmSpot.Row(it))
            }
        }
    }
}

// An episode's show line, the title and the fact line.
@Composable
internal fun StageHeading(state: FilmPageState, gaps: StageGaps) {
    val showLine = state.episode?.let { episodeLine(it) }
    showLine?.let { OctaveText(it, OctaveType.body, Modifier.endsOnBaseline().drawnOnlyWhole()) }
    val titlePlace = if (showLine == null) Modifier.endsOnBaseline() else Modifier.capLineBelow(gaps.lines, OctaveType.display)
    StageTitle(state.page.film.title, titlePlace.drawnOnlyWhole())
    FactLine(state, Modifier.capLineBelow(gaps.title, OctaveType.meta))
}

// Places the words so their foot is at `foot` canvas pixels from the screen's top, growing upward.
internal fun Modifier.endingAt(foot: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val top = foot.tvDp.roundToPx() - placeable.height
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, top) }
}

// The title in display type on one line where it can; past one line, at title size, whole: at 128 a second
// display line makes the stage's words taller than the page under them holds.
@Composable
internal fun StageTitle(title: String, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { TITLE_WIDTH.tvDp.roundToPx() }
    val display = OctaveType.display
    val long = remember(title, width, measurer) {
        measurer.measure(title, display, constraints = Constraints(maxWidth = width)).lineCount > TITLE_LINES
    }
    TightText(
        title,
        if (long) OctaveType.title else display,
        modifier
            .widthIn(max = TITLE_WIDTH.tvDp)
            .semantics { heading() },
        OctaveColors.textDisplay,
    )
}

// The More after a stage's description: its focus, whether the description is cut, and what it opens.
internal class StageMore(
    val requester: FocusRequester,
    val isCut: () -> Boolean,
    val onCut: (Boolean) -> Unit,
    val onFocused: () -> Unit,
    val onOpen: () -> Unit,
)

private fun filmMore(state: FilmPageState) = StageMore(
    state.descriptionMore,
    isCut = { state.descriptionCut },
    onCut = { state.descriptionCut = it },
    onFocused = { state.focused(FilmSpot.DescriptionMore) },
    onOpen = state::openAbout,
)

// The description in secondary text at the note's measure, two lines, then More right after its last word where it
// is cut.
@Composable
internal fun StageDescription(note: String?, more: StageMore, modifier: Modifier) {
    if (note == null) return
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    val measure = with(LocalDensity.current) { Tokens.sysSizeNoteMeasure.tvDp.roundToPx() }
    // The ring is drawn outside the room, so the room starts its reach past the line and leaves the ellipsis whole.
    val gap = with(LocalDensity.current) { (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp.roundToPx() }
    Layout(
        contents = listOf(
            {
                BasicText(
                    note,
                    Modifier.wordsMark(OctaveColors.textSecondary),
                    style = OctaveType.body.copy(color = OctaveColors.textSecondary),
                    maxLines = STAGE_DESCRIPTION_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = {
                        laidOut[0] = it
                        more.onCut(it.hasVisualOverflow)
                    },
                )
            },
            { DescriptionMore(more) },
        ),
        modifier,
    ) { (text, more), constraints ->
        val placedText = text.single().measure(Constraints(maxWidth = minOf(measure, constraints.maxWidth)))
        val placedMore = more.single().measure(Constraints())
        val layout = laidOut[0]
        val cut = layout?.hasVisualOverflow == true
        // The room starts a ring's reach past the line, so the ring ends clear of it; the words start `s` on.
        val lastLine = (layout?.lineCount ?: 1) - 1
        val moreX = ceil(layout?.getLineRight(lastLine) ?: 0f).toInt() + gap
        val moreY = placedText[LastBaseline] - placedMore[FirstBaseline]
        val width = if (cut) max(placedText.width, moreX + placedMore.width) else placedText.width
        val height = if (cut) max(placedText.height, moreY + placedMore.height) else placedText.height
        layout(width, height) {
            placedText.place(0, 0)
            if (cut) placedMore.place(moreX, moreY)
        }
    }
}

// More after a description cut short: bare words in a focus room a control tall, `s` to each side, taking the ring.
@Composable
private fun DescriptionMore(more: StageMore) {
    var focused by remember { mutableStateOf(false) }
    OctaveText(
        stringResource(SharedR.string.action_more),
        MORE_WORDS,
        Modifier
            .focusRequester(more.requester)
            .focusProperties { canFocus = more.isCut() }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) more.onFocused()
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = more.onOpen)
            .focusRing(focused, OctaveColors.focusRing)
            // Never narrower than a touch target, so its ring is where its reported bounds say.
            .widthIn(min = 48.dp)
            .heightIn(min = Tokens.sysSizeControl.tvDp)
            .wrapContentHeightCentered()
            .padding(horizontal = Tokens.sysSpaceS.tvDp),
    )
}

// Words centered in a room taller than they are.
private fun Modifier.wrapContentHeightCentered(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0))
    val height = max(placeable.height, constraints.minHeight)
    layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
}

// Below the stage: "Cast and crew", its cap line at y 964, then up to five people `m` under it, taking focus as one
// item with its ring round them; Select opens About at its people. `onFoot` hears where the people end, from the
// screen's top, in pixels, so the page can move up to show them whole.
@Composable
internal fun CastAndCrew(
    state: FilmPageState,
    stageTop: Int,
    modifier: Modifier = Modifier,
    onFoot: (Int) -> Unit,
) {
    if (!state.hasCast) return
    val people = state.page.extras?.people.orEmpty().take(PEOPLE_SHOWN)
    val heading = stringResource(SharedR.string.heading_cast_and_crew)
    val spoken = (listOf(heading) + people.map { spokenPerson(it) }).joinToString(". ")
    var focused by remember { mutableStateOf(false) }
    val stageFoot = with(LocalDensity.current) { stageTop.tvDp.roundToPx() }
    // Measured whole, past the screen's foot, so the page can move up by what it needs.
    Column(
        modifier
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .padding(start = Tokens.sysSpaceInsetX.tvDp),
    ) {
        OctaveText(
            heading,
            OctaveType.label,
            Modifier
                .capLineBelow((UNDER_STAGE_CAP_LINE - STAGE_HEIGHT).tvDp, OctaveType.label)
                .semantics { heading() }
                .drawnOnlyWhole(),
        )
        Row(
            Modifier
                .padding(top = Tokens.sysSpaceM.tvDp)
                .onPlaced { onFoot(stageFoot + (it.positionInParent().y + it.size.height).toInt()) }
                .focusRequester(state.cast)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) state.focused(FilmSpot.Cast)
                }
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = state::openAbout)
                .clearAndSetSemantics { contentDescription = spoken }
                .focusRing(focused, OctaveColors.focusRing),
            horizontalArrangement = Arrangement.spacedBy(PEOPLE_GAP),
        ) {
            people.forEach { Person(it) }
        }
    }
}
