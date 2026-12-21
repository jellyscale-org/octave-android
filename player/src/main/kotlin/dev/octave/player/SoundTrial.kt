package dev.octave.player

// A sound that starts can lose its output a moment later, as one passed through to a sound system can, or stall the
// film. Media3 says a film stalled after 10 s without progress on a device; a stall doesn't move the film on.
// shortcut: thirty seconds of film past the switch, unmeasured; tune it on the TVs that drop a format they took.
internal const val SOUND_TRIAL_MS = 30_000L

/**
 * A sound track switched to is on trial until the film has played [SOUND_TRIAL_MS] past the switch: a sound failure
 * then goes back to [before], the sound that played before it. A switch made while one is on trial keeps the sound
 * before that one, which had played.
 */
internal class SoundTrial {
    /** The sound track to go back to; null for the media's own choice. Read it only while [onTrial]. */
    var before: String? = null
        private set

    private var fromMs: Long? = null

    fun onTrial(positionMs: Long): Boolean {
        val from = fromMs ?: return false
        return positionMs - from < SOUND_TRIAL_MS
    }

    /** The sound changes, at [positionMs], from [playing]. */
    fun switched(playing: String?, positionMs: Long) {
        if (!onTrial(positionMs)) before = playing
        fromMs = positionMs
    }

    /** The film jumped by [byMs], as a seek moves it: the trial counts film played, not where the film stands. */
    fun jumped(byMs: Long) {
        fromMs = fromMs?.plus(byMs)
    }

    fun end() {
        fromMs = null
    }
}
