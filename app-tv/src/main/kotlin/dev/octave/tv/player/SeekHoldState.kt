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

    // On the picture, the anchor and initial stepped distance so hold steps and the displayed count share one value.
    private var pictureHold = false
    private var pictureAnchorMs = 0L
    private var pictureStartDistanceMs = 0L
    private var pictureDistanceMs = 0L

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
        pictureAnchorMs: Long? = null,
        pictureTargetMs: Long? = null,
    ) {
        if ((durationMs ?: 0L) <= 0L) return
        if (repeats > 0) {
            hold.repeated(key)
            return
        }
        hold.begin(key, atMs)
        onShowTimeline()
        if (pictureAnchorMs != null && pictureTargetMs != null) {
            pictureHold = true
            this.pictureAnchorMs = pictureAnchorMs
            pictureStartDistanceMs = kotlin.math.abs(pictureTargetMs - pictureAnchorMs)
            pictureDistanceMs = pictureStartDistanceMs
            seekingTo = pictureTargetMs
            skippedTo = pictureTargetMs
            return
        }
        pictureHold = false
        move(if (hold.forward) skipMs else -skipMs, durationMs, fallbackPositionMs)
        skippedTo = seekingTo
    }

    // A frame drawn while Left or Right is down. On the bar's timeline, the marker moves smoothly and opens the bubble;
    // on the picture, it moves in 10 s / 30 s / 1 min steps so the displayed count and seek target match exactly.
    fun frame(
        atMs: Long,
        durationMs: Long?,
        paused: Boolean,
        player: VideoPlayer?,
        fallbackPositionMs: Long,
        onHoldOnTimeline: () -> Unit,
        onPictureHold: (forward: Boolean, distanceMs: Long, targetMs: Long, speed: Int) -> Unit = { _, _, _, _ -> },
        onPictureUnheard: () -> Unit = {},
    ) {
        val lengthMs = durationMs ?: 0L
        val by = hold.moved(atMs, lengthMs)
        if (pictureHold && hold.unheard) {
            onPictureUnheard()
            return
        }
        if (!hold.held) return
        if (!frameHeld && !paused && player != null) {
            frameHeld = true
            player.pause()
        }
        if (pictureHold) {
            val rawTotal = pictureStartDistanceMs + hold.rawDistance(lengthMs)
            val maxDistance = if (hold.forward) lengthMs - pictureAnchorMs else pictureAnchorMs
            pictureDistanceMs = steppedHoldDistance(rawTotal, pictureDistanceMs, hold.speed, maxDistance)
            val target = if (hold.forward) {
                (pictureAnchorMs + pictureDistanceMs).coerceAtMost(lengthMs)
            } else {
                (pictureAnchorMs - pictureDistanceMs).coerceAtLeast(0L)
            }
            seekingTo = target
            onPictureHold(hold.forward, pictureDistanceMs, target, seekSpeed(durationMs))
            return
        }
        onHoldOnTimeline()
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
        pictureHold = false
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
        pictureHold = false
        hold.end()
        onLetFrameGo()
    }

    // Hides a picture hold after the key went unheard and frees any held frame, while leaving a short press open in
    // case its remote release arrives after a long frame stall.
    fun stopPictureHold(onLetFrameGo: () -> Unit) {
        seekingTo = null
        pictureHold = false
        onLetFrameGo()
    }

    fun consumeForPlay(): Long? {
        val place = seekingTo
        seekingTo = null
        pictureHold = false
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
        pictureHold = false
        hold.end()
        seekingTo = null
    }
}
