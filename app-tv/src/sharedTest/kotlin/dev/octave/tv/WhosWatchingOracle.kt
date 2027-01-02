package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP

// The sample account's profiles, in the order their discs stand.
internal val SAMPLE_PROFILES = listOf("Maya", "Sam", "Leo")

private const val DISC_SIZE = 100
private const val ADD_HEIGHT = 36

// Add a profile's disc comes after the profiles'.
private val DISCS = SAMPLE_PROFILES + "Add a profile"
private const val MIDDLE = 2

// What a viewer expects to have focus on Who's watching?, opened from the side menu: the profile in use at first. Written
// from the intended behavior, with its own copy of the names and sizes: it shares nothing with the app.
internal class WhosWatchingOracle(
    inUse: String,
    private val onBack: () -> Unit,
    private val onChosen: (String) -> Unit,
) {
    private var disc = SAMPLE_PROFILES.indexOf(inUse)
    private var onAdd = false

    val expected: Expected
        get() {
            if (onAdd) return Expected.Control("Add an account", height = ADD_HEIGHT, lift = LIFT_BUTTON)
            return Expected.Disc(DISCS[disc], DISC_SIZE)
        }

    fun press(key: Int) {
        if (key == KEYCODE_BACK) return onBack()
        if (onAdd) return pressOnAdd(key)
        when (key) {
            KEYCODE_DPAD_LEFT -> disc = (disc - 1).coerceAtLeast(0)
            KEYCODE_DPAD_RIGHT -> disc = (disc + 1).coerceAtMost(DISCS.lastIndex)
            KEYCODE_DPAD_DOWN -> onAdd = true
            KEYCODE_DPAD_CENTER -> onChosen(SAMPLE_PROFILES[disc])
        }
    }

    // Up reaches the disc nearest above, the third of the four.
    private fun pressOnAdd(key: Int) {
        check(key != KEYCODE_DPAD_CENTER) { "the gate pressed Select on Add an account" }
        if (key != KEYCODE_DPAD_UP) return
        onAdd = false
        disc = MIDDLE
    }
}

// From the side menu's profile row, Maya's: every disc and both ends, Add an account and back up, and Back to the row;
// then Sam chosen, and Maya again, each opening Home on its lead. Ends in Home's second row of titles.
internal fun whosWatchingWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
    add(Step.Hold(KEYCODE_DPAD_RIGHT, SAMPLE_PROFILES.size))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP, KEYCODE_BACK))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
    add(Step.Hold(KEYCODE_DPAD_UP, HomeOracle.RAIL_SIZE + 1))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN))
}
