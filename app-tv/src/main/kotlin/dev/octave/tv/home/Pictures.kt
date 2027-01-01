package dev.octave.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import android.icu.text.BreakIterator
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureState
import dev.octave.tv.pictures.rememberPictureState
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.title.stage.standardEasing
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.isReducedMotion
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

// A type card's words sit this far above its foot, in canvas pixels, or, with a place line under them, 16 above it.
internal const val WORDS_FOOT = 16
private const val WORDS_FOOT_OVER_PLACE = 34

// A place line on a picture: 14 px up from its foot, over a shade black at 80%, solid for the bottom 32 px so the
// line always sits on it, then fading to clear 72 px up. Canvas pixels.
private const val PLACE_FOOT = 14
private const val SHADE_SOLID = 32
private const val SHADE_HEIGHT = 72
private val shade = Color.Black.copy(alpha = 0.8f)

// A type card's title in Geist Serif, never below the serif's 36 px minimum on the TV, at most three lines.
private const val TYPE_CARD_TITLE_SIZE = 36
private const val TYPE_CARD_TITLE_LINES = 3

// The title as a type card sets it.
internal val typeCardTitle =
    OctaveType.title.atTitleSize(TYPE_CARD_TITLE_SIZE, Tokens.sysTypeHeadingLineHeight.toFloat())

// The room a type card's words have inside the card's inset, in pixels: 16 px in from either side, and up from the
// card's own foot.
internal fun titleRoom(width: Dp, height: Dp, density: Density, foot: Int = WORDS_FOOT): IntSize = with(density) {
    IntSize((width - Tokens.sysSpaceS.tvDp * 2).roundToPx(), (height - foot.tvDp).roundToPx())
}

// Whether the title fits its card whole: the whole name in three lines at most, as the text lays them out, broken
// only where the world's rules let a line break and with nothing cut. A name that needs a fourth line, or a word the
// card cannot hold, leaves the card its first letter alone.
internal fun titleFits(title: String, room: IntSize, measurer: TextMeasurer): Boolean {
    val constraints = Constraints(maxWidth = room.width, maxHeight = room.height)
    val layout = measurer.measure(title, typeCardTitle, maxLines = TYPE_CARD_TITLE_LINES, constraints = constraints)
    if (layout.hasVisualOverflow) return false
    // A word the card is too narrow for is split across two lines, where the line's own rules forbid a break.
    val breaks = BreakIterator.getLineInstance().apply { setText(title) }
    return (0 until layout.lineCount - 1).all { line -> breaks.isBoundary(layout.getLineEnd(line)) }
}

// What a slot of this size draws for a title: the picture of its shape, or nothing, for a type card; a wide slot
// never draws a poster. Sizes are in pixels.
internal fun drawnPicture(art: SampleArt, wide: Boolean, width: Int, height: Int): DrawnPicture? {
    val picture = if (wide) art.wide else art.poster
    return picture?.let { DrawnPicture(it, width, height) }
}

@Composable
internal fun drawnPicture(art: SampleArt, wide: Boolean, width: Dp, height: Dp): DrawnPicture? =
    with(LocalDensity.current) { drawnPicture(art, wide, width.roundToPx(), height.roundToPx()) }

// Records whether a slot ever showed its missing stand-in so a late-arriving picture crossfades in without adding
// animation overhead to normal loads.
private class SawMissing(var value: Boolean = false)

// A title's artwork in its slot, with the slot's corners. Nothing is drawn on a picture but the viewer's `place`, on
// Continue watching. Without one, or when loading fails, asks to wait, or goes unanswered for 10 seconds, a type card
// shows (when `typeCardWhenMissing`), else nothing so the title's ground stands alone.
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
    place: Float? = null,
    focused: Boolean = false,
    typeCardWhenMissing: Boolean = true,
) {
    val drawn = drawnPicture(art, wide, width, height)
    if (drawn == null) {
        if (typeCardWhenMissing) TypeCard(title, width, height, modifier, corner, showTitle, place = place)
        return
    }
    val source = LocalPictureSource.current
    val state = rememberPictureState(drawn, focused = focused)
    val sawMissing = remember(source.server, drawn) { SawMissing() }
    val picture = (state as? PictureState.Shown)?.picture
    if (picture != null && drawn.name == art.poster) KeepColor(drawn.name, picture)
    when (state) {
        PictureState.Missing -> {
            SideEffect { sawMissing.value = true }
            if (typeCardWhenMissing) {
                TypeCard(title, width, height, modifier, corner, showTitle, place = place)
            }
        }
        PictureState.Loading -> {
            Box(
                modifier
                    .size(width, height)
                    .clip(cornerShape(corner))
                    .background(OctaveColors.placeholder)
                    .clearAndSetSemantics {
                        testTag = PICTURE_TAG
                        place?.let { progressBarRangeInfo = ProgressBarRangeInfo(it, 0f..1f) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                place?.let { PlaceAtFoot(it, width, shaded = true) }
            }
        }
        is PictureState.Shown -> {
            val size = with(LocalDensity.current) { Modifier.size(drawn.width.toDp(), drawn.height.toDp()) }
            if (sawMissing.value) {
                LatePicture(
                    title = title,
                    picture = state.picture,
                    imageSize = size,
                    width = width,
                    height = height,
                    modifier = modifier,
                    corner = corner,
                    showTitle = showTitle,
                    place = place,
                    typeCardWhenMissing = typeCardWhenMissing,
                )
            } else {
                Box(
                    modifier
                        .size(width, height)
                        .clip(cornerShape(corner))
                        .background(OctaveColors.placeholder)
                        .clearAndSetSemantics {
                            testTag = PICTURE_TAG
                            place?.let { progressBarRangeInfo = ProgressBarRangeInfo(it, 0f..1f) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(state.picture, contentDescription = null, modifier = size, contentScale = ContentScale.Fit)
                    place?.let { PlaceAtFoot(it, width, shaded = true) }
                }
            }
        }
    }
}

// Crossfades a late-arriving picture in over the stand-in that replaced the placeholder (or straight in under reduced
// motion). Keeps the outer box size and semantics steady so nothing moves.
@Composable
private fun LatePicture(
    title: String,
    picture: ImageBitmap,
    imageSize: Modifier,
    width: Dp,
    height: Dp,
    modifier: Modifier,
    corner: Dp,
    showTitle: () -> Boolean,
    place: Float?,
    typeCardWhenMissing: Boolean,
) {
    val tokens = OctaveTokens
    val reducedMotion = isReducedMotion()
    val alpha = remember(picture) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(picture, reducedMotion) {
        if (reducedMotion) {
            alpha.snapTo(1f)
        } else {
            alpha.animateTo(1f, tween(tokens.sysMotionDurationCrossfade, easing = standardEasing(tokens)))
        }
    }
    Box(
        modifier
            .size(width, height)
            .clip(cornerShape(corner))
            .clearAndSetSemantics {
                testTag = PICTURE_TAG
                place?.let { progressBarRangeInfo = ProgressBarRangeInfo(it, 0f..1f) }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (typeCardWhenMissing && alpha.value < 1f) {
            TypeCard(title, width, height, corner = corner, showTitle = showTitle, place = place)
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { this.alpha = alpha.value },
            contentAlignment = Alignment.Center,
        ) {
            Image(picture, contentDescription = null, modifier = imageSize, contentScale = ContentScale.Fit)
            place?.let { PlaceAtFoot(it, width, shaded = true) }
        }
    }
}

// The viewer's place inside a picture's foot, 16 px in from its sides, over the shade on a picture.
@Composable
private fun BoxScope.PlaceAtFoot(watched: Float, width: Dp, shaded: Boolean) {
    if (shaded) {
        val solidFrom = (SHADE_HEIGHT - SHADE_SOLID).toFloat() / SHADE_HEIGHT
        val fade = Brush.verticalGradient(0f to Color.Transparent, solidFrom to shade, 1f to shade)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(SHADE_HEIGHT.tvDp).background(fade))
    }
    PlaceLine(
        watched,
        width - Tokens.sysSpaceS.tvDp * 2,
        Modifier.align(Alignment.BottomCenter).padding(bottom = PLACE_FOOT.tvDp),
    )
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
    place: Float? = null,
) {
    val measurer = rememberTextMeasurer()
    val foot = if (place == null) WORDS_FOOT else WORDS_FOOT_OVER_PLACE
    val room = with(LocalDensity.current) { titleRoom(width, height, this, foot) }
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
        // The place sits on the card's hue, with no shade.
        place?.let { PlaceAtFoot(it, width, shaded = false) }
        if (wordless) return@Box
        if (!named || !fits) {
            val letter = firstLetter(title)
            Words(letter, LETTER_TAG, letterStyle(letter, width, room, measurer), foot)
            return@Box
        }
        Words(title, NAME_TAG, typeCardTitle, foot, TYPE_CARD_TITLE_LINES)
    }
}

// The title cut short: its first whole character, so an emoji, an accented letter or a joined emoji stays whole.
private fun firstLetter(title: String): String {
    val characters = BreakIterator.getCharacterInstance().apply { setText(title) }
    val end = characters.next()
    if (end == BreakIterator.DONE) return title.take(1)
    return title.substring(0, end)
}

// How a type card sets its first letter: 48% of the card's width, at the card's own density so it keeps its share of
// the card at every text size, and no larger than the card's room holds, so nothing of its glyphs is cut by the card.
@Composable
private fun letterStyle(letter: String, width: Dp, room: IntSize, measurer: TextMeasurer): TextStyle = with(LocalDensity.current) {
    val constraints = Constraints(maxWidth = room.width, maxHeight = room.height)
    var style = typeCardTitle.copy(fontSize = (width * INITIAL_SHARE).toSp())
    repeat(3) {
        val held = measurer.measure(letter, style, maxLines = 1, constraints = constraints)
        if (!held.hasVisualOverflow) return@with style
        // Only a measure free of the card's room says how much of the glyphs it cannot hold.
        val free = measurer.measure(letter, style, maxLines = 1)
        val holds = minOf(
            (room.width - 1).toFloat() / free.size.width,
            (room.height - 1).toFloat() / free.size.height,
        )
        style = style.copy(fontSize = style.fontSize * holds.coerceAtMost(0.99f))
    }
    style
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
