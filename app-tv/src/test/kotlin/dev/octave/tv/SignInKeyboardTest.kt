package dev.octave.tv

import android.text.InputType
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.signin.HostLookup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FIELD = "Server address"

// Typing the address with a keyboard, as the TV's own keyboard and the phone remote's keyboard type: each asks the
// focused view for a connection to type through, which the field must give once Select has opened the keyboard.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class SignInKeyboardTest {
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

    @Test
    fun selectOnTheFieldLetsAKeyboardTypeTheAddressAndContinue() {
        assertNull(keyboardConnection())

        compose.press(KEYCODE_DPAD_CENTER)

        val editor = EditorInfo()
        val connection = keyboardConnection(editor)
        assertNotNull(connection)
        assertEquals(InputType.TYPE_TEXT_VARIATION_URI, editor.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals(EditorInfo.IME_ACTION_GO, editor.imeOptions and EditorInfo.IME_MASK_ACTION)
        // The keyboard is asked to sit under the column at the start of the screen, not in its middle.
        assertEquals("horizontalAlignment=left", editor.privateImeOptions)
        compose.runOnUiThread { connection?.commitText("media.example.com", 1) }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("media.example.com")).assertIsDisplayed()
        assertEquals(FIELD, compose.focusedName())

        compose.runOnUiThread { connection?.performEditorAction(EditorInfo.IME_ACTION_GO) }
        compose.waitForIdle()
        compose.waitUntil(WAIT_MILLIS) { server.checks.get() == 1 }
    }

    // Passing over the field to Continue and back leaves the keyboard closed until Select asks for it again.
    @Test
    fun focusAloneDoesntOpenTheKeyboard() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_UP)

        assertEquals(FIELD, compose.focusedName())
        assertNull(keyboardConnection())
        compose.press(KEYCODE_DPAD_CENTER)
        assertNotNull(keyboardConnection())
    }

    // What a keyboard gets when it asks the focused view for somewhere to type: nothing while none is open.
    private fun keyboardConnection(editor: EditorInfo = EditorInfo()): InputConnection? {
        compose.waitForIdle()
        var connection: InputConnection? = null
        compose.runOnUiThread {
            val focused = compose.activity.window.decorView.findFocus()
            connection = focused?.takeIf { it.onCheckIsTextEditor() }?.onCreateInputConnection(editor)
        }
        return connection
    }
}

private const val WAIT_MILLIS = 5_000L
