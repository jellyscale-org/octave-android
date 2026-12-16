package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        compose.onNode(hasContentDescription("Shared screen, $STRAIGHT")).assertExists()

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

    // From the rail beside Settings, the account button opens its menu in Settings' place, and its Settings opens the
    // page afresh.
    @Test
    fun theAccountMenuTakesSettingsPlaceFromTheRail() {
        compose.openAsTheAccount()
        openSharedScreen()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Settings", compose.focusedName())
        compose.onNode(hasText(HELP)).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Playback, Skip by 10 seconds", compose.focusedName())
    }

    // About names the server's jellyscale release, from its identity answer.
    @Test
    fun aboutNamesTheServersRelease() {
        app.jellyscale.servesIdentity = true
        compose.openAsTheAccount()
        openSharedScreen()
        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("About, Octave 0.1.0", compose.focusedName())
        compose.waitUntil(TIMEOUT) { compose.hasWords("jellyscale 1.0.0") }
        compose.onNode(hasText("v1")).assertIsDisplayed()
    }

    // From Home: the account menu, Settings, then Down to Shared screen.
    private fun openSharedScreen() {
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Settings", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Playback, Skip by 10 seconds", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Shared screen, $ASK", compose.focusedName())
    }

    // Octave closed and opened again, with nothing of the first activity kept.
    private fun reopen() {
        compose.activityRule.scenario.close()
        val again = ActivityScenario.launch(MainActivity::class.java).also { reopened = it }
        compose.waitUntil(TIMEOUT) { opened(again) }
        compose.waitForIdle()
    }

    private var reopened: ActivityScenario<MainActivity>? = null

    @After
    fun closeReopened() {
        reopened?.close()
    }

    private companion object {
        const val ASK = "Ask each time"
        const val STRAIGHT = "Go straight to this account"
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
        again.press(KEYCODE_DPAD_RIGHT)
        again.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Sort: Newest added")
        again.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST.first())

        // Shows keeps its own order.
        again.press(KEYCODE_DPAD_LEFT)
        again.press(KEYCODE_DPAD_DOWN)
        again.press(KEYCODE_DPAD_CENTER)
        again.press(KEYCODE_DPAD_RIGHT)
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
