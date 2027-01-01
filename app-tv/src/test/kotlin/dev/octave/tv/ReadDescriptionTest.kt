package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.ui.theme.BUTTON_LIFT
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal const val READ_MORE = "Read the whole description"
internal const val READ_LESS = "Show less of the description"

// A film's description, cut after two lines, read whole with the remote: Up from the buttons reaches More at its end,
// and Select opens it in place above Play, which never moves.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ReadDescriptionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun upReachesMoreFromEitherButtonAndDownReturnsToIt() {
        compose.openNineWintersNorth()
        val play = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_MORE, compose.focusedName())
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(READ_MORE, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(PLAY, compose.focusedName())
        assertEquals(play, compose.focusedBounds())

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_MORE, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("More", compose.focusedName())
    }

    // Two lines hold the start of the description, whole words of it, and More at their end.
    @Test
    fun theDescriptionIsCutBetweenWordsWithMoreAtItsEnd() {
        compose.openNineWintersNorth()

        val shown = compose.description().textLayout()

        assertEquals(2, shown.lineCount)
        assertBreaksOnlyBetweenWords(shown)
        val words = shown.layoutInput.text.text.substringBefore('…')
        assertTrue(words, NOTE.startsWith(words) && NOTE[words.length] in " .,")
        compose.press(KEYCODE_DPAD_UP)
        assertInside(compose.focusedBounds(), compose.description().fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun selectOpensTheDescriptionAbovePlayAndClosesItAgain() {
        compose.openNineWintersNorth()
        val play = compose.focusedBounds()
        val closed = compose.description().fetchSemanticsNode().boundsInRoot
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(READ_LESS, compose.focusedName())
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("Less")
        val open = compose.description().fetchSemanticsNode().boundsInRoot
        assertTrue("$open is no taller than $closed", open.height > closed.height)
        assertEquals("its foot moved", closed.bottom, open.bottom, 1f)
        assertTrue(compose.description().textLayout().layoutInput.text.text.startsWith(NOTE))
        assertInside(compose.focusedBounds(), open)

        // Still open on the buttons, which never moved.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(PLAY, compose.focusedName())
        assertEquals(play, compose.focusedBounds())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_LESS, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(READ_MORE, compose.focusedName())
        assertEquals(closed, compose.description().fetchSemanticsNode().boundsInRoot)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(play, compose.focusedBounds())
    }

    // The word keeps focus in every frame as the description opens and closes, and Play never moves.
    @Test
    fun theWordKeepsFocusWhileTheDescriptionMoves() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)

        val opening = compose.focusFrameByFrame(KEYCODE_DPAD_CENTER, frames = MOVE_FRAMES)
        val closing = compose.focusFrameByFrame(KEYCODE_DPAD_CENTER, frames = MOVE_FRAMES)

        assertTrue("$opening", opening.all { it == READ_MORE || it == READ_LESS } && opening.last() == READ_LESS)
        assertTrue("$closing", closing.all { it == READ_MORE || it == READ_LESS } && closing.last() == READ_MORE)
    }

    // While it closes the word stays Less for as long as the whole text shows; More is only ever at the end of two lines.
    @Test
    fun lessStaysUntilTheDescriptionHasClosed() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false

        compose.pressTogether(KEYCODE_DPAD_CENTER)
        val shown = List(MOVE_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            val whole = compose.description().textLayout().layoutInput.text.text.startsWith(NOTE)
            whole to compose.onAllNodes(hasText("Less"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.autoAdvance = true

        assertTrue("whole to Less: $shown", shown.all { (whole, less) -> whole == less })
        assertTrue("whole to Less: $shown", shown.first().first && !shown.last().first)
    }

    // Back from the player: Play has focus again under the description as it was left.
    @Test
    fun playWithItOpenAndComeBack() {
        compose.openNineWintersNorth()
        val play = compose.focusedBounds()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Nine Winters North", compose.focusedName())
        compose.press(KEYCODE_BACK)

        assertEquals(PLAY, compose.focusedName())
        assertEquals(play, compose.focusedBounds())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_LESS, compose.focusedName())
    }

    // Back on Less closes the description and stays on it; from the buttons, open or closed, it leaves the page.
    @Test
    fun backOnLessClosesTheDescriptionAndFromPlayLeaves() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_BACK)
        assertEquals(READ_MORE, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
        compose.onNode(hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    @Test
    fun backOnMoreLeavesThePage() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Nine Winters North")
        compose.onNode(hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    @Test
    fun leftFromMoreReachesTheRailAndRightReturns() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Films", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)

        assertEquals(READ_MORE, compose.focusedName())
    }

    @Test
    fun aDescriptionThatFitsHasNoMore() {
        compose.openFilmCalled("Midnight Laundromat")

        compose.press(KEYCODE_DPAD_UP)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 34 minutes"))
        compose.card(READ_MORE).assertDoesNotExist()
    }

    private fun AndroidComposeTestRule<*, *>.description() = onNode(hasText(NOTE_START, substring = true) and !isHeading())

    private fun assertInside(inner: Rect, outer: Rect) = assertTrue(
        "$inner is not inside $outer",
        !inner.isEmpty && inner.left >= outer.left - 1 && inner.top >= outer.top - 1 && inner.bottom <= outer.bottom + 1,
    )

    private companion object {
        const val PLAY = "Play, 2 hours 28 minutes, ends at 00:08"
        const val NOTE_START = "A surveyor sent to map"
        const val NOTE = "A surveyor sent to map an Arctic coastline loses her team, her bearings and nearly her mind over " +
            "a single impossible winter. Told in letters she never sends. Years later her daughter finds them in a " +
            "sealed tin and follows the map north, one letter at a time, to the hut where the last one was written. " +
            "Between the two winters, the coastline she drew has moved, the hut has a new owner, and the pilot who " +
            "flew her out is the only one left who remembers the route."

        // Longer than the move at 60 frames a second.
        const val MOVE_FRAMES = 30
    }
}
