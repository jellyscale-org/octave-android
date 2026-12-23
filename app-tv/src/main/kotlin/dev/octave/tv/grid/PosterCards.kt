package dev.octave.tv.grid

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import dev.octave.tv.home.Artwork
import dev.octave.tv.home.CardCaption
import dev.octave.tv.home.PlaceLine
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.home.placeGapCanvas
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// The poster, with the ring round it while focused; a type card where there is none.
@Composable
private fun Poster(title: SampleTitle, width: Dp, focused: Boolean, showTitle: () -> Boolean) {
    Artwork(
        title.title,
        SampleArt(poster = title.poster),
        wide = false,
        width = width,
        height = pictureHeight(width, wide = false),
        modifier = Modifier.focusLift(focused, PICTURE_LIFT).focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.poster),
        showTitle = showTitle,
    )
}

// A card in the grid: the poster, the viewer's place where they have one, then its caption, whose second line is
// `meta`. `showWords` is false where the words would be cut. Select opens the title's page.
@Composable
internal fun PosterCard(
    title: SampleTitle,
    posterWidth: Int,
    showWords: () -> Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    meta: String = metaLine(title),
    spoken: String = spokenName(title),
    // Whether the card is taking focus over from its placeholder.
    takesOver: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val width = posterWidth.tvDp
    val name = spoken
    Column(
        modifier
            .width(width)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = name }
            .clickable(interactionSource = null, indication = null, onClick = onSelect),
    ) {
        Poster(title, width, focused || takesOver, showWords)
        // The caption sits `l` under the picture; with a place line between, its gap gives back the line's room.
        val place = title.place?.takeIf { WATCH_CONTROLS_OFFERED }?.watched
        val placeGap = placeGapCanvas(pictureHeight(width, wide = false))
        place?.let { PlaceLine(it, width, Modifier.padding(top = placeGap.tvDp)) }
        val gapAbove = if (place != null) Tokens.sysSpaceL - placeGap - Tokens.sysSizeProgress else Tokens.sysSpaceL
        CardCaption(title.title, meta, showWords, OctaveType.meta, 1, gapAbove, titleLines = CAPTION_LINES)
    }
}

// At the largest text one title a line: its poster, and its title and facts beside it, nothing cut. A title with no
// picture shows only its initial there.
@Composable
internal fun LineCard(
    title: SampleTitle,
    posterWidth: Int,
    showWords: () -> Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    takesOver: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val width = posterWidth.tvDp
    val name = spokenName(title)
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = name }
            .clickable(interactionSource = null, indication = null, onClick = onSelect),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
    ) {
        Poster(title, width, focused || takesOver, showWords)
        Column(
            Modifier
                .weight(1f)
                .graphicsLayer { alpha = if (showWords()) 1f else 0f },
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
        ) {
            OctaveText(title.title, OctaveType.subheading, Modifier.clearAndSetSemantics { testTag = "card-title" })
            OctaveText(
                plateFacts(title),
                OctaveType.lead,
                Modifier.clearAndSetSemantics { testTag = "card-facts" },
                color = OctaveColors.textSecondary,
            )
        }
    }
}
