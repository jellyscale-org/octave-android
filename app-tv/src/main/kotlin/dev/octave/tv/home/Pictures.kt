package dev.octave.tv.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import java.text.BreakIterator
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.rememberPicture
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.titleHue
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.ui.theme.withHue
import dev.octave.design.OctaveTokensTvDark as Tokens

// Where a card draws its picture, which its ring goes round.
internal const val PICTURE_TAG = "card-picture"

// A type card's initial, as a share of its slot's width, set where and as the title is set.
private const val INITIAL_SHARE = 0.48f

// Where a type card draws its name, and the letter it falls back to, so a test can tell which is drawn and how.
internal const val NAME_TAG = "type-card-name"
internal const val LETTER_TAG = "type-card-letter"

// A type card's words sit this far above its foot, in canvas pixels, and, on a card that carries a place line, above
// the line's own room: the line rides 14 px from the foot, 4 tall.
internal const val WORDS_FOOT = 16
internal const val WORDS_FOOT_ABOVE_LINE = 34

// A type card's title in Geist Serif, never below the serif's 36 px minimum on the TV, at most three lines.
private const val TYPE_CARD_TITLE_SIZE = 36
private const val TYPE_CARD_TITLE_LINES = 3

// The title as a type card sets it.
internal val typeCardTitle =
    OctaveType.title.atTitleSize(TYPE_CARD_TITLE_SIZE, Tokens.sysTypeHeadingLineHeight.toFloat())

// The room a type card's words have inside the card's inset, in pixels: `sides` in from either side, `foot` up from
// the card's bottom edge.
internal fun titleRoom(width: Dp, height: Dp, foot: Int, density: Density): IntSize = with(density) {
    IntSize((width - Tokens.sysSpaceS.tvDp * 2).roundToPx(), (height - foot.tvDp).roundToPx())
}

// The scripts that run their words together: a line may break between any two of their characters.
private val WRITTEN_WITHOUT_SPACES = setOf(
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.THAI,
    Character.UnicodeScript.LAO,
    Character.UnicodeScript.KHMER,
    Character.UnicodeScript.MYANMAR,
)

// Whether the title fits its card whole: the whole name in three lines at most, as the text lays them out, broken
// only where the text can be broken and with nothing cut. A name that needs a fourth line, or a word the card cannot
// hold, leaves the card its first letter alone.
internal fun titleFits(title: String, room: IntSize, measurer: TextMeasurer): Boolean {
    val constraints = Constraints(maxWidth = room.width, maxHeight = room.height)
    val layout = measurer.measure(title, typeCardTitle, maxLines = TYPE_CARD_TITLE_LINES, constraints = constraints)
    if (layout.hasVisualOverflow) return false
    // The layout splits a word the card is too narrow for across two lines, wherever the script separates its words.
    val breaks = BreakIterator.getLineInstance().apply { setText(title) }
    return (0 until layout.lineCount - 1).all { line -> canBreakAt(title, layout.getLineEnd(line), breaks) }
}

// Whether a line may end at `offset`: at a line break the world's rules give, or between the characters of a script
// written without spaces.
private fun canBreakAt(title: String, offset: Int, breaks: BreakIterator): Boolean {
    if (offset <= 0 || offset >= title.length) return true
    if (breaks.isBoundary(offset)) return true
    val before = Character.codePointBefore(title, offset)
    val after = Character.codePointAt(title, offset)
    return Character.UnicodeScript.of(before) in WRITTEN_WITHOUT_SPACES &&
        Character.UnicodeScript.of(after) in WRITTEN_WITHOUT_SPACES
}

// What a slot of this size draws for a title: its own picture, a poster whole in a 16:9 slot, or nothing, for a
// type card. Sizes are in pixels.
internal fun drawnPicture(art: SampleArt, wide: Boolean, width: Int, height: Int): DrawnPicture? {
    if (!wide) return art.poster?.let { DrawnPicture(it, width, height) }
    art.wide?.let { return DrawnPicture(it, width, height) }
    return art.poster?.let { DrawnPicture(it, height * 2 / 3, height) }
}

@Composable
internal fun drawnPicture(art: SampleArt, wide: Boolean, width: Dp, height: Dp): DrawnPicture? =
    with(LocalDensity.current) { drawnPicture(art, wide, width.roundToPx(), height.roundToPx()) }

// A title's artwork in its slot, with the slot's corners. Nothing is drawn on a picture. Without one, a type card,
// which shows its title where `showTitle` says so, else its initial alone.
@Composable
internal fun Artwork(
    title: String,
    art: SampleArt,
    wide: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = OctaveCorners.poster,
    showTitle: () -> Boolean = { false },
    placeLine: Boolean = false,
) {
    val drawn = drawnPicture(art, wide, width, height)
    if (drawn == null) {
        TypeCard(title, width, height, modifier, corner, showTitle, placeLine = placeLine)
        return
    }
    val picture = rememberPicture(drawn)
    if (picture != null && drawn.name == art.poster) KeepColor(drawn.name, picture)
    Box(
        modifier
            .size(width, height)
            .clip(cornerShape(corner))
            .background(OctaveColors.placeholder)
            .clearAndSetSemantics { testTag = PICTURE_TAG },
        contentAlignment = Alignment.Center,
    ) {
        if (picture == null) return@Box
        val size = with(LocalDensity.current) { Modifier.size(drawn.width.toDp(), drawn.height.toDp()) }
        Image(picture, contentDescription = null, modifier = size, contentScale = ContentScale.Fit)
    }
}

// A poster once drawn gives the color store its title's color, so the title's page usually knows it as it opens.
@Composable
private fun KeepColor(poster: String, picture: ImageBitmap) {
    val source = LocalPictureSource.current
    LaunchedEffect(source, poster, picture) { KeptColours.keepFrom(source.server, poster, picture.asAndroidBitmap()) }
}

// The designed state for a title with no picture: the title's hue, and the title in Geist Serif at its bottom left,
// up to three lines; its initial alone where the title doesn't fit there. Never both. A `wordless` card, as on a
// stage or beside a plate that names the title, is the hue alone. Screen readers get the words beside it.
@Composable
internal fun TypeCard(
    title: String,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = OctaveCorners.poster,
    showTitle: () -> Boolean = { false },
    wordless: Boolean = false,
    placeLine: Boolean = false,
) {
    val foot = if (placeLine) WORDS_FOOT_ABOVE_LINE else WORDS_FOOT
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { titleRoom(width, height, foot, this) }
    // A card that cannot show its name, now or at all, is not measured for it.
    val named = showTitle() && !wordless
    val fits = remember(title, room, measurer, named) { named && titleFits(title, room, measurer) }
    val hue = titleHue(title)
    Box(
        modifier
            .size(width, height)
            .clip(cornerShape(corner))
            .background(OctaveColors.typeCardTint.withHue(hue))
            .semantics { testTag = PICTURE_TAG },
    ) {
        if (wordless) return@Box
        if (!named || !fits) {
            // The letter keeps its share of the card at every text size, so it is drawn at the card's density.
            val letter = with(LocalDensity.current) { (width * INITIAL_SHARE).toSp() }
            Words(title.take(1), LETTER_TAG, typeCardTitle.copy(fontSize = letter), foot)
            return@Box
        }
        Words(title, NAME_TAG, typeCardTitle, foot, TYPE_CARD_TITLE_LINES)
    }
}

// A type card's words, the name or the letter it falls back to: in Geist Serif at the card's bottom left, as the name
// is set, and silent to a screen reader, which is given the whole name by the card.
@Composable
private fun BoxScope.Words(words: String, tag: String, style: TextStyle, foot: Int, lines: Int = 1) {
    OctaveText(
        words,
        style,
        Modifier
            .align(Alignment.BottomStart)
            .padding(start = Tokens.sysSpaceS.tvDp, end = Tokens.sysSpaceS.tvDp, bottom = foot.tvDp)
            .semantics {
                testTag = tag
                invisibleToUser()
            },
        maxLines = lines,
    )
}

// The viewer's place: the rose fill, a gap of ground, then the rest of the track, with rounded ends.
@Composable
internal fun PlaceLine(watched: Float, width: Dp, modifier: Modifier = Modifier) {
    val height = Tokens.sysSizeProgress.tvDp
    val gap = Tokens.sysFocusRingOffset.tvDp
    val fill = OctaveColors.progressFill
    val track = OctaveColors.progressTrack
    Canvas(
        modifier
            .size(width, height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(watched, 0f..1f) },
    ) {
        val fillEnd = size.width * watched.coerceIn(0f, 1f)
        // Nothing watched: the whole track, with no gap before it.
        val trackStart = if (fillEnd > 0f) fillEnd + gap.toPx() else 0f
        drawSpan(fill, 0f, fillEnd)
        drawSpan(track, trackStart, size.width)
    }
}

// Draws a span measured from the start edge, mirrored in a right-to-left layout.
private fun DrawScope.drawSpan(color: Color, start: Float, end: Float) {
    if (end <= start) return
    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - end else start
    val ends = CornerRadius(size.height / 2)
    drawRoundRect(color, Offset(left, 0f), Size(end - start, size.height), ends)
}
