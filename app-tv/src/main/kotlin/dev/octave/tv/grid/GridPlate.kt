package dev.octave.tv.grid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import dev.octave.tv.home.Artwork
import dev.octave.tv.home.TypeCard
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.stage.StageForm
import dev.octave.tv.title.stage.StageLoad
import dev.octave.tv.title.stage.StagePicture
import dev.octave.tv.title.stage.rememberStagePicture
import dev.octave.tv.title.stage.stageForm
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.endsOnBaseline
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// The plate above the grid, in canvas pixels from the screen's top: the picture's top at y 54, the words from y 142;
// the picture is 830 by 467 at x 914, its right edge level with the grid's last poster (its right edge at 1744), and the
// grid's own top space puts its first row `m` under the picture's foot (y 545). The screen's content starts at 142, so
// the picture is lifted 88 above it, beside the top bar and clear of it.
private const val PICTURE_TOP = 54
internal const val WORDS_TOP = 142
private const val PICTURE_WIDTH = 830
private const val PICTURE_HEIGHT = 467
private const val POSTER_WIDTH = 311
private const val POSTER_HEIGHT = 467

// The plate's parts, for a test to measure: the picture is 830 by 467 at x 914, y 54, and the words take the
// column from x 96 with the summary at y 142.
internal const val PICTURE_TAG = "plate-picture"
internal const val PLATE_SUMMARY_TAG = "plate-summary"
internal const val PLATE_TITLE_TAG = "plate-title"
internal const val PLATE_FACTS_TAG = "plate-facts"
internal const val PLATE_NOTE_TAG = "plate-note"
internal const val PLATE_WORDS_TAG = "plate-words"

private const val LIFT = WORDS_TOP - PICTURE_TOP

// The plate's height in the screen's content: from its words' top to its picture's foot. The grid's own top space
// puts its first row 24 under that foot.
internal val PLATE_HEIGHT = (PICTURE_HEIGHT - LIFT).tvDp

// The focused title above the grid: its words at the left on the screen's ground, its picture beside them; only a
// poster, the poster whole; neither, its type card. The screen's top takes its title's color. Above the default text
// size the plate takes the height its words need, `noteLines` of its note, and the picture keeps its place.
// Decorative: the focused card names the title, and only the summary line is read.
@Composable
internal fun GridPlate(grid: GridState, resting: SampleTitle, noteLines: Int) {
    val art = SampleArt(poster = resting.poster, wide = resting.wide)
    Box(Modifier.fillMaxWidth()) {
        PlateArtwork(resting, art, ABOVE_THE_PLATE)
        PlateWords(grid, resting, noteLines)
    }
}

// The picture keeps its own size and place whatever height the words take, and adds nothing to the plate's box.
private val ABOVE_THE_PLATE = Modifier.layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val lift = LIFT.tvDp.roundToPx()
    layout(constraints.maxWidth, 0) { placeable.place(constraints.maxWidth - placeable.width, -lift) }
}

// The picture in its place at the right, its top level with the top bar's; only a poster, the poster whole; neither,
// its type card.
@Composable
private fun PlateArtwork(title: SampleTitle, art: SampleArt, modifier: Modifier) {
    val width = PICTURE_WIDTH.tvDp
    val height = PICTURE_HEIGHT.tvDp
    val pixels = with(LocalDensity.current) { width.roundToPx() to height.roundToPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val load = art.wide?.let { rememberStagePicture(it, pixels.first, pixels.second, rtl) } ?: StageLoad.Failed
    val form = stageForm(art, wideFailed = load is StageLoad.Failed)
    Box(
        modifier,
        contentAlignment = Alignment.TopEnd,
    ) {
        when (form) {
            StageForm.Wide -> WidePicture((load as? StageLoad.Shown)?.picture, width, height)
            StageForm.Poster -> Box(Modifier.clearAndSetSemantics { testTag = PICTURE_TAG }) {
                Artwork(title.title, art, wide = false, POSTER_WIDTH.tvDp, POSTER_HEIGHT.tvDp, corner = OctaveCorners.large)
            }
            StageForm.TypeCard -> Box(Modifier.clearAndSetSemantics { testTag = PICTURE_TAG }) {
                TypeCard(title.title, wide = true, width, height, corner = OctaveCorners.large)
            }
        }
    }
}

// The title's wide picture, cropped to cover its place, decoded at the size drawn and held by the screen.
@Composable
private fun WidePicture(picture: StagePicture?, width: Dp, height: Dp) {
    Box(
        Modifier
            .size(width, height)
            .clip(cornerShape(OctaveCorners.large))
            .background(OctaveColors.placeholder)
            .clearAndSetSemantics { testTag = PICTURE_TAG },
    ) {
        if (picture == null) return@Box
        Image(
            remember(picture) { picture.bitmap.asImageBitmap() },
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
        )
    }
}

// The summary line, the title, the facts and the note, at the left of the stage. The title keeps one line, so a long
// title stays within the plate's foot.
@Composable
private fun PlateWords(grid: GridState, resting: SampleTitle, noteLines: Int) {
    Column(
        Modifier
            .padding(start = Tokens.sysSpaceInsetX.tvDp)
            .widthIn(max = PLATE_WORDS_WIDTH.tvDp)
            .semantics { testTag = PLATE_WORDS_TAG },
    ) {
        OctaveText(
            summaryLine(grid),
            OctaveType.meta,
            Modifier
                .endsOnBaseline()
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    testTag = PLATE_SUMMARY_TAG
                },
            OctaveColors.textSecondary,
        )
        PlateTitle(resting.title)
        OctaveText(
            plateFacts(resting, grid.tonight),
            OctaveType.meta,
            Modifier
                .capLineBelow(Tokens.sysSpaceL.tvDp, OctaveType.meta)
                .clearAndSetSemantics { testTag = PLATE_FACTS_TAG },
            OctaveColors.textSecondary,
        )
        resting.note?.let {
            OctaveText(
                it,
                OctaveType.lead,
                Modifier
                    .capLineBelow(Tokens.sysSpaceS.tvDp, OctaveType.lead)
                    .widthIn(max = Tokens.sysSizeNoteMeasure.tvDp)
                    .clearAndSetSemantics { testTag = PLATE_NOTE_TAG },
                OctaveColors.textSecondary,
                maxLines = noteLines,
            )
        }
    }
}

// `s` from the summary's baseline to the title's cap line, then `l` to the facts'. One line, stepped down where
// it is long and cut only past the smallest step. A screen reader reads the whole title in the focused card's name,
// which the plate shows, so the plate's own words are not read again.
@Composable
private fun PlateTitle(title: String) {
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { PLATE_WORDS_WIDTH.tvDp.roundToPx() }
    val hero = OctaveType.hero
    val style = remember(title, width, measurer, hero) { plateTitleStyle(title, hero, measurer, width) }
    TightText(
        title,
        style,
        Modifier
            .capLineBelow(Tokens.sysSpaceS.tvDp, style)
            .clearAndSetSemantics { testTag = PLATE_TITLE_TAG },
        OctaveColors.textDisplay,
        maxLines = 1,
    )
}
