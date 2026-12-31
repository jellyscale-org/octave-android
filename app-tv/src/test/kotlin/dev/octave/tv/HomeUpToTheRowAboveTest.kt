package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Up from a row goes to the row above it, wherever the page had got to when the keys came. Right, Down, Down, Up,
// Down from Continue watching's first card: the second Down has no row to reach, and comes while the page is still
// gliding to Recently added; Up then goes to Continue watching, not past it to the lead, so the last Down ends on
// Recently added's first card.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ContinueSampleApp::class)
class HomeUpToTheRowAboveTest(private val framesBetweenDowns: Int) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun upFromTheSecondRowReachesTheFirstHoweverFarThePageHadGlided() {
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Saltmarsh Radio")

        compose.mainClock.autoAdvance = false
        pressThenDraw(KEYCODE_DPAD_RIGHT, frames = 0)
        pressThenDraw(KEYCODE_DPAD_DOWN, framesBetweenDowns)
        pressThenDraw(KEYCODE_DPAD_DOWN, GLIDE_FRAMES)
        pressThenDraw(KEYCODE_DPAD_UP, frames = 1)
        assertFocusStartsWith("Nine Winters North")
        pressThenDraw(KEYCODE_DPAD_DOWN, frames = 0)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertFocusStartsWith("The Long Quiet")
    }

    private fun assertFocusStartsWith(name: String) =
        assertEquals(name, compose.focusedNameOrNull().orEmpty().take(name.length))

    private fun pressThenDraw(key: Int, frames: Int) {
        compose.pressUndrawn(key)
        repeat(frames) { compose.mainClock.advanceTimeByFrame() }
    }

    companion object {
        // More than the page's glide takes, so it has ended before Up.
        private const val GLIDE_FRAMES = 13

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} frames between the Downs")
        fun cases(): List<Int> = (0..5).toList()
    }
}
