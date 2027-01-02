package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import dev.octave.session.Answered
import dev.octave.tv.accounts.BUSY
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FAILED = "Couldn’t add a profile right now."

// Add a profile, from Who's watching? of one account with Maya and Sam.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestSignInOctaveApp::class)
class AddProfileTest {
    private val app = HeldSignInFixture()
    private val account = app.signIns.signedIn.value.single()
    private val served = app.profileCalls

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        served.has(account, MAYA to "Maya", SAM to "Sam")
        TestOctaveApp.configure(
            library = { app.library },
            signIn = { app.signIn },
            signIns = { app.signIns },
            account = { Account(app.signIns) },
            profileCalls = { served },
        )
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun openAddAProfile() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForWhosWatching()
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals(ADD_A_PROFILE, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Name")
    }

    private fun added() = served.asked.filter { it.startsWith("add ") }

    // The server keeps the name without the spaces typed round it: that is the name shown.
    @Test
    fun aFreeNameIsAddedAndOpensHomeAsTheNewProfile() {
        assertNotNull("the keyboard isn't up", compose.keyboardConnection())
        compose.addNamed(" Ida ")

        compose.waitForLead("The Quiet Coast")
        compose.waitForFocus("Play")
        assertEquals(listOf("add  Ida "), added())
        assertEquals("Ida", served.of(account).first { it.current }.name)
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Ida", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Ida")
    }

    @Test
    fun eachRefusalSaysWhyAndKeepsTheName() {
        compose.addNamed("  ")
        compose.assertRefused("Enter a name.", "  ")
        assertEquals(emptyList<String>(), added())

        compose.addNamed("Sam")
        compose.assertRefused("Someone here is already called Sam.", "Sam")

        served.adding = { _, _ -> Answered.Refused("too-many-people", "none") }
        compose.addNamed("Ida")
        compose.assertRefused("This account has as many profiles as it can.", "Ida")

        served.adding = { _, _ -> BUSY }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertRefused(FAILED, "Ida")

        served.adding = { _, _ -> null }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("The Quiet Coast")
    }

    // Opening the new profile is a second step. Where it fails, the profile is there to choose, and nothing says that
    // adding it failed.
    @Test
    fun aProfileAddedThatDoesntOpenIsOnWhosWatching() {
        served.selection = { _, _ -> BUSY }
        compose.addNamed("Ida")

        compose.waitForFocusedName("Ida")
        compose.onNode(hasText("Couldn’t open Ida", substring = true)).assertIsDisplayed()
        assertFalse(compose.hasWords(FAILED))

        served.selection = { _, _ -> null }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("The Quiet Coast")
        assertEquals(listOf("add Ida"), added())
    }

    // The keyboard's own cursor key arrives as Right, which reaches Add only once the keyboard is closed.
    @Test
    fun theKeyboardsCursorKeyStaysInTheName() {
        compose.keyboardOpen()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Name", compose.focusedName())

        compose.keyboardClosed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Add", compose.focusedName())
    }

    // Back and Cancel return to the disc, Back even while the server takes its time.
    @Test
    fun backAndCancelReturnToTheDisc() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(ADD_A_PROFILE)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Name")
        served.adding = { _, _ -> CompletableDeferred<Nothing>().await() }
        compose.addNamed("Ida")
        compose.waitUntil(TIMEOUT) { added().isNotEmpty() }
        compose.press(KEYCODE_BACK)

        compose.waitForFocusedName(ADD_A_PROFILE)
        assertTrue(compose.hasWords(WHOS_WATCHING))
    }
}

// With two accounts, Add a profile first asks which one the profile is for.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TwoAccountsApp::class)
class AddProfileWithTwoAccountsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()

    @Test
    fun theProfileIsAddedToTheAccountChosen() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ADD_A_PROFILE, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("media.example.com · signed in on December 3", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals(ADD_A_PROFILE, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("films.example.net · signed in on December 9", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Name")
        compose.addNamed("Ida")

        compose.waitForLead("Borrowed Time")
        assertEquals(listOf("Leo", "Ida"), app.profileCalls.of(app.second).map { it.name })
        assertEquals(LEO, app.profileCalls.of(app.second).first().id)
    }
}

// Types the name, then Down to Add and Select.
private fun AndroidComposeTestRule<*, MainActivity>.addNamed(name: String) {
    onNode(hasSetTextAction()).performTextReplacement(name)
    press(KEYCODE_DPAD_DOWN)
    assertEquals("Add", focusedName())
    press(KEYCODE_DPAD_CENTER)
}

private fun AndroidComposeTestRule<*, MainActivity>.assertRefused(why: String, name: String) {
    waitForText(why)
    onNode(hasSetTextAction() and hasText(name)).assertIsDisplayed()
    assertEquals("Add", focusedName())
}
