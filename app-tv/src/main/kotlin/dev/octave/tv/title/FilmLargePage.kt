package dev.octave.tv.title

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.IntState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.octave.tv.title.stage.STAGE_HEIGHT
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.StageShape
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max
import kotlin.math.roundToInt
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens

// From 130% text a title's page is the stage still: the words end `l` above its foot and grow upward, and once they
// outgrow it they start `l` under the top safe edge and the stage grows to hold them. A lone poster's place gives way
// as on the default page. The page scrolls by whole items as focus moves, and nothing shows cut or outside the safe area.
@Composable
internal fun FilmLargePage(state: FilmPageState) {
    val largest = LocalDensity.current.fontScale >= LARGEST_TEXT
    val gaps = stageGaps()
    val place = pagePlace(if (largest) LARGEST_WORDS_WIDTH else STAGE_WORDS_WIDTH)
    var wordsHeight by remember { mutableIntStateOf(0) }
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val inset = Tokens.sysSpaceInsetY
    val foot = Tokens.sysSpaceL
    // The stage holds the words with `l` above and below them; below the stage's own height it stays as it is.
    val height = max(STAGE_HEIGHT, wordsHeight + inset + 2 * foot)
    val shape = StageShape(height, fadeIn = 0, place.posterWidth, place.posterHeight, inset)
    SideEffect {
        state.descriptionBlock = largest
        state.large = true
    }
    var words by remember { mutableStateOf(STAGE_WORDS_UNPLACED) }
    val marks = remember { StageMarks() }
    val wordsTop = height - foot - wordsHeight
    val shown = remember { ShownArea() }
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides rememberRingInView(Tokens.sysSpaceInsetY.tvDp),
        LocalShownArea provides shown,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clippedToTheSafeArea()
                .showsItemsIn(shown, Tokens.sysSpaceInsetY)
                .verticalScroll(rememberScrollState(), enabled = false)
                // Room under the last item, so its ring can come inside the safe area's foot.
                .padding(bottom = Tokens.sysSpaceInsetY.tvDp),
        ) {
            Box(Modifier.fillMaxWidth().height(height.tvDp)) {
                Stage(state.page.film.title, state.page.art, words, marks, shape)
                OnStage(marks) {
                    val wordsPlace = Modifier
                        .offset(y = wordsTop.tvDp)
                        .padding(start = CONTENT_START.tvDp)
                        .placedOnCanvas { words = it }
                        .widthIn(max = place.words.tvDp)
                        .onSizeChanged { wordsHeight = (it.height / unit).roundToInt() }
                    if (largest) LargeWords(state, gaps, wordsPlace) else StageWords(state, gaps, wordsPlace)
                }
            }
            CastAndCrew(state, height) {}
            if (!state.hasCast) FactsBelowStage(state)
        }
    }
}

// At 200% the description takes the whole lines that leave Resume on the first screen, with a chevron where more
// follow; Up from Resume reads the rest as one block.
@Composable
private fun LargeWords(state: FilmPageState, gaps: StageGaps, modifier: Modifier) {
    StageWordStack(
        note = state.page.note,
        gaps = gaps,
        onLineHeight = { state.lineHeight = it },
        heading = { Column { StageHeading(state, gaps) } },
        description = { lines, cut -> DescriptionBlock(state, lines, cut, Modifier) },
        actions = { StageActions(state, Modifier) },
        choices = {
            ChoicesRow(state.menus, state.source, Modifier.capLineBelow(gaps.choices, OctaveType.meta)) {
                state.focused(FilmSpot.Row(it))
            }
        },
        modifier = modifier,
    )
}

// The description as one block: the whole lines that fit, ending in an ellipsis where more follow. Up from Resume
// reads the rest: it shows whole and Up and Down scroll it by lines; Select opens About.
@Composable
private fun DescriptionBlock(state: FilmPageState, lines: IntState, cut: Boolean, modifier: Modifier) {
    val note = state.page.note ?: return
    var focused by remember { mutableStateOf(false) }
    val scroll = state.descriptionScroll
    OctaveText(
        note,
        OctaveType.body,
        modifier
            .widthIn(max = LARGEST_NOTE_WIDTH.tvDp)
            .drawnOnlyWhole()
            .focusRequester(state.description)
            .focusProperties { canFocus = cut }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(FilmSpot.Description)
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = state::openAbout)
            .focusRing(focused, OctaveColors.focusRing)
            .verticalScroll(scroll, enabled = false),
        color = OctaveColors.textSecondary,
        maxLines = if (focused) Int.MAX_VALUE else lines.intValue,
    )
}

// A film with no people shows its facts under the stage, as one item that opens About: nothing the page knows is
// lost at large text. Its first line takes the gap the cast's heading takes, below the stage the page already drew.
@Composable
private fun FactsBelowStage(state: FilmPageState) {
    val facts = extrasFacts(state)
    if (facts.isEmpty()) return
    var focused by remember { mutableStateOf(false) }
    val spoken = facts.joinToString(". ") { "${it.name}, ${it.value}" }
    Column(
        Modifier
            .padding(start = CONTENT_START.tvDp)
            .drawnOnlyWhole()
            .focusRequester(state.cast)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(FilmSpot.Cast)
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = state::openAbout)
            .clearAndSetSemantics { contentDescription = spoken }
            .focusRing(focused, OctaveColors.focusRing),
    ) {
        Facts(facts, firstLine = Modifier.capLineBelow((UNDER_STAGE_CAP_LINE - STAGE_HEIGHT).tvDp, OctaveType.meta))
    }
}
