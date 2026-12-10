package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Continue watching fails while the lists answer: that row's place holds the reason and Try again, and the other rows
// work (screen 05, A row fails).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ContinueWatchingFailsApp::class)
class HomeRowFailsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theOtherRowsWorkAndTryAgainBringsTheRowBack() {
        // Home opens on the next row, which works.
        compose.waitForFocus("The Quiet Coast, 1961")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("The Quiet Coast, 1961")

        // Up reaches the failed row's one button, under its heading; Left and Right go nowhere, Down goes back.
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Try again")
        compose.onNode(hasText("Continue watching")).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try again", compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Try again", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Quiet Coast, 1961")

        // With no lead, Up from the failed row reaches the top bar.
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Home")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")

        // Once the server answers, Try again brings Continue watching back: its first title leads Home, which opens
        // on Resume.
        (compose.activity.application as ContinueWatchingFailsApp).answering = true
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Resume")
        compose.onNode(hasText("The Quiet Coast") and isHeading()).assertExists()
        compose.onNode(hasText("Try again")).assertDoesNotExist()
    }
}
