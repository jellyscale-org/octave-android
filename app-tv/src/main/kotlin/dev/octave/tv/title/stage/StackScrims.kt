package dev.octave.tv.title.stage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp

// A title page's scrims, in canvas pixels. At the foot, 600 tall: 94% of the title's ground at the foot, 86% 240 above
// it, clear at its top. Behind the words, shaped to them: clear 240 above them, at the title's strength from their top,
// easing over 240 to the strength the rest need, down to the screen's foot; clear 480 past the words' right edge.
private const val FOOT_HEIGHT = 600
private const val FOOT_STRENGTH = 0.94f
private const val FOOT_MIDDLE_STRENGTH = 0.86f
private const val FOOT_MIDDLE_AT = 0.6f
private const val FADE_ABOVE = 240
private const val EASE_UNDER_TITLE = 240
internal const val FADE_ACROSS = 480

// The scrim behind season tabs past the words: clear this far above them, and as far past the last as the words' is.
private const val FADE_ABOVE_TABS = 160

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

internal fun firstWordsTop(marks: List<Mark>): Float? = marks.filter { it.ratio >= WORDS_RATIO }.minOfOrNull { it.box.top }

// The foot scrim, and the scrims behind the words and behind season tabs past them.
@Composable
internal fun StackScrims(scrim: () -> WordsScrim, drawn: DrawnScrim) {
    val ground = OctaveColors.ground
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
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
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                colorFilter = if (scrim().tabs == null) null else groundWhereLight(ground)
            },
    ) {
        val words = scrim().also { drawn.last = it }
        val tabs = words.tabs
        scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f) {
            if (tabs == null) {
                drawWords(words, Ink({ ground.copy(alpha = it) }, listOf(Color.Black, Color.Transparent), BlendMode.DstIn))
                return@scale
            }
            drawWords(words, LIGHT)
            drawTabsWhereStronger(tabs)
        }
    }
}

// What a scrim is drawn in: the color for each strength, and how it thins out past its right.
private class Ink(val tone: (Float) -> Color, val thinning: List<Color>, val blendMode: BlendMode)

// Two scrims that meet show the stronger, never the sum. No blend keeps the greater of two alphas, but one keeps the
// lighter of two grays: with tabs, each scrim is drawn as light as it is strong, and the light then becomes the ground's
// alpha.
private val LIGHT = Ink({ Color(it, it, it) }, listOf(Color.White, Color.Black), BlendMode.Modulate)

private fun groundWhereLight(ground: Color) = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0f, 0f, 0f, 0f, ground.red * 255,
            0f, 0f, 0f, 0f, ground.green * 255,
            0f, 0f, 0f, 0f, ground.blue * 255,
            1f, 0f, 0f, 0f, 0f,
        ),
    ),
)

// The stronger of the title's strength and the rest's holds wherever its own words lie, and the ease to the other lies
// beside them: above the rest when they need more, under the title when it does.
private fun DrawScope.drawWords(words: WordsScrim, ink: Ink) {
    val unit = 1.tvDp.toPx()
    val fadeFrom = words.top - FADE_ABOVE * unit
    val reach = size.height - fadeFrom
    fun at(y: Float) = ((y - fadeFrom) / reach).coerceIn(0f, 1f)
    val ease = EASE_UNDER_TITLE * unit
    val easeTo = if (words.titleStrength > words.restStrength) words.titleTo + ease else words.restFrom
    val easeFrom = easeTo - ease
    val easesFrom = maxOf(easeFrom, words.top)
    val firstStrength = lerp(words.titleStrength, words.restStrength, ((easesFrom - easeFrom) / ease).coerceIn(0f, 1f))
    drawRect(
        Brush.verticalGradient(
            0f to ink.tone(0f),
            at(words.top) to ink.tone(firstStrength),
            at(easesFrom) to ink.tone(firstStrength),
            at(easeTo) to ink.tone(words.restStrength),
            1f to ink.tone(words.restStrength),
            startY = fadeFrom,
            endY = size.height,
        ),
    )
    thinOut(words.right, ink)
}

private fun DrawScope.drawTabsWhereStronger(tabs: TabsScrim) = drawIntoCanvas { canvas ->
    val fadeFrom = tabs.top - FADE_ABOVE_TABS * 1.tvDp.toPx()
    val fade = Brush.verticalGradient(listOf(LIGHT.tone(0f), LIGHT.tone(tabs.strength)), startY = fadeFrom, endY = tabs.top)
    canvas.saveLayer(size.toRect().copy(top = fadeFrom), Paint().apply { blendMode = BlendMode.Lighten })
    drawRect(fade)
    thinOut(tabs.right, LIGHT)
    canvas.restore()
}

private fun DrawScope.thinOut(right: Float, ink: Ink) = drawRect(
    Brush.horizontalGradient(ink.thinning, startX = right, endX = right + FADE_ACROSS * 1.tvDp.toPx()),
    blendMode = ink.blendMode,
)
