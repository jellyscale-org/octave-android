package dev.octave.tv.title

import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.tvDp

// The title's measure on a stage, in canvas pixels.
private const val TITLE_WIDTH = 1040

// The sizes a stage title steps down through, in canvas pixels: each takes the title in two lines, every word
// whole on its line; the last takes a third line, then ends it with an ellipsis.
private val STEPS = listOf(128, 96, 72)
private const val STEP_LINES = 2
private const val LAST_STEP_LINES = 3
private const val WRAPPED_LINE_HEIGHT = 0.95f

// How a stage sets its title: the style, and the most lines it takes.
internal class StageTitleSet(val style: TextStyle, val maxLines: Int)

@Composable
internal fun rememberStageTitle(title: String): StageTitleSet {
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { TITLE_WIDTH.tvDp.roundToPx() }
    val display = OctaveType.display
    return remember(title, width, measurer, display) { stageTitleSet(title, display, measurer, width) }
}

// The largest step that sets the title in two lines with no word wider than the measure. One line keeps the
// display role's own line height; wrapped lines sit at 0.95. Past the steps, the smallest takes a third line.
internal fun stageTitleSet(title: String, display: TextStyle, measurer: TextMeasurer, width: Int): StageTitleSet {
    val fits = STEPS.firstNotNullOfOrNull { size ->
        val style = display.atTitleSize(size, WRAPPED_LINE_HEIGHT)
        val lines = measurer.measure(title, style, constraints = Constraints(maxWidth = width)).lineCount
        val wordsFit = title.split(" ").all { word -> measurer.measure(word, style).size.width <= width }
        if (lines > STEP_LINES || !wordsFit) return@firstNotNullOfOrNull null
        if (lines == 1) StageTitleSet(display.atTitleSize(size, display.lineHeight.value), 1) else StageTitleSet(style, STEP_LINES)
    }
    return fits ?: StageTitleSet(display.atTitleSize(STEPS.last(), WRAPPED_LINE_HEIGHT), LAST_STEP_LINES)
}

// The title in display type, stepped down where it is long, never clipped; its whole name is read as the heading.
@Composable
internal fun StageTitle(title: String, modifier: Modifier, set: StageTitleSet = rememberStageTitle(title)) {
    TightText(
        title,
        set.style,
        modifier
            .widthIn(max = TITLE_WIDTH.tvDp)
            .semantics { heading() },
        OctaveColors.textDisplay,
        maxLines = set.maxLines,
    )
}
