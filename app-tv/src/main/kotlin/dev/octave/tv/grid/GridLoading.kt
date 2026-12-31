package dev.octave.tv.grid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import dev.octave.tv.CONTENT_START
import dev.octave.tv.CaptionBlocks
import dev.octave.tv.FocusPlace
import dev.octave.tv.LOADING_PICTURE_TAG
import dev.octave.tv.LOADING_SORT_TAG
import dev.octave.tv.LocalBlocksDrawn
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.PictureBlock
import dev.octave.tv.PlaceholdersAroundFocus
import dev.octave.tv.WordsBlock
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.placeholderTone
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Two rows of posters fill the screen under the plate at the default text size.
private const val POSTER_ROWS = 2

// As wide as a line's words are drawn beside its poster at the largest text size.
private const val LINE_WORDS_WIDTH = 560

// A count of titles, for measuring the line it takes.
private const val COUNT_SAMPLE = "10"

// The grid before its titles come: the sort line, then posters' places under the room the plate takes, so that no
// poster moves when the titles arrive. The plate holds its room whether or not a title is in it, so only the sort
// line shows. At the largest text one title a line, with its words beside its poster, as the grid draws it. The first
// poster's place, `first`, takes focus at once where `takesFocus` says so.
@Composable
internal fun GridLoading(first: FocusRequester, takesFocus: () -> Boolean) {
    val large = isLargeText()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fit = gridFit(if (large) maxHeight - Tokens.sysSpaceInsetY.tvDp else maxHeight)
        val fullPicture = fit.layout == GridLayout.FullPicture
        val place = gridRowPlace(fit.posterWidth, fit.columns, fullPicture = fullPicture)
        val poster = fit.posterWidth.tvDp
        val topPad = if (fullPicture) Modifier else Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp)
        PlaceholdersAroundFocus {
            val plated = fit.layout == GridLayout.Plated || fullPicture
            if (plated) SortPillRoom(fit.plateRoom, topPad, pillTopInset = fullPicture)
            Spacer(Modifier.height(fit.roomAbove))
            // One title a line: the sort line heads the list.
            if (!plated) SortPillRoom(sortLineHeight(), topPad.padding(bottom = fit.roomAbove))
            Column(Modifier.fillMaxWidth().padding(start = place.start)) {
                repeat(POSTER_ROWS) { row ->
                    if (row > 0) Box(Modifier.height(fit.roomAbove))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(place.gutter),
                    ) {
                        repeat(fit.columns) { column ->
                            val focus = first.takeIf { row == 0 && column == 0 }
                            if (fit.layout == GridLayout.Lines) {
                                LineBlocks(poster, focus)
                            } else {
                                PosterBlocks(poster, focus, withCaption = !fullPicture)
                            }
                        }
                    }
                }
            }
        }
        LaunchedEffect(first) { if (takesFocus()) first.requestFocus() }
    }
}

// A poster's place: with `focus`, the one that takes it, with the ring the poster will have.
@Composable
private fun PosterPlace(width: Dp, focus: FocusRequester?) {
    val height = pictureHeight(width, wide = false)
    if (focus == null) return PictureBlock(width, height)
    val railEntry = LocalRailEntry.current
    FocusPlace(
        focus,
        name = sharedWords(SharedR.string.state_loading),
        tone = placeholderTone(),
        corner = OctaveCorners.poster,
        lift = PICTURE_LIFT,
        modifier = Modifier
            .size(width, height)
            .testTag(LOADING_PICTURE_TAG)
            .focusProperties { left = railEntry ?: FocusRequester.Cancel },
    )
}

// A poster's place with its caption under it, as a card draws one.
@Composable
private fun PosterBlocks(poster: Dp, focus: FocusRequester?, withCaption: Boolean = true) {
    Column {
        PosterPlace(poster, focus)
        if (withCaption) CaptionBlocks(pictureHeight(poster, wide = false))
    }
}

// A title's place at the largest text size: its poster, and its words beside it under the title and facts.
@Composable
private fun RowScope.LineBlocks(poster: Dp, focus: FocusRequester?) {
    PosterPlace(poster, focus)
    Column(
        Modifier
            .weight(1f)
            .padding(start = Tokens.sysSpaceGutter.tvDp),
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        WordsBlock(OctaveType.subheading, LINE_WORDS_WIDTH.tvDp)
        WordsBlock(OctaveType.lead, LINE_WORDS_WIDTH.tvDp / 2)
    }
}

// The sort line is as tall as its pill, or as its count of titles where large text makes that taller.
@Composable
private fun sortLineHeight(): Dp {
    val count = rememberTextMeasurer().measure(COUNT_SAMPLE, OctaveType.meta).size.height
    return maxOf(SORT_PILL_HEIGHT.tvDp, with(LocalDensity.current) { count.toDp() })
}

// The sort line above the grid, in the `room` it takes, with the plate's where there is one: the order the grid opens
// in, before there is anything to sort, as the pill that will open its list.
@Composable
private fun SortPillRoom(room: Dp, modifier: Modifier = Modifier, pillTopInset: Boolean = false) {
    Box(modifier.height(room)) {
        if (!LocalBlocksDrawn.current) return@Box
        Row(
            Modifier
                .then(if (pillTopInset) Modifier.padding(top = Tokens.sysSpaceInsetY.tvDp) else Modifier)
                .height(sortLineHeight())
                .padding(start = CONTENT_START.tvDp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .height(SORT_PILL_HEIGHT.tvDp)
                    .semantics { testTag = LOADING_SORT_TAG }
                    .then(Modifier.SortPillLook()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SortPillWords(stringResource(Sort.TitleAscending.words))
            }
        }
    }
}
