package dev.octave.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.MarkedMetaText
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.startRoom
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.TitleText
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Home's card sizes at the default text size: Continue watching uses 352x198 wide cards; poster rows use 240x360.
internal fun homeCardWidth(wide: Boolean): Dp = if (wide) CW_CARD_WIDTH.tvDp else POSTER_CARD_WIDTH.tvDp

internal fun homeCardHeight(wide: Boolean): Dp = if (wide) CW_CARD_HEIGHT.tvDp else POSTER_CARD_HEIGHT.tvDp

internal fun homeCardGap(wide: Boolean): Dp = if (wide) CW_CARD_GAP.tvDp else POSTER_CARD_GAP.tvDp

// Used by Films/Shows poster grids (`grid/PosterCards.kt`).
internal fun pictureHeight(width: Dp, wide: Boolean): Dp = if (wide) width * 9 / 16 else width * 3 / 2

// How a row's cards are laid out: picture-only cards below 130% text; large cards (one per view) or peeking pictures
// from 130% text.
internal enum class CardLayout { Card, Large, Peeking }

internal class RowPlace(
    val pictureWidth: Dp,
    val pictureHeight: Dp,
    val start: Dp,
    val end: Dp,
    val above: Dp,
    val gutter: Dp,
)

@Composable
internal fun rowPlace(wide: Boolean, layout: CardLayout): RowPlace {
    val width = when (layout) {
        CardLayout.Card -> homeCardWidth(wide)
        CardLayout.Large -> largePictureWidth()
        CardLayout.Peeking -> peekPictureWidth(wide)
    }
    val height = when (layout) {
        CardLayout.Card -> homeCardHeight(wide)
        else -> pictureHeight(width, wide)
    }
    val reach = if (layout == CardLayout.Card) liftedRingReach(width, PICTURE_LIFT) else 0
    val ringRoom = if (layout == CardLayout.Peeking) 0.dp else liftedRingReach(height, PICTURE_LIFT).tvDp
    return RowPlace(
        pictureWidth = width,
        pictureHeight = height,
        start = (CONTENT_START + startRoom(reach)).tvDp,
        end = (Tokens.sysSpaceInsetX + reach).tvDp,
        above = Tokens.sysSpaceS.tvDp + ringRoom,
        gutter = if (layout == CardLayout.Card) homeCardGap(wide) else Tokens.sysSpaceGutter.tvDp,
    )
}

internal fun largePictureWidth(): Dp = Tokens.sysLargeTextPlateWidth.tvDp

internal fun peekPictureWidth(wide: Boolean): Dp =
    if (wide) Tokens.sysLargeTextThumbWidth.tvDp else Tokens.sysLargeTextCardPosterWidth.tvDp

// A caption's title is one line, two at most (used by Films/Shows grids until they move to full-picture).
internal const val CAPTION_LINES = 2
internal const val CAPTION_TAG = "card-caption"

internal fun captionGap(pictureHeight: Dp): Int = liftedRingReach(pictureHeight, PICTURE_LIFT) + Tokens.sysSpaceXs

internal val ringReach = FOCUS_RING_REACH.tvDp

// Horizontal fade zone that keeps scrolled row pictures clear of the closed side menu icons (x 20..92).
private const val MENU_FADE_GONE_X = 100
private const val MENU_FADE_WHOLE_X = 120

// Fades an unfocused card's picture out between x 120 (whole) and x 100 (gone), mirrored for RTL, without touching
// the focused card's focus ring (which lives outside this modifier). Uses a plain float holder updated in `onPlaced`
// so scrolling never recomposes, and allocates no layer for cards wholly inside the content area.
private fun Modifier.fadePastSideMenu(
    enabled: Boolean,
    rtl: Boolean,
    gonePx: Float,
    wholePx: Float,
    bounds: FloatArray,
): Modifier {
    if (!enabled) return this
    return this
        .onPlaced { coords ->
            bounds[0] = coords.positionInRoot().x
            bounds[1] = coords.findRootCoordinates().size.width.toFloat()
        }
        .drawWithContent {
            val left = bounds[0]
            val rootWidth = bounds[1]
            if (rootWidth <= 0f) {
                drawContent()
                return@drawWithContent
            }
            val right = left + size.width
            if (!rtl) {
                if (left >= wholePx) {
                    drawContent()
                    return@drawWithContent
                }
                if (right <= gonePx) return@drawWithContent
                val startLocal = gonePx - left
                val endLocal = wholePx - left
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint())
                    drawContent()
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Transparent, Color.Black),
                            start = Offset(startLocal, 0f),
                            end = Offset(endLocal, 0f),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                    canvas.restore()
                }
            } else {
                val rtlWhole = rootWidth - wholePx
                val rtlGone = rootWidth - gonePx
                if (right <= rtlWhole) {
                    drawContent()
                    return@drawWithContent
                }
                if (left >= rtlGone) return@drawWithContent
                val startLocal = rtlWhole - left
                val endLocal = rtlGone - left
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint())
                    drawContent()
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color.Black, Color.Transparent),
                            start = Offset(startLocal, 0f),
                            end = Offset(endLocal, 0f),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                    canvas.restore()
                }
            }
        }
}

// A card's picture with its focus ring and lift. The horizontal side-menu fade sits inside the ring so an unfocused
// card picture fades clear of the menu icons while the focused card's ring is never faded.
@Composable
private fun CardPicture(
    card: SampleCard,
    wide: Boolean,
    width: Dp,
    height: Dp,
    focused: Boolean,
    modifier: Modifier = Modifier,
    fadeAtSideMenu: Boolean = false,
    showTitle: () -> Boolean,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val (gonePx, wholePx) = with(density) { MENU_FADE_GONE_X.tvDp.toPx() to MENU_FADE_WHOLE_X.tvDp.toPx() }
    val bounds = remember { FloatArray(2) }
    val ring = Modifier.focusLift(focused, PICTURE_LIFT).focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.poster)
    val pictureModifier = ring.fadePastSideMenu(
        enabled = fadeAtSideMenu && !focused,
        rtl = rtl,
        gonePx = gonePx,
        wholePx = wholePx,
        bounds = bounds,
    )
    Box(modifier) {
        val place = card.progress?.watched
        Artwork(
            card.title,
            card.art,
            wide,
            width,
            height,
            pictureModifier,
            showTitle = showTitle,
            place = place,
            focused = focused,
        )
    }
}

// Home's picture-only card (no caption below; the big title above names the focused card).
@Composable
internal fun HomeCard(
    card: SampleCard,
    wide: Boolean,
    focused: Boolean,
    pictureModifier: Modifier = Modifier,
) {
    CardPicture(
        card = card,
        wide = wide,
        width = homeCardWidth(wide),
        height = homeCardHeight(wide),
        focused = focused,
        modifier = pictureModifier,
        fadeAtSideMenu = true,
        showTitle = { true },
    )
}

// A picture's caption, kept for Films and Shows grids (`grid/PosterCards.kt`).
@Composable
internal fun CardCaption(
    title: String,
    meta: String,
    pictureHeight: Dp,
    showWords: () -> Boolean,
    metaStyle: TextStyle = OctaveType.meta,
    metaLines: Int = 1,
    metaMarkId: String? = null,
    metaWidthPx: Int = 0,
    metaKnownMaxLines: Int = metaLines,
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
            Modifier.capLineBelow(captionGap(pictureHeight).tvDp, titleStyle),
            maxLines = CAPTION_LINES,
        )
        if (metaMarkId != null && meta.isNotEmpty()) {
            MarkedMetaText(
                markId = metaMarkId,
                base = meta,
                style = metaStyle,
                color = OctaveColors.textSecondary,
                maxWidthPx = metaWidthPx,
                modifier = Modifier.capLineBelow(Tokens.sysSpaceS.tvDp, metaStyle),
                knownMaxLines = metaKnownMaxLines,
            )
        } else {
            OctaveText(
                meta,
                metaStyle,
                Modifier.capLineBelow(Tokens.sysSpaceS.tvDp, metaStyle),
                color = OctaveColors.textSecondary,
                maxLines = metaLines,
            )
        }
    }
}

// Large text (130%+): the card carries its title's words beside its picture, nothing cut.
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
    val height = pictureHeight(width, wide)
    val pictureRoom = startRoom(liftedRingReach(width, PICTURE_LIFT)).tvDp
    Row(
        Modifier.padding(start = pictureRoom),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
    ) {
        CardPicture(card, wide, width, height, focused, pictureModifier) { true }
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
        val shown = if (above + note.height <= constraints.maxHeight) note else hint
        val height = (above + shown.height).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            title.place(0, 0)
            facts.place(0, title.height + gap)
            shown.place(0, above)
        }
    }
}
