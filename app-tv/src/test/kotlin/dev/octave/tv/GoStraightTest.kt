package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.session.Answered
import dev.octave.tv.accounts.BUSY
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.accounts.SESSION_ENDED
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

private const val FIRST_LEAD = "The Quiet Coast"
private const val CANT_REACH = "Can’t reach media.example.com"
private const val MAY_BE_OFF = "It may be off, or this TV may be offline."
private const val TRY_AGAIN = "Try again"
private const val EVERY_MILLIS = 15_000L

// Octave set in Settings to open straight to Sam, one of the first account's two profiles, on a TV that holds two
// accounts. The server has this TV on Maya, as another approval of the same TV could leave it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = GoesStraightToSam::class)
class GoStraightTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<TwoAccountsApp>()
    private val served get() = app.profileCalls
    private val scenario get() = compose.activityRule.scenario
    private val held = CompletableDeferred<Unit>()
    private val lists get() = served.asked.count { it == "list" }

    // Sam opened as the TV started. Each test starts Octave again once it has set what the servers answer, with this
    // TV back on Maya.
    @Before
    fun startOnce() {
        compose.waitForLead(FIRST_LEAD)
        served.make(app.first, MAYA)
    }

    @After
    fun release() {
        held.complete(Unit)
    }

    private fun openStraightToSam() = compose.openAfterItsProcessEnded(scenario)

    private fun kept(): KeptChoices = runBlocking { KeptSettings.of(app).choices.first() }

    @Test
    fun theChosenProfileOpensAndNobodyIsAsked() {
        openStraightToSam()

        compose.waitForLead(FIRST_LEAD)
        compose.waitForFocus("Play")
        assertEquals(SAM, served.selected(app.first))
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Sam", compose.focusedName())
    }

    // The account's name is read though nobody was asked to choose, for a profile with no name of its own.
    @Test
    fun theAccountsNameIsReadAllTheSame() {
        served.has(app.first, MAYA to "Maya", SAM to " ")
        served.named(app.first, "Beach house")
        openStraightToSam()

        compose.waitForLead(FIRST_LEAD)
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.waitForFocusedName("Beach house")
    }

    // No network as the TV starts: Octave says so, and asks again by itself every 15 seconds until it opens.
    @Test
    fun withNoNetworkItSaysSoAndOpensOnceTheServerIsBack() {
        served.list = { Answered.NoAnswer }
        openStraightToSam()
        compose.waitForFocus(TRY_AGAIN)
        compose.onNode(hasText(CANT_REACH)).assertIsDisplayed()
        assertFalse(compose.hasWords(FIRST_LEAD))
        compose.waitForText("$MAY_BE_OFF Octave will try again in 15 seconds.")
        compose.waitForText("$MAY_BE_OFF Octave will try again in 12 seconds.")
        val before = lists

        compose.mainClock.advanceTimeBy(EVERY_MILLIS + 1_000)
        compose.waitUntil(TIMEOUT) { lists > before }
        compose.assertFocused(TRY_AGAIN)

        served.list = { null }
        compose.mainClock.advanceTimeBy(EVERY_MILLIS + 1_000)
        compose.waitForLead(FIRST_LEAD)
        assertEquals(SAM, served.selected(app.first))
    }

    @Test
    fun tryAgainAsksAtOnce() {
        served.list = { Answered.NoAnswer }
        openStraightToSam()
        compose.waitForFocus(TRY_AGAIN)
        served.list = { null }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForLead(FIRST_LEAD)
    }

    // A server that refuses the switch says that something went wrong, rather than opening the other profile.
    @Test
    fun aRefusedSwitchOpensNobodyElsesProfile() {
        served.selection = { _, _ -> BUSY }
        openStraightToSam()

        compose.waitForFocus(TRY_AGAIN)
        compose.onNode(hasText("Something went wrong on media.example.com")).assertIsDisplayed()
        assertFalse(compose.hasWords(FIRST_LEAD))
    }

    // Who's watching? is one Down away, and there the other account's profiles are one more from the one that can't be
    // reached. The choice made in Settings stays.
    @Test
    fun whosWatchingIsAWayOut() {
        served.list = { asked -> Answered.NoAnswer.takeIf { asked === app.first } }
        runBlocking { dev.octave.tv.accounts.RememberedProfiles.of(app).forget(fingerprintOf(app.first)) }
        openStraightToSam()
        compose.waitForFocus(TRY_AGAIN)

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(WHOS_WATCHING, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again, ")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_LEFT)
        assertTrue(compose.focusedName().startsWith("Leo, "))
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("Borrowed Time")
        assertEquals(fingerprintOf(app.first, SAM), kept().straightToProfile)
    }

    // Behind another app Octave asks nothing; back in front, it asks at once.
    @Test
    fun itStopsAskingInTheBackground() {
        served.list = { Answered.NoAnswer }
        openStraightToSam()
        compose.waitForFocus(TRY_AGAIN)

        scenario.moveToState(Lifecycle.State.CREATED)
        val before = lists
        compose.mainClock.advanceTimeBy(4 * EVERY_MILLIS)
        assertEquals(before, lists)

        served.list = { null }
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForLead(FIRST_LEAD)
    }

    // A slow server: nothing for a moment, then words, and Back leaves Octave.
    @Test
    fun aSlowServerSaysItIsOpeningAndBackLeaves() {
        served.list = { held.await(); null }
        openStraightToSam()

        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForText("Opening…")
        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // Another device removed the profile: Octave says so on Who's watching?, and asks from then on.
    @Test
    fun aRemovedProfileAsksWhosWatchingFromThenOn() {
        served.remove(app.first, SAM)
        openStraightToSam()

        compose.waitForWhosWatching()
        compose.onNode(hasText("That profile was removed.")).assertIsDisplayed()
        compose.waitUntil(TIMEOUT) { kept().straightTo == null }
        compose.openAfterItsProcessEnded(scenario)
        compose.waitForWhosWatching()
        assertFalse(compose.hasWords("That profile was removed."))
    }

    // The same where the viewer finds it out, by choosing the profile on Who's watching?.
    @Test
    fun aProfileFoundRemovedAsItIsChosenIsNoLongerOpened() {
        served.list = { Answered.NoAnswer }
        openStraightToSam()
        compose.waitForFocus(TRY_AGAIN)
        served.list = { null }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Sam, ")
        served.remove(app.first, SAM)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForText("Sam’s profile was removed.")
        assertOctaveAsksFromThenOn()
    }

    // And where the profile goes while its Home is open.
    @Test
    fun aProfileRemovedWhileInUseIsNoLongerOpened() {
        openStraightToSam()
        compose.waitForLead(FIRST_LEAD)
        served.remove(app.first, SAM)

        compose.leaveAndReturn()

        compose.waitForText("Sam’s profile was removed.")
        assertOctaveAsksFromThenOn()
    }

    private fun assertOctaveAsksFromThenOn() {
        compose.waitUntil(TIMEOUT) { kept().straightTo == null && kept().straightToProfile == null }
        compose.openAfterItsProcessEnded(scenario)
        compose.waitForWhosWatching()
        assertFalse(compose.hasWords("That profile was removed."))
    }

    @Test
    fun aSignInEndedElsewhereLeavesTheOtherAccount() {
        served.list = { asked -> SESSION_ENDED.takeIf { asked === app.first } }
        openStraightToSam()

        compose.waitForFocusedName("Leo")
        compose.onNode(hasText("You were signed out of media.example.com.")).assertIsDisplayed()
    }
}

internal class GoesStraightToSam : TwoAccountsApp() {
    override fun onCreate() {
        super.onCreate()
        runBlocking { KeptSettings.of(this@GoesStraightToSam).openStraightTo(fingerprintOf(first), fingerprintOf(first, SAM)) }
    }
}

// A TV updated from an Octave that went straight to an account, before accounts had profiles: it goes on opening
// without asking, on the profile the account is on, here Sam.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = UpdatedTvApp::class)
class GoStraightAfterAnUpdateTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<UpdatedTvApp>()

    // The choice then belongs to that profile: a switch made later doesn't move it.
    @Test
    fun theKeptAccountOpensOnItsProfileAndStaysThere() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForLead(FIRST_LEAD)
        val sams = fingerprintOf(app.first, SAM)
        compose.waitUntil(TIMEOUT) { runBlocking { KeptSettings.of(app).choices.first() }.straightToProfile == sams }
        assertTrue(app.profileCalls.asked.none { it.startsWith("select") })

        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Sam", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords(WHOS_WATCHING) && compose.focusedNameOrNull() != null }
        compose.press(KEYCODE_DPAD_LEFT)
        assertTrue(compose.focusedName().startsWith("Maya, "))
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { app.profileCalls.selected(app.first) == MAYA }
        compose.waitForFocus("Play")

        compose.openAfterItsProcessEnded(compose.activityRule.scenario)
        compose.waitForLead(FIRST_LEAD)
        assertEquals(SAM, app.profileCalls.selected(app.first))
    }
}

// The kept choices as that Octave left them: the account's fingerprint, and nothing of a profile.
internal class UpdatedTvApp : TwoAccountsApp() {
    override fun onCreate() {
        super.onCreate()
        profileCalls.make(first, SAM)
        runBlocking {
            val writing = CoroutineScope(Dispatchers.IO + Job())
            PreferenceDataStoreFactory.create(scope = writing) { preferencesDataStoreFile("playback") }
                .edit { it[stringPreferencesKey("straightTo")] = fingerprintOf(first) }
            writing.coroutineContext[Job]!!.cancelAndJoin()
        }
    }
}
