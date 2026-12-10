package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.grid.PLATE_SUMMARY_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The letter index, written from screen 02's B5, B18 and accessibility rules and the TV supplement's F5 and F6. The
// TV has no Jump to a letter button: Right from the end of a row is the way in.
// Films has titles under every letter but A, D, F, X and Z; the one title in another script files under #.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class LetterIndexTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
    }

    // Right from the last column enters the letters at the current one; Right there does nothing.
    @Test
    fun rightFromTheLastColumnEntersTheLettersAtTheCurrentOne() {
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Grandad’s 80th")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to G")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to G")
    }

    // Even a short last row's end enters the letters, at its title's letter; Left there chooses it.
    @Test
    fun rightFromTheEndOfTheShortLastRowEntersTheLetters() {
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused(LAST_FILM)

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Jump to #")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused(LAST_FILM)
    }

    // Letters with no titles are skipped, and Up and Down stop at the ends.
    @Test
    fun upAndDownSkipLettersWithoutTitlesAndStopAtTheEnds() {
        enterAtB()

        listOf("C", "E", "G").forEach { letter ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused("Jump to $letter")
        }
        repeat(4) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Jump to #")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Jump to #")
        repeat(25) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Jump to Y")
    }

    // In title order the grid follows the letters, so the first title under one is in view.
    @Test
    fun theGridFollowsTheLetters() {
        enterAtB()
        // C, E, G, H, I, J, K, L, M.
        repeat(9) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Jump to M")

        val card = compose.card("Midnight Laundromat").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("the card is at $card", card.top >= 0 && card.bottom <= SAFE_FOOT)
    }

    @Test
    fun selectFocusesTheFirstTitleUnderTheLetter() {
        enterAtB()
        repeat(9) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Midnight Laundromat")
        compose.assertFocusedCaption()
    }

    // A title reached from the letters is brought to the top where every focused row sits, its ring whole: the list
    // keeps the plate's `m` gap above it rather than laying the row flush under the plate's foot.
    @Test
    fun aTitleReachedFromTheLettersKeepsEveryRowsPlace() {
        enterAtB()
        repeat(9) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Midnight Laundromat")
        assertEquals(545f, compose.focusedArea("card-picture").top, 1f)
        compose.assertFocusedCaption()
    }

    // The first title under L is Lantern Ferry: The Long Quiet files under L too, after it.
    @Test
    fun leftAlsoChooses() {
        enterAtB()
        // C, E, G, H, I, J, K, L.
        repeat(8) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_LEFT)

        compose.assertFocused("Lantern Ferry")
        compose.assertFocusedCaption()
    }

    @Test
    fun backReturnsToTheCardLeft() {
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Grandad’s 80th")
        compose.assertFocusedCaption()
    }

    // There is no button to go up to: the letters are chosen from the index itself.
    @Test
    fun thereIsNoJumpToALetterButton() {
        compose.onNode(hasText("Jump to a letter")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Jump to a letter")).assertDoesNotExist()
    }

    // A screen reader meets the letters as a group named Letters, each a button, after the controls above the grid
    // and before the grid, which keeps loading.
    @Test
    fun aScreenReaderReachesTheLettersBeforeTheGrid() = assertLettersReadBeforeTheGrid(plate = true)

    // Above the default size the plate still heads the screen, so a screen reader meets its summary before the letters.
    @Test
    @Config(fontScale = 1.15f)
    fun aboveTheDefaultSizeTheLettersStillComeAfterThePlatesSummary() =
        assertLettersReadBeforeTheGrid(plate = true)

    private fun assertLettersReadBeforeTheGrid(plate: Boolean) {
        compose.onNode(hasContentDescription("Letters")).assert(hasAnyDescendant(hasContentDescription("Jump to M")))
        compose.card("Jump to M").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        val order = compose.readingOrder()

        val letters = order.indexOf("Jump to #")
        if (plate) {
            assertTrue("$order", order.indexOf("39 films. Sort: Title, A to Z") in 0 until letters)
        } else {
            assertTrue("$order", order.indexOf("Sort: Title, A to Z") in 0 until letters)
            assertTrue("$order", order.indexOf("Finish by: any time") in 0 until letters)
        }
        assertTrue("$order", letters < order.indexOfFirst { it.startsWith("Bumper Cars") })
    }

    // In another order, the letters start at the first with titles, and choosing one switches to title order and says
    // so under the count.
    @Test
    fun inAnotherOrderChoosingALetterSwitchesToTitleOrder() {
        sortByNewest()
        repeat(7) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Jump to #")
        // B, C, E, G, H, I, J, K, L, M, N.
        repeat(11) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Neon Allotment")
        // The plate's summary line says so; the hidden heading says it too while the plate shows.
        compose.onNode(hasTestTag(PLATE_SUMMARY_TAG) and hasText("Sorted by title, A to Z, to jump to N."), useUnmergedTree = true)
            .assertIsDisplayed()
        // Until the next change.
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Sorted by title, A to Z, to jump to N.")).assertDoesNotExist()
    }

    // In another order, Left leaves the letters as Back does, changing nothing.
    @Test
    fun inAnotherOrderLeftLeavesTheLettersUnchanged() {
        sortByNewest()
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to #")
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_LEFT)

        compose.assertFocused("Low Tide at Marrow Bay")
        compose.onNode(hasText("39 films. Sort: Newest added")).assertIsDisplayed()
    }

    // In another order the grid stays as it is while focus moves through the letters.
    @Test
    fun inAnotherOrderTheGridStaysWhileTheLettersMove() {
        sortByNewest()
        repeat(7) { compose.press(KEYCODE_DPAD_RIGHT) }
        val first = compose.card(FILMS_NEWEST.first()).fetchSemanticsNode().boundsInRoot

        repeat(10) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.assertFocused("Jump to M")
        assertEquals(first, compose.card(FILMS_NEWEST.first()).assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
    }

    // The letters follow the filters in use: only letters with titles shown can take focus.
    @Test
    fun theLettersFollowTheFilters() {
        compose.press(KEYCODE_DPAD_UP)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Jump to V")
        repeat(3) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Jump to G")

        listOf("N", "R", "V", "V").forEach { letter ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused("Jump to $letter")
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Velvet Static")
    }

    // From Bumper Cars, the first card: along the row into the letters at G, then up to B past E and C.
    private fun enterAtB() {
        repeat(7) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Jump to G")
        repeat(3) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Jump to B")
    }

    // Sort is the filter line's last stop, four along from All.
    private fun sortByNewest() {
        compose.press(KEYCODE_DPAD_UP)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused(FILMS_NEWEST.first())
    }
}
