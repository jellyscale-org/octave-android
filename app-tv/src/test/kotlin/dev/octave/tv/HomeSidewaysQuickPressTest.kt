package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

// Quick Left and Right along Home's rows, at default text and where one card fills the row.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeSidewaysQuickPressTest(textScale: Float) : HomeQuickPresses(textScale) {
    @Test
    fun quickRightThenLeft() {
        slow(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        quick(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT)
    }

    @Test
    fun quickLeftTwiceThenRightTwice() {
        slow(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        quick(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
    }

    @Test
    fun quickLeftThenRightAtTheEndOfARow() {
        slow(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        quick(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)
    }

    // Seeded, and nothing here waits on a clock of its own, so every run presses the same keys.
    @Test
    fun randomBursts() {
        val random = Random(1)
        val keys = listOf(
            KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN,
        )

        repeat(60) { burst ->
            val pressed = mutableListOf<Int>()
            repeat(random.nextInt(2, 6)) {
                var key = keys.random(random)
                // Up from the lead would leave Home for the top bar.
                if (key == KEYCODE_DPAD_UP && expected.onLead) key = KEYCODE_DPAD_DOWN
                pressed += key
                expected.press(key)
            }
            compose.pressTogether(*pressed.toIntArray())
            assertSettled("burst $burst ${pressed.map(KeyEvent::keyCodeToString)}")
        }
    }

    @Test
    fun rightThenLeftAFrameApart() = frameApart(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT)

    @Test
    fun fourRightsAFrameApartReachTheEnd() =
        frameApart(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)

    @Test
    fun aRowKeepsItsPlaceAfterRightsAndDownAFrameApart() {
        frameApart(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN)
        slow(KEYCODE_DPAD_UP)
        assertSettled("back up")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> = listOf(arrayOf<Any>(1f), arrayOf<Any>(1.3f), arrayOf<Any>(2f))
    }
}
