package dev.octave.tv.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale

// How a film opens once its first frame is ready.
internal enum class FilmStart(val lastsMs: Long, val holdsMs: Long) {
    // Play lands in the O, then the O grows past the screen's edges, its counter the window onto the film.
    OpensThroughTheO(lastsMs = 800, holdsMs = 400),

    // The rose light leaves the O and draws Play, which fills; then the O and Play fade into the film.
    LightDrawsPlay(lastsMs = 650, holdsMs = 400),

    // With reduced motion: the O crossfades to the film, which plays at once.
    Crossfade(lastsMs = 200, holdsMs = 0),

    // A film coming back rather than opening, or the end of a wait mid-film: the lights only fade out.
    LightsOut(lastsMs = 150, holdsMs = 0),
}

// The one switch between the two starts being tested with viewers. Tests set it.
internal object FilmStarts {
    var tested: FilmStart = FilmStart.OpensThroughTheO
}

// The start a film opens with, by the device's motion setting.
internal fun filmStart(reducedMotion: Boolean): FilmStart = if (reducedMotion) FilmStart.Crossfade else FilmStarts.tested

private const val LIGHTS_OUT_MS = 150f
private const val PLAY_LANDS_MS = 250f
private const val GROWS_MS = 400f
private const val PLAY_LEAVES_MS = 100f
private const val TRACES_MS = 300f
private const val FILLS_MS = 100f
private const val FADES_MS = 250f

// Past the screen's edges, the counter wider than the screen.
private const val GROWN = 48f

// The growth eases in, as the design's board draws it.
private val GROWING = CubicBezierEasing(0.6f, 0f, 0.9f, 0.5f)

// Play overshoots as it lands, then settles.
private const val OVERSHOOT = 1.08f

// The rose light's line as it draws Play, in the O's units.
private const val TRACE_WIDTH = 14f

// How far `ms` has come through the span from `start`, 0 to 1.
private fun through(ms: Float, start: Float, span: Float): Float = ((ms - start) / span).coerceIn(0f, 1f)

// The opening `ms` after the first frame, over the picture; `turn` is where the lights are.
internal fun DrawScope.drawFilmStart(start: FilmStart, ms: Float, turn: Float) {
    when (start) {
        FilmStart.OpensThroughTheO -> opensThroughTheO(ms, turn)
        FilmStart.LightDrawsPlay -> lightDrawsPlay(ms, turn)
        FilmStart.Crossfade -> crossfade(ms, turn)
        FilmStart.LightsOut -> drawTheO(turn, lights = 1f, solid = 0f, Behind.Hairline, shown = 1f - through(ms, 0f, LIGHTS_OUT_MS))
    }
}

// Lights out as the O fills (150 ms), Play lands (250 ms), then the O grows past the screen (400 ms). The film shows
// only through the counter, once the O begins to grow.
private fun DrawScope.opensThroughTheO(ms: Float, turn: Float) {
    val filled = through(ms, 0f, LIGHTS_OUT_MS)
    val landing = through(ms, LIGHTS_OUT_MS, PLAY_LANDS_MS)
    val growStart = LIGHTS_OUT_MS + PLAY_LANDS_MS
    val growing = through(ms, growStart, GROWS_MS)
    if (growing <= 0f) {
        drawRect(Color.Black)
        drawTheO(turn, lights = 1f - filled, solid = filled, Behind.Glow)
        if (landing > 0f) drawPlay(by = landingScale(landing), alpha = through(landing, 0f, 0.7f))
        return
    }
    val growth = 1f + (GROWN - 1f) * GROWING.transform(growing)
    inTheO(growth) { unit -> drawPath(outsideTheCounter(unit), Color.Black) }
    inTheO(growth) { drawPath(O_PATH, TEXT_TONE) }
    val leaving = 1f - through(ms, growStart, PLAY_LEAVES_MS)
    if (leaving > 0f) inTheO(growth) { drawPath(PLAY_PATH, ROSE, alpha = leaving) }
}

// Play grows from 0.4 to 1.08 in the first 70% of its landing, then settles to its size.
private fun landingScale(landing: Float): Float {
    if (landing < 0.7f) return 0.4f + (OVERSHOOT - 0.4f) * FastOutSlowInEasing.transform(landing / 0.7f)
    return OVERSHOOT - (OVERSHOOT - 1f) * through(landing, 0.7f, 0.3f)
}

private fun DrawScope.drawPlay(by: Float, alpha: Float) = inTheO {
    scale(by, O_CENTER) { drawPath(PLAY_PATH, ROSE, alpha = alpha) }
}

// The whole screen but the O's counter, in the O's units.
private fun DrawScope.outsideTheCounter(unit: Float): Path {
    val left = O_CENTER.x - center.x / unit
    val top = O_CENTER.y - center.y / unit
    val screen = Rect(left, top, left + size.width / unit, top + size.height / unit)
    return Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(screen)
        addPath(COUNTER_PATH)
    }
}

// Lights out as the O fills (150 ms) while the rose light traces Play (300 ms), Play fills (100 ms), then the O and
// Play fade into the film (250 ms).
private fun DrawScope.lightDrawsPlay(ms: Float, turn: Float) {
    val filled = through(ms, 0f, LIGHTS_OUT_MS)
    val traced = through(ms, 0f, TRACES_MS)
    val fill = through(ms, TRACES_MS, FILLS_MS)
    val shown = 1f - through(ms, TRACES_MS + FILLS_MS, FADES_MS)
    drawRect(Color.Black, alpha = shown)
    drawTheO(turn, lights = 1f - filled, solid = filled, Behind.Glow, shown)
    inTheO {
        drawPath(tracedPlay(traced), ROSE, alpha = shown, style = Stroke(TRACE_WIDTH, join = StrokeJoin.Round))
        drawPath(PLAY_PATH, ROSE, alpha = fill * shown)
    }
}

// Play's outline, drawn as far as `traced`.
private fun tracedPlay(traced: Float): Path {
    val measure = PathMeasure().apply { setPath(PLAY_PATH, forceClosed = true) }
    return Path().apply { measure.getSegment(0f, measure.length * traced, this, startWithMoveTo = true) }
}

// The O, on black, gives way to the film in 200 ms; its lights keep turning.
private fun DrawScope.crossfade(ms: Float, turn: Float) {
    val shown = 1f - through(ms, 0f, FilmStart.Crossfade.lastsMs.toFloat())
    drawRect(Color.Black, alpha = shown)
    drawTheO(turn, lights = 1f, solid = 0f, Behind.Glow, shown)
}
