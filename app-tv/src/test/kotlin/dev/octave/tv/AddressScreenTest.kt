package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.signin.HostLookup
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
import kotlin.math.roundToInt

private const val FIELD = "Server address"
private const val CANCEL = "Cancel"
private const val ANYWAY = "Continue anyway"
private const val INVALID_ADDRESS = "That doesn’t look like an address. Try something like media.example.com."

// The address step as a viewer uses it: where the words they typed sit while the ring moves, and what each address
// the rules refuse is answered with.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class AddressScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val server get() = ApplicationProvider.getApplicationContext<SignInApp>().signIn

    @Before
    fun open() {
        namesResolveTo("192.168.1.20")
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForTheAddress()
    }

    @After
    fun restore() {
        HostLookup.lookup = systemLookup
    }

    // The field takes the rose ring without lift, so the address stays exactly where it was typed.
    @Test
    fun theRingDoesNotMoveTheWordsInTheField() {
        compose.typeAddress("media.example.com")
        assertEquals(FIELD, compose.focusedName())
        val underTheRing = compose.wordsPlace()

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Continue", compose.focusedName())

        assertEquals(underTheRing, compose.wordsPlace())
    }

    // The screen says what the address is for, before the field asks for it.
    @Test
    fun theStepSaysWhatTheServerIsFor() {
        compose.onNode(hasText("Where is your server?")).assertIsDisplayed()
        compose.onNode(
            hasText("Octave plays the films and shows on your own server. Whoever runs it can tell you its address."),
        ).assertIsDisplayed()
        compose.onNode(hasText("The address you were given, such as media.example.com")).assertIsDisplayed()
        compose.assertFocusedInsideTheSafeArea(FIELD)
    }

    @Test
    fun whatIsNotAnAddressIsSaidUnderTheField() {
        compose.typeAddress("not an address")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        compose.onNode(hasText(INVALID_ADDRESS)).assertIsDisplayed()
        assertEquals(FIELD, compose.focusedName())
        assertEquals(0, server.checks.get())
    }

    // A plain http address elsewhere than at home is refused where it was typed, and nothing is sent.
    @Test
    fun aPlainAddressAwayFromHomeIsRefusedUnderTheField() {
        compose.typeAddress("http://media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        compose.onNode(
            hasText("Plain http works only on this device or your home network. Ask whoever runs the server for its https address."),
        ).assertIsDisplayed()
        assertEquals(FIELD, compose.focusedName())
        assertEquals(0, server.checks.get())
    }

    // The warning's two choices sit side by side, where the remote reaches them: Cancel, then Continue anyway.
    @Test
    fun thePlainWarningOffersBothChoices() {
        compose.typeAddress("http://media.home.arpa")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(CANCEL)

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ANYWAY, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(ANYWAY)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ANYWAY, compose.focusedName())

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(CANCEL, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(CANCEL)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(CANCEL, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(FIELD, compose.focusedName())
    }
}

// Where the words in the field are drawn, read from the screen: their topmost row and the left of it. The caret is
// drawn in the rose focus tone, so it is never read as a word.
private fun AndroidComposeTestRule<*, MainActivity>.wordsPlace(): Pair<Int, Int> {
    val field = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
    val screen = screen()
    val ink = StandardColors.textPrimary.toArgb()
    for (line in field.top.roundToInt() until field.bottom.roundToInt()) {
        for (column in field.left.roundToInt() until field.right.roundToInt()) {
            if (screen.getPixel(column, line) == ink) return column to line
        }
    }
    assertTrue("no words drawn in the field at $field", false)
    return -1 to -1
}
