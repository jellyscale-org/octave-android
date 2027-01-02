package dev.octave.tv.player

import dev.octave.player.LoadTrouble
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState

// The engineering bounds Octave's web player holds, and the same rule: a start gets this long for its first frame,
// and a wait mid-film this long without the film moving.
internal const val STALL_BOUND_MS = 15_000L

// A player that has shown a picture, or a start that waits paused, while it is still fetching what the film waits for,
// waiting to ask again included, so its own retries can bring it.
internal const val FETCHING_BOUND_MS = 60_000L

// How often the watchdog looks. Its clock is its own looks: it never counts time it was not looking, as while Octave
// is put away, and a late look only makes it later, never early.
internal const val WATCH_EVERY_MS = 1_000L

// What the watchdog sees at a look. `player` is the one open, none while a playback is being asked for.
// `paused` waits on the viewer, as a film held for its opening does not; `pausedStart` is a start that waits paused, as
// one brought back after Octave was put away. `replaced` is a player whose playback the server ended, with the next one
// not yet here.
internal class Sight(
    val player: PlayerState?,
    val positionMs: Long?,
    val paused: Boolean,
    val pausedStart: Boolean,
    val replaced: Boolean = false,
)

// Why the film stopped waiting: whether it had shown a picture since the viewer pressed Play or Try again, and what
// the player last saw go wrong.
internal class GaveUp(val started: Boolean, val trouble: LoadTrouble?)

// Watches one attempt to play, from Play or Try again: a wait that lasts past its bound gives up, once. Any movement
// of the film ends a wait, so waits that come again and again never add up; each is timed on its own.
internal class Watchdog {
    private var waitedMs = 0L
    private var lastPositionMs: Long? = null
    private var started = false
    private var gaveUp = false
    private var replacing = false

    // The film had to stop looking for a while, as while Octave was put away: the wait starts again.
    fun rest() {
        waitedMs = 0L
        lastPositionMs = null
    }

    // One look, WATCH_EVERY_MS after the last. Answers why it gives up, only the once it does.
    fun look(sight: Sight): GaveUp? {
        if (gaveUp) return null
        if (sight.player?.firstFrameShown == true) started = true
        val position = sight.positionMs
        val moved = position != null && lastPositionMs != null && position != lastPositionMs
        if (position != null) lastPositionMs = position
        timeReplacement(sight)
        if (!waits(sight) || moved) {
            waitedMs = 0L
            return null
        }
        waitedMs += WATCH_EVERY_MS
        if (waitedMs < boundMs(sight)) return null
        gaveUp = true
        return GaveUp(started, sight.player?.loadTrouble)
    }

    // A replacement's wait is its own, from when the old playback ended; its new player, with no picture yet, is the
    // same replacement. No player says nothing either way.
    private fun timeReplacement(sight: Sight) {
        val player = sight.player ?: return
        val replacement = started && (sight.replaced || !player.firstFrameShown)
        if (replacement && !replacing) waitedMs = 0L
        replacing = replacement
    }

    // Before its first picture, a start that is meant to play: paused then is the film held for its opening.
    private fun starting(sight: Sight) = !started && !sight.pausedStart

    // Waiting for the film: no player yet, or one still loading it. Paused by the viewer, it waits on them, not on the
    // film, unless its loads keep failing, which no pause ends; ready, ended or failed, it isn't waiting for anything.
    private fun waits(sight: Sight): Boolean {
        val phase = sight.player?.phase
        val loading = phase == null || phase == PlayerPhase.IDLE || phase == PlayerPhase.BUFFERING
        val failingToLoad = sight.player?.loadTrouble != null
        return loading && (starting(sight) || !sight.paused || failingToLoad)
    }

    // A playback that replaces another is a start, however long the film has played.
    private fun boundMs(sight: Sight): Long {
        val player = sight.player ?: return STALL_BOUND_MS
        val playsOn = sight.pausedStart || (player.firstFrameShown && !sight.replaced)
        if (player.loading && playsOn) return FETCHING_BOUND_MS
        return STALL_BOUND_MS
    }
}
