package dev.octave.tv.grid

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import dev.octave.tv.home.Artwork
import dev.octave.tv.home.CardCaption
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.rememberFrozenPictureMark
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.WatchedMenuItem
import dev.octave.tv.title.holdSelectWatchedMenu
import dev.octave.tv.withPictureMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The poster, with the ring round it while focused; a type card where there is none.
@Composable
internal fun Poster(title: SampleTitle, width: Dp, focused: Boolean, place: Float? = null, showTitle: () -> Boolean) {
    Artwork(
        title.title,
        SampleArt(poster = title.poster),
        wide = false,
        width = width,
        height = pictureHeight(width, wide = false),
        modifier = Modifier.focusLift(focused, PICTURE_LIFT).focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.poster),
        showTitle = showTitle,
        place = place,
    )
}

// A card in the grid: the poster, with the viewer's place on it where they have one, then its caption, whose second
// line is `meta`. `showWords` is false where the words would be cut. Select opens the title's page.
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
    showCaption: Boolean = true,
    suppressFocusRing: Boolean = false,
    watchedState: Boolean? = null,
    onHoldWatched: ((WatchedMenuItem, openedByHold: Boolean) -> Unit)? = null,
    metaMarkId: String? = null,
    metaKnownMaxLines: Int = 1,
) {
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val width = posterWidth.tvDp
    val name = spoken
    val hasWatchedMenu = title is SampleTitle.Film && onHoldWatched != null
    val isWatched = watchedState ?: title.watched
    val actionLabel = if (hasWatchedMenu) {
        stringResource(if (isWatched) SharedR.string.action_mark_not_watched else SharedR.string.action_mark_watched)
    } else {
        ""
    }
    Column(
        modifier
            .width(width)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .onFocusChanged { focused = it.isFocused }
            .holdSelectWatchedMenu(
                enabled = hasWatchedMenu,
                boundsProvider = { bounds },
                onShortPress = onSelect,
                onHold = { rect ->
                    onHoldWatched!!(WatchedMenuItem(title.id, actionLabel, isWatched, rect), true)
                },
            )
            .semantics {
                contentDescription = name
                if (hasWatchedMenu) {
                    customActions = listOf(
                        CustomAccessibilityAction(actionLabel) {
                            onHoldWatched!!(WatchedMenuItem(title.id, actionLabel, isWatched, bounds), false)
                            true
                        },
                    )
                }
            }
            .clickable(interactionSource = null, indication = null, onClick = onSelect),
    ) {
        val place = title.place?.takeIf { WATCH_CONTROLS_OFFERED }?.watched
        val ringShown = (focused && !suppressFocusRing) || takesOver
        val metaWidthPx = with(LocalDensity.current) { width.roundToPx() }
        Poster(title, width, ringShown, place, showTitle = if (showCaption) showWords else { { true } })
        if (showCaption) {
            CardCaption(
                title.title,
                meta,
                pictureHeight(width, wide = false),
                showWords,
                metaMarkId = metaMarkId,
                metaWidthPx = metaWidthPx,
                metaKnownMaxLines = metaKnownMaxLines,
            )
        }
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
        Poster(title, width, focused || takesOver, showTitle = showWords)
        Column(
            Modifier
                .weight(1f)
                .graphicsLayer { alpha = if (showWords()) 1f else 0f },
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
        ) {
            OctaveText(title.title, OctaveType.subheading, Modifier.clearAndSetSemantics { testTag = "card-title" })
            val baseFacts = plateFacts(title)
            val markId = if (title is SampleTitle.Film && baseFacts.isNotEmpty()) title.id else null
            val shownMark = rememberFrozenPictureMark(markId)
            OctaveText(
                withPictureMark(baseFacts, shownMark),
                OctaveType.lead,
                Modifier.clearAndSetSemantics { testTag = "card-facts" },
                color = OctaveColors.textSecondary,
            )
        }
    }
}
