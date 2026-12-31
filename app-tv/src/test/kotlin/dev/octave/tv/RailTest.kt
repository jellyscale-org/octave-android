package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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

// The side menu down the TV's left edge, with a remote: every row reached and chosen, Back from each screen, the
// current screen marked, and the menu opening, with the screen moved aside, while it has focus.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class RailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Up and Down run along the menu, stop at its ends and only move focus; Select on each screen's row opens it with
    // focus moved into it and the row marked current.
    @Test
    fun everyRowIsReachedAndChosenWithTheRemote() {
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.card("Home").assertIsSelected()
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Search")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Search")
        compose.press(KEYCODE_DPAD_DOWN)

        // Moving along the menu only moves focus: Home stays current until Select.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.card("Home").assertIsSelected()
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertExists()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Bumper Cars")
        compose.card("Films").assertIsSelected()
        compose.card("Home").assertIsNotSelected()
        compose.press(KEYCODE_DPAD_LEFT)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Atlas of Small Things")
        compose.card("Shows").assertIsSelected()
        compose.press(KEYCODE_DPAD_LEFT)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Settings")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Settings")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Settings") and isHeading()).assertExists()
        compose.card("Settings").assertIsSelected()
        compose.card("Shows").assertIsNotSelected()
        assertFalse("focus stayed on the menu", compose.focusedName() == "Settings")
    }

    // Select on the row of the screen already showing moves focus back into it where the viewer left it.
    @Test
    fun selectOnTheCurrentRowReturnsToTheScreen() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Grandad’s 80th")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Grandad’s 80th")
    }

    // Right from the menu returns to what the screen had focused, wherever focus is along the menu.
    @Test
    fun rightFromAnyRowReturnsToTheScreen() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Grandad’s 80th")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Settings")

        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("Grandad’s 80th")
    }

    // From Films' or Shows' content, Back goes to the menu with the grid where it was; Back again opens Home with
    // focus on Home's row; and once more leaves Octave. Right from Home's row returns to Home's own place.
    @Test
    fun backFromFilmsGoesToTheMenuThenHomeThenLeaves() = assertBackChain(::openFilmsOnASecondRow, "Films")

    @Test
    fun backFromShowsGoesToTheMenuThenHomeThenLeaves() = assertBackChain(::openShowsOnASecondRow, "Shows")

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
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertExists()
        assertFalse(compose.activity.isFinishing)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Play")

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // On a title page, the closed side menu draws nothing on screen, Left still opens it without icons flashing ahead
    // of the drawer, Right returns focus to where it was, and Back leaves the page.
    @Test
    fun onATitlesPageTheClosedMenuDrawsNothingAndStillOpensAndCloses() {
        compose.openNineWintersNorth()
        compose.settledShades()
        val closedPixels = compose.screen()
        val menuArea = Rect(20f, 324f, 92f, 660f)
        val closedBefore = copyPixels(closedPixels, menuArea)
        // Where the closed Search/Home/Films/Shows icons would sit, no icon pixels are drawn: each row matches the
        // column just right of the closed rail (x = 96..108) rather than showing bright icon strokes or circle fills.
        listOf(360, 448, 536, 624).forEach { row ->
            val iconRow = (20 until 92).map { closedPixels.getPixel(it, row) }
            val beside = closedPixels.getPixel(100, row)
            val lit = iconRow.count { pixel ->
                kotlin.math.abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(beside)) > 16 ||
                    kotlin.math.abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(beside)) > 16 ||
                    kotlin.math.abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(beside)) > 16
            }
            assertTrue("expected no closed menu icon pixels at y=$row, found $lit", lit == 0)
        }

        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.mainClock.advanceTimeBy(SETTLE)
        val openPixels = compose.screen()
        val openAfter = copyPixels(openPixels, menuArea)
        assertTrue("the menu did not draw when opened", closedBefore != openAfter)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, "))
        assertEquals(closedBefore, copyPixels(compose.screen(), menuArea))

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
    }

    private fun copyPixels(bitmap: android.graphics.Bitmap, area: Rect): List<Int> =
        (area.top.toInt() until area.bottom.toInt()).flatMap { y ->
            (area.left.toInt() until area.right.toInt()).map { x -> bitmap.getPixel(x, y) }
        }

    // A title's page shows the menu with the screen it was opened from current. Back from the menu closes the page,
    // back to the card that opened it, and stays in Octave.
    @Test
    fun backFromTheMenuOnATitlesPageClosesThePage() {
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

    // Choosing a screen on the menu from a title's page closes the page and opens that screen, focus in it.
    @Test
    fun choosingAScreenFromATitlesPageOpensIt() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Atlas of Small Things")
        compose.card("Shows").assertIsSelected()
        compose.onNode(hasText("Nine Winters North") and isHeading()).assertDoesNotExist()
    }

    // Settings is current on the menu while it shows. Back from its sections opens the menu on Settings, and Back
    // there opens Home on Home's row.
    @Test
    fun backFromSettingsGoesToTheMenuThenHome() {
        compose.openFilms()
        compose.openSettings()
        compose.card("Settings").assertIsSelected()
        listOf("Home", "Films", "Shows").forEach { compose.card(it).assertIsNotSelected() }

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Settings")
        compose.onNode(hasText("Settings") and isHeading()).assertExists()

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")
        compose.card("Home").assertIsSelected()
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertExists()
        assertFalse(compose.activity.isFinishing)
    }

    // Choosing the screen Settings lies over closes Settings and returns to that screen where the viewer left it.
    @Test
    fun choosingTheScreenUnderSettingsReturnsToIt() {
        compose.openFilms()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Grandad’s 80th")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Settings") and isHeading()).assertExists()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Films")

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Grandad’s 80th")
        compose.onNode(hasText("Settings") and isHeading()).assertDoesNotExist()
    }

    // Right and Back pressed together on the menu: Right enters the grid, and Back, judged where focus landed, returns
    // to the menu on the same screen rather than opening Home.
    @Test
    fun quickRightThenBackReturnsToTheSameRow() {
        compose.openShows()
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Shows")

        compose.pressTogether(KEYCODE_DPAD_RIGHT, KEYCODE_BACK)

        compose.assertFocused("Shows")
        compose.card("Shows").assertIsSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Atlas of Small Things")
    }

    // Focus entering the menu opens it, every row as wide as the open menu, and moves the screen aside; moving along
    // it moves nothing more; focus leaving closes it and the screen comes back.
    @Test
    fun theMenuOpensWhileItHasFocusAndMovesTheScreenAside() {
        val closedRow = compose.card("Films").fetchSemanticsNode().boundsInRoot
        val closedTitle = leadTitle()

        compose.press(KEYCODE_DPAD_LEFT)
        compose.mainClock.advanceTimeBy(SETTLE)

        val openRow = compose.card("Films").fetchSemanticsNode().boundsInRoot
        assertEquals("closed, a row is a round button", closedRow.height, closedRow.width, 1f)
        assertTrue("open, the row is $openRow", openRow.width > closedRow.width * 3)
        compose.screen().assertWords(nameOf(openRow))
        assertEquals("the screen moved by", PUSH, leadTitle().left - closedTitle.left, 1f)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 2)

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(SETTLE)

        assertEquals(closedRow, compose.card("Films").fetchSemanticsNode().boundsInRoot)
        assertEquals(closedTitle, leadTitle())
    }

    // The screen slides aside over about a fifth of a second; with reduced motion it is aside at once.
    @Test
    fun theScreenSlidesAside() {
        val moved = movedFramesAfterLeft()
        assertTrue("the screen moved $moved", moved.first() in 1f..PUSH - 1f)
        assertEquals(PUSH, moved.last(), 1f)
        assertTrue("the slide took ${moved.size} frames", moved.size in SLIDE_FRAMES)
    }

    @Test
    fun withReducedMotionTheScreenIsAsideAtOnce() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.openWithRemote(compose.activityRule.scenario)

        val moved = movedFramesAfterLeft()
        assertEquals(PUSH, moved.first(), 1f)
    }

    // Left from Play: how far the screen has moved in each frame, from the first that moves it until it rests.
    private fun movedFramesAfterLeft(): List<Float> {
        compose.waitForIdle()
        val start = leadTitle().left
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_LEFT))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_LEFT))
        }
        val moved = mutableListOf<Float>()
        repeat(MOST_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            val now = leadTitle().left - start
            if (now > 0f && moved.lastOrNull() != now) moved += now
        }
        compose.mainClock.autoAdvance = true
        return moved
    }

    private fun leadTitle(): Rect =
        compose.onNode(hasText("The Long Quiet") and isHeading()).fetchSemanticsNode().boundsInRoot

    // Where an open row's name is drawn: past its icon, to the row's end.
    private fun nameOf(row: Rect) = Rect(row.left + ROW_NAME_START, row.top, row.right, row.bottom)

    private companion object {
        // Longer than the slide.
        const val SETTLE = 500L

        // How far the screen moves aside, in canvas pixels.
        const val PUSH = 248f

        // Past the icon and the gap before the name, in canvas pixels.
        const val ROW_NAME_START = 72f

        // Far more frames than the slide takes, and the frames a slide of about 200 ms is drawn in.
        const val MOST_FRAMES = 40
        val SLIDE_FRAMES = 8..16
    }
}

// While a screen's titles load, focus is on the place of what will take it, and the menu is a press away.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class RailWhileLoadingTest {
    private val server = SlowListsFixture()

    @get:Rule(order = 0)
    val octave = OctaveTestRule { server.install() }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @After
    fun answer() = server.answer.countDown()

    // Once Home's titles arrive, focus goes to its Play where the viewer waited on Play's place, and stays in the menu
    // where they went there.
    @Test
    fun homeTakesFocusOnceLoadedWhereTheViewerWaited() {
        compose.waitForFocus("Play, Loading")

        server.answer.countDown()

        compose.waitForFocus("Play")
    }

    @Test
    fun homeLeavesFocusWhereTheViewerMovedItWhileLoading() {
        compose.waitForFocus("Play, Loading")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")
        compose.press(KEYCODE_DPAD_DOWN)

        server.answer.countDown()

        compose.waitForLead("The Quiet Coast")
        compose.assertFocused("Films")
    }

    // Select on a screen still loading goes to its first card's place, and Right returns there from the menu; once its
    // titles come, focus is on the card.
    @Test
    fun aChosenScreenTakesFocusOnceItsTitlesCome() {
        compose.waitForFocus("Play, Loading")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Loading")
        compose.card("Films").assertIsSelected()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Films")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Loading")

        server.answer.countDown()

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Loading") == false }
        assertTrue(compose.focusedName(), compose.focusedName().contains(", "))
    }
}
