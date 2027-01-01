package dev.octave.tv.title

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import dev.octave.tv.R
import dev.octave.tv.title.stage.WithoutMarks
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import java.text.BreakIterator
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

internal const val DESCRIPTION_LINES = 2

// Under a picture that carries the title's own lettering, which the words leave room for.
internal const val LETTERED_DESCRIPTION_LINES = 1
private const val DESCRIPTION_LINE_HEIGHT = 1.45f

// Round More and Less, in canvas pixels: between the words before and the capsule, and inside it at each side.
private const val WORD_GAP = 10
private const val WORD_PADDING = 10
private const val CAPSULE = 99
private const val WORD = "word"

// The description's own style: from its first line's script it runs left to right or right to left, and it always lines
// up with the words above it.
internal val DescriptionStyle: TextStyle = OctaveType.body
    .copy(lineHeight = DESCRIPTION_LINE_HEIGHT.em, textAlign = TextAlign.Left, textDirection = TextDirection.Content)
    .unhyphenated()

// The description as it is set: its words with More or Less at their end where it has either, the size they take, and
// where among them that word stands.
internal class SetDescription(val text: AnnotatedString, val placeholder: Placeholder?, val size: IntSize, val word: Rect?)

// Sets a description's lines at a width in pixels, with the words More and Less take at their end.
internal class DescriptionSetter(
    private val note: String,
    private val measurer: TextMeasurer,
    private val density: Density,
    more: String,
    less: String,
) {
    private val more = placeFor(more)
    private val less = placeFor(less)

    private fun placeFor(word: String): Placeholder = with(density) {
        val letters = measurer.measure(word, wordStyle).size.width
        val width = letters + (WORD_GAP + 2 * WORD_PADDING).tvDp.toPx()
        Placeholder(width.toSp(), DescriptionStyle.fontSize, PlaceholderVerticalAlign.TextCenter)
    }

    fun whole(width: Int): SetDescription = set(withWord(note), less, width)

    // The description at rest: whole where `most` lines hold it, else as many whole words as leave room for More.
    fun atRest(width: Int, most: Int): SetDescription {
        val plain = set(AnnotatedString(note), null, width)
        if (lines(plain, width) <= most) return plain
        return set(withWord(cutToFit(width, most) + "…"), more, width)
    }

    private fun cutToFit(width: Int, most: Int): String {
        fun fits(words: String) = lines(set(withWord("$words…"), more, width), width) <= most
        return longestCut(note, BreakIterator.getLineInstance(), ::fits)
            ?: longestCut(note, BreakIterator.getCharacterInstance(), ::fits)
            ?: ""
    }

    // The word never stands alone on a line: the space before it doesn't break.
    private fun withWord(words: String): AnnotatedString = buildAnnotatedString {
        append(words)
        append('\u00a0')
        appendInlineContent(WORD)
    }

    private fun set(text: AnnotatedString, place: Placeholder?, width: Int): SetDescription {
        val measured = measure(text, place, width)
        return SetDescription(text, place, measured.size, measured.placeholderRects.firstOrNull())
    }

    private fun lines(set: SetDescription, width: Int): Int = measure(set.text, set.placeholder, width).lineCount

    private fun measure(text: AnnotatedString, place: Placeholder?, width: Int) = measurer.measure(
        text,
        DescriptionStyle,
        placeholders = listOfNotNull(place?.let { AnnotatedString.Range(it, text.length - 1, text.length) }),
        constraints = Constraints(maxWidth = width),
        density = density,
    )
}

// The longest start of `note` that ends at one of its breaks and fits, less the space and one comma or full stop at its
// end; none where not even the first does.
private fun longestCut(note: String, breaks: BreakIterator, fits: (String) -> Boolean): String? {
    breaks.setText(note)
    val ends = generateSequence(breaks.next()) { breaks.next() }.takeWhile { it != BreakIterator.DONE }.toList()
    fun cutAt(index: Int) = note.take(ends[index]).trimEnd().removeSuffix(",").removeSuffix(".")
    val firstTooLong = ends.indices.toList().binarySearch { if (fits(cutAt(it))) -1 else 1 }.let { -it - 1 }
    return if (firstTooLong > 0) cutAt(firstTooLong - 1) else null
}

private val wordStyle: TextStyle = DescriptionStyle.copy(fontWeight = FontWeight.SemiBold)

// The description, at rest or open, More or Less at its end. While it opens and closes its lines keep their place under
// its top, which rises and falls, and its foot cuts them, so Less comes into sight last. A screen reader hears it whole.
@Composable
internal fun DescriptionText(
    description: PageDescription,
    note: String,
    rest: SetDescription,
    open: SetDescription,
    moved: () -> Float,
    onWordFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val whole by remember(description, moved) { derivedStateOf { description.open || moved() > 0f } }
    val shown = if (whole) open else rest
    val color = OctaveColors.textPrimary
    val inline = shown.placeholder?.let { place ->
        mapOf(WORD to InlineTextContent(place) { ReadWord(description, whole, onWordFocused) })
    }.orEmpty()
    BasicText(
        shown.text,
        modifier
            // One stop of its own, though the word is inside it.
            .semantics(mergeDescendants = true) { text = AnnotatedString(note) }
            .wordsMark(color)
            .onGloballyPositioned {
                description.linesFoot = (it.positionInRoot().y + it.size.height).toInt() + description.scrolled
            }
            .drawnInWholeLines(whole, { moved() < 1f }) { description.lineHeight }
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints(maxWidth = shown.size.width))
                val at = moved()
                val width = lerp(rest.size.width, open.size.width, at)
                val height = lerp(rest.size.height, open.size.height, at)
                description.linesGrown = height - rest.size.height
                layout(width, height) { placeable.place(0, 0) }
            },
        style = DescriptionStyle.copy(color = color),
        onTextLayout = { description.lineHeight = (it.getLineBottom(0) - it.getLineTop(0)).toInt() },
        inlineContent = inline,
    )
}

// More, or Less at the end of the `whole` description, part of its last line: the ring round it as a capsule with focus,
// no lift and no fill. A screen reader is told what Select does next, which changes at once with the press.
@Composable
private fun ReadWord(description: PageDescription, whole: Boolean, onFocused: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val spoken = stringResource(if (description.open) R.string.a11y_read_less else R.string.a11y_read_more)
    val ring = with(LocalDensity.current) { (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .padding(start = WORD_GAP.tvDp)
            .onGloballyPositioned {
                description.wordFoot = (it.positionInRoot().y + it.size.height + ring).toInt() + description.scrolled
            }
            .focusRequester(description.word)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = description::toggle)
            .focusRing(focused, OctaveColors.focusRing, corner = CAPSULE.tvDp),
        contentAlignment = Alignment.Center,
    ) {
        // It lies inside the lines, whose own mark covers it.
        WithoutMarks {
            OctaveText(
                stringResource(if (whole) SharedR.string.action_less_text else SharedR.string.action_more_text),
                wordStyle,
                // As tall as a line of the description, past the capsule's own height.
                Modifier.wrapContentHeight(unbounded = true),
            )
        }
    }
}
