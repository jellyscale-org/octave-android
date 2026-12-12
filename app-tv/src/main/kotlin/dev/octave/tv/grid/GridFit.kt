package dev.octave.tv.grid

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.capTopBelow
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// Above the default text size the plate takes its words' height and the grid starts `m` under its foot; where
// the focused row's captions would pass the safe area, its posters give way, to three quarters, before the note gives
// lines back, to three, so that every caption in the row ends inside it.
internal data class GridFit(val plateHeight: Int, val posterWidth: Int, val noteLines: Int)

// One card's caption as the row draws it.
internal data class Caption(
    val title: String,
    val meta: String,
    val metaStyle: TextStyle,
    val metaLines: Int,
    val hasPlace: Boolean,
)

// The plate's words as they are drawn: their height sets its foot.
internal data class PlateWords(
    val summary: String,
    val title: String,
    val facts: String,
    val note: String?,
)

internal const val PLATE_NOTE_LINES = 2
private const val NOTE_LINES_ABOVE_DEFAULT = 5
private const val FEWEST_NOTE_LINES = 3

internal const val PLATE_WORDS_WIDTH = 780

// The sizes the plate's title steps down through to stay on one line, in canvas pixels.
private val PLATE_TITLE_STEPS = listOf(128, 96, 72)

// The plate's title style: the hero role at the largest step that takes the title on one line, else the smallest,
// where the line ends with an ellipsis.
internal fun plateTitleStyle(title: String, hero: TextStyle, measurer: TextMeasurer, width: Int): TextStyle {
    val steps = PLATE_TITLE_STEPS.map { size -> hero.atTitleSize(size, hero.lineHeight.value) }
    return steps.firstOrNull { style ->
        measurer.measure(title, style, constraints = Constraints(maxWidth = width)).lineCount == 1
    } ?: steps.last()
}

// The plate's words as they are drawn, in px: the summary ends on its last baseline, then `s` to the title's cap
// line, `l` to the facts', `s` to the note's, each ending on its last baseline.
internal fun plateWordsHeight(
    measurer: TextMeasurer,
    density: Density,
    words: PlateWords,
    noteLines: Int,
): Int {
    val columnWidth = with(density) { PLATE_WORDS_WIDTH.tvDp.roundToPx() }
    val column = Constraints(maxWidth = columnWidth)
    var height = measurer.measure(words.summary, OctaveType.meta, constraints = column).lastBaseline.roundToInt()
    val titleStyle = plateTitleStyle(words.title, OctaveType.hero, measurer, columnWidth)
    val title = measurer.measure(words.title, titleStyle, maxLines = 1, constraints = column)
    height += boxHeight(density, Tokens.sysSpaceS.tvDp, titleStyle, title)
    val facts = measurer.measure(words.facts, OctaveType.meta, constraints = column)
    height += boxHeight(density, Tokens.sysSpaceL.tvDp, OctaveType.meta, facts)
    words.note?.let { note ->
        val measured = measurer.measure(
            note,
            OctaveType.lead,
            maxLines = noteLines,
            constraints = Constraints(maxWidth = with(density) { Tokens.sysSizeNoteMeasure.tvDp.roundToPx() }),
        )
        height += boxHeight(density, Tokens.sysSpaceS.tvDp, OctaveType.lead, measured)
    }
    return height
}

// What the plate and the grid take above the default size: the words' height sets the plate's foot, and the row's
// pictures take the largest width, from three quarters of the default to the default, that keeps every caption in the
// safe area; the note gives lines back only once they are at three quarters. Nothing fits when the row's captions pass
// the safe area even at three quarters with the fewest lines, and the plate then gives way.
internal fun fitPlateAndGrid(
    measurer: TextMeasurer,
    density: Density,
    words: PlateWords,
    captions: List<Caption>,
    captionLines: Int,
    plateMinHeight: Int,
    gapAboveGrid: Int,
    safeFoot: Int,
): GridFit? {
    val widest = Tokens.sysSizePosterWidth
    val narrowest = widest * 3 / 4
    for (lines in NOTE_LINES_ABOVE_DEFAULT downTo FEWEST_NOTE_LINES) {
        val plateHeight = max(plateMinHeight, plateWordsHeight(measurer, density, words, lines))
        val gridTop = WORDS_TOP + plateHeight + gapAboveGrid
        val width = largestPosterThatFits(widest, narrowest, captions, measurer, density, captionLines, gridTop, safeFoot)
        if (width != null) return GridFit(plateHeight, width, lines)
    }
    return null
}

// A wider poster is taller, and past a threshold nothing fits, so the widths that fit run from the narrow end: the
// largest is found by bisection over the even widths (an odd width would halve a pixel of poster height), then checked
// down from where it lands, in case one width's caption wraps differently.
private fun largestPosterThatFits(
    widest: Int,
    narrowest: Int,
    captions: List<Caption>,
    measurer: TextMeasurer,
    density: Density,
    captionLines: Int,
    gridTop: Int,
    safeFoot: Int,
): Int? {
    fun fits(width: Int): Boolean {
        val bottom = captions.maxOfOrNull { caption ->
            with(density) { pictureHeight(width.toDp(), wide = false).roundToPx() } +
                captionHeight(caption, width, measurer, density, captionLines) + placeHeight(caption, density, width)
        } ?: 0
        return gridTop + bottom <= safeFoot
    }
    var low = (narrowest + 1) / 2
    var high = widest / 2
    var best: Int? = null
    while (low <= high) {
        val middle = (low + high) / 2
        val width = middle * 2
        if (fits(width)) {
            best = width
            low = middle + 1
        } else {
            high = middle - 1
        }
    }
    return (best ?: widest).let { from -> (from downTo narrowest step 2).firstOrNull(::fits) }
}

// A caption as the row draws it: the picture sits `l` above the title's cap line, then `s` to the meta's, ending on
// the last baseline. With a place line between, the gap above the title gives back the line's room.
private fun captionHeight(
    caption: Caption,
    width: Int,
    measurer: TextMeasurer,
    density: Density,
    captionLines: Int,
): Int {
    val bounds = Constraints(maxWidth = width)
    val title = measurer.measure(caption.title, OctaveType.cardTitle, maxLines = captionLines, constraints = bounds)
    val meta = measurer.measure(caption.meta, caption.metaStyle, maxLines = caption.metaLines, constraints = bounds)
    val gapAbove = if (caption.hasPlace) {
        Tokens.sysSpaceL - placeGapCanvas(width, density) - Tokens.sysSizeProgress
    } else {
        Tokens.sysSpaceL
    }
    return boxHeight(density, gapAbove.tvDp, OctaveType.cardTitle, title) +
        boxHeight(density, Tokens.sysSpaceS.tvDp, caption.metaStyle, meta)
}

// The viewer's place under a picture: the lifted ring's reach below the picture, so the ring clears it, and the
// bar's height.
private fun placeHeight(caption: Caption, density: Density, width: Int): Int {
    if (!caption.hasPlace) return 0
    return with(density) { (placeGapCanvas(width, density) + Tokens.sysSizeProgress).tvDp.roundToPx() }
}

// How far a lifted grid picture's ring reaches below it, in canvas pixels, at a poster `width` wide.
private fun placeGapCanvas(width: Int, density: Density): Int =
    liftedRingReach(pictureHeight(with(density) { width.toDp() }, wide = false), PICTURE_LIFT)

// A text's box as `capLineBelow` lays it out: `gap` over its cap line, ending on its last baseline. The box's own
// top cancels in a trimmed box, so words set tight measure the same.
private fun boxHeight(density: Density, gap: Dp, style: TextStyle, text: TextLayoutResult): Int {
    val top = density.capTopBelow(gap, style, text.firstBaseline.roundToInt())
    return top + text.lastBaseline.roundToInt()
}
