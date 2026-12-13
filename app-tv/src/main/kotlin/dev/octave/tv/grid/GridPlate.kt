package dev.octave.tv.grid

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.CONTENT_START
import dev.octave.design.OctaveTokensTvDark as Tokens

// The plate's parts, for a test to measure.
internal const val PLATE_TITLE_TAG = "plate-title"
internal const val PLATE_FACTS_TAG = "plate-facts"
internal const val PLATE_WORDS_TAG = "plate-words"

// The sizes the plate's title steps down through to stay on one line, in canvas pixels.
private val PLATE_TITLE_STEPS = listOf(128, 96, 72)

// The plate's title's cap line sits `xl` under the sort line's foot, in canvas pixels.
internal val PLATE_WORDS_GAP = Tokens.sysSpaceXl

// The 1920 by 1080 canvas the design measures on.
internal const val CANVAS_WIDTH = 1920

// The focused title above the grid: its name in Geist Serif with its facts beside it on the same baseline, on the
// screen ground the title's colour fills. It is not in the screen's reading order: the focused card's name carries
// the title and the facts.
@Composable
internal fun GridPlate(resting: SampleTitle) {
    val facts = plateFacts(resting)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val room = with(density) { (CANVAS_WIDTH - CONTENT_START - Tokens.sysSpaceInsetX).tvDp.roundToPx() }
    val factsWidth = remember(facts, room) { factsWidth(facts, room, measurer) }
    val titleRoom = (room - factsWidth - Tokens.sysSpaceL * 2).coerceAtLeast(room / 2)
    val titleStyle = remember(resting.title, titleRoom, measurer) {
        plateTitleStyle(resting.title, OctaveType.hero, measurer, titleRoom)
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
            resting.title,
            titleStyle,
            Modifier
                .capLineBelow(PLATE_WORDS_GAP.tvDp, titleStyle)
                .clearAndSetSemantics { testTag = PLATE_TITLE_TAG },
            OctaveColors.textDisplay,
            maxLines = 1,
        )
        Spacer(Modifier.width(Tokens.sysSpaceL.tvDp))
        OctaveText(
            facts,
            OctaveType.body,
            Modifier
                .capLineBelow(factsGap, OctaveType.body)
                .clearAndSetSemantics { testTag = PLATE_FACTS_TAG },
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
