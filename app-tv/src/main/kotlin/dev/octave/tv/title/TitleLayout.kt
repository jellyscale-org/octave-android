package dev.octave.tv.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.R
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.PageShade
import dev.octave.tv.title.stage.PageStand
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
import dev.octave.design.OctaveTokensTvDark as Tokens

// A title's page on the 1920 by 1080 canvas: the picture first, its words one column from x 120 at the foot, growing
// upward from 120 above the screen's foot: the title at 112 in two lines at most, the meta line, the description in two
// lines at most, then the buttons. On a show the words end 64 above the seasons and episodes, which keep their place.
// Down to the description shows it whole under the buttons, with the facts and the cast, the title at 80 starting 96
// down. From 130% the picture gives way to the title's ground and the words start higher and run wider.
internal const val REST_FOOT = 960
private const val ABOUT_TOP = 96
private const val LARGE_TOP = 150
private const val LARGE_WORDS_WIDTH = 1704
private const val REST_DESCRIPTION_WIDTH = 760
private const val LARGE_DESCRIPTION_WIDTH = 1600
private const val DESCRIPTION_LINES = 2
private const val DESCRIPTION_LINE_HEIGHT = 1.45f
private const val ABOUT_TITLE_SIZE = 80
private const val ABOUT_TITLE_LINES = 2
private const val TIGHT_LINES = 0.95f

// The title at rest: 112, stepped down where a word is too wide for its column, in two lines at most; 3:1 over the
// picture, as large display type.
private val TITLE_STEPS = listOf(112, 96, 72)
private const val TITLE_LINES = 2
private const val TITLE_COLUMN = 860
private const val TITLE_RATIO = 3f
private const val META_SIZE = 26
private const val LARGE_TEXT = 1.3f

// The gaps between the words, in canvas pixels, as the boards draw them.
private const val TITLE_TO_FACTS = 24
private const val ABOUT_TITLE_TO_FACTS = 14
private const val FACTS_TO_DESCRIPTION = 16
private const val WORDS_TO_BUTTONS = 40
private const val ABOUT_FACTS_TO_BUTTONS = 32
private const val BUTTONS_TO_ABOUT = 48
private const val ABOUT_SECTION_GAP = 48

// Inside each section's ring under the buttons, so their words line up; twice it is the gap between two.
private const val ABOUT_INSET = 24

// The whole picture behind the page, its scrim reaching past the words; a lone poster stands at the trailing safe edge.
private const val POSTER_WIDTH = 569
private val PAGE_PICTURE = StageShape(1080, fadeIn = 0, POSTER_WIDTH, posterHeight = 854, Tokens.sysSpaceInsetY)

// The words' column ends `gutter`-and-more short of a lone poster's place, so nothing reaches it.
private const val POSTER_GAP = 48
private val REST_WORDS_WIDTH = STAGE_WIDTH - Tokens.sysSpaceInsetX - POSTER_WIDTH - POSTER_GAP - CONTENT_START

// Where the words start, in canvas pixels, where they don't end at the foot: with the description, facts and cast
// shown, and higher as the text grows.
internal fun wordsTop(fontScale: Float, about: Boolean): Int = when {
    fontScale >= LARGEST_TEXT -> Tokens.sysSpaceInsetY
    about && fontScale >= LARGE_TEXT -> Tokens.sysSpaceInsetY
    about -> ABOUT_TOP
    else -> LARGE_TOP
}

// What a page tells about its title below its buttons: the whole description, then Cast & Crew, the Details strip and
// the address the facts come from, where the server gives facts from TMDB.
internal class PageAbout(val note: String?, val facts: SampleFacts?)

// The page's picture and its words over it. Below 130% the title's wide picture fills the screen under a scrim at the
// foot and one shaped to the words; from 130% it gives way to the title's ground. The page is a column that scrolls:
// `words` in the words' width from x 120, ending at y `footAt` on the canvas at rest, then `below` across the whole
// screen, starting at y `belowAt` on the canvas at rest where the words leave room.
@Composable
internal fun TitleBackdrop(
    title: String,
    // None while the page loads: the ground stays neutral until the picture and its color come.
    art: SampleArt?,
    scroll: ScrollState,
    about: Boolean,
    shade: PageShade = remember { PageShade() },
    footAt: Int = REST_FOOT,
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
    // At rest the words end at their foot, wherever they start; otherwise they start below the top.
    val resting = !about && !isLargeText()
    val top = if (resting) 0 else wordsTop(LocalDensity.current.fontScale, about)
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    Box(Modifier.fillMaxSize()) {
        if (art != null && !isLargeText()) {
            // The scrim behind the words reaches the title's column, or past it where the words run wider: across the
            // screen where the description opens under still cards, whose own words then lie all along the picture.
            val column = if (about && shade.wordsRise) STAGE_WIDTH else CONTENT_START + TITLE_COLUMN
            // It is where the page has scrolled the words as it is drawn, never a frame behind them.
            val scrimmed = {
                placed.translate(0f, -scroll.value / unit).let { it.copy(right = maxOf(it.right, column.toFloat())) }
            }
            Stage(title, art, scrimmed, marks, PAGE_PICTURE, PageStand(shade, scroll, about))
        }
        OnStage(marks) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides ringInView, LocalShownArea provides shown) {
                Layout(
                    contents = listOf(
                        {
                            Column(
                                Modifier
                                    .padding(start = CONTENT_START.tvDp)
                                    .widthIn(max = wordsWidth().tvDp)
                                    // On the canvas, before the page scrolls: below where the words start.
                                    .placedOnCanvas { placed = it.translate(0f, top.toFloat()) },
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
                    val wordsY = if (resting) maxOf(footAt.tvDp.roundToPx() - placedWords.height, safeTop) else 0
                    val after = wordsY + placedWords.height + BUTTONS_TO_ABOUT.tvDp.roundToPx()
                    val belowTop = belowAt?.takeIf { resting }?.tvDp?.roundToPx() ?: 0
                    val belowY = maxOf(after, belowTop)
                    val content = if (placedBelow.height == 0) wordsY + placedWords.height else belowY + placedBelow.height
                    // At least the room it is given, so a short page starts at the top rather than being centered.
                    val height = maxOf(content, constraints.minHeight)
                    layout(constraints.maxWidth, height) {
                        placedWords.place(0, wordsY)
                        placedBelow.place(0, belowY)
                    }
                }
            }
        }
    }
}

@Composable
internal fun wordsWidth(): Int = if (isLargeText()) LARGE_WORDS_WIDTH else REST_WORDS_WIDTH

// The title, then the meta line, "Drama, Adventure · 2021", where it has any part. With the description, facts and
// cast shown the title is set at 80.
@Composable
internal fun PageHeading(title: String, meta: String?, about: Boolean) {
    // From 130% the title is measured against the wider column and keeps the large-text boards' steps, the size the
    // larger text gives it.
    val largeText = isLargeText()
    val measure = if (largeText) LARGE_WORDS_WIDTH else TITLE_COLUMN
    val set = when {
        about -> StageTitleSet(OctaveType.display.atTitleSize(ABOUT_TITLE_SIZE, TIGHT_LINES), ABOUT_TITLE_LINES)
        largeText -> rememberStageTitle(title, measure, grows = true)
        else -> rememberStageTitle(title, measure, steps = TITLE_STEPS, lastLines = TITLE_LINES)
    }
    StageTitle(title, Modifier.drawnOnlyWhole(), set, measure, TITLE_RATIO)
    if (meta == null) return
    val gap = if (about) ABOUT_TITLE_TO_FACTS else TITLE_TO_FACTS
    OctaveText(
        meta,
        OctaveType.meta.copy(fontSize = (META_SIZE / 2f).sp).unhyphenated(),
        Modifier
            .padding(top = gap.tvDp)
            .drawnOnlyWhole(),
        OctaveColors.textSecondaryNeutral,
    )
}

// The genres as plain words, "Drama, Adventure"; none where there are none.
internal fun genreWords(genres: List<String>?): String? = genres?.takeIf { it.isNotEmpty() }?.joinToString(", ")

// The meta line's parts, joined with their separators; none where it has no part.
@Composable
internal fun metaLine(parts: List<String>): String? = parts.reduceOrNull { first, rest -> factPair(first, rest) }

// TMDB's words, which break only between words: never hyphenated.
internal fun TextStyle.unhyphenated(): TextStyle = copy(hyphens = Hyphens.None)

// Room for the description while a film's page loads: two empty lines, as a TMDB synopsis nearly always fills both.
@Composable
internal fun DescriptionRoom() {
    OctaveText(
        "\n",
        OctaveType.body.copy(lineHeight = DESCRIPTION_LINE_HEIGHT.em),
        Modifier.padding(top = FACTS_TO_DESCRIPTION.tvDp).clearAndSetSemantics {},
        maxLines = DESCRIPTION_LINES,
    )
}

// The description at rest, under the meta line: two lines at most, cut with an ellipsis. Down shows it whole.
// `onCut` hears whether the two lines cut it, so the page knows whether more of it waits below.
@Composable
internal fun RestingDescription(note: String?, onCut: (Boolean) -> Unit = {}) {
    if (note == null) return
    OctaveText(
        note,
        OctaveType.body.copy(lineHeight = DESCRIPTION_LINE_HEIGHT.em).unhyphenated(),
        Modifier
            .padding(top = FACTS_TO_DESCRIPTION.tvDp)
            .widthIn(max = descriptionWidth().tvDp)
            .drawnOnlyWhole(),
        maxLines = DESCRIPTION_LINES,
        onTextLayout = { onCut(it.hasVisualOverflow) },
    )
}

@Composable
private fun descriptionWidth(): Int = if (isLargeText()) LARGE_DESCRIPTION_WIDTH else REST_DESCRIPTION_WIDTH

// Play, then More where it shows, side by side, their lifted rings clear of each other. Nothing moves with focus.
@Composable
internal fun PageButtons(about: Boolean, content: @Composable () -> Unit) {
    val gap = if (about) ABOUT_FACTS_TO_BUTTONS else WORDS_TO_BUTTONS
    Row(
        Modifier
            .padding(top = gap.tvDp)
            .drawnOnlyWhole(),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// Under the buttons, once Down reaches it: the whole description, then Cast & Crew, the Details strip and the address
// the facts come from, wherever a fact from it shows. Each section takes focus in turn with the ring alone, Down
// moving it on, so the page brings each whole into view; `requesters` holds one for each, as `aboutParts` counts them.
@Composable
internal fun AboutSection(
    title: String,
    about: PageAbout,
    requesters: List<FocusRequester>,
    onFocused: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = aboutSections(about)
    val largeText = isLargeText()
    // The sections' insets, round each, make the gap between them.
    Column(modifier.padding(top = BUTTONS_TO_ABOUT.tvDp)) {
        sections.forEachIndexed { index, section ->
            // The description is named for screen readers; the others by their own words.
            val name = if (index == 0 && about.note != null) stringResource(R.string.a11y_title_description, title) else null
            AboutFocus(name, requesters[index], { onFocused(index) }, wholeOnly = name != null || largeText) { section() }
        }
    }
}

// How many sections the page shows under its buttons, each taking focus in turn.
internal fun aboutParts(about: PageAbout): Int = aboutSections(about).size

private fun aboutSections(about: PageAbout): List<@Composable () -> Unit> {
    val facts = about.facts
    return listOfNotNull(
        about.note?.let { note -> { WholeDescription(note) } },
        facts?.people?.takeIf { it.isNotEmpty() }?.let { people -> { CastAndCrew(people) } },
        facts?.takeIf(::hasDetails)?.let { strip -> { DetailsStrip(strip) } },
        facts?.let { shown -> { SourcesNote(shown.from) } },
    )
}

@Composable
private fun WholeDescription(note: String) {
    OctaveText(note, OctaveType.body.unhyphenated(), Modifier.widthIn(max = descriptionWidth().tvDp))
}

// A section with focus: the ring alone round it, inset so its words line up with the page's. Drawn only while whole
// inside the safe area (`wholeOnly`): the description always, as the page's other words, and every section at large
// text, where the page shows no item cut.
@Composable
private fun AboutFocus(
    name: String?,
    requester: FocusRequester,
    onFocused: () -> Unit,
    wholeOnly: Boolean,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) { if (name != null) contentDescription = name }
            .focusable()
            .then(if (wholeOnly) Modifier.drawnOnlyWhole() else Modifier)
            .focusRing(focused, OctaveColors.focusRing)
            .padding(ABOUT_INSET.tvDp),
        verticalArrangement = Arrangement.spacedBy(ABOUT_SECTION_GAP.tvDp),
    ) { content() }
}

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
