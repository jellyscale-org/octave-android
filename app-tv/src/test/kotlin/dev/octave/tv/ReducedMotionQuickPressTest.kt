package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

// Quick presses on Home with the device asking for less motion, turned on once Octave is open: focus still ends
// where slow presses would have put it, whole and with its ring.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ReducedMotionQuickPressTest(textScale: Float) : HomeQuickPresses(textScale) {
    @Before
    fun reduceMotion() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.waitForIdle()
    }

    @Test
    fun quickRightDownUpReturnsToTheNewCard() = quick(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)

    @Test
    fun quickRightBackDownReachesResume() = quick(KEYCODE_DPAD_RIGHT, KEYCODE_BACK, KEYCODE_DPAD_DOWN)

    @Test
    fun quickLeftTwiceThenRightTwice() {
        slow(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
        quick(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)
    }

    @Test
    fun fourRightsAFrameApartReachTheEnd() =
        frameApart(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT)

    // Back on the lead with the first row's place at its last card, Down jumps the page to that row and shows that
    // card, at large text where the row is laid out anew as focus reaches it.
    @Test
    fun quickLeftDownRightFromDetailsReachesTheFirstRowsPlace() {
        slow(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP)
        slow(KEYCODE_DPAD_RIGHT)
        quick(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)
    }

    // Seeded, so every run presses the same keys.
    @Test
    fun randomBursts() {
        val random = Random(2)
        val keys = listOf(
            KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN,
        )

        repeat(40) { burst ->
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

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> = listOf(arrayOf<Any>(1f), arrayOf<Any>(2f))
    }
}
