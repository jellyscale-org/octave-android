package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Quick moves between Home's lead, its rows and the rail, at default and at the largest text: a row is entered at
// the card just reached, and the lead at Resume.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeQuickPressTest(textScale: Float) : HomeQuickPresses(textScale) {
    @Test
    fun quickRightDownUpReturnsToTheNewCard() = quick(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)

    @Test
    fun quickRightBackRightReachesResume() = quick(KEYCODE_DPAD_RIGHT, KEYCODE_BACK, KEYCODE_DPAD_RIGHT)

    @Test
    fun quickLeftDownRightReturnsToTheFirstCard() = quick(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)

    @Test
    fun quickUpDownReturnsToTheFirstRowsCard() = quick(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)

    @Test
    fun quickUpRightDownLeavesDetailsForTheFirstRow() = quick(KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN)

    @Test
    fun quickDownsThenUpsReachResume() =
        quick(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP)

    @Test
    fun quickDownRightUpDownKeepsTheLowerRowsNewCard() =
        quick(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> = listOf(arrayOf<Any>(1f), arrayOf<Any>(2f))
    }
}
