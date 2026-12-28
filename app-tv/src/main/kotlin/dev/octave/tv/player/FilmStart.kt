package dev.octave.tv.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseInOut
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope

// Whether a film stays on its first frame, silent, until it has opened, and plays only then.
internal enum class Holds {
    Always,

    // Only when its picture turns the TV to HDR: the film would play on unseen while the TV is black.
    WhenTheTvSwitches,
    Never,
}

// How a film opens once its first frame is ready.
internal enum class FilmStart(val lastsMs: Long, val holds: Holds) {
    // The O fills rose, then grows past the screen's edges, its counter the window onto the film.
    OpensThroughTheO(lastsMs = 1_800, holds = Holds.Always),

    // With reduced motion: the O crossfades to the film, which plays at once unless it turns the TV to HDR.
    Crossfade(lastsMs = 200, holds = Holds.WhenTheTvSwitches),

    // With reduced motion, after plain black: the film fades in, with no O.
    FadesIn(lastsMs = 200, holds = Holds.WhenTheTvSwitches),

    // A film coming back rather than opening, or the end of a wait mid-film: the lights only fade out.
    LightsOut(lastsMs = 150, holds = Holds.Never),

    // The lights fade out, with their glow, to plain black.
    LightsOutOnBlack(lastsMs = 150, holds = Holds.Never),
}

// The start a film opens with, by the device's motion setting.
internal fun filmStart(reducedMotion: Boolean): FilmStart =
    if (reducedMotion) FilmStart.Crossfade else FilmStart.OpensThroughTheO

private const val FILLS_MS = 600f
private const val GROWS_FROM_MS = 900f
private const val GROWS_MS = 900f

// The film is in the counter just as the O begins to grow, and the glow is gone before the O is.
private const val FILM_FROM_MS = 850f
private const val FILM_COMES_MS = 100f
private const val GLOW_LEAVES_MS = 500f

// Past the screen's edges, the counter wider than the screen.
private const val GROWN = 48f
private val GROWING = CubicBezierEasing(0.55f, 0f, 0.35f, 1f)

// How far `ms` has come through the span from `start`, 0 to 1.
private fun through(ms: Float, start: Float, span: Float): Float = ((ms - start) / span).coerceIn(0f, 1f)

// The opening `ms` after the first frame, over the picture, drawn with `o`; `turn` is where the lights are.
internal fun DrawScope.drawFilmStart(o: TheO, start: FilmStart, ms: Float, turn: Float): Unit = with(o) {
    when (start) {
        FilmStart.OpensThroughTheO -> opensThroughTheO(o, ms, turn)
        FilmStart.Crossfade -> crossfade(o, ms, turn)
        FilmStart.FadesIn -> drawRect(Color.Black, alpha = start.leftAt(ms))
        FilmStart.LightsOut -> drawTheO(turn, solid = 0f, Behind.Hairline, start.leftAt(ms))
        FilmStart.LightsOutOnBlack -> {
            drawRect(Color.Black)
            drawTheO(turn, solid = 0f, Behind.Glow, start.leftAt(ms))
        }
    }
}

// How strongly what a start takes away still shows.
private fun FilmStart.leftAt(ms: Float): Float = 1f - through(ms, 0f, lastsMs.toFloat())

// Rose fills the O over its turning lights (600 ms) and holds (300 ms), then the O grows past the screen (900 ms).
private fun DrawScope.opensThroughTheO(o: TheO, ms: Float, turn: Float): Unit = with(o) {
    if (ms < FILLS_MS) {
        drawRect(Color.Black)
        drawTheO(turn, solid = EaseInOut.transform(ms / FILLS_MS), Behind.Glow)
        return
    }
    drawRoseO(
        growth = 1f + (GROWN - 1f) * GROWING.transform(through(ms, GROWS_FROM_MS, GROWS_MS)),
        glow = 1f - through(ms, GROWS_FROM_MS, GLOW_LEAVES_MS),
        film = through(ms, FILM_FROM_MS, FILM_COMES_MS),
    )
}

// A hair under full, which no one can tell from it. The graphics driver draws full strength and anything less in two
// ways, and the lights would stand still while it prepares the second just as the film comes. So the O waits for a
// crossfade already drawn as the crossfade draws it.
private const val JUST_UNDER_FULL = 0.995f

// The O, on black, gives way to the film in 200 ms; its lights keep turning.
private fun DrawScope.crossfade(o: TheO, ms: Float, turn: Float): Unit = with(o) {
    val shown = JUST_UNDER_FULL * (1f - through(ms, 0f, FilmStart.Crossfade.lastsMs.toFloat()))
    drawRect(Color.Black, alpha = shown)
    drawTheO(turn, solid = 0f, Behind.Glow, shown)
}
