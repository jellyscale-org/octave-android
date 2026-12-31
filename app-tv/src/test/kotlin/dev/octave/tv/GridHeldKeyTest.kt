package dev.octave.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FRAME_MILLIS = 16

// Up or Down held in the grid in a non-title order (or one title a line at 200% text), drawn frame by frame: every
// repeat moves one row, and no frame is without focus on screen. In title orders, holding steps by letters instead.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridHeldKeyTest(private val everyMillis: Int, private val textScale: Float, private val columns: Int) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
        if (textScale < 2f) {
            compose.press(KEYCODE_DPAD_UP)
            compose.press(KEYCODE_DPAD_CENTER)
            repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
            compose.press(KEYCODE_DPAD_CENTER)
            compose.press(KEYCODE_DPAD_DOWN)
        }
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun aHeldKeyMovesARowAtEveryRepeatWithFocusAlwaysOnScreen() {
        hold(KEYCODE_DPAD_DOWN, rows = 1..PRESSES)

        hold(KEYCODE_DPAD_UP, rows = PRESSES - 1 downTo 0)
    }

    // `rows` is the row each repeat must reach.
    private fun hold(key: Int, rows: IntProgression) {
        val downTime = SystemClock.uptimeMillis()
        rows.forEachIndexed { count, row ->
            send(KeyEvent(downTime, downTime + count * everyMillis, KeyEvent.ACTION_DOWN, key, count))
            repeat(everyMillis / FRAME_MILLIS) { frame ->
                compose.mainClock.advanceTimeByFrame()
                val focused = compose.onNode(isFocused()).fetchSemanticsNode()
                val reached = focused.config[SemanticsProperties.CollectionItemInfo].rowIndex
                assertEquals("repeat $count", row, reached)
                val height = focused.boundsInRoot.height
                assertEquals("repeat $count, frame $frame: focus is off screen", true, height > 0)
            }
        }
        send(KeyEvent(downTime, downTime + rows.count() * everyMillis, KeyEvent.ACTION_UP, key, 0))
        compose.mainClock.advanceTimeBy(SETTLE_MILLIS)
    }

    private fun send(event: KeyEvent) {
        compose.runOnUiThread { compose.activity.dispatchKeyEvent(event) }
    }

    companion object {
        private const val PRESSES = 5
        private const val SETTLE_MILLIS = 1_500L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "a repeat every {0} ms, text at {1}")
        fun cases(): List<Array<Any>> = listOf(50, 100).flatMap { every ->
            listOf(arrayOf<Any>(every, 1f, 7), arrayOf<Any>(every, 2f, 2))
        }
    }
}
