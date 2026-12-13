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
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ADD_AN_ACCOUNT = "Add an account"
private const val SIGN_OUT_QUESTION = "Sign out?"

// Signing out and Use another server from Settings' Account group, with the remote. The TV is signed in to a jellyscale on this computer through Session's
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
        compose.openAsTheAccount()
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

    // Down, Select signs out: the credential is gone from this TV, the server is told with it, and Choose an account
    // comes back holding nothing, Add an account focused.
    @Test
    fun signingOutForgetsTheCredentialAndEndsItOnTheServer() {
        app.jellyscale.signOut = { noBody(204) }
        signOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertFalse(compose.hasWords("The Quiet Coast"))
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
        compose.waitUntil(TIMEOUT) { app.jellyscale.signOuts.isNotEmpty() }
        assertEquals("Bearer credential-1", app.jellyscale.signOuts.single().authorization)
    }

    // "Autoplay next episode" is the person's own, so signing out returns it to on; the skip step is the TV's and stays.
    @Test
    fun signingOutForgetsTheirAutoplayButNotTheTvsSkipStep() {
        val settings = PlaybackSettings.of(app)
        runBlocking {
            settings.toggleAutoplay()
            settings.chooseSkipStep(30)
        }
        signOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        compose.waitUntil(TIMEOUT) { runBlocking { settings.choices.first().autoplay } }
        assertEquals(30, runBlocking { settings.choices.first().skipStep })
    }

    // A sign-out the server never hears still signs this TV out.
    @Test
    fun aSignOutTheServerRefusesStillSignsOutHere() {
        app.jellyscale.signOut = { noBody(503) }
        signOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
    }

    @Test
    fun aSignOutWithNoAnswerStillSignsOutHere() {
        app.server.close()
        signOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
    }

    // The address is kept: Add an account opens the code screen for the same server, and Back returns to Choose an
    // account.
    @Test
    fun theAddressIsKeptThroughSigningOut() {
        app.jellyscale.signOut = { noBody(204) }
        signOut()
        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertEquals(app.address.url.toString(), runBlocking { RememberedServer.of(app).read() })

        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")
        assertTrue(app.signIn.starts.get() > 0)

        compose.press(KEYCODE_BACK)
        compose.waitForFocus(ADD_AN_ACCOUNT)
    }

    @Test
    fun backOnChooseAnAccountAfterSigningOutLeavesOctave() {
        signOut()
        compose.waitForFocus(ADD_AN_ACCOUNT)

        compose.press(KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }

    // Use another server ends the account in use, then asks for an address with the kept one in the field; Back
    // returns to Choose an account, signed out.
    @Test
    fun useAnotherServerEndsTheAccountInUseThenAsksForAnAddress() {
        openAccount()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForTheAddress()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNode(hasText(app.shownAddress, substring = true)).assertIsDisplayed()
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
        compose.waitUntil(TIMEOUT) { app.jellyscale.signOuts.isNotEmpty() }

        compose.press(KEYCODE_BACK)

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertFalse(compose.hasWords("The Quiet Coast"))
    }

    // The sign-in that follows is the only account this TV adds.
    @Test
    fun useAnotherServersSignInIsTheOnlyAccountHeld() {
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
        assertEquals(0, app.signIns.signedIn.value.size)

        app.signInToServer()
        app.signIn.send(SignInState.SignedIn)

        compose.waitForCard("The Quiet Coast")
        assertEquals(1, app.signIns.signedIn.value.size)
        assertNotSame(before, app.signIns.signedIn.value.single())
        assertTrue(app.jellyscale.signOuts.isNotEmpty())
    }

    // Sign out ends only the account in use; the one left is still signed in, is listed, and opens Home with its own
    // credential.
    @Test
    fun signOutEndsOnlyTheAccountInUseAndKeepsTheRest() {
        app.signInToServer()
        assertEquals(2, app.signIns.signedIn.value.size)
        val inUse = app.signIns.active.value
        val left = app.signIns.signedIn.value.first { it !== inUse }

        signOut()

        compose.waitForAnAccountRow()
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value == listOf(left) }
        compose.waitUntil(TIMEOUT) { app.jellyscale.signOuts.isNotEmpty() }
        assertEquals("Bearer credential-2", app.jellyscale.signOuts.single().authorization)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForCard("The Quiet Coast")
        assertSame(left, app.signIns.active.value)
        compose.waitUntil(TIMEOUT) { app.jellyscale.requests.any { it.authorization == "Bearer credential-1" } }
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
    override val signIns = SignIns()
    val address = (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
    val shownAddress get() = shownAddress(address)

    override val signIn = ScriptedSignIn()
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
