package dev.octave.tv.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import dev.octave.design.R as SharedR

// One turn of the lights.
private const val TURN_MS = 1_600L

// How long a ready film waits for a first frame before it opens without one.
private const val NO_PICTURE_MS = 1_000L

// The start a film is opening with, while it does.
internal val FilmOpens = SemanticsPropertyKey<FilmStart>("FilmOpens")
private var SemanticsPropertyReceiver.filmOpens by FilmOpens

// A film's opening: the start it opens with, and whether that is over. Each player made before it is over opens the
// film afresh; one made after plays on. A film that came back paused opens with no O, until Try again.
internal class Opening {
    private var cameBack = false
    var start by mutableStateOf(FilmStart.LightsOut)
        private set
    var done by mutableStateOf(false)

    // Whether the film is starting, rather than coming back paused or playing on.
    val isStart: Boolean get() = !done && !cameBack

    // A player has opened. Answers whether it holds its first frame for the start.
    fun playerOpened(returning: Boolean, start: FilmStart): Boolean {
        cameBack = cameBack || returning
        this.start = if (cameBack) FilmStart.LightsOut else start
        return !done && this.start.holds
    }

    // Try again is a start of its own.
    fun again() {
        cameBack = false
        done = false
    }
}

// The O while the film is coming: on black with its glow until the film opens, then through its start; after that,
// over the picture once a wait has lasted (`waiting`), its lights fading out as the wait ends.
@Composable
internal fun BoxScope.Loader(controls: PlayerControls, opening: Opening, waiting: Boolean) {
    if (controls.failed) return
    val lights = remember { Lights() }
    if (!opening.done) {
        if (!readyToOpen(controls.state)) {
            // The picture stays hidden until the film opens, though the player may show it a moment before it says so.
            Spacer(Modifier.matchParentSize().background(Color.Black))
            return WaitingO(Behind.Glow, lights, crossfades = isReducedMotion())
        }
        return Opens(opening.start, lights) {
            opening.done = true
            controls.filmOpened()
        }
    }
    MidFilm(waiting, lights)
}

// Whether the film can open: its first frame has shown, or it has been ready a while without one, as a film with no
// picture is. One whose player failed waits, while the server judges it, for the player that comes next.
@Composable
private fun readyToOpen(state: PlayerState): Boolean {
    val readyWithoutFrame = state.phase == PlayerPhase.READY && !state.firstFrameShown
    val noPicture by produceState(false, readyWithoutFrame) {
        value = false
        if (!readyWithoutFrame) return@produceState
        delay(NO_PICTURE_MS)
        value = true
    }
    return state.phase != PlayerPhase.FAILED && (state.firstFrameShown || noPicture)
}

// The O over the picture while the film waits for more; its lights fade out when it no longer does.
@Composable
private fun BoxScope.MidFilm(waiting: Boolean, lights: Lights) {
    var shown by remember { mutableStateOf(false) }
    if (waiting) {
        SideEffect { shown = true }
        return WaitingO(Behind.Hairline, lights)
    }
    if (shown) Opens(FilmStart.LightsOut, lights) { shown = false }
}

// The frame the lights were last drawn at, kept as one O gives way to the next, so that they never jump.
internal class Lights {
    var frameMs by mutableLongStateOf(0L)
}

// The O, its lights turning, at the screen's center. Screen readers hear "Loading" as it appears. The lab shows it on
// demand, to check it over a picture that never waits.
// `crossfades`: a crossfade follows, so the O waits as that begins.
@Composable
internal fun BoxScope.WaitingO(behind: Behind, lights: Lights = remember { Lights() }, crossfades: Boolean = false) {
    // The frame clock, not an animation: with reduced motion animations end at once, and the lights still turn.
    LaunchedEffect(lights) {
        while (true) lights.frameMs = withInfiniteAnimationFrameMillis { it }
    }
    val loading = sharedWords(SharedR.string.state_loading)
    val o = rememberTheO()
    Canvas(
        Modifier
            .align(Alignment.Center)
            .size(95.tvDp, 104.tvDp)
            .semantics {
                contentDescription = loading
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        val turn = turnAt(lights.frameMs)
        if (crossfades) return@Canvas drawFilmStart(o, FilmStart.Crossfade, ms = 0f, turn)
        with(o) { drawTheO(turn, solid = 0f, behind) }
    }
}

// While the film is held, a frame that comes later than this, as while its player starts, moves the opening on by this
// much only, so that no part of it is skipped. A TV at 24 frames a second draws one every 42 ms.
private const val LONGEST_FRAME_MS = 50L

// How far an opening has come, counted from the first frame it draws.
internal class OpeningClock(start: FilmStart) {
    var sinceMs by mutableLongStateOf(0L)
        private set
    private var lastFrameMs: Long? = null

    // Over a film that already plays, the time is the clock's own: late frames must not keep the O there for longer.
    private val longestFrameMs = if (start.holds) LONGEST_FRAME_MS else Long.MAX_VALUE

    fun frame(atMs: Long) {
        sinceMs += (atMs - (lastFrameMs ?: atMs)).coerceAtMost(longestFrameMs)
        lastFrameMs = atMs
    }
}

// `start` over the whole screen, from the first frame to its end.
@Composable
private fun BoxScope.Opens(start: FilmStart, lights: Lights, onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    val clock = remember(start) { OpeningClock(start) }
    LaunchedEffect(clock) {
        while (clock.sinceMs < start.lastsMs) {
            val frameMs = withFrameMillis { it }
            clock.frame(frameMs)
            lights.frameMs = frameMs
        }
        done()
    }
    val o = rememberTheO()
    Canvas(Modifier.matchParentSize().semantics { filmOpens = start }) {
        drawFilmStart(o, start, clock.sinceMs.toFloat(), turnAt(lights.frameMs))
    }
}

// Where the lights are at a frame: one steady clockwise turn every 1.6 s.
private fun turnAt(frameMs: Long): Float = (frameMs % TURN_MS) / TURN_MS.toFloat()
