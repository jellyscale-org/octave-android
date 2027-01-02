package dev.octave.tv

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

// The system keyboard's height at 1080p, as Android reports it to the window: Gboard for Android TV, captured on the
// Shield, stands about this tall.
internal const val KEYBOARD_HEIGHT = 480

// The keyboard as Android reports it to the window: its height at the foot of the screen, so the page lifts as it does
// on a TV. Closing it reports no height at all.
internal fun AndroidComposeTestRule<*, MainActivity>.keyboardOpen() = imeIs(KEYBOARD_HEIGHT)

// Gboard for Android TV as it reaches the window: up, and covering the screen, but without a height to lift by.
internal fun AndroidComposeTestRule<*, MainActivity>.floatingKeyboardOpen() = imeIs(0, shown = true)

internal fun AndroidComposeTestRule<*, MainActivity>.keyboardClosed() = imeIs(0)

private fun AndroidComposeTestRule<*, MainActivity>.imeIs(height: Int, shown: Boolean = height > 0) {
    runOnUiThread {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
            .setVisible(WindowInsetsCompat.Type.ime(), shown)
            .build()
        ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
    }
    waitForIdle()
}

// What a keyboard gets when it asks the focused view for somewhere to type: nothing while none is open.
internal fun AndroidComposeTestRule<*, MainActivity>.keyboardConnection(editor: EditorInfo = EditorInfo()): InputConnection? {
    waitForIdle()
    var connection: InputConnection? = null
    runOnUiThread {
        val focused = activity.window.decorView.findFocus()
        connection = focused?.takeIf { it.onCheckIsTextEditor() }?.onCreateInputConnection(editor)
    }
    return connection
}
