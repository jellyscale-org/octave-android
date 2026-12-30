package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Focus around a list that failed or has nothing in it: the menu always reaches Try again, and a list's answer never
// takes focus from where the viewer has gone.

private const val TRY_AGAIN = "Try again"
private const val PLAYBACK = "Playback"

// Whether focus leaves `name` within a second: an answer that would take it does so well within that.
private fun AndroidComposeTestRule<*, *>.focusLeaves(name: String) =
    runCatching { waitUntil(1_000) { focusedNameOrNull()?.startsWith(name) != true } }.isSuccess

// From the menu's Home row: Settings, at the menu's foot.
private fun AndroidComposeTestRule<*, MainActivity>.openSettingsFromHomesRow() {
    repeat(3) { press(KEYCODE_DPAD_DOWN) }
    assertFocused("Settings")
    press(KEYCODE_DPAD_CENTER)
    waitForFocus(PLAYBACK)
}

// Home's list refused: Right, Select on Home's row, and Home's row after Settings all return to Try again.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class FailedHomeFocusTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { RefusesListsFixture().install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun rightFromTheMenuReturnsToTryAgain() {
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus(TRY_AGAIN)
    }

    @Test
    fun rightAfterBackReturnsToTryAgain() {
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus(TRY_AGAIN)
    }

    @Test
    fun selectOnHomesRowReturnsToTryAgain() {
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_DPAD_LEFT)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(TRY_AGAIN)
    }

    @Test
    fun homeChosenBesideSettingsReturnsToTryAgain() {
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.openSettingsFromHomesRow()
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_UP) }
        compose.assertFocused("Home")

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(TRY_AGAIN)
    }

    @Test
    fun rightAfterBackFromSettingsReturnsToTryAgain() {
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.openSettingsFromHomesRow()
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Settings")
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("Home")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus(TRY_AGAIN)
    }
}

// Shows' list refused: Back from Try again opens the menu on Shows, and Right or Select there returns to Try again.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class FailedShowsFocusTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::refusesShowsLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    private fun backFromTryAgain() {
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Shows")
    }

    @Test
    fun rightReturnsToTryAgain() {
        backFromTryAgain()

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.waitForFocus(TRY_AGAIN)
    }

    @Test
    fun selectReturnsToTryAgain() {
        backFromTryAgain()

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(TRY_AGAIN)
    }
}

// Home's list refused, Films' answered: Back from Films opens Home with focus on Home's row, as from any screen, and
// Home's Try again, once it brings Home, moves focus to its lead.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class BackToAFailedHomeTest {
    private val app = RefusesHomeFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // From Try again to Films, into its titles, and Back twice: onto Films' row, then to Home.
    private fun backFromFilms() {
        compose.waitForFocus(TRY_AGAIN)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Films") == false }
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Films")
        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { compose.hasWords("The server couldn’t do that") }
    }

    @Test
    fun focusStaysOnHomesRow() {
        backFromFilms()

        assertFalse("Home's Try again took focus from its row", compose.focusLeaves("Home"))
    }

    @Test
    fun tryAgainThatBringsHomeFocusesItsLead() {
        backFromFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus(TRY_AGAIN)
        app.answering = true

        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForLead("The Quiet Coast")
        compose.waitForFocus("Play")
    }
}

// Lists that answer late: their answer leaves focus on the row the viewer moved to, and in Settings.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class LateListFocusTest {
    private val app = HeldListsFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { app.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = app.answer.countDown()

    // From the place of a loading Home's Play to Home's row.
    private fun goToTheMenu() {
        compose.waitForFocus("Play, Loading")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")
    }

    @Test
    fun aRefusalLeavesFocusOnTheRowTheViewerMovedTo() {
        goToTheMenu()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Loading")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Shows")

        app.answer.countDown()
        compose.waitUntil(TIMEOUT) { compose.hasWords("The server couldn’t do that") }

        assertFalse("Films' Try again took focus from Shows' row", compose.focusLeaves("Shows"))
    }

    @Test
    fun aRefusalLeavesFocusInSettings() {
        goToTheMenu()
        compose.openSettingsFromHomesRow()

        app.answer.countDown()
        compose.waitUntil(TIMEOUT) { app.served }

        assertFalse("Home's Try again took focus from Settings", compose.focusLeaves(PLAYBACK))
    }

    @Test
    fun anEmptyAnswerLeavesFocusInSettings() {
        goToTheMenu()
        compose.openSettingsFromHomesRow()
        app.empty = true

        app.answer.countDown()
        compose.waitUntil(TIMEOUT) { app.served }

        assertFalse("Home with nothing in it took focus from Settings", compose.focusLeaves(PLAYBACK))
    }
}
