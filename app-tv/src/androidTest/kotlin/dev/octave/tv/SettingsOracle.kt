package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP

// What a viewer expects to have focus in the Settings panel. Written from the intended behaviour (the TV supplement's
// ST1 to ST4; screen 08, B1 to B4 and B14) with its own copy of the names: it shares nothing with the app.
private val GROUPS = listOf("Playback", "About Octave")
private const val PLAYBACK = 0
private val STEPS = listOf(5, 10, 30)
private val LICENCES = listOf(
    "Octave, GNU General Public License 3.0 or later",
    "FFmpeg 7.1.6, GNU Lesser General Public License 2.1 or later",
    "Android Jetpack, with Compose, Media3 and DataStore, Apache License 2.0",
    "Kotlin and its kotlinx libraries, Apache License 2.0",
    "Guava, Apache License 2.0",
    "OkHttp, Apache License 2.0",
    "Protocol Buffers, inside DataStore, BSD 3-Clause License",
    "Public Suffix List, inside OkHttp, Mozilla Public License 2.0",
    "Geist, SIL Open Font License 1.1",
    "Geist Serif, SIL Open Font License 1.1",
)

private const val ROW_HEIGHT = 36

private enum class SettingsLevel { Groups, Settings, Choices, Licences, Text }

internal class SettingsOracle {
    private var level = SettingsLevel.Groups
    private var group = PLAYBACK
    private var setting = 0
    private var choice = 0
    private var licence = 0

    // A row with what it does under its name is taller than a touch target, and reported as drawn.
    val expected: Expected
        get() = when (level) {
            SettingsLevel.Groups -> if (group == PLAYBACK) Expected.Block(GROUPS[group]) else row(GROUPS[group])
            SettingsLevel.Settings -> settingExpected()
            SettingsLevel.Choices -> row("${STEPS[choice]} seconds")
            SettingsLevel.Licences -> Expected.Block(LICENCES[licence])
            // A licence's text is read after its name.
            SettingsLevel.Text -> Expected.Block("${LICENCES[licence]}. ")
        }

    // A row of one line, 36 dp tall, which Android reports at its 48 dp touch target. Read by its start.
    private fun row(name: String) = Expected.Control(name, height = ROW_HEIGHT, named = Naming.Start)

    private fun settingExpected(): Expected {
        if (group == PLAYBACK && setting == 0) return row("Autoplay next episode, ${if (autoplay) "On" else "Off"}")
        // Its name wraps to two lines in a third of the screen.
        if (group == PLAYBACK) return Expected.Block("Skip back and forward by, $step seconds")
        if (setting == 0) return row("Version, ")
        return row("Licenses")
    }

    // Answers whether the panel closed, onto the account button.
    fun press(key: Int): Boolean {
        if (key == KeyEvent.KEYCODE_BACK) return back()
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1)
            KeyEvent.KEYCODE_DPAD_CENTER -> select()
        }
        return false
    }

    private fun move(step: Int) {
        when (level) {
            SettingsLevel.Groups -> group = (group + step).coerceIn(0, GROUPS.lastIndex)
            SettingsLevel.Settings -> setting = (setting + step).coerceIn(0, 1)
            SettingsLevel.Choices -> choice = (choice + step).coerceIn(0, STEPS.lastIndex)
            SettingsLevel.Licences -> licence = (licence + step).coerceIn(0, LICENCES.lastIndex)
            // The text scrolls; focus stays on it.
            SettingsLevel.Text -> Unit
        }
    }

    private fun select() {
        when (level) {
            SettingsLevel.Groups -> {
                setting = 0
                level = SettingsLevel.Settings
            }
            SettingsLevel.Settings -> act()
            SettingsLevel.Choices -> {
                step = STEPS[choice]
                level = SettingsLevel.Settings
            }
            SettingsLevel.Licences -> level = SettingsLevel.Text
            SettingsLevel.Text -> Unit
        }
    }

    private fun act() {
        if (group == PLAYBACK && setting == 0) {
            autoplay = !autoplay
            return
        }
        if (group == PLAYBACK) {
            choice = STEPS.indexOf(step)
            level = SettingsLevel.Choices
            return
        }
        if (setting == 0) return
        licence = 0
        level = SettingsLevel.Licences
    }

    // A level back, changing nothing; from the groups the panel closes.
    private fun back(): Boolean {
        level = when (level) {
            SettingsLevel.Groups -> return true
            SettingsLevel.Settings -> SettingsLevel.Groups
            SettingsLevel.Choices, SettingsLevel.Licences -> SettingsLevel.Settings
            SettingsLevel.Text -> SettingsLevel.Licences
        }
        return false
    }

    companion object {
        // Kept on the device, so they last from one run to the next. The gate starts from cleared app data, at the
        // defaults.
        private var autoplay = true
        private var step = 10
    }
}

// From Settings' first group: the groups, Up and the sides going nowhere; the next episode switched off and on; the
// skip step's list along and out unchanged, 30 seconds chosen, then 10 again; Version; every licence, the last one's
// text scrolled, FFmpeg's text; then Back a level at a time until the panel closes on the account button.
internal fun settingsWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER)))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER))
    add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_BACK)))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    add(Step.Hold(KEYCODE_DPAD_DOWN, 11))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_BACK))
    addAll(List(8) { Step.Tap(KEYCODE_DPAD_UP) })
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_BACK))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_UP, KEYCODE_BACK, KEYCODE_BACK))
}
