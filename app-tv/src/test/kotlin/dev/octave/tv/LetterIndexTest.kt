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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The letter index. The TV has no Jump to a letter button: Right from the end of a row is the way in.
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
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Glasshouse")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to G")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to G")
    }

    // Even a short last row's end enters the letters, at its title's letter; Left there chooses it.
    @Test
    fun rightFromTheEndOfTheShortLastRowEntersTheLetters() {
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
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
        compose.onNode(hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    // A title reached from the letters is brought to the top where every focused row sits, its ring whole, with the
    // controls around the grid left where they were.
    @Test
    fun aTitleReachedFromTheLettersKeepsEveryRowsPlace() {
        enterAtB()
        repeat(9) { compose.press(KEYCODE_DPAD_DOWN) }
        val sort = compose.card("Sort: Title, A to Z").fetchSemanticsNode().boundsInRoot
        val letter = compose.card("Jump to M").fetchSemanticsNode().boundsInRoot

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Midnight Laundromat")
        assertEquals(640f, compose.focusedArea("card-picture").top, 1f)
        assertEquals(sort, compose.card("Sort: Title, A to Z").fetchSemanticsNode().boundsInRoot)
        assertEquals(letter, compose.card("Jump to M").fetchSemanticsNode().boundsInRoot)
        compose.onNode(hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    // The first title under L is Lantern Ferry: The Long Quiet files under L too, after it.
    @Test
    fun leftAlsoChooses() {
        enterAtB()
        // C, E, G, H, I, J, K, L.
        repeat(8) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_LEFT)

        compose.assertFocused("Lantern Ferry")
        compose.onNode(hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    @Test
    fun backReturnsToTheCardLeft() {
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Glasshouse")
        compose.onNode(hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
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
    fun aScreenReaderReachesTheLettersBeforeTheGrid() = assertLettersReadBeforeTheGrid()

    // Above the default size the sort line still heads the screen, so a screen reader meets it before the letters.
    @Test
    @Config(fontScale = 1.15f)
    fun aboveTheDefaultSizeTheLettersStillComeAfterTheSortLine() = assertLettersReadBeforeTheGrid()

    private fun assertLettersReadBeforeTheGrid() {
        compose.onNode(hasContentDescription("Letters")).assert(hasAnyDescendant(hasContentDescription("Jump to M")))
        compose.card("Jump to M").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        val order = compose.readingOrder()

        val letters = order.indexOf("Jump to #")
        assertTrue("$order", order.indexOf("Sort: Title, A to Z") in 0 until letters)
        assertTrue("$order", letters < order.indexOfFirst { it.startsWith("Bumper Cars") })
    }

    // In another order, the letters start at the first with titles, and choosing one switches to title order and says
    // so under the count.
    @Test
    fun inAnotherOrderChoosingALetterSwitchesToTitleOrder() {
        sortByNewest()
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Jump to #")
        // B, C, E, G, H, I, J, K, L, M, N.
        repeat(11) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Neon Allotment")
        // The line above the grid says the order switched: Sort now shows Title, A to Z.
        compose.onNode(control("Sort: Title, A to Z")).assertExists()
    }

    // In another order, Left leaves the letters as Back does, changing nothing.
    @Test
    fun inAnotherOrderLeftLeavesTheLettersUnchanged() {
        sortByNewest()
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to #")
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_LEFT)

        compose.assertFocused("Midnight Laundromat")
        compose.onNode(hasContentDescription("39 films")).assertExists()
        compose.onNode(control("Sort: Newest added")).assertExists()
    }

    // In another order the grid stays as it is while focus moves through the letters.
    @Test
    fun inAnotherOrderTheGridStaysWhileTheLettersMove() {
        sortByNewest()
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        val first = compose.card(FILMS_NEWEST.first()).fetchSemanticsNode().boundsInRoot

        repeat(10) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.assertFocused("Jump to M")
        assertEquals(first, compose.card(FILMS_NEWEST.first()).assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
    }

    // Focusing a letter never paints the ring's dark edge over the neighboring letter above it.
    @Test
    fun focusingALetterLeavesTheNeighborAboveWhole() {
        enterAtB()
        // Let the backdrop load off thread and finish crossfading behind the letters before comparing pixels.
        repeat(40) {
            Thread.sleep(10)
            compose.mainClock.advanceTimeByFrame()
        }
        compose.waitForIdle()
        val above = compose.card("Jump to B").fetchSemanticsNode().boundsInRoot
        val before = copyArea(compose.screen(), above)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Jump to C")
        val after = copyArea(compose.screen(), above)

        val lost = before.indices.count { index ->
            isGlyph(before[index]) && isDark(after[index])
        }
        assertEquals("focusing C erased $lost pixels of B above it", 0, lost)
    }

    private fun copyArea(screen: android.graphics.Bitmap, box: androidx.compose.ui.geometry.Rect): List<Int> =
        (box.top.toInt() until box.bottom.toInt()).flatMap { y ->
            (box.left.toInt() until box.right.toInt()).map { x -> screen.getPixel(x, y) }
        }

    private fun isGlyph(pixel: Int): Boolean =
        android.graphics.Color.red(pixel) > 100 ||
            android.graphics.Color.green(pixel) > 100 ||
            android.graphics.Color.blue(pixel) > 100

    // An anti-aliased glyph edge blended over the neighbor's dark band behind it may dip by a few levels (e.g. R 105 -> 99)
    // without erasing the glyph; a ring painted over the glyph replaces it with ground (#101010) or dark ink.
    private fun isDark(pixel: Int): Boolean =
        android.graphics.Color.red(pixel) < 60 &&
            android.graphics.Color.green(pixel) < 60 &&
            android.graphics.Color.blue(pixel) < 60

    // From Bumper Cars, the first card: along the row into the letters at G, then up to B past E and C.
    private fun enterAtB() {
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Jump to G")
        repeat(3) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Jump to B")
    }

    // Sort is the line's only stop, and the list of orders opens on the order in use.
    private fun sortByNewest() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        // Choosing leaves focus on the pill; Down reaches the first card of the new order.
        compose.assertFocused("Sort: Newest added")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST.first())
    }
}
