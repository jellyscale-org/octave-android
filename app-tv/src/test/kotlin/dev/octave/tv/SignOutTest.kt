package dev.octave.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.catalog.Catalog
import dev.octave.session.ApprovalSignIn
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignInState
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.settings.PlaybackSettings
import dev.octave.tv.signin.RememberedServer
import dev.octave.tv.signin.shownAddress
import java.net.InetAddress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SIGNED_OUT = "You’re signed out"
private const val ADD_A_PERSON = "Add a person"
private const val SIGN_OUT_QUESTION = "Sign out?"

// Signing out and Use another server from Settings' Account group, with the remote (screen 08, B9 and B11; the TV's
// shared screens, PM3; the TV's sign-in, SI11; screen 09, N1 to N9). The TV is signed in to a jellyscale on this computer through Session's
// real sign-in, so what the server hears, and what this TV still holds, are both seen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SignOutTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        compose.openAsThePerson()
    }

    @After
    fun stop() = app.server.close()

    // Account sits between Playback and About Octave; its first row is the server's address.
    @Test
    fun theAccountGroupShowsTheServerThenSignOutThenUseAnotherServer() {
        openAccount()

        assertEquals(app.shownAddress, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sign out", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Use another server", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Use another server", compose.focusedName())
    }

    // The question opens on Cancel; Back is Cancel, and focus returns to Sign out with nothing forgotten.
    @Test
    fun signOutAsksFirstWithCancelFocusedAndBackCancels() {
        openSignOutQuestion()

        assertEquals("Cancel", compose.focusedName())
        compose.onNode(hasText(SIGN_OUT_QUESTION)).assertIsDisplayed()
        // Focus stays in the question.
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT).forEach { key ->
            compose.press(key)
            assertEquals("Cancel", compose.focusedName())
        }

        compose.press(KEYCODE_BACK)

        assertEquals("Sign out", compose.focusedName())
        assertFalse(compose.hasWords(SIGN_OUT_QUESTION))
        assertEquals(1, app.signIns.signedIn.value.size)
        assertTrue(app.jellyscale.signOuts.isEmpty())
    }

    @Test
    fun cancelChangesNothing() {
        openSignOutQuestion()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Sign out", compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)
    }

    // Down, Select signs out: the credential is gone from this TV, the server is told with it, and Who's watching?
    // with nobody opens, saying so, Add a person focused (screen 09, N7).
    @Test
    fun signingOutForgetsTheCredentialAndEndsItOnTheServer() {
        app.jellyscale.signOut = { noBody(204) }
        signOut()

        compose.waitForFocus(ADD_A_PERSON)
        compose.onNode(hasText(SIGNED_OUT)).assertIsDisplayed()
        assertFalse(compose.hasWords("The Quiet Coast"))
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
        compose.waitUntil(TIMEOUT) { app.jellyscale.signOuts.isNotEmpty() }
        assertEquals("Bearer credential-1", app.jellyscale.signOuts.single().authorization)
    }

    // "Autoplay next episode" is the person's own, so signing out returns it to on; the skip step is the TV's and stays
    // (screen 09, B12).
    @Test
    fun signingOutForgetsTheirAutoplayButNotTheTvsSkipStep() {
        val settings = PlaybackSettings.of(app)
        runBlocking {
            settings.toggleAutoplay()
            settings.chooseSkipStep(30)
        }
        signOut()

        compose.waitForFocus(ADD_A_PERSON)
        compose.waitUntil(TIMEOUT) { runBlocking { settings.choices.first().autoplay } }
        assertEquals(30, runBlocking { settings.choices.first().skipStep })
    }

    // A sign-out the server never hears still signs this TV out.
    @Test
    fun aSignOutTheServerRefusesStillSignsOutHere() {
        app.jellyscale.signOut = { noBody(503) }
        signOut()

        compose.waitForFocus(ADD_A_PERSON)
        compose.onNode(hasText(SIGNED_OUT)).assertIsDisplayed()
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
    }

    @Test
    fun aSignOutWithNoAnswerStillSignsOutHere() {
        app.server.close()
        signOut()

        compose.waitForFocus(ADD_A_PERSON)
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
    }

    // The address is kept: Add a person opens the code screen for the same server, and Back returns to Add a person,
    // the notice gone (N6).
    @Test
    fun theAddressIsKeptThroughSigningOut() {
        app.jellyscale.signOut = { noBody(204) }
        signOut()
        compose.waitForFocus(ADD_A_PERSON)
        assertEquals(app.address.url.toString(), runBlocking { RememberedServer.of(app).read() })

        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")
        assertTrue(app.signIn.starts.get() > 0)

        compose.press(KEYCODE_BACK)
        compose.waitForFocus(ADD_A_PERSON)
        assertFalse(compose.hasWords(SIGNED_OUT))
        compose.onNode(hasText(app.shownAddress)).assertIsDisplayed()
    }

    @Test
    fun backOnWhosWatchingAfterSigningOutLeavesOctave() {
        signOut()
        compose.waitForFocus(ADD_A_PERSON)

        compose.press(KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }

    // Use another server asks for an address, the kept one in the field, and forgets nothing: Back returns to
    // Octave, still signed in.
    @Test
    fun useAnotherServerAsksForAnAddressAndForgetsNothing() {
        openAccount()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForTheAddress()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNode(hasText(app.shownAddress, substring = true)).assertIsDisplayed()
        assertEquals(1, app.signIns.signedIn.value.size)
        assertTrue(app.jellyscale.signOuts.isEmpty())

        compose.press(KEYCODE_BACK)

        compose.waitForCard("The Quiet Coast")
        assertEquals(1, app.signIns.signedIn.value.size)
    }

    // Once a sign-in to the new server succeeds, the one before it ends.
    @Test
    fun aNewServersSignInEndsTheOneBefore() {
        app.jellyscale.signOut = { noBody(204) }
        val before = app.signIns.signedIn.value.single()
        openAccount()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.typeAddress("https://other.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")
        assertEquals(1, app.signIns.signedIn.value.size)

        // The new server approves: Session holds its sign-in after the one before.
        app.signInToServer()
        app.signIn.send(SignInState.SignedIn)

        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.size == 1 && app.signIns.signedIn.value.single() !== before }
        compose.waitUntil(TIMEOUT) { app.jellyscale.signOuts.isNotEmpty() }
        assertEquals("Bearer credential-1", app.jellyscale.signOuts.single().authorization)
    }

    // From Home: Up to the tabs, Right to the account button, Select, then Down to Account and Select.
    private fun openAccount() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Account", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun openSignOutQuestion() {
        openAccount()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // Screen 08's commonest task: Down to Sign out in the question, Select.
    private fun signOut() {
        openSignOutQuestion()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sign out", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }
}

private fun noBody(status: Int): MockResponse = MockResponse.Builder().code(status).build()

// Octave opens signed in to the jellyscale above, through Session's real sign-in, its address kept as after an
// approval.
internal class SignOutApp : Application(), SignInOwner, LibraryOwner {
    val jellyscale = PlaybackJellyscale()
    val server = MockWebServer().apply {
        dispatcher = jellyscale
        start(InetAddress.getByName("127.0.0.1"), 0)
    }
    val signIns = SignIns()
    val address = (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
    val shownAddress get() = shownAddress(address)

    override val signIn = ScriptedSignIn()
    override val startsSignedIn = true
    override val account = Account(signIns) { PlaybackSettings.of(this).forgetPersonChoices() }
    override val library = CatalogLibrary(Catalog(SignedInCall(signIns)), Plays.Nothing)

    override fun onCreate() {
        super.onCreate()
        signInToServer()
        runBlocking { RememberedServer.of(this@SignOutApp).keep(address) }
    }

    fun signInToServer() {
        runBlocking {
            withTimeout(TIMEOUT) {
                ApprovalSignIn("Test TV", signIns).signIn(address).first { it == SignInState.SignedIn }
            }
        }
    }
}
