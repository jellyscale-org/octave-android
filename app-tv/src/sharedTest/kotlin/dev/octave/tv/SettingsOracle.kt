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
private const val LANGUAGES_SECTION = 0
private const val NAME = 1
private const val PLAYBACK = 2
private const val SOUND = 3
private const val SHARED_SCREEN = 4
private const val SIGNED_IN_DEVICES = 5
private const val ACCOUNT = 6
private const val ABOUT = 7

// The sections that ask the server.
private val ASKED = listOf(LANGUAGES_SECTION, SIGNED_IN_DEVICES)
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
internal val LIMITS = listOf("Best for this TV") + listOf(1080, 720, 540, 360, 240).map { "Up to ${it}p" }
private const val ASK = "Ask who’s watching"
private const val SIGNED_IN_DEVICES_NAME = "Signed-in devices"
private const val TRY_AGAIN = "Try again"

// The sample account's name; its address follows it.
private const val ACCOUNT_NAME = "Maya Linden"
private const val USE_ANOTHER_ADDRESS = "Use another address"
private const val SIGN_OUT = "Sign out"
private const val CANCEL = "Cancel"
private val ABOUT_ROWS = listOf("Licenses", "Credits")
private const val CREDITS = "This product uses the TMDB API"
private val LICENCES = listOf(
    "Octave, GNU General Public License 3.0 or later",
    "FFmpeg 9.1, GNU Lesser General Public License 2.1 or later",
    "dolby_vision 3.5.0, MIT License",
    "Rust Standard Library 1.101.0, MIT License, Unicode License v3 and zlib License",
    "Android Jetpack, with Compose, Media3 and DataStore, Apache License 2.0",
    "Kotlin and its kotlinx libraries, Apache License 2.0",
    "Guava, Apache License 2.0",
    "OkHttp, Apache License 2.0",
    "Okio, Apache License 2.0",
    "ZXing, Apache License 2.0",
    "Protocol Buffers, inside DataStore, BSD 3-Clause License",
    "Public Suffix List, inside OkHttp, Mozilla Public License 2.0",
    "Phosphor Icons 2.1.1, MIT License",
    "Geist, SIL Open Font License 1.1",
    "Geist Serif, SIL Open Font License 1.1",
)

// Octave offers its own Match frame rate only before Android 12, where the system's own setting decides.
private val MATCHES_FRAME_RATE = Build.VERSION.SDK_INT < Build.VERSION_CODES.S

// A choice, 48 dp tall, its whole touch target, and a section, 46 dp, which Android reports at its 48 dp touch target.
private const val ROW_HEIGHT = 48
private const val SECTION_HEIGHT = 46

// Account's section has a third line, the server's address.
private const val ACCOUNT_SECTION_HEIGHT = 62
private const val TRY_AGAIN_HEIGHT = 36
private const val QUESTION_BUTTON_HEIGHT = 36

private enum class SettingsPane { Choices, Licences, Text, Credits }

// What a press in Settings did: nothing outside it, or took focus to the menu, Settings staying open.
internal enum class SettingsPress { Stays, ToRail }

internal class SettingsOracle(private val profile: String) {
    private val goStraight = "Go straight to $profile"
    private val straightHere = "Straight to $profile"

    // The sample server this TV is signed in to is absent, so Languages and Signed-in devices fail at once and put
    // focus on Try again, as Settings opens on Languages and whenever either is reached.
    private var section = LANGUAGES_SECTION
    private var inChoices = true
    private var pane = SettingsPane.Choices
    private var row = 0
    private var licence = 0

    // The question over the Account section's rows, while one is open.
    private var question: AccountQuestionOracle? = null

    // A licence's row and a text are taller than a touch target, and reported as drawn.
    val expected: Expected
        get() {
            if (!inChoices) return sectionExpected()
            question?.let { return it.expected }
            return when (pane) {
                SettingsPane.Choices -> choiceExpected()
                SettingsPane.Licences -> Expected.Block(LICENCES[licence])
                // A licence's text is read after its name.
                SettingsPane.Text -> Expected.Block("${LICENCES[licence]}. ")
                SettingsPane.Credits -> Expected.Block(CREDITS)
            }
        }

    // Select on Go straight to the profile would open the next run straight to it, past the Who's watching? the gate
    // opens on: only the scripted walk chooses it, and Ask who's watching again after.
    // A format's row on a TV that doesn't report it opens the TV's own settings, leaving Octave: only Automatic and
    // Choose them myself are selected. Select on the name opens the keyboard.
    val maySelect: Boolean
        get() {
            if (!inChoices || pane != SettingsPane.Choices) return true
            return section != NAME && choices()[row] != goStraight && choices()[row] !in SOUND_FORMATS
        }

    // The section's name, then its value. About's value, Octave's version, changes from build to build.
    private fun sectionExpected(): Expected = when (section) {
        LANGUAGES_SECTION -> Expected.Control("Languages, Couldn’t load", height = SECTION_HEIGHT)
        NAME -> Expected.Control("Name, $profile", height = SECTION_HEIGHT)
        PLAYBACK -> Expected.Control("Playback, ${playbackValue()}", height = SECTION_HEIGHT)
        SOUND -> Expected.Control("Sound, ${soundValue()}", height = SECTION_HEIGHT)
        SHARED_SCREEN -> Expected.Control("Shared screen, ${sharedScreenValue()}", height = SECTION_HEIGHT)
        SIGNED_IN_DEVICES -> Expected.Control("$SIGNED_IN_DEVICES_NAME, Couldn’t load", height = SECTION_HEIGHT)
        ACCOUNT -> Expected.Control("Account, $ACCOUNT_NAME, ", height = ACCOUNT_SECTION_HEIGHT, named = Naming.Start)
        else -> Expected.Control("About, Octave ", height = SECTION_HEIGHT, named = Naming.Start)
    }

    private fun playbackValue(): String {
        val skip = "Skip by $step seconds"
        val chosen = limit ?: return skip
        return "$skip · $chosen"
    }

    private fun soundValue(): String = if (soundChosen) "Chosen by you" else AUTOMATIC

    private fun sharedScreenValue(): String = if (straight) straightHere else ASK

    private fun choices(): List<String> = when (section) {
        NAME -> listOf("Name")
        PLAYBACK -> STEPS.map { "$it seconds" } + listOfNotNull("Match frame rate".takeIf { MATCHES_FRAME_RATE }) + LIMITS
        SOUND -> listOf(AUTOMATIC, CHOOSE_SOUND) + SOUND_FORMATS.takeIf { soundChosen }.orEmpty()
        SHARED_SCREEN -> listOf(ASK, goStraight)
        in ASKED -> listOf(TRY_AGAIN)
        ACCOUNT -> listOf(USE_ANOTHER_ADDRESS, SIGN_OUT)
        else -> ABOUT_ROWS
    }

    // The switch's name goes on with On or Off and what it does, over two lines; Try again is a quiet pill.
    private fun choiceExpected(): Expected {
        val name = choices()[row]
        if (name == "Match frame rate") return Expected.Block("$name, ")
        // Automatic has a line beneath it, and a format a line or a switch, so each is as tall as its words.
        if (name == AUTOMATIC || name in SOUND_FORMATS || name in LIMITS) return Expected.Block("$name, ")
        if (name == TRY_AGAIN) return Expected.Control(name, height = TRY_AGAIN_HEIGHT, lift = LIFT_BUTTON)
        return Expected.Control(name, height = ROW_HEIGHT)
    }

    fun press(key: Int): SettingsPress {
        val asked = question
        if (asked != null) {
            if (asked.press(key)) question = null
            return SettingsPress.Stays
        }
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

    // Each section opens as focus reaches it; one that failed puts focus on Try again at once. A text scrolls, focus
    // staying on it.
    private fun move(step: Int) {
        if (!inChoices) {
            val reached = (section + step).coerceIn(LANGUAGES_SECTION, ABOUT)
            if (reached == section) return
            section = reached
            if (section in ASKED) enterChoices()
            return
        }
        when (pane) {
            SettingsPane.Choices -> row = (row + step).coerceIn(0, choices().lastIndex)
            SettingsPane.Licences -> licence = (licence + step).coerceIn(0, LICENCES.lastIndex)
            SettingsPane.Text, SettingsPane.Credits -> Unit
        }
    }

    // From the sections to the menu; from anywhere at the right back to the sections.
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
            goStraight -> straight = true
            USE_ANOTHER_ADDRESS, SIGN_OUT -> question = AccountQuestionOracle(name)
            TRY_AGAIN -> Unit
            "Licenses" -> {
                licence = 0
                pane = SettingsPane.Licences
            }
            "Credits" -> pane = SettingsPane.Credits
            "Match frame rate" -> Unit
            in LIMITS -> limit = name.takeIf { row != choices().size - LIMITS.size }
            else -> step = STEPS[row]
        }
    }

    private fun toSections() {
        inChoices = false
        pane = SettingsPane.Choices
    }

    // Back a step, changing nothing: a licence's text to the licences, the licences or credits to the row that opened
    // them, the choices to the sections; from the sections to the menu, Settings staying open.
    private fun back(): SettingsPress {
        if (!inChoices) return SettingsPress.ToRail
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
        // The player's How it plays chooses it too.
        var limit: String? = null
        private var straight = false
        private var soundChosen = false
    }
}

// The question Use another address or Sign out asks, in place of the two: Cancel over the action, then, as the sample's
// absent server never ends a sign-in, Try again over Cancel.
private class AccountQuestionOracle(action: String) {
    private var buttons = listOf(CANCEL, action)
    private var focused = CANCEL

    val expected: Expected get() = Expected.Control(focused, height = QUESTION_BUTTON_HEIGHT, lift = LIFT_BUTTON)

    // Answers whether the question closed. Focus never wraps between the buttons.
    fun press(key: Int): Boolean {
        when (key) {
            KEYCODE_BACK -> return true
            KEYCODE_DPAD_UP -> focused = buttons.first()
            KEYCODE_DPAD_DOWN -> focused = buttons.last()
            KEYCODE_DPAD_CENTER -> {
                if (focused == CANCEL) return true
                buttons = listOf(TRY_AGAIN, CANCEL)
                focused = TRY_AGAIN
            }
        }
        return false
    }
}

// From Languages, which failed as Settings opened: Try again retried and Back out, Up going nowhere, into Languages
// again from Name and Left out; the sections down and back, Signed-in devices failing and Try again retried and
// Back out; Right into the skip step, 5 and 30 seconds chosen, the last picture limit and Best for this TV chosen, 10
// seconds chosen again, the ends going nowhere and Left out; Sound, Choose
// them myself chosen, every format reached and Automatic again; Shared screen, Go straight to the profile chosen and
// Ask who's watching again; Account's two questions; About, Credits' text and Back, every licence, the last one's text
// scrolled, FFmpeg's text, Left out of it; Left from the sections to the menu and Right back; then Back a step at a
// time until focus is on the menu's Settings row, Settings still open.
internal fun settingsWalk(): List<Step> = buildList {
    addAll(
        taps(
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_CENTER,
            KEYCODE_BACK,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_DOWN,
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
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_UP,
            KEYCODE_DPAD_UP,
        ),
    )
    addAll(taps(KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    // Down past the picture limits to the last, chosen, then Best for this TV again, and up to 10 seconds.
    addAll(taps(*IntArray(8) { KEYCODE_DPAD_DOWN }, KEYCODE_DPAD_CENTER))
    addAll(taps(*IntArray(5) { KEYCODE_DPAD_UP }, KEYCODE_DPAD_CENTER))
    addAll(taps(*IntArray(5) { KEYCODE_DPAD_UP }, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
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
    addAll(accountWalk())
    add(Step.Tap(KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
    add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_BACK)))
    addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER))
    add(Step.Hold(KEYCODE_DPAD_DOWN, 15))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT))
    addAll(taps(KEYCODE_BACK))
    addAll(List(14) { Step.Tap(KEYCODE_DPAD_UP) })
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
    addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_BACK, KEYCODE_BACK))
}

// From the Account section: into its rows, Use another address' question refused and left with Back, Sign out's refused
// and left with Cancel, each back on its row; then Left to the section.
private fun accountWalk(): List<Step> = buildList {
    addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_BACK))
    addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
    addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT))
}
