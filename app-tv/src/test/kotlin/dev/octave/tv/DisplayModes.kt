package dev.octave.tv

import androidx.compose.ui.test.junit4.AndroidComposeTestRule

// A display mode at a film's rate, and none, which leaves the choice to the TV.
internal const val FILM_MODE = 7
internal const val TV_CHOOSES = 0

// The player's own ask before Android 12, which the fake player doesn't make.
internal fun AndroidComposeTestRule<*, MainActivity>.playerAsksForMode(modeId: Int) = runOnUiThread {
    activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = modeId }
}

internal fun AndroidComposeTestRule<*, MainActivity>.modeAskedFor(): Int =
    runOnUiThread { activity.window.attributes.preferredDisplayModeId }
