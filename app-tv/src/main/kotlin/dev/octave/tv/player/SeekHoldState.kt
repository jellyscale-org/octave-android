package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import dev.octave.player.VideoPlayer

// Marker and frame-hold state for Left/Right skip presses and holds on the player picture or timeline.
internal class SeekHoldState {
    // Where the marker is while Left or Right is down: the film seeks there once, on release. The playing place stays
    // marked until then.
    var seekingTo by mutableStateOf<Long?>(null)
        private set

    // A film that was playing holds its frame while Left or Right is held, still meaning to play.
    var frameHeld by mutableStateOf(false)
        private set

    private val hold = SeekHold()

    // Where the press itself put the marker, before any hold moved it on.
    private var skippedTo: Long? = null

    val holdHeld: Boolean get() = hold.held
    val seeksForward: Boolean get() = hold.forward

    // Left or Right is held with the marker set: the bubble shows over it, and the title makes room.
    val bubbleShows: Boolean get() = hold.held && seekingTo != null

    // How fast a hold moves the marker, from 1, and which way. 0 while the marker stands still: at the title's start or
    // end, or with the key not known to be down.
    fun seekSpeed(durationMs: Long?): Int {
        val markerAtItsEnd = seekingTo == if (hold.forward) durationMs else 0L
        return if (hold.underWay && !markerAtItsEnd) hold.speed else 0
    }

    // Left or Right is down, so each frame drawn may move the marker.
    fun underWay(failed: Boolean): Boolean = hold.underWay && !failed

    fun otherKey() = hold.otherKey()

    fun begin(
        key: Key,
        repeats: Int,
        atMs: Long,
        durationMs: Long?,
        fallbackPositionMs: Long,
        skipMs: Long,
        onShowTimeline: () -> Unit,
    ) {
        if ((durationMs ?: 0L) <= 0L) return
        if (repeats > 0) {
            hold.repeated(key)
            return
        }
        hold.begin(key, atMs)
        onShowTimeline()
        move(if (hold.forward) skipMs else -skipMs, durationMs, fallbackPositionMs)
        skippedTo = seekingTo
    }

    // A frame drawn while Left or Right is down. Held, the band shows on the timeline, a playing film holds its frame
    // and the marker moves on.
    fun frame(
        atMs: Long,
        durationMs: Long?,
        paused: Boolean,
        player: VideoPlayer?,
        fallbackPositionMs: Long,
        onHoldOnTimeline: () -> Unit,
    ) {
        val by = hold.moved(atMs, durationMs ?: 0L)
        if (!hold.held) return
        onHoldOnTimeline()
        if (!frameHeld && !paused && player != null) {
            frameHeld = true
            player.pause()
        }
        move(by, durationMs, fallbackPositionMs)
    }

    // Left or Right let go: the film seeks once, to the marker, or by the skip step alone after a short press, and
    // carries on playing or paused as it was. A cancelled release drops the seek as Back does.
    fun release(
        key: Key,
        cancelled: Boolean,
        atMs: Long,
        onDrop: () -> Unit,
        onSeek: (Long) -> Unit,
        onLetFrameGo: () -> Unit,
    ) {
        if (!hold.released(key, atMs)) return
        if (cancelled) return onDrop()
        val place = (if (hold.shortAt(atMs)) skippedTo else seekingTo) ?: return onLetFrameGo()
        seekingTo = null
        onSeek(place)
        onLetFrameGo()
    }

    fun move(by: Long, durationMs: Long?, fallbackPositionMs: Long) {
        val end = durationMs ?: return
        val from = seekingTo ?: fallbackPositionMs
        seekingTo = (from + by).coerceIn(0, end)
    }

    // Before the release, as by Back or Octave leaving the front: the marker returns to the playing place, nothing
    // seeks, and a frame held for it plays on. The key's repeats and release then move nothing.
    fun drop(onLetFrameGo: () -> Unit) {
        seekingTo = null
        hold.end()
        onLetFrameGo()
    }

    fun consumeForPlay(): Long? {
        val place = seekingTo
        seekingTo = null
        hold.end()
        frameHeld = false
        return place
    }

    fun holdFrame() {
        frameHeld = true
    }

    fun clearFrameHeld() {
        frameHeld = false
    }

    fun resetForNewPlayer() {
        frameHeld = false
        hold.end()
        seekingTo = null
    }
}
