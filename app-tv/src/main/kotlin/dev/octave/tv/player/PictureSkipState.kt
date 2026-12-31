package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow

internal const val SKIP_HIDE_AFTER_MS = 1_500L
internal const val SKIP_FADE_MS = 150L
internal const val SKIP_LOADING_AFTER_MS = 300L
internal const val SKIP_AWAIT_GRACE_MS = 300L

// Press turn: one 360 deg ease-out turn capped at 540 deg/s.
// For f(t) = 1 - (1 - t)^1.5, f'(0) = 1.5, so 1.5 * 360 / 1.0 s = 540 deg/s peak.
internal const val SKIP_PRESS_TURN_MS = 1_000L
private const val SKIP_PRESS_EASE_POWER = 1.5
private const val MIN_QUEUED_TURN_DEG = 90f
private const val MIN_PRESS_TURN_MS = 300L
internal const val SKIP_LOADING_DEG_PER_SEC = 450f
internal const val SKIP_REDUCED_PULSE_PERIOD_MS = 1_600L

private const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60_000L
private const val TEN_MINUTES_MS = 600_000L

private const val STEP_SPEED_1_MS = 10_000L
private const val STEP_SPEED_2_MS = 30_000L
private const val STEP_SPEED_3_MS = 60_000L

private const val MIN_PULSE_ALPHA = 0.55f

private val HOLD_DEG_PER_SEC = floatArrayOf(0f, 360f, 540f, 720f)

internal fun formatSkipDistance(distanceMs: Long): String {
    val clamped = abs(distanceMs)
    if (clamped < MINUTE_MS) return (clamped / SECOND_MS).toString()
    return clockOf(clamped)
}

internal fun skipNumberSizePx(distanceMs: Long): Int {
    val clamped = abs(distanceMs)
    return when {
        clamped < MINUTE_MS -> 46
        clamped < TEN_MINUTES_MS -> 37
        else -> 30
    }
}

internal fun stepForSpeed(speed: Int): Long = when (speed) {
    1 -> STEP_SPEED_1_MS
    2 -> STEP_SPEED_2_MS
    3 -> STEP_SPEED_3_MS
    else -> STEP_SPEED_1_MS
}

// Monotonic stepped distance for a hold on the picture, snapping to 10 s / 30 s / 1 min steps except at the title's
// start or end, where it stops at the exact distance really moved.
internal fun steppedHoldDistance(
    rawTotalMs: Long,
    currentDistanceMs: Long,
    speed: Int,
    maxDistanceMs: Long,
): Long {
    if (rawTotalMs >= maxDistanceMs) return maxDistanceMs
    val step = stepForSpeed(speed)
    val snapped = (rawTotalMs / step) * step
    return maxOf(currentDistanceMs, snapped).coerceAtMost(maxDistanceMs)
}

internal data class SkipReadout(val forward: Boolean, val distanceMs: Long, val targetMs: Long)

internal sealed class PictureSkipPhase {
    data object Hidden : PictureSkipPhase()
    data class Showing(val readout: SkipReadout) : PictureSkipPhase()
    data class Holding(val readout: SkipReadout, val speed: Int) : PictureSkipPhase()
    data class Loading(val readout: SkipReadout, val rose: Boolean) : PictureSkipPhase()
    data class Fading(val readout: SkipReadout, val rose: Boolean) : PictureSkipPhase()
}

internal sealed class ArrowTurn {
    data object Rest : ArrowTurn()
    data class Press(val startAngle: Float, val targetAngle: Float, val elapsedMs: Long, val durationMs: Long) : ArrowTurn()
    data class Hold(val speed: Int) : ArrowTurn()
    data object Loading : ArrowTurn()
    data class Finishing(val targetAngle: Float) : ArrowTurn()
}

// Snapshot of the picture skip arrow for Compose tests and semantics.
internal data class SkipArrowSnapshot(
    val forward: Boolean,
    val distanceMs: Long,
    val targetMs: Long,
    val rose: Boolean,
    val holding: Boolean,
    val speed: Int,
)

// Observable state for skipping on the TV picture. Rotation and fade alpha live on separate float states read only in
// the draw phase so turning never recomposes the player.
internal class PictureSkipState {
    var phase by mutableStateOf<PictureSkipPhase>(PictureSkipPhase.Hidden)
        private set

    // Read only inside Canvas / graphicsLayer draw lambdas to avoid per-frame recomposition.
    var angle by mutableFloatStateOf(0f)
        private set
    var alpha by mutableFloatStateOf(0f)
        private set

    // True from when a picture skip seeks until the wait ends, the grace window expires without buffering, or the bar
    // takes over.
    var awaitingPicture by mutableStateOf(false)
        private set

    // True once the bar takes over from a rose loading arrow so the O appears immediately without waiting again.
    var handedOverToO by mutableStateOf(false)

    // Position the current accumulated count is measured from.
    private var anchorMs by mutableLongStateOf(0L)
    private var durationMs by mutableLongStateOf(0L)

    // Whether the viewer is currently holding a key on the picture.
    private var keyDown = false

    // Whether we saw buffering after the most recent seek.
    private var sawBuffering = false

    // Clocks tracked relative to frame timestamps supplied by the animation loop.
    private var idleMs = 0L
    private var fadeMs = 0L
    private var waitMs = 0L
    private var pulseMs = 0L
    private var lastFrameMs: Long? = null
    private var turn: ArrowTurn = ArrowTurn.Rest

    val visible: Boolean get() = phase !is PictureSkipPhase.Hidden
    val rose: Boolean
        get() = when (val current = phase) {
            is PictureSkipPhase.Loading -> current.rose
            is PictureSkipPhase.Fading -> current.rose
            else -> false
        }

    // True while this arrow owns loading on screen instead of the O.
    val loadsOnPicture: Boolean get() = awaitingPicture && visible

    private val readout: SkipReadout?
        get() = when (val current = phase) {
            PictureSkipPhase.Hidden -> null
            is PictureSkipPhase.Showing -> current.readout
            is PictureSkipPhase.Holding -> current.readout
            is PictureSkipPhase.Loading -> current.readout
            is PictureSkipPhase.Fading -> current.readout
        }

    val snapshot: SkipArrowSnapshot?
        get() = when (val current = phase) {
            PictureSkipPhase.Hidden -> null
            is PictureSkipPhase.Showing ->
                SkipArrowSnapshot(current.readout.forward, current.readout.distanceMs, current.readout.targetMs, rose = false, holding = false, speed = 0)
            is PictureSkipPhase.Holding ->
                SkipArrowSnapshot(current.readout.forward, current.readout.distanceMs, current.readout.targetMs, rose = false, holding = true, speed = current.speed)
            is PictureSkipPhase.Loading ->
                SkipArrowSnapshot(current.readout.forward, current.readout.distanceMs, current.readout.targetMs, rose = current.rose, holding = false, speed = 0)
            is PictureSkipPhase.Fading ->
                SkipArrowSnapshot(current.readout.forward, current.readout.distanceMs, current.readout.targetMs, rose = current.rose, holding = false, speed = 0)
        }

    val currentDistanceMs: Long get() = readout?.distanceMs ?: 0L
    val holdAnchorMs: Long get() = anchorMs

    // Starts a key press on the picture (or accumulates onto the existing count in the same direction).
    // If a previous key was still down (an unsought hold preview), starts from the real player position so the count
    // and landing always agree. Preserves an active loading state so the O never flashes beside the arrow.
    fun beginPress(forward: Boolean, skipMs: Long, fallbackPositionMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return fallbackPositionMs
        this.durationMs = durationMs
        val current = readout
        val sameDirection = current?.forward == forward
        val from = (if (keyDown) fallbackPositionMs else (current?.targetMs ?: fallbackPositionMs)).coerceIn(0L, durationMs)
        if (!sameDirection || keyDown) {
            anchorMs = from
            if (!sameDirection && !rose) {
                angle = 0f
                turn = ArrowTurn.Rest
            }
        }
        val target = (from + if (forward) skipMs else -skipMs).coerceIn(0L, durationMs)
        val distance = abs(target - anchorMs)
        val keepLoading = awaitingPicture || sawBuffering || rose
        keyDown = true
        if (!keepLoading) {
            awaitingPicture = false
            sawBuffering = false
            waitMs = 0L
            pulseMs = 0L
        }
        handedOverToO = false
        idleMs = 0L
        fadeMs = 0L
        lastFrameMs = null
        alpha = 1f
        val next = SkipReadout(forward, distance, target)
        phase = if (keepLoading && rose) {
            PictureSkipPhase.Loading(next, rose = true)
        } else {
            PictureSkipPhase.Showing(next)
        }
        queuePressTurn()
        return target
    }

    // Handles an immediate press such as system Rewind or Fast forward when the bar is hidden.
    fun mediaPress(forward: Boolean, skipMs: Long, fallbackPositionMs: Long, durationMs: Long): Long {
        val target = beginPress(forward, skipMs, fallbackPositionMs, durationMs)
        onSeeked(target)
        return target
    }

    // Updates the displayed arrow count and line target during a hold from the single stepped distance computed by
    // SeekHoldState. Keeps rose loading active if an earlier skip is still buffering.
    fun updateHold(forward: Boolean, distanceMs: Long, targetMs: Long, speed: Int) {
        if (durationMs <= 0L) return
        idleMs = 0L
        fadeMs = 0L
        val next = SkipReadout(forward, distanceMs, targetMs)
        if (rose) {
            phase = PictureSkipPhase.Loading(next, rose = true)
            turn = ArrowTurn.Loading
            return
        }
        alpha = 1f
        phase = PictureSkipPhase.Holding(next, speed)
        turn = ArrowTurn.Hold(speed)
    }

    // Called once the picture seek is dispatched with the place actually sought, so arrow and line always match it.
    // Preserves an ongoing slow load so there is never a gap without a loading mark.
    fun onSeeked(soughtMs: Long, fallbackForward: Boolean? = null, fallbackAnchorMs: Long? = null) {
        val current = readout ?: if (fallbackForward != null && fallbackAnchorMs != null) {
            SkipReadout(fallbackForward, abs(soughtMs - fallbackAnchorMs), soughtMs)
        } else {
            return
        }
        val anchor = if (readout != null) anchorMs else (fallbackAnchorMs ?: anchorMs)
        anchorMs = anchor
        val clamped = if (durationMs > 0L) soughtMs.coerceIn(0L, durationMs) else soughtMs
        val distance = abs(clamped - anchor)
        val next = SkipReadout(current.forward, distance, clamped)
        val keepLoading = awaitingPicture || sawBuffering || rose
        keyDown = false
        awaitingPicture = true
        idleMs = 0L
        fadeMs = 0L
        if (!keepLoading) {
            sawBuffering = false
            waitMs = 0L
            pulseMs = 0L
            alpha = 1f
        }
        if (rose) {
            phase = PictureSkipPhase.Loading(next, rose = true)
            turn = ArrowTurn.Loading
            return
        }
        if (turn is ArrowTurn.Hold) {
            turn = ArrowTurn.Rest
            finishCurrentTurn()
        }
        phase = if (keepLoading && sawBuffering) {
            PictureSkipPhase.Loading(next, rose = false)
        } else {
            PictureSkipPhase.Showing(next)
        }
    }

    // Cancels the skip immediately with no fade (Back while holding, unheard key, bar opening, or another seek).
    fun cancel() {
        keyDown = false
        awaitingPicture = false
        sawBuffering = false
        idleMs = 0L
        fadeMs = 0L
        waitMs = 0L
        pulseMs = 0L
        lastFrameMs = null
        alpha = 0f
        angle = 0f
        turn = ArrowTurn.Rest
        phase = PictureSkipPhase.Hidden
    }

    // Clears everything including any O handover when a new player opens or playback fails.
    fun reset() {
        cancel()
        handedOverToO = false
    }

    // Hides the arrow at once when the bar or a panel opens. Hands loading over to the O immediately if the arrow had
    // already turned rose.
    fun dismissForBar(loading: Boolean) {
        val handOver = rose && loading
        cancel()
        handedOverToO = handOver
    }

    // Advances clocks, rotation, loading state, and fade by one frame timestamp.
    fun frame(atMs: Long, loading: Boolean, reducedMotion: Boolean) {
        if (phase is PictureSkipPhase.Hidden) {
            lastFrameMs = null
            return
        }
        val dtMs = lastFrameMs?.let { (atMs - it).coerceAtLeast(0L) } ?: 0L
        lastFrameMs = atMs
        if (dtMs == 0L && pulseMs == 0L && idleMs == 0L && waitMs == 0L) {
            if (reducedMotion) angle = 0f
            return
        }

        if (keyDown) {
            advanceWhileKeyDown(dtMs, loading, reducedMotion)
            return
        }

        if (awaitingPicture) {
            advanceAwaiting(dtMs, loading, reducedMotion)
            return
        }

        idleMs += dtMs
        advanceTurn(dtMs, reducedMotion)

        val current = phase
        if (current is PictureSkipPhase.Loading) {
            if (turn !is ArrowTurn.Finishing) {
                phase = PictureSkipPhase.Showing(current.readout)
            } else {
                return
            }
        }

        if (idleMs >= SKIP_HIDE_AFTER_MS) {
            startOrAdvanceFade(dtMs, reducedMotion)
        }
    }

    private fun advanceWhileKeyDown(dtMs: Long, loading: Boolean, reducedMotion: Boolean) {
        if (awaitingPicture) {
            if (loading) {
                if (advanceBuffering(dtMs, reducedMotion)) return
            } else if (sawBuffering || rose) {
                finishBuffering(reducedMotion)
                readout?.let { phase = PictureSkipPhase.Showing(it) }
            }
        }
        advanceTurn(dtMs, reducedMotion)
    }

    private fun advanceAwaiting(dtMs: Long, loading: Boolean, reducedMotion: Boolean) {
        idleMs += dtMs
        if (loading) {
            if (!advanceBuffering(dtMs, reducedMotion)) {
                alpha = 1f
                advanceTurn(dtMs, reducedMotion)
            }
            return
        }

        if (sawBuffering) {
            finishBuffering(reducedMotion)
            val current = readout ?: return
            phase = if (turn is ArrowTurn.Finishing) {
                PictureSkipPhase.Loading(current, rose = false)
            } else {
                PictureSkipPhase.Showing(current)
            }
            return
        }

        // No buffering observed yet; stop awaiting after a short grace period so a later stall shows the O.
        waitMs += dtMs
        advanceTurn(dtMs, reducedMotion)
        if (waitMs >= SKIP_AWAIT_GRACE_MS) {
            awaitingPicture = false
        }
    }

    private fun advanceBuffering(dtMs: Long, reducedMotion: Boolean): Boolean {
        sawBuffering = true
        waitMs += dtMs
        val isRose = waitMs >= SKIP_LOADING_AFTER_MS
        val current = readout ?: return false
        phase = PictureSkipPhase.Loading(current, rose = isRose)
        if (isRose) {
            turn = ArrowTurn.Loading
            advanceRose(dtMs, reducedMotion)
        }
        return isRose
    }

    private fun finishBuffering(reducedMotion: Boolean) {
        awaitingPicture = false
        sawBuffering = false
        waitMs = 0L
        pulseMs = 0L
        alpha = 1f
        if (rose) {
            if (reducedMotion) {
                angle = 0f
                turn = ArrowTurn.Rest
            } else {
                finishCurrentTurn()
            }
        }
    }

    private fun advanceRose(dtMs: Long, reducedMotion: Boolean) {
        if (reducedMotion) {
            angle = 0f
            pulseMs += dtMs
            val wave = (1.0 + cos(2.0 * PI * pulseMs / SKIP_REDUCED_PULSE_PERIOD_MS)) / 2.0
            alpha = MIN_PULSE_ALPHA + (1f - MIN_PULSE_ALPHA) * wave.toFloat()
        } else {
            alpha = 1f
            advanceTurn(dtMs, reducedMotion = false)
        }
    }

    private fun startOrAdvanceFade(dtMs: Long, reducedMotion: Boolean) {
        if (reducedMotion) {
            cancel()
            return
        }
        val current = readout ?: return
        val wasRose = rose
        if (phase !is PictureSkipPhase.Fading) {
            fadeMs = 0L
            phase = PictureSkipPhase.Fading(current, rose = wasRose)
        } else {
            fadeMs += dtMs
        }
        val progress = (fadeMs.toFloat() / SKIP_FADE_MS).coerceIn(0f, 1f)
        alpha = 1f - progress
        if (progress >= 1f) {
            cancel()
        }
    }

    // Aims press turns at an exact multiple of 360 deg so rapid presses never snap at the end and never queue more than
    // about one extra turn.
    private fun queuePressTurn() {
        if (turn is ArrowTurn.Loading) return
        val normalized = ((angle % 360f) + 360f) % 360f
        angle = normalized
        val base = (floor(normalized / 360f) + 1f) * 360f
        val target = if (base - normalized < MIN_QUEUED_TURN_DEG) base + 360f else base
        val span = target - normalized
        val duration = (SKIP_PRESS_TURN_MS * (span / 360f)).toLong().coerceAtLeast(MIN_PRESS_TURN_MS)
        turn = ArrowTurn.Press(startAngle = normalized, targetAngle = target, elapsedMs = 0L, durationMs = duration)
    }

    private fun finishCurrentTurn() {
        val remainder = ((angle % 360f) + 360f) % 360f
        if (remainder < 1f || remainder > 359f) {
            angle = 0f
            turn = ArrowTurn.Rest
        } else {
            turn = ArrowTurn.Finishing(angle + (360f - remainder))
        }
    }

    private fun advanceTurn(dtMs: Long, reducedMotion: Boolean) {
        if (reducedMotion) {
            angle = 0f
            if (turn !is ArrowTurn.Loading) turn = ArrowTurn.Rest
            return
        }
        when (val current = turn) {
            ArrowTurn.Rest -> Unit
            is ArrowTurn.Press -> {
                val nextElapsed = (current.elapsedMs + dtMs).coerceAtMost(current.durationMs)
                val fraction = nextElapsed.toDouble() / current.durationMs
                val eased = (1.0 - (1.0 - fraction).pow(SKIP_PRESS_EASE_POWER)).toFloat()
                angle = current.startAngle + (current.targetAngle - current.startAngle) * eased
                if (nextElapsed >= current.durationMs) {
                    angle = current.targetAngle % 360f
                    turn = ArrowTurn.Rest
                } else {
                    turn = current.copy(elapsedMs = nextElapsed)
                }
            }
            is ArrowTurn.Hold -> {
                val speed = current.speed.coerceIn(0, HOLD_DEG_PER_SEC.lastIndex)
                angle = (angle + HOLD_DEG_PER_SEC[speed] * dtMs / SECOND_MS) % 360f
            }
            ArrowTurn.Loading -> {
                angle = (angle + SKIP_LOADING_DEG_PER_SEC * dtMs / SECOND_MS) % 360f
            }
            is ArrowTurn.Finishing -> {
                val next = angle + SKIP_LOADING_DEG_PER_SEC * dtMs / SECOND_MS
                if (next >= current.targetAngle) {
                    angle = 0f
                    turn = ArrowTurn.Rest
                } else {
                    angle = next
                }
            }
        }
    }
}
