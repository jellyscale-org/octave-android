package dev.octave.tv.title.stage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp

// How far each soft patch eases out beyond the area it shades, in canvas pixels.
internal const val FADE_ABOVE = 240
internal const val EASE_UNDER_TITLE = 240
internal const val FADE_ACROSS = 480
internal const val FADE_ABOVE_TABS = 160
internal const val FADE_ABOVE_EPISODES = 160

// One soft patch of the title's ground behind a region of the stage, in pixels from the stage's top left: at
// `strength` from `top` (easing from clear over `fadeAbove` above it) down to the stage's foot, and from the leading
// edge to `right` (easing to clear over `fadeAcross` past it). When words near the top need a different strength from
// those under them, `topStrength` holds down to `easeFrom` and eases linearly to `strength` at `easeTo`.
internal data class ShadePatch(
    val top: Float,
    val right: Float,
    val strength: Float,
    val fadeAbove: Float,
    val fadeAcross: Float,
    val topStrength: Float = strength,
    val easeFrom: Float = top,
    val easeTo: Float = top,
)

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

// Soft patches of the title's ground behind a title page's words, tabs and episodes.
@Composable
internal fun StackScrims(scrim: () -> WordsScrim, drawn: DrawnScrim) {
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    ShadePatches { scrim().also { drawn.last = it }.patches(unit) }
}

// Draws any list of soft shade patches so overlapping patches show the stronger, never the sum, with no visible edge.
@Composable
internal fun ShadePatches(patches: () -> List<ShadePatch>) {
    val ground = OctaveColors.ground
    val groundWhereLight = remember(ground) { groundWhereLight(ground) }
    val whereLighter = remember { Paint().apply { blendMode = BlendMode.Lighten } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                colorFilter = groundWhereLight
            },
    ) {
        scale(scaleX = if (rtl) -1f else 1f, scaleY = 1f) {
            patches().forEachIndexed { index, patch ->
                drawPatch(patch, whereLighter, blend = index > 0)
            }
        }
    }
}

// Two scrims that meet show the stronger, never the sum. No blend keeps the greater of two alphas, but one keeps the
// lighter of two grays: each scrim is drawn as light as it is strong, and the light then becomes the ground's alpha.
private fun light(strength: Float) = Color(strength, strength, strength)

private val FADE_OUT_RAMP = listOf(
    0f to 1f,
    0.15f to 0.93f,
    0.35f to 0.72f,
    0.55f to 0.45f,
    0.75f to 0.20f,
    0.9f to 0.06f,
    1f to 0f,
)
private val THINNING = FADE_OUT_RAMP.map { (at, value) -> at to light(value) }.toTypedArray()

private fun fadeInStops(from: Float, to: Float, strength: Float, at: (Float) -> Float): Array<Pair<Float, Color>> =
    FADE_OUT_RAMP.reversed().map { (step, value) ->
        at(from + (1f - step) * (to - from)) to light(value * strength)
    }.toTypedArray()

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

private fun DrawScope.drawPatch(patch: ShadePatch, whereLighter: Paint, blend: Boolean) {
    val fadeFrom = patch.top - patch.fadeAbove
    val body: DrawScope.() -> Unit = {
        if (patch.fadeAbove <= 0f && patch.top <= 0f && patch.topStrength == patch.strength) {
            drawRect(light(patch.strength))
        } else {
            val reach = (size.height - fadeFrom).coerceAtLeast(1f)
            fun at(y: Float) = ((y - fadeFrom) / reach).coerceIn(0f, 1f)
            val hasEase = patch.topStrength != patch.strength && patch.easeTo > patch.easeFrom
            val brush = if (hasEase) {
                val ease = patch.easeTo - patch.easeFrom
                val easesFrom = maxOf(patch.easeFrom, patch.top)
                val firstStrength = lerp(
                    patch.topStrength,
                    patch.strength,
                    ((easesFrom - patch.easeFrom) / ease).coerceIn(0f, 1f),
                )
                val topStops = fadeInStops(fadeFrom, patch.top, firstStrength, ::at)
                val easeStops = arrayOf(
                    at(easesFrom) to light(firstStrength),
                    at(patch.easeTo) to light(patch.strength),
                    1f to light(patch.strength),
                )
                Brush.verticalGradient(*(topStops + easeStops), startY = fadeFrom, endY = size.height)
            } else {
                val topStops = fadeInStops(fadeFrom, patch.top, patch.strength, ::at)
                Brush.verticalGradient(*(topStops + arrayOf(1f to light(patch.strength))), startY = fadeFrom, endY = size.height)
            }
            drawRect(brush)
        }
        if (patch.fadeAcross > 0f) thinOut(patch.right, patch.fadeAcross)
    }
    if (!blend) {
        body()
        return
    }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(size.toRect().copy(top = fadeFrom.coerceAtLeast(0f)), whereLighter)
        body()
        canvas.restore()
    }
}

private fun DrawScope.thinOut(right: Float, fadeAcross: Float) = drawRect(
    Brush.horizontalGradient(*THINNING, startX = right, endX = right + fadeAcross),
    blendMode = BlendMode.Modulate,
)
