package dev.octave.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import dev.octave.tv.CONTENT_START
import dev.octave.tv.CaptionBlocks
import dev.octave.tv.LOADING_CONTROL_TAG
import dev.octave.tv.LOADING_HEADING_TAG
import dev.octave.tv.LOADING_TITLE_TAG
import dev.octave.tv.PictureBlock
import dev.octave.tv.Placeholders
import dev.octave.tv.WordsBlock
import dev.octave.tv.title.TITLE_TO_FACTS
import dev.octave.tv.title.playButtonHeightWithLine
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import dev.octave.tv.title.PlayPlace
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.octave.tv.title.rememberStageTitle
import dev.octave.tv.ui.theme.capHeightCanvas
import kotlin.math.ceil
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// The lead's blocks, in canvas pixels: as wide as the boards draw its title, its facts and its Play.
private const val TITLE_BLOCK_WIDTH = 760
private const val FACTS_BLOCK_WIDTH = 200
private const val PILL_BLOCK_WIDTH = 448

// A title short enough for one line, and a line's sample words, for measuring the lines the lead's words will take.
private const val ONE_LINE_TITLE = "Title"
private const val LINE_SAMPLE = "Hg"

// The first row's heading, as the boards draw it under the lead.
private const val HEADING_BLOCK_WIDTH = 220

// How many posters a row's placeholders draw: as many as the screen shows before the edge cuts the row.
private const val ROW_BLOCKS = 8

// Home before its rows and its lead come: the lead's words and buttons where the lead draws them, then the first row's
// heading and its posters, so that nothing moves when they arrive. While `choosingLead`, its rows have come and its
// lead's pages are still to answer: Play's place takes focus, as a title page's does, where `takesFocus` says so.
@Composable
internal fun HomeLoading(loading: Boolean, choosingLead: Boolean = false, takesFocus: () -> Boolean = { false }) {
    Placeholders(loading, Modifier.fillMaxSize()) {
        LeadBlocks(choosingLead, takesFocus)
        RowBlocks()
    }
}

// The lead's title, facts, Play and Details, each line in the box its words will take.
@Composable
private fun LeadBlocks(choosingLead: Boolean, takesFocus: () -> Boolean) {
    val control = (if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl).tvDp
    val title = rememberStageTitle(ONE_LINE_TITLE, grows = isLargeText()).style
    Column(Modifier.padding(start = CONTENT_START.tvDp, top = leadTop().tvDp)) {
        LineBlock(title, TITLE_BLOCK_WIDTH.tvDp, tight = true, tag = LOADING_TITLE_TAG)
        LineBlock(OctaveType.meta, FACTS_BLOCK_WIDTH.tvDp, tight = false, Modifier.padding(top = TITLE_TO_FACTS.tvDp))
        Row(
            Modifier.padding(top = FACTS_TO_BUTTONS.tvDp),
            horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Play with its line under it, as a film's running time or a show's first episode gives it.
            val playHeight = playButtonHeightWithLine()
            if (choosingLead) {
                LeadPlayPlace(playHeight, takesFocus)
            } else {
                PictureBlock(
                    PILL_BLOCK_WIDTH.tvDp,
                    playHeight,
                    shape = RoundedCornerShape(percent = 50),
                    tag = LOADING_CONTROL_TAG,
                )
            }
            PictureBlock(control, control, shape = CircleShape, tag = LOADING_CONTROL_TAG)
        }
    }
}

// Play's place, with the ring once it takes focus; Select there does nothing.
@Composable
private fun LeadPlayPlace(height: Dp, takesFocus: () -> Boolean) {
    val play = remember { FocusRequester() }
    PlayPlace(play, PILL_BLOCK_WIDTH, height, Modifier.testTag(LOADING_CONTROL_TAG))
    LaunchedEffect(play) { if (takesFocus()) play.requestFocus() }
}

// A line of words still to come, in the box the line will take: its block where the words' ink will stand, from
// their cap line to their baseline. `tight` is a title's line, its box held to its line height and the words centered
// in it, as `TightText` sets them.
@Composable
private fun LineBlock(style: TextStyle, width: Dp, tight: Boolean, modifier: Modifier = Modifier, tag: String? = null) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val (box, capTop) = remember(style, tight, density) {
        val line = measurer.measure(LINE_SAMPLE, style)
        val lineBox = ceil(with(density) { style.fontSize.toPx() } * style.lineHeight.value).toInt()
        val height = if (tight) minOf(line.size.height, lineBox) else line.size.height
        val inkTop = (height - line.size.height) / 2 + line.firstBaseline.roundToInt() -
            density.capHeightCanvas(style) * with(density) { 1.tvDp.toPx() }
        height to inkTop.roundToInt()
    }
    Box(modifier.height(with(density) { box.toDp() })) {
        // A line held tighter than its words can have its cap line above the box's top.
        WordsBlock(style, width, modifier = Modifier.offset { IntOffset(0, capTop) }, tag = tag)
    }
}

// The first row's heading and its posters, cut at the screen's edge as the row's cards will be, in the layout the row
// takes while the lead has focus: a card with its captions where a full caption ends inside the safe area, as the row
// shows them, and the pictures alone otherwise. Its heading sits a section's gap under the lead's buttons.
@Composable
private fun RowBlocks() {
    val place = rowPlace(wide = false, if (isLargeText()) CardLayout.Peeking else CardLayout.Card)
    val density = LocalDensity.current
    val reach = with(density) { pictureHeight(place.picture, wide = false).roundToPx() } + fullCaptionReach()
    val safe = with(density) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    var fits by remember { mutableStateOf(false) }
    val captioned = place.captioned && fits
    Column(Modifier.fillMaxWidth()) {
        WordsBlock(
            ROW_HEADING,
            HEADING_BLOCK_WIDTH.tvDp,
            gap = sectionGap(),
            modifier = Modifier.padding(start = CONTENT_START.tvDp),
            tag = LOADING_HEADING_TAG,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = place.start, top = place.above)
                .onGloballyPositioned { posters ->
                    val foot = posters.findRootCoordinates().size.height - safe
                    fits = posters.positionInRoot().y + reach <= foot
                },
            horizontalArrangement = Arrangement.spacedBy(place.gutter),
        ) {
            repeat(ROW_BLOCKS) {
                Column {
                    PictureBlock(place.picture, pictureHeight(place.picture, wide = false))
                    if (captioned) CaptionBlocks()
                }
            }
        }
    }
}
