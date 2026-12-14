package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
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

// Home at large text, from 130%, with a remote: each card carries its title's words.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // The next card peeks with its picture alone: its words start past the screen's edge.
    @Test
    @Config(fontScale = 1.3f)
    fun atLargeTextTheCardPeekingAtTheRightShowsNoWords() {
        compose.press(KEYCODE_DPAD_DOWN)
        val peeking = compose.card("Paper Lanterns").fetchSemanticsNode().boundsInRoot
        assertEquals(SCREEN_WIDTH, peeking.right, 0f)

        val words = compose.onNode(hasTestTag("card-title") and hasAnyAncestor(control("Paper Lanterns")), true)
        assertTrue("its words are on screen", words.fetchSemanticsNode().positionInRoot.x >= SCREEN_WIDTH)
    }

    @Test
    @Config(fontScale = 1.29f)
    fun justBelowLargeTextTheRowKeepsItsCards() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
        compose.onNode(hasText("1 of 16")).assertDoesNotExist()
    }

    @Test
    @Config(fontScale = 1.3f)
    fun largeTextStartsAt130Percent() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("1 of 16")).assertIsDisplayed()
    }

    // The lead's picture gives way to its ground and its words grow: Play and the title stay whole on the first screen,
    // clear of the rail, and the row under it shows its pictures alone.
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextTheLeadKeepsItsWordsWholeOnScreen() {
        compose.assertFocused("Play")
        val play = compose.focusedBounds()
        assertTrue("Play is at $play", play.bottom <= SCREEN_FOOT && play.top >= 0f)
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertIsDisplayed()
        val title = compose.onNode(hasText("The Long Quiet") and isHeading()).fetchSemanticsNode().boundsInRoot
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        assertTrue("the title at $title runs into the rail at $rail", title.left > rail.right && title.top >= PAGE_SAFE_TOP)
        assertShowsPictureAlone("East of the Orchard")
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEachCardCarriesItsWholeWords() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
        compose.onNode(hasText("1 of 16")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Paper Lanterns")
        compose.assertRingAroundFocus(LARGE_PICTURE_WIDTH)
        compose.onNode(hasText("2 of 16")).assertIsDisplayed()
        val screen = compose.screen()
        screen.assertWords(compose.focusedArea("card-title"))
        screen.assertWords(compose.focusedArea("card-facts"))

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
    }

    private fun assertShowsPictureAlone(title: String) {
        compose.card(title).assertIsDisplayed()
        val words = hasTestTag("card-title") and hasAnyAncestor(control(title))
        compose.onNode(words, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasTestTag("card-caption") and hasAnyAncestor(control(title)), true).assertDoesNotExist()
    }

    private companion object {
        const val LARGE_PICTURE_WIDTH = 448
        const val SCREEN_WIDTH = 1920f
        const val SCREEN_FOOT = 1080f
    }
}
