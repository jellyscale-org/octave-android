package dev.octave.tv

import android.graphics.Bitmap
import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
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

// The rail down the TV's left edge, with a remote: every button reached and chosen, Back from each screen, the
// current screen marked, and the focused button's name beside it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class RailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Up and Down run along the rail, stop at its ends and only move focus; Select on each button opens its screen with
    // focus staying on the button, now marked current, and Right enters the screen.
    @Test
    fun everyButtonIsReachedAndChosenWithTheRemote() {
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.card("Home").assertIsSelected()
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Home")

        // Moving along the rail only moves focus: Home stays current until Select.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.card("Home").assertIsSelected()
        compose.onNode(hasText("Saltmarsh Radio") and isHeading()).assertExists()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Films")
        compose.card("Films").assertIsSelected()
        compose.card("Home").assertIsNotSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Bumper Cars")
        compose.press(KEYCODE_DPAD_LEFT)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Shows")
        compose.card("Shows").assertIsSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Atlas of Small Things")
        compose.press(KEYCODE_DPAD_LEFT)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Account")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Account")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Settings") and isHeading()).assertExists()
    }

    // Right from the rail returns to what the screen had focused, wherever focus is along the rail.
    @Test
    fun rightFromAnyButtonReturnsToTheScreen() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Glasshouse")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Account")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Glasshouse")
    }

    // From Films' or Shows' content, Back goes to the rail with the grid where it was; Back again opens Home with
    // focus on Home's button; and once more leaves Octave. Right from Home's button returns to Home's own place.
    @Test
    fun backFromFilmsGoesToTheRailThenHomeThenLeaves() = assertBackChain(::openFilmsOnASecondRow, "Films")

    @Test
    fun backFromShowsGoesToTheRailThenHomeThenLeaves() = assertBackChain(::openShowsOnASecondRow, "Shows")

    private fun openFilmsOnASecondRow() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
    }

    private fun openShowsOnASecondRow() {
        compose.openShows()
        compose.press(KEYCODE_DPAD_DOWN)
    }

    private fun assertBackChain(open: () -> Unit, screen: String) {
        open()
        val card = compose.focusedName()
        val place = compose.focusedBounds()

        compose.press(KEYCODE_BACK)
        compose.assertFocused(screen)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(card, compose.focusedName())
        assertEquals(place, compose.focusedBounds())

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")
        compose.card("Home").assertIsSelected()
        compose.onNode(hasText("Saltmarsh Radio") and isHeading()).assertExists()
        assertFalse(compose.activity.isFinishing)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Resume")

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // A title's page shows the rail with the screen it was opened from current. Back from the rail closes the page,
    // back to the card that opened it, and stays in Octave.
    @Test
    fun backFromTheRailOnATitlesPageClosesThePage() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("The Cartographer’s Daughter") and isHeading()).assertExists()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.card("Films").assertIsSelected()

        compose.press(KEYCODE_BACK)

        compose.onNode(hasText("The Cartographer’s Daughter") and isHeading()).assertDoesNotExist()
        compose.assertFocused("The Cartographer’s Daughter")
        assertFalse(compose.activity.isFinishing)
    }

    // Choosing a screen on the rail from a title's page closes the page and opens that screen, focus staying on its
    // button.
    @Test
    fun choosingAScreenFromATitlesPageOpensIt() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Shows")
        compose.card("Shows").assertIsSelected()
        compose.onNode(hasText("Nine Winters North") and isHeading()).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Atlas of Small Things")
    }

    // Settings, opened from the account button, leaves no screen's button current; closed, Home is current again.
    @Test
    fun settingsLeavesNoButtonCurrent() {
        compose.openSettings()

        listOf("Home", "Films", "Shows").forEach { compose.card(it).assertIsNotSelected() }
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Account")
        compose.card("Home").assertIsSelected()
    }

    // Right and Back pressed together on the rail: Right enters the grid, and Back, judged where focus landed, returns
    // to the rail on the same screen rather than opening Home.
    @Test
    fun quickRightThenBackReturnsToTheSameButton() {
        compose.openShows()
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Shows")

        compose.pressTogether(KEYCODE_DPAD_RIGHT, KEYCODE_BACK)

        compose.assertFocused("Shows")
        compose.card("Shows").assertIsSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Atlas of Small Things")
    }

    // Only the focused button shows its name, in a pill to its right, level with it; nothing on the screen moves
    // for it, and it goes once focus leaves the rail.
    @Test
    fun onlyTheFocusedButtonShowsItsNameAndNothingMoves() {
        compose.press(KEYCODE_DPAD_LEFT)
        assertNameBeside("Home")

        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 3)
        assertNameBeside("Account")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Resume")
        assertEquals(0, names().size)
    }

    // The name fades in over the focus time; with reduced motion it shows at once.
    @Test
    fun theNameFadesIn() {
        val (early, name) = nameFramesAfterLeft()
        early.assertNoWords(name)
        compose.screen().assertWords(name)
    }

    @Test
    fun withReducedMotionTheNameShowsAtOnce() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.openWithRemote(compose.activityRule.scenario)

        val (early, name) = nameFramesAfterLeft()
        early.assertWords(name)
    }

    // Left from Resume: the screen in the first frame that draws the name, and where the name rests once settled.
    private fun nameFramesAfterLeft(): Pair<Bitmap, Rect> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_LEFT))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_LEFT))
        }
        var frames = 0
        while (names().isEmpty() && frames < MOST_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            frames++
        }
        val early = compose.onRoot().captureToImage().asAndroidBitmap()
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(SETTLE)
        return early to names().single()
    }

    private fun names(): List<Rect> =
        compose.onAllNodes(hasTestTag(RAIL_NAME_TAG), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }

    private fun assertNameBeside(button: String) {
        compose.assertFocused(button)
        compose.mainClock.advanceTimeBy(SETTLE)
        val name = names().single()
        val shape = compose.card(button).fetchSemanticsNode().boundsInRoot
        assertTrue("the name at $name is not right of $shape", name.left > shape.right)
        assertEquals("the name at $name is not level with $shape", shape.center.y, name.center.y, 1f)
        compose.screen().assertWords(name)
    }

    private companion object {
        // Longer than any fade.
        const val SETTLE = 500L

        // Far more frames than the rail takes to show a name.
        const val MOST_FRAMES = 30
    }
}

// While a screen's titles load, focus rests on the rail's current button, so the viewer can always leave.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SlowListsApp::class)
class RailWhileLoadingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = ApplicationProvider.getApplicationContext<SlowListsApp>().answer.countDown()

    // Once Home's titles arrive, focus moves into Home only if the viewer is still on Home's button.
    @Test
    fun homeTakesFocusOnceLoadedWhereTheViewerWaited() {
        compose.waitForFocus("Home")

        ApplicationProvider.getApplicationContext<SlowListsApp>().answer.countDown()

        compose.waitForFocus("The Quiet Coast")
    }

    @Test
    fun homeLeavesFocusWhereTheViewerMovedItWhileLoading() {
        compose.waitForFocus("Home")
        compose.press(KEYCODE_DPAD_DOWN)

        ApplicationProvider.getApplicationContext<SlowListsApp>().answer.countDown()

        compose.waitForCard("The Quiet Coast")
        compose.assertFocused("Films")
    }

    @Test
    fun focusRestsOnTheCurrentButtonWhileTitlesLoad() {
        compose.waitForFocus("Home")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Films")
        compose.card("Films").assertIsSelected()
        // Right finds nothing to take focus yet, and stays.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Films")
    }
}
