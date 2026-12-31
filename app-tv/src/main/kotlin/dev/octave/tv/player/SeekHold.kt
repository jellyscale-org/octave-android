package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.input.key.Key

// The press or hold of Left or Right under way. The key pressed last owns it: only that key moves the marker, and only
// its release seeks. Back, a play, a cancelled release or Octave leaving the front ends it early; its repeats and its
// release then do nothing.
//
// The marker goes by the screen's clock, never by the key's repeats, which come at the pace each TV and remote choose:
// a repeat says only that the key is still down.
internal class SeekHold {
    private var key by mutableStateOf<Key?>(null)

    // The press has not ended, so its release seeks.
    private var open = false

    // How long the key has been down, by the frames drawn since, and how much of that since it was last heard.
    private var downMs = 0L
    private var unheardMs = 0L
    private var frameAtMs: Long? = null

    // Short presses made one straight after another, and when the last went down and was let go, by the remote's own
    // clock. When it went down is kept from the key's first event: over HDMI, each event gives its own time as the
    // key's down time.
    private var presses = 0
    private var pressedAtMs = 0L
    private var releasedAtMs = 0L
    private var firstSpeed = 1

    // The marker's speed, from 1; 0 until the key has been down long enough to be held.
    var speed by mutableIntStateOf(0)
        private set
    val held: Boolean get() = speed > 0
    val pressCount: Int get() = presses
    val forward: Boolean get() = key == Key.DirectionRight || key == Key.MediaFastForward

    // The key is known to be down, so each frame may move the marker.
    var underWay by mutableStateOf(false)
        private set

    // True when the key stopped because no repeat arrived within UNHEARD_AFTER_MS.
    val unheard: Boolean get() = unheardMs >= UNHEARD_AFTER_MS

    fun begin(pressed: Key, atMs: Long) {
        if (pressed != key || atMs - releasedAtMs > PRESSES_WITHIN_MS) presses = 0
        key = pressed
        pressedAtMs = atMs
        firstSpeed = (1 + presses).coerceAtMost(SEEK_SPEEDS)
        downMs = 0
        unheardMs = 0
        frameAtMs = null
        speed = 0
        open = true
        underWay = true
    }

    // The key's repeat: it is still down.
    fun repeated(pressed: Key) {
        if (pressed != key || !open) return
        unheardMs = 0
        underWay = true
    }

    // A frame drawn at `atMs`. Answers how far the marker has moved since the last one, forward or back.
    fun moved(atMs: Long, lengthMs: Long): Long {
        if (!underWay) return 0
        val passed = atMs - (frameAtMs ?: atMs)
        frameAtMs = atMs
        val counted = passed.coerceAtMost(UNHEARD_AFTER_MS - unheardMs)
        val before = distance(lengthMs)
        downMs += counted
        unheardMs += counted
        if (downMs >= HELD_AFTER_MS) speed = seekSpeed(downMs - HELD_AFTER_MS, firstSpeed)
        if (unheardMs >= UNHEARD_AFTER_MS) stop()
        val by = distance(lengthMs) - before
        return if (forward) by else -by
    }

    internal fun rawDistance(lengthMs: Long): Long = distance(lengthMs)

    private fun distance(lengthMs: Long): Long =
        seekDistance((downMs - HELD_AFTER_MS).coerceAtLeast(0), firstSpeed, lengthMs)

    // The marker stands where it is, until the key is heard again.
    private fun stop() {
        underWay = false
        frameAtMs = null
    }

    // Whether a release at `atMs` ends a press too short to be a hold. The remote's own times say so: a frame drawn late,
    // before the release is heard, can have made the press look held.
    fun shortAt(atMs: Long): Boolean = atMs - pressedAtMs < HELD_AFTER_MS

    // Answers whether this release ends a press or a hold still under way, which then seeks.
    fun released(released: Key, atMs: Long): Boolean {
        if (released != key || !open) return false
        presses = if (held && !shortAt(atMs)) 0 else presses + 1
        releasedAtMs = atMs
        speed = 0
        open = false
        stop()
        return true
    }

    // Another key was pressed. Android then repeats this one no more, so nothing would say it is still down; and the
    // next press of it starts afresh.
    fun otherKey() {
        presses = 0
        stop()
    }

    // Restores a short press whose release arrived after the hold stopped as unheard, so consecutive presses still
    // build up hold speed.
    fun recordShortPress(pressed: Key, atMs: Long, count: Int) {
        key = pressed
        presses = count
        releasedAtMs = atMs
    }

    fun end() {
        key = null
        presses = 0
        speed = 0
        open = false
        stop()
    }
}

// Moves the marker as each frame is drawn, while Left or Right is down.
@Composable
internal fun SeekClock(controls: PlayerControls) {
    LaunchedEffect(controls, controls.seekUnderWay) {
        if (!controls.seekUnderWay) return@LaunchedEffect
        while (true) withFrameMillis(controls::seekFrame)
    }
}
