package dev.octave.player

/** What played before a change, to go back to if the change fails. */
internal data class Choices(val audioId: String?, val subtitles: SubtitleChoice, val speed: Float)

/** Explicit phases of an in-flight track switch or sound-output reopen. */
internal sealed interface SwitchPhase {
    data object Idle : SwitchPhase

    data class Pending(
        val before: Choices,
        val waitsForSound: Boolean,
        val applied: Boolean = false,
    ) : SwitchPhase

    /** Sound is temporarily unselected so it restarts with a fresh output choice. */
    data class ReopeningSound(val before: Choices) : SwitchPhase
}

/** Requests queued during a sound switch, to apply once it finishes. */
internal data class HeldRequests(val audioId: String? = null, val speed: Float? = null)

/**
 * Tracks an in-flight track switch or sound reopen, the [Choices] to roll back to on failure,
 * and the latest audio and speed requests held while waiting for sound.
 */
internal class PlaybackSwitches {
    var phase: SwitchPhase = SwitchPhase.Idle
        private set

    var failed: Boolean = false
        private set

    private var held = HeldRequests()

    val pending: Boolean
        get() = phase !is SwitchPhase.Idle

    val reopeningSound: Boolean
        get() = phase is SwitchPhase.ReopeningSound

    val waitsForSound: Boolean
        get() = when (val current = phase) {
            SwitchPhase.Idle -> false
            is SwitchPhase.Pending -> current.waitsForSound
            is SwitchPhase.ReopeningSound -> true
        }

    val applied: Boolean
        get() = (phase as? SwitchPhase.Pending)?.applied == true

    // One sound switch at a time: a sound track or speed asked for during one waits for it to end.
    val soundSwitching: Boolean
        get() = pending && waitsForSound

    val before: Choices?
        get() = when (val current = phase) {
            SwitchPhase.Idle -> null
            is SwitchPhase.Pending -> current.before
            is SwitchPhase.ReopeningSound -> current.before
        }

    fun start(switches: Boolean, sound: Boolean, before: Choices) {
        if (!switches) return
        phase = when (val current = phase) {
            SwitchPhase.Idle -> SwitchPhase.Pending(before, waitsForSound = sound)
            is SwitchPhase.Pending -> current.copy(
                waitsForSound = current.waitsForSound || sound,
                applied = false,
            )
            is SwitchPhase.ReopeningSound -> SwitchPhase.ReopeningSound(current.before)
        }
        failed = false
    }

    fun reopenSound(before: Choices) {
        phase = SwitchPhase.ReopeningSound(this.before ?: before)
        failed = false
    }

    /** Returns true when a sound reopen sees audio unselected and moves to [SwitchPhase.Pending]. */
    fun tracksChanged(audioSelected: Boolean): Boolean = when (val current = phase) {
        SwitchPhase.Idle -> false
        is SwitchPhase.ReopeningSound -> {
            if (audioSelected) {
                false
            } else {
                phase = SwitchPhase.Pending(current.before, waitsForSound = true, applied = false)
                true
            }
        }
        is SwitchPhase.Pending -> {
            phase = current.copy(applied = true)
            false
        }
    }

    fun holdAudio(id: String) {
        held = held.copy(audioId = id)
    }

    fun holdSpeed(speed: Float) {
        held = held.copy(speed = speed)
    }

    /** Ends the active switch and returns any requests that were held while it ran. */
    fun finish(): HeldRequests {
        val queued = held
        held = HeldRequests()
        phase = SwitchPhase.Idle
        return queued
    }

    /** Rolls back after a switch failure, discarding anything requested meanwhile. */
    fun failRollback() {
        held = HeldRequests()
        phase = SwitchPhase.Idle
        failed = true
    }

    /** Clears state for a new media load and returns any held speed so it carries across loads. */
    fun resetForLoad(): Float? {
        val speed = held.speed
        held = HeldRequests()
        phase = SwitchPhase.Idle
        failed = false
        return speed
    }

    /** Stops any active switch and drops held requests after a fatal failure. */
    fun clear() {
        held = HeldRequests()
        phase = SwitchPhase.Idle
    }
}
