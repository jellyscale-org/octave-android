package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.TimeUnit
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

// The rail on screens that aren't ready: kept on a list that failed, with Try again focused; kept on one that fails in
// place; and on a title's page while it loads, focus on Play's place.

private fun AndroidComposeTestRule<*, *>.railShown(): Boolean =
    RAIL_BUTTONS.any { onAllNodes(control(it)).fetchSemanticsNodes().isNotEmpty() }

// Home's titles can't load: the error stands in the content area, and the rail stays, its Home button current, so Left
// reaches it; Back from the rail leaves Octave, as on any rail screen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = RefusesListsApp::class)
class HomeRefusedRailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun leftReachesTheRail() {
        compose.waitForFocus("Try again")
        assertTrue("the rail is hidden on a failed list", compose.railShown())

        compose.press(KEYCODE_DPAD_LEFT)

        compose.assertFocused("Home")
    }

    @Test
    fun backFromTheRailLeaves() {
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")

        compose.press(KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }
}

// Shows' titles can't load: the rail stays, Try again keeps focus, and Back steps onto the rail and then opens Home on
// its button, as any rail screen's Back does.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = RefusesShowsApp::class)
class ShowsRefusedRailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    private fun openShows() {
        compose.waitForFocus("The Quiet Coast")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Try again")
    }

    @Test
    fun theRailStays() {
        openShows()

        assertTrue("the rail is hidden on a failed list", compose.railShown())
    }

    @Test
    fun backStepsOntoTheRailAndThenHome() {
        openShows()

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Shows")

        compose.press(KEYCODE_BACK)

        compose.waitForFocus("Home")
        compose.card("Home").assertIsSelected()
        assertFalse(compose.activity.isFinishing)
    }
}

// One row of Home failing is an error in place: the rail stays.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ContinueWatchingFailsApp::class)
class RowFailedRailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theRailStays() {
        compose.waitForFocus("The Quiet Coast")
        // Up from the working row reaches the failed row's Try again.
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Try again")

        assertTrue("the rail is hidden on an error in place", compose.railShown())
    }
}

// A title gone from the server: its page is a whole-screen error, with no rail, and Back returns to the card.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TitleGoneApp::class)
class TitleGoneRailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theRailIsHiddenAndBackReturnsToTheCard() {
        compose.waitForFocus("The Quiet Coast")
        compose.press(KEYCODE_DPAD_CENTER)
        // The card has gone while the page still waits for the server, whose rail is drawn; the error is the screen
        // without a rail, with Back focused.
        compose.waitForFocus("Back")
        assertFalse("the rail shows on a whole-screen error", compose.railShown())

        compose.press(KEYCODE_BACK)

        compose.waitForFocus("The Quiet Coast")
        assertTrue(compose.railShown())
    }
}

// While a title's page waits for the server, Play's place has focus and does nothing; Left reaches the rail and
// Right returns; once the page fills in, Play has focus, in the place its place held.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SlowTitleApp::class)
class TitleLoadingRailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SlowTitleApp>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = app.answerTitle.countDown()

    @Test
    fun playsPlaceHasFocusUntilThePageFillsIn() {
        compose.waitForFocus("The Quiet Coast")
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue("the server was asked", app.titleAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.waitForFocus(PLAY_LOADING)
        val place = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith(PLAY_LOADING))
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertTrue(compose.focusedName().startsWith(PLAY_LOADING))

        app.answerTitle.countDown()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Play, 1 hour") == true }
        // Play's room for its ring grows with its width, a pixel or two past the place's.
        assertEquals("Play moved sideways as the page filled in", place.left, compose.focusedBounds().left, RING_ROOM_GROWTH)
        assertEquals("Play moved up or down as the page filled in", place.top, compose.focusedBounds().top, 1f)
    }

    private companion object {
        const val PLAY_LOADING = "Play, Loading"
        const val RING_ROOM_GROWTH = 3f
    }
}
