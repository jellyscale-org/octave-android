package dev.octave.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import dev.octave.tv.CONTENT_START
import dev.octave.tv.CaptionBlocks
import dev.octave.tv.LOADING_CONTROL_TAG
import dev.octave.tv.LOADING_HEADING_TAG
import dev.octave.tv.LOADING_TITLE_TAG
import dev.octave.tv.PictureBlock
import dev.octave.tv.Placeholders
import dev.octave.tv.WordsBlock
import dev.octave.tv.grid.canvasOf
import dev.octave.tv.title.STAGE_WORDS_WIDTH
import dev.octave.tv.title.endingAt
import dev.octave.tv.title.playButtonHeight
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// The lead's blocks, in canvas pixels: as wide as the boards draw its title, its facts and its episode line, its Play
// pill and its Details, and as tall as the lead's rows of words sit.
private const val TITLE_BLOCK_WIDTH = 760
private const val FACTS_BLOCK_WIDTH = 208
private const val EPISODE_BLOCK_WIDTH = 560
private const val NOTE_BLOCK_WIDTH = 700
private const val PILL_BLOCK_WIDTH = 420

// The first row's heading, as the boards draw it under the lead: 220 px from the safe area's edge.
private const val HEADING_BLOCK_WIDTH = 220

// How many posters a row's placeholders draw: as many as the screen shows before the edge cuts the row.
private const val ROW_BLOCKS = 8

// The note's lines the lead draws at the default text size, which the placeholders reserve: from 130% the note shows
// whole, and no placeholder can know how many lines a title's note takes.
// shortcut: a lead with no note or episode line lands its title lower than its placeholders drew it, and one with a
// longer note higher; the lead's foot, and so the row under it, is the same either way.
private const val NOTE_LINES = 2

// Home before its rows come: the band, the lead's words and buttons where the lead draws them, then the first row's
// heading and its posters, so that nothing moves when the rows arrive.
// shortcut: the lead's stage and a row of posters are the shapes the first release draws, with a title leading them;
// a Home with nothing to continue puts its message where the lead goes, and Continue watching draws wide cards, so
// those two Homes still move when their rows arrive, until the first release's lead lands.
@Composable
internal fun HomeLoading(loading: Boolean) {
    Placeholders(loading, Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(bandHeight().tvDp))
        LeadBlocks()
        RowBlocks()
    }
}

// The lead's title, facts, episode line, note, Play and Details, at the foot of the stage they will take, so the first
// row's heading stands where it will. The stage is as tall as the lead's own rule makes it: the least by design, or
// the words it holds with a foot either side.
@Composable
private fun LeadBlocks() {
    val gaps = leadGaps()
    val least = leadStageLeast()
    val foot = Tokens.sysSpaceL
    val words = leadPlace(least, STAGE_WORDS_WIDTH).words
    var stack by remember { mutableIntStateOf(0) }
    val height = maxOf(least, stack + 2 * foot)
    val density = LocalDensity.current
    val scale = density.fontScale
    val control = (if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl).tvDp
    Box(Modifier.fillMaxWidth().height(height.tvDp)) {
        Column(
            Modifier
                .endingAt(height - foot)
                .padding(start = CONTENT_START.tvDp)
                .widthIn(max = words.tvDp)
                .onSizeChanged { stack = with(density) { canvasOf(it.height) } },
        ) {
            WordsBlock(OctaveType.display, TITLE_BLOCK_WIDTH.tvDp, tag = LOADING_TITLE_TAG)
            WordsBlock(OctaveType.meta, FACTS_BLOCK_WIDTH.tvDp, gap = gaps.title)
            WordsBlock(OctaveType.body, EPISODE_BLOCK_WIDTH.tvDp, gap = gaps.lines)
            WordsBlock(OctaveType.body, NOTE_BLOCK_WIDTH.tvDp, gap = gaps.lines, lines = NOTE_LINES)
            Row(
                Modifier.padding(top = gaps.actions),
                horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp),
            ) {
                PictureBlock(
                    PILL_BLOCK_WIDTH.tvDp,
                    playButtonHeight(scale).tvDp,
                    shape = RoundedCornerShape(percent = 50),
                    tag = LOADING_CONTROL_TAG,
                )
                PictureBlock(control, control, shape = CircleShape, tag = LOADING_CONTROL_TAG)
            }
        }
    }
}

// The first row's heading and its posters, cut at the screen's edge as the row's cards will be, in the layout the row
// takes while the lead has focus: a card with its captions, and the pictures alone from 130% text. Its heading sits a
// section's gap under the lead's words, less the `l` they already end above the stage's foot.
@Composable
private fun RowBlocks() {
    val place = rowPlace(wide = false, if (isLargeText()) CardLayout.Peeking else CardLayout.Card)
    Column(Modifier.fillMaxWidth()) {
        WordsBlock(
            OctaveType.subheading,
            HEADING_BLOCK_WIDTH.tvDp,
            gap = sectionGap() - Tokens.sysSpaceL.tvDp,
            modifier = Modifier.padding(start = CONTENT_START.tvDp),
            tag = LOADING_HEADING_TAG,
        )
        Row(
            Modifier.fillMaxWidth().padding(start = place.start, top = place.above),
            horizontalArrangement = Arrangement.spacedBy(place.gutter),
        ) {
            repeat(ROW_BLOCKS) {
                Column {
                    PictureBlock(place.picture, pictureHeight(place.picture, wide = false))
                    if (place.captioned) CaptionBlocks()
                }
            }
        }
    }
}

