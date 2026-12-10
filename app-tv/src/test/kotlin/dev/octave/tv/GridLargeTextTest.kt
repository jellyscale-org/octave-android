package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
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

// Films and Shows from 130% text, written from the large-text rules of
// octave-docs: docs/design/screens/02-films-and-shows.md.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // At large text: two cards across, each with its whole title and meta beside its poster.
    @Test
    @Config(fontScale = 1.3f)
    fun largeTextShowsTwoCardsAcross() = assertTwoAcross()

    @Test
    @Config(fontScale = 2f)
    fun largestTextShowsTwoCardsAcross() = assertTwoAcross()

    // Right from the second column reaches the letters, at the current one, and Left returns.
    private fun assertTwoAcross() {
        compose.openFilms()
        compose.assertRingAroundFocus(LARGE_PICTURE_WIDTH)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Cartographer’s Daughter")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to C")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("The Cartographer’s Daughter")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Copper Sky")
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextTheFilterLineScrollsAwayAndUpBringsItBack() {
        compose.openFilms()
        compose.onNode(hasText("39 films")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("39 films")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_UP)

        compose.assertFocused("Bumper Cars")
        compose.onNode(hasText("39 films")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("All")
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Sort: Title, A to Z")
        // At large text Sort takes a line of its own under the filters, so Up crosses the filters first.
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Films")
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEveryCardIsWholeWithItsWords() {
        compose.openFilms()

        // Twenty rows of two, the last holding one card, from which Right would enter the letters.
        repeat(20) { row ->
            assertLargeCardIsWhole("row ${row + 1}, left")
            if (row == 19) return@repeat
            compose.press(KEYCODE_DPAD_RIGHT)
            assertLargeCardIsWhole("row ${row + 1}, right")
            compose.press(KEYCODE_DPAD_DOWN)
            compose.press(KEYCODE_DPAD_LEFT)
        }
        compose.assertFocused(LAST_FILM)
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextDownFromARightCardReachesALoneLastCard() {
        compose.openShows()
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(12) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("A Year on Skerry Street")
        val width = compose.focusedBounds().width

        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused("Zinc Roof Diaries")
        // Still half the row.
        assertEquals(width, compose.focusedBounds().width, 1f)
    }

    // The letters fold into three columns, read down each in turn: # to H, I to Q, R to Z. Up and Down go through
    // every letter in that order; Right and Left move along a row of the fold, to the nearest letter with titles where
    // that row's has none; Left from the first column returns to the grid, choosing the letter in title order.
    @Test
    @Config(fontScale = 1.3f)
    fun atLargeTextTheFoldedLettersMoveByColumnAndRow() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to C")

        listOf("L", "U", "U").forEach { letter ->
            compose.press(KEYCODE_DPAD_RIGHT)
            compose.assertFocused("Jump to $letter")
        }
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused("Jump to C")
        // From the foot of the first column to the head of the next.
        listOf("E", "G", "H", "I").forEach { letter ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused("Jump to $letter")
        }
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Jump to H")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to Q")
        // Z has no films: the nearest letter with some in its column.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to Y")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Jump to P")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Jump to G")

        compose.press(KEYCODE_DPAD_LEFT)

        compose.assertFocused("The Glass Sea")
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextBackFromAnyColumnOfLettersReturnsToTheCardLeft() {
        compose.openFilms()
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Jump to L")

        compose.press(KEYCODE_BACK)

        compose.assertFocused("The Cartographer’s Daughter")
    }

    // A screen reader reads the folded letters down each column in turn, as Up and Down move.
    @Test
    @Config(fontScale = 1.3f)
    fun atLargeTextAScreenReaderReadsDownEachColumnOfLetters() = assertLettersReadDownEachColumn()

    @Test
    @Config(fontScale = 2f)
    fun atLargestTextAScreenReaderReadsDownEachColumnOfLetters() = assertLettersReadDownEachColumn()

    private fun assertLettersReadDownEachColumn() {
        compose.openFilms()

        val letters = compose.readingOrder().filter { it.startsWith("Jump to ") }

        assertEquals((listOf('#') + ('A'..'Z')).map { "Jump to $it" }, letters)
    }

    private fun assertLargeCardIsWhole(where: String) {
        val bounds = compose.focusedBounds()
        assertTrue("$where is $bounds", bounds.top >= 0 && bounds.bottom <= SAFE_FOOT)
        val screen = compose.screen()
        screen.assertWords(compose.focusedArea("card-title"))
        screen.assertWords(compose.focusedArea("card-facts"))
        compose.assertRingAroundFocus(LARGE_PICTURE_WIDTH)
    }

    private companion object {
        const val LARGE_PICTURE_WIDTH = 200
    }
}
