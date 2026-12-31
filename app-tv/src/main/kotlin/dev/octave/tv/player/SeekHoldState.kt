package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import dev.octave.player.VideoPlayer

internal data class StartedPicturePress(val readout: SkipReadout, val directionChanged: Boolean)

// Single owner of press ownership, picture vs timeline surface, suppressed keys, unheard picture presses, and skip
// readout math for Left/Right and media skip keys.
internal class SeekHoldState {
    private sealed class Press {
        data object None : Press()
        data class Timeline(val key: Key, val skippedTo: Long) : Press()
        data class Picture(
            val key: Key,
            val pressedAtMs: Long,
            val pressesBefore: Int,
            val readout: SkipReadout,
            val startDistanceMs: Long,
            val shortTargetMs: Long,
        ) : Press()
        data class UnheardPicture(
            val key: Key,
            val pressedAtMs: Long,
            val pressesBefore: Int,
            val shortReadout: SkipReadout,
        ) : Press()
    }

    // Where the marker is while Left or Right is down: the film seeks there once, on release.
    var seekingTo by mutableStateOf<Long?>(null)
        private set

    // A film that was playing holds its frame while Left or Right is held, still meaning to play.
    var frameHeld by mutableStateOf(false)
        private set

    private val hold = SeekHold()
    private var press: Press = Press.None
    private val suppressedKeys = mutableSetOf<Key>()

    val holdHeld: Boolean get() = hold.held
    val seeksForward: Boolean get() = hold.forward
    val bubbleShows: Boolean get() = hold.held && seekingTo != null

    fun isSuppressed(key: Key): Boolean = key in suppressedKeys
    fun clearSuppressed(key: Key) { suppressedKeys.remove(key) }
    fun otherKey() = hold.otherKey()
    fun holdFrame() { frameHeld = true }
    fun clearFrameHeld() { frameHeld = false }
    fun clearUnheard() { if (press is Press.UnheardPicture) press = Press.None }
    fun underWay(failed: Boolean): Boolean = hold.underWay && !failed

    fun ownsActivePress(key: Key): Boolean = when (val current = press) {
        is Press.Picture -> current.key == key
        is Press.Timeline -> current.key == key
        Press.None, is Press.UnheardPicture -> false
    }

    fun repeated(key: Key) {
        if (key in suppressedKeys || !ownsActivePress(key)) return
        hold.repeated(key)
    }

    fun seekSpeed(durationMs: Long?): Int {
        val markerAtItsEnd = seekingTo == if (hold.forward) durationMs else 0L
        return if (hold.underWay && !markerAtItsEnd) hold.speed else 0
    }

    fun beginPicture(
        key: Key,
        atMs: Long,
        durationMs: Long?,
        fallbackPositionMs: Long,
        skipMs: Long,
        visibleReadout: SkipReadout?,
    ): StartedPicturePress? {
        val lengthMs = durationMs?.takeIf { it > 0L } ?: return null
        suppressedKeys.remove(key)
        val hadActivePress = press is Press.Picture || press is Press.Timeline
        activeOrUnheardKey()?.takeIf { it != key }?.let(suppressedKeys::add)
        val forward = key == Key.DirectionRight || key == Key.MediaFastForward
        val started = nextPictureReadout(forward, skipMs, lengthMs, fallbackPositionMs, visibleReadout, hadActivePress)
        hold.begin(key, atMs)
        press = Press.Picture(key, atMs, hold.pressCount, started.readout, started.readout.distanceMs, started.readout.targetMs)
        seekingTo = started.readout.targetMs
        return started
    }

    fun immediatePictureSkip(
        forward: Boolean,
        skipMs: Long,
        durationMs: Long?,
        fallbackPositionMs: Long,
        visibleReadout: SkipReadout?,
        onLetFrameGo: () -> Unit,
    ): StartedPicturePress? {
        val lengthMs = durationMs?.takeIf { it > 0L } ?: return null
        val hadActivePress = press is Press.Picture || press is Press.Timeline
        if (hadActivePress || press is Press.UnheardPicture) drop(onLetFrameGo)
        return nextPictureReadout(forward, skipMs, lengthMs, fallbackPositionMs, visibleReadout, hadActivePress)
    }

    fun beginTimeline(key: Key, atMs: Long, durationMs: Long?, fallbackPositionMs: Long, skipMs: Long) {
        if ((durationMs ?: 0L) <= 0L) return
        suppressedKeys.remove(key)
        activeOrUnheardKey()?.takeIf { it != key }?.let(suppressedKeys::add)
        hold.begin(key, atMs)
        move(if (hold.forward) skipMs else -skipMs, durationMs, fallbackPositionMs)
        val skipped = seekingTo ?: return
        press = Press.Timeline(key, skipped)
    }

    // On the bar's timeline, the marker moves smoothly; on the picture, it moves in 10 s / 30 s / 1 min steps so the
    // displayed count and seek target match exactly.
    fun frame(
        atMs: Long,
        durationMs: Long?,
        paused: Boolean,
        player: VideoPlayer?,
        fallbackPositionMs: Long,
        onHoldOnTimeline: () -> Unit,
        onPictureHold: (readout: SkipReadout, speed: Int) -> Unit = { _, _ -> },
        onPictureUnheard: () -> Unit = {},
    ) {
        val lengthMs = durationMs ?: 0L
        val by = hold.moved(atMs, lengthMs)
        when (val current = press) {
            Press.None, is Press.UnheardPicture -> return
            is Press.Picture -> framePicture(current, lengthMs, durationMs, paused, player, onPictureHold, onPictureUnheard)
            is Press.Timeline -> {
                if (!hold.held) return
                pausePlayingFrame(paused, player)
                onHoldOnTimeline()
                move(by, durationMs, fallbackPositionMs)
            }
        }
    }

    fun release(
        key: Key,
        cancelled: Boolean,
        atMs: Long,
        onDrop: () -> Unit,
        onSeekPicture: (SkipReadout) -> Unit,
        onSeekTimeline: (Long) -> Unit,
        onLetFrameGo: () -> Unit,
    ) {
        suppressedKeys.remove(key)
        when (val current = press) {
            Press.None -> return
            is Press.UnheardPicture -> {
                if (current.key != key) return
                press = Press.None
                if (cancelled || atMs - current.pressedAtMs >= HELD_AFTER_MS) return
                hold.recordShortPress(key, atMs, current.pressesBefore + 1)
                onSeekPicture(current.shortReadout)
                onLetFrameGo()
            }
            is Press.Picture -> {
                if (!hold.released(key, atMs)) return
                if (cancelled) return onDrop()
                val place = if (hold.shortAt(atMs)) current.shortTargetMs else current.readout.targetMs
                val finalReadout = SkipReadout(current.readout.forward, current.readout.anchorMs, place)
                seekingTo = null
                press = Press.None
                onSeekPicture(finalReadout)
                onLetFrameGo()
            }
            is Press.Timeline -> {
                if (!hold.released(key, atMs)) return
                if (cancelled) return onDrop()
                val place = (if (hold.shortAt(atMs)) current.skippedTo else seekingTo) ?: return onLetFrameGo()
                seekingTo = null
                press = Press.None
                onSeekTimeline(place)
                onLetFrameGo()
            }
        }
    }

    fun move(by: Long, durationMs: Long?, fallbackPositionMs: Long) {
        val end = durationMs ?: return
        seekingTo = ((seekingTo ?: fallbackPositionMs) + by).coerceIn(0, end)
    }

    // Before release (Back or leaving the front): clear the marker, suppress repeats/release, let a held frame play.
    fun drop(onLetFrameGo: () -> Unit) {
        activeOrUnheardKey()?.let(suppressedKeys::add)
        seekingTo = null
        press = Press.None
        hold.end()
        onLetFrameGo()
    }

    fun consumeForPlay(): Long? {
        activeOrUnheardKey()?.let(suppressedKeys::add)
        val place = seekingTo
        seekingTo = null
        press = Press.None
        hold.end()
        frameHeld = false
        return place
    }

    fun resetForNewPlayer() {
        frameHeld = false
        press = Press.None
        suppressedKeys.clear()
        hold.end()
        seekingTo = null
    }

    private fun framePicture(
        current: Press.Picture,
        lengthMs: Long,
        durationMs: Long?,
        paused: Boolean,
        player: VideoPlayer?,
        onPictureHold: (SkipReadout, Int) -> Unit,
        onPictureUnheard: () -> Unit,
    ) {
        if (hold.unheard) {
            val shortReadout = SkipReadout(current.readout.forward, current.readout.anchorMs, current.shortTargetMs)
            suppressedKeys.add(current.key)
            press = Press.UnheardPicture(current.key, current.pressedAtMs, current.pressesBefore, shortReadout)
            seekingTo = null
            hold.end()
            return onPictureUnheard()
        }
        if (!hold.held) return
        pausePlayingFrame(paused, player)
        val anchor = current.readout.anchorMs
        val maxDistance = if (hold.forward) lengthMs - anchor else anchor
        val next = steppedHoldDistance(current.startDistanceMs + hold.rawDistance(lengthMs), current.readout.distanceMs, hold.speed, maxDistance)
        val target = if (hold.forward) (anchor + next).coerceAtMost(lengthMs) else (anchor - next).coerceAtLeast(0L)
        val updated = SkipReadout(current.readout.forward, anchor, target)
        press = current.copy(readout = updated)
        seekingTo = target
        onPictureHold(updated, seekSpeed(durationMs))
    }

    private fun pausePlayingFrame(paused: Boolean, player: VideoPlayer?) {
        if (frameHeld || paused || player == null) return
        frameHeld = true
        player.pause()
    }

    private fun activeOrUnheardKey(): Key? = when (val current = press) {
        Press.None -> null
        is Press.Timeline -> current.key
        is Press.Picture -> current.key
        is Press.UnheardPicture -> current.key
    }

    private fun nextPictureReadout(
        forward: Boolean,
        skipMs: Long,
        lengthMs: Long,
        fallbackPositionMs: Long,
        visibleReadout: SkipReadout?,
        hadActivePress: Boolean,
    ): StartedPicturePress {
        val from = (if (hadActivePress) fallbackPositionMs else (visibleReadout?.targetMs ?: fallbackPositionMs))
            .coerceIn(0L, lengthMs)
        val sameDirection = visibleReadout?.forward == forward
        val anchorMs = if (!hadActivePress && sameDirection) visibleReadout.anchorMs else from
        val shortTargetMs = (from + if (forward) skipMs else -skipMs).coerceIn(0L, lengthMs)
        return StartedPicturePress(SkipReadout(forward, anchorMs, shortTargetMs), visibleReadout != null && !sameDirection)
    }
}
