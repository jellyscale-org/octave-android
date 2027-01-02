package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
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
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.fingerprintOf
import kotlinx.coroutines.Dispatchers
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

    // Shared screen is offered only where there is someone to choose between.
    @Before
    fun twoProfilesAnAccount() {
        app.jellyscale.profiles.has("credential-1", MAYA to "Maya", SAM to "Sam")
        app.jellyscale.profiles.has("credential-2", MAYA to "Maya", SAM to "Sam")
    }

    @After
    fun stop() {
        app.server.close()
        KeptSettings.storeContext = storedBefore
    }

    // Ask who's watching is in use until changed; Go straight to Maya applies at once, and the next time Octave opens it
    // skips Who's watching? and opens Maya's Home.
    @Test
    fun goStraightOpensOnTheProfileTheNextTime() {
        compose.openAndChooseTheFirstProfile()
        openSharedScreen()
        compose.onNode(hasText(HELP)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ASK, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(STRAIGHT, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription("Shared screen, $HERE")).assertExists()
        // The TV keeps only fingerprints: never an address, a credential, or who the profile is.
        compose.waitUntil(TIMEOUT) { FINGERPRINT.containsMatchIn(kept()) }
        val credential = app.jellyscale.requests.firstNotNullOf { it.authorization }.removePrefix("Bearer ")
        listOf(app.address.url.host, "${app.server.port}", credential, "Maya", MAYA).forEach { words ->
            assertFalse(words in kept())
        }

        reopen()
        compose.waitForLead("The Quiet Coast")
        assertFalse(compose.hasWords("Add an account"))
    }

    // Back to Ask who's watching, the next time Octave opens it asks.
    @Test
    fun askWhosWatchingOpensOnItTheNextTime() {
        compose.openAndChooseTheFirstProfile()
        openSharedScreen()
        goStraight()
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasContentDescription("Shared screen, $ASK")).assertExists()

        reopen()
        compose.waitForWhosWatching()
    }

    // The account of the profile chosen is signed out while another stays: the TV no longer holds it, so Octave asks.
    @Test
    fun aSignedOutChoiceOpensOnWhosWatching() {
        compose.openAndChooseTheFirstProfile()
        openSharedScreen()
        goStraight()
        compose.waitUntil(TIMEOUT) { FINGERPRINT.containsMatchIn(kept()) }
        val chosen = checkNotNull(app.signIns.active.value)
        app.signInToServer()
        chosen.signOut()

        reopen()
        compose.waitForWhosWatching()
    }

    // Shared screen is one choice for the whole TV. On another profile, the one it goes straight to shows checked below,
    // by name, and choosing it changes nothing; Go straight to the profile in use moves the choice here, and that row
    // goes.
    @Test
    fun goStraightOnAnotherProfileMovesTheChoiceHere() {
        val mayas = goStraightThenSwitchToSam()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocusedName(STRAIGHT)
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription(ASK)).assertIsNotSelected()
        compose.onNode(hasContentDescription(STRAIGHT_TO_SAM)).assertIsNotSelected()
        compose.assertFocusedInsideTheSafeArea(STRAIGHT)
        compose.assertRingAroundControl()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(STRAIGHT, compose.focusedName())
        assertTrue(mayas in kept())

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(STRAIGHT_TO_SAM, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription(STRAIGHT)).assertDoesNotExist()
        compose.onNode(hasContentDescription("Shared screen, Straight to Sam")).assertExists()
        val account = checkNotNull(app.signIns.active.value)
        compose.waitUntil(TIMEOUT) { fingerprintOf(account, SAM) in kept() }
        assertFalse(mayas in kept())
    }

    // Ask who's watching on another profile clears the choice for the whole TV.
    @Test
    fun askWhosWatchingOnAnotherProfileClearsTheChoice() {
        val mayas = goStraightThenSwitchToSam()
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(ASK, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription("Shared screen, $ASK")).assertExists()
        compose.onNode(hasContentDescription(STRAIGHT)).assertDoesNotExist()
        compose.waitUntil(TIMEOUT) { mayas !in kept() }
    }

    // The account of the profile the TV goes straight to is signed out from another's: Shared screen falls back to Ask
    // who's watching.
    @Test
    fun aSignedOutChoiceShowsAskWhosWatching() {
        compose.openAndChooseTheFirstProfile()
        openSharedScreen()
        goStraight()
        val first = checkNotNull(app.signIns.active.value)
        compose.waitUntil(TIMEOUT) { fingerprintOf(first) in kept() }
        backToHomesRow()
        app.jellyscale.profiles.has("credential-2", LEO to "Leo", SAM to "Sam")
        app.signInToServer()
        openWhosWatchingFromHomesRow()
        compose.waitForWhosWatching()
        compose.waitUntil(TIMEOUT) { compose.hasDisc("Leo") }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { app.signIns.active.value.let { it != null && it !== first } }
        compose.waitForFocus("Play")
        first.signOut()

        compose.press(KEYCODE_DPAD_LEFT)
        openSettingsAfresh()
        compose.waitForFocusedName("Shared screen, $ASK")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ASK, compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription(STRAIGHT)).assertDoesNotExist()
    }

    // About names the server's jellyscale release, from its identity answer, asked only once About is visited, and
    // without the invisible marks that could turn the words around it.
    @Test
    fun aboutNamesTheServersRelease() {
        app.jellyscale.servesIdentity = true
        app.jellyscale.release = "\u202E1.0.0\u2066"
        compose.openAndChooseTheFirstProfile()
        openSharedScreen()
        assertEquals(0, app.jellyscale.requests.count { it.path == "/api" && it.authorization != null })
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }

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

    // From the menu's Home row, Settings opened afresh on its first section, then Down past Playback and Sound to Shared
    // screen.
    private fun openSettingsAfresh() {
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Languages, "))
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
    }

    // From the Shared screen section: the TV goes straight to the profile in use.
    private fun goStraight() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(STRAIGHT, compose.focusedName())
    }

    // From a Shared screen choice: the sections, the menu, then Home's row.
    private fun backToHomesRow() {
        repeat(3) { compose.press(KEYCODE_BACK) }
        assertEquals("Home", compose.focusedName())
    }

    private fun openWhosWatchingFromHomesRow() {
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Maya", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // The TV set to go straight to Maya, then Sam chosen, with Settings open again on Shared screen. Answers the
    // fingerprint Maya is kept by.
    private fun goStraightThenSwitchToSam(): String {
        compose.openAndChooseTheFirstProfile()
        openSharedScreen()
        goStraight()
        val mayas = fingerprintOf(checkNotNull(app.signIns.active.value), MAYA)
        compose.waitUntil(TIMEOUT) { mayas in kept() }
        backToHomesRow()
        openWhosWatchingFromHomesRow()
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        openSettingsAfresh()
        assertEquals("Shared screen, Straight to another profile", compose.focusedName())
        return mayas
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
        const val ASK = "Ask who’s watching"
        const val STRAIGHT = "Go straight to Maya"
        const val STRAIGHT_TO_SAM = "Go straight to Sam"
        const val HERE = "Straight to Maya"
        const val HELP = "Ask who’s watching keeps each profile’s history hidden until someone chooses. Going straight " +
            "shows that profile’s history at once, to anyone looking."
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
        compose.goToSort()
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
        again.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Sort: Newest added")
        again.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST.first())

        // Shows keeps its own order.
        again.press(KEYCODE_DPAD_LEFT)
        again.press(KEYCODE_DPAD_DOWN)
        again.press(KEYCODE_DPAD_CENTER)
        again.press(KEYCODE_DPAD_UP)
        again.press(KEYCODE_DPAD_RIGHT)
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
