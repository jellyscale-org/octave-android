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
// the gate that nothing is lost at large text. The sort line's one control stays whole, and Down from it reaches the
// card left.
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
        assertFocusedWhole("Sort: Title, A to Z")
        // Sort is the line's one stop: Right and Up stay on it, and Left reaches the rail.
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_UP)
        assertFocusedWhole("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
    }

    // Down from the sort line reaches the card left.
    @Test
    fun downFromTheSortLineReachesTheGrid() {
        // One title a line, Right leaves the grid for the letters, so the card left is the first one.
        val cardLeft = if (textScale >= 2f) "Bumper Cars" else "The Cartographer’s Daughter"
        if (textScale < 2f) compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")

        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused(cardLeft)
        assertFocusedWhole(cardLeft)
    }

    // Along the first row into the letters, up to the first, and down through every one in reading order.
    @Test
    fun everyLetterWithTitlesIsReachedWhole() {
        val columns = when {
            textScale >= 2f -> 1
            textScale >= 1.3f -> 4
            else -> 5
        }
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
    fun everyRowOfTheSortSheetIsReachedWhole() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        listOf("Title, A to Z", "Title, Z to A", "Newest added", "Oldest added").forEachIndexed { index, order ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(order)
        }
        compose.press(KEYCODE_BACK)
        assertFocusedWhole("Sort: Title, A to Z")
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
