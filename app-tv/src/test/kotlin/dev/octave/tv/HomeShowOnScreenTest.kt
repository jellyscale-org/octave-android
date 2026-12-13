package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.isFocused
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A screen reader asks for the card it reads to be shown, which scrolls the row only until the card meets the
// screen's edge. The focused card still comes to rest where a press would leave it, with its ring, in whatever
// frame the screen reader asks; and the screen reader's own scrolling along a row still goes as asked.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeShowOnScreenTest(textScale: Float) : HomeQuickPresses(textScale) {
    @Test
    fun theFocusedCardRestsWhereverItIsShownFrom() {
        slow(KEYCODE_DPAD_DOWN)
        listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT).forEach(::shownInEachFrameAfter)
    }

    @Test
    fun aPageAlongTheRowGoesAsAsked() {
        slow(KEYCODE_DPAD_DOWN)
        val before = scrolled()
        perform(focusedRow(), AccessibilityAction.ACTION_SCROLL_FORWARD.id)
        compose.waitForIdle()
        val moved = scrolled() - before
        assertTrue("the row moved $moved", moved >= PAGE)
    }

    // A screen reader that follows focus asks to show the card focus reaches, in whichever frame it gets to.
    private fun shownInEachFrameAfter(key: Int) {
        val back = if (key == KEYCODE_DPAD_RIGHT) KEYCODE_DPAD_LEFT else KEYCODE_DPAD_RIGHT
        (0..FRAMES).forEach { frames ->
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.runOnUiThread {
                compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            }
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
            perform(compose.onNode(isFocused()), AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            compose.mainClock.autoAdvance = true
            expected.press(key)
            assertSettled("${KeyEvent.keyCodeToString(key)}, shown after $frames frames")
            slow(back)
        }
        slow(key)
    }

    private fun focusedRow() = compose.onNode(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and hasAnyDescendant(isFocused()),
    )

    private fun scrolled(): Float =
        focusedRow().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

    // As Android performs it on a screen reader's behalf.
    private fun perform(node: SemanticsNodeInteraction, action: Int) {
        val id = node.fetchSemanticsNode().id
        compose.runOnUiThread { composeView().accessibilityNodeProvider.performAction(id, action, null) }
    }

    private fun composeView(): View {
        var view: View = compose.activity.findViewById(android.R.id.content)
        while (view is ViewGroup && view.javaClass.simpleName != "AndroidComposeView") view = view.getChildAt(0)
        return view
    }

    companion object {
        // Long enough for any glide to have finished.
        private const val FRAMES = 30

        // The content's width, from beside the rail to the safe area's end: a page is at least that.
        private const val PAGE = 1920f - CONTENT_START - 96

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> = listOf(arrayOf<Any>(1f), arrayOf<Any>(2f))
    }
}
