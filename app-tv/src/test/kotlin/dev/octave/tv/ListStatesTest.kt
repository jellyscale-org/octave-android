package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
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

private const val LOADING = "Loading…"

// The wait that keeps a quick answer from flashing placeholders, in frames of 16 ms: its 500 ms end on the 32nd.
private const val PATIENCE_MS = 500L
private const val PATIENCE_FRAMES = 32
private const val A_FRAME_EITHER_WAY = 1

// Home's lead, the newest film, and Recently added's first poster after it.
private const val LEAD = "The Quiet Coast"
private const val FIRST_POSTER = "The Harbour"

// The sample's lead.
private const val SAMPLE_LEAD = "The Long Quiet"

// Where the rail leaves the content, and the first row's heading's width, in the pixels a screen's bounds are read in:
// 120 and 220 canvas pixels.
private const val SAFE_EDGE = 120f
private const val HEADING_WIDTH = 220f
private const val MENU_PUSH = 248f

// Longer than the menu takes to close: the screen slides back over a fifth of a second.
private const val MENU_CLOSES_MS = 500L

// The words' column on Home's lead, where its title is drawn: inside the safe area's edge, from above its top.
private val LEAD_WORDS = Rect(96f, 100f, 860f, 1000f)

// How far a title's ink starts above its cap line, at the default text size: the tallest ascender.
private const val INK_ABOVE_CAP = 12f

// The lead's words, as the viewer sees them: its title's block while the lead loads, and its ink once it has come.
private fun Bitmap.firstDrawnRow(area: Rect, drawn: (Int, Int, Int) -> Boolean): Int {
    val left = area.left.roundToInt().coerceAtLeast(0)
    val right = area.right.roundToInt().coerceAtMost(width)
    for (line in area.top.roundToInt().coerceAtLeast(0) until area.bottom.roundToInt().coerceAtMost(height)) {
        for (column in left until right) {
            val pixel = getPixel(column, line)
            if (drawn((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF)) return line
        }
    }
    return -1
}

// A placeholder's fill, a little above the ground's own tone.
private fun isBlock(red: Int, green: Int, blue: Int): Boolean =
    abs(red - 29) <= 3 && abs(green - 29) <= 3 && abs(blue - 29) <= 3

// Words' ink, far brighter than any picture behind the lead's words.
private fun isInk(red: Int, green: Int, blue: Int): Boolean = red > 150 && green > 150 && blue > 150

// Frames drawn until a change made off the test's clock reaches the screen: the clock is held still, so nothing is
// drawn unless the test draws it. The server answers on a thread of its own, so each frame gives it a moment to.
private const val FRAMES = 200
private const val ANSWER_MOMENT_MS = 10L

private fun AndroidComposeTestRule<*, *>.drawsUntil(what: () -> Boolean): Boolean {
    repeat(FRAMES) {
        if (what()) return true
        Thread.sleep(ANSWER_MOMENT_MS)
        mainClock.advanceTimeByFrame()
    }
    return what()
}

private fun AndroidComposeTestRule<*, *>.isLoading() =
    onAllNodes(hasContentDescription(LOADING)).fetchSemanticsNodes().isNotEmpty()

// The frame the blocks come on, counted from a fresh opening: the wait's own length, as a viewer spends it.
private fun AndroidComposeTestRule<*, *>.framesUntilBlocks(): Int {
    repeat(FRAMES) { frame ->
        if (isLoading()) return frame
        mainClock.advanceTimeByFrame()
    }
    return FRAMES
}

// Where the first block tagged `tag` stands, in the screen's own place.
private fun AndroidComposeTestRule<*, *>.block(tag: String): Rect =
    onAllNodes(hasTestTag(tag), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .first()
        .boundsInRoot

// Films' grid is drawn: its first poster, the film that leads Home.
private fun AndroidComposeTestRule<*, *>.cards() =
    onAllNodes(control(LEAD)).fetchSemanticsNodes().isNotEmpty()

// Answers the lists held by the app this test opened with.
private fun AndroidComposeTestRule<*, *>.answerTheLists() {
    ApplicationProvider.getApplicationContext<SlowLeadListsApp>().answerLists.countDown()
}

// Where the first poster stands once the menu has closed. Home takes focus from the menu as soon as its rows have come,
// before its lead has been drawn, and the menu closes over frames of the test's clock; how many of those pass before
// the lead is drawn depends on how long the lead's page took in real time, so the poster is read after they all have.
private fun AndroidComposeTestRule<*, *>.firstPosterWithMenuClosed(): Rect {
    mainClock.advanceTimeBy(MENU_CLOSES_MS)
    return card(FIRST_POSTER).fetchSemanticsNode().boundsInRoot
}

// A block drawn while the menu is open, where it stands once the menu has closed and the screen has come back.
private fun Rect.withMenuClosed(): Rect = translate(-MENU_PUSH, 0f)

// Asserts a block and what arrives in its place stand in the same place: its start, its top and its width.
private fun assertStandsWhereItWas(stood: Rect, arrived: Rect, what: String) {
    assertEquals("$what's left", stood.left, arrived.left, 0.5f)
    assertEquals("$what's top", stood.top, arrived.top, 0.5f)
    assertEquals("$what's width", stood.width, arrived.width, 0.5f)
}

// Home while its rows load: placeholders wait half a second, an answer inside that wait never flashes them, the first
// poster arrives where its block stood, and the lead's words stand in the shapes they will take.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SlowLeadListsApp::class)
class HomeLoadingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SlowLeadListsApp>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        assertTrue("the lists were asked", app.listsAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        // A fresh opening with the clock held still, so the wait for placeholders is the test's to spend: a frame
        // composes it and puts focus on the rail's current button.
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.recreate()
        compose.mainClock.advanceTimeByFrame()
    }

    // Nothing stands in for the lead and its rows for half a second, and the blocks come as it ends.
    @Test
    fun theBlocksWaitHalfASecond() {
        val frames = compose.framesUntilBlocks()

        assertTrue("the blocks came on frame $frames, not half a second in", frames >= PATIENCE_FRAMES - A_FRAME_EITHER_WAY)
        assertTrue("the blocks came on frame $frames, not later", frames <= PATIENCE_FRAMES + A_FRAME_EITHER_WAY)
    }

    // An answer inside the wait shows the titles themselves, and the blocks never come, not even once the wait has
    // passed: the wait ends with the blocks that were waiting.
    @Test
    fun anAnswerInsideTheWaitNeverFlashesBlocks() {
        repeat(PATIENCE_FRAMES / 4) { compose.mainClock.advanceTimeByFrame() }
        assertFalse(compose.isLoading())

        compose.answerTheLists()
        assertTrue("the lead is drawn", compose.drawsUntil { compose.hasWords(LEAD) })
        assertFalse(compose.isLoading())

        compose.mainClock.advanceTimeBy(2 * PATIENCE_MS)
        assertFalse(compose.isLoading())
    }

    // The first row's poster stands where its block stood, so nothing moves as the titles arrive.
    @Test
    fun theFirstPosterArrivesWhereItsBlockStood() {
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 200)
        val stood = compose.block(LOADING_PICTURE_TAG)

        compose.answerTheLists()
        assertTrue(compose.drawsUntil { compose.hasWords(LEAD) })

        assertStandsWhereItWas(stood.withMenuClosed(), compose.firstPosterWithMenuClosed(), "the first poster")
    }

    // The first row's heading stands where the row's own will, at the safe area, as wide as the boards draw it. While
    // Home loads the menu stays open on Home's row, so the screen stands pushed aside by the open menu.
    @Test
    fun theHeadingsBlockStandsAtTheSafeArea() {
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 200)
        val stood = compose.block(LOADING_HEADING_TAG)

        assertEquals("its left", SAFE_EDGE + MENU_PUSH, stood.left, 0.5f)
        assertEquals("its width", HEADING_WIDTH, stood.width, 0.5f)
    }

    // From 130% text the row shows its pictures alone, so the placeholders do too, at the size the row draws them.
    @Test
    @Config(fontScale = 1.3f)
    fun atLargeTextThePostersStandWhereTheyWill() {
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 200)
        val stood = compose.block(LOADING_PICTURE_TAG)

        compose.answerTheLists()
        assertTrue(compose.drawsUntil { compose.hasWords(LEAD) })

        // Within a few pixels: the row's heading and its count share a baseline, which a block cannot reproduce.
        val arrived = compose.firstPosterWithMenuClosed()
        val stoodClosed = stood.withMenuClosed()
        assertEquals("its left", stoodClosed.left, arrived.left, 0.5f)
        assertEquals("its top", stoodClosed.top, arrived.top, 6f)
        assertEquals("its width", stoodClosed.width, arrived.width, 0.5f)
    }
}

// Home's lead while it loads: a title, its facts and its buttons, standing where the lead draws them.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SlowSampleApp::class)
class LeadLoadingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SlowSampleApp>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        assertTrue("the lists were asked", app.listsAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.recreate()
    }

    // The lead's title lands where its block stood. Its ink starts at the tallest ascender, a few pixels above the
    // block's cap line.
    @Test
    fun theLeadTitleLandsWhereItsBlockStood() {
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 200)
        val stood = compose.screen().firstDrawnRow(LEAD_WORDS, ::isBlock)
        assertTrue("the title's block is drawn", stood > 0)

        app.answerLists.countDown()
        assertTrue("the lead is drawn", compose.drawsUntil { compose.hasWords(SAMPLE_LEAD) })
        val arrived = compose.screen().firstDrawnRow(LEAD_WORDS, ::isInk)
        assertTrue("the title is drawn", arrived > 0)

        assertEquals("the title's ink, above its block's cap line", stood.toFloat(), arrived.toFloat(), INK_ABOVE_CAP)
    }
}

// A grid while its titles load: posters' blocks wait half a second, the sort line stands in its room, and the first
// poster arrives where its block stood.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SlowLeadListsApp::class)
class GridLoadingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SlowLeadListsApp>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        assertTrue("the lists were asked", app.listsAsked.await(TIMEOUT, TimeUnit.MILLISECONDS))
        // A fresh opening with the clock held still, so the wait for placeholders is the test's to spend: a frame
        // composes it and puts focus on the rail's current button.
        compose.mainClock.autoAdvance = false
        compose.activityRule.scenario.recreate()
        compose.mainClock.advanceTimeByFrame()
    }

    // From Home's loading screen focus rests on the rail's Home button: down to Films, and Select.
    private fun openFilms() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun thePostersWaitHalfASecond() {
        openFilms()
        val frames = compose.framesUntilBlocks()

        assertTrue("the posters came on frame $frames, not half a second in", frames >= PATIENCE_FRAMES - A_FRAME_EITHER_WAY)
        assertTrue("the posters came on frame $frames, not later", frames <= PATIENCE_FRAMES + A_FRAME_EITHER_WAY)
    }

    @Test
    fun theFirstPosterArrivesWhereItsBlockStood() {
        openFilms()
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 200)
        val stood = compose.block(LOADING_PICTURE_TAG)

        compose.answerTheLists()
        assertTrue("the grid is drawn", compose.drawsUntil { compose.cards() })

        assertStandsWhereItWas(stood, compose.card(LEAD).fetchSemanticsNode().boundsInRoot, "the first poster")
    }

    // The sort line stands in the room it keeps above the grid, where the pill that will open its list draws.
    @Test
    fun theSortPillStandsWhereItWill() {
        openFilms()
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 200)
        val stood = compose.block(LOADING_SORT_TAG)

        compose.answerTheLists()
        assertTrue("the grid is drawn", compose.drawsUntil { compose.cards() })

        val arrived = compose.onNode(control("Sort: Title, A to Z")).fetchSemanticsNode().boundsInRoot
        assertStandsWhereItWas(stood, arrived, "the sort pill")
        assertEquals("its height", stood.height, arrived.height, 0.5f)
    }
}

// A list the server refuses says why with one way forward, and the viewer's next press lands on it, the rail in view.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = RefusesListsApp::class)
class ListErrorTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Home refused takes focus on Try again; so does the tab chosen after it, which failed the same way.
    @Test
    fun tryAgainTakesFocusOnTheTabThatFailed() {
        compose.waitForFocus("Try again")
        compose.onNode(hasText("The server couldn’t do that")).assertExists()

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again")
        compose.onNode(hasText("The server couldn’t do that")).assertExists()
    }
}

// A list the server refuses on a server the TV is signed in to: the words name the address it asked, as the board
// draws them, and Try again is focused.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = FailedListsHeldSignInApp::class)
class FailedListWordsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theWordsNameTheAddressItAsked() {
        // Choose the only profile of the account the TV holds, which opens its Home.
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Try again")
        compose.onNode(hasText("Something went wrong on media.example.com")).assertExists()
        compose.onNode(hasText("Try again in a moment.")).assertExists()
    }
}

// A library with nothing in it: each tab says what is missing on the server it came from, with nothing to press, and
// focus follows the tab chosen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EmptyApp::class)
class EmptyListTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun eachTabSaysNothingIsHereYet() {
        compose.waitUntil(TIMEOUT) { compose.hasWords("Nothing here yet") }
        compose.assertFocused("Home")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("No films yet") }
        compose.assertFocused("Films")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("No shows yet") }
        compose.assertFocused("Shows")
    }

    // The sentence names no server Octave knows, so it names the one it asked.
    @Test
    fun theSentenceNamesTheServer() {
        compose.waitUntil(TIMEOUT) { compose.hasWords("Nothing here yet") }
        compose.onNode(
            hasText("The server has no films or shows yet. Anything added to it shows up here."),
        ).assertExists()
    }
}

// An empty server the TV is signed in to: the sentence names its address, as the boards draw it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EmptyHeldSignInApp::class)
class EmptyServerNamedTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theSentenceNamesTheAddress() {
        // Choose the only profile of the account the TV holds, which opens its Home.
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { compose.hasWords("Nothing here yet") }
        compose.onNode(
            hasText("media.example.com has no films or shows yet. Anything added to it shows up here."),
        ).assertExists()
    }
}
