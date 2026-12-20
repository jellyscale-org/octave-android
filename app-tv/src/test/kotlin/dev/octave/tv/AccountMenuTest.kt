package dev.octave.tv

import android.app.Application
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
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
import dev.octave.tv.signin.RememberedServer
import dev.octave.tv.signin.shownAddress
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

private const val ADD_AN_ACCOUNT = "Add an account"
private const val USE_ANOTHER_SERVER = "Use another server"
private const val SIGN_OUT = "Sign out"
private const val SIGN_OUT_FAILED = "Couldn’t sign out. Try again."

// The account menu the side menu's Account row opens: the address, then Use another server and Sign out, each
// reached with the remote. The TV is signed in to a jellyscale on this computer through Session's real sign-in, so
// what the server hears, and what this TV still holds, are both seen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class AccountMenuTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        compose.openAsTheAccount()
    }

    @After
    fun stop() = app.server.close()

    // The server names no person, so the Account row reads "Account" beside the account icon, never an invented
    // initial.
    @Test
    fun theAccountRowNamesNoInventedPerson() {
        compose.onNode(hasContentDescription("Account")).assertExists()
        assertTrue(compose.onAllNodes(hasText("R")).fetchSemanticsNodes().isEmpty())
    }

    // The menu names the account by its address, then Use another server (focused, as one sign-in hides Switch
    // account) and Sign out. Settings isn't in it: the side menu has its own row for Settings.
    @Test
    fun theAccountRowOpensTheMenuWithTheAccountThenUseAnotherServerAndSignOut() {
        openMenu()

        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        compose.onNode(hasContentDescription("This account, ${app.shownAddress}")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SIGN_OUT, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SIGN_OUT, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(SIGN_OUT, compose.focusedName())
    }

    // The menu changing under focus, a question opening and closing, never gives the screen behind it focus: Right
    // from the Account row returns to the card the viewer left.
    @Test
    fun aQuestionOpenedAndClosedKeepsTheGridsPlace() {
        compose.openShows()
        compose.waitForFocus("The Harbour")
        compose.press(KEYCODE_BACK)
        assertEquals("Shows", compose.focusedName())
        repeat(4) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Account")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus("The Harbour")
    }

    // The same on Home: Right from the Account row returns to the card the viewer left, never the lead's Play.
    @Test
    fun aQuestionOpenedAndClosedKeepsHomesPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Harbour")
        compose.press(KEYCODE_BACK)
        assertEquals("Home", compose.focusedName())
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Account")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus("The Harbour")
    }

    // The same on a title's page: Right from the Account row returns to the control the viewer left, never Play.
    @Test
    fun theMenuOpenedAndClosedKeepsATitlesPagePlace() {
        compose.openShows()
        compose.waitForFocus("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Play episode")
        compose.press(KEYCODE_DPAD_DOWN)
        val left = compose.focusedName()
        assertFalse(left, left.startsWith("Play"))
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Shows", compose.focusedName())
        repeat(4) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Account")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus(left)
    }

    // Back closes the menu with focus on the Account row, and the screen stays.
    @Test
    fun backClosesTheMenuOntoTheAccountRow() {
        openMenu()

        compose.press(KEYCODE_BACK)

        assertEquals("Account", compose.focusedName())
        assertFalse(compose.hasWords(USE_ANOTHER_SERVER))
        assertFalse(compose.activity.isFinishing)
    }

    // The menu is drawn and its first row takes focus before a quick Back arrives, and that Back closes the menu onto
    // the Account row.
    @Test
    fun quickBackWhileTheMenuOpensLeavesFocusOnTheAccountRow() {
        toTheAccountRow()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        dispatch(KEYCODE_DPAD_CENTER)
        var frames = 0
        while (frames < 30 && compose.focusedNameOrNull() != USE_ANOTHER_SERVER) {
            compose.mainClock.advanceTimeByFrame()
            frames++
        }
        assertTrue("the menu was not drawn", compose.hasWordsOf("This account"))
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())

        dispatch(KEYCODE_BACK)

        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("Account", compose.focusedName())
        assertFalse(compose.hasWords(USE_ANOTHER_SERVER))
        assertFalse(compose.activity.isFinishing)
    }

    // Back twice with nothing drawn between them: the second Back waits for the menu to close, and stops on the
    // Account row rather than opening Home or leaving Octave.
    @Test
    fun quickBackWhileTheMenuClosesLeavesFocusOnTheAccountRow() {
        openMenu()

        compose.pressTogether(KEYCODE_BACK, KEYCODE_BACK)

        assertEquals("Account", compose.focusedName())
        assertFalse(compose.hasWords(USE_ANOTHER_SERVER))
        assertFalse(compose.activity.isFinishing)
    }

    // Sign out asks first, Cancel focused; Back cancels and returns to the menu's Sign out, with nothing forgotten.
    @Test
    fun signOutAsksFirstWithCancelFocusedAndBackCancels() {
        openSignOutQuestion()

        assertEquals("Cancel", compose.focusedName())
        compose.onNode(hasText("Sign out of ${app.shownAddress}?")).assertIsDisplayed()
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT).forEach { key ->
            compose.press(key)
            assertEquals("Cancel", compose.focusedName())
        }
        compose.press(KEYCODE_BACK)
        assertEquals(SIGN_OUT, compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)
        assertTrue(app.jellyscale.signOuts.isEmpty())
    }

    // Select on Sign out tells the server, and only once it says so does the account leave this TV, Choose an account
    // coming back with nothing, Add an account focused.
    @Test
    fun signingOutEndsTheCredentialOnTheServerThenOnTheTv() {
        app.jellyscale.signOut = { noBody(204) }
        signOut()

        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertFalse(compose.hasWords("The Quiet Coast"))
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
        compose.waitUntil(TIMEOUT) { app.jellyscale.signOuts.isNotEmpty() }
        assertEquals("Bearer credential-1", app.jellyscale.signOuts.single().authorization)
    }

    // A server that refuses the sign-out ends nothing: the account stays, and the question says so.
    @Test
    fun aSignOutTheServerRefusesKeepsTheAccountHere() {
        app.jellyscale.signOut = { noBody(503) }
        signOut()

        compose.waitForText(SIGN_OUT_FAILED)
        assertEquals(1, app.signIns.signedIn.value.size)
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
        compose.press(KEYCODE_BACK)
        assertEquals(SIGN_OUT, compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)
    }

    // A 401 that refuses the account, rather than saying the sign-in is already gone, keeps it here too.
    @Test
    fun aSignOutRefusedWith401KeepsTheAccountHere() {
        app.jellyscale.signOut = { answer(401, """{"action":"sign-in","reason":"account-off","service":"jellyscale"}""") }
        signOut()

        compose.waitForText(SIGN_OUT_FAILED)
        assertEquals(1, app.signIns.signedIn.value.size)
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
    }

    // Reopening the question after a failure starts clean: no stale message before the new attempt, which can end the
    // account.
    @Test
    fun reopeningSignOutClearsTheLastFailureAndTriesAgain() {
        app.jellyscale.signOut = { noBody(503) }
        signOut()
        compose.waitForText(SIGN_OUT_FAILED)
        compose.press(KEYCODE_BACK)
        assertEquals(SIGN_OUT, compose.focusedName())
        app.jellyscale.signOut = { noBody(204) }

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Cancel", compose.focusedName())
        assertFalse(compose.hasWords(SIGN_OUT_FAILED))
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertTrue(app.signIns.signedIn.value.isEmpty())
    }

    // Cancel before the question is confirmed asks the server nothing.
    @Test
    fun cancelBeforeTheSignOutAsksTheServerNothing() {
        openSignOutQuestion()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(SIGN_OUT, compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)
        assertTrue(app.jellyscale.signOuts.isEmpty())
    }

    // Cancel while the server is answering the sign-out does nothing, and the answer still ends the account.
    @Test
    fun cancelWhileTheSignOutIsAnsweringChangesNothing() {
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        app.jellyscale.signOut = {
            asked.countDown()
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            noBody(204)
        }
        signOut()
        assertTrue("the sign-out was never sent", asked.await(TIMEOUT, TimeUnit.MILLISECONDS))

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)

        assertTrue(compose.hasWords("Signing out…"))
        assertEquals("Cancel", compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)

        release.countDown()
        compose.waitForFocus(ADD_AN_ACCOUNT)
        assertTrue(app.signIns.signedIn.value.isEmpty())
    }

    // Offline, the sign-out reaches no server and ends nothing here.
    @Test
    fun aSignOutWithNoAnswerKeepsTheAccountHere() {
        app.server.close()
        signOut()

        compose.waitForText(SIGN_OUT_FAILED)
        assertEquals(1, app.signIns.signedIn.value.size)
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
    }

    // A Back while the server is answering the sign-out changes nothing, and the answer still ends the account.
    @Test
    fun backWhileTheSignOutIsAnsweringChangesNothing() {
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        app.jellyscale.signOut = {
            asked.countDown()
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            noBody(204)
        }
        signOut()
        assertTrue("the sign-out was never sent", asked.await(TIMEOUT, TimeUnit.MILLISECONDS))

        compose.press(KEYCODE_BACK)

        assertEquals(SIGN_OUT, compose.focusedName())
        assertTrue(compose.hasWords("Signing out…"))
        assertFalse(compose.hasWords(ADD_AN_ACCOUNT))
        assertEquals(1, app.signIns.signedIn.value.size)

        release.countDown()
        compose.waitForFocus(ADD_AN_ACCOUNT)
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
    }

    // Use another server asks first, Cancel focused; confirming opens the address step, with the account ended on the
    // server, and Back returns to Choose an account holding whatever is left.
    @Test
    fun useAnotherServerAsksFirstThenOpensTheAddressStep() {
        openUseAnotherServerQuestion()

        assertEquals("Cancel", compose.focusedName())
        compose.onNode(hasText("Use another server?")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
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

    // Use another server waits for the server: one it can't reach leaves the account signed in and the viewer on the
    // question, not at the address step, where the next person could have picked the account.
    @Test
    fun aUseAnotherServerTheServerDidNotHearKeepsTheAccountAndTheQuestion() {
        app.server.close()
        openUseAnotherServerQuestion()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForText(SIGN_OUT_FAILED)
        compose.onNode(hasText("Use another server?")).assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        assertEquals(1, app.signIns.signedIn.value.size)

        compose.press(KEYCODE_BACK)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)
    }

    // The address step opens only once the server has ended the account: while it answers, the question stays, saying
    // so, and Back changes nothing.
    @Test
    fun useAnotherServerOpensTheAddressStepOnlyOnceTheServerAnswers() {
        val asked = CountDownLatch(1)
        val release = CountDownLatch(1)
        app.jellyscale.signOut = {
            asked.countDown()
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            noBody(204)
        }
        openUseAnotherServerQuestion()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue("the sign-out was never sent", asked.await(TIMEOUT, TimeUnit.MILLISECONDS))

        assertTrue(compose.hasWords("Signing out…"))
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        compose.press(KEYCODE_BACK)
        assertTrue(compose.hasWords("Signing out…"))
        assertTrue(compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())

        release.countDown()

        compose.waitForTheAddress()
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value.isEmpty() }
    }

    // Cancel, or Back, on the question returns to the menu's row with nothing asked of the server.
    @Test
    fun cancelOnUseAnotherServerChangesNothing() {
        openUseAnotherServerQuestion()

        compose.press(KEYCODE_BACK)

        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
        assertEquals(1, app.signIns.signedIn.value.size)
        assertTrue(app.jellyscale.signOuts.isEmpty())
    }

    // The sign-in that follows Use another server is the only account this TV adds.
    @Test
    fun useAnotherServersSignInIsTheOnlyAccountHeld() {
        val before = app.signIns.signedIn.value.single()
        openUseAnotherServerQuestion()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForTheAddress()
        compose.typeAddress("https://other.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")
        assertEquals(0, app.signIns.signedIn.value.size)

        app.signInToServer()
        app.signIn.send(SignInState.SignedIn)

        compose.waitForLead("The Quiet Coast")
        assertEquals(1, app.signIns.signedIn.value.size)
        assertTrue(before !== app.signIns.signedIn.value.single())
        assertTrue(app.jellyscale.signOuts.isNotEmpty())
    }

    private fun dispatch(key: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
    }

    // The menu's header is read as one, so its words are in its description rather than in a Text.
    private fun AndroidComposeTestRule<*, MainActivity>.hasWordsOf(words: String): Boolean =
        onAllNodes(hasContentDescription(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    // From Home's lead: Left to the menu's Home row, then up past Search to the Account row at the top.
    private fun toTheAccountRow() {
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Account", compose.focusedName())
    }

    private fun openMenu() {
        toTheAccountRow()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(USE_ANOTHER_SERVER, compose.focusedName())
    }

    private fun openSignOutQuestion() {
        openMenu()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
    }

    private fun openUseAnotherServerQuestion() {
        openMenu()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
    }

    // Cancel is focused, so Down then Select confirms.
    private fun signOut() {
        openSignOutQuestion()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SIGN_OUT, compose.focusedName())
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
    override val account = Account(signIns)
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
