package dev.octave.tv.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.octave.tv.CONTENT_START
import dev.octave.tv.R
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SamplePerson
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.StageShape
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// A title's page on the 1920 by 1080 canvas: its words from x 120, the title at 128 starting 220 down, the fact line,
// the description in three lines at most, then the buttons; on a show, the seasons and episodes from y 788. Down to
// the description shows it whole under the buttons, with the facts and the cast, the title at 80 starting 96 down.
// From 130% the picture gives way to the title's ground and the words start higher and run wider.
private const val REST_TOP = 220
private const val ABOUT_TOP = 96
private const val LARGE_TOP = 150
private const val LARGE_WORDS_WIDTH = 1704
private const val REST_DESCRIPTION_WIDTH = 760
private const val LARGE_DESCRIPTION_WIDTH = 1600
private const val DESCRIPTION_LINES = 3
private const val ABOUT_TITLE_SIZE = 80
private const val ABOUT_TITLE_LINES = 2
private const val TIGHT_LINES = 0.95f
private const val LARGE_TEXT = 1.3f

// The gaps between the words, in canvas pixels, as the boards draw them.
internal const val TITLE_TO_FACTS = 18
private const val ABOUT_TITLE_TO_FACTS = 14
private const val FACTS_TO_DESCRIPTION = 14
private const val DESCRIPTION_TO_BUTTONS = 44
private const val ABOUT_FACTS_TO_BUTTONS = 32
private const val BUTTONS_TO_ABOUT = 48
private const val DESCRIPTION_TO_FACTS = 40
private const val FACTS_TO_CAST = 48
private const val CAST_HEADING_GAP = 24
private const val CAST_GAP = 72
private const val CAST_LINE_GAP = 32

// Inside the description's ring, so its words line up with the facts and the cast under it.
private const val ABOUT_INSET = 24

// The whole picture behind the page, its scrim reaching past the words; a lone poster stands at the trailing safe edge.
private const val POSTER_WIDTH = 569
private val PAGE_PICTURE = StageShape(1080, fadeIn = 0, POSTER_WIDTH, posterHeight = 854, Tokens.sysSpaceInsetY)

// The words' column ends `gutter`-and-more short of a lone poster's place, so nothing reaches it.
private const val POSTER_GAP = 48
private val REST_WORDS_WIDTH = STAGE_WIDTH - Tokens.sysSpaceInsetX - POSTER_WIDTH - POSTER_GAP - CONTENT_START

// Where the words start, in canvas pixels: lower at rest, higher with the description, facts and cast shown, and
// higher again as the text grows.
internal fun wordsTop(fontScale: Float, about: Boolean): Int = when {
    fontScale >= LARGEST_TEXT -> Tokens.sysSpaceInsetY
    about && fontScale >= LARGE_TEXT -> Tokens.sysSpaceInsetY
    about -> ABOUT_TOP
    fontScale >= LARGE_TEXT -> LARGE_TOP
    else -> REST_TOP
}

// What a page tells about its title below its buttons: the whole description, the facts, and the cast.
internal class PageAbout(val note: String?, val facts: List<Fact>, val cast: List<SamplePerson>) {
    val isEmpty: Boolean get() = note == null && facts.isEmpty() && cast.isEmpty()
}

// The page's picture and its words over it. Below 130% the title's wide picture fills the screen under a scrim that
// reaches past the words; from 130% it gives way to the title's ground. The page is a column that scrolls, from where
// the words start: `words` in the words' width from x 120, then `below` across the whole screen, starting at y
// `belowAt` on the canvas at rest where the words leave room.
@Composable
internal fun TitleBackdrop(
    title: String,
    // None while the page loads: the ground stays neutral until the picture and its color come.
    art: SampleArt?,
    scroll: ScrollState,
    about: Boolean,
    belowAt: Int? = null,
    below: @Composable () -> Unit = {},
    words: @Composable () -> Unit,
) {
    var placed by remember { mutableStateOf(Rect(0f, 0f, STAGE_WIDTH / 2f, 0f)) }
    val marks = remember { StageMarks() }
    // Focus scrolls the page only as far as it must to show what has focus, its lifted ring whole, inside the safe
    // area.
    val ringInView = rememberLiftedRingInView()
    // Scrolled at large text, the page draws only the items wholly inside the safe area, never one cut mid-line.
    val shown = remember { ShownArea() }
    val safeTop = with(LocalDensity.current) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    val top = wordsTop(LocalDensity.current.fontScale, about)
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val belowTop = belowAt?.takeIf { !about && !isLargeText() }?.let { it - top }
    Box(Modifier.fillMaxSize()) {
        if (art != null && !isLargeText()) Stage(title, art, placed, marks, PAGE_PICTURE)
        OnStage(marks) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides ringInView, LocalShownArea provides shown) {
                Layout(
                    contents = listOf(
                        {
                            Column(
                                Modifier
                                    .padding(start = CONTENT_START.tvDp)
                                    .widthIn(max = wordsWidth().tvDp)
                                    // On the canvas: below where the words start, less what the page has scrolled.
                                    .placedOnCanvas { placed = it.translate(0f, top - scroll.value / unit) },
                            ) { words() }
                        },
                        { Column { below() } },
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .showsItemsIn(shown, inset = safeTop)
                        .verticalScroll(scroll)
                        // Room at the foot for the last item's lifted ring inside the safe area.
                        .padding(top = top.tvDp, bottom = (Tokens.sysSpaceInsetY + Tokens.sysSpaceS).tvDp),
                ) { (wordsPart, belowPart), constraints ->
                    val loose = constraints.copy(minWidth = 0, minHeight = 0)
                    val placedWords = wordsPart.single().measure(loose)
                    val placedBelow = belowPart.single().measure(loose)
                    val after = placedWords.height + BUTTONS_TO_ABOUT.tvDp.roundToPx()
                    val belowY = maxOf(after, belowTop?.tvDp?.roundToPx() ?: 0)
                    val content = if (placedBelow.height == 0) placedWords.height else belowY + placedBelow.height
                    // At least the room it is given, so a short page starts at the top rather than being centered.
                    val height = maxOf(content, constraints.minHeight)
                    layout(constraints.maxWidth, height) {
                        placedWords.place(0, 0)
                        placedBelow.place(0, belowY)
                    }
                }
            }
        }
    }
}

@Composable
internal fun wordsWidth(): Int = if (isLargeText()) LARGE_WORDS_WIDTH else REST_WORDS_WIDTH

// The title, then the fact line: "Film · Drama · 2022 · 1 h 43 min". With the description, facts and cast shown the
// title is set at 80.
@Composable
internal fun PageHeading(title: String, facts: String?, about: Boolean) {
    // From 130% the title is measured against the wider column, so it keeps the size the larger text gives it.
    val measure = if (isLargeText()) LARGE_WORDS_WIDTH else TITLE_WIDTH
    val set = if (about) {
        StageTitleSet(OctaveType.display.atTitleSize(ABOUT_TITLE_SIZE, TIGHT_LINES), ABOUT_TITLE_LINES)
    } else {
        rememberStageTitle(title, measure, grows = isLargeText())
    }
    StageTitle(title, Modifier.drawnOnlyWhole(), set, measure)
    val gap = if (about) ABOUT_TITLE_TO_FACTS else TITLE_TO_FACTS
    facts?.let {
        OctaveText(it, OctaveType.meta, Modifier.padding(top = gap.tvDp).drawnOnlyWhole(), OctaveColors.textSecondary)
    }
}

// The description at rest, under the fact line: three lines at most, cut with an ellipsis. Down shows it whole.
@Composable
internal fun RestingDescription(note: String?) {
    if (note == null) return
    OctaveText(
        note,
        OctaveType.body,
        Modifier
            .padding(top = FACTS_TO_DESCRIPTION.tvDp)
            .widthIn(max = descriptionWidth().tvDp)
            .drawnOnlyWhole(),
        maxLines = DESCRIPTION_LINES,
    )
}

@Composable
private fun descriptionWidth(): Int = if (isLargeText()) LARGE_DESCRIPTION_WIDTH else REST_DESCRIPTION_WIDTH

// Play, then More where it shows, side by side, their lifted rings clear of each other. Nothing moves with focus.
@Composable
internal fun PageButtons(about: Boolean, hasDescriptionAbove: Boolean, content: @Composable () -> Unit) {
    val gap = when {
        about -> ABOUT_FACTS_TO_BUTTONS
        hasDescriptionAbove -> DESCRIPTION_TO_BUTTONS
        else -> DESCRIPTION_TO_BUTTONS - FACTS_TO_DESCRIPTION
    }
    Row(
        Modifier
            .padding(top = gap.tvDp)
            .drawnOnlyWhole(),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// Under the buttons, once Down reaches it: the whole description, taking focus with the ring alone so the remote can
// move through it, then the facts the server reports, then the cast as text. Without a description the facts take
// focus in its place. `onStops` hears where each section starts in the page's column, in pixels, for Down to move
// the page on by.
@Composable
internal fun AboutSection(
    title: String,
    about: PageAbout,
    requester: FocusRequester,
    onFocused: () -> Unit,
    onStops: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var top by remember { mutableStateOf(0) }
    var factsAt by remember { mutableStateOf<Int?>(null) }
    var castAt by remember { mutableStateOf<Int?>(null) }
    SideEffect { onStops(listOfNotNull(factsAt?.plus(top), castAt?.plus(top))) }
    Column(
        modifier
            .padding(top = BUTTONS_TO_ABOUT.tvDp)
            .onPlaced { top = it.positionInParent().y.roundToInt() },
    ) {
        val focusTakenByFacts = about.note == null
        about.note?.let { AboutFocus(title, requester, onFocused) { OctaveText(it, OctaveType.body) } }
        if (about.facts.isNotEmpty()) {
            val place = Modifier
                .padding(top = if (focusTakenByFacts) 0.tvDp else DESCRIPTION_TO_FACTS.tvDp)
                .onPlaced { factsAt = it.positionInParent().y.roundToInt() }
            if (focusTakenByFacts) {
                Box(place) { AboutFocus(title, requester, onFocused) { Facts(about.facts) } }
            } else {
                Box(place.padding(horizontal = ABOUT_INSET.tvDp)) { Facts(about.facts) }
            }
        }
        if (about.cast.isNotEmpty()) {
            Cast(
                about.cast,
                Modifier
                    .padding(top = FACTS_TO_CAST.tvDp, start = ABOUT_INSET.tvDp)
                    .onPlaced { castAt = it.positionInParent().y.roundToInt() },
            )
        }
    }
}

// The part of the section that takes focus: the ring alone round it, inset so its words line up with what follows.
@Composable
private fun AboutFocus(title: String, requester: FocusRequester, onFocused: () -> Unit, content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val name = stringResource(R.string.a11y_title_description, title)
    Box(
        Modifier
            .widthIn(max = (descriptionWidth() + 2 * ABOUT_INSET).tvDp)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) { contentDescription = name }
            .focusable()
            .drawnOnlyWhole()
            .focusRing(focused, OctaveColors.focusRing)
            .padding(ABOUT_INSET.tvDp),
    ) { content() }
}

// "Cast", then each person's name over their role, in a row that wraps where it must. Nobody takes focus: there is no
// person page.
@Composable
private fun Cast(people: List<SamplePerson>, modifier: Modifier) {
    Column(modifier) {
        OctaveText(
            stringResource(R.string.heading_cast),
            OctaveType.label,
            Modifier
                .semantics { heading() }
                .drawnOnlyWhole(),
        )
        FlowRow(
            Modifier
                .fillMaxWidth()
                .padding(top = CAST_HEADING_GAP.tvDp),
            horizontalArrangement = Arrangement.spacedBy(CAST_GAP.tvDp),
            verticalArrangement = Arrangement.spacedBy(CAST_LINE_GAP.tvDp),
        ) {
            people.forEach { person ->
                Column(Modifier.drawnOnlyWhole()) {
                    OctaveText(person.name, OctaveType.body.copy(fontWeight = FontWeight.SemiBold))
                    OctaveText(person.roles.joinToString(", "), OctaveType.meta, color = OctaveColors.textSecondary)
                }
            }
        }
    }
}

// What to add to a section's start in the words' column for the scroll that brings it to the top safe edge.
@Composable
internal fun aboutStopOffset(): Int {
    val density = LocalDensity.current
    return with(density) { (wordsTop(density.fontScale, about = true) - Tokens.sysSpaceInsetY).tvDp.roundToPx() }
}

// The section Down moves the page on to: the next one past what is scrolled, else the page's end.
internal fun nextStop(stops: List<Int>, scrolled: Int, end: Int): Int =
    (stops.firstOrNull { it > scrolled } ?: end).coerceAtMost(end)

// Scrolls what has focus into view by as little as it takes for it, lifted, and its ring to be whole inside the safe
// area: the lift grows a standalone button or tile by 2% of its size each way, and its ring, drawn with it, as much.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberLiftedRingInView(): BringIntoViewSpec {
    val density = LocalDensity.current
    val inset = with(density) { Tokens.sysSpaceInsetY.tvDp.toPx() }
    val ring = with(density) { (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp.toPx() }
    return remember(inset, ring) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val room = inset + (size / 2f + ring) * BUTTON_LIFT - size / 2f
                val above = offset - room
                val below = offset + size + room - containerSize
                if (above < 0f) return above
                if (below > 0f) return below.coerceAtMost(above)
                return 0f
            }
        }
    }
}
