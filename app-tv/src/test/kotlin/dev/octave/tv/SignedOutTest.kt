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

// The server ends the TV's sign-in while Octave is open.

private const val ADD_AN_ACCOUNT = "Add an account"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestSignInOctaveApp::class)
class SignedOutTest {
    private val app = SignedOutFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun signIn() {
        compose.openSignedIn(app.signIn, FIRST_CODE)
        compose.waitForLead("The Quiet Coast")
    }

    // The account's sign-in ended, so Who's watching? comes back with nothing left to choose, Add an account
    // focused: the viewer is never left on a screen showing a library that is gone.
    @Test
    fun anEndedSignInComesBackToWhosWatching() {
        app.signedIn = false
        compose.openTheLead()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertFalse(compose.hasWords("The Quiet Coast"))
    }

    @Test
    fun addingAnAccountOpensTheCodeThenTheServersTitles() {
        app.signedIn = false
        compose.openTheLead()
        compose.waitForFocus(ADD_AN_ACCOUNT)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.approve(app.signIn, SECOND_CODE) {
            compose.onNode(hasContentDescription("Code M P R T V W X Z")).assertIsDisplayed()
            app.signedIn = true
        }

        compose.waitForLead("The Quiet Coast")
        compose.assertFocused("Play")
    }

    @Test
    fun backOnWhosWatchingLeavesOctave() {
        app.signedIn = false
        compose.openTheLead()
        compose.waitForFocus(ADD_AN_ACCOUNT)

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }
}

// With no sign-in held, the server's titles are never asked for: the TV is signed out.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestSignInOctaveApp::class)
class NoSignInHeldTest {
    private val app = NoSignInHeldFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeGivesWayToWhosWatching() {
        compose.openSignedIn(app.signIn, FIRST_CODE)

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertFalse(compose.hasWords("The Quiet Coast"))
    }
}

// Opens Octave for a server it signed in to before, adds an account, and has the server approve the code.
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.openSignedIn(
    signIn: ScriptedSignIn,
    code: String,
) {
    runBlocking {
        val address = (ServerAddress.parse("https://media.example.com") as ParsedAddress.Ready).address
        RememberedServer.of(ApplicationProvider.getApplicationContext()).keep(address)
    }
    openWithRemote(activityRule.scenario)
    addAnAccount()
    approve(signIn, code)
}

// With a server kept and no sign-in held, Octave opens on Who's watching? with Add an account focused;
// Select opens the code screen, asking nothing first.
internal fun AndroidComposeTestRule<*, MainActivity>.addAnAccount() {
    waitForFocus("Add an account")
    press(KEYCODE_DPAD_CENTER)
}

// Shows `code`, checks the code screen, then approves it; Home follows.
internal fun AndroidComposeTestRule<*, MainActivity>.approve(
    signIn: ScriptedSignIn,
    code: String,
    onCode: () -> Unit = {},
) {
    signIn.send(waiting(code))
    waitForFocus("New code")
    onCode()
    signIn.send(SignInState.SignedIn)
    waitForIdle()
}
