package dev.octave.player

// A TV changing its picture mode can drop its HDMI sound several times within a second, and each drop kills the sound
// output. Media3 opens it again at most once before playback is ready, and not at all before any sound was written.
// shortcut: three restarts, unmeasured; one TV dropped its sound three times in a second. Tune it on more TVs.
private const val SOUND_RESTARTS = 3

/** How often playback may start again after its sound output died; the count comes back once sound plays. */
internal class SoundRestarts {
    private var left = SOUND_RESTARTS

    /** Whether to start again after [errorCode]: only for a dead sound output, and only while restarts are left. */
    fun take(errorCode: Int): Boolean {
        if (failureFor(errorCode) != PlayerFailure.AUDIO_OUTPUT_FAILED || left == 0) return false
        left--
        return true
    }

    fun refill() {
        left = SOUND_RESTARTS
    }
}
