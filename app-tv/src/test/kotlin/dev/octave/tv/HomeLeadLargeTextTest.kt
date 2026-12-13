package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Home's lead at 130% and 200%: its words grow upward as the note shows whole, and every control is reached with the
// D-pad, whole on screen.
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

    // From 130% the note shows whole: every line is drawn, none cut with an ellipsis, and it stays inside the safe
    // area above the actions.
    @Test
    fun theLeadShowsItsWholeNote() {
        val note = compose.onNode(hasText(A_LATE_NIGHT, substring = true), useUnmergedTree = true)
            .fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        note.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertFalse("the note at ${textScale * 100}% is cut at its last line", layout.isLineEllipsized(layout.lineCount - 1))
        assertFalse("the note at ${textScale * 100}% is cut at its foot", layout.didOverflowHeight)
        assertTrue("the note at ${textScale * 100}% takes ${layout.lineCount} lines", layout.lineCount > 2)

        val bounds = note.boundsInRoot
        assertTrue(
            "the note at $bounds is not inside the safe area",
            bounds.left >= PAGE_SAFE_LEFT && bounds.right <= PAGE_SAFE_RIGHT && bounds.bottom <= SAFE_FOOT,
        )
        val title = compose.onNode(hasText("Saltmarsh Radio") and isHeading()).fetchSemanticsNode().boundsInRoot
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        assertTrue("the title at $title runs into the rail at $rail", title.left > rail.right && title.top >= PAGE_SAFE_TOP)
    }

    // Resume, Details and the first row are reached in turn, each whole, and Up comes back. From 130% to under 200%
    // they are inside the safe area; at 200% a whole note makes the lead taller than that room, so they are held to
    // the screen.
    @Test
    fun theLeadIsWalkedToItsRowAndBack() {
        compose.assertFocused(RESUME)
        assertLeadControlWhole(RESUME)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        assertLeadControlWhole("Details")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused(RESUME)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
        compose.assertFocusedInsideTheSafeArea("the row at ${textScale * 100}%")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused(RESUME)

        // Up again does nothing; Left reaches the rail's current button.
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused(RESUME)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
    }

    private fun assertLeadControlWhole(name: String) {
        val bounds = compose.focusedBounds()
        assertTrue("$name at $bounds is off screen at ${textScale * 100}%", bounds.top >= 0f && bounds.bottom <= SCREEN_FOOT)
        if (textScale < LARGEST_TEXT) compose.assertFocusedInsideTheSafeArea("$name at ${textScale * 100}%")
    }

    companion object {
        private const val RESUME = "Resume"
        private const val LARGEST_TEXT = 2f
        private const val SCREEN_FOOT = 1080f

        // The start of the lead's note in the sample library.
        private const val A_LATE_NIGHT = "A late-night presenter"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1.3f, 2f)
    }
}
