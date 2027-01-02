package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.app.Application
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.session.Answered
import dev.octave.session.SignIns
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.RememberedProfiles
import dev.octave.tv.accounts.SAM
import dev.octave.tv.accounts.ScriptedProfiles
import dev.octave.tv.library.Library
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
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

private const val LEAD = "The Quiet Coast"

// A TV that holds one account with one profile: there is nobody to choose between.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = OneAccountApp::class)
class OneProfileTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<OneAccountApp>()
    private val served get() = app.profileCalls
    private val scenario get() = compose.activityRule.scenario
    private val held = CompletableDeferred<Unit>()

    @Before
    fun open() = compose.openWithRemote(scenario)

    @After
    fun release() {
        held.complete(Unit)
    }

    private fun holdTheList() {
        served.list = { held.await(); null }
    }

    // Home opens by itself, once, so that the TV remembers its one profile.
    private fun openedOnce() {
        compose.waitForLead(LEAD)
        compose.waitForFocus("Play")
    }

    // Open again with nothing remembered, as the first time, with the list held.
    private fun openWithNothingRemembered() {
        openedOnce()
        app.forgetProfiles()
        holdTheList()
        compose.openAfterItsProcessEnded(scenario)
    }

    @Test
    fun theOnlyProfileOpensWithoutWaitingForTheList() {
        openedOnce()
        holdTheList()

        compose.openAfterItsProcessEnded(scenario)

        openedOnce()
        assertFalse(compose.hasWords(WHOS_WATCHING))
    }

    @Test
    fun withNothingRememberedHomeOpensByItselfAndNoDiscShows() {
        openWithNothingRemembered()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForText(WHOS_WATCHING)
        assertFalse(compose.hasDisc("Maya"))
        compose.mainClock.autoAdvance = false

        held.complete(Unit)

        val frames = compose.watch(45)
        assertFalse("$frames", frames.any { it.focus.orEmpty().startsWith("Maya") })
        frames.filter { it.menuWidth != null }.assertMenuStaysClosed()
        compose.mainClock.autoAdvance = true
        openedOnce()
    }

    @Test
    fun aPressBeforeTheAnswerKeepsWhosWatching() {
        openWithNothingRemembered()
        compose.mainClock.advanceTimeBy(1_500)
        compose.press(KEYCODE_DPAD_DOWN)

        held.complete(Unit)

        compose.waitForFocusedName("Maya")
        assertFalse(compose.hasWords(LEAD))
    }

    @Test
    fun anAccountThatDoesNotAnswerIsAskedWhosWatching() {
        openedOnce()
        app.forgetProfiles()
        served.list = { Answered.NoAnswer }

        compose.openAfterItsProcessEnded(scenario)

        compose.waitForFocus("Try again")
        assertFalse(compose.hasWords(LEAD))
    }

    // Added on another device: Home stays, and the next opening asks.
    @Test
    fun aSecondProfileFoundLaterAsksFromTheNextOpening() {
        openedOnce()
        served.has(app.only, MAYA to "Maya", SAM to "Sam")
        val before = served.asked.size

        compose.openAfterItsProcessEnded(scenario)
        openedOnce()
        compose.waitUntil(TIMEOUT) { served.asked.size > before }
        compose.waitForIdle()
        compose.assertFocused("Play")
        compose.openAfterItsProcessEnded(scenario)

        compose.waitForWhosWatching()
    }

    @Test
    fun theOnlyProfileRemovedSaysSoOnWhosWatching() {
        openedOnce()
        served.has(app.only, SAM to "Sam")

        compose.openAfterItsProcessEnded(scenario)

        compose.waitForText("Maya’s profile was removed.")
        compose.waitForFocusedName("Sam")
    }

    // From the side menu Who's watching? stays, with Add a profile; Settings there has nothing for Shared screen.
    @Test
    fun theSideMenuStillOpensWhosWatchingAndSettingsHasNoSharedScreen() {
        openedOnce()
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocusedName("Maya")
        compose.press(KEYCODE_DPAD_CENTER)
        openedOnce()

        compose.press(KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        // This TV has no server to answer for the languages: once that shows, Back returns to the sections.
        compose.waitForFocusedName("Languages, Couldn’t load")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try again", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("Languages, Couldn’t load", compose.focusedName())

        // Sound, then Signed-in devices, with no Shared screen between them. Its list fails here too.
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.waitForFocusedName("Try again")
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Signed-in devices, "))
        assertEquals(MAYA, served.selected(app.only))
    }
}

internal class OneAccountApp : Application(), SignInOwner, LibraryOwner {
    override val signIns = SignIns()
    val only = signIns.add(TwoAccountsApp.FIRST, "first-credential", Dns.SYSTEM, TwoAccountsApp.FIRST_SIGNED_IN_ON)
    override val profileCalls = ScriptedProfiles().apply { has(only, MAYA to "Maya") }
    override val signIn = ScriptedSignIn(keepsSignIn = true)
    override val account = Account(signIns)
    override val library: Library = examplesLibrary()

    fun forgetProfiles() = runBlocking { RememberedProfiles.of(this@OneAccountApp).forget(fingerprintOf(only)) }
}
