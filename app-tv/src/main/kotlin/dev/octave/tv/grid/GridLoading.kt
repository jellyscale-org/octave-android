package dev.octave.tv.grid

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import dev.octave.tv.CONTENT_START
import dev.octave.tv.CaptionBlocks
import dev.octave.tv.LOADING_SORT_TAG
import dev.octave.tv.PictureBlock
import dev.octave.tv.Placeholders
import dev.octave.tv.WordsBlock
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// Two rows of posters fill the screen under the plate at the default text size.
private const val POSTER_ROWS = 2

// As wide as a line's words are drawn beside its poster at the largest text size.
private const val LINE_WORDS_WIDTH = 560

// The grid before its titles come: the sort line, then posters' places under the room the plate takes, so that no
// poster moves when the titles arrive. The plate holds its room whether or not a title is in it, so only the sort
// line shows. At the largest text one title a line, with its words beside its poster, as the grid draws it.
@Composable
internal fun GridLoading(loading: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fit = gridFit(maxHeight)
        val place = gridRowPlace(fit.posterWidth, fit.columns)
        val poster = fit.posterWidth.tvDp
        Placeholders(loading, Modifier.fillMaxSize()) {
            if (fit.layout == GridLayout.Plated) SortPillRoom(fit.plateRoom)
            Column(Modifier.fillMaxWidth().padding(top = fit.roomAbove, start = place.start)) {
                repeat(POSTER_ROWS) { row ->
                    if (row > 0) Box(Modifier.height(fit.roomAbove))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(place.gutter),
                    ) {
                        repeat(fit.columns) {
                            if (fit.layout == GridLayout.Lines) LineBlocks(poster) else PosterBlocks(poster)
                        }
                    }
                }
            }
        }
    }
}

// A poster's place with its caption under it, as a card draws one.
@Composable
private fun PosterBlocks(poster: Dp) {
    Column {
        PictureBlock(poster, pictureHeight(poster, wide = false))
        CaptionBlocks()
    }
}

// A title's place at the largest text size: its poster, and its words beside it under the title and facts.
@Composable
private fun RowScope.LineBlocks(poster: Dp) {
    PictureBlock(poster, pictureHeight(poster, wide = false))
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

// The sort line above the grid, in the room the plate and the line take: the order the grid opens in, before there is
// anything to sort, as the pill that will open its list.
@Composable
private fun SortPillRoom(plateRoom: Dp) {
    Box(Modifier.height(plateRoom)) {
        Row(Modifier.padding(start = CONTENT_START.tvDp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .height(SORT_PILL_HEIGHT.tvDp)
                    .semantics { testTag = LOADING_SORT_TAG }
                    .then(Modifier.SortPillLook()),
            ) {
                SortPillWords(stringResource(Sort.TitleAscending.words))
            }
        }
    }
}
