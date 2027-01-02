package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TAKEN = "Someone here is already called Sam."

// Settings' Name: the profile in use, Maya, renamed with the system keyboard.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsNameTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()
    private val sent = CopyOnWriteArrayList<String>()

    // Each name sent is kept here, then answered by `refusal`, or by the server where it gives none.
    private var refusal: () -> MockResponse? = { null }

    @Before
    fun openName() {
        app.jellyscale.profiles.renaming = { asked ->
            sent += asked.json.getString("name")
            refusal()
        }
        compose.openAsTheAccount()
        compose.openSettingsFromHome()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Name, Maya", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Name", compose.focusedName())
        assertNull("the keyboard opened by itself", compose.keyboardConnection())
    }

    @After
    fun stop() = app.server.close()

    private fun type(name: String) {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.keyboardOpen()
        compose.onNode(hasSetTextAction()).performTextReplacement(name)
    }

    private fun pressDone() {
        val keyboard = checkNotNull(compose.keyboardConnection())
        compose.runOnUiThread { keyboard.performEditorAction(EditorInfo.IME_ACTION_DONE) }
        compose.keyboardClosed()
    }

    private fun fieldWith(name: String) = hasSetTextAction() and hasText(name)

    private fun assertInTheField(name: String) {
        compose.onNode(fieldWith(name)).assertIsDisplayed()
        assertEquals("Name", compose.focusedName())
    }

    // The server keeps the name without the spaces typed round it: that is the name shown.
    @Test
    fun aNewNameShowsInSettingsTheMenuAndWhosWatching() {
        type(" Ida ")
        pressDone()

        compose.waitUntil(TIMEOUT) { compose.onAllNodes(fieldWith("Ida")).fetchSemanticsNodes().isNotEmpty() }
        assertInTheField("Ida")
        assertTrue(compose.reads("Name, Ida"))
        compose.onNode(hasText("Ida") and isHeading()).assertIsDisplayed()
        repeat(3) { compose.press(KEYCODE_BACK) }
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Ida", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Ida")
    }

    @Test
    fun aRefusedNameStaysInTheFieldWithWhyUntilTheFieldIsLeft() {
        refusal = { refused(409, "name-taken") }
        type("Sam")
        pressDone()
        compose.waitForText(TAKEN)
        assertInTheField("Sam")

        refusal = { refused(503, "unavailable") }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.keyboardOpen()
        assertInTheField("Sam")
        pressDone()
        compose.waitForText("Couldn’t save this. Try again.")
        assertInTheField("Sam")

        type(" ")
        pressDone()
        compose.waitForText("Enter a name.")
        assertEquals(listOf("Sam", "Sam"), sent)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Name, Maya", compose.focusedName())
        assertFalse(compose.hasWords("Enter a name."))
        compose.press(KEYCODE_DPAD_RIGHT)
        assertInTheField("Maya")
    }

    // Back closes the keyboard and puts the saved name back; Done with the name unchanged only closes the keyboard.
    @Test
    fun backAndAnUnchangedNameSendNothing() {
        type("Ida")
        compose.press(KEYCODE_BACK)
        compose.keyboardClosed()
        assertInTheField("Maya")

        type("Maya")
        pressDone()
        assertInTheField("Maya")
        assertEquals(emptyList<String>(), sent)
    }

    // The keyboard's own cursor keys arrive as Left and Right.
    @Test
    fun theKeyboardsCursorKeysStayInTheName() {
        type("Ida")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.typeLetter("v")
        assertInTheField("Idva")
        repeat(4) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.typeLetter("A")
        assertInTheField("AIdva")
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.typeLetter("n")
        assertInTheField("AIdvan")
    }

    private fun AndroidComposeTestRule<*, MainActivity>.typeLetter(letter: String) {
        val keyboard = checkNotNull(keyboardConnection())
        runOnUiThread { keyboard.commitText(letter, 1) }
        waitForIdle()
    }

    private fun refused(status: Int, reason: String) =
        answer(status, """{"action":"none","reason":"$reason","service":"jellyscale"}""")
}
