package dev.octave.tv

import android.os.Build
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP

// What a viewer expects to have focus on the Settings page. Written from the intended behavior, with its own copy of
// the names: it shares nothing with the app.
private const val PLAYBACK = 0
private const val SOUND = 1
private const val SHARED_SCREEN = 2
private const val SIGNED_IN_DEVICES = 3
private const val ABOUT = 4
private val STEPS = listOf(5, 10, 30)
private const val AUTOMATIC = "Automatic"
private const val CHOOSE_SOUND = "Choose them myself"
private val SOUND_FORMATS = listOf(
    "Dolby Digital",
    "Dolby Digital Plus, with Atmos",
    "Dolby TrueHD, with Atmos",
    "DTS",
    "DTS-HD MA",
)
private const val ASK = "Ask each time"
private const val STRAIGHT = "Go straight to this account"
private const val STRAIGHT_HERE = "Straight to this account"
private const val SIGNED_IN_DEVICES_NAME = "Signed-in devices"
private const val TRY_AGAIN = "Try again"
private val ABOUT_ROWS = listOf("Licenses", "Credits")
private const val CREDITS = "This product uses the TMDB API"
private val LICENCES = listOf(
    "Octave, GNU General Public License 3.0 or later",
    "FFmpeg 7.1.6, GNU Lesser General Public License 2.1 or later",
    "Android Jetpack, with Compose, Media3 and DataStore, Apache License 2.0",
    "Kotlin and its kotlinx libraries, Apache License 2.0",
    "Guava, Apache License 2.0",
    "OkHttp, Apache License 2.0",
    "Protocol Buffers, inside DataStore, BSD 3-Clause License",
    "Public Suffix List, inside OkHttp, Mozilla Public License 2.0",
    "Phosphor Icons 2.1.1, MIT License",
    "Geist, SIL Open Font License 1.1",
    "Geist Serif, SIL Open Font License 1.1",
)

// Octave offers its own Match frame rate only before Android 12, where the system's own setting decides.
private val MATCHES_FRAME_RATE = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

// A choice, 48 dp tall, its whole touch target, and a section, 44 dp, which Android reports at its 48 dp touch target.
private const val ROW_HEIGHT = 48
private const val SECTION_HEIGHT = 44
private const val TRY_AGAIN_HEIGHT = 36

private enum class SettingsPane { Choices, Licences, Text, Credits }

// What a press in Settings did: nothing outside it, closed it onto the account button, or took focus to the rail,
// Settings staying open.
internal enum class SettingsPress { Stays, Closed, ToRail }

internal class SettingsOracle {
    private var section = PLAYBACK
    private var inChoices = false
    private var pane = SettingsPane.Choices
    private var row = 0
    private var licence = 0

    // The sample server this TV is signed in to is absent, so Signed-in devices fails at once and shows Try again.
    private var devicesFailed = false

    // A licence's row and a text are taller than a touch target, and reported as drawn.
    val expected: Expected
        get() {
            if (!inChoices) return sectionExpected()
            return when (pane) {
                SettingsPane.Choices -> choiceExpected()
                SettingsPane.Licences -> Expected.Block(LICENCES[licence])
                // A licence's text is read after its name.
                SettingsPane.Text -> Expected.Block("${LICENCES[licence]}. ")
                SettingsPane.Credits -> Expected.Block(CREDITS)
            }
        }

    // Select on Go straight to this account would open the next run straight to the account, past the Choose an
    // account the gate opens on: only the scripted walk chooses it, and Ask each time again after.
    // A format's row on a TV that doesn't report it opens the TV's own settings, leaving Octave: only Automatic and
    // Choose them myself are selected.
    val maySelect: Boolean
        get() {
            if (!inChoices || pane != SettingsPane.Choices) return true
            return choices()[row] != STRAIGHT && choices()[row] !in SOUND_FORMATS
        }

    // The section's name, then its value. About's value, Octave's version, changes from build to build.
    private fun sectionExpected(): Expected = when (section) {
        PLAYBACK -> Expected.Control("Playback, Skip by $step seconds", height = SECTION_HEIGHT)
        SOUND -> Expected.Control("Sound, ${soundValue()}", height = SECTION_HEIGHT)
        SHARED_SCREEN -> Expected.Control("Shared screen, ${sharedScreenValue()}", height = SECTION_HEIGHT)
        SIGNED_IN_DEVICES -> Expected.Control("$SIGNED_IN_DEVICES_NAME, Unknown", height = SECTION_HEIGHT)
        else -> Expected.Control("About, Octave ", height = SECTION_HEIGHT, named = Naming.Start)
    }

    private fun soundValue(): String = if (soundChosen) "Chosen by you" else AUTOMATIC

    private fun sharedScreenValue(): String = if (straight) STRAIGHT_HERE else ASK

    private fun choices(): List<String> = when (section) {
        PLAYBACK -> STEPS.map { "$it seconds" } + listOfNotNull("Match frame rate".takeIf { MATCHES_FRAME_RATE })
        SOUND -> listOf(AUTOMATIC, CHOOSE_SOUND) + SOUND_FORMATS.takeIf { soundChosen }.orEmpty()
        SHARED_SCREEN -> listOf(ASK, STRAIGHT)
        SIGNED_IN_DEVICES -> listOf(TRY_AGAIN)
        else -> ABOUT_ROWS
    }

    // The switch's name goes on with On or Off and what it does, over two lines; Try again is a quiet pill.
    private fun choiceExpected(): Expected {
        val name = choices()[row]
        if (name == "Match frame rate") return Expected.Block("$name, ")
        // Automatic has a line beneath it, and a format a line or a switch, so each is as tall as its words.
        if (name == AUTOMATIC || name in SOUND_FORMATS) return Expected.Block("$name, ")
        if (name == TRY_AGAIN) return Expected.Control(name, height = TRY_AGAIN_HEIGHT, lift = LIFT_BUTTON)
        return Expected.Control(name, height = ROW_HEIGHT)
    }

    fun press(key: Int): SettingsPress {
        when (key) {
            KEYCODE_BACK -> return back()
            KEYCODE_DPAD_LEFT -> return left()
            KEYCODE_DPAD_UP -> move(-1)
            KEYCODE_DPAD_DOWN -> move(1)
            KEYCODE_DPAD_RIGHT -> if (!inChoices) enterChoices()
            KEYCODE_DPAD_CENTER -> select()
        }
        return SettingsPress.Stays
    }

    // Each section opens as focus reaches it; a failed device list puts focus on Try again at once. A text scrolls,
    // focus staying on it.
    private fun move(step: Int) {
        if (!inChoices) {
            section = (section + step).coerceIn(PLAYBACK, ABOUT)
            if (section == SIGNED_IN_DEVICES) {
                devicesFailed = true
                inChoices = true
                row = 0
            }
            return
        }
        when (pane) {
            SettingsPane.Choices -> row = (row + step).coerceIn(0, choices().lastIndex)
            SettingsPane.Licences -> licence = (licence + step).coerceIn(0, LICENCES.lastIndex)
            SettingsPane.Text, SettingsPane.Credits -> Unit
        }
    }

    // From the sections to the rail; from anywhere at the right back to the sections.
    private fun left(): SettingsPress {
        if (!inChoices) return SettingsPress.ToRail
        toSections()
        return SettingsPress.Stays
    }

    // Into the choices, on the one in use, or the first.
    private fun enterChoices() {
        row = when (section) {
            PLAYBACK -> STEPS.indexOf(step)
            SOUND -> if (soundChosen) 1 else 0
            SHARED_SCREEN -> if (straight) 1 else 0
            else -> 0
        }
        inChoices = true
    }

    // A choice applies at once, focus staying on it; Try again asks the server again; Licenses and Credits open a step
    // deeper.
    private fun select() {
        if (!inChoices) return enterChoices()
        when (pane) {
            SettingsPane.Choices -> choose(choices()[row])
            SettingsPane.Licences -> pane = SettingsPane.Text
            SettingsPane.Text, SettingsPane.Credits -> Unit
        }
    }

    private fun choose(name: String) {
        when (name) {
            AUTOMATIC -> soundChosen = false
            CHOOSE_SOUND -> soundChosen = true
            in SOUND_FORMATS -> Unit
            ASK -> straight = false
            STRAIGHT -> straight = true
            TRY_AGAIN -> Unit
            "Licenses" -> {
                licence = 0
                pane = SettingsPane.Licences
            }
            "Credits" -> pane = SettingsPane.Credits
            "Match frame rate" -> Unit
            else -> step = STEPS[row]
        }
    }

    private fun toSections() {
        inChoices = false
        pane = SettingsPane.Choices
    }

    // Back a step, changing nothing: a licence's text to the licences, the licences or credits to the row that opened
    // them, the choices to the sections; from the sections Settings closes.
    private fun back(): SettingsPress {
        if (!inChoices) return SettingsPress.Closed
        when (pane) {
            SettingsPane.Choices -> inChoices = false
            SettingsPane.Text -> pane = SettingsPane.Licences
            SettingsPane.Licences -> backTo("Licenses")
            SettingsPane.Credits -> backTo("Credits")
        }
        return SettingsPress.Stays
    }

    private fun backTo(name: String) {
        pane = SettingsPane.Choices
        row = ABOUT_ROWS.indexOf(name)
    }

    companion object {
        // Kept on the device, so they last from one run to the next. The gate starts from cleared app data, at the
        // defaults.
        private var step = 10
        private var straight = false
        private var soundChosen = false
    }
}

// From Settings' first section: Up going nowhere, the sections down and back, Signed-in devices failing and Try again
// retried and Back out; Right into the skip step, 5, 30 and 10 seconds chosen, the ends going nowhere and Left out;
// Sound, Choose them myself chosen, every format reached and Automatic again; Shared screen, Go straight to this
// account chosen and Ask each time again; About, Credits' text and Back, every
// licence, the last one's text scrolled, FFmpeg's text, Left out of it; Left from the sections to the rail and Right
// back; then Back a step at a time until Settings closes on the account button.
internal fun settingsWalk(): List<Step> = buildList {
    addAll(
        taps(
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_CENTER,
            KEYCODE_BACK,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_UP,
        ),
    )
    addAll(taps(KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
    addAll(
        taps(
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_CENTER,
            *IntArray(6) { KEYCODE_DPAD_DOWN },
            *IntArray(7) { KEYCODE_DPAD_UP },
            KEYCODE_DPAD_CENTER,
            KEYCODE_DPAD_LEFT,
        ),
    )
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    add(Step.Burst(listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER)))
    addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_BACK)))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER))
    add(Step.Hold(KEYCODE_DPAD_DOWN, 11))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_BACK))
    addAll(List(10) { Step.Tap(KEYCODE_DPAD_UP) })
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_BACK, KEYCODE_BACK))
}
