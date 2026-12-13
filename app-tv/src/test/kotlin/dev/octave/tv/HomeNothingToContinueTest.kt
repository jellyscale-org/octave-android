package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// With nothing to continue, Home has no lead: it says so, and opens on the first row's first card.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = NothingToContinueApp::class)
class HomeNothingToContinueTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun opensOnTheFirstCardUnderTheMessage() {
        compose.waitForFocus("The Quiet Coast")
        compose.onNode(hasText("Nothing to continue yet")).assertIsDisplayed()
        compose.onNode(hasText("Resume")).assertDoesNotExist()

        // The first row is the first line: Up does nothing, and Left reaches the rail.
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("The Quiet Coast")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Quiet Coast")
    }
}
