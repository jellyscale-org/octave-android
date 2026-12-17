package dev.octave.tv.title.stage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp

// A title page's scrims, in canvas pixels. At the foot, 600 tall: 94% of the title's ground at the foot, 86% 240 above
// it, clear at its top. Behind the words, shaped to them: clear 240 above them, at the title's strength from their top,
// then from the line under the title at the strength the rest need, down to the screen's foot; clear 480 past the
// words' right edge.
private const val FOOT_HEIGHT = 600
private const val FOOT_STRENGTH = 0.94f
private const val FOOT_MIDDLE_STRENGTH = 0.86f
private const val FOOT_MIDDLE_AT = 0.6f
private const val FADE_ABOVE = 240
private const val FADE_ACROSS = 480

// The marks over the title: those wholly above the first words that need 4.5:1, the line under it.
internal fun ofTitle(marks: List<Mark>): List<Mark> {
    val wordsTop = firstWordsTop(marks) ?: return emptyList()
    return marks.filter { it.box.bottom <= wordsTop }
}

// The marks under the title, from the first words that need 4.5:1 down.
internal fun underTitle(marks: List<Mark>): List<Mark> {
    val wordsTop = firstWordsTop(marks) ?: return marks
    return marks.filter { it.box.bottom > wordsTop }
}

private fun firstWordsTop(marks: List<Mark>): Float? = marks.filter { it.ratio >= WORDS_RATIO }.minOfOrNull { it.box.top }

// The foot scrim and the scrim behind the words, at `title` behind the title and `rest` from the line under it.
@Composable
internal fun StackScrims(words: Rect, marks: StageMarks, title: Float, rest: Float) {
    val ground = OctaveColors.ground
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val placed = marks.onStage()
    val wordsTop = firstWordsTop(placed)
    val titleFoot = wordsTop?.let { top -> placed.filter { it.box.bottom <= top }.maxOfOrNull { it.box.bottom } }
    Canvas(Modifier.fillMaxSize()) {
        val foot = size.height - FOOT_HEIGHT * 1.tvDp.toPx()
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                FOOT_MIDDLE_AT to ground.copy(alpha = FOOT_MIDDLE_STRENGTH),
                1f to ground.copy(alpha = FOOT_STRENGTH),
                startY = foot,
                endY = size.height,
            ),
            topLeft = Offset(0f, foot),
        )
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val unit = 1.tvDp.toPx()
        val top = words.top * unit
        val restFrom = wordsTop ?: top
        val titleTo = (titleFoot ?: restFrom).coerceIn(top, restFrom)
        val fadeFrom = top - FADE_ABOVE * unit
        val reach = size.height - fadeFrom
        fun at(y: Float) = ((y - fadeFrom) / reach).coerceIn(0f, 1f)
        val right = words.right * unit
        scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f) {
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    at(top) to ground.copy(alpha = title),
                    at(titleTo) to ground.copy(alpha = title),
                    at(restFrom) to ground.copy(alpha = rest),
                    1f to ground.copy(alpha = rest),
                    startY = fadeFrom,
                    endY = size.height,
                ),
            )
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color.Black, Color.Transparent),
                    startX = right,
                    endX = right + FADE_ACROSS * unit,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }
}
