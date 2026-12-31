package dev.octave.tv.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LOADING_CONTROL_TAG
import dev.octave.tv.LOADING_HEADING_TAG
import dev.octave.tv.LOADING_TITLE_TAG
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.PictureBlock
import dev.octave.tv.PlaceholdersAroundFocus
import dev.octave.tv.WordsBlock
import dev.octave.tv.title.PlayPlace
import dev.octave.tv.title.playButtonHeightWithLine
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.ceil
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// Placeholder widths matching Home's fixed layout (buttons end at y 622, heading at y 660, cards/posters at y 732).
private const val TITLE_BLOCK_WIDTH = 760
private const val PILL_BLOCK_WIDTH = 448
private const val HEADING_BLOCK_WIDTH = 220
private const val ROW_BLOCKS = 6
private const val LINE_SAMPLE = "Hg"

@Composable
internal fun HomeLoading(play: FocusRequester, takesFocus: () -> Boolean) {
    PlaceholdersAroundFocus {
        Box(Modifier.fillMaxSize()) {
            LeadBlocks(play)
            RowBlocks()
        }
    }
    LaunchedEffect(play) { if (takesFocus()) play.requestFocus() }
}

@Composable
private fun LeadBlocks(play: FocusRequester) {
    val railEntry = LocalRailEntry.current
    val control = (if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl).tvDp
    val playHeight = playButtonHeightWithLine()
    val density = LocalDensity.current
    val titleStyle = rememberHomeTitle("Title", HOME_LEAD_ONE_LINE_STEPS, HOME_LEAD_WRAP_STEP).style
    val buttonsTopPx = with(density) { CW_BUTTONS_FOOT.tvDp.roundToPx() - playHeight.roundToPx() }
    val measurer = rememberTextMeasurer()
    val titleHeightPx = remember(titleStyle, density) {
        val lineBox = ceil(with(density) { titleStyle.fontSize.toPx() } * titleStyle.lineHeight.value).toInt()
        minOf(measurer.measure(LINE_SAMPLE, titleStyle).size.height, lineBox)
    }
    val titleTopPx = buttonsTopPx - with(density) { LEAD_TITLE_TO_BUTTONS.tvDp.roundToPx() } - titleHeightPx
    Column(
        Modifier
            .offset { IntOffset(0, titleTopPx) }
            .padding(start = CONTENT_START.tvDp),
    ) {
        LineBlock(titleStyle, TITLE_BLOCK_WIDTH.tvDp, tight = true, tag = LOADING_TITLE_TAG)
    }
    Row(
        Modifier
            .offset { IntOffset(0, buttonsTopPx) }
            .padding(start = CONTENT_START.tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayPlace(
            play,
            PILL_BLOCK_WIDTH,
            playHeight,
            Modifier
                .testTag(LOADING_CONTROL_TAG)
                .focusProperties { left = railEntry ?: FocusRequester.Cancel },
        )
        PictureBlock(control, control, shape = CircleShape, tag = LOADING_CONTROL_TAG)
    }
}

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
        WordsBlock(style, width, modifier = Modifier.offset { IntOffset(0, capTop) }, tag = tag)
    }
}

@Composable
private fun RowBlocks() {
    val large = isLargeText()
    val cardWidth = if (large) peekPictureWidth(wide = false) else CW_CARD_WIDTH.tvDp
    val cardHeight = if (large) pictureHeight(cardWidth, wide = false) else CW_CARD_HEIGHT.tvDp
    val cardGap = if (large) Tokens.sysSpaceGutter.tvDp else CW_CARD_GAP.tvDp
    val nextPosterWidth = if (large) peekPictureWidth(wide = false) else POSTER_CARD_WIDTH.tvDp
    val nextPosterHeight = if (large) pictureHeight(nextPosterWidth, wide = false) else POSTER_CARD_HEIGHT.tvDp
    val nextPosterGap = if (large) Tokens.sysSpaceGutter.tvDp else POSTER_CARD_GAP.tvDp
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        // Continue watching heading at y 660.
        WordsBlock(
            ROW_HEADING,
            HEADING_BLOCK_WIDTH.tvDp,
            modifier = Modifier
                .offset { IntOffset(0, CW_HEADING_TOP.tvDp.roundToPx()) }
                .padding(start = CONTENT_START.tvDp),
            tag = LOADING_HEADING_TAG,
        )
        // Continue watching cards at y 732.
        Row(
            Modifier
                .offset { IntOffset(0, CW_CARDS_TOP.tvDp.roundToPx()) }
                .padding(start = CONTENT_START.tvDp),
            horizontalArrangement = Arrangement.spacedBy(cardGap),
        ) {
            repeat(ROW_BLOCKS) { PictureBlock(cardWidth, cardHeight) }
        }
        // Next row peeking heading at y 968 and poster tops at y 1024.
        if (!large) {
            WordsBlock(
                ROW_HEADING,
                HEADING_BLOCK_WIDTH.tvDp,
                modifier = Modifier
                    .offset { IntOffset(0, CW_NEXT_HEADING_TOP.tvDp.roundToPx()) }
                    .padding(start = CONTENT_START.tvDp),
            )
            Row(
                Modifier
                    .offset { IntOffset(0, CW_NEXT_POSTERS_TOP.tvDp.roundToPx()) }
                    .padding(start = CONTENT_START.tvDp),
                horizontalArrangement = Arrangement.spacedBy(nextPosterGap),
            ) {
                repeat(ROW_BLOCKS) { PictureBlock(nextPosterWidth, nextPosterHeight) }
            }
        }
    }
}
