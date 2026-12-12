package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.grid.PICTURE_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Films and Shows at 115% text and above, below the size where the title-per-line layout takes over: the plate
// still heads the grid, takes the height its words need, and the posters give way so that the focused row's captions
// stay inside the safe area.
private const val SETTLED = 1_000L

// The plate catching up and the row drawing its new pictures take more than one dwell.
private const val REFLOW_SETTLED = 3_000L

// The film with the longest note in the sample, whose words outgrow the plate's picture just below 130%.
private const val LONGEST_NOTE_FILM = "Nine Winters North"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridPlateLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // At 115% the plate still heads the grid: its picture keeps its place, the note ends above its foot, so the grid
    // starts `m` under y 521 and the posters keep the default width with every caption inside the safe area.
    @Test
    @Config(fontScale = 1.15f)
    fun at115ThePlateStillHeadsTheGrid() {
        compose.openFilms()
        focusTheLongestNote()
        compose.mainClock.advanceTimeBy(SETTLED)

        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertExists()
        assertBounds(platePicture(), left = 1744 - 311, top = 54, right = 1744, bottom = 521)
        // The row starts the poster's lifted ring reach (17 px) inside the safe edge, so its ring stays inside.
        assertBounds(compose.focusedArea("card-picture"), left = 824, top = 545, right = 824 + 208, bottom = 545 + 312)
        assertRowCaptionsStayInsideTheSafeArea(leftsToTheFirstCard = 3)
    }

    // Just below 130% the words are taller than the picture, so they set the plate's foot and the grid moves down with
    // them; the posters give way, to no less than three quarters, so that the row's captions still end inside the safe
    // area.
    @Test
    @Config(fontScale = 1.29f)
    fun at129TheWordsSetThePlateFootAndThePostersGiveWay() {
        compose.openFilms()
        focusTheLongestNote()
        compose.mainClock.advanceTimeBy(SETTLED)

        assertBounds(platePicture(), left = 1744 - 311, top = 54, right = 1744, bottom = 521)
        val row = compose.focusedArea("card-picture")
        assertTrue("the row starts at ${row.top}, not under the words' foot", row.top == 582f)
        assertTrue("the posters are ${row.width} wide", row.width < 208f && row.width >= 156f)
        assertRowCaptionsStayInsideTheSafeArea(leftsToTheFirstCard = 3)
    }

    // With a time to finish by, each caption takes two lines of when it ends: at 115% the posters give way so that
    // they stay whole.
    @Test
    @Config(fontScale = 1.15f)
    fun at115WithFinishByThePostersGiveWayForTheSecondLine() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertExists()
        val row = compose.focusedArea("card-picture")
        assertTrue("the posters are ${row.width} wide", row.width < 208f && row.width >= 156f)
        assertRowCaptionsStayInsideTheSafeArea(leftsToTheFirstCard = 0)
    }

    // From 130% the title-per-line layout takes over: there is no plate.
    @Test
    @Config(fontScale = 1.3f)
    fun at130ThereIsNoPlate() {
        compose.openFilms()

        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasTestTag("card-picture") and hasAnyAncestor(isFocused()), useUnmergedTree = true).assertExists()
    }

    // The filters come back above the grid from the plate's place, and the plate goes.
    @Test
    @Config(fontScale = 1.15f)
    fun at115UpFromTheGridBringsTheFilterLineBack() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)

        compose.assertFocused("All")
        compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertDoesNotExist()
    }

    // Moving up to a row whose title has the sample's longest note, from a row whose title has none, the plate catches
    // up to that note and the pictures give way: the row ends where it does when reached from above in one go, below
    // the default poster width, with its caption drawn and every card inside the safe area.
    @Test
    @Config(fontScale = 1.29f)
    fun movingUpToARowWhoseWordsSetThePlateFootGivesThePicturesWay() {
        compose.openFilms()
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(SETTLED)
        val straight = compose.focusedArea("card-picture")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(REFLOW_SETTLED)
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(REFLOW_SETTLED)

        val rested = compose.focusedArea("card-picture")
        assertTrue("the posters are ${rested.width} wide", rested.width < 208f)
        assertTrue("the row starts at ${rested.top}", rested.top == 582f)
        assertBounds(
            rested,
            straight.left.toInt(),
            straight.top.toInt(),
            straight.right.toInt(),
            straight.bottom.toInt(),
        )
        compose.assertFocusedCaption()
        assertRowEndsInsideTheSafeArea(leftsToTheFirstCard = 3)
    }

    // Every card of the row, one key at a time, ends inside the safe area; the plate may catch up under the walk.
    private fun assertRowEndsInsideTheSafeArea(leftsToTheFirstCard: Int) {
        repeat(leftsToTheFirstCard) { compose.press(KEYCODE_DPAD_LEFT) }
        repeat(7) { column ->
            val card = compose.focusedBounds()
            assertTrue("column ${column + 1} of the row ends at ${card.bottom}", card.bottom <= SAFE_FOOT)
            if (column < 6) compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    private fun focusTheLongestNote() {
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused(LONGEST_NOTE_FILM)
    }

    // Every card of the focused row, one Right at a time, ends inside the safe area: a card's last line is its caption.
    private fun assertRowCaptionsStayInsideTheSafeArea(leftsToTheFirstCard: Int) {
        repeat(leftsToTheFirstCard) { compose.press(KEYCODE_DPAD_LEFT) }
        repeat(7) { column ->
            val card = compose.focusedBounds()
            assertTrue("column ${column + 1} of the row ends at ${card.bottom}", card.bottom <= SAFE_FOOT)
            compose.assertFocusedCaption()
            if (column < 6) compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    private fun platePicture(): Rect = area(PICTURE_TAG)

    private fun area(tag: String): Rect =
        compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun assertBounds(bounds: Rect, left: Int, top: Int, right: Int, bottom: Int) {
        val wanted = Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        assertEquals("laid out at $bounds", wanted, bounds)
    }
}
