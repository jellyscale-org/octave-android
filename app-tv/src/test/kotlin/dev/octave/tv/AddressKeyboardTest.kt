package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
private const val HEADING = "Where is your server?"
private const val HINT = "The address you were given, such as media.example.com"
private const val EXPLANATION = "Octave plays the films and shows on your own server. Whoever runs it can tell you its address."

// The system keyboard's height at 1080p, as Android reports it to the window: Gboard for Android TV, captured on the
// Shield, stands about this tall.
private const val KEYBOARD_HEIGHT = 480

// The gap the frames draw between the hint under the field and the keyboard's top edge, in screen pixels.
private const val HINT_CLEARANCE = 24

// The height of the panel Gboard for Android TV floats over the window, in screen pixels, as it draws it at 1080p.
private const val FLOATING_KEYBOARD_HEIGHT = 482

// The address step with the system keyboard open: the page lifts so the hint under the field stays just above the
// keyboard, and comes back down when it closes, with nothing on the page rearranging on the way.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class AddressKeyboardTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val screenHeight get() = compose.activity.window.decorView.height

    @Before
    fun open() {
        namesResolveTo("192.168.1.20")
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForTheAddress()
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_CENTER)
    }

    @After
    fun restore() {
        HostLookup.lookup = systemLookup
    }

    // The hint comes to rest 24 px above the keyboard, so the viewer reads it and what they typed while typing, and
    // the heading and its explanation stay in view above it.
    @Test
    fun theHintSitsAboveTheOpenKeyboard() {
        compose.keyboardOpen()

        val keyboardTop = screenHeight - KEYBOARD_HEIGHT
        assertEquals(keyboardTop - HINT_CLEARANCE, compose.place(hasText(HINT)).bottom.roundToInt())
        assertTrue(compose.place(hasText(HEADING)).top >= 0)
        assertTrue(compose.place(hasText(EXPLANATION)).bottom < keyboardTop)
    }

    // Gboard for Android TV floats over the window and reports no height at all: the page still lifts, by the height
    // of the panel it draws, so the hint stays clear of it.
    @Test
    fun theFloatingKeyboardLiftsThePageToo() {
        val resting = compose.place(hasText(HINT))

        compose.floatingKeyboardOpen()

        val keyboardTop = screenHeight - FLOATING_KEYBOARD_HEIGHT
        val lifted = compose.place(hasText(HINT))
        assertEquals(keyboardTop - HINT_CLEARANCE, lifted.bottom.roundToInt())
        assertTrue("the page did not rise", lifted.top < resting.top)
        assertTrue(compose.place(hasText(HEADING)).top >= 0)
    }

    // Only the lift moves: the heading, the explanation, the field and the button keep their places on the page.
    @Test
    fun theWholePageLiftsTogether() {
        val heading = compose.place(hasText(HEADING))
        val explanation = compose.place(hasText(EXPLANATION))
        val field = compose.place(hasSetTextAction())
        val continueButton = compose.place(hasText("Continue"))

        compose.keyboardOpen()

        val liftedHeading = compose.place(hasText(HEADING))
        val lift = heading.top - liftedHeading.top
        assertTrue("the page did not rise", lift > 0)
        assertEquals(explanation.top - lift, compose.place(hasText(EXPLANATION)).top)
        assertEquals(field.top - lift, compose.place(hasSetTextAction()).top)
        assertEquals(continueButton.top - lift, compose.place(hasText("Continue")).top)
    }

    // The page drops back to where it was once the keyboard closes, and nothing else has moved.
    @Test
    fun closingTheKeyboardPutsThePageBack() {
        val hint = compose.place(hasText(HINT))
        val field = compose.place(hasSetTextAction())
        compose.keyboardOpen()

        compose.keyboardClosed()

        assertEquals(hint, compose.place(hasText(HINT)))
        assertEquals(field, compose.place(hasSetTextAction()))
    }

    // Back closes the keyboard, and the viewer keeps typing where they were: sign-in does not step back under them.
    @Test
    fun backWithTheKeyboardOpenKeepsTheField() {
        compose.keyboardOpen()

        compose.press(KEYCODE_BACK)

        assertEquals(FIELD, compose.focusedName())
        compose.onNode(hasText(HEADING)).assertIsDisplayed()
    }

    // Down reaches Continue once Back has closed the keyboard, as it does with the keyboard never opened.
    @Test
    fun downReachesContinueOnceBackClosesTheKeyboard() {
        compose.keyboardOpen()
        compose.press(KEYCODE_BACK)
        compose.keyboardClosed()

        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("Continue", compose.focusedName())
    }
}

// The keyboard as Android reports it to the window: its height at the foot of the screen, so the page lifts as it does
// on a TV. Closing it reports no height at all.
private fun AndroidComposeTestRule<*, MainActivity>.keyboardOpen() = imeIs(KEYBOARD_HEIGHT)

// Gboard for Android TV as it reaches the window: up, and covering the screen, but without a height to lift by.
private fun AndroidComposeTestRule<*, MainActivity>.floatingKeyboardOpen() = imeIs(0, shown = true)

private fun AndroidComposeTestRule<*, MainActivity>.keyboardClosed() = imeIs(0)

private fun AndroidComposeTestRule<*, MainActivity>.imeIs(height: Int, shown: Boolean = height > 0) {
    runOnUiThread {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
            .setVisible(WindowInsetsCompat.Type.ime(), shown)
            .build()
        ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
    }
    waitForIdle()
}

// Where a part of the page is drawn, read from the screen.
private fun AndroidComposeTestRule<*, MainActivity>.place(matcher: SemanticsMatcher): Rect =
    onNode(matcher).fetchSemanticsNode().boundsInRoot
