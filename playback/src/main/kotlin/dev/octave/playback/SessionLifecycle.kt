package dev.octave.playback

import dev.octave.contract.Playback

// Play again silently at most this many times before a playback is steady, then say why it ended.
private const val quickRestartLimit = 2

// A playback is steady once the server takes a report this long after it started.
private const val steadyMs = 30_000L

// Holds the session's lifecycle flags, the active and pending playbacks, and the away/endedAway state.
internal class SessionLifecycle {
    // Set before the session lock is taken, so leaving while Play is asked ends whatever its answer brings.
    @Volatile
    var stopped = false

    // Set as the player gives up on a wait, before the session lock is taken: nothing plays again until Try again.
    @Volatile
    var halted = false

    // Guards away and endedAway together without taking the session lock, so putAway and comeBack never block on I/O
    // and comeBack can never leave a stale endedAway behind.
    private val awayLock = Any()
    private var away = false
    private var endedAway: Playback? = null

    var begun = false
    @Volatile
    var current: Playback? = null

    // A new playback not yet handed to the app's player: it replaces the one playing at takeOver.
    var waiting: Waiting? = null

    // The end of the playing playback, heard during a call: acted on once that call's answer has been.
    var endedMeanwhile: ReportAnswer.Refused? = null

    // Whether the server last warned that the conversion may stop.
    var endsSoon = false

    // Whether the last report brought that warning, which a new playback does not change.
    var reportWarned = false
    var playing = false

    // After a refusal saying what the app holds is out of date, Try again lets the server choose the version.
    var outOfDate = false
    var quickRestarts = 0

    val isStopping: Boolean
        get() = stopped || halted

    fun putAway() {
        synchronized(awayLock) {
            away = true
        }
    }

    fun comeBack() {
        synchronized(awayLock) {
            away = false
            endedAway = null
        }
    }

    fun isEndedAway(playback: Playback): Boolean = synchronized(awayLock) {
        away && playback === endedAway
    }

    // Records the ended playback if the app is still away; returns false when the viewer has already returned.
    fun markEndedIfAway(playback: Playback?): Boolean = synchronized(awayLock) {
        if (!away) return false
        endedAway = playback
        return true
    }

    fun clearEndedAway() {
        synchronized(awayLock) {
            endedAway = null
        }
    }

    fun canRestartAfterRefusal(): Boolean = quickRestarts < quickRestartLimit

    fun noteSteady(nowMs: Long, startedAtMs: Long) {
        if (nowMs - startedAtMs >= steadyMs) quickRestarts = 0
    }
}
