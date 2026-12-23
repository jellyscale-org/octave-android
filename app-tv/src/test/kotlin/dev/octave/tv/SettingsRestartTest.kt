package dev.octave.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.session.SignedInServer
import dev.octave.tv.accounts.signedInOn
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Settings' Shared screen and About on a TV signed in to a jellyscale on this computer. What it chooses holds when
// Octave is opened again: the first activity closes and a new one opens, as after a restart.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SharedScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()
    private val storedBefore = KeptSettings.storeContext

    // Choices are kept in step with the screen. Set here, before the rule opens Octave and its settings.
    init {
        KeptSettings.storeContext = Dispatchers.Main
    }

    @After
    fun stop() {
        app.server.close()
        KeptSettings.storeContext = storedBefore
    }

    // Ask each time is in use until changed; Go straight to this account applies at once, and the next time Octave
    // opens it skips Choose an account and opens Home for the account.
    @Test
    fun goStraightOpensOnTheAccountTheNextTime() {
        compose.openAsTheAccount()
        openSharedScreen()
        compose.onNode(hasText(HELP)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ASK, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(STRAIGHT, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription("Shared screen, $THIS")).assertExists()
        // The TV keeps only the sign-in's fingerprint: never its address or its credential.
        compose.waitUntil(TIMEOUT) { FINGERPRINT.containsMatchIn(kept()) }
        val credential = app.jellyscale.requests.firstNotNullOf { it.authorization }.removePrefix("Bearer ")
        listOf(app.address.url.host, "${app.server.port}", credential).forEach { words -> assertFalse(words in kept()) }

        reopen()
        compose.waitForLead("The Quiet Coast")
        assertFalse(compose.hasWords("Add an account"))
    }

    // Back to Ask each time, the next time Octave opens it asks which account.
    @Test
    fun askEachTimeOpensOnChooseAnAccountTheNextTime() {
        compose.openAsTheAccount()
        openSharedScreen()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasContentDescription("Shared screen, $ASK")).assertExists()

        reopen()
        compose.waitForAnAccountRow()
    }

    // The account chosen is signed out while another stays: the TV no longer holds it, so Octave asks which account.
    @Test
    fun aSignedOutChoiceOpensOnChooseAnAccount() {
        compose.openAsTheAccount()
        openSharedScreen()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { FINGERPRINT.containsMatchIn(kept()) }
        val chosen = checkNotNull(app.signIns.active.value)
        app.signInToServer()
        chosen.signOut()

        reopen()
        compose.waitForAnAccountRow()
    }

    // Shared screen is one choice for the whole TV. On another account, the one it goes straight to shows checked below,
    // by its address and the day it was signed in, and choosing it changes nothing; Go straight to this account moves
    // the choice here, and that row goes.
    @Test
    fun goStraightOnAnotherAccountMovesTheChoiceHere() {
        val first = goStraightThenUseAnotherAccount()
        val firstRow = "Go straight to ${app.shownAddress}, Signed in on ${signedInOn(first.signedInOnMillis)}"
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(firstRow, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription(ASK)).assertIsNotSelected()
        compose.onNode(hasContentDescription(STRAIGHT)).assertIsNotSelected()
        compose.assertFocusedInsideTheSafeArea(firstRow)
        compose.assertRingAroundControl()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(firstRow, compose.focusedName())
        assertTrue(fingerprintOf(first) in kept())

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(STRAIGHT, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription(firstRow)).assertDoesNotExist()
        compose.onNode(hasContentDescription("Shared screen, $THIS")).assertExists()
        val second = checkNotNull(app.signIns.active.value)
        compose.waitUntil(TIMEOUT) { fingerprintOf(second) in kept() }
        assertFalse(fingerprintOf(first) in kept())
    }

    // Ask each time on another account clears the choice for the whole TV.
    @Test
    fun askEachTimeOnAnotherAccountClearsTheChoice() {
        goStraightThenUseAnotherAccount()
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(ASK, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription("Shared screen, $ASK")).assertExists()
        compose.onAllNodes(hasContentDescription("Go straight to ${app.shownAddress}", substring = true)).assertCountEquals(0)
        compose.waitUntil(TIMEOUT) { !FINGERPRINT.containsMatchIn(kept()) }
    }

    // The account the TV goes straight to is signed out from another: Shared screen falls back to Ask each time.
    @Test
    fun aSignedOutChoiceShowsAskEachTime() {
        val first = goStraightThenUseAnotherAccount()
        repeat(2) { compose.press(KEYCODE_BACK) }
        first.signOut()
        openSettingsAfresh()
        assertEquals("Shared screen, $ASK", compose.focusedName())

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ASK, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onAllNodes(hasContentDescription("Go straight to ${app.shownAddress}", substring = true)).assertCountEquals(0)
    }

    // From the menu beside Settings, the Account row opens the account menu in Settings' place, and the menu's
    // Settings row then opens the page afresh.
    @Test
    fun theAccountMenuTakesSettingsPlaceFromTheRail() {
        compose.openAsTheAccount()
        openSharedScreen()
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(5) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Account", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Use another server", compose.focusedName())
        compose.onNode(hasText(HELP)).assertDoesNotExist()
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Account")
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Languages, "))
    }

    // About names the server's jellyscale release, from its identity answer, asked only once About is visited, and
    // without the invisible marks that could turn the words around it.
    @Test
    fun aboutNamesTheServersRelease() {
        app.jellyscale.servesIdentity = true
        app.jellyscale.release = "\u202E1.0.0\u2066"
        compose.openAsTheAccount()
        openSharedScreen()
        assertEquals(0, app.jellyscale.requests.count { it.path == "/api" && it.authorization != null })
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("About, Octave 0.1.0", compose.focusedName())
        compose.waitUntil(TIMEOUT) { compose.hasWords("jellyscale 1.0.0") }
        compose.onNode(hasText("v1")).assertIsDisplayed()
    }

    // From Home: the menu's Settings row, then Down past Playback and Sound to Shared screen.
    private fun openSharedScreen() {
        compose.press(KEYCODE_DPAD_LEFT)
        openSettingsAfresh()
        assertEquals("Shared screen, $ASK", compose.focusedName())
    }

    // From the menu's Home row, Settings opened afresh on its first section, then Down past Playback and Sound to Shared screen.
    private fun openSettingsAfresh() {
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Languages, "))
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
    }

    // The TV set to go straight to the first account, then a second signed in, in use, with Settings open again on
    // Shared screen. Answers the first.
    private fun goStraightThenUseAnotherAccount(): SignedInServer {
        compose.openAsTheAccount()
        openSharedScreen()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        val first = checkNotNull(app.signIns.active.value)
        compose.waitUntil(TIMEOUT) { fingerprintOf(first) in kept() }
        repeat(3) { compose.press(KEYCODE_BACK) }
        assertEquals("Home", compose.focusedName())

        // A sign-in a moment later, so the two are told apart.
        SystemClock.sleep(1)
        app.signInToServer()
        val second = checkNotNull(app.signIns.active.value)
        assertNotEquals(fingerprintOf(first), fingerprintOf(second))
        compose.waitForIdle()
        openSettingsAfresh()
        assertEquals("Shared screen, $ANOTHER", compose.focusedName())
        return first
    }

    // Octave closed and opened again, with nothing of the first activity kept.
    private fun reopen() {
        compose.activityRule.scenario.close()
        val again = ActivityScenario.launch(MainActivity::class.java).also { reopened = it }
        compose.waitUntil(TIMEOUT) { opened(again) }
        compose.waitForIdle()
    }

    private var reopened: ActivityScenario<MainActivity>? = null

    // The kept choices' file, as stored.
    private fun kept(): String = app.filesDir.resolve("datastore/playback.preferences_pb").readText(Charsets.ISO_8859_1)

    @After
    fun closeReopened() {
        reopened?.close()
    }

    private companion object {
        val FINGERPRINT = Regex("[0-9a-f]{64}")
        const val ASK = "Ask each time"
        const val STRAIGHT = "Go straight to this account"
        const val THIS = "Straight to this account"
        const val ANOTHER = "Straight to another account"
        const val HELP = "Ask each time keeps each account’s history hidden until someone chooses. Going straight " +
            "shows this account’s history at once, to anyone looking."
    }
}

// The order chosen for Films is the order Films opens in the next time Octave opens.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class KeptSortTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private var reopened: ActivityScenario<MainActivity>? = null

    @After
    fun closeReopened() {
        reopened?.close()
    }

    @Test
    fun filmsOpensInTheOrderLeft() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Sort: Newest added")
        compose.waitUntil(TIMEOUT) { keptFile().length() > 0 }

        compose.activityRule.scenario.close()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val again = ActivityScenario.launch(MainActivity::class.java).also { reopened = it }
        compose.waitUntil(TIMEOUT) { opened(again) }
        compose.waitForIdle()
        again.press(KEYCODE_DPAD_LEFT)
        again.press(KEYCODE_DPAD_DOWN)
        again.press(KEYCODE_DPAD_CENTER)
        again.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Newest added")
        again.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST.first())

        // Shows keeps its own order.
        again.press(KEYCODE_DPAD_LEFT)
        again.press(KEYCODE_DPAD_DOWN)
        again.press(KEYCODE_DPAD_CENTER)
        again.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Title, A to Z")
    }

    private fun keptFile() = ApplicationProvider.getApplicationContext<android.content.Context>()
        .filesDir.resolve("datastore/playback.preferences_pb")

    private fun ActivityScenario<MainActivity>.press(key: Int) {
        compose.waitForIdle()
        onActivity { activity ->
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        compose.waitForIdle()
    }
}
