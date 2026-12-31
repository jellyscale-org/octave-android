package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

internal const val SKIP_HIDE_AFTER_MS = 1_500L
internal const val SKIP_LOADING_AFTER_MS = 300L
internal const val SKIP_AWAIT_GRACE_MS = 300L

private const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60_000L
private const val TEN_MINUTES_MS = 600_000L
private const val STEP_SPEED_1_MS = 10_000L
private const val STEP_SPEED_2_MS = 30_000L
private const val STEP_SPEED_3_MS = 60_000L

internal fun formatSkipDistance(distanceMs: Long): String {
    val clamped = abs(distanceMs)
    return if (clamped < MINUTE_MS) (clamped / SECOND_MS).toString() else clockOf(clamped)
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
    2 -> STEP_SPEED_2_MS
    3 -> STEP_SPEED_3_MS
    else -> STEP_SPEED_1_MS
}

// Monotonic stepped distance for a hold on the picture, snapping to 10 s / 30 s / 1 min steps except at the title's
// start or end, where it stops at the exact distance really moved.
internal fun steppedHoldDistance(rawTotalMs: Long, currentDistanceMs: Long, speed: Int, maxDistanceMs: Long): Long {
    if (rawTotalMs >= maxDistanceMs) return maxDistanceMs
    val step = stepForSpeed(speed)
    return maxOf(currentDistanceMs, (rawTotalMs / step) * step).coerceAtMost(maxDistanceMs)
}

internal data class SkipReadout(val forward: Boolean, val anchorMs: Long, val targetMs: Long) {
    val distanceMs: Long get() = abs(targetMs - anchorMs)
}

internal sealed class SkipDisplay {
    data object Hidden : SkipDisplay()
    data class Showing(val readout: SkipReadout) : SkipDisplay()
    data class Holding(val readout: SkipReadout, val speed: Int) : SkipDisplay()
    data class Fading(val readout: SkipReadout) : SkipDisplay()
}

internal sealed class SkipLoading {
    data object None : SkipLoading()
    data object Grace : SkipLoading()
    data class Buffering(val rose: Boolean = false) : SkipLoading()
    data object FinishingTurn : SkipLoading()
}

internal data class SkipArrowSnapshot(
    val forward: Boolean,
    val distanceMs: Long,
    val targetMs: Long,
    val rose: Boolean,
    val holding: Boolean,
    val speed: Int,
)

// Observable display and loading state for skipping on the TV picture.
// Press ownership, anchor math, and hold stepping live in SeekHoldState so display and seek never disagree.
internal class PictureSkipState {
    private val clock = PictureSkipClock()

    var display by mutableStateOf<SkipDisplay>(SkipDisplay.Hidden)
        private set
    var loadingState by mutableStateOf<SkipLoading>(SkipLoading.None)
        private set

    // True once the bar takes over from a rose loading arrow so the O appears immediately without waiting again.
    var handedOverToO by mutableStateOf(false)

    // Read only inside Canvas / graphicsLayer draw lambdas to avoid per-frame recomposition.
    val angle: Float get() = clock.angle
    val alpha: Float get() = clock.alpha

    private var keyDown = false
    private var idleMs = 0L
    private var loadingMs = 0L
    private var lastFrameMs: Long? = null

    val visible: Boolean get() = display !is SkipDisplay.Hidden
    val rose: Boolean get() = (loadingState as? SkipLoading.Buffering)?.rose == true

    // True while this arrow owns loading on screen instead of the O.
    val loadsOnPicture: Boolean
        get() = visible && (loadingState is SkipLoading.Grace || loadingState is SkipLoading.Buffering)

    val readout: SkipReadout?
        get() = when (val current = display) {
            SkipDisplay.Hidden -> null
            is SkipDisplay.Showing -> current.readout
            is SkipDisplay.Holding -> current.readout
            is SkipDisplay.Fading -> current.readout
        }

    val currentDistanceMs: Long get() = readout?.distanceMs ?: 0L

    val snapshot: SkipArrowSnapshot?
        get() {
            val current = readout ?: return null
            val holding = display as? SkipDisplay.Holding
            return SkipArrowSnapshot(
                forward = current.forward,
                distanceMs = current.distanceMs,
                targetMs = current.targetMs,
                rose = rose,
                holding = holding != null,
                speed = if (holding != null && !rose) holding.speed else 0,
            )
        }

    fun onPressStarted(readout: SkipReadout, directionChanged: Boolean, loading: Boolean) {
        if (directionChanged && !rose) clock.resetAngle()
        keyDown = true
        idleMs = 0L
        if (display is SkipDisplay.Hidden) lastFrameMs = null
        clock.show()
        when {
            loadingState is SkipLoading.Buffering -> Unit
            loading -> beginLoadingIfNeeded()
            loadingState is SkipLoading.FinishingTurn -> {
                loadingMs = 0L
                loadingState = SkipLoading.None
            }
        }
        handedOverToO = false
        display = SkipDisplay.Showing(readout)
        if (!rose) clock.queuePressTurn()
    }

    fun onHoldFrame(readout: SkipReadout, speed: Int) {
        // Never resurrect the arrow after the bar or a panel dismissed it.
        if (display is SkipDisplay.Hidden) return
        idleMs = 0L
        display = SkipDisplay.Holding(readout, speed)
        if (rose) return clock.startLoading()
        clock.show()
        clock.setHoldSpeed(speed)
    }

    fun onSeeked(readout: SkipReadout, loading: Boolean) {
        val wasHidden = display is SkipDisplay.Hidden
        keyDown = false
        idleMs = 0L
        if (wasHidden) lastFrameMs = null
        when {
            loadingState is SkipLoading.Buffering && (loading || rose) -> if (rose) clock.startLoading()
            loading -> beginLoadingIfNeeded()
            else -> {
                // Every seek starts its own full grace time so a stall soon after still turns the arrow rose.
                loadingMs = 0L
                loadingState = SkipLoading.Grace
                clock.show()
            }
        }
        handedOverToO = false
        display = SkipDisplay.Showing(readout)
        if (wasHidden) {
            if (!rose) clock.queuePressTurn()
        } else if (!rose && clock.isHoldingTurn) {
            clock.finishTurn(reducedMotion = false)
        }
    }

    fun onImmediateSkip(readout: SkipReadout, directionChanged: Boolean, loading: Boolean) {
        onPressStarted(readout, directionChanged, loading)
        onSeeked(readout, loading)
    }

    // Cancels the skip immediately with no fade. Hands loading over to the O only when already rose and still loading.
    fun cancel(loading: Boolean = false) {
        val handOver = rose && loading
        keyDown = false
        idleMs = 0L
        lastFrameMs = null
        loadingMs = 0L
        loadingState = SkipLoading.None
        display = SkipDisplay.Hidden
        clock.reset()
        if (handOver) handedOverToO = true
    }

    fun dismissForBar(loading: Boolean) = cancel(loading)

    fun onOShown(loading: Boolean) {
        if (!loadsOnPicture && visible) cancel(loading = false)
        if (loading) handedOverToO = true
    }

    fun reset() {
        cancel(loading = false)
        handedOverToO = false
    }

    fun frame(atMs: Long, loading: Boolean, reducedMotion: Boolean) {
        if (display is SkipDisplay.Hidden) {
            lastFrameMs = null
            return
        }
        val dtMs = lastFrameMs?.let { (atMs - it).coerceAtLeast(0L) } ?: 0L
        lastFrameMs = atMs
        if (!keyDown) idleMs += dtMs
        when (val load = loadingState) {
            SkipLoading.Grace -> {
                if (loading) {
                    loadingMs = 0L
                    return advanceBuffering(dtMs, alreadyRose = false, reducedMotion)
                }
                loadingMs += dtMs
                if (loadingMs >= SKIP_AWAIT_GRACE_MS) {
                    loadingMs = 0L
                    loadingState = SkipLoading.None
                }
                clock.advanceTurn(dtMs, reducedMotion)
            }
            is SkipLoading.Buffering -> {
                if (loading) return advanceBuffering(dtMs, load.rose, reducedMotion)
                finishBuffering(load.rose, dtMs, reducedMotion)
            }
            SkipLoading.FinishingTurn -> {
                if (loading) {
                    loadingMs = 0L
                    return advanceBuffering(dtMs, alreadyRose = false, reducedMotion)
                }
                clock.advanceTurn(dtMs, reducedMotion)
                if (clock.isFinishing) return
                loadingMs = 0L
                loadingState = SkipLoading.None
                if (!keyDown && idleMs >= SKIP_HIDE_AFTER_MS) advanceHideFade(dtMs, reducedMotion)
            }
            SkipLoading.None -> {
                if (keyDown && loading) {
                    loadingMs = 0L
                    return advanceBuffering(dtMs, alreadyRose = false, reducedMotion)
                }
                clock.advanceTurn(dtMs, reducedMotion)
                if (!keyDown && idleMs >= SKIP_HIDE_AFTER_MS) advanceHideFade(dtMs, reducedMotion)
            }
        }
    }

    private fun beginLoadingIfNeeded() {
        val alreadyRose = handedOverToO
        loadingMs = if (alreadyRose) SKIP_LOADING_AFTER_MS else 0L
        loadingState = SkipLoading.Buffering(rose = alreadyRose)
        if (alreadyRose) clock.startLoading() else clock.show()
    }

    private fun finishBuffering(wasRose: Boolean, dtMs: Long, reducedMotion: Boolean) {
        clock.resetPulse()
        loadingMs = 0L
        if (keyDown) {
            loadingState = SkipLoading.None
            (display as? SkipDisplay.Holding)?.let { clock.setHoldSpeed(it.speed) }
            clock.advanceTurn(dtMs, reducedMotion)
        } else if (wasRose && !reducedMotion) {
            clock.finishTurn(reducedMotion = false)
            loadingState = if (clock.isFinishing) SkipLoading.FinishingTurn else SkipLoading.None
        } else {
            if (wasRose) clock.resetAngle()
            loadingState = SkipLoading.None
        }
    }

    private fun advanceBuffering(dtMs: Long, alreadyRose: Boolean, reducedMotion: Boolean) {
        loadingMs += dtMs
        val isRose = alreadyRose || loadingMs >= SKIP_LOADING_AFTER_MS
        val next = SkipLoading.Buffering(rose = isRose)
        if (loadingState != next) loadingState = next
        if (isRose) {
            clock.startLoading()
            clock.advanceRose(dtMs, reducedMotion)
        } else {
            clock.show()
            clock.advanceTurn(dtMs, reducedMotion)
        }
    }

    private fun advanceHideFade(dtMs: Long, reducedMotion: Boolean) {
        val startingFade = display !is SkipDisplay.Fading
        if (startingFade) readout?.let { display = SkipDisplay.Fading(it) }
        if (clock.advanceFade(dtMs, reducedMotion, startingFade)) cancel(loading = false)
    }
}
