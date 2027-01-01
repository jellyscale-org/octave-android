package dev.octave.tv.grid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.home.HOME_POSTER_ONE_LINE_STEPS
import dev.octave.tv.home.HOME_POSTER_WRAP_STEP
import dev.octave.tv.home.HOME_TITLE_WIDTH
import dev.octave.tv.home.POSTER_TITLE_TO_FACTS
import dev.octave.tv.title.TITLE_RATIO
import dev.octave.tv.home.rememberHomeTitle
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.MarkedMetaText
import dev.octave.tv.rememberFrozenPictureMark
import dev.octave.tv.withPictureMark
import dev.octave.design.OctaveTokensTvDark as Tokens

// The plate's parts, for a test to measure.
internal const val PLATE_TITLE_TAG = "plate-title"
internal const val PLATE_FACTS_TAG = "plate-facts"
internal const val PLATE_WORDS_TAG = "plate-words"
internal val ShownLetterTitle = SemanticsPropertyKey<String>("ShownLetterTitle")
internal val ShownLetterCount = SemanticsPropertyKey<String>("ShownLetterCount")

// The sizes the plate's title steps down through to stay on one line, in canvas pixels.
private val PLATE_TITLE_STEPS = listOf(128, 96, 72)

// The plate's title's cap line sits `xl` under the sort line's foot, in canvas pixels.
internal val PLATE_WORDS_GAP = Tokens.sysSpaceXl

// The 1920 by 1080 canvas the design measures on.
internal const val CANVAS_WIDTH = 1920

// Title and year above Films and Shows in the full-picture layout: 88, 72, 56 on one line, then two lines at 48,
// then ellipsis. Always printed, max 860 wide from x 120; year alone in primary text. When holding through letters,
// the letter and its title count take their place in the same type.
@Composable
internal fun FullPictureTitleBlock(
    title: SampleTitle,
    modifier: Modifier = Modifier,
    heldLetter: HeldLetter? = null,
    countWordsRes: Int = 0,
) {
    val heading = heldLetter?.letter?.toString() ?: title.title
    val countText = heldLetter?.takeIf { countWordsRes != 0 }?.let { sharedWords(countWordsRes, "count" to it.count) }
    val set = rememberHomeTitle(
        title = heading,
        oneLineSteps = HOME_POSTER_ONE_LINE_STEPS,
        wrapStep = HOME_POSTER_WRAP_STEP,
        widthCanvasPx = HOME_TITLE_WIDTH,
    )
    val meta = if (heldLetter != null) {
        countText
    } else {
        when (title) {
            is SampleTitle.Film -> title.year
            is SampleTitle.Show -> title.year
        }?.toString()
    }
    Column(
        modifier
            .padding(start = CONTENT_START.tvDp)
            .widthIn(max = HOME_TITLE_WIDTH.tvDp)
            .semantics { testTag = PLATE_WORDS_TAG },
        verticalArrangement = Arrangement.Bottom,
    ) {
        TightText(
            heading,
            set.style,
            Modifier
                .widthIn(max = HOME_TITLE_WIDTH.tvDp)
                .clearAndSetSemantics {
                    testTag = PLATE_TITLE_TAG
                    heading()
                    if (heldLetter != null) this[ShownLetterTitle] = heading
                },
            OctaveColors.textDisplay,
            maxLines = set.maxLines,
            ratio = TITLE_RATIO,
        )
        // Always reserve the year/count line so titles without a year (or a letter without a count) never shift down.
        val markId = if (heldLetter == null && title is SampleTitle.Film && meta != null) title.id else null
        val factsModifier = Modifier
            .padding(top = POSTER_TITLE_TO_FACTS.tvDp)
            .clearAndSetSemantics {
                testTag = PLATE_FACTS_TAG
                if (countText != null) this[ShownLetterCount] = countText
            }
        if (markId != null && meta != null) {
            val widthPx = with(LocalDensity.current) { HOME_TITLE_WIDTH.tvDp.roundToPx() }
            MarkedMetaText(
                markId = markId,
                base = meta,
                style = OctaveType.meta,
                color = OctaveColors.textPrimary,
                maxWidthPx = widthPx,
                modifier = factsModifier,
            )
        } else {
            OctaveText(
                meta ?: "\u00A0",
                OctaveType.meta,
                factsModifier,
                OctaveColors.textPrimary,
                maxLines = 1,
            )
        }
    }
}

// The focused title above the grid: its name in Geist Serif with its facts beside it on the same baseline, on the
// screen ground the title's colour fills. It is not in the screen's reading order: the focused card's name carries
// the title and the facts.
@Composable
internal fun GridPlate(resting: SampleTitle, heldLetter: HeldLetter? = null, countWordsRes: Int = 0) {
    val heading = heldLetter?.letter?.toString() ?: resting.title
    val countText = heldLetter?.let { sharedWords(countWordsRes, "count" to it.count) }
    val baseFacts = countText ?: plateFacts(resting)
    val markId = if (heldLetter == null && resting is SampleTitle.Film && baseFacts.isNotEmpty()) resting.id else null
    val shownMark = rememberFrozenPictureMark(markId)
    val facts = withPictureMark(baseFacts, shownMark)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val room = with(density) { (CANVAS_WIDTH - CONTENT_START - Tokens.sysSpaceInsetX).tvDp.roundToPx() }
    val factsWidth = remember(facts, room) { factsWidth(facts, room, measurer) }
    val titleRoom = (room - factsWidth - Tokens.sysSpaceL * 2).coerceAtLeast(room / 2)
    val titleStyle = remember(heading, titleRoom, measurer) {
        plateTitleStyle(heading, OctaveType.hero, measurer, titleRoom)
    }
    // The facts' cap line sits as far above their baseline as the title's does above theirs, so both baselines meet.
    val factsGap = PLATE_WORDS_GAP.tvDp +
        with(density) { capHeightCanvas(titleStyle) - capHeightCanvas(OctaveType.body) }.tvDp
    Row(
        Modifier
            .padding(start = CONTENT_START.tvDp)
            .semantics { testTag = PLATE_WORDS_TAG },
    ) {
        OctaveText(
            heading,
            titleStyle,
            Modifier
                .capLineBelow(PLATE_WORDS_GAP.tvDp, titleStyle)
                .clearAndSetSemantics {
                    testTag = PLATE_TITLE_TAG
                    if (heldLetter != null) this[ShownLetterTitle] = heading
                },
            OctaveColors.textDisplay,
            maxLines = 1,
        )
        Spacer(Modifier.width(Tokens.sysSpaceL.tvDp))
        OctaveText(
            facts,
            OctaveType.body,
            Modifier
                .capLineBelow(factsGap, OctaveType.body)
                .clearAndSetSemantics {
                    testTag = PLATE_FACTS_TAG
                    if (countText != null) this[ShownLetterCount] = countText
                },
            OctaveColors.textSecondary,
            maxLines = 1,
        )
    }
}

// The plate's title at the largest step that takes it on one line, else the smallest, where the line ends with an
// ellipsis.
internal fun plateTitleStyle(title: String, hero: TextStyle, measurer: TextMeasurer, width: Int): TextStyle {
    val steps = PLATE_TITLE_STEPS.map { size -> hero.atTitleSize(size, hero.lineHeight.value) }
    return steps.firstOrNull { style ->
        measurer.measure(title, style, constraints = Constraints(maxWidth = width)).lineCount == 1
    } ?: steps.last()
}

private fun factsWidth(facts: String, room: Int, measurer: TextMeasurer): Int =
    measurer.measure(facts, OctaveType.body, maxLines = 1, constraints = Constraints(maxWidth = room)).size.width
