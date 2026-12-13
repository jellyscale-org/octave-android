package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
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

// A quick thumb sends presses with nothing drawn between them. The focused row must still end up where every
// focused row sits, whole and with its words.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridQuickPressTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun quickUpThenDownKeepsTheFocusedRowInPlace() =
        assertBurstReturnsToItsRow(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)

    @Test
    fun quickUpTwiceThenDownTwiceKeepsFocusVisible() {
        assertBurstReturnsToItsRow(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused(ROW_FIVE_FIRST)
    }

    @Test
    fun quickDownThenUpKeepsTheFocusedRowInPlace() =
        assertBurstReturnsToItsRow(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextQuickUpThenDownKeepsTheFocusedRowInPlace() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        val top = compose.focusedBounds().top

        compose.pressTogether(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)
        compose.waitForIdle()

        compose.assertFocused(LARGE_ROW_FIVE_FIRST)
        assertEquals(top, compose.focusedBounds().top, 1f)
    }

    // Back and Down come before the card just reached is drawn: it must be the one returned to, and kept.
    @Test
    fun quickRightBackRightReturnsToTheNewCard() =
        assertBackReturnsToTheNewCard(KEYCODE_DPAD_RIGHT, "The Cartographer’s Daughter")

    @Test
    fun quickDownBackRightReturnsToTheNewCard() =
        assertBackReturnsToTheNewCard(KEYCODE_DPAD_DOWN, "Glasshouse")

    // One title a line, Right reaches the letters and Back returns from them to the card left, so Down then moves on
    // to the next title.
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextQuickRightBackDownReachesTheNextCard() =
        assertBackReturnsToTheNewCard(KEYCODE_DPAD_RIGHT, "The Cartographer’s Daughter", then = KEYCODE_DPAD_DOWN)

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextQuickDownBackRightReturnsToTheNewCard() =
        assertBackReturnsToTheNewCard(KEYCODE_DPAD_DOWN, "The Cartographer’s Daughter")

    private fun assertBackReturnsToTheNewCard(move: Int, card: String, then: Int = KEYCODE_DPAD_RIGHT) {
        compose.openFilms()

        compose.pressTogether(move, KEYCODE_BACK, then)

        compose.assertFocused(card)
        // And it is the card kept while away.
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(card)
    }

    // Seeded, and nothing here waits on a clock of its own, so every run presses the same keys.
    @Test
    fun randomBurstsAlwaysEndWithTheFocusedCardInPlace() {
        compose.openFilms()
        val top = compose.focusedBounds().top
        // Away from the first row, so that no burst of four reaches the sort line.
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        val random = Random(1)
        val keys = listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)

        repeat(40) { burst ->
            val pressed = IntArray(random.nextInt(2, 5)) { keys.random(random) }
            compose.pressTogether(*pressed)
            compose.backToTheGrid()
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

    private fun assertBurstReturnsToItsRow(vararg keys: Int) {
        compose.openFilms()
        val top = compose.focusedBounds().top
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.pressTogether(*keys)

        compose.assertFocused(ROW_FIVE_FIRST)
        assertEquals(top, compose.focusedBounds().top, 1f)
        compose.assertFocusedCaption()
    }

    private companion object {
        const val ROW_FIVE_FIRST = "Pebble Arithmetic"
        const val LARGE_ROW_FIVE_FIRST = "The Glass Sea"
    }
}
