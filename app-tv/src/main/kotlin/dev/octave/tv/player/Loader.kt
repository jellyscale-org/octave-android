package dev.octave.tv.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
import kotlinx.coroutines.flow.first
import dev.octave.design.R as SharedR

// One turn of the lights.
private const val TURN_MS = 1_600L

// The O's width and the clear gap kept from subtitle lines and the screen's top edge.
private val O_WIDE = 95.tvDp
private val O_CLEAR_GAP = 8.tvDp

// How long a ready film waits for a first frame before it opens without one.
private const val NO_PICTURE_MS = 1_000L

// How long the opening waits for a TV that the film's picture turns to HDR, and which may go black meanwhile. No TV
// says when it is done.
private const val TV_SWITCHES_MS = 4_000L

// The start a film is opening with, while it does.
internal val FilmOpens = SemanticsPropertyKey<FilmStart>("FilmOpens")
private var SemanticsPropertyReceiver.filmOpens by FilmOpens

// Present while the O shows, its lights turning.
internal val TheOTurns = SemanticsPropertyKey<Unit>("TheOTurns")
private var SemanticsPropertyReceiver.theOTurns by TheOTurns

// A film's opening: the start it opens with, and whether that is over. Each player made before it is over opens the
// film afresh; one made after plays on. A film that came back paused opens with no O, until Try again.
internal class Opening {
    private var cameBack by mutableStateOf(false)
    var start by mutableStateOf(FilmStart.LightsOut)
        private set
    var done by mutableStateOf(false)

    // Whether the film is starting, rather than coming back paused or playing on.
    val isStart: Boolean get() = !done && !cameBack

    // A player has opened. Answers whether it holds its first frame for the start.
    fun playerOpened(returning: Boolean, start: FilmStart): Holds {
        cameBack = cameBack || returning
        this.start = if (cameBack) FilmStart.LightsOut else start
        return if (done) Holds.Never else this.start.holds
    }

    // Try again is a start of its own.
    fun again() {
        cameBack = false
        done = false
    }
}

// The O while the film is coming, and while the TV switches to HDR for it: on black with its glow until the film opens,
// then through its start; after that, over the picture once a wait has lasted (`waiting`), its lights fading out as the
// wait ends. There it stands clear of an open panel and any text subtitle line that would come within 8 px. With
// `onBlack`, a film coming has the black alone, and the O only while its picture is late. `attempt` counts the
// playbacks asked for in place of another.
@Composable
internal fun BoxScope.Loader(
    controls: PlayerControls,
    opening: Opening,
    waiting: Boolean,
    onBlack: Boolean,
    attempt: Int,
    lift: SubtitleLift,
) {
    if (controls.failed) return
    val lights = remember { Lights() }
    if (!opening.done) {
        val ready = readyToOpen(controls.state)
        val switching = tvSwitches(controls)
        if (!ready || switching) {
            val late = pictureIsLate(ready, controls, attempt)
            return BeforeTheFilm(showsO = !onBlack || late, lights)
        }
        val start = if (onBlack && opening.start == FilmStart.Crossfade) FilmStart.FadesIn else opening.start
        return Opens(start, lights) {
            opening.done = true
            controls.filmOpened()
        }
    }
    MidFilm(controls, waiting, lights, lift)
}

// The black before a film opens, with the O on it or without; its lights fade out when it goes. The picture stays hidden,
// though the player may show it a moment before it says so. Screen readers hear "Loading" from the black, so once
// however often the O comes and goes.
@Composable
private fun BoxScope.BeforeTheFilm(showsO: Boolean, lights: Lights) {
    var shown by remember { mutableStateOf(false) }
    if (showsO) SideEffect { shown = true }
    Box(Modifier.matchParentSize().background(Color.Black).saysLoading()) {
        if (showsO) return@Box TurningO(Behind.Glow, lights, crossfades = isReducedMotion())
        if (shown) Opens(FilmStart.LightsOutOnBlack, lights) { shown = false }
    }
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

// Whether the TV may still be switching to HDR for the picture of the player open. Each player that switches it has the
// whole time to itself. One whose playback the server ended meanwhile never opens: the one replacing it is waited for.
@Composable
private fun tvSwitches(controls: PlayerControls): Boolean {
    val player = controls.switchesTv ?: return false
    var settled by remember(player) { mutableStateOf(false) }
    LaunchedEffect(player) {
        delay(TV_SWITCHES_MS)
        snapshotFlow { controls.beingReplaced }.first { !it }
        settled = true
    }
    return !settled
}

// The O over the picture while the film waits for more; its lights fade out when it no longer does.
@Composable
private fun BoxScope.MidFilm(controls: PlayerControls, waiting: Boolean, lights: Lights, lift: SubtitleLift) {
    val arrowLoads = controls.arrowLoads
    val showO = controls.showsO(waiting)
    var shown by remember { mutableStateOf(false) }
    val waitCenter = remember { WaitOCenter() }
    if (arrowLoads) {
        shown = false
        waitCenter.reset()
        return
    }
    if (showO) {
        SideEffect {
            shown = true
            controls.onOShown()
        }
    }
    if (!showO && !shown) {
        waitCenter.reset()
        return
    }
    // The box sits at the top of the screen and holds the O at its vertical middle, clear of panels and subtitle lines.
    val clear = clearedBoxHeight(controls, lift, waitCenter, checkSubtitles = showO)
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(clear)) {
        if (showO) {
            WaitingO(Behind.Hairline, lights)
        } else {
            Opens(FilmStart.LightsOut, lights) { shown = false }
        }
    }
}

@Composable
private fun clearedBoxHeight(
    controls: PlayerControls,
    lift: SubtitleLift,
    waitCenter: WaitOCenter,
    checkSubtitles: Boolean,
): Float {
    val panelClear = 1f - clearedForTheO(controls)
    val screen = LocalWindowInfo.current.containerSize
    if (screen.height <= 0 || screen.width <= 0) return panelClear
    val density = LocalDensity.current
    val halfO = with(density) { O_TALL.toPx() } / 2f
    val halfOW = with(density) { O_WIDE.toPx() } / 2f
    val gap = with(density) { O_CLEAR_GAP.toPx() }
    val picture = lift.picture
    val lines = if (checkSubtitles && picture != null && picture.height > 0f) {
        lift.textBounds.map { box ->
            ScreenRect(
                left = picture.left + box.left * picture.width,
                top = picture.top + box.top * picture.height,
                right = picture.left + box.right * picture.width,
                bottom = picture.top + box.bottom * picture.height,
            )
        }
    } else {
        emptyList()
    }
    val screenH = screen.height.toFloat()
    val screenW = screen.width.toFloat()
    val clearTop = picture?.top?.coerceAtLeast(0f) ?: 0f
    val centerY = waitCenter.resolve(
        panelCenterY = screenH * panelClear / 2f,
        oLeft = screenW / 2f - halfOW,
        oRight = screenW / 2f + halfOW,
        halfO = halfO,
        gap = gap,
        clearTop = clearTop,
        lines = lines,
    )
    return ((2f * centerY) / screenH).coerceIn(0f, 1f)
}

// The share of the screen's foot the O stands clear of. It is taken as the O comes and as a panel opens, closes or
// changes its view; a panel that only changes height leaves the O where it is, unless it would cover part of it.
//
// shortcut: a panel's height is known once it is laid out, so the O follows it a frame later; lay both out together if
// that frame is ever seen.
@Composable
private fun clearedForTheO(controls: PlayerControls): Float {
    val covered = controls.subtitlesCovered()
    val screen = LocalWindowInfo.current.containerSize.height
    if (screen <= 0) return covered
    val halfTheO = with(LocalDensity.current) { O_TALL.toPx() } / 2 / screen
    val clearance = remember(controls.shown, controls.infoCoversTechnical) { Clearance(covered) }
    return clearance.under(covered, halfTheO)
}

// What the O was last placed clear of, all in shares of the screen's height.
internal class Clearance(private var share: Float) {
    fun under(covered: Float, halfTheO: Float): Float {
        val middle = (1f - share) / 2
        if (middle + halfTheO > 1f - covered) share = covered
        return share
    }
}

internal data class ScreenRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

// Keeps the O clear of any text line within `gap` px during one wait, moving straight to the middle of the clear
// picture above the line and never dropping back down until the wait ends.
internal class WaitOCenter {
    private var raisedToY: Float? = null

    fun reset() {
        raisedToY = null
    }

    fun resolve(
        panelCenterY: Float,
        oLeft: Float,
        oRight: Float,
        halfO: Float,
        gap: Float,
        clearTop: Float,
        lines: List<ScreenRect>,
    ): Float {
        val start = raisedToY?.let { minOf(it, panelCenterY) } ?: panelCenterY
        var center = start
        val minCenter = gap + halfO
        while (true) {
            val hit = lines
                .filter { line ->
                    line.right + gap > oLeft &&
                        line.left - gap < oRight &&
                        line.bottom + gap > center - halfO &&
                        line.top - gap < center + halfO
                }
                .minByOrNull { it.top }
                ?: break
            val middle = (clearTop + hit.top) / 2f
            val target = minOf(middle, hit.top - gap - halfO).coerceAtLeast(minCenter)
            if (target >= center) break
            center = target
        }
        if (center < start) raisedToY = center
        return center
    }
}

// The frame the lights were last drawn at, kept as one O gives way to the next, so that they never jump.
internal class Lights {
    var frameMs by mutableLongStateOf(0L)
}

// The O, its lights turning, at the center of what holds it. Screen readers hear "Loading" as it appears. The lab shows it on
// demand, to check it over a picture that never waits.
@Composable
internal fun BoxScope.WaitingO(behind: Behind, lights: Lights = remember { Lights() }) {
    TurningO(behind, lights, Modifier.saysLoading())
}

@Composable
private fun Modifier.saysLoading(): Modifier {
    val loading = sharedWords(SharedR.string.state_loading)
    return semantics {
        contentDescription = loading
        liveRegion = LiveRegionMode.Polite
    }
}

// `crossfades`: a crossfade follows, so the O waits as that begins.
@Composable
private fun BoxScope.TurningO(behind: Behind, lights: Lights, modifier: Modifier = Modifier, crossfades: Boolean = false) {
    // The frame clock, not an animation: with reduced motion animations end at once, and the lights still turn.
    LaunchedEffect(lights) {
        while (true) lights.frameMs = withInfiniteAnimationFrameMillis { it }
    }
    val o = rememberTheO()
    Canvas(modifier.align(Alignment.Center).size(O_WIDE, O_TALL).semantics { theOTurns = Unit }) {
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
    private val longestFrameMs = if (start.holds == Holds.Always) LONGEST_FRAME_MS else Long.MAX_VALUE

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
