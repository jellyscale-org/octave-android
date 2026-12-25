package dev.octave.tv.player

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.SweepGradient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.ceil
import kotlin.math.max

// The brand's O (octave-o.svg), in its own drawing units.
private const val OUTER = "M332 1080Q254 1080 193.0 1049.0Q132 1018 97.0 955.0Q62 892 62 798Q62 744 77.0 682.5Q92 621 " +
    "123.0 561.5Q154 502 202.0 452.5Q250 403 316.0 373.5Q382 344 468 344Q539 344 599.5 372.5Q660 401 696.5 462.5Q733 " +
    "524 733 622Q733 672 718.5 733.0Q704 794 674.0 855.0Q644 916 596.5 967.0Q549 1018 483.5 1049.0Q418 1080 332 1080Z"
private const val COUNTER = "M336 1070Q392 1070 436.0 1039.0Q480 1008 512.5 956.0Q545 904 566.5 840.5Q588 777 598.5 " +
    "711.5Q609 646 609 588Q609 496 590.5 445.5Q572 395 539.0 374.5Q506 354 462 354Q406 354 362.0 384.5Q318 415 285.0 " +
    "466.5Q252 518 230.0 581.5Q208 645 197.0 711.5Q186 778 186 837Q186 927 205.5 978.0Q225 1029 259.0 1049.5Q293 1070 " +
    "336 1070Z"

// The O's drawing is 736 units tall, centered on this point; on the TV it stands 104 px tall.
internal val O_CENTER = Offset(397.5f, 712f)
private const val O_UNITS_TALL = 736f
internal val O_TALL = 104.tvDp

// The O with room around it for its glow, in the O's units.
private val GLOW_AT = IntOffset(-129, 153)
private val GLOW_SIZE = IntSize(1053, 1118)

private fun parsed(data: String): Path = PathParser().parsePathString(data).toPath()

internal val COUNTER_PATH: Path = parsed(COUNTER)
internal val O_PATH: Path = parsed("$OUTER$COUNTER").apply { fillType = PathFillType.EvenOdd }

// The loader's colors: the text tone the O is drawn in, rose, and magenta, the loader's second light and nowhere else.
internal val TEXT_TONE = Color(0xFFECE8E1)
internal val ROSE = Color(0xFFF29AC0)
internal val MAGENTA = Color(0xFFE05AA0)
private const val TRACK_ALPHA = 0.16f

// What sits behind the O: a soft glow on black while a film starts, or a hairline shadow over the picture.
internal enum class Behind { Glow, Hairline }

// The O's drawing tools, made once for a screen. A frame only turns the lights' shader and sets how strongly each
// part shows: nothing is made while the O turns.
internal class TheO(private val screen: Density) {
    private val unit = with(screen) { O_TALL.toPx() } / O_UNITS_TALL
    private val turning = Matrix()
    private val lights = lightsShader()
    private val lightsBrush = ShaderBrush(lights)
    private val softLights = softLightsShader()
    private val glow = listOf(
        Shadow(ROSE, 0.4f, blur = 9, down = 0, softLights),
        Shadow(MAGENTA, 0.3f, blur = 9, down = 0, softLights),
    )
    // Tight and dark, so the O's edge holds even over mid-grey, where neither light reaches 3:1.
    private val hairline = listOf(
        Shadow(Color.Black, 0.85f, blur = 1, down = 0, lights),
        Shadow(Color.Black, 0.6f, blur = 2, down = 0, lights),
    )

    // The solid O's glow, blurred once: blurring it afresh as the O grows would cost far more than drawing it larger.
    private val solidGlow: ImageBitmap by lazy(::blurredGlow)
    private var outside: Path? = null
    private var outsideOf = Size.Zero

    // The track, its two lights turned `turn` of the way round, the rose filling the O over them by `solid`, and what
    // sits behind it. `shown` fades all of it.
    fun DrawScope.drawTheO(turn: Float, solid: Float, behind: Behind, shown: Float = 1f) {
        if (shown <= 0f) return
        turning.setRotate(turn * 360f - 90f + TAIL_BEGINS, O_CENTER.x, O_CENTER.y)
        this@TheO.lights.setLocalMatrix(turning)
        softLights.setLocalMatrix(turning)
        inTheO {
            // Each is what the O draws, blurred, as the design's drop shadows are: strongest at the lights.
            val shadows = if (behind == Behind.Glow) glow else hairline
            shadows.forEach { shadow ->
                drawIntoCanvas { shadow.draw(it.nativeCanvas, (1f - solid) * shown, max(TRACK_ALPHA, solid) * shown) }
            }
            drawPath(O_PATH, TEXT_TONE, alpha = TRACK_ALPHA * shown)
            drawPath(O_PATH, lightsBrush, alpha = shown)
            drawPath(O_PATH, ROSE, alpha = solid * shown)
        }
    }

    // The O in solid rose on black, grown `growth` times, its counter the window onto the film. `film`: how far the film
    // has come into the counter, in front of the glow there.
    fun DrawScope.drawRoseO(growth: Float, glow: Float, film: Float) {
        drawRect(Color.Black, alpha = 1f - film)
        val outside = outsideTheCounter()
        inTheO(growth) {
            drawPath(outside, Color.Black)
            if (glow > 0f) {
                clipPath(COUNTER_PATH, ClipOp.Difference) { drawSolidGlow(glow) }
                clipPath(COUNTER_PATH) { drawSolidGlow(glow * (1f - film)) }
            }
            drawPath(O_PATH, ROSE)
        }
    }

    private fun DrawScope.drawSolidGlow(alpha: Float) {
        if (alpha <= 0f) return
        drawImage(solidGlow, dstOffset = GLOW_AT, dstSize = GLOW_SIZE, alpha = alpha, filterQuality = FilterQuality.Low)
    }

    private fun blurredGlow(): ImageBitmap {
        val wide = ceil(GLOW_SIZE.width * unit).toInt()
        val tall = ceil(GLOW_SIZE.height * unit).toInt()
        val made = Bitmap.createBitmap(wide, tall, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(made)
        canvas.scale(wide / GLOW_SIZE.width.toFloat(), tall / GLOW_SIZE.height.toFloat())
        canvas.translate(-GLOW_AT.x.toFloat(), -GLOW_AT.y.toFloat())
        glow.forEach { it.draw(canvas, lit = 0f, track = 1f) }
        return made.asImageBitmap()
    }

    // The whole screen but the O's counter, in the O's units at its own size; growing the O grows its counter.
    private fun DrawScope.outsideTheCounter(): Path {
        outside?.takeIf { outsideOf == size }?.let { return it }
        val left = O_CENTER.x - center.x / unit
        val top = O_CENTER.y - center.y / unit
        val screen = Rect(left, top, left + size.width / unit, top + size.height / unit)
        val made = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(screen)
            addPath(COUNTER_PATH)
        }
        outside = made
        outsideOf = size
        return made
    }

    // A glow or shadow: the O blurred `blur` TV px and moved `down`, in `color` at `strength`. One paint draws the track,
    // the other the turning lights, `lit`.
    private inner class Shadow(color: Color, strength: Float, blur: Int, down: Int, lit: SweepGradient) {
        private val tint = PorterDuffColorFilter(color.copy(alpha = strength).toArgb(), PorterDuff.Mode.SRC_IN)
        private val blurred = BlurMaskFilter(blurRadius(blur) / unit, BlurMaskFilter.Blur.NORMAL)
        private val track = paint()
        private val lights = paint().apply { shader = lit }

        private val drop = with(screen) { down.tvDp.toPx() } / unit

        // A blurred copy of the track at `track` strength and of the lights at `lit`, in the shadow's color.
        fun draw(canvas: Canvas, lit: Float, track: Float) {
            canvas.save()
            canvas.translate(0f, drop)
            this.track.alpha = (255 * track).toInt()
            canvas.drawPath(O_PATH.asAndroidPath(), this.track)
            if (lit > 0f) {
                lights.alpha = (255 * lit).toInt()
                canvas.drawPath(O_PATH.asAndroidPath(), lights)
            }
            canvas.restore()
        }

        private fun paint() = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            maskFilter = blurred
            colorFilter = tint
        }
    }

    // TV px of blur as CSS's drop-shadow filter takes them, a standard deviation, in the radius Android's blur takes.
    private fun blurRadius(cssBlur: Int): Float =
        (with(screen) { cssBlur.tvDp.toPx() } - 0.5f).coerceAtLeast(0.25f) / 0.57735f
}

// The O's drawing tools for this screen.
@Composable
internal fun rememberTheO(): TheO {
    val density = LocalDensity.current
    return remember(density) { TheO(density) }
}

// Draws, about the screen's center grown `growth` times, whatever `draw` lays out in the O's units.
internal fun DrawScope.inTheO(growth: Float = 1f, draw: DrawScope.() -> Unit) {
    val unit = O_TALL.toPx() / O_UNITS_TALL * growth
    withTransform({
        translate(center.x - O_CENTER.x, center.y - O_CENTER.y)
        scale(unit, unit, O_CENTER)
    }, draw)
}

// The two lights, half a turn apart, clockwise: each a bright head with a tail fading over about 150 degrees. The
// angles are measured from where the magenta tail begins, where the sweep is clear, so that its seam never shows.
private fun lightsShader(): SweepGradient {
    val colors = listOf(MAGENTA to 0f, MAGENTA to 1f, ROSE to 0f, ROSE to 0f, ROSE to 1f, MAGENTA to 0f, MAGENTA to 0f)
    val argb = colors.map { (color, alpha) -> color.copy(alpha = alpha).toArgb() }.toIntArray()
    val stops = listOf(0, 153, 160, 180, 333, 340, 360).map { it / 360f }.toFloatArray()
    return SweepGradient(O_CENTER.x, O_CENTER.y, argb, stops)
}

// How strongly the lights show in the glow. Android's blur softens the O's shape and not the lights on it, so each head
// would end in a hard ray across the glow. Here it fades as the glow's own blur, along the O, would make it. The glow's
// color is its own.
private fun softLightsShader(): SweepGradient {
    val light = listOf(0 to 0.06f, 12 to 0.09f, 134 to 0.83f, 144 to 0.76f, 160 to 0.38f, 172 to 0.12f)
    val round = light + light.map { (angle, alpha) -> angle + 180 to alpha } + (360 to 0.06f)
    val argb = round.map { (_, alpha) -> Color.White.copy(alpha = alpha).toArgb() }.toIntArray()
    val stops = round.map { (angle, _) -> angle / 360f }.toFloatArray()
    return SweepGradient(O_CENTER.x, O_CENTER.y, argb, stops)
}

// Where the magenta tail begins, from twelve o'clock; the design measures from there, and Android's sweep from three.
private const val TAIL_BEGINS = 20f
