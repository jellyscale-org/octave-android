package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Above the default text size, Recently added's pictures give way so its captions stay on screen, but no further than
// that: one step larger, the row's words would pass the foot of the safe area.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomePictureFitTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun theRowsPicturesAreTheLargestThatKeepItsWordsOnScreen() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.press(KEYCODE_DPAD_DOWN)
        // Long enough for the plate to settle and the pictures to take every step back.
        repeat(MOST_STEPS + 1) {
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }

        val picture = compose.focusedArea("card-picture")
        val rowFoot = compose.onAllNodes(hasTestTag("card-caption"), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .filter { it.top > picture.top && !it.isEmpty }
            .maxOf { it.bottom }
        assertTrue("the row's words end at $rowFoot", rowFoot <= SAFE_FOOT)
        // One step larger: an eighth of the poster's width wider, and half as much again taller.
        val oneStepTaller = POSTER_WIDTH / 8f * 3 / 2
        val atFullSize = picture.width >= POSTER_WIDTH
        assertTrue(
            "pictures ${picture.width} px wide although one step larger fits, words ending at $rowFoot",
            atFullSize || rowFoot + oneStepTaller > SAFE_FOOT,
        )
    }

    companion object {
        private const val SAFE_FOOT = 1080 - 54
        private const val POSTER_WIDTH = 216f
        private const val MOST_STEPS = 3

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun scales(): List<Float> = listOf(1.15f, 1.29f)
    }
}
