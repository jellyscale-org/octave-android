package dev.octave.tv.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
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

// A film's opening, once per player screen: whether the first player opened the film rather than bringing it back, and
// whether the opening is over.
internal class Opening {
    private var anyOpened = false
    var opensFilm by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)

    // A player has opened. Answers whether it holds its first frame for the start.
    fun playerOpened(returning: Boolean, start: FilmStart): Boolean {
        opensFilm = !anyOpened && !returning
        anyOpened = true
        return opensFilm && start.holdsMs > 0
    }
}

// The O while the film is coming: on black with its glow until the film opens, then through `start`; after that,
// over the picture once a wait has lasted (`waiting`), its lights fading out as the wait ends.
@Composable
internal fun BoxScope.Loader(controls: PlayerControls, opening: Opening, start: FilmStart, waiting: Boolean) {
    if (controls.failed) return
    if (!opening.done) {
        if (!readyToOpen(controls.state)) {
            // The picture stays hidden until the film opens, though the player may show it a moment before it says so.
            Spacer(Modifier.matchParentSize().background(Color.Black))
            return WaitingO(Behind.Glow)
        }
        val opensWith = if (opening.opensFilm) start else FilmStart.LightsOut
        return Opens(opensWith, onHoldEnds = controls::endHold) {
            opening.done = true
            controls.filmOpened()
        }
    }
    MidFilm(waiting)
}

// Whether the film can open: its first frame has shown, or it has been ready a while without one, as a film with no
// picture is.
@Composable
private fun readyToOpen(state: PlayerState): Boolean {
    val readyWithoutFrame = state.phase == PlayerPhase.READY && !state.firstFrameShown
    val noPicture by produceState(false, readyWithoutFrame) {
        value = false
        if (!readyWithoutFrame) return@produceState
        delay(NO_PICTURE_MS)
        value = true
    }
    return state.firstFrameShown || noPicture
}

// The O over the picture while the film waits for more; its lights fade out when it no longer does.
@Composable
private fun BoxScope.MidFilm(waiting: Boolean) {
    var shown by remember { mutableStateOf(false) }
    if (waiting) {
        SideEffect { shown = true }
        return WaitingO(Behind.Hairline)
    }
    if (shown) Opens(FilmStart.LightsOut, onHoldEnds = {}, onDone = { shown = false })
}

// The O, its lights turning, at the screen's center. Screen readers hear "Loading" as it appears. The lab shows it on
// demand, to check it over a picture that never waits.
@Composable
internal fun BoxScope.WaitingO(behind: Behind) {
    // The frame clock, not an animation: with reduced motion animations end at once, and the lights still turn.
    val frameMs by produceState(0L) {
        while (true) value = withInfiniteAnimationFrameMillis { it }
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
        with(o) { drawTheO(turnAt(frameMs), lights = 1f, solid = 0f, behind) }
    }
}

// `start` over the whole screen, from the first frame to its end. The film's held first frame plays from
// `start.holdsMs`.
@Composable
private fun BoxScope.Opens(start: FilmStart, onHoldEnds: () -> Unit, onDone: () -> Unit) {
    val holdEnds by rememberUpdatedState(onHoldEnds)
    val done by rememberUpdatedState(onDone)
    val clock by produceState(OpeningClock(0L, 0L), start) {
        val began = withFrameMillis { it }
        var held = false
        while (true) {
            val now = withFrameMillis { it }
            value = OpeningClock(now, now - began)
            if (!held && now - began >= start.holdsMs) {
                held = true
                holdEnds()
            }
            if (now - began >= start.lastsMs) break
        }
        done()
    }
    val o = rememberTheO()
    Canvas(Modifier.matchParentSize().semantics { filmOpens = start }) {
        drawFilmStart(o, start, clock.sinceMs.toFloat(), turnAt(clock.frameMs))
    }
}

private class OpeningClock(val frameMs: Long, val sinceMs: Long)

// Where the lights are at a frame: one steady clockwise turn every 1.6 s.
private fun turnAt(frameMs: Long): Float = (frameMs % TURN_MS) / TURN_MS.toFloat()
