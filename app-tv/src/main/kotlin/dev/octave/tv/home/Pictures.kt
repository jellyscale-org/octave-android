package dev.octave.tv.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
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
import dev.octave.design.R as SharedR

// The play mark as the design draws it: a disc with the play symbol, inset from the picture's corner.
private val PLAY_DISC = 48.tvDp
private val PLAY_SYMBOL = 22.tvDp
private val PLAY_INSET = 14.tvDp

// Where a card draws its picture, which its ring goes round.
internal const val PICTURE_TAG = "card-picture"

// A type card's initial, as a share of its slot's width: a poster's, and a wide slot's.
private const val POSTER_INITIAL = 0.9f
private const val WIDE_INITIAL = 0.6f

// A type card's title in Geist Serif, never below the serif's 36 px minimum on the TV, at most three lines.
private const val TYPE_CARD_TITLE_SIZE = 36
private const val TYPE_CARD_TITLE_LINES = 3

// The title as a type card sets it.
internal val typeCardTitle =
    OctaveType.title.atTitleSize(TYPE_CARD_TITLE_SIZE, Tokens.sysTypeHeadingLineHeight.toFloat())

// The room a type card's title has inside the card's padding, in pixels.
internal fun titleRoom(width: Dp, height: Dp, density: Density): IntSize = with(density) {
    val inset = Tokens.sysSpaceS.tvDp * 2
    IntSize((width - inset).roundToPx(), (height - inset).roundToPx())
}

// Whether the title fits its card whole: every word narrower than the card, and the whole name in three lines at
// most. A name that needs a fourth line, or one word the card cannot hold without splitting it, leaves the card its
// initial alone.
internal fun titleFits(title: String, room: IntSize, measurer: TextMeasurer): Boolean {
    val widestWord = title.split(' ').maxOf { measurer.measure(it, typeCardTitle).size.width }
    if (widestWord > room.width) return false
    val constraints = Constraints(maxWidth = room.width, maxHeight = room.height)
    val layout = measurer.measure(title, typeCardTitle, maxLines = TYPE_CARD_TITLE_LINES, constraints = constraints)
    return !layout.hasVisualOverflow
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
) {
    val drawn = drawnPicture(art, wide, width, height)
    if (drawn == null) {
        TypeCard(title, wide, width, height, modifier, corner, showTitle)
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
// up to three lines; its initial alone where the title doesn't fit there. Never both. Screen readers get the words
// beside it.
@Composable
internal fun TypeCard(
    title: String,
    wide: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = OctaveCorners.poster,
    showTitle: () -> Boolean = { false },
) {
    val hue = titleHue(title)
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { titleRoom(width, height, this) }
    val fits = remember(title, room, measurer) { titleFits(title, room, measurer) }
    Box(
        modifier
            .size(width, height)
            .clip(cornerShape(corner))
            .background(OctaveColors.typeCardTint.withHue(hue))
            .clearAndSetSemantics { testTag = PICTURE_TAG },
    ) {
        if (!showTitle() || !fits) {
            Initial(title, wide, width, height, hue)
            return@Box
        }
        OctaveText(
            title,
            typeCardTitle,
            Modifier
                .align(Alignment.BottomStart)
                .padding(Tokens.sysSpaceS.tvDp),
            maxLines = TYPE_CARD_TITLE_LINES,
        )
    }
}

// A type card's initial, large in a lighter tint of the title's hue, for a title the card has no room for.
@Composable
private fun BoxScope.Initial(title: String, wide: Boolean, width: Dp, height: Dp, hue: Int) {
    val share = if (wide) WIDE_INITIAL else POSTER_INITIAL
    // Drawn, not read: the initial keeps its share of the picture at every text size.
    val size = with(LocalDensity.current) { (width * share).toSp() }
    BasicText(
        text = title.take(1),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .wrapContentSize(unbounded = true)
            .offset(y = -(height * 0.04f)),
        style = OctaveType.numeral.copy(
            color = OctaveColors.typeCardInitial.withHue(hue),
            fontSize = size,
            lineHeight = size,
        ),
    )
}

// On a Continue watching card, which alone plays when chosen.
@Composable
internal fun PlayMark(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(PLAY_INSET)
            .size(PLAY_DISC)
            .background(OctaveColors.playMarkDisc, CircleShape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(SharedR.drawable.ic_play),
            contentDescription = null,
            modifier = Modifier.size(PLAY_SYMBOL),
            colorFilter = ColorFilter.tint(OctaveColors.playMarkSymbol),
        )
    }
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
