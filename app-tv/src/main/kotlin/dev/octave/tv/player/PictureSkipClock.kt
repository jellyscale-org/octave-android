package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow

internal const val SKIP_FADE_MS = 150L
// Press turn: one 360 deg ease-out turn capped at 540 deg/s (1.5 * 360 / 1.0 s = 540 deg/s peak).
internal const val SKIP_PRESS_TURN_MS = 1_000L
private const val SKIP_PRESS_EASE_POWER = 1.5
private const val MIN_QUEUED_TURN_DEG = 90f
private const val MIN_PRESS_TURN_MS = 300L
internal const val SKIP_LOADING_DEG_PER_SEC = 450f
internal const val SKIP_REDUCED_PULSE_PERIOD_MS = 1_600L
private const val SECOND_MS = 1_000L
private const val MIN_PULSE_ALPHA = 0.55f
private val HOLD_DEG_PER_SEC = floatArrayOf(0f, 360f, 540f, 720f)

internal sealed class ArrowTurn {
    data object Rest : ArrowTurn()
    data class Press(val startAngle: Float, val targetAngle: Float, val elapsedMs: Long, val durationMs: Long) : ArrowTurn()
    data class Hold(val speed: Int) : ArrowTurn()
    data object Loading : ArrowTurn()
    data class Finishing(val targetAngle: Float) : ArrowTurn()
}

// Draw-phase rotation, pulse, and fade clock for the picture skip arrow.
// Angle and alpha live on separate float states read only in draw lambdas so turning never recomposes the player.
internal class PictureSkipClock {
    var angle by mutableFloatStateOf(0f)
        private set
    var alpha by mutableFloatStateOf(0f)
        private set

    private var fadeMs = 0L
    private var pulseMs = 0L
    private var turn: ArrowTurn = ArrowTurn.Rest

    val isFinishing: Boolean get() = turn is ArrowTurn.Finishing
    val isHoldingTurn: Boolean get() = turn is ArrowTurn.Hold

    fun show() {
        alpha = 1f
        fadeMs = 0L
    }

    fun resetAngle() {
        angle = 0f
        turn = ArrowTurn.Rest
    }

    fun resetPulse() {
        pulseMs = 0L
        alpha = 1f
    }

    fun reset() {
        angle = 0f
        alpha = 0f
        fadeMs = 0L
        pulseMs = 0L
        turn = ArrowTurn.Rest
    }

    // Aims press turns at an exact multiple of 360 deg so rapid presses never snap or queue over about one extra turn.
    fun queuePressTurn() {
        if (turn is ArrowTurn.Loading) return
        val normalized = ((angle % 360f) + 360f) % 360f
        angle = normalized
        val base = (floor(normalized / 360f) + 1f) * 360f
        val target = if (base - normalized < MIN_QUEUED_TURN_DEG) base + 360f else base
        val duration = (SKIP_PRESS_TURN_MS * ((target - normalized) / 360f)).toLong().coerceAtLeast(MIN_PRESS_TURN_MS)
        turn = ArrowTurn.Press(normalized, target, elapsedMs = 0L, durationMs = duration)
    }

    fun setHoldSpeed(speed: Int) {
        turn = ArrowTurn.Hold(speed)
    }

    fun startLoading() {
        turn = ArrowTurn.Loading
    }

    fun finishTurn(reducedMotion: Boolean) {
        if (reducedMotion) return resetAngle()
        val remainder = ((angle % 360f) + 360f) % 360f
        if (remainder < 1f || remainder > 359f) return resetAngle()
        turn = ArrowTurn.Finishing(angle + (360f - remainder))
    }

    fun advanceTurn(dtMs: Long, reducedMotion: Boolean) {
        if (reducedMotion) {
            angle = 0f
            if (turn !is ArrowTurn.Loading) turn = ArrowTurn.Rest
            return
        }
        when (val current = turn) {
            ArrowTurn.Rest -> Unit
            is ArrowTurn.Press -> advancePressTurn(current, dtMs)
            is ArrowTurn.Hold -> {
                val speed = current.speed.coerceIn(0, HOLD_DEG_PER_SEC.lastIndex)
                angle = (angle + HOLD_DEG_PER_SEC[speed] * dtMs / SECOND_MS) % 360f
            }
            ArrowTurn.Loading -> angle = (angle + SKIP_LOADING_DEG_PER_SEC * dtMs / SECOND_MS) % 360f
            is ArrowTurn.Finishing -> {
                val next = angle + SKIP_LOADING_DEG_PER_SEC * dtMs / SECOND_MS
                if (next >= current.targetAngle) resetAngle() else angle = next
            }
        }
    }

    fun advanceRose(dtMs: Long, reducedMotion: Boolean) {
        if (!reducedMotion) {
            alpha = 1f
            return advanceTurn(dtMs, reducedMotion = false)
        }
        angle = 0f
        pulseMs += dtMs
        val wave = (1.0 + cos(2.0 * PI * pulseMs / SKIP_REDUCED_PULSE_PERIOD_MS)) / 2.0
        alpha = MIN_PULSE_ALPHA + (1f - MIN_PULSE_ALPHA) * wave.toFloat()
    }

    // Advances the hide fade and returns true once the arrow should be hidden.
    fun advanceFade(dtMs: Long, reducedMotion: Boolean, startingFade: Boolean): Boolean {
        if (reducedMotion) return true
        fadeMs = if (startingFade) 0L else fadeMs + dtMs
        val progress = (fadeMs.toFloat() / SKIP_FADE_MS).coerceIn(0f, 1f)
        alpha = 1f - progress
        return progress >= 1f
    }

    private fun advancePressTurn(current: ArrowTurn.Press, dtMs: Long) {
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
}
