package dev.octave.tv.player

import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.SweepGradient
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max

// The brand's O (octave-o.svg) and the mark's play triangle, in the O's own drawing units.
private const val OUTER = "M332 1080Q254 1080 193.0 1049.0Q132 1018 97.0 955.0Q62 892 62 798Q62 744 77.0 682.5Q92 621 " +
    "123.0 561.5Q154 502 202.0 452.5Q250 403 316.0 373.5Q382 344 468 344Q539 344 599.5 372.5Q660 401 696.5 462.5Q733 " +
    "524 733 622Q733 672 718.5 733.0Q704 794 674.0 855.0Q644 916 596.5 967.0Q549 1018 483.5 1049.0Q418 1080 332 1080Z"
private const val COUNTER = "M336 1070Q392 1070 436.0 1039.0Q480 1008 512.5 956.0Q545 904 566.5 840.5Q588 777 598.5 " +
    "711.5Q609 646 609 588Q609 496 590.5 445.5Q572 395 539.0 374.5Q506 354 462 354Q406 354 362.0 384.5Q318 415 285.0 " +
    "466.5Q252 518 230.0 581.5Q208 645 197.0 711.5Q186 778 186 837Q186 927 205.5 978.0Q225 1029 259.0 1049.5Q293 1070 " +
    "336 1070Z"
private const val PLAY = "M330.8 597L330.8 827L530.8 712Z"

// The O's drawing is 736 units tall, centered on this point; on the TV it stands 104 px tall.
internal val O_CENTER = Offset(397.5f, 712f)
private const val O_UNITS_TALL = 736f
private val O_TALL = 104.tvDp

private fun parsed(data: String): Path = PathParser().parsePathString(data).toPath()

internal val COUNTER_PATH: Path = parsed(COUNTER)
internal val PLAY_PATH: Path = parsed(PLAY)
internal val O_PATH: Path = parsed("$OUTER$COUNTER").apply { fillType = PathFillType.EvenOdd }

// The loader's colors: the text tone the O is drawn in, rose, and magenta, the loader's second light and nowhere else.
internal val TEXT_TONE = Color(0xFFECE8E1)
internal val ROSE = Color(0xFFF29AC0)
internal val MAGENTA = Color(0xFFE05AA0)
private const val TRACK_ALPHA = 0.16f


// What sits behind the O: a soft glow on black while a film starts, or a hairline shadow over the picture.
internal enum class Behind { Glow, Hairline }

// One TV px of blur, as CSS's drop-shadow gives it, in the radius Android's blur takes.
private fun DrawScope.blurRadius(cssBlur: Int): Float = (cssBlur.tvDp.toPx() / 2f - 0.5f).coerceAtLeast(0.25f) / 0.57735f

// Draws, about the screen's center grown `growth` times, whatever `draw` lays out in the O's units.
internal fun DrawScope.inTheO(growth: Float = 1f, draw: DrawScope.(unit: Float) -> Unit) {
    val unit = O_TALL.toPx() / O_UNITS_TALL * growth
    withTransform({
        translate(center.x - O_CENTER.x, center.y - O_CENTER.y)
        scale(unit, unit, O_CENTER)
    }) { draw(unit) }
}

// The O's track, its two lights turned `turn` of the way round, the O filled in the text tone by `solid`, and what sits
// behind it. `shown` fades all of it.
internal fun DrawScope.drawTheO(turn: Float, lights: Float, solid: Float, behind: Behind, shown: Float = 1f) {
    if (shown <= 0f) return
    val shader = lightsShader(turn)
    val lit = Lit(shader, lights, solid)
    inTheO { unit ->
        when (behind) {
            Behind.Glow -> {
                shadow(unit, ROSE.copy(alpha = 0.4f * shown), blur = 9, down = 0, lit)
                shadow(unit, MAGENTA.copy(alpha = 0.3f * shown), blur = 9, down = 0, lit)
            }
            Behind.Hairline -> {
                shadow(unit, Color.Black.copy(alpha = 0.6f * shown), blur = 1, down = 0, lit)
                shadow(unit, Color.Black.copy(alpha = 0.35f * shown), blur = 3, down = 1, lit)
            }
        }
        drawPath(O_PATH, TEXT_TONE, alpha = TRACK_ALPHA * shown)
        drawPath(O_PATH, ShaderBrush(shader), alpha = lights * shown)
        drawPath(O_PATH, TEXT_TONE, alpha = solid * shown)
    }
}

// The two lights, half a turn apart, clockwise: each a bright head with a tail fading over about 150 degrees. The
// angles are measured from where the magenta tail begins, where the sweep is clear, so that its seam never shows.
private fun lightsShader(turn: Float): SweepGradient {
    val colors = listOf(MAGENTA to 0f, MAGENTA to 1f, ROSE to 0f, ROSE to 0f, ROSE to 1f, MAGENTA to 0f, MAGENTA to 0f)
    return sweep(turn, colors, degrees(0, 153, 160, 180, 333, 340, 360))
}

private fun degrees(vararg angles: Int): FloatArray = angles.map { it / 360f }.toFloatArray()

// Where the magenta tail begins, from twelve o'clock.
private const val TAIL_BEGINS = 20f

private fun sweep(turn: Float, colors: List<Pair<Color, Float>>, stops: FloatArray): SweepGradient {
    val argb = colors.map { (color, alpha) -> color.copy(alpha = alpha).toArgb() }.toIntArray()
    // The design measures from twelve o'clock; Android's sweep starts at three.
    return SweepGradient(O_CENTER.x, O_CENTER.y, argb, stops).apply {
        setLocalMatrix(Matrix().apply { setRotate(turn * 360f - 90f + TAIL_BEGINS, O_CENTER.x, O_CENTER.y) })
    }
}

// What the O draws, as its glow and shadow see it: its track and turning lights, or all of it once filled.
private class Lit(val lights: SweepGradient, val strength: Float, val solid: Float)

// A blurred copy of what the O draws, in `color`, `down` px lower.
private fun DrawScope.shadow(unit: Float, color: Color, blur: Int, down: Int, lit: Lit) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(blurRadius(blur) / unit, BlurMaskFilter.Blur.NORMAL)
        colorFilter = PorterDuffColorFilter(color.toArgb(), PorterDuff.Mode.SRC_IN)
    }
    val path = O_PATH.asAndroidPath()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(0f, down.tvDp.toPx() / unit)
        paint.alpha = (255 * max(TRACK_ALPHA, lit.solid)).toInt()
        native.drawPath(path, paint)
        if (lit.strength > 0f) {
            paint.shader = lit.lights
            paint.alpha = (255 * lit.strength).toInt()
            native.drawPath(path, paint)
        }
        native.restore()
    }
}
