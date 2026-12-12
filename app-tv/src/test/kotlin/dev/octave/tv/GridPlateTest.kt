package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.grid.PICTURE_TAG
import dev.octave.tv.grid.PLATE_FACTS_TAG
import dev.octave.tv.grid.PLATE_NOTE_TAG
import dev.octave.tv.grid.PLATE_SUMMARY_TAG
import dev.octave.tv.grid.PLATE_TITLE_TAG
import dev.octave.tv.grid.PLATE_WORDS_TAG
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

// The plate above Films and Shows: where its picture and words sit, that it takes the focused
// title's color once focus rests, where the grid and letters sit under it, and that the controls stay reachable while
// it shows.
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

    // A wide picture fills its place, level with the top bar and level with the grid's last poster.
    @Test
    fun aWidePictureFillsItsPlaceFromTheTopBarsTopToTheGridsEdge() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Copper Sky")
        compose.mainClock.advanceTimeBy(SETTLED)

        assertBounds(platePicture(), left = 914, top = 54, right = 1744, bottom = 521)
    }

    // A title with only a poster shows it whole, at the plate's right edge.
    @Test
    fun aTitleWithOnlyAPosterShowsItWholeAtTheRightEdge() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertBounds(platePicture(), left = 1744 - 311, top = 54, right = 1744, bottom = 521)
    }

    // The words are the summary line, the title and the facts, in that order, at the plate's leading edge.
    @Test
    fun theWordsAreASummaryLineTheTitleAndTheFacts() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        compose.onNodeWithText("39 films. Sort: Title, A to Z").assertIsDisplayed()
        val words = area(PLATE_WORDS_TAG)
        val summary = area(PLATE_SUMMARY_TAG)
        val title = area(PLATE_TITLE_TAG)
        val facts = area(PLATE_FACTS_TAG)
        assertTrue("the words start at ${words.left} and ${words.top}", abs(words.left - 96f) <= 1f && abs(words.top - 142f) <= 1f)
        assertTrue("the words end at ${words.right} and ${words.bottom}", words.right <= 876f && words.bottom <= 521f)
        assertTrue("the summary starts at ${summary.top}", abs(summary.top - 142f) <= 1f)
        assertTrue("the title starts at ${title.top} and the summary at ${summary.top}", title.top > summary.top)
        assertTrue("the facts start at ${facts.top} and the title at ${title.top}", facts.top > title.top)
        assertTrue("the title is ${title.height} tall and the facts ${facts.height}", title.height > facts.height)
        val screen = compose.screen()
        listOf(summary, title, facts).forEach { screen.assertWords(it) }
    }

    // The note sits under the facts at the note measure, cut at two lines at the default size.
    @Test
    fun theNoteSitsUnderTheFactsCutAtTwoLines() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        // A title Home has no note for keeps the plate's words as they were.
        compose.onNode(hasTestTag(PLATE_NOTE_TAG), useUnmergedTree = true).assertDoesNotExist()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Cartographer’s Daughter")
        compose.mainClock.advanceTimeBy(SETTLED)
        val note = area(PLATE_NOTE_TAG)
        val facts = area(PLATE_FACTS_TAG)
        assertTrue("the note starts at ${note.top} and the facts at ${facts.top}", note.top > facts.top)
        assertTrue("the note is ${note.width} wide", note.width <= 768f)
        assertTrue("the note ends at ${note.bottom}", note.bottom <= 521f)
        // A third line of `lead` would add about 44 px.
        assertTrue("the note is ${note.height} tall", note.height < 100f)
    }

    // The plate follows focus once it rests: a pending change is cancelled while focus moves on.
    @Test
    fun thePlateFollowsTheFocusedCardOnceFocusRests() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)
        assertBounds(platePicture(), left = 1744 - 311, top = 54, right = 1744, bottom = 521)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Copper Sky")
        assertBounds(platePicture(), left = 1744 - 311, top = 54, right = 1744, bottom = 521)

        compose.mainClock.advanceTimeBy(SETTLED)
        assertBounds(platePicture(), left = 914, top = 54, right = 1744, bottom = 521)
    }

    // The screen under the plate takes the color the same title's page takes.
    @Test
    fun theScreenUnderThePlateTakesTheTitlesColor() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(SETTLED)
        val onTheGrid = checkNotNull(shownColor()).color

        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(SETTLED)
        assertEquals(onTheGrid, checkNotNull(shownColor()).color)
    }

    // The first row starts `m` under the picture's foot, at the left safe edge, seven posters of 208 by 312 across.
    @Test
    fun theGridStartsUnderThePlateAndItsCaptionsStayInsideTheSafeArea() {
        compose.openFilms()

        // The row starts the poster's lifted ring reach (17 px) inside the safe edge, so its ring stays inside.
        assertBounds(compose.focusedArea("card-picture"), left = 113, top = 545, right = 113 + 208, bottom = 545 + 312)
        val caption = compose.focusedArea("card-caption")
        assertTrue("the caption ends at ${caption.bottom}", caption.bottom <= SAFE_FOOT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Grandad’s 80th")
        // The gaps give back the first poster's ring reach spread over them, so the row ends at the grid's edge.
        assertBounds(compose.focusedArea("card-picture"), left = 113 + 6 * (208 + 29), top = 545, right = 113 + 6 * 237 + 208, bottom = 857)
    }

    // The letters stand in their column from the plate's words' top to the safe foot.
    @Test
    fun theLettersStandBesideThePlateFromItsWordsTopToTheSafeFoot() {
        compose.openFilms()

        val first = compose.card("Jump to #").fetchSemanticsNode().boundsInRoot
        val last = compose.card("Jump to Z").fetchSemanticsNode().boundsInRoot
        assertTrue("the letters start at ${first.top}", first.top <= 142f && 142f <= first.bottom)
        assertTrue("the letters end at ${last.bottom}", abs(last.bottom - SAFE_FOOT) <= 1f)
    }

    // The filters stay in the screen's words while the plate shows, so a screen reader reaches them there.
    @Test
    fun theQuickFiltersStayReadableWhileThePlateShows() {
        compose.openFilms()
        compose.mainClock.advanceTimeBy(SETTLED)

        compose.onNode(hasText("All")).assertExists()
        compose.onNode(control("Sort: Title, A to Z")).assertExists()
        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertExists()

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("All")
        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText("All")).assertIsDisplayed()
    }

    private fun platePicture(): Rect =
        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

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
