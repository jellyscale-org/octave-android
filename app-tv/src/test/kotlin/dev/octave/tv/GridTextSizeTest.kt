package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Every control on Films reached with the remote, whole on screen, at each text size the TV offers and at 200%:
// the gate that nothing is lost at large text. Where the quick filters wrap, Left and Right still go through them in
// order, and Down from a filter reaches the grid only from their last line.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.openFilms()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun everyControlAboveTheGridIsReachedWhole() {
        compose.press(KEYCODE_DPAD_UP)
        listOf("All", "Not watched yet", "In progress", "Finish by: any time").forEachIndexed { index, chip ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            assertFocusedWhole(chip)
        }
        repeat(3) { compose.press(KEYCODE_DPAD_LEFT) }
        assertFocusedWhole("All")
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertFocusedWhole("Sort: Title, A to Z")
        // Up leaves the line for the screen's tab; above the default size Sort has a line of its own under the
        // filters, so Up crosses the filters first.
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Films")
    }

    // Down from the filters' last line reaches the card left; above the default size the filters wrap, and Finish by
    // is on the last line.
    @Test
    fun downFromTheFiltersReachesTheGridFromTheirLastLine() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("All")
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Finish by: any time")

        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused("The Cartographer’s Daughter")
        assertFocusedWhole("The Cartographer’s Daughter")
    }

    // Along the first row into the letters, up to the first, and down through every one in reading order.
    @Test
    fun everyLetterWithTitlesIsReachedWhole() {
        val columns = if (textScale >= 1.3f) 2 else 7
        repeat(columns) { compose.press(KEYCODE_DPAD_RIGHT) }
        repeat(LETTERS_WITH_FILMS.size) { compose.press(KEYCODE_DPAD_UP) }
        LETTERS_WITH_FILMS.forEachIndexed { index, letter ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole("Jump to $letter")
        }
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Yarrow Station")
    }

    @Test
    fun everyRowOfBothSheetsIsReachedWhole() {
        compose.press(KEYCODE_DPAD_UP)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        listOf("Title, A to Z", "Title, Z to A", "Newest added", "Oldest added").forEachIndexed { index, order ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(order)
        }
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        listOf("Any time", "22:30", "23:00", "23:30", "00:00", "00:30").forEachIndexed { index, time ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(time)
        }
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Finish by 00:30")
    }

    // While a time is chosen each focused card keeps both lines of when it ends inside the safe area.
    @Test
    fun cardsWithWhenTheyEndStayWhole() {
        compose.press(KEYCODE_DPAD_UP)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        repeat(4) {
            val card = compose.focusedBounds()
            assertTrue("at ${textScale}x the card is at $card", card.top >= 0 && card.bottom <= SAFE_FOOT)
            compose.press(KEYCODE_DPAD_DOWN)
        }
    }

    private fun assertFocusedWhole(name: String) {
        compose.assertFocused(name)
        val bounds = compose.focusedBounds()
        val whole = bounds.top >= 0 && bounds.bottom <= 1080 && bounds.left >= 0 && bounds.right <= 1920
        assertTrue("at ${textScale}x $name is at $bounds", whole)
    }

    companion object {
        private val LETTERS_WITH_FILMS = "#BCEGHIJKLMNOPQRSTUVWY".map { it.toString() }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun scales(): List<Array<Any>> = listOf(1f, 1.15f, 1.29f, 1.3f, 2f).map { arrayOf<Any>(it) }
    }
}
