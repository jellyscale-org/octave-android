package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import dev.octave.session.ServerCheck
import dev.octave.session.SignInState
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
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.signin.HostLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FIELD = "Server address"
private const val CODE_SPOKEN = "Code B D F G H J K L"
private const val NEW_CODE = "New code"
private const val OTHER_SERVER = "Use another server"
private const val CHANGE_ADDRESS = "Change the address"
private const val CONTINUE = "Continue"
private const val UNUSABLE =
    "Octave can’t show where to approve this TV: the server’s approval page is too long to scan. Ask whoever runs " +
        "the server to fix it."
private const val PLAIN_REFUSED =
    "Plain http works only on this device or your home network. Ask whoever runs the server for its https address."

// Signing the TV in with the remote, written from the approved sign-in design, with its keys,
// focus and Back.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class SignInTest {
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
    fun theFieldHasFocusAndDownReachesContinue() {
        compose.onNode(hasText("Where is your server?")).assertIsDisplayed()
        assertEquals(FIELD, compose.focusedName())
        compose.assertRingAroundControl()
        listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP).forEach { key ->
            compose.press(key)
            assertEquals(FIELD, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Continue", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(FIELD, compose.focusedName())
    }

    @Test
    fun backOnTheAddressLeavesOctave() {
        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun anAddressLeadsToTheCodeWithNewCodeFocused() {
        showCode()

        compose.onNode(hasContentDescription(CODE_SPOKEN)).assertIsDisplayed()
        compose.onNode(hasText("media.example.com")).assertIsDisplayed()
        compose.onNode(hasText("Scan the code with your phone, or open watch.example.com/tv and type it."))
            .assertIsDisplayed()
        compose.onNode(hasContentDescription("QR code: opens watch.example.com/tv with the code B D F G H J K L"))
            .assertIsDisplayed()
        assertEquals(NEW_CODE, compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(OTHER_SERVER, compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT).forEach { key ->
            compose.press(key)
            assertEquals(OTHER_SERVER, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(NEW_CODE, compose.focusedName())
    }

    // A code that runs out is replaced in place, and focus stays where the viewer left it.
    @Test
    fun aNewCodeFromTheServerKeepsFocus() {
        showCode()
        compose.press(KEYCODE_DPAD_RIGHT)

        server.send(waiting(SECOND_CODE))
        compose.waitForIdle()

        compose.onNode(hasContentDescription("Code M P R T V W X Z")).assertIsDisplayed()
        assertEquals(OTHER_SERVER, compose.focusedName())
    }

    @Test
    fun newCodeAsksForAnotherAtOnce() {
        showCode()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(2, server.starts.get())
        assertEquals(NEW_CODE, compose.focusedName())
        server.send(waiting(SECOND_CODE))
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Code M P R T V W X Z")).assertIsDisplayed()
        assertEquals(NEW_CODE, compose.focusedName())
    }

    @Test
    fun useAnotherServerReturnsToTheAddressKept() {
        showCode()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(CONTINUE, compose.focusedName())
        compose.onNode(hasSetTextAction() and hasText("media.example.com")).assertIsDisplayed()
    }

    @Test
    fun backOnTheCodeReturnsToTheAddress() {
        showCode()

        compose.press(KEYCODE_BACK)

        assertFalse(compose.activity.isFinishing)
        assertEquals(CONTINUE, compose.focusedName())
        compose.onNode(hasSetTextAction() and hasText("media.example.com")).assertIsDisplayed()
    }

    @Test
    fun plainHttpAtHomeWarnsWithChangeTheAddressFocused() {
        continueTo("http://media.home.arpa")
        compose.waitForFocusedName(CHANGE_ADDRESS)

        compose.onNode(hasText("This server doesn’t use a secure connection")).assertIsDisplayed()
        compose.onNode(hasText("http://media.home.arpa")).assertIsDisplayed()
        assertEquals(CHANGE_ADDRESS, compose.focusedName())
        assertEquals(0, server.checks.get())
        compose.press(KEYCODE_BACK)
        assertEquals("Continue", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(CHANGE_ADDRESS)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Continue anyway", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, server.checks.get())
    }

    @Test
    fun plainHttpElsewhereIsRefusedUnderTheField() {
        continueTo("http://media.example.com")

        compose.onNode(hasText(PLAIN_REFUSED)).assertIsDisplayed()
        assertEquals(FIELD, compose.focusedName())
        assertEquals(0, server.checks.get())
    }

    // Judged by where the name leads: every address must be at home, before anything is sent.
    @Test
    fun aHomeNameThatLeadsAnywhereElseIsRefused() {
        listOf(arrayOf("203.0.113.5"), arrayOf("192.168.1.20", "203.0.113.5")).forEach { addresses ->
            namesResolveTo(*addresses)
            continueTo("http://media.home.arpa")
            compose.waitForText(PLAIN_REFUSED)

            assertEquals(FIELD, compose.focusedName())
            assertEquals(0, server.checks.get())
        }
    }

    @Test
    fun aHomeNameThatDoesntResolveCantBeReachedUntilItDoes() {
        namesDontResolve()
        continueTo("http://media.home.arpa")
        compose.waitForFocusedName("Try again")
        compose.onNode(hasText("Can’t reach http://media.home.arpa")).assertIsDisplayed()

        namesResolveTo("192.168.1.20")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName(CHANGE_ADDRESS)
        assertEquals(0, server.checks.get())
    }

    @Test
    fun aServerThatIsNotJellyscaleIsSaidUnderTheField() {
        server.answer = ServerCheck.NotJellyscale
        continueTo("media.example.com")

        compose.onNode(
            hasText(
                "media.example.com answered, but it isn’t a server Octave can use. Check the address with whoever runs it.",
            ),
        ).assertIsDisplayed()
        assertEquals(FIELD, compose.focusedName())
    }

    @Test
    fun noAnswerTriesAgainEvery15Seconds() {
        server.answer = ServerCheck.NoAnswer
        continueTo("media.example.com")

        compose.onNode(hasText("Can’t reach media.example.com")).assertIsDisplayed()
        compose.onNode(
            hasText("It may be off, or this TV may be offline. Octave will try again in 15 seconds."),
        ).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Change the address", compose.focusedName())

        compose.mainClock.advanceTimeBy(15_000)
        compose.waitForIdle()
        assertEquals(2, server.checks.get())
        assertEquals("Change the address", compose.focusedName())

        server.answer = ServerCheck.Ready
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForIdle()
        assertEquals(NEW_CODE, compose.focusedName())
    }

    @Test
    fun aServerThatCantApproveTvsSaysSo() {
        server.answer = ServerCheck.CantApproveTvs
        continueTo("media.example.com")

        compose.onNode(hasText("This server can’t sign in TVs yet")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
        assertSideBySide("Try again", OTHER_SERVER)
        compose.press(KEYCODE_BACK)
        assertEquals(CONTINUE, compose.focusedName())
    }

    @Test
    fun aBusyServerBeforeACodeCountsDownWithOnlyUseAnotherServer() {
        continueTo("media.example.com")

        server.send(busyFor(58))
        compose.waitForIdle()

        compose.onNode(hasText("Octave can’t sign in right now")).assertIsDisplayed()
        compose.onNode(hasText("The server is busy. Octave tries again by itself in 58 seconds.")).assertIsDisplayed()
        assertEquals(OTHER_SERVER, compose.focusedName())
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT).forEach { key ->
            compose.press(key)
            assertEquals(OTHER_SERVER, compose.focusedName())
        }

        server.send(waiting())
        compose.waitForIdle()
        assertEquals(NEW_CODE, compose.focusedName())
    }

    // A server that names no wait shows no time: Octave will try again shortly.
    @Test
    fun aBusyServerWithoutAWaitSaysOctaveWillTryAgainShortly() {
        continueTo("media.example.com")

        // The library's own five seconds when the server names none, a moment of which has passed by the time it shows.
        server.send(SignInState.Busy(System.currentTimeMillis() + 4_990, waitGiven = false))
        compose.waitForIdle()

        compose.onNode(hasText("The server is busy. Octave will try again shortly.")).assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("seconds", substring = true)).fetchSemanticsNodes().size)
        assertEquals(OTHER_SERVER, compose.focusedName())
    }

    // However short the server's wait, the busy screen shows it at once, and each new wait counts down afresh.
    @Test
    fun eachShortBusyWaitShowsItsOwnCountdown() {
        continueTo("media.example.com")

        server.send(busyFor(1))
        compose.waitForIdle()
        compose.onNode(hasText("The server is busy. Octave tries again by itself in 1 second.")).assertIsDisplayed()
        assertEquals(OTHER_SERVER, compose.focusedName())

        server.send(busyFor(4))
        compose.waitForIdle()
        compose.onNode(hasText("The server is busy. Octave tries again by itself in 4 seconds.")).assertIsDisplayed()
        assertEquals(OTHER_SERVER, compose.focusedName())
    }

    // A code that has run out is taken away, its QR code with it, while the next is asked for; New code keeps focus.
    @Test
    fun aCodeThatRunsOutIsTakenAway() {
        continueTo("media.example.com")
        server.send(SignInState.Waiting(FIRST_CODE, System.currentTimeMillis() + 3_000, APPROVAL_PAGE))
        compose.waitForIdle()
        compose.onNode(hasContentDescription(CODE_SPOKEN)).assertIsDisplayed()

        compose.mainClock.advanceTimeBy(3_100)
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodes(hasContentDescription(CODE_SPOKEN)).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(hasContentDescription("QR code", substring = true)).fetchSemanticsNodes().size)
        compose.onNode(hasText("The code works for a few minutes. When it runs out, a new one appears by itself."))
            .assertIsDisplayed()
        assertEquals(NEW_CODE, compose.focusedName())

        server.send(waiting(SECOND_CODE))
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Code M P R T V W X Z")).assertIsDisplayed()
        compose.onNode(hasContentDescription("QR code", substring = true)).assertIsDisplayed()
    }

    @Test
    fun aBusyServerForANewCodeTakesTheOldOneAway() {
        // The server is asked for a new code once the old one has run out, or when the viewer asks for one.
        listOf(busyFor(30), busyFor(1)).forEach { busy ->
            showCode()

            server.send(busy)
            compose.waitForIdle()

            compose.onNode(hasText("Octave can’t sign in right now")).assertIsDisplayed()
            assertEquals(0, compose.onAllNodes(hasContentDescription(CODE_SPOKEN)).fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodes(hasContentDescription("QR code", substring = true)).fetchSemanticsNodes().size)
            assertEquals(OTHER_SERVER, compose.focusedName())

            server.send(waiting(SECOND_CODE))
            compose.waitForIdle()
            compose.onNode(hasContentDescription("Code M P R T V W X Z")).assertIsDisplayed()
            assertEquals(NEW_CODE, compose.focusedName())
            compose.press(KEYCODE_BACK)
            compose.waitForTheAddress()
        }
    }

    // The contract keeps a code asked about through every refusal but sign-in-ended: a reason Octave doesn't know says
    // the general words for its action above the code, and an approval still opens Home.
    @Test
    fun anUnfamiliarRefusalWhileWaitingKeepsAskingAboutTheCode() {
        showCode()

        server.send(SignInState.Refused("later-reason", "ask-operator"))
        compose.waitForIdle()

        compose.onNode(hasText("The server couldn’t do that")).assertIsDisplayed()
        compose.onNode(hasText("Ask whoever runs the server.")).assertIsDisplayed()
        compose.onNode(hasContentDescription(CODE_SPOKEN)).assertIsDisplayed()
        assertEquals(NEW_CODE, compose.focusedName())
        server.send(SignInState.SignedIn)
        compose.waitForText("Recently added")
    }

    // A new code the server refuses ends the sign-in: the old code goes, and the refusal shows.
    @Test
    fun aRefusedNewCodeTakesTheOldOneAway() {
        showCode()
        compose.press(KEYCODE_DPAD_CENTER)

        server.send(SignInState.Refused("invalid-request", "update-app"))
        server.end()
        compose.waitForIdle()

        compose.onNode(hasText("Octave can’t sign in to this server")).assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasContentDescription(CODE_SPOKEN)).fetchSemanticsNodes().size)
        assertEquals("Try again", compose.focusedName())
    }

    // A version the server doesn't serve because Octave is too old: updating Octave may fix it, before a code and
    // above one.
    @Test
    fun aVersionRefusalToUpdateOctaveSaysSo() {
        continueTo("media.example.com")
        server.send(SignInState.Refused("version-not-served", "update-app"))
        compose.waitForIdle()
        compose.onNode(hasText("Octave can’t sign in to this server")).assertIsDisplayed()
        compose.onNode(hasText("Updating Octave may fix it.")).assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("can’t sign in TVs", substring = true)).fetchSemanticsNodes().size)

        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForIdle()
        server.send(SignInState.Refused("version-not-served", "update-app"))
        compose.waitForIdle()
        compose.onNode(hasText("Octave can’t sign in to this server")).assertIsDisplayed()
        compose.onNode(hasContentDescription(CODE_SPOKEN)).assertIsDisplayed()
    }

    // Each keeps the code, with its note above the steps; focus stays on New code.
    @Test
    fun refusalsWhileWaitingKeepTheCodeWithANote() {
        val notes = mapOf(
            "account-off" to "That account can’t sign in right now",
            "invalid-request" to "Octave can’t sign in to this server",
            "version-not-served" to "This server can’t sign in TVs yet",
        )
        showCode()
        notes.forEach { (reason, note) ->
            server.send(SignInState.Refused(reason, "ask-operator"))
            compose.waitForIdle()

            compose.onNode(hasText(note)).assertIsDisplayed()
            compose.onNode(hasContentDescription(CODE_SPOKEN)).assertIsDisplayed()
            assertEquals(NEW_CODE, compose.focusedName())
        }
    }

    // A refusal while waiting reports, and asking goes on: someone else can still approve the same code.
    @Test
    fun aRefusalWhileWaitingThenApprovalOpensHome() {
        showCode()

        server.send(SignInState.Refused("account-off", "sign-in"))
        compose.waitForIdle()
        compose.onNode(hasText("That account can’t sign in right now")).assertIsDisplayed()
        server.send(SignInState.SignedIn)

        compose.waitForText("Recently added")
    }

    // A link or code far too long for a QR code never crashes the screen: the code shows, with why nothing can be
    // scanned.
    @Test
    fun anOverLongPageOrCodeStillShowsTheCode() {
        continueTo("media.example.com")
        val longPage = "https://watch.example.com/" + "tv/".repeat(800)
        listOf(waiting(page = longPage), waiting(code = "BDFG-".repeat(600))).forEach { state ->
            server.send(state)
            compose.waitForIdle()

            compose.onNode(hasText(UNUSABLE)).assertIsDisplayed()
            assertEquals(0, compose.onAllNodes(hasContentDescription("QR code", substring = true)).fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodes(hasText("Scan the code", substring = true)).fetchSemanticsNodes().size)
            assertEquals(NEW_CODE, compose.focusedName())
        }
        compose.onNode(hasContentDescription("Code B D F G", substring = true)).assertIsDisplayed()
    }

    @Test
    fun invalidRequestBeforeACodeSaysUpdatingMayFixIt() {
        continueTo("media.example.com")

        server.send(SignInState.Refused("invalid-request", "update-app"))
        compose.waitForIdle()

        compose.onNode(hasText("Octave can’t sign in to this server")).assertIsDisplayed()
        compose.onNode(hasText("Updating Octave may fix it.")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
        assertSideBySide("Try again", OTHER_SERVER)
    }

    @Test
    fun anUnknownRefusalShowsTheGeneralWords() {
        continueTo("media.example.com")

        server.send(SignInState.Refused("something-new", "something-else"))
        compose.waitForIdle()

        compose.onNode(hasText("The server couldn’t do that")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
    }

    // An answer that wasn't jellyscale's has no reason: the general words, before a code and above one, which stays.
    @Test
    fun anEmptyReasonShowsTheGeneralWords() {
        continueTo("media.example.com")
        server.send(SignInState.Refused("", ""))
        compose.waitForIdle()
        compose.onNode(hasText("The server couldn’t do that")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForIdle()
        assertEquals(NEW_CODE, compose.focusedName())
        server.send(SignInState.Refused("", ""))
        compose.waitForIdle()
        compose.onNode(hasText("The server couldn’t do that")).assertIsDisplayed()
        compose.onNode(hasContentDescription(CODE_SPOKEN)).assertIsDisplayed()
        assertEquals(NEW_CODE, compose.focusedName())
    }

    // Two buttons side by side: Right and Left move between them, and Up and Down go nowhere.
    private fun assertSideBySide(first: String, second: String) {
        listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT).forEach { key ->
            compose.press(key)
            assertEquals(first, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(second, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(first, compose.focusedName())
    }

    private fun continueTo(address: String) {
        compose.typeAddress(address)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun showCode() {
        continueTo("media.example.com")
        server.send(waiting())
        compose.waitForIdle()
    }
}
