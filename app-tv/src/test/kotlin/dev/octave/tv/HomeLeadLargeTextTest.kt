package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Home's lead at 130% and 200%: its picture gives way to its ground and its words grow, every control reached with the
// D-pad, whole inside the safe area.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeLeadLargeTextTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
    }

    // The title stays clear of the rail; Play, Details and the first row are reached in turn, each whole inside the
    // safe area, and Up comes back.
    @Test
    fun theLeadIsWalkedToItsRowAndBack() {
        val title = compose.onNode(hasText("The Long Quiet") and isHeading()).fetchSemanticsNode().boundsInRoot
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        assertTrue("the title at $title runs into the rail at $rail", title.left > rail.right && title.top >= PAGE_SAFE_TOP)

        compose.assertFocused(PLAY)
        compose.assertFocusedInsideTheSafeArea("Play at ${textScale * 100}%")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.assertFocusedInsideTheSafeArea("Details at ${textScale * 100}%")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused(PLAY)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
        compose.assertFocusedInsideTheSafeArea("the row at ${textScale * 100}%")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused(PLAY)

        // Up again does nothing; Left reaches the rail's current button.
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused(PLAY)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
    }

    companion object {
        private const val PLAY = "Play"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1.3f, 2f)
    }
}
