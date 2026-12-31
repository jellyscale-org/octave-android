package dev.octave.tv.grid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.home.CAPTION_LINES
import dev.octave.tv.home.captionGap
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.min
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// Decision 85: focus never moves anything, and the room above every row and above the grid holds the lifted ring plus
// this ground, in the canvas's own pixels.
internal const val LIFT_GROUND = 16

// The grid layouts: full-picture one-row posters (default text), plated grid (130%+), and one title a line (200%+).
internal enum class GridLayout { FullPicture, Plated, Lines }

// Everything the grid's layout takes, measured from the design's worst case alone so that focus never changes it.
internal data class GridFit(
    val layout: GridLayout,
    val columns: Int,
    val posterWidth: Int,
    val rowHeight: Dp,
    val roomAbove: Dp,
    val plateRoom: Dp,
)

// The text sizes the design's boards draw: four posters a row from 130%, and one title a line from 200%.
private const val FOUR_ACROSS_FROM_SCALE = 1.3f
private const val LINES_FROM_SCALE = 2f
private const val FOUR_ACROSS_COLUMNS = 4

// A poster's height against its width: 2:3, shown whole.
private const val PICTURE_RATIO = 1.5f

// A line with an ascender and a descender, for a role's line box and its descent.
private const val PROBE = "Hg"

// The grid's layout for the screen's height and the device's text size, from the whole library's worst case: the
// tallest caption the design allows and the tallest plate words, so that no title's caption or facts can move the
// grid when focus reaches it. The posters give way, to three quarters of the design's width, before the plate does.
@Composable
internal fun gridFit(height: Dp): GridFit {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val scale = density.fontScale
    val full = Tokens.sysSizePosterWidth
    return remember(scale, height, density.density) {
        if (scale < FOUR_ACROSS_FROM_SCALE) {
            val roomAbove = liftedRingReach(GRID_FULL_POSTER_HEIGHT.tvDp, PICTURE_LIFT) + LIFT_GROUND
            return@remember GridFit(
                layout = GridLayout.FullPicture,
                columns = GRID_FULL_COLUMNS,
                posterWidth = GRID_FULL_POSTER_WIDTH,
                rowHeight = GRID_FULL_POSTER_HEIGHT.tvDp,
                roomAbove = roomAbove.tvDp,
                plateRoom = (GRID_FULL_POSTERS_TOP - roomAbove).tvDp,
            )
        }
        val available = (height.value * 2).roundToInt() - Tokens.sysSpaceInsetY
        // The budget takes the widest poster's ring and caption, so that whatever the posters give way to, their room
        // is kept.
        val widestRoom = liftedRingReach(pictureHeight(full.tvDp, wide = false), PICTURE_LIFT) + LIFT_GROUND
        val caption = captionRoom(scale, pictureHeight(full.tvDp, wide = false))
        val plateNeeds = SORT_PILL_HEIGHT + worstPlateWords(measurer, density)
        val widest = ((available - widestRoom - caption - plateNeeds) / PICTURE_RATIO).toInt()
        if (scale >= LINES_FROM_SCALE || widest < full * 3 / 4) {
            GridFit(
                layout = GridLayout.Lines,
                columns = 1,
                posterWidth = full,
                rowHeight = pictureHeight(full.tvDp, wide = false),
                roomAbove = widestRoom.tvDp,
                plateRoom = 0.dp,
            )
        } else {
            // An even width, so a poster's height is a whole pixel.
            val poster = min(full, widest) / 2 * 2
            val tall = pictureHeight(poster.tvDp, wide = false)
            val row = (poster * PICTURE_RATIO).roundToInt() + captionRoom(scale, tall)
            // The room above a row is the ring round the poster it draws, plus the ground: exactly decision 85's.
            val roomAbove = liftedRingReach(tall, PICTURE_LIFT) + LIFT_GROUND
            GridFit(
                layout = GridLayout.Plated,
                columns = if (scale >= FOUR_ACROSS_FROM_SCALE) FOUR_ACROSS_COLUMNS else Tokens.sysLayoutColumns,
                posterWidth = poster,
                rowHeight = row.tvDp,
                roomAbove = roomAbove.tvDp,
                plateRoom = (available - roomAbove - row).tvDp,
            )
        }
    }
}

// The room a card's caption takes under a picture that tall at this text size, in canvas pixels: the gap to the
// title's cap line, its lines, `s` to the year's, ending on the year's last baseline. A caption is one line, two at
// most, at every size (components.md, Posters, cards and captions), and the room is the worst case, so no title's
// caption moves a row.
internal fun captionRoom(scale: Float, pictureHeight: Dp): Int = (
    captionGap(pictureHeight) +
        (CAPTION_LINES * Tokens.sysTypeCardTitleFontSize * Tokens.sysTypeCardTitleLineHeight * scale).roundToInt() +
        Tokens.sysSpaceS +
        (Tokens.sysTypeMetaFontSize * Tokens.sysTypeMetaLineHeight * scale).roundToInt()
    )

// The plate's words at their tallest, in canvas pixels: the title at the largest step, with the facts on its baseline.
internal fun worstPlateWords(measurer: TextMeasurer, density: Density): Int {
    val cap = density.capHeightCanvas(OctaveType.hero)
    val title = PLATE_WORDS_GAP + cap + density.canvasOf(descent(measurer, OctaveType.hero))
    val facts = PLATE_WORDS_GAP + cap + density.canvasOf(descent(measurer, OctaveType.body))
    return maxOf(title, facts)
}

// How far a role's line box reaches below its last baseline, in the pixels a layout measures.
private fun descent(measurer: TextMeasurer, style: TextStyle): Int {
    val line = measurer.measure(PROBE, style, maxLines = 1)
    return line.size.height - line.lastBaseline.roundToInt()
}

// A value in canvas pixels, from the pixels a layout measured, at any density.
internal fun Density.canvasOf(px: Int): Int = (px * 2f / density).roundToInt()
