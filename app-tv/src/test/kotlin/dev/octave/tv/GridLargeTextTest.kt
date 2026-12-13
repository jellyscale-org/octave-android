package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.grid.PLATE_TITLE_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Films and Shows from 130% text: four posters a row with the plate above them, and from 200% one title a line with its
// words beside its poster (the design's boards tv-Films-130 and tv-Films-200).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // At 130% the plate stays above a row of four posters, each captioned, and the letters fold beside them.
    @Test
    @Config(fontScale = 1.3f)
    fun at130ThePlateStaysAboveFourPosters() {
        compose.openFilms()

        compose.onNode(hasTestTag(PLATE_TITLE_TAG), useUnmergedTree = true).assertExists()
        assertFocusedCaptionIsInside("the first card")
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("East of the Orchard")
        assertFocusedCaptionIsInside("the fourth card")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to E")
    }

    // From 200% one title takes a line: its poster, then its title and facts beside it, whole.
    @Test
    @Config(fontScale = 2f)
    fun at200OneTitleTakesALineWithItsWordsBesideIt() {
        compose.openFilms()

        assertFocusedCardIsWhole("the first title")
        val card = compose.focusedBounds()
        val picture = compose.focusedArea("card-picture")
        assertEquals("the poster's width", 280f, picture.width, 1f)
        assertTrue("the words start left of ${picture.right}", compose.focusedArea("card-title").left > picture.right)
        assertTrue("the card is one title a line", card.width > picture.width)

        // Right leaves the line for the letters, at the title's letter.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to B")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Bumper Cars")
        // Down reaches the next title's line.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Cartographer’s Daughter")
        assertFocusedCardIsWhole("the second title")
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
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
    }

    // Every title of the list, one a line, is whole inside the safe area with its words beside it.
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEveryTitleIsWholeWithItsWords() {
        compose.openFilms()

        repeat(FILMS_BY_TITLE.size - 1) { row ->
            assertFocusedCardIsWhole("title ${row + 1}")
            compose.press(KEYCODE_DPAD_DOWN)
        }
        compose.assertFocused(LAST_FILM)
        assertFocusedCardIsWhole("the last title")
    }

    // The letters fold into three columns, read down each in turn: # to H, I to Q, R to Z. Up and Down go through
    // every letter in that order; Right and Left move along a row of the fold, to the nearest letter with titles where
    // that row's has none; Left from the first column returns to the grid, choosing the letter in title order.
    @Test
    @Config(fontScale = 1.3f)
    fun atLargeTextTheFoldedLettersMoveByColumnAndRow() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Jump to E")

        listOf("N", "W", "W").forEach { letter ->
            compose.press(KEYCODE_DPAD_RIGHT)
            compose.assertFocused("Jump to $letter")
        }
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused("Jump to E")
        // From the foot of the first column to the head of the next.
        listOf("G", "H", "I").forEach { letter ->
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
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("East of the Orchard")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to E")

        compose.press(KEYCODE_BACK)

        compose.assertFocused("East of the Orchard")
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

    // A poster's caption is inside the safe area under it.
    private fun assertFocusedCaptionIsInside(where: String) {
        val caption = compose.focusedArea("card-caption")
        assertTrue("$where has no caption", caption.width > 0f && caption.height > 0f)
        assertTrue("$where ends at ${caption.bottom}", caption.bottom <= SAFE_FOOT)
    }

    // The focused card is whole inside the safe area, its words drawn, and its title and facts beside its poster.
    private fun assertFocusedCardIsWhole(where: String) {
        val bounds = compose.focusedBounds()
        assertTrue("$where is $bounds", bounds.top >= 0 && bounds.bottom <= SAFE_FOOT)
        assertTrue("$where has no words", compose.focusedArea("card-title").width > 0f)
        assertTrue("$where has no facts", compose.focusedArea("card-facts").width > 0f)
    }
}
