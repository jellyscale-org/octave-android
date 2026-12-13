package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A focused episode card's lifted ring closes round its still wherever the row rests, its place bar never touching
// it: Season 2 of Saltmarsh Radio opens its first three episodes watched, so their stills carry a full bar on their
// foot, and Left back along the row rests each at the row's start.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class EpisodeRingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun theRingClosesRoundEveryCardAlongTheRow() = assertRingRoundEveryCard(large = false)

    @Test
    @Config(fontScale = 1.3f)
    fun atLargerTextTheRingClosesRoundEveryCardAlongTheRow() = assertRingRoundEveryCard(large = true)

    private fun assertRingRoundEveryCard(large: Boolean) {
        compose.openSaltmarshRadio(large)
        enterTheCards()
        compose.assertFocused("4, The Night Ferry")

        repeat(3) { stepAndAssertRing(KEYCODE_DPAD_RIGHT, large) }
        compose.assertFocused("7, Low Pressure")
        repeat(6) { stepAndAssertRing(KEYCODE_DPAD_LEFT, large) }
        compose.assertFocused("1, Back on Air")
    }

    private fun stepAndAssertRing(key: Int, large: Boolean) {
        compose.press(key)
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertRingAroundFocus(if (large) null else STILL_WIDTH)
    }

    // Down from the action, past the choices however many lines they take, to the open season's card.
    private fun enterTheCards() {
        var presses = 0
        while (presses < MOST_DOWNS && !compose.focusedName().first().isDigit()) {
            compose.press(KEYCODE_DPAD_DOWN)
            presses++
        }
        compose.mainClock.advanceTimeBy(SETTLE)
    }

    private companion object {
        const val SETTLE = 1_000L
        const val MOST_DOWNS = 6
        const val STILL_WIDTH = 344
    }
}
