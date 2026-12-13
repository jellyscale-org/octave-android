package dev.octave.tv.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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

// A type card's initial, as a share of its slot's width, set where and as the title is set.
private const val INITIAL_SHARE = 0.48f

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
        TypeCard(title, width, height, modifier, corner, showTitle)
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
) {
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { titleRoom(width, height, this) }
    val fits = remember(title, room, measurer) { titleFits(title, room, measurer) }
    val hue = titleHue(title)
    Box(
        modifier
            .size(width, height)
            .clip(cornerShape(corner))
            .background(OctaveColors.typeCardTint.withHue(hue))
            .clearAndSetSemantics { testTag = PICTURE_TAG },
    ) {
        if (wordless) return@Box
        if (!showTitle() || !fits) {
            Initial(title, width)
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

// The title cut short, where the card has no room for it: its first letter, in the name's own face, color and place,
// half the card wide, its line's foot where the name's last line ends.
@Composable
private fun BoxScope.Initial(title: String, width: Dp) {
    // Drawn, not read: the initial keeps its share of the card at every text size.
    val size = with(LocalDensity.current) { (width * INITIAL_SHARE).toSp() }
    OctaveText(
        title.take(1),
        typeCardTitle.copy(fontSize = size),
        Modifier
            .align(Alignment.BottomStart)
            .padding(Tokens.sysSpaceS.tvDp),
        maxLines = 1,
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
