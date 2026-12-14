package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.CONTENT_START
import dev.octave.tv.title.stage.STAGE_HEIGHT
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max
import dev.octave.design.OctaveTokensTvDark as Tokens

// The words on Home's stage, in canvas pixels: at most 1,040 wide from the left safe edge, growing upward from their
// foot; the title in lines of at most the words' column, so a stage title set at 128 stays on one line where it can.
// At 200% the words may run wider, and a poster's place gives way.
internal const val STAGE_WORDS_WIDTH = 1040
internal const val LARGEST_WORDS_WIDTH = 1416
internal const val LARGEST_TEXT = 2f

// At 200% a note may run wider than the words' column.
internal const val LARGEST_NOTE_WIDTH = 1300

private const val STAGE_WIDTH_HALF = 960f

// A poster's place keeps `gutter` between it and the words' column.
private const val POSTER_GAP = 48

// Where the words and a lone poster's place meet, in canvas pixels: the column the words may take and the 2:3 place
// left for a poster. The place is worked out from the stage's height by design, so a grown stage never widens the
// column back: the poster keeps the size the design gives it.
internal class WordsPlace(val words: Int, val posterWidth: Int, val posterHeight: Int)

internal fun pagePlace(wanted: Int): WordsPlace {
    val across = STAGE_WIDTH - CONTENT_START - Tokens.sysSpaceInsetX
    val full = STAGE_HEIGHT - Tokens.sysSpaceInsetY
    val room = (across - wanted - POSTER_GAP) * 3 / 2
    val tall = max(minOf(full, room), full / 2)
    val posterWidth = tall * 2 / 3
    val words = minOf(wanted, across - POSTER_GAP - posterWidth)
    return WordsPlace(words, posterWidth, tall)
}

// Where the words are before they are laid out: the scrim covers the leading half.
internal val STAGE_WORDS_UNPLACED = Rect(0f, 0f, STAGE_WIDTH_HALF, 0f)

// Hears where it is placed in its parent, in canvas pixels.
@Composable
internal fun Modifier.placedOnCanvas(onPlaced: (Rect) -> Unit): Modifier {
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    return onPlaced {
        val at = it.positionInParent()
        onPlaced(Rect(at.x / unit, at.y / unit, (at.x + it.size.width) / unit, (at.y + it.size.height) / unit))
    }
}

// Places the words so their foot is at `foot` canvas pixels from the screen's top, growing upward.
internal fun Modifier.endingAt(foot: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val top = foot.tvDp.roundToPx() - placeable.height
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, top) }
}
