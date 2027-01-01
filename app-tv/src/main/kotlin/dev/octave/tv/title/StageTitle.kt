package dev.octave.tv.title

import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.octave.tv.title.stage.WORDS_RATIO
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt

// The title's measure on a stage, in canvas pixels.
internal const val TITLE_WIDTH = 1040

// The sizes a stage title steps down through, in canvas pixels: each takes the title in two lines, every word
// whole on its line; the last takes a third line, then ends it with an ellipsis.
private val STEPS = listOf(128, 96, 72)
private const val STEP_LINES = 2
internal const val LAST_STEP_LINES = 3
private const val WRAPPED_LINE_HEIGHT = 0.95f

// How a stage sets its title: the style, and the most lines it takes.
internal class StageTitleSet(val style: TextStyle, val maxLines: Int)

// `grows`: the steps grow in step with the device's text size, as the large-text boards set them, rather than by
// Android's text scaling, which grows large sizes less than small ones. `room`: the height the title has, in pixels.
@Composable
internal fun rememberStageTitle(
    title: String,
    measure: Int = TITLE_WIDTH,
    grows: Boolean = false,
    steps: List<Int> = STEPS,
    lastLines: Int = LAST_STEP_LINES,
    room: Int = Int.MAX_VALUE,
): StageTitleSet {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val width = with(density) { measure.tvDp.roundToPx() }
    val display = OctaveType.display
    val sizes = stageTitleSizes(steps, grows)
    return remember(title, width, measurer, display, sizes, lastLines, room) {
        stageTitleSet(title, display, measurer, width, sizes, lastLines, room)
    }
}

@Composable
internal fun stageTitleSizes(steps: List<Int> = STEPS, grows: Boolean = false): List<TextUnit> {
    val density = LocalDensity.current
    return steps.map { step ->
        if (grows) with(density) { (step * density.fontScale).roundToInt().tvDp.toSp() } else (step / 2f).sp
    }
}

// The largest step that sets the title in two lines, inside `room`, with no word wider than the measure. One line
// keeps the display role's own line height; wrapped lines sit at 0.95. Past the steps, the smallest takes `lastLines`.
internal fun stageTitleSet(
    title: String,
    display: TextStyle,
    measurer: TextMeasurer,
    width: Int,
    sizes: List<TextUnit> = STEPS.map { (it / 2f).sp },
    lastLines: Int = LAST_STEP_LINES,
    room: Int = Int.MAX_VALUE,
): StageTitleSet {
    val fits = sizes.firstNotNullOfOrNull { size ->
        val style = display.atTitleSize(size, WRAPPED_LINE_HEIGHT)
        val layout = measurer.measure(title, style, constraints = Constraints(maxWidth = width))
        val lines = layout.lineCount
        val wordsFit = title.split(" ").all { word -> measurer.measure(word, style).size.width <= width }
        if (lines > STEP_LINES || !wordsFit) return@firstNotNullOfOrNull null
        if (lines == 1) return@firstNotNullOfOrNull StageTitleSet(display.atTitleSize(size, display.lineHeight.value), 1)
        val height = with(layout.layoutInput.density) { size.toPx() } * WRAPPED_LINE_HEIGHT * lines
        if (height > room) null else StageTitleSet(style, STEP_LINES)
    }
    return fits ?: StageTitleSet(display.atTitleSize(sizes.last(), WRAPPED_LINE_HEIGHT), lastLines)
}

// The title in display type, stepped down where it is long, never clipped; its whole name is read as the heading.
// `ratio` is the contrast it keeps over the picture, and `printed` how much of it shows, from 0 to 1: a screen reader
// hears it either way.
@Composable
internal fun StageTitle(
    title: String,
    modifier: Modifier,
    set: StageTitleSet = rememberStageTitle(title),
    measure: Int = TITLE_WIDTH,
    ratio: Float = WORDS_RATIO,
    printed: () -> Float = { 1f },
) {
    TightText(
        title,
        set.style,
        modifier
            .widthIn(max = measure.tvDp)
            .semantics { heading() }
            .graphicsLayer { alpha = printed() },
        OctaveColors.textDisplay,
        maxLines = set.maxLines,
        ratio = ratio,
    )
}
