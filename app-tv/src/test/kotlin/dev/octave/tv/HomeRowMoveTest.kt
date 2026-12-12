package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Down into a row whose cards are still below the screen, and Up into one whose cards are above it: from the frame
// the key lands in, every frame shows the ring whole round the card focus moved to, while the page moves to the row.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeRowMoveTest(textScale: Float) : HomeQuickPresses(textScale) {
    @Test
    fun downIntoTheRowBelowKeepsTheRingInSight() = assertRingInEveryFrameAfter(KEYCODE_DPAD_DOWN)

    @Test
    fun upIntoTheRowAboveKeepsTheRingInSight() {
        slow(KEYCODE_DPAD_DOWN)
        assertRingInEveryFrameAfter(KEYCODE_DPAD_UP)
    }

    private fun assertRingInEveryFrameAfter(key: Int) {
        val name = KeyEvent.keyCodeToString(key)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        expected.press(key)
        repeat(FRAMES) { frame ->
            compose.mainClock.advanceTimeByFrame()
            compose.assertFocused(expected.card)
            val card = compose.focusedBounds()
            val screen = compose.onRoot().captureToImage().asAndroidBitmap()
            val ring = screen.pixels().anyRing(RING_LEAST, RING_BAND, ::isRing)
            assertNotNull("$name: no whole ring ${frame + 1} frames after the key, ${expected.card} at $card", ring)
            val middleX = (ring!!.outer.left + ring.outer.right) / 2f
            val middleY = (ring.outer.top + ring.outer.bottom) / 2f
            val around = middleX in card.left..card.right && middleY in card.top..card.bottom
            assertTrue("$name: the ring at ${ring.outer} is not round ${expected.card} at $card", around)
        }
        compose.mainClock.autoAdvance = true
        assertSettled(name)
    }

    companion object {
        // Long enough for the page's glide to have finished.
        private const val FRAMES = 40

        // As the focus gate reads a ring on a 1080p TV.
        private const val RING_LEAST = 48
        private const val RING_BAND = 8

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> = listOf(arrayOf<Any>(1f), arrayOf<Any>(2f))
    }
}
