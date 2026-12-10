package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val QUESTION = "Who’s watching?"
private const val PERSON = "This account"
private const val NO_LOCK = "Anyone here can choose any name. There’s no lock."
private const val FIRST_CARD = "The Quiet Coast"

private val ARROWS = listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)

// A later start with a person signed in asks who's watching, even with one person, and shows nothing of their library
// until they are chosen (screen 09, B1, B2, B14 and B15).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = HeldSignInApp::class)
class WhosWatchingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus(PERSON)
    }

    @Test
    fun startsOnTheQuestionWithThePersonFocusedAndNothingOfTheirs() {
        open()

        compose.onNode(hasText(QUESTION)).assertIsDisplayed()
        compose.onNode(hasText(NO_LOCK)).assertIsDisplayed()
        assertFalse(compose.hasWords(FIRST_CARD))
        assertFalse(compose.hasWords("Add a person"))
        assertEquals(0, ApplicationProvider.getApplicationContext<HeldSignInApp>().signIn.starts.get())
        compose.assertFocusedInsideTheSafeArea("the person")
        compose.assertRingAroundFocus(pictureWidth = compose.focusedBounds().width.toInt())
    }

    // The question, then the person, then the line beneath.
    @Test
    fun aScreenReaderReadsTheQuestionThePersonThenTheLine() {
        open()

        assertEquals(listOf(QUESTION, PERSON, NO_LOCK), compose.readingOrder().filter { it != "Octave" })
    }

    @Test
    fun noArrowMovesFocusOffThePerson() {
        open()

        ARROWS.forEach { key ->
            compose.press(key)
            assertEquals(PERSON, compose.focusedName())
        }
    }

    @Test
    fun selectOpensTheirHome() {
        open()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForCard(FIRST_CARD)
        compose.assertFocused(FIRST_CARD)
        assertFalse(compose.hasWords(QUESTION))
    }

    // Holding Select is the press that opens a name's menu, so it never opens anyone's Home; a press after it does.
    @Test
    fun holdingSelectOpensNothing() {
        open()

        compose.holdSelect()
        assertEquals(PERSON, compose.focusedName())
        assertFalse(compose.hasWords(FIRST_CARD))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForCard(FIRST_CARD)
    }

    @Test
    fun backLeavesOctave() {
        open()

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }
}

// At 200% text the person, their name and the line beneath show whole inside the safe area.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f, application = HeldSignInApp::class)
class WhosWatchingLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun theTileAndTheLineShowWhole() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus(PERSON)

        compose.assertFocusedInsideTheSafeArea("the person")
        val line = compose.onNode(hasText(NO_LOCK)).fetchSemanticsNode().boundsInRoot
        assertTrue("the line under the person: $line", line.top >= compose.focusedBounds().bottom)
        assertTrue("the line inside the safe area: $line", line.bottom <= SAFE_FOOT && line.right <= PAGE_SAFE_RIGHT)
    }
}
