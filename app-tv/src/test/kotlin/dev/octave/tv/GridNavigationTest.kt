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
import androidx.compose.ui.test.assertIsSelected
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

// What a viewer with a remote sees on Films and Shows.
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
        compose.onNode(hasText("39 films")).assertIsDisplayed()
        compose.onNode(control("Sort: Title, A to Z")).assertExists()
        compose.onNode(hasText("Jump to a letter")).assertDoesNotExist()
    }

    // Leading articles are ignored: The Long Quiet files under L, after Lantern Ferry.
    @Test
    fun filmsAreInTitleOrderWithLeadingArticlesIgnored() {
        compose.openFilms()

        FILMS_BY_TITLE.forEachIndexed { index, title ->
            compose.card(title).assert(SemanticsMatcher("is at ${index / 5}, ${index % 5}") {
                val place = it.config.getOrNull(SemanticsProperties.CollectionItemInfo)
                place?.rowIndex == index / 5 && place.columnIndex == index % 5
            })
            if (index % 5 == 4) compose.press(KEYCODE_DPAD_DOWN)
        }
    }

    @Test
    fun showsSayANewEpisodeOrElseTheNumberOfSeasons() {
        compose.openShows()

        compose.assertFocused("Atlas of Small Things")
        compose.onNode(hasText("27 shows")).assertIsDisplayed()
        compose.onNode(control("Sort: Title, A to Z")).assertExists()
        compose.card("Atlas of Small Things").assertContentDescriptionEquals("Atlas of Small Things, 1 season")
        compose.card("Fieldwork").assertContentDescriptionEquals("Fieldwork, 3 seasons")
        compose.card("Kettle Hill Dispatch")
            .assertContentDescriptionEquals("Kettle Hill Dispatch, no picture, 1 season · New episode")
    }

    // A card's name joins the title and the facts the plate adds. The first release shows no watched state, so no
    // time left is spoken either.
    @Test
    fun aStartedFilmSaysItsFactsAndNoTimeLeft() {
        compose.openFilms()

        compose.card("Glasshouse").assertContentDescriptionEquals("Glasshouse, 2024 · 1 h 43 min")
    }

    @Test
    fun aCutTitleIsStillReadWholeInAGridOfRowsAndColumns() {
        compose.openFilms()
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.assertFocused(LONG_FILM)
        compose.card(LONG_FILM)
            .assertContentDescriptionEquals("$LONG_FILM, no picture, 2013 · 2 h 22 min")
            .assert(SemanticsMatcher("is in the seventh row, third column") {
                val place = it.config.getOrNull(SemanticsProperties.CollectionItemInfo)
                place?.rowIndex == 6 && place.columnIndex == 2
            })
        val grid = compose.onNode(
            hasContentDescription("Films") and SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo),
        ).fetchSemanticsNode().config[SemanticsProperties.CollectionInfo]
        assertEquals(8, grid.rowCount)
        assertEquals(5, grid.columnCount)
    }

    @Test
    fun fiveToARowAndFocusNeverWraps() {
        compose.openFilms()

        // Left from the first column reaches the rail, and Right returns.
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Bumper Cars")
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("The Glass Sea")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(ROW_TWO_END)
        repeat(4) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused(ROW_TWO_START)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Bumper Cars")
    }

    @Test
    fun aCardWithNoneBelowGoesToTheLastCardOfTheNextRow() {
        compose.openFilms()
        // The last full row's last card, above a last row of four.
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Velvet Static")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)
        compose.assertFocusedCaption()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Under the Pylons")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)
    }

    @Test
    fun theLastRowHasNoCardBelow() {
        compose.openFilms()
        repeat(7) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("A Weathervane for Ida")

        compose.press(KEYCODE_DPAD_DOWN)

        compose.assertFocused("A Weathervane for Ida")
    }

    // The grid keeps one whole row in view, with the next row's pictures starting below its captions and showing
    // no words.
    @Test
    fun theGridScrollsAWholeRowAtATimeAndTheRowBelowShowsNoWords() {
        compose.openFilms()
        val firstRowTop = compose.focusedBounds().top
        val nextRow = compose.card(ROW_TWO_START).fetchSemanticsNode().boundsInRoot
        assertTrue("the next row starts at ${nextRow.top}", nextRow.top > compose.focusedArea("card-caption").bottom)
        compose.screen().assertNoWords(nextRow)

        repeat(7) { row ->
            assertFocusedCardIsWhole(firstRowTop, "row ${row + 1}")
            compose.press(KEYCODE_DPAD_DOWN)
        }
        assertFocusedCardIsWhole(firstRowTop, "last row")
        compose.onNode(hasText("39 films")).assertIsDisplayed()

        repeat(7) { row ->
            compose.press(KEYCODE_DPAD_UP)
            assertFocusedCardIsWhole(firstRowTop, "going up ${row + 1}")
        }
        compose.assertFocused("Bumper Cars")
    }

    // Decision 85: the room above each row is the lifted ring's reach plus 16 px of the canvas, measured from the
    // lowest caption under the row above, so focus moving into a row never brings its ring against that row's words.
    @Test
    fun theNextRowsPicturesHoldTheLiftedRingAnd16OverTheLowestCaption() {
        compose.openFilms()
        val below = compose.card(ROW_TWO_START).fetchSemanticsNode().boundsInRoot.top
        val lowest = compose.onAllNodes(hasTestTag(CAPTION_TAG), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot.bottom }
            .filter { it < below }
            .max()

        // Watched from 280 by 420 posters at the default size: the ring reaches 26 px, and 16 more is the room.
        assertEquals(
            "the next row starts at $below, the lowest caption at $lowest",
            42f,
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

    // Up from the grid reaches the filter line, where Up does nothing more. Left reaches the screen's own button on the
    // rail; Right from the rail returns to what had focus last, and Sort's Down is the card left.
    @Test
    fun upFromTheFirstRowReachesTheSortLineAndRightFromTheRailComesBack() {
        compose.openFilms()
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        // Moving along the rail changes nothing.
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Sort: Title, A to Z")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Glass Sea")
    }

    @Test
    fun backGoesToTheRailThenRightReturnsToTheSameCard() {
        compose.openShows()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Shows")
        assertFalse(compose.activity.isFinishing)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Saltmarsh Radio")
        compose.assertFocusedCaption()
    }

    // From Sort, Back returns to the card left, not to the rail.
    @Test
    fun backFromTheSortLineReturnsToTheGrid() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")

        compose.press(KEYCODE_BACK)
        compose.assertFocused("The Cartographer’s Daughter")
        assertFalse(compose.activity.isFinishing)
    }

    // Sort is the line's one stop: Up and Right stay on it, it never jumps to the letters, and Left reaches the rail.
    @Test
    fun theSortLineStopsAtItsEnds() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Sort: Title, A to Z")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
    }

    // A show without a picture is a type card, and the focused card keeps its caption under it, inside the safe
    // area, with its title and facts in its name. The type card draws its title in the picture's place, never in the
    // caption's.
    @Test
    fun theFocusedCardWithoutAPictureKeepsItsCaption() {
        compose.openShows()

        // Ink and Estuary, the first row's last card, has no picture.
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Ink and Estuary")
        assertFocusedCaptionIsWhole("Ink and Estuary")

        // Kettle Hill Dispatch, the first card of the row below, has none either.
        repeat(4) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Kettle Hill Dispatch")
        assertFocusedCaptionIsWhole("Kettle Hill Dispatch")

        // And so does a row the grid has scrolled to.
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("The Tideline Choir")
        assertFocusedCaptionIsWhole("The Tideline Choir")
    }

    // The focused card's caption lies under its picture, inside the safe area, and its name carries the title and facts.
    private fun assertFocusedCaptionIsWhole(title: String) {
        val picture = compose.focusedArea("card-picture")
        val caption = compose.focusedArea("card-caption")
        assertTrue("$title's caption starts at ${caption.top}, its picture ends at ${picture.bottom}", caption.top >= picture.bottom)
        assertTrue("$title's caption ends at ${caption.bottom}", caption.bottom <= SAFE_FOOT)
        assertTrue("$title's caption is empty", caption.width > 0f && caption.height > 0f)
        assertTrue("$title's name", compose.focusedName().startsWith("$title, "))
    }

    @Test
    fun aSecondBackOpensHomeOnItsButtonAndAThirdLeaves() {
        compose.openFilms()
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")
        compose.card("Home").assertIsSelected()
        assertFalse(compose.activity.isFinishing)

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun filmsAndShowsEachKeepTheirCardWhileAway() {
        compose.openFilms()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Atlas of Small Things")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(ROW_THREE_SECOND)
        compose.assertFocusedCaption()

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Crumb")
    }

    @Test
    fun theCardIsKeptThroughHome() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Resume")

        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused(ROW_TWO_START)
    }

    @Test
    fun choosingTheTabOfTheScreenShownReturnsToItsCard() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)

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
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT)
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
        repeat(7) { compose.press(KEYCODE_DPAD_DOWN) }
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
        const val ROW_TWO_START = "Glasshouse"
        const val ROW_TWO_END = "Juniper Switchboard"
        const val ROW_THREE_START = "Kite Season at Orrin Bay"
        const val ROW_THREE_SECOND = "Lantern Ferry"
        const val ROW_FIVE_SECOND = "Picnic Weather"
    }
}

internal fun AndroidComposeTestRule<*, MainActivity>.openFilms() = openTab(1)

internal fun AndroidComposeTestRule<*, MainActivity>.openShows() = openTab(2)

// From Home's opening focus: Left to the rail, down to the tab, Select, and Right into the screen.
private fun AndroidComposeTestRule<*, MainActivity>.openTab(down: Int) {
    press(KEYCODE_DPAD_LEFT)
    repeat(down) { press(KEYCODE_DPAD_DOWN) }
    press(KEYCODE_DPAD_CENTER)
    press(KEYCODE_DPAD_RIGHT)
}
