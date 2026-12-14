package dev.octave.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.startRoom
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.TitleText
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.capTopBelow
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Home's row posters are 198 by 297, under the lead.
private const val ROW_POSTER_WIDTH = 198

internal fun pictureWidth(wide: Boolean): Dp = if (wide) Tokens.sysSizeWideCardWidth.tvDp else ROW_POSTER_WIDTH.tvDp

internal fun pictureHeight(width: Dp, wide: Boolean): Dp = if (wide) width * 9 / 16 else width * 3 / 2

// How a row's cards are laid out: at the default text size; as large cards, one to a view; or, at large text in a row
// below the focused one, as smaller pictures alone.
internal enum class CardLayout { Card, Large, Peeking }

// Where a row's pictures stand and how big they are: the first picture's reach in from the content's start and from
// the safe area's end, so its lifted ring stays inside, the room the heading keeps above them for that ring, the gap
// between them, and whether the row shows its captions. A row's placeholders stand where its cards will.
internal class RowPlace(
    val picture: Dp,
    val start: Dp,
    val end: Dp,
    val above: Dp,
    val gutter: Dp,
    val captioned: Boolean,
)

@Composable
internal fun rowPlace(wide: Boolean, layout: CardLayout, shrinkSteps: Int = 0): RowPlace {
    val picture = when (layout) {
        CardLayout.Card -> shownPictureWidth(wide, shrinkSteps)
        CardLayout.Large -> largePictureWidth()
        CardLayout.Peeking -> peekPictureWidth(wide)
    }
    // A row's end takes the picture's lifted ring reach, so a lifted card and its whole ring stay inside the safe area
    // wherever the row rests; its start keeps the content's start, the ring reaching into the margin before it. A
    // large card fills the safe area, so its picture takes the room inside the card instead.
    val reach = if (layout == CardLayout.Card) liftedRingReach(picture, PICTURE_LIFT) else 0
    // The row's top takes that reach under the heading's gap too, so a lifted card's ring never reaches the heading's
    // words. A peeking card never has focus.
    val ringRoom = if (layout == CardLayout.Peeking) 0.dp else liftedRingReach(pictureHeight(picture, wide), PICTURE_LIFT).tvDp
    return RowPlace(
        picture = picture,
        start = (CONTENT_START + startRoom(reach)).tvDp,
        end = (Tokens.sysSpaceInsetX + reach).tvDp,
        above = Tokens.sysSpaceS.tvDp + ringRoom,
        gutter = Tokens.sysSpaceGutter.tvDp,
        captioned = layout != CardLayout.Peeking,
    )
}

// The picture a row's card shows at its start: narrower each step the row's pictures give way to their words, by an
// eighth of its width, to half.
internal const val MOST_SHRINK_STEPS = 3

internal fun shownPictureWidth(wide: Boolean, shrinkSteps: Int): Dp {
    val width = pictureWidth(wide)
    if (shrinkSteps == 0) return width
    return width * (7 - shrinkSteps) / 8
}

// A large card's picture, and the picture of a card peeking in a row below it at large text.
internal fun largePictureWidth(): Dp = Tokens.sysLargeTextPlateWidth.tvDp

internal fun peekPictureWidth(wide: Boolean): Dp =
    if (wide) Tokens.sysLargeTextThumbWidth.tvDp else Tokens.sysLargeTextCardPosterWidth.tvDp

// A card's title takes a third line above the default text size.
@Composable
internal fun captionLines(): Int = if (LocalDensity.current.fontScale > 1f) 3 else 2

// How far a card's caption reaches under its picture, in pixels, with a title of two lines and its year: the row under
// the lead is in full view, and shows its captions, only where this much room is left above the safe area's foot.
@Composable
internal fun fullCaptionReach(): Int {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(density, measurer) {
        val title = measurer.measure("A\nA", OctaveType.cardTitle)
        val year = measurer.measure("A", OctaveType.meta)
        with(density) {
            val titleTop = capTopBelow(Tokens.sysSpaceL.tvDp, OctaveType.cardTitle, title.firstBaseline.roundToInt())
            val yearTop = capTopBelow(Tokens.sysSpaceS.tvDp, OctaveType.meta, year.firstBaseline.roundToInt())
            titleTop + title.lastBaseline.roundToInt() + yearTop + year.lastBaseline.roundToInt()
        }
    }
}

// A card's caption, as the tests and the screen's layout read it.
internal const val CAPTION_TAG = "card-caption"

// How far the ring reaches past a picture.
internal val ringReach = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp

// How far a lifted picture's ring reaches below it, in canvas pixels, for a picture that tall: the place line
// sits that far under the picture, so the ring clears it, and the caption then sits `l` under the picture.
@Composable
internal fun placeGapCanvas(pictureHeight: Dp): Int =
    liftedRingReach(pictureHeight, PICTURE_LIFT)

// A card's picture with its ring.
@Composable
private fun CardPicture(
    card: SampleCard,
    wide: Boolean,
    width: Dp,
    focused: Boolean,
    modifier: Modifier = Modifier,
    showTitle: () -> Boolean,
) {
    Box(modifier) {
        val ring = Modifier.focusLift(focused, PICTURE_LIFT).focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.poster)
        Artwork(card.title, card.art, wide, width, pictureHeight(width, wide), ring, showTitle = showTitle)
    }
}

// A card in a row: the picture, the place line on Continue watching, then its caption. Focus changes only the ring;
// `captioned` is false in the rows below the focused one, which show pictures only.
@Composable
internal fun HomeCard(
    card: SampleCard,
    wide: Boolean,
    shrinkSteps: Int,
    focused: Boolean,
    captioned: () -> Boolean,
    pictureModifier: Modifier = Modifier,
) {
    val shown = shownPictureWidth(wide, shrinkSteps)
    val placeGap = placeGapCanvas(pictureHeight(shown, wide))
    Column(Modifier.width(pictureWidth(wide))) {
        // A shrunk picture's type card keeps its name where it fits, and its first letter where it doesn't.
        CardPicture(card, wide, shown, focused, pictureModifier) { captioned() }
        card.progress?.let { PlaceLine(it.watched, shown, Modifier.padding(top = placeGap.tvDp)) }
        val meta = if (card.progress != null) OctaveType.time else OctaveType.meta
        // The caption sits `l` under the picture: with a place line between, its gap gives back the line's room.
        // A place's line names the episode and the time left; at the card's width that takes two lines whole.
        val gapAbove = if (card.progress != null) Tokens.sysSpaceL - placeGap - Tokens.sysSizeProgress else Tokens.sysSpaceL
        CardCaption(card.title, metaLine(card), captioned, meta, metaLines = if (card.progress != null) 2 else 1, gapAboveCanvas = gapAbove)
    }
}

// A picture's caption: the title and its meta, one line unless `metaLines` says more. The picture sits `l` above
// the title's cap line, so a lifted picture and its ring clear the words; each line's baseline to the next cap line
// is `s`, and the caption ends on its last baseline, so a grid's next row sits `l` under it. Focus changes neither:
// the picture's ring marks it.
@Composable
internal fun CardCaption(
    title: String,
    meta: String,
    showWords: () -> Boolean,
    metaStyle: TextStyle = OctaveType.meta,
    metaLines: Int = 1,
    gapAboveCanvas: Int = Tokens.sysSpaceL,
    // The title's lines; the grid allows two at every size, the rows keep the same room (components.md).
    titleLines: Int = captionLines(),
) {
    Column(
        Modifier
            .graphicsLayer { alpha = if (showWords()) 1f else 0f }
            .fillMaxWidth()
            .clearAndSetSemantics { testTag = CAPTION_TAG },
    ) {
        val titleStyle = OctaveType.cardTitle
        OctaveText(
            title,
            titleStyle,
            Modifier.capLineBelow(gapAboveCanvas.tvDp, titleStyle),
            maxLines = titleLines,
        )
        OctaveText(
            meta,
            metaStyle,
            Modifier.capLineBelow(Tokens.sysSpaceS.tvDp, metaStyle),
            color = OctaveColors.textSecondary,
            maxLines = metaLines,
        )
    }
}

// Large text: the card carries its title's words beside its picture, nothing cut. Its words may take
// `wordsHeight`; a note that would pass it gives way to the hint that holding Select shows it whole.
@Composable
internal fun LargeHomeCard(
    card: SampleCard,
    wide: Boolean,
    focused: Boolean,
    wordsHeight: Dp,
    pictureModifier: Modifier = Modifier,
    showWords: () -> Boolean,
) {
    val width = largePictureWidth()
    // The picture takes what of its lifted ring's reach the margin before the content's start can't, inside the
    // card, so its lifted ring stays inside the safe area the card fills.
    val pictureRoom = startRoom(liftedRingReach(width, PICTURE_LIFT)).tvDp
    Row(
        Modifier.padding(start = pictureRoom),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
    ) {
        Column {
            CardPicture(card, wide, width, focused, pictureModifier) { true }
            card.progress?.let {
                PlaceLine(it.watched, width, Modifier.padding(top = placeGapCanvas(pictureHeight(width, wide)).tvDp))
            }
        }
        LargeCardWords(
            card,
            Modifier
                .weight(1f)
                .heightIn(max = wordsHeight)
                .graphicsLayer { alpha = if (showWords()) 1f else 0f },
        )
    }
}

// A card in a row below the focused one at large text: its picture alone, smaller.
@Composable
internal fun PeekingCard(card: SampleCard, wide: Boolean) {
    val width = peekPictureWidth(wide)
    Artwork(card.title, card.art, wide, width, pictureHeight(width, wide))
}

@Composable
private fun LargeCardWords(card: SampleCard, modifier: Modifier) {
    val gap = with(LocalDensity.current) { Tokens.sysSpaceS.tvDp.roundToPx() }
    val secondary = OctaveColors.textSecondary
    Layout(
        modifier = modifier,
        content = {
            TitleText(card.title, Modifier.clearAndSetSemantics { testTag = "card-title" }, maxLines = Int.MAX_VALUE)
            Column(
                Modifier.clearAndSetSemantics { testTag = "card-facts" },
                verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
            ) {
                TightText(leadLine(card), OctaveType.lead)
                endsAtLine(card)?.let { OctaveText(it, OctaveType.time, color = secondary) }
            }
            OctaveText(card.note.orEmpty(), OctaveType.body, Modifier.clearAndSetSemantics { testTag = "card-note" }, secondary)
            // shortcut: holding Select opens nothing yet, so the hint promises a note no menu shows; add the note to the
            // title menu when it is built.
            OctaveText(
                stringResource(SharedR.string.details_hold_for_description),
                OctaveType.body,
                Modifier.clearAndSetSemantics { testTag = "card-hint" },
                color = secondary,
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Int.MAX_VALUE)
        val (title, facts, note, hint) = measurables.map { it.measure(loose) }
        val above = title.height + gap + facts.height + gap
        // The note whole, or not at all.
        val shown = if (above + note.height <= constraints.maxHeight) note else hint
        val height = (above + shown.height).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            title.place(0, 0)
            facts.place(0, title.height + gap)
            shown.place(0, above)
        }
    }
}
