package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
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
        val peeking = compose.card("Glasshouse").fetchSemanticsNode().boundsInRoot
        assertEquals(SCREEN_WIDTH, peeking.right, 0f)

        val words = compose.onNode(hasTestTag("card-title") and hasAnyAncestor(control("Glasshouse")), true)
        assertTrue("its words are on screen", words.fetchSemanticsNode().positionInRoot.x >= SCREEN_WIDTH)
    }

    @Test
    @Config(fontScale = 1.29f)
    fun justBelowLargeTextTheRowsKeepTheirCards() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
        compose.onNode(hasText("1 of 5")).assertDoesNotExist()
    }

    @Test
    @Config(fontScale = 1.3f)
    fun largeTextStartsAt130Percent() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("1 of 5")).assertIsDisplayed()
    }

    // The lead's words grow upward, then start under the band with the stage growing to hold them, the whole note
    // with them: Resume and the title stay whole on the first screen. A note as long as the sample's grows the lead
    // past the safe area's room, so its controls are held to the screen.
    @Test
    @Config(fontScale = 2f)
    fun atLargeTextTheLeadKeepsItsWordsWholeOnScreen() {
        compose.assertFocused("Resume")
        val resume = compose.focusedBounds()
        assertTrue("Resume is at $resume", resume.bottom <= SCREEN_FOOT && resume.top >= 0f)
        compose.onNode(hasText("Saltmarsh Radio") and isHeading()).assertIsDisplayed()
        val title = compose.onNode(hasText("Saltmarsh Radio") and isHeading()).fetchSemanticsNode().boundsInRoot
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        assertTrue("the title at $title runs into the rail at $rail", title.left > rail.right && title.top >= PAGE_SAFE_TOP)
    }

    @Test
    @Config(fontScale = 2f)
    fun atLargeTextEachCardCarriesItsWholeWordsAndItsPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
        compose.onNode(hasText("1 of 5")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Glasshouse")
        compose.assertRingAroundFocus(LARGE_PICTURE_WIDTH)
        compose.onNode(hasText("2 of 5")).assertIsDisplayed()
        val screen = compose.screen()
        screen.assertWords(compose.focusedArea("card-title"))
        screen.assertWords(compose.focusedArea("card-facts"))
        // The row below shows its pictures only.
        assertShowsPictureAlone("The Long Quiet")

        // Entering it, its focused card carries its title's words beside its picture.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Long Quiet")
        compose.assertRingAroundFocus(LARGE_PICTURE_WIDTH)
        compose.onNode(hasText("1 of 17")).assertIsDisplayed()
        compose.screen().assertWords(compose.focusedArea("card-title"))
        // The row above has scrolled away.
        compose.card("Glasshouse").assertIsNotDisplayed()

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Glasshouse")
        compose.assertRingAroundFocus(LARGE_PICTURE_WIDTH)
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
