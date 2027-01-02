package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import dev.octave.tv.accounts.ServedProfiles
import java.util.concurrent.atomic.AtomicBoolean
import mockwebserver3.MockResponse

internal const val NOTHING_SET = "Film’s audio, no subtitles"

// Answers the profile list so from when the TV asks to act as a profile. Before that Who's watching? reads it, once or
// twice as the activity is or isn't rebuilt; after it, only what reads for Settings does.
internal fun ServedProfiles.listOnceChosen(answer: (Sent) -> MockResponse) {
    val chosen = AtomicBoolean()
    selection = {
        chosen.set(true)
        null
    }
    list = { if (chosen.get()) answer(it) else null }
}

// Opens Settings, whose first section is Languages, and waits for the profile's own to show as its value.
internal fun AndroidComposeTestRule<*, MainActivity>.openLanguages(value: String) {
    openSettingsFromHome()
    waitForLanguages(value)
}

internal fun AndroidComposeTestRule<*, MainActivity>.waitForLanguages(value: String) =
    waitUntil(TIMEOUT) { focusedNameOrNull() == "Languages, $value" }

// Whether the section's row says this value, wherever focus is.
internal fun AndroidComposeTestRule<*, MainActivity>.languagesAre(value: String): Boolean =
    onAllNodes(hasContentDescription("Languages, $value")).fetchSemanticsNodes().isNotEmpty()

// Down a menu's rows until one is reached; a menu holds fewer rows than this presses.
internal fun AndroidComposeTestRule<*, MainActivity>.pressDownTo(name: String) {
    repeat(200) {
        if (focusedName() == name) return
        press(KEYCODE_DPAD_DOWN)
    }
    throw AssertionError("$name was never reached; focus is on ${focusedName()}")
}
