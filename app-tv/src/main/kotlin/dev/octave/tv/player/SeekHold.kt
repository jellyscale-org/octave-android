package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key

// The hold of Left or Right under way. The key pressed last owns it: only its repeats move the marker, and only its
// release seeks. Back, a play, a cancelled release or Octave leaving the front ends it early; its repeats and its
// release then do nothing.
internal class SeekHold {
    private var key: Key? = null
    private var ended = false

    // The owning key has repeated, so the bubble shows.
    var repeating by mutableStateOf(false)
        private set

    fun begin(pressed: Key) {
        key = pressed
        ended = false
        repeating = false
    }

    // Answers whether this repeat moves the marker.
    fun repeated(pressed: Key): Boolean {
        if (pressed != key || ended) return false
        repeating = true
        return true
    }

    // Answers whether this release ends a hold still under way, which then seeks.
    fun released(key: Key): Boolean {
        if (key != this.key) return false
        val underWay = !ended
        clear()
        return underWay
    }

    fun end() {
        ended = true
        repeating = false
    }

    fun clear() {
        key = null
        ended = false
        repeating = false
    }
}
