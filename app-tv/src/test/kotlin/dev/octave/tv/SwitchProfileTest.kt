package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.session.SignInState
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

private const val SELECTED_PROFILE = "/api/v1/profiles/selected"
private const val MAYAS_RESUME = "Resume, 1 hour 2 minutes left, ends at "
private const val SAMS_LEAD = "Play episode 4, Season 2, episode 4"
private const val BUSY_ANSWER = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

// Maya is part-way through The Quiet Coast; Sam comes next to the fourth episode of The Harbour's second season.
private const val MAYAS = """{"entries":[{"film":{"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","label":null,""" +
    """"name":"The Quiet Coast","poster":null,"widePicture":null,"year":1961},"lengthMs":6840000,""" +
    """"positionMs":3120000}],"next":null}"""
private const val SAMS = """{"entries":[{"episode":{"id":"9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12","lastNumber":null,""" +
    """"name":null,"number":4,"ready":true,"seasonName":null,"seasonNumber":2,"seasonSpecials":false,""" +
    """"showName":"The Harbour"},"lengthMs":null,"positionMs":0,"show":{"id":"0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11",""" +
    """"name":"The Harbour","poster":null,"widePicture":null,"year":2012}}],"next":null}"""

// Who's watching? opened from the side menu, on a TV signed in to a jellyscale on this computer, whose account has two
// profiles, each with its own Continue watching.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SwitchProfileTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device
    private val held = CountDownLatch(1)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        jellyscale.profiles.has("credential-1", MAYA to "Maya", SAM to "Sam")
        jellyscale.continueWatching = { asked -> answer(200, continueWatchingOf(asked)) }
        app.signInToServer()
        compose.openAndChooseTheFirstProfile()
        waitForMayasHome()
    }

    @After
    fun restore() {
        held.countDown()
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // From wherever the viewer was, Back returns there: the menu open on the profile's row, and Right to what had focus.
    @Test
    fun backReturnsToWhereTheViewerWas() {
        val places = listOf<Pair<String, () -> Unit>>(
            "Home" to {
                compose.press(KEYCODE_DPAD_RIGHT)
                if (compose.focusedNameOrNull() == "Start over") compose.press(KEYCODE_DPAD_RIGHT)
            },
            "a title's page" to {
                compose.press(KEYCODE_DPAD_CENTER)
                compose.waitUntil(TIMEOUT) { pageIsReady() }
            },
            "Films" to {
                repeat(2) { compose.press(KEYCODE_BACK) }
                compose.openFilms()
                compose.waitForCard("The Quiet Coast")
            },
            "Settings" to {
                compose.press(KEYCODE_BACK)
                chooseFromTheMenu("Settings")
                compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Languages, ") == true }
                compose.press(KEYCODE_DPAD_DOWN)
            },
        )
        places.forEach { (place, goThere) ->
            goThere()
            val left = compose.focusedName()
            // Back closes a title's page; Left opens the menu beside it.
            openWhosWatching(toTheMenu = if (place == "a title's page") KEYCODE_DPAD_LEFT else KEYCODE_BACK)

            compose.press(KEYCODE_BACK)

            assertFalse(place, compose.hasWords(WHOS_WATCHING))
            assertEquals(place, "Maya", compose.focusedName())
            compose.press(KEYCODE_DPAD_RIGHT)
            assertEquals(place, left, compose.focusedName())
        }
        assertFalse(compose.activity.isFinishing)
    }

    // Between Who's watching? going and the menu taking focus, no view has focus. A press then waits like any other.
    @Test
    fun aPressWhileNothingHasFocusActsOnTheMenu() {
        openWhosWatching()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { sendPress(KEYCODE_BACK) }
        // One frame draws the picker's last picture, the next takes it away.
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        assertFalse(compose.hasWords(WHOS_WATCHING))
        compose.runOnUiThread {
            // Activity.currentFocus is Robolectric's own stand-in and always null, so ask the window's views.
            assertNull("a view still has focus, so this order isn't forced", compose.activity.window.decorView.findFocus())
            sendPress(KEYCODE_DPAD_DOWN)
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals("Search", compose.focusedName())
    }

    private fun sendPress(key: Int) {
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    // Presses quicker than the screens: Back right after Select closes what Select opened, and nothing else.
    @Test
    fun aQuickBackOnlyClosesWhosWatching() {
        goToTheProfilesRow()
        repeat(3) {
            compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_BACK)
            compose.waitForFocusedName("Maya")
            assertFalse(compose.hasWords(WHOS_WATCHING))
        }
        assertFalse(compose.activity.isFinishing)
        compose.press(KEYCODE_DPAD_RIGHT)
        waitForMayasHome()
    }

    // The profile in use, chosen again, opens on Home with nothing asked to change.
    @Test
    fun theProfileInUseChosenAgainOpensHome() {
        openWhosWatching()
        val before = selections()
        compose.press(KEYCODE_DPAD_CENTER)

        waitForMayasHome()
        assertEquals(before, selections())
    }

    // Each profile has its own Continue watching, and nothing of the last one's stays.
    @Test
    fun eachProfileOpensItsOwnHome() {
        val before = selections()
        switchToSam()
        waitForSamsHome()
        assertEquals(before + 1, selections())

        goToTheProfilesRow("Sam")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords(WHOS_WATCHING) && compose.focusedNameOrNull() == "Sam" }
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)

        waitForMayasHome()
        assertEquals(before + 2, selections())
    }

    // Continue watching asked for as Maya and answered only once Sam is watching is never shown.
    @Test
    fun anAnswerForTheLastProfileIsNeverShown() {
        val sent = CountDownLatch(1)
        failThenAskAgain { asked ->
            val body = continueWatchingOf(asked)
            if (body == MAYAS) held.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(200, body).also { if (body == MAYAS) sent.countDown() }
        }
        switchToSam()
        waitForSamsHome()

        held.countDown()
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
        repeat(10) {
            compose.mainClock.advanceTimeBy(200)
            compose.waitForIdle()
            assertFalse(isMayasHome())
        }
        waitForSamsHome()
    }

    // The film Maya left has sent its last report and ended before the server is asked for Sam, so her place counts.
    @Test
    fun theLastReportAndTheEndReachTheServerBeforeTheSwitch() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        compose.waitForIdle()
        jellyscale.report = {
            held.await(TIMEOUT, TimeUnit.MILLISECONDS)
            empty(204)
        }
        repeat(2) { compose.press(KEYCODE_BACK) }
        assertTrue(players.last().released)
        waitForMayasHome()
        val before = selections()

        switchToSam()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(before, selections())
        held.countDown()

        waitForSamsHome()
        val order = jellyscale.requests.toList()
        val lastReport = order.indexOfLast { it.path.endsWith("/reports") }
        val ended = order.indexOfFirst { it.method == "DELETE" }
        val switched = order.indexOfLast { it.path == SELECTED_PROFILE }
        assertTrue("report $lastReport, end $ended, switch $switched", lastReport in 0..<ended && ended < switched)
        assertTrue(jellyscale.profiles.reportsKept.isNotEmpty())
        assertTrue(jellyscale.profiles.reportsKept.all { it == MAYA })
        assertTrue(jellyscale.profiles.reportsDropped.isEmpty())
    }

    // A film's last report that never gets through holds the switch up for 20 seconds at most, and nothing is switched.
    @Test
    fun aLastReportThatNeverArrivesEndsTheWait() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        compose.waitForIdle()
        jellyscale.report = {
            held.await(TIMEOUT, TimeUnit.MILLISECONDS)
            empty(204)
        }
        repeat(2) { compose.press(KEYCODE_BACK) }
        waitForMayasHome()
        val before = selections()

        switchToSam()
        compose.mainClock.advanceTimeBy(21_000)

        compose.waitForText("Couldn’t switch to Sam. You’re still watching as Maya.")
        assertEquals("Sam", compose.focusedName())
        assertEquals(before, selections())
        compose.press(KEYCODE_BACK)
        assertEquals("Maya", compose.focusedName())
    }

    // What is pressed while Sam opens is not meant for Sam's Home: a second Select plays nothing there, nor does one
    // still held down as Home comes. The next press works.
    @Test
    fun pressesMadeWhileAProfileOpensDoNothingOnItsHome() {
        jellyscale.profiles.selection = {
            held.await(TIMEOUT, TimeUnit.MILLISECONDS)
            null
        }
        switchToSam()
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_BACK, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER)
        val select = compose.holdDown(KEYCODE_DPAD_CENTER, repeats = 1, everyMillis = 50)
        held.countDown()

        waitForSamsHome()
        select.repeat()
        select.release()
        compose.waitForIdle()
        assertTrue(players.isEmpty())
        waitForSamsHome()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }
    }

    // Another device removed Maya while a film played: once it closes, Octave asks who's watching rather than go on as
    // whoever the server now has this TV on.
    @Test
    fun aProfileRemovedDuringAFilmIsLeftOnceItCloses() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        compose.waitForIdle()
        jellyscale.profiles.has("credential-1", SAM to "Sam")

        repeat(2) { compose.press(KEYCODE_BACK) }

        compose.waitForFocusedName("Sam")
        compose.waitForText("Maya’s profile was removed.")
        assertFalse(isMayasHome())
    }

    // A new account with more than one profile asks which; the one before stays on this TV.
    @Test
    fun aNewAccountWithMoreProfilesAsksWhosWatching() {
        jellyscale.profiles.has("credential-2", LEO to "Leo", SAM to "Sam")
        openWhosWatching()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Add an account", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.typeAddress("https://media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        app.signIn.send(waiting())
        compose.waitForFocus("New code")

        val before = selections()
        app.signInToServer()
        app.signIn.send(SignInState.SignedIn)

        compose.waitUntil(TIMEOUT) { compose.hasWords(WHOS_WATCHING) && compose.focusedNameOrNull() != null }
        compose.waitUntil(TIMEOUT) { compose.hasDisc("Maya") && compose.hasDisc("Leo") }
        assertEquals(before, selections())
    }

    private fun continueWatchingOf(asked: Sent) = if (jellyscale.profiles.actingAs(asked) == MAYA) MAYAS else SAMS

    private fun selections() = jellyscale.requests.count { it.path == SELECTED_PROFILE }

    // A title's page is read, its first button focused.
    private fun pageIsReady(): Boolean {
        val name = compose.focusedNameOrNull() ?: return false
        return name != "Details" && !name.endsWith("Loading…")
    }

    private fun isMayasHome() = compose.focusedNameOrNull()?.startsWith(MAYAS_RESUME) == true

    private fun waitForMayasHome() = compose.waitForFocus(MAYAS_RESUME)

    private fun waitForSamsHome() = compose.waitForFocus(SAMS_LEAD)

    // From any screen: to the menu, then up to the profile's row, its first.
    private fun goToTheProfilesRow(name: String = "Maya", toTheMenu: Int = KEYCODE_BACK) {
        compose.press(toTheMenu)
        repeat(RAIL_BUTTONS.size) { if (compose.focusedName() != name) compose.press(KEYCODE_DPAD_UP) }
        assertEquals(name, compose.focusedName())
    }

    private fun chooseFromTheMenu(row: String) {
        repeat(RAIL_BUTTONS.size) { if (compose.focusedName() != row) compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals(row, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun openWhosWatching(toTheMenu: Int = KEYCODE_BACK) {
        goToTheProfilesRow(toTheMenu = toTheMenu)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
    }

    private fun switchToSam() {
        openWhosWatching()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Sam", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // Home's Continue watching fails as a film closes, then is asked for again with `answer`, still on its way.
    private fun failThenAskAgain(answer: (Sent) -> MockResponse) {
        jellyscale.continueWatching = { answer(503, BUSY_ANSWER) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        val before = jellyscale.continueWatchingAsks.size
        jellyscale.continueWatching = answer
        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.waitUntil(TIMEOUT) { jellyscale.continueWatchingAsks.size > before }
        compose.waitForIdle()
    }
}
