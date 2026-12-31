package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.keyCodeToString
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.grid.PLATE_FACTS_TAG
import dev.octave.tv.grid.PLATE_TITLE_TAG
import dev.octave.tv.grid.PLATE_WORDS_TAG
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

// The plate above Films and Shows: the focused title in Geist Serif at the safe edge with its facts beside it on the
// same baseline, the five posters across under it with their captions inside the safe area, and the screen taking the
// focused title's colour.
private const val SETTLED = 1_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridPlateTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
    }

    // The title starts on the safe edge above the poster row, with the year alone beneath it ending at y 596.
    @Test
    fun theTitleSitsAboveTheGridWithItsFactsOnItsBaseline() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        val words = area(PLATE_WORDS_TAG)
        val title = area(PLATE_TITLE_TAG)
        val facts = area(PLATE_FACTS_TAG)
        val sortLine = compose.onNode(hasContentDescription("Sort: Title, A to Z"), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("the words start at ${words.left}", abs(words.left - 120f) <= 1f)
        assertTrue("the title starts at ${title.top}, the sort line ends at ${sortLine.bottom}", title.top > sortLine.bottom)
        assertTrue("the facts end at ${facts.bottom}, the grid starts at 640", facts.bottom < 640f)
        assertEquals("the words foot stays at 596", 596f, facts.bottom, 1f)
        assertTrue("the title's box is $title", title.width > 0f && title.height > 0f)
        assertTrue("the facts' box is $facts", facts.width > 0f && facts.height > 0f)
    }

    // The plate stays out of the screen's reading order, and the focused card's name carries the title and the facts.
    @Test
    fun thePlateIsNotReadAndTheFocusedCardCarriesItsFacts() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        compose.onNode(hasText("Bumper Cars")).assertDoesNotExist()
        compose.onNode(hasText("2024")).assertDoesNotExist()
        compose.assertFocused("Bumper Cars, 2024 · 1 h 21 min")
    }

    // In the full-picture layout the title and year change immediately with focus, without waiting for the picture rest.
    @Test
    fun thePlateFollowsTheFocusedCardOnceFocusRests() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)
        val first = area(PLATE_TITLE_TAG)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Copper Sky")
        assertNotEquals("the title changed at once with focus", first, area(PLATE_TITLE_TAG))
    }

    // The screen under the plate takes the colour the same title's page takes.
    @Test
    fun theScreenTakesTheFocusedTitlesColour() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(SETTLED)
        compose.waitUntil(5_000) {
            shownColor()?.color != dev.octave.tv.ui.theme.TitleColour.Neutral
        }
        val onTheGrid = checkNotNull(shownColor()).color

        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(SETTLED)
        assertEquals(onTheGrid, checkNotNull(shownColor()).color)
    }

    // Six posters of 240 by 360 across, 24 apart, from x 120 and y 640, with no captions drawn.
    @Test
    fun theGridShowsFivePostersWithTheirCaptionsInsideTheSafeArea() {
        compose.openFilms()

        assertBounds(compose.focusedArea("card-picture"), left = 120, top = 640, right = 120 + 240, bottom = 640 + 360)
        compose.onAllNodes(hasTestTag("card-caption"), useUnmergedTree = true).fetchSemanticsNodes().let {
            assertTrue("expected no captions drawn", it.isEmpty())
        }
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("East of the Orchard")
        assertBounds(
            compose.focusedArea("card-picture"),
            left = 120 + 3 * (240 + 24),
            top = 640,
            right = 120 + 3 * 264 + 240,
            bottom = 1000,
        )
    }

    // The sort line stays above the plate, and Up from the grid reaches it.
    @Test
    fun theSortLineStaysAboveThePlate() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        compose.press(KEYCODE_DPAD_UP)

        compose.assertFocused("Sort: Title, A to Z")
        compose.onNode(hasTestTag(PLATE_TITLE_TAG), useUnmergedTree = true).assertExists()
    }

    // The rule from the Shield: a focused card's lifted ring keeps at least 16 px of the canvas from anything above
    // it, the plate's words included, and the room is reserved so nothing above moves.
    @Test
    fun theFocusedRingsLiftKeepsClearOfThePlate() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertLiftClearance("at the default size")
        assertNothingAboveMoves()
    }

    // A 4K TV shows the same 1920 by 1080 canvas twice as large, so the same ground is 32 of its pixels.
    @Test
    @Config(qualifiers = TV_4K)
    fun at4kTheFocusedRingsLiftKeepsClearOfThePlate() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertLiftClearance("at 4K")
        assertNothingAboveMoves()
    }

    // The tightest room the plate leaves is above the default text size, where its words grow as the grid's posters
    // give way.
    @Test
    @Config(fontScale = 1.15f)
    fun at115TextTheFocusedRingsLiftKeepsClearOfThePlate() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertLiftClearance("at 115% text")
    }

    @Test
    @Config(fontScale = 1.29f)
    fun at129TextTheFocusedRingsLiftKeepsClearOfThePlate() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertLiftClearance("at 129% text")
    }

    // Decision 85: the room above the grid, and above every row, is the lifted ring's reach plus 16 px of the canvas,
    // and nothing above moves for focus. At 115% and 129% text the posters keep their 280 px with that room under the
    // plate's words, as the boards draw them.
    @Test
    fun theRoomAboveTheFirstRowHoldsTheLiftedRingAnd16() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertRoomAboveTheFirstRow("at the default size")
        assertNothingAboveMoves()
    }

    @Test
    @Config(qualifiers = TV_4K)
    fun at4kTheRoomAboveTheFirstRowHoldsTheLiftedRingAnd16() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertRoomAboveTheFirstRow("at 4K")
    }

    @Test
    @Config(fontScale = 1.15f)
    fun at115TextTheRoomAboveTheFirstRowHoldsTheLiftedRingAnd16() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertRoomAboveTheFirstRow("at 115% text")
        assertEquals(240, posterWidth())
    }

    @Test
    @Config(fontScale = 1.29f)
    fun at129TextTheRoomAboveTheFirstRowHoldsTheLiftedRingAnd16() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertRoomAboveTheFirstRow("at 129% text")
        assertEquals(240, posterWidth())
    }

    // At large text the sort line heads the grid, and the first row follows it by decision 85's room.
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextTheRoomAboveTheFirstRowHoldsTheLiftedRingAnd16() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        // The controls' item ends on the lowest of the pill and the count beside it.
        val controls = compose.onNode(control("Sort: Title, A to Z")).fetchSemanticsNode().boundsInRoot
        val count = compose.onNode(hasText("39 films"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val room = canvas(compose.focusedArea("card-picture").top) - canvas(maxOf(controls.bottom, count.bottom))
        assertEquals("the room above the first row is $room", (ringReach() + 16).toFloat(), room, 1f)
    }

    // Decision 85: focus never moves anything. Right along a row and Down the rows leave the grid's top, the poster's
    // width and the focused row's top where they were, at every text size the app draws.
    @Test
    fun focusNeverMovesTheGrid() = assertFocusNeverMovesTheGrid()

    @Test
    @Config(fontScale = 1.15f)
    fun at115FocusNeverMovesTheGrid() = assertFocusNeverMovesTheGrid()

    @Test
    @Config(fontScale = 1.29f)
    fun at129FocusNeverMovesTheGrid() = assertFocusNeverMovesTheGrid()

    @Test
    @Config(fontScale = 1.3f)
    fun at130FocusNeverMovesTheGrid() = assertFocusNeverMovesTheGrid()

    @Test
    @Config(fontScale = 2f)
    fun at200FocusNeverMovesTheGrid() = assertFocusNeverMovesTheGrid()

    private fun assertFocusNeverMovesTheGrid() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)
        val gridTop = gridTop()
        val poster = compose.focusedArea("card-picture").width
        val rowTop = compose.focusedArea("card-picture").top

        // Right along the row, then down two rows and back up, each press given time to settle.
        listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP).forEach { key ->
            compose.press(key)
            compose.mainClock.advanceTimeBy(SETTLED)
            if (!focusIsACard()) return@forEach
            assertEquals("the grid moved at ${keyCodeToString(key)}", gridTop, gridTop(), 1f)
            assertEquals("the poster changed at ${keyCodeToString(key)}", poster, compose.focusedArea("card-picture").width, 1f)
            assertEquals("the row moved at ${keyCodeToString(key)}", rowTop, compose.focusedArea("card-picture").top, 1f)
        }
    }

    // Whether focus is on a card of the grid, rather than the letters or the sort line it leads to.
    private fun focusIsACard(): Boolean = runCatching {
        compose.onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.CollectionItemInfo)
    }.getOrNull() != null

    // Decision 85 with the library's longest caption late in the list: walking focus to it moves nothing, at every text
    // size the app draws, on a 1080p TV and a 4K one.
    @Test
    fun theLongLateCaptionMovesNothing() = assertLongLateCaptionMovesNothing()

    @Test
    @Config(fontScale = 1.15f)
    fun at115TheLongLateCaptionMovesNothing() = assertLongLateCaptionMovesNothing()

    @Test
    @Config(fontScale = 1.29f)
    fun at129TheLongLateCaptionMovesNothing() = assertLongLateCaptionMovesNothing()

    @Test
    @Config(fontScale = 1.3f)
    fun at130TheLongLateCaptionMovesNothing() = assertLongLateCaptionMovesNothing()

    @Test
    @Config(fontScale = 2f)
    fun at200TheLongLateCaptionMovesNothing() = assertLongLateCaptionMovesNothing()

    @Test
    @Config(qualifiers = TV_4K)
    fun at4kTheLongLateCaptionMovesNothing() = assertLongLateCaptionMovesNothing()

    // The grid's top, the poster's width and the focused row's top, relative to the grid, never change on the way to
    // the longest caption's card, which sits late in the list.
    private fun assertLongLateCaptionMovesNothing() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)
        // One Down first: where the sort line heads the list it scrolls away above the focused row, and every row below
        // it then rests in the same place.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(SETTLED)
        val gridTop = gridTop()
        val poster = compose.focusedArea("card-picture").width
        val rowTop = compose.focusedArea("card-picture").top - gridTop

        walkTo(LONG_FILM, fromRow = 1) { _, _ ->
            assertEquals("the grid moved", 0f, gridTop() - gridTop, 1f)
            assertEquals("the poster changed", poster, compose.focusedArea("card-picture").width, 1f)
            assertEquals("the row moved", rowTop, compose.focusedArea("card-picture").top - gridTop, 1f)
        }
    }

    // Along from the row reached, to the title's column, checking after each press.
    private fun walkTo(title: String, fromRow: Int = 0, check: (row: Int, column: Int) -> Unit) {
        val columns = gridColumns()
        val index = FILMS_BY_TITLE.indexOf(title)
        require(index / columns >= fromRow) { "$title is not below row $fromRow" }
        repeat(index / columns - fromRow) { step ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.mainClock.advanceTimeBy(SETTLED)
            check(fromRow + step + 1, 0)
        }
        repeat(index % columns) { column ->
            compose.press(KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(SETTLED)
            check(index / columns, column)
        }
        compose.assertFocused(title)
    }

    // The columns the grid draws, from the collection it reports.
    private fun gridColumns(): Int = compose
        .onNode(hasContentDescription("Films") and SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo))
        .fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].columnCount

    // Decision 85's room, from the top of the grid to the focused row's pictures: the ring's reach and 16 px more.
    private fun assertRoomAboveTheFirstRow(where: String) {
        val gridTop = gridTop()
        val picture = compose.focusedArea("card-picture")
        val room = canvas(picture.top) - canvas(gridTop)
        val wanted = ringReach() + 16
        assertEquals("$where the room above the first row is $room", wanted.toFloat(), room, 1f)
    }

    private fun canvas(px: Float): Float = px / (compose.density.density / 2f)

    private fun posterWidth(): Int = canvas(compose.focusedArea("card-picture").width).roundToInt()

    private fun ringReach(): Int = liftedRingReach(pictureHeight(posterWidth().tvDp, wide = false), PICTURE_LIFT)

    // The grid's own node: the list, whose top is the foot of the plate above it.
    private fun gridTop(): Float = compose
        .onNode(hasContentDescription("Films") and SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo))
        .fetchSemanticsNode().boundsInRoot.top

    // The ring's top and the plate's lowest words, both in the canvas's own pixels, with the card's picture at the
    // size it is drawn.
    private fun assertLiftClearance(where: String) {
        val words = maxOf(area(PLATE_TITLE_TAG).bottom, area(PLATE_FACTS_TAG).bottom)
        val gap = canvas(compose.focusedArea("card-picture").top) - ringReach() - canvas(words)
        assertTrue("$where the ring's top is $gap px above the plate's words", gap >= 16f)
    }

    // The words' foot and the row stay where they are as focus moves along the row (width follows the title's length).
    private fun assertNothingAboveMoves() {
        val plate = area(PLATE_WORDS_TAG)
        val row = compose.focusedArea("card-picture").top
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals("the plate foot moved", plate.bottom, area(PLATE_WORDS_TAG).bottom, 1f)
        assertEquals("the row moved", row, compose.focusedArea("card-picture").top, 1f)
    }

    private fun area(tag: String): Rect =
        compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun shownColor(): ShownColor? = compose
        .onAllNodes(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .lastOrNull()
        ?.config
        ?.getOrNull(PageColor)

    private fun assertBounds(bounds: Rect, left: Int, top: Int, right: Int, bottom: Int) {
        val wanted = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        assertEquals("laid out at $bounds", wanted, Rect(round(bounds.left), round(bounds.top), round(bounds.right), round(bounds.bottom)))
    }

    private fun round(value: Float): Float = kotlin.math.round(value)
}
