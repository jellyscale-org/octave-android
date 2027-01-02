package dev.octave.tv

import android.app.Application
import android.net.ConnectivityManager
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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import dev.octave.catalog.Catalog
import dev.octave.playback.PictureLimit
import dev.octave.session.ApprovalSignIn
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignInState
import dev.octave.session.SignIns
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.signin.RememberedServer
import dev.octave.tv.signin.shownAddress
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ADD_AN_ACCOUNT = "Add an account"
private const val USE_ANOTHER_ADDRESS = "Use another address"
private const val SIGN_OUT = "Sign out"
private const val SIGNING_OUT = "Signing out…"
private const val STILL_SIGNED_IN = "Couldn’t sign out, so this TV is still signed in."
private const val SERVER_BUSY = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

// Settings' Account section: the account in use, Use another address and Sign out, each asking first. The TV is signed
// in to a jellyscale on this computer through Session's real sign-in, so what the server hears, and what this TV still
// holds, are both seen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class AccountSectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()
    private val held get() = app.signIns.signedIn.value

    @After
    fun stop() = app.server.close()

    @Test
    fun theSectionShowsTheAccountsAddressAndItsTwoChoices() {
        compose.openAccountSection()

        assertEquals("Account, ${app.shownAddress}", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(USE_ANOTHER_ADDRESS, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(USE_ANOTHER_ADDRESS, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SIGN_OUT, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SIGN_OUT, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Account, ${app.shownAddress}", compose.focusedName())
    }

    @Test
    fun anAccountWithANameShowsItOverItsAddress() {
        app.jellyscale.profiles.accountName = "Beach house"
        compose.openAccountSection()

        compose.waitForFocusedName("Account, Beach house, ${app.shownAddress}")
    }

    // Sign out asks first, Cancel focused; every arrow stays in the question, and Back or Cancel asks the server
    // nothing.
    @Test
    fun signOutAsksFirstAndBackOrCancelChangesNothing() {
        openSignOutQuestion()

        compose.onNode(hasText("Sign out of ${app.shownAddress}?")).assertIsDisplayed()
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT).forEach { key ->
            compose.press(key)
            assertEquals("Cancel", compose.focusedName())
        }
        compose.press(KEYCODE_BACK)
        assertEquals(SIGN_OUT, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(SIGN_OUT, compose.focusedName())
        assertEquals(1, held.size)
        assertTrue(app.jellyscale.signOuts.isEmpty())
    }

    // Once the server has ended the only account's sign-in, it is gone from this TV, and sign-in follows.
    @Test
    fun signingOutOfTheOnlyAccountOpensSignIn() {
        app.jellyscale.signOut = { empty(204) }
        signOut()
        app.signIn.send(waiting())

        compose.waitForFocus("New code")
        assertFalse(compose.hasWords("The Quiet Coast"))
        assertTrue(held.isEmpty())
        assertEquals("Bearer credential-1", app.jellyscale.signOuts.single().authorization)
    }

    @Test
    fun signingOutKeepsTheTvsPictureLimit() {
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo720) }
        app.jellyscale.signOut = { empty(204) }
        signOut()
        app.signIn.send(waiting())

        compose.waitForFocus("New code")
        assertEquals(PictureLimit.UpTo720, runBlocking { KeptSettings.of(app).choices.first() }.pictureLimit)
    }

    // With another account on this TV, Who's watching? follows, holding only that one; the other stays signed in.
    @Test
    fun signingOutLeavesTheOtherAccountOnWhosWatching() {
        app.signInToServer()
        app.jellyscale.profiles.has("credential-2", "8c2d5e31-7b9a-4c6d-8e2f-1a3b5c7d9e02" to "Sam")
        app.jellyscale.signOut = { empty(204) }
        signOut()

        compose.waitForFocusedName("Sam")
        compose.onNode(hasText("Who’s watching?")).assertIsDisplayed()
        assertEquals("Bearer credential-1", app.jellyscale.signOuts.single().authorization)
        assertEquals(1, held.size)
    }

    @Test
    fun aBusyServerIsSaidAndTryAgainSignsOut() {
        app.jellyscale.signOut = { answer(503, SERVER_BUSY) }
        signOut()

        compose.waitForText("${app.shownAddress} is busy right now, so this TV is still signed in.")
        assertEquals("Try again", compose.focusedName())
        assertEquals(1, held.size)
        app.jellyscale.signOut = { empty(204) }
        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")
        assertTrue(held.isEmpty())
    }

    @Test
    fun aServerThatDoesntAnswerIsSaid() {
        openSignOutQuestion()
        app.server.close()
        confirm(SIGN_OUT)

        compose.waitForText("Couldn’t reach ${app.shownAddress}, so this TV is still signed in.")
        assertEquals("Try again", compose.focusedName())
        assertEquals(1, held.size)
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
    }

    @Test
    fun anOfflineTvIsSaidRatherThanTheServerBeingUnreachable() {
        openSignOutQuestion()
        app.server.close()
        val network = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(network).setActiveNetworkInfo(null)
        confirm(SIGN_OUT)

        compose.waitForText("This TV is offline, so it is still signed in.")
        assertEquals(1, held.size)
    }

    // An answer that says nothing of the sign-in ends nothing; opened again, the question starts afresh.
    @Test
    fun anyOtherFailureKeepsTheAccountAndTheQuestionStartsAfresh() {
        app.jellyscale.signOut = { empty(500) }
        signOut()
        compose.waitForText(STILL_SIGNED_IN)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(SIGN_OUT, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Cancel", compose.focusedName())
        assertFalse(compose.hasWords(STILL_SIGNED_IN))
        assertEquals(1, held.size)
    }

    // A 401 that refuses the account, rather than saying the sign-in is already gone, keeps it here too.
    @Test
    fun aSignOutRefusedForTheAccountKeepsItHere() {
        app.jellyscale.signOut = { answer(401, """{"action":"sign-in","reason":"account-off","service":"jellyscale"}""") }
        signOut()

        compose.waitForText(STILL_SIGNED_IN)
        assertEquals(1, held.size)
    }

    // The server had ended the sign-in already: it goes from here, and the next screen says so.
    @Test
    fun aSignInTheServerHadEndedIsSaid() {
        app.jellyscale.signOut = { answer(401, NOT_SIGNED_IN_REFUSAL) }
        signOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        compose.onNode(hasText("You were signed out of ${app.shownAddress}.")).assertIsDisplayed()
        assertTrue(held.isEmpty())
    }

    // Cancel, and Back, stop waiting for a slow server: the TV stays signed in.
    @Test
    fun cancelAndBackStopWaitingAndStaySignedIn() {
        val release = CountDownLatch(1)
        val asked = signOutsWaitFor(release)
        listOf<() -> Unit>(
            {
                compose.press(KEYCODE_DPAD_UP)
                assertEquals("Cancel", compose.focusedName())
                compose.press(KEYCODE_DPAD_CENTER)
            },
            { compose.press(KEYCODE_BACK) },
        ).forEachIndexed { index, stop ->
            if (index == 0) openSignOutQuestion() else compose.press(KEYCODE_DPAD_CENTER)
            confirm(SIGN_OUT)
            compose.waitUntil(TIMEOUT) { asked.count <= 1L - index }
            assertEquals(SIGNING_OUT, compose.focusedName())

            stop()

            assertEquals(SIGN_OUT, compose.focusedName())
            assertFalse(compose.hasWords(SIGNING_OUT))
            assertEquals(1, held.size)
        }
        release.countDown()
        compose.waitForIdle()
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
    }

    // Use another address asks first; confirmed, every account on this TV is signed out, then the address step opens
    // with the address filled in, and Back from it leaves only Add an account.
    @Test
    fun useAnotherAddressSignsOutEveryAccountThenAsksForTheAddress() {
        app.jellyscale.signOut = { empty(204) }
        app.signInToServer()
        openUseAnotherAddressQuestion()
        compose.onNode(hasText("Use another address?")).assertIsDisplayed()
        confirm(USE_ANOTHER_ADDRESS)

        compose.waitForTheAddress()
        compose.onNode(hasText(app.shownAddress, substring = true)).assertIsDisplayed()
        assertTrue(held.isEmpty())
        val ended = app.jellyscale.signOuts.map { it.authorization }.toSet()
        assertEquals(setOf("Bearer credential-1", "Bearer credential-2"), ended)

        compose.press(KEYCODE_BACK)
        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertFalse(compose.hasWords("The Quiet Coast"))
    }

    // A server that can't be reached leaves the account signed in and the viewer on the question, never at the address
    // step, where the next person could have picked the account.
    @Test
    fun useAnotherAddressUnheardStaysOnTheQuestion() {
        openUseAnotherAddressQuestion()
        app.server.close()
        confirm(USE_ANOTHER_ADDRESS)

        compose.waitForText("Couldn’t reach ${app.shownAddress}, so this TV is still signed in.")
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        compose.press(KEYCODE_BACK)
        assertEquals(USE_ANOTHER_ADDRESS, compose.focusedName())
        assertEquals(1, held.size)
    }

    @Test
    fun theAddressStepOpensOnlyOnceTheServerHasAnswered() {
        val release = CountDownLatch(1)
        val asked = signOutsWaitFor(release)
        openUseAnotherAddressQuestion()
        confirm(USE_ANOTHER_ADDRESS)
        compose.waitUntil(TIMEOUT) { asked.count <= 1L }

        assertEquals(SIGNING_OUT, compose.focusedName())
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        release.countDown()

        compose.waitForTheAddress()
        assertTrue(held.isEmpty())
    }

    // The sign-in that follows Use another address is the only account this TV holds.
    @Test
    fun theSignInAfterUseAnotherAddressIsTheOnlyAccountHeld() {
        app.jellyscale.signOut = { empty(204) }
        openUseAnotherAddressQuestion()
        val before = held.single()
        confirm(USE_ANOTHER_ADDRESS)
        compose.typeAddress("https://other.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")

        app.signInToServer()
        app.signIn.send(SignInState.SignedIn)

        compose.waitForLead("The Quiet Coast")
        assertTrue(before !== held.single())
    }

    // Each sign-out waits for `release`, then ends the sign-in. Answers what counts down as each is asked.
    private fun signOutsWaitFor(release: CountDownLatch): CountDownLatch {
        val asked = CountDownLatch(2)
        app.jellyscale.signOut = {
            asked.countDown()
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            empty(204)
        }
        return asked
    }

    private fun openSignOutQuestion() {
        compose.openAccountSection(twoAccounts = held.size > 1)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
    }

    private fun openUseAnotherAddressQuestion() {
        compose.openAccountSection(twoAccounts = held.size > 1)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
    }

    // Cancel is focused, so Down reaches the action.
    private fun confirm(action: String) {
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(action, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun signOut() {
        openSignOutQuestion()
        confirm(SIGN_OUT)
    }
}

// Octave opened as the account, then Settings on its Account section, below Languages, Name, Playback, Sound and
// Signed-in devices.
internal fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.openAccountSection(
    twoAccounts: Boolean = false,
) {
    if (twoAccounts) openAndChooseTheFirstProfile() else openAsTheAccount()
    press(KEYCODE_DPAD_LEFT)
    repeat(3) { press(KEYCODE_DPAD_DOWN) }
    assertEquals("Settings", focusedName())
    press(KEYCODE_DPAD_CENTER)
    // With a second account there is someone to choose between, so Shared screen is one more section above.
    repeat(if (twoAccounts) 6 else 5) { press(KEYCODE_DPAD_DOWN) }
    assertTrue(focusedName(), focusedName().startsWith("Account, "))
}

// Octave opens signed in to a jellyscale on this computer, through Session's real sign-in, its address kept as after an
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
    override val account = Account(signIns)
    override val library = CatalogLibrary(Catalog(SignedInCall(signIns)), Plays.Nothing)

    override fun onCreate() {
        super.onCreate()
        disableTouchMode()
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
