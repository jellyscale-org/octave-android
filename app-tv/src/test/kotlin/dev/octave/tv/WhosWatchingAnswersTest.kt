package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import dev.octave.session.Answered
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.BUSY
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.RememberedProfiles
import dev.octave.tv.accounts.SAM
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.runBlocking
import dev.octave.tv.accounts.SESSION_ENDED
import kotlinx.coroutines.CompletableDeferred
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
private const val FIRST_LEAD = "The Quiet Coast"
private const val FIRST_LABEL = "media.example.com · signed in on December 3"
private const val SECOND_LABEL = "films.example.net · signed in on December 9"

// What Who's watching? says and lets the viewer do while its servers are slow, away or refuse, on a TV two approvals
// share: Maya and Sam on the first account's server, Leo on the second's.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TwoAccountsApp::class)
class WhosWatchingAnswersTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()
    private val served get() = app.profileCalls
    private val held = CompletableDeferred<Unit>()

    // The Octave the rule opened has read its lists before a test changes what the servers answer.
    @Before
    fun settle() = compose.waitUntil(TIMEOUT) { compose.hasDisc("Sam") && compose.hasDisc("Leo") }

    @After
    fun release() {
        held.complete(Unit)
    }

    private fun open() = compose.openAfterItsProcessEnded(compose.activityRule.scenario)

    // This TV remembers these accounts' profiles no more. First the Octave the rule opened has saved both lists: one
    // saved later would be remembered again.
    private fun forget(vararg accounts: SignedInServer) {
        val remembered = RememberedProfiles.of(app)
        compose.waitUntil(TIMEOUT) { runBlocking { remembered.readAll() }.size == 2 }
        runBlocking { accounts.forEach { remembered.forget(fingerprintOf(it)) } }
    }

    private fun openMaya() {
        open()
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead(FIRST_LEAD)
    }

    // From Home, the menu's own row for the profile opens Who's watching? again.
    private fun openWhosWatchingFromTheMenu() {
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Maya", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Maya, $FIRST_LABEL")
    }

    private fun answerFor(account: SignedInServer, answer: suspend () -> Answered<Nothing>?) {
        served.list = { asked -> if (asked === account) answer() else null }
    }

    // While nothing has come (and nothing is remembered) there is nothing to choose, and Back still leaves.
    @Test
    fun whileProfilesAreOnTheirWayNothingTakesFocusAndBackLeaves() {
        forget(app.first, app.second)
        served.list = { held.await(); null }
        open()
        compose.mainClock.advanceTimeBy(2_000)

        compose.onNode(hasText(WHOS_WATCHING)).assertIsDisplayed()
        compose.onNode(hasText(ADD_AN_ACCOUNT)).assertIsDisplayed()
        assertEquals(null, compose.focusedNameOrNull())
        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun profilesThatComeLateTakeFocus() {
        forget(app.first, app.second)
        served.list = { held.await(); null }
        open()
        compose.mainClock.advanceTimeBy(5_000)

        held.complete(Unit)

        compose.waitForWhosWatching()
    }

    // One account's slow server keeps nobody from the other's profiles for longer than a second, and focus stays where
    // the viewer put it once it answers.
    @Test
    fun oneSlowServerHoldsUpNobodyElse() {
        forget(app.first, app.second)
        answerFor(app.first) { held.await(); null }
        open()

        compose.waitForFocusedName("Leo, $SECOND_LABEL")
        held.complete(Unit)

        compose.waitUntil(TIMEOUT) { compose.reads("Sam, $FIRST_LABEL") }
        assertEquals("Leo, $SECOND_LABEL", compose.focusedName())
    }

    // One server that can't be reached says so in its account's place, where Try again asks it once more; the other
    // account's profiles are there all along.
    @Test
    fun anAccountThatCantBeReachedSaysSoAndIsTriedAgain() {
        forget(app.second)
        answerFor(app.second) { Answered.NoAnswer }
        open()
        compose.waitForWhosWatching()
        compose.waitForText("Can’t reach films.example.net.")
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Try again, $SECOND_LABEL", compose.focusedName())

        served.list = { null }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocusedName("Leo, $SECOND_LABEL")
        assertFalse(compose.hasWords("Can’t reach films.example.net."))
    }

    @Test
    fun withNoNetworkAtAllTryAgainHasFocus() {
        forget(app.first, app.second)
        served.list = { Answered.NoAnswer }
        open()

        compose.waitForFocusedName("Try again, $FIRST_LABEL")
        compose.waitForText("Can’t reach films.example.net.")
        served.list = { null }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
    }

    @Test
    fun onceTriedAgainTheProfileUsedLastHasFocus() {
        runBlocking { KeptSettings.of(app).rememberLastProfile(fingerprintOf(app.first, SAM)) }
        forget(app.first, app.second)
        served.list = { Answered.NoAnswer }
        open()
        compose.waitForFocusedName("Try again, $FIRST_LABEL")

        served.list = { null }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocusedName("Sam, $FIRST_LABEL")
    }

    @Test
    fun anyOtherFailureNamesTheAddressToo() {
        forget(app.second)
        answerFor(app.second) { Answered.Failed }
        open()

        compose.waitForText("Something went wrong on films.example.net.")
    }

    // The server of one of two accounts has ended its sign-in: its row goes, the viewer is told which, and the other
    // account opens as ever.
    @Test
    fun aSignInEndedElsewhereGoesAndSaysSo() {
        answerFor(app.first) { SESSION_ENDED }
        open()

        // The only account left needs no label.
        compose.waitForFocusedName("Leo")
        compose.onNode(hasText("You were signed out of media.example.com.")).assertIsDisplayed()
        assertFalse(compose.reads("Maya, $FIRST_LABEL"))
        compose.waitUntil(TIMEOUT) { app.signIns.signedIn.value == listOf(app.second) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("Borrowed Time")
    }

    @Test
    fun withEverySignInEndedAddAnAccountIsLeft() {
        served.list = { SESSION_ENDED }
        open()

        compose.waitForFocusedName(ADD_AN_ACCOUNT)
        compose.onNode(hasText("You were signed out of media.example.com.")).assertIsDisplayed()
        compose.onNode(hasText("You were signed out of films.example.net.")).assertIsDisplayed()
    }

    // A profile that takes a while says it is opening, in its name's place, and the presses made meanwhile do nothing.
    @Test
    fun aSlowProfileSaysItIsOpeningAndPressesDoNothing() {
        open()
        compose.waitForWhosWatching()
        served.selection = { _, _ -> held.await(); null }

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_100)
        compose.onNode(isFocused()).assert(hasStateDescription("Opening…"))
        assertEquals("Maya, $FIRST_LABEL", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertFalse(compose.activity.isFinishing)
        held.complete(Unit)

        compose.waitForLead(FIRST_LEAD)
        compose.waitForFocus("Play")
        assertEquals(MAYA, served.selected(app.first))
    }

    // TalkBack and touch choose without the remote: a second profile chosen while the first opens is not opened, and
    // the remote's presses still do nothing until the first has.
    @Test
    fun aSecondProfileOfTheAccountIsNotOpenedWhileTheFirstOpens() = chooseMayaThen("Sam, $FIRST_LABEL")

    @Test
    fun anotherAccountsProfileIsNotOpenedWhileTheFirstOpens() = chooseMayaThen("Leo, $SECOND_LABEL")

    private fun chooseMayaThen(second: String) {
        open()
        compose.waitForWhosWatching()
        served.selection = { _, _ -> held.await(); null }

        listOf("Maya, $FIRST_LABEL", second).forEach { name ->
            compose.onNode(hasContentDescription(name)).performSemanticsAction(SemanticsActions.OnClick)
        }
        compose.mainClock.advanceTimeBy(500)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Maya, $FIRST_LABEL", compose.focusedName())
        held.complete(Unit)

        compose.waitForLead(FIRST_LEAD)
        assertEquals(listOf("select $MAYA"), served.asked.filter { it.startsWith("select") })
    }

    // A server that never answers is given up on after 20 seconds, however many requests that takes.
    @Test
    fun aProfileThatNeverOpensIsGivenUp() {
        open()
        compose.waitForWhosWatching()
        served.selection = { _, _ -> held.await(); null }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.mainClock.advanceTimeBy(15_000)
        compose.onNode(isFocused()).assert(hasStateDescription("Opening…"))
        compose.mainClock.advanceTimeBy(6_000)

        compose.waitForText("Couldn’t open Sam’s profile. Try again.")
        assertEquals("Sam, $FIRST_LABEL", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // The server made the switch but its answer never came: Octave asks again, and Maya's Home is not gone back to.
    @Test
    fun aSwitchGivenUpOnIsFoundOutAbout() {
        openMaya()
        served.selection = { account, id -> served.make(account, id); held.await(); null }
        openWhosWatchingFromTheMenu()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        // Playback's own thread lets the switch go; the clock jumping first would give up with nothing asked.
        compose.waitUntil(TIMEOUT) { "select $SAM" in served.asked }
        compose.mainClock.advanceTimeBy(21_000)
        compose.waitForText("Couldn’t switch to Sam. You’re still watching as Maya.")

        val before = served.asked.count { it == "list" }
        // Each ask saves the list on a thread of its own, and the wait for the next starts only after: one jump of the
        // clock can come too soon, so it is moved until the ask does.
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeBy(1_000)
            served.asked.count { it == "list" } > before
        }
        // Nobody is watching as Maya any more.
        val stillMaya = hasText("still watching as Maya", substring = true)
        compose.waitUntil(TIMEOUT) { compose.onAllNodes(stillMaya).fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() != null }

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // A first profile the server refuses leaves none in use, and the viewer where they were, told so.
    @Test
    fun aFirstProfileThatCantOpenSaysSo() {
        served.selection = { _, _ -> BUSY }
        open()
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForText("Couldn’t open Sam’s profile. Try again.")
        assertEquals("Sam, $FIRST_LABEL", compose.focusedName())
        served.selection = { _, _ -> null }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead(FIRST_LEAD)
        assertEquals(SAM, served.selected(app.first))
    }

    // A switch the server refuses keeps the profile in use, by name; Back returns to its Home.
    @Test
    fun aRefusedSwitchStaysInTheProfileInUse() {
        openMaya()
        served.selection = { _, _ -> BUSY }
        openWhosWatchingFromTheMenu()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForText("Couldn’t switch to Sam. You’re still watching as Maya.")
        assertEquals("Sam, $FIRST_LABEL", compose.focusedName())
        assertEquals(MAYA, served.selected(app.first))
        compose.press(KEYCODE_BACK)
        compose.waitForFocusedName("Maya")
        compose.waitForLead(FIRST_LEAD)
    }

    // A profile another device removed since the row was drawn: it goes, and focus stays in the account's row.
    @Test
    fun aProfileRemovedElsewhereGoesAndSaysSo() {
        open()
        compose.waitForWhosWatching()
        served.remove(app.first, SAM)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForText("Sam’s profile was removed.")
        compose.waitForFocusedName("Maya, $FIRST_LABEL")
        assertFalse(compose.reads("Sam, $FIRST_LABEL"))
    }

    // The profile in use is removed on another device while Octave shows its Home: as Octave comes back to the front,
    // Who's watching? takes its place, and nothing of it is left.
    @Test
    fun theProfileInUseRemovedElsewhereGivesWayAsOctaveReturns() {
        openMaya()
        served.remove(app.first, MAYA)

        compose.leaveAndReturn()

        compose.waitForText("Maya’s profile was removed.")
        assertFalse(compose.hasWords(FIRST_LEAD))
        compose.waitForFocusedName("Sam, $FIRST_LABEL")
    }

    // Android ends Octave's process while Who's watching? is up, or while a profile's Home is: either way it asks.
    @Test
    fun octaveAsksAgainOnceItsProcessHasEnded() {
        openMaya()

        open()

        compose.waitForWhosWatching()
        assertFalse(compose.hasWords(FIRST_LEAD))
        open()
        compose.waitForWhosWatching()
    }
}
