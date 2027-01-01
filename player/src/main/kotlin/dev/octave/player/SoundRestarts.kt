package dev.octave.player

import android.os.Handler
import android.os.Looper

// A TV changing its picture mode can drop its HDMI sound several times within a second, and each drop kills the sound
// output. Media3 opens it again at most once before playback is ready, and not at all before any sound was written.
// shortcut: three restarts, unmeasured; one TV dropped its sound three times in a second. Tune it on more TVs.
private const val SOUND_RESTARTS = 3

// An output opened before the sound is back dies like the last, so restarts made at once are all spent within a second.
// shortcut: unmeasured; three waits ride out about three seconds without sound. Tune it on more TVs.
private const val RESTARTS_AFTER_MS = 1_000L

/**
 * Starts playback again with [onRestart], a moment after its sound output died, and only so often; the count comes back
 * once sound plays. Main thread only.
 */
internal class SoundRestarts(onRestart: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val restart = Runnable(onRestart)
    private var left = SOUND_RESTARTS

    /** Whether the sound output has died and no sound has played since. */
    var away = false
        private set

    /** Whether it starts again after [errorCode]: only for a dead sound output, and only while restarts are left. */
    fun take(errorCode: Int): Boolean {
        if (failureFor(errorCode) != PlayerFailure.AUDIO_OUTPUT_FAILED || left == 0) return false
        left--
        away = true
        handler.postDelayed(restart, RESTARTS_AFTER_MS)
        return true
    }

    /** Another sound is to play: it gets its own restarts. */
    fun refill() {
        left = SOUND_RESTARTS
    }

    fun soundPlays() {
        away = false
        refill()
    }

    /** Does not start again after all: another film loads, or the player is let go. */
    fun stop() {
        handler.removeCallbacks(restart)
        away = false
    }
}
