package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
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
import dev.octave.session.ServerCheck
import dev.octave.tv.signin.HostLookup
import dev.octave.tv.ui.theme.BUTTON_LIFT
import kotlinx.coroutines.CompletableDeferred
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
private const val CHANGE_ADDRESS = "Change the address"
private const val ANYWAY = "Continue anyway"
private const val CONNECTING = "Connecting…"
private const val INVALID_ADDRESS = "That doesn’t look like an address. Try something like media.example.com."

// Longer than any address a viewer types, and still one the rules accept.
private val LONG_ADDRESS = "media.example.com/" + "a".repeat(400)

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

    // The warning's two choices sit side by side, where the remote reaches them: Change the address, then Continue
    // anyway, which goes on to the server.
    @Test
    fun thePlainWarningOffersBothChoices() {
        compose.typeAddress("http://media.home.arpa")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(CHANGE_ADDRESS)

        compose.onNode(hasText("This server doesn’t use a secure connection")).assertIsDisplayed()
        compose.assertFocusedInsideTheSafeArea(CHANGE_ADDRESS)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ANYWAY, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(ANYWAY)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ANYWAY, compose.focusedName())

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(CHANGE_ADDRESS, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(CHANGE_ADDRESS, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Continue", compose.focusedName())
        compose.onNode(hasSetTextAction() and hasText("http://media.home.arpa")).assertIsDisplayed()
    }

    @Test
    fun continueAnywayGoesOnToTheServer() {
        compose.typeAddress("http://media.home.arpa")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(CHANGE_ADDRESS)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(WAIT_MILLIS) { server.checks.get() == 1 }
    }

    // Coming back to an address already filled in puts Continue in front, to go on from; an empty field is where a
    // viewer types.
    @Test
    fun comingBackToAFilledAddressOpensOnContinue() {
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForFocusedName("New code")

        compose.press(KEYCODE_BACK)

        compose.waitUntil(WAIT_MILLIS) { compose.focusedName() == "Continue" }
        compose.onNode(hasSetTextAction() and hasText("media.example.com")).assertIsDisplayed()
    }

    // An error that asks for an edit leaves the field with focus, not Continue.
    @Test
    fun aRefusedAddressKeepsTheFieldFocused() {
        compose.typeAddress("not an address")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForIdle()
        assertEquals(FIELD, compose.focusedName())
    }

    // A long address is said in a few lines, cut with an ellipsis, so what can be pressed stays in the safe area with
    // its whole ring.
    @Test
    fun aLongAddressLeavesContinueInTheSafeArea() {
        server.answer = ServerCheck.NotJellyscale
        compose.typeAddress(LONG_ADDRESS)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(FIELD)

        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("Continue", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Continue")
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    // The same while the server is being asked, when Connecting holds the screen.
    @Test
    fun aLongAddressLeavesConnectingInTheSafeArea() {
        val held = CompletableDeferred<Unit>()
        server.hold = held
        compose.typeAddress(LONG_ADDRESS)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(CONNECTING)

        compose.assertFocusedInsideTheSafeArea(CONNECTING)
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(CONNECTING, compose.focusedName())

        held.complete(Unit)
        server.hold = null
    }
}

private const val WAIT_MILLIS = 5_000L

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
