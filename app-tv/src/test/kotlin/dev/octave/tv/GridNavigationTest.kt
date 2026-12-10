package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.tv.home.CAPTION_TAG

// What a viewer with a remote sees on Films and Shows, written from octave-docs: docs/design/screens/02-films-and-shows.md
// and the TV supplement's focus rules.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun filmsOpensOnItsFirstCardUnderThePlate() {
        compose.openFilms()

        compose.assertFocused("Bumper Cars")
        compose.assertFocusedCaption()
        compose.onNode(hasText("39 films. Sort: Title, A to Z")).assertIsDisplayed()
        compose.onNode(hasText("Jump to a letter")).assertDoesNotExist()
    }

    // Leading articles are ignored: The Long Quiet files under L, after Lantern Ferry.
    @Test
    fun filmsAreInTitleOrderWithLeadingArticlesIgnored() {
        compose.openFilms()

        FILMS_BY_TITLE.forEachIndexed { index, title ->
            compose.card(title).assert(SemanticsMatcher("is at ${index / 7}, ${index % 7}") {
                val place = it.config.getOrNull(SemanticsProperties.CollectionItemInfo)
                place?.rowIndex == index / 7 && place.columnIndex == index % 7
            })
            if (index % 7 == 6) compose.press(KEYCODE_DPAD_DOWN)
        }
    }

    @Test
    fun showsSayANewEpisodeOrElseTheNumberOfSeasons() {
        compose.openShows()

        compose.assertFocused("Atlas of Small Things")
        compose.onNode(hasText("27 shows. Sort: Title, A to Z")).assertIsDisplayed()
        compose.card("Atlas of Small Things").assertContentDescriptionEquals("Atlas of Small Things, 1 season")
        compose.card("Fieldwork").assertContentDescriptionEquals("Fieldwork, 3 seasons")
        compose.card("Kettle Hill Dispatch")
            .assertContentDescriptionEquals("Kettle Hill Dispatch, no picture, New episode")
    }

    // A card's name joins the title, its facts and the time left.
    @Test
    fun aStartedFilmSaysTheTimeLeft() {
        compose.openFilms()

        compose.card("Glasshouse").assertContentDescriptionEquals("Glasshouse, 2024, 51 minutes left")
    }

    @Test
    fun aCutTitleIsStillReadWholeInAGridOfRowsAndColumns() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.assertFocused(LONG_FILM)
        compose.card(LONG_FILM)
            .assertContentDescriptionEquals("$LONG_FILM, no picture, 2013")
            .assert(SemanticsMatcher("is in the fifth row, fifth column") {
                val place = it.config.getOrNull(SemanticsProperties.CollectionItemInfo)
                place?.rowIndex == 4 && place.columnIndex == 4
            })
        val grid = compose.onNode(
            hasContentDescription("Films") and SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo),
        ).fetchSemanticsNode().config[SemanticsProperties.CollectionInfo]
        assertEquals(6, grid.rowCount)
        assertEquals(7, grid.columnCount)
    }

    @Test
    fun sevenToARowAndFocusNeverWraps() {
        compose.openFilms()

        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Bumper Cars")
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Grandad’s 80th")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(ROW_TWO_END)
        repeat(6) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused(ROW_TWO_START)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Bumper Cars")
    }

    @Test
    fun aCardWithNoneBelowGoesToTheLastCardOfTheNextRow() {
        compose.openFilms()
        // The last full row's last card, above a last row of four.
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Velvet Static")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)
        compose.assertFocusedCaption()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("The Tin Observatory")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)
    }

    @Test
    fun theLastRowHasNoCardBelow() {
        compose.openFilms()
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("A Weathervane for Ida")

        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused("A Weathervane for Ida")
    }

    // The grid keeps one whole row in view, with the next row's pictures starting below its captions and showing
    // no words. LP4 asks for rows `l` apart and for the next row not to peek; those contradict at the default text
    // size, and octave-docs#42 proposes the wording this holds to.
    @Test
    fun theGridScrollsAWholeRowAtATimeAndTheRowBelowShowsNoWords() {
        compose.openFilms()
        val firstRowTop = compose.focusedBounds().top
        val nextRow = compose.card(ROW_TWO_START).fetchSemanticsNode().boundsInRoot
        assertTrue("the next row starts at ${nextRow.top}", nextRow.top > compose.focusedArea("card-caption").bottom)
        compose.screen().assertNoWords(nextRow)

        repeat(5) { row ->
            assertFocusedCardIsWhole(firstRowTop, "row ${row + 1}")
            compose.press(KEYCODE_DPAD_DOWN)
        }
        assertFocusedCardIsWhole(firstRowTop, "last row")
        compose.onNode(hasText("39 films. Sort: Title, A to Z")).assertIsDisplayed()

        repeat(5) { row ->
            compose.press(KEYCODE_DPAD_UP)
            assertFocusedCardIsWhole(firstRowTop, "going up ${row + 1}")
        }
        compose.assertFocused("Bumper Cars")
    }

    // The row below starts a step's `l` under the lowest last baseline among the row's captions, not under a line
    // box's foot, so the gap the grid shows while it moves a row is the rhythm's step.
    @Test
    fun theNextRowsPicturesStartAStepUnderTheLowestCaptionBaseline() {
        compose.openFilms()
        val below = compose.card(ROW_TWO_START).fetchSemanticsNode().boundsInRoot.top
        val lowest = compose.onAllNodes(hasTestTag(CAPTION_TAG), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot.bottom }
            .filter { it < below }
            .max()

        assertEquals(
            "the next row starts at $below, the lowest caption at $lowest",
            Tokens.sysSpaceL.toFloat(),
            below - lowest,
            1f,
        )
    }

    @Test
    @Config(fontScale = 1.29f)
    fun everyRowStaysInTheSafeAreaJustBelowLargeText() {
        compose.openFilms()

        repeat(7) {
            assertTrue(compose.focusedBounds().bottom <= SAFE_FOOT)
            compose.assertFocusedCaption()
            compose.press(KEYCODE_DPAD_DOWN)
        }
    }

    @Test
    fun theRowAboveIsOnScreenAtOnceGoingUp() {
        compose.openFilms()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.mainClock.autoAdvance = false

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeByFrame()

        compose.card(ROW_THREE_START).assertIsDisplayed()
    }

    // Up from the grid reaches the filter line, then the screen's own tab. Down from the tab returns to what had
    // focus last, and Right along the line reaches Sort, whose Down is the card left.
    @Test
    fun upFromTheFirstRowReachesTheFiltersTheTabAndDownComesBack() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("All")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Films")
        // Moving along the tabs changes nothing.
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("All")

        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Glass Sea")
    }

    @Test
    fun backGoesToTheTopBarThenDownReturnsToTheSameCard() {
        compose.openShows()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Shows")
        assertFalse(compose.activity.isFinishing)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused("The Understudies")
        compose.assertFocusedCaption()
    }

    // From the quick filters or Sort, Back returns to the card left, not to the top bar.
    @Test
    fun backFromTheControlsAboveReturnsToTheGrid() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("All")
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_BACK)
        compose.assertFocused("The Cartographer’s Daughter")

        compose.press(KEYCODE_DPAD_UP)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_BACK)
        compose.assertFocused("The Cartographer’s Daughter")
        assertFalse(compose.activity.isFinishing)
    }

    // The quick filters and Sort stop at their ends; Right never jumps from them to the letters.
    @Test
    fun theControlsAboveTheGridStopAtTheirEnds() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("All")
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Finish by: any time")

        // Right from the last filter reaches Sort, and Right stops there; Left returns to the last filter.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Finish by: any time")
    }

    @Test
    fun aSecondBackLeaves() {
        compose.openFilms()
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun filmsAndShowsEachKeepTheirCardWhileAway() {
        compose.openFilms()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Atlas of Small Things")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused(ROW_THREE_SECOND)
        compose.assertFocusedCaption()

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Crumb")
    }

    @Test
    fun theCardIsKeptThroughHome() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Resume")

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused(ROW_TWO_START)
    }

    @Test
    fun choosingTheTabOfTheScreenShownReturnsToItsCard() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("The Cartographer’s Daughter")
    }

    @Test
    fun theSameCardHasFocusAfterAndroidRebuildsTheScreen() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.activityRule.scenario.recreate()

        compose.assertFocused(ROW_FIVE_SECOND)
        compose.assertFocusedCaption()
    }

    @Test
    fun quickPressesNeverLeaveFocusOffScreenOrLeaveOctave() {
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")

        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedBounds().bottom <= SAFE_FOOT)
        compose.assertFocusedCaption()

        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_BACK)
        compose.assertFocused("Films")
        assertFalse(compose.activity.isFinishing)
    }

    // The row above has not scrolled away yet, and its cards reach further right than the short last row: Right still
    // enters the letters from the short row's end.
    @Test
    fun aQuickRightAtTheEndOfTheShortLastRowEntersTheLetters() {
        compose.openFilms()
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Jump to #")
    }

    private fun assertFocusedCardIsWhole(top: Float, where: String) {
        val bounds = compose.focusedBounds()
        assertEquals("$where: top", top, bounds.top, 1f)
        assertTrue("$where ends at ${bounds.bottom}", bounds.bottom <= SAFE_FOOT)
        compose.assertFocusedCaption()
    }

    private companion object {
        const val ROW_TWO_START = "Hum"
        const val ROW_TWO_END = "Low Tide at Marrow Bay"
        const val ROW_THREE_START = "Midnight Laundromat"
        const val ROW_THREE_SECOND = "Moth and Meridian"
        const val ROW_FIVE_SECOND = "Tape 7"
    }
}

internal fun AndroidComposeTestRule<*, MainActivity>.openFilms() = openTab(1)

internal fun AndroidComposeTestRule<*, MainActivity>.openShows() = openTab(2)

private fun AndroidComposeTestRule<*, MainActivity>.openTab(right: Int) {
    press(KEYCODE_DPAD_UP)
    repeat(right) { press(KEYCODE_DPAD_RIGHT) }
    press(KEYCODE_DPAD_CENTER)
}
