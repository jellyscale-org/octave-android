package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A screen reader can scroll a row without moving focus. The next Left or Right still ends on a card in sight.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeOutsideScrollTest(textScale: Float) : HomeQuickPresses(textScale) {
    @Test
    fun leftAfterTheRowIsScrolledToItsEnd() {
        slow(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        scrollFocusedRowBy(FAR)
        slow(KEYCODE_DPAD_LEFT)
        assertSettled("Left after the row was scrolled to its end")
    }

    @Test
    fun rightAfterTheRowIsScrolledBackToItsStart() {
        slow(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        scrollFocusedRowBy(-FAR)
        slow(KEYCODE_DPAD_RIGHT)
        assertSettled("Right after the row was scrolled back to its start")
    }

    @Test
    fun leftOnTheFirstCardAfterTheRowIsScrolledAway() {
        slow(KEYCODE_DPAD_DOWN)
        scrollFocusedRowBy(FAR)
        // The first Left brings the card back in sight; the next reaches the rail.
        compose.press(KEYCODE_DPAD_LEFT)
        assertSettled("Left on the first card after the row was scrolled away")
        slow(KEYCODE_DPAD_LEFT)
        assertSettled("Left again")
    }

    // As a screen reader's scroll action does.
    private fun scrollFocusedRowBy(pixels: Float) {
        val row = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            hasAnyDescendant(isFocused())
        compose.onNode(row).performSemanticsAction(SemanticsActions.ScrollBy) { it(pixels, 0f) }
        compose.waitForIdle()
    }

    companion object {
        // Past either end of any row.
        private const val FAR = 100_000f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> = listOf(arrayOf<Any>(1f), arrayOf<Any>(2f))
    }
}
