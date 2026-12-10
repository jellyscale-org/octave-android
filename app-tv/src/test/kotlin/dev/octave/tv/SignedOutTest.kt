package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignInState
import dev.octave.tv.signin.RememberedServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The server ends the TV's sign-in while Octave is open (the TV supplement, E6, E7 and E9).

private const val SIGNED_OUT = "You’ve been signed out."
private const val SIGN_IN_AGAIN = "Sign in again to keep watching. Your place in every film and show is kept."
private const val RESTARTED = "Approve this TV again"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignedOutApp::class)
class SignedOutTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignedOutApp>()

    @Before
    fun signIn() {
        compose.openSignedIn(app.signIn, FIRST_CODE)
        compose.waitForCard("The Quiet Coast")
    }

    @Test
    fun anEndedSignInShowsItsWordsWithSignInFocused() {
        app.signedIn = false
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Sign in")
        compose.onNode(hasText(SIGNED_OUT)).assertIsDisplayed()
        compose.onNode(hasText(SIGN_IN_AGAIN)).assertIsDisplayed()
        assertFalse(compose.hasWords("The Quiet Coast"))
    }

    @Test
    fun signInOpensTheCodeWithNewCodeFocusedThenTheServersTitles() {
        app.signedIn = false
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Sign in")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.approve(app.signIn, SECOND_CODE) {
            compose.onNode(hasContentDescription("Code M P R T V W X Z")).assertIsDisplayed()
            // Octave didn't restart, so the code screen doesn't say it did.
            assertFalse(compose.hasWords(RESTARTED))
            app.signedIn = true
        }

        compose.waitForCard("The Quiet Coast")
        compose.assertFocused("The Quiet Coast")
    }

    @Test
    fun backOnSignedOutLeavesOctave() {
        app.signedIn = false
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Sign in")

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }
}

// With no sign-in held, the server's titles are never asked for: the TV is signed out.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = NoSignInHeldApp::class)
class NoSignInHeldTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeGivesWayToSignedOut() {
        compose.openSignedIn(ApplicationProvider.getApplicationContext<NoSignInHeldApp>().signIn, FIRST_CODE)

        compose.waitForFocus("Sign in")
        compose.onNode(hasText(SIGNED_OUT)).assertIsDisplayed()
    }
}

// Opens Octave for a server it signed in to before, adds a person, and has the server approve the code.
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.openSignedIn(
    signIn: ScriptedSignIn,
    code: String,
) {
    runBlocking {
        val address = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address
        RememberedServer.of(ApplicationProvider.getApplicationContext()).keep(address)
    }
    openWithRemote(activityRule.scenario)
    addAPerson()
    approve(signIn, code)
}

// With a server kept and nobody signed in, Octave opens on Who's watching? with Add a person focused (screen 09, N3);
// Select opens the code screen.
internal fun AndroidComposeTestRule<*, MainActivity>.addAPerson() {
    waitForFocus("Add a person")
    press(KEYCODE_DPAD_CENTER)
}

// Shows `code`, checks the code screen, then approves it and waits out "You're signed in".
internal fun AndroidComposeTestRule<*, MainActivity>.approve(
    signIn: ScriptedSignIn,
    code: String,
    onCode: () -> Unit = {},
) {
    signIn.send(waiting(code))
    waitForFocus("New code")
    onCode()
    signIn.send(SignInState.SignedIn)
    waitUntil(TIMEOUT) { hasWords("You’re signed in") }
    mainClock.advanceTimeBy(2_000)
    waitForIdle()
}
