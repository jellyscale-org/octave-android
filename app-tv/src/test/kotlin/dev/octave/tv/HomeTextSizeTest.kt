package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The viewer changes the text size while on Home, and Android rebuilds the screen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeTextSizeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun largerTextKeepsFocusOnTheSameCardInSight() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Harbour Lights")

        RuntimeEnvironment.setFontScale(1.3f)
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()

        compose.assertFocused("Harbour Lights")
        val bounds = compose.focusedBounds()
        assertTrue("the card is at $bounds", bounds.left >= SAFE_SIDE && bounds.right <= SAFE_RIGHT)
        compose.assertRingAroundFocus(LARGE_PICTURE)
    }

    private companion object {
        const val SAFE_SIDE = 96
        const val SAFE_RIGHT = 1920 - 96
        const val LARGE_PICTURE = 448
    }
}
