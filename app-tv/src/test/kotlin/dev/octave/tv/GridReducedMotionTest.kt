package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

// Films with the device asking for less motion: the list jumps a whole row at a time, and quick presses still end
// with the focused row where every focused row sits.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridReducedMotionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.openFilms()
    }

    @Test
    fun downJumpsToTheNextRow() {
        val top = compose.focusedBounds().top
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_DOWN))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_DOWN))
        }
        val tops = List(30) {
            compose.mainClock.advanceTimeByFrame()
            compose.focusedBounds().top
        }
        compose.mainClock.autoAdvance = true
        // The first frame may still show the list where it was; from the next, the row is in place.
        assertEquals("the list glided: $tops", listOf(top), tops.drop(1).distinct())
    }

    // Seeded, so every run presses the same keys.
    @Test
    fun randomBurstsEndWithTheFocusedRowInPlace() {
        val top = compose.focusedBounds().top
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        val random = Random(3)
        val keys = listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)

        repeat(30) { burst ->
            val pressed = IntArray(random.nextInt(2, 5)) { keys.random(random) }
            compose.pressTogether(*pressed)
            compose.leaveTheLetters()
            val bounds = compose.focusedBounds()
            assertEquals("burst $burst ${pressed.toList()}", top, bounds.top, 1f)
            assertTrue("burst $burst ends at ${bounds.bottom}", bounds.bottom <= 1080 - 54)
            compose.assertFocusedCaption()
            repeat(4) { if (isOnFirstRows()) compose.press(KEYCODE_DPAD_DOWN) }
        }
    }

    private fun isOnFirstRows(): Boolean {
        val place = compose.onNode(isFocused()).fetchSemanticsNode()
            .config[SemanticsProperties.CollectionItemInfo]
        return place.rowIndex < 4
    }
}
