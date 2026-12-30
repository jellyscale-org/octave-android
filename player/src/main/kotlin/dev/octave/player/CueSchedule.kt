package dev.octave.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import kotlin.math.ceil

// Position reports are estimates, so a wake can come a little early: it then waits this long rather than spin.
private const val SHORTEST_WAIT_MS = 10L

// The film keeps the time of its sound, which can drift from the device's clock over a long wait.
private const val LONGEST_WAIT_MS = 10_000L

private val SHOWING_STATES = setOf(Player.STATE_BUFFERING, Player.STATE_READY)

/**
 * Schedules a subtitle timeline's [sync] on the main looper. Only while [chosen] and the player is in a showing state
 * does it call [update] with the current position and whether playback is moving; while playing, it wakes again at
 * the next cue change returned by [update]. Otherwise it calls [clear].
 */
internal class CueSchedule(
    private val player: Player,
    private val clear: () -> Unit,
    private val update: (positionMs: Long, playing: Boolean) -> Long?,
) {
    private val main = Handler(Looper.getMainLooper())
    private val wake = Runnable(::sync)

    var chosen = false
        set(value) {
            field = value
            sync()
        }

    fun sync() {
        cancel()
        if (!chosen || player.playbackState !in SHOWING_STATES) return clear()
        val position = player.currentPosition
        val next = update(position, player.isPlaying) ?: return
        main.postDelayed(wake, player.waitFor(next - position))
    }

    fun post(work: () -> Unit) {
        main.post(work)
    }

    fun cancel() {
        main.removeCallbacks(wake)
    }

    fun cancelAll() {
        main.removeCallbacksAndMessages(null)
    }
}

/** How long the device's clock waits for the film to play on [filmMs]. */
private fun Player.waitFor(filmMs: Long): Long =
    ceil(filmMs / playbackParameters.speed.toDouble()).toLong().coerceIn(SHORTEST_WAIT_MS, LONGEST_WAIT_MS)
