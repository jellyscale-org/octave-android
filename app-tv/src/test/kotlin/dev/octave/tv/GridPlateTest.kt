package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.grid.PLATE_FACTS_TAG
import dev.octave.tv.grid.PLATE_TITLE_TAG
import dev.octave.tv.grid.PLATE_WORDS_TAG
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

    // The title starts on the safe edge with its cap line `xl` under the sort line's foot, and the facts sit beside it
    // on its baseline.
    @Test
    fun theTitleSitsAboveTheGridWithItsFactsOnItsBaseline() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        val words = area(PLATE_WORDS_TAG)
        val title = area(PLATE_TITLE_TAG)
        val facts = area(PLATE_FACTS_TAG)
        val sortLine = compose.onNode(hasContentDescription("Sort: Title, A to Z"), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("the words start at ${words.left}", abs(words.left - 96f) <= 1f)
        assertTrue("the title starts at ${title.top}, the sort line ends at ${sortLine.bottom}", title.top > sortLine.bottom)
        assertTrue("the title ends at ${title.bottom}, the grid starts at 455", title.bottom < 455f)
        // The facts sit beside the title, on its baseline: their box ends inside the title's, near its foot.
        assertTrue("the facts start at ${facts.left}", facts.left >= title.right + 40f)
        assertTrue("the facts are at ${facts.top}..${facts.bottom} and the title at ${title.top}..${title.bottom}", facts.top > title.bottom - 100f && facts.bottom <= title.bottom)
        val screen = compose.screen()
        screen.assertWords(title)
        screen.assertWords(facts)
    }

    // The plate stays out of the screen's reading order, and the focused card's name carries the title and the facts
    // the plate adds.
    @Test
    fun thePlateIsNotReadAndTheFocusedCardCarriesItsFacts() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        compose.onNode(hasText("Bumper Cars")).assertDoesNotExist()
        compose.onNode(hasText("2024 · 1 h 21 min")).assertDoesNotExist()
        compose.assertFocused("Bumper Cars, 2024 · 1 h 21 min")
    }

    // The plate follows focus once it rests: a pending change is cancelled while focus moves on.
    @Test
    fun thePlateFollowsTheFocusedCardOnceFocusRests() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)
        val first = area(PLATE_TITLE_TAG)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Copper Sky")
        assertEquals("the plate caught up before focus rested", first, area(PLATE_TITLE_TAG))

        compose.mainClock.advanceTimeBy(SETTLED)
        // Another title's name is narrower or wider than the one before.
        assertNotEquals(first, area(PLATE_TITLE_TAG))
    }

    // The screen under the plate takes the colour the same title's page takes.
    @Test
    fun theScreenTakesTheFocusedTitlesColour() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(SETTLED)
        val onTheGrid = checkNotNull(shownColor()).color

        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(SETTLED)
        assertEquals(onTheGrid, checkNotNull(shownColor()).color)
    }

    // Five posters of 280 by 420 across, from the safe edge to the grid's edge, one row showing with its captions
    // inside the safe area.
    @Test
    fun theGridShowsFivePostersWithTheirCaptionsInsideTheSafeArea() {
        compose.openFilms()

        assertBounds(compose.focusedArea("card-picture"), left = 116, top = 455, right = 116 + 280, bottom = 455 + 420)
        val caption = compose.focusedArea("card-caption")
        assertTrue("the caption ends at ${caption.bottom}", caption.bottom <= SAFE_FOOT)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("East of the Orchard")
        // The gaps give back the first poster's ring reach spread over them, so the row ends at the grid's edge.
        assertBounds(
            compose.focusedArea("card-picture"),
            left = 116 + 3 * (280 + 27),
            top = 455,
            right = 116 + 3 * 307 + 280,
            bottom = 875,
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

    private fun area(tag: String): Rect =
        compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun shownColor(): ShownColor? = compose
        .onNode(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNode()
        .config
        .getOrNull(PageColor)

    private fun assertBounds(bounds: Rect, left: Int, top: Int, right: Int, bottom: Int) {
        val wanted = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        assertEquals("laid out at $bounds", wanted, Rect(round(bounds.left), round(bounds.top), round(bounds.right), round(bounds.bottom)))
    }

    private fun round(value: Float): Float = kotlin.math.round(value)
}
