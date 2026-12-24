package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PLAY_PLACE = "Play, Loading"
private const val CARD_PLACE = "Loading"
private const val PLAY = "Play, 1 hour 35 minutes"
private const val FIRST_FILM = "The Quiet Coast, "
private const val FIRST_SHOW = "The Harbour, "
private const val TRY_AGAIN = "Try again"

// Past the half second the other placeholders wait, and past any slide of the menu.
private const val WHILE = 45

// Past the answer's landing and a lift.
private const val ARRIVING = 20

// Each screen opened from the first frame to the last, read frame by frame: the menu opens only when the viewer goes
// into it, and focus is always on something, at one place from its placeholder to what arrives there.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = AnswersWhenToldApp::class)
class OpeningJourneysTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<AnswersWhenToldApp>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.mainClock.autoAdvance = false
    }

    @After
    fun answer() = app.answer()

    // Octave opened afresh with the lists still to come, watched from its first frame.
    private fun startCold(): List<ShownFrame> {
        compose.activityRule.scenario.recreate()
        return compose.watch(WHILE)
    }

    private fun press(key: Int, frames: Int = WHILE): List<ShownFrame> {
        compose.pressUndrawn(key)
        return compose.watch(frames)
    }

    // From a loading Home, the menu's row `steps` below Home's, and Select on it.
    private fun choose(steps: Int): List<ShownFrame> {
        press(KEYCODE_DPAD_LEFT)
        repeat(steps) { press(KEYCODE_DPAD_DOWN, frames = 2) }
        return press(KEYCODE_DPAD_CENTER)
    }

    private fun List<ShownFrame>.assertEndsOn(name: String) =
        assertTrue("ended on ${last()}, not $name", last().focus.orEmpty().startsWith(name))

    @Test
    fun homeOpensOnPlaysPlaceAndPlayArrivesThere() {
        val loading = startCold()
        loading.assertEndsOn(PLAY_PLACE)

        app.answer()
        val all = loading + compose.watch(WHILE)

        all.assertMenuStaysClosed()
        all.assertFocusNeverMoves()
        all.assertEndsOn(PLAY)
    }

    // A title that takes two lines at this size sets Play lower than its place, so only focus and the menu are held.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextHomeOpensOnPlaysPlaceToo() {
        val loading = startCold()
        loading.assertEndsOn(PLAY_PLACE)

        app.answer()
        val all = loading + compose.watch(WHILE)

        all.assertMenuStaysClosed()
        all.assertSomethingAlwaysHasFocus()
        all.assertEndsOn(PLAY)
    }

    // No key was pressed, so nothing moves: the ring is there in the first frame drawn, where it stays.
    @Test
    fun theRingIsDrawnFromHomesFirstFrame() {
        compose.activityRule.scenario.recreate()
        compose.watch(1)
        val first = compose.drawnRing()
        compose.watch(WHILE)

        assertEquals("the ring in the first frame, and once settled", compose.drawnRing(), first)
    }

    // The ring a placeholder has is the ring its title arrives with: never gone for a frame, and never lifted again.
    @Test
    fun theRingHoldsStillAsHomeArrives() {
        startCold()
        assertRingHoldsStill()
    }

    @Test
    fun theRingHoldsStillAsFilmsArrives() {
        startCold()
        choose(steps = 1)
        assertRingHoldsStill()
    }

    private fun assertRingHoldsStill() {
        val placeholders = compose.drawnRing()!!
        app.answer()
        repeat(ARRIVING) { frame ->
            compose.watch(1)
            val ring = compose.drawnRing()
            assertTrue("no ring is drawn on frame $frame", ring != null)
            assertEquals("its left on frame $frame", placeholders.left, ring!!.left, 1f)
            assertEquals("its top on frame $frame", placeholders.top, ring.top, 1f)
            assertEquals("its foot on frame $frame", placeholders.bottom, ring.bottom, 1f)
        }
    }

    // Where the list fails, the ring goes straight from the placeholder to Try again.
    @Test
    fun aRingIsAlwaysDrawnAsHomeFails() {
        startCold()
        app.answer(with = refusingServer)
        repeat(ARRIVING) { frame ->
            compose.watch(1)
            assertTrue("no ring is drawn on frame $frame", compose.drawnRing() != null)
        }
        assertTrue(compose.focusedNameOrNull().orEmpty().startsWith(TRY_AGAIN))
    }

    @Test
    fun withReducedMotionHomeOpensOnPlaysPlaceToo() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        homeOpensOnPlaysPlaceAndPlayArrivesThere()
    }

    @Test
    fun filmsOpensOnItsFirstCardsPlaceAndTheCardArrivesThere() = assertGridOpens(steps = 1, FIRST_FILM)

    @Test
    fun showsOpensOnItsFirstCardsPlaceAndTheCardArrivesThere() = assertGridOpens(steps = 2, "The Harbour, ")

    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextFilmsOpensOnItsFirstCardsPlaceToo() = assertGridOpens(steps = 1, FIRST_FILM)

    private fun assertGridOpens(steps: Int, firstCard: String) {
        startCold()
        val chosen = choose(steps)
        chosen.assertSomethingAlwaysHasFocus()
        chosen.assertEndsOn(CARD_PLACE)
        // The menu closes, and doesn't turn back on the way.
        val widths = chosen.menuWidths()
        assertEquals(widths.sortedDescending(), widths)
        assertTrue("the menu closed", chosen.last().menuClosed)

        app.answer()
        val arriving = chosen.takeLast(1) + compose.watch(WHILE)

        arriving.assertMenuStaysClosed()
        arriving.assertFocusNeverMoves()
        arriving.assertEndsOn(firstCard)
    }

    // Select on a placeholder does nothing; Left and Back open the menu on the screen's row, and Right returns.
    @Test
    fun theMenuIsReachedFromAPlaceholderAndLeftForIt() {
        startCold()
        press(KEYCODE_DPAD_CENTER).assertEndsOn(PLAY_PLACE)
        listOf(KEYCODE_DPAD_LEFT, KEYCODE_BACK).forEach { key ->
            press(key).assertEndsOn("Home")
            press(KEYCODE_DPAD_RIGHT).assertEndsOn(PLAY_PLACE)
        }

        choose(steps = 1)
        press(KEYCODE_DPAD_CENTER).assertEndsOn(CARD_PLACE)
        listOf(KEYCODE_DPAD_LEFT, KEYCODE_BACK).forEach { key ->
            press(key).assertEndsOn("Films")
            press(KEYCODE_DPAD_RIGHT).assertEndsOn(CARD_PLACE)
        }
    }

    // A viewer who went into the menu, or is on the way there, stays there when the titles come.
    @Test
    fun anAnswerLeavesAViewerInTheMenu() {
        startCold()
        val moving = press(KEYCODE_DPAD_LEFT, frames = 3)
        app.answer()

        (moving + compose.watch(WHILE)).assertStaysInTheMenuOn("Home")
        assertTrue(compose.hasWords("The Quiet Coast"))
    }

    @Test
    fun filmsAnswerLeavesAViewerInTheMenu() {
        startCold()
        choose(steps = 1)
        val moving = press(KEYCODE_BACK, frames = 3)
        app.answer()

        (moving + compose.watch(WHILE)).assertStaysInTheMenuOn("Films")
    }

    private fun List<ShownFrame>.assertStaysInTheMenuOn(row: String) {
        assertEquals(listOf(row), map { it.focus }.distinct())
        assertTrue("the menu stayed open: ${last()}", !last().menuClosed)
        val widths = menuWidths()
        assertEquals("the menu only opens", widths.sorted(), widths)
    }

    // A viewer on the way out of the menu as the titles come goes to them.
    @Test
    fun anAnswerFollowsAViewerLeavingTheMenu() {
        startCold()
        press(KEYCODE_DPAD_LEFT)
        compose.pressUndrawn(KEYCODE_DPAD_RIGHT)
        app.answer()
        val leaving = compose.watch(WHILE)

        leaving.assertSomethingAlwaysHasFocus()
        leaving.assertEndsOn(PLAY)
        assertTrue(leaving.last().menuClosed)
    }

    // Back from a loading Films keeps focus on Home's row while Home loads and once it comes; Select then enters it.
    @Test
    fun backToALoadingHomeKeepsItsRow() {
        startCold()
        choose(steps = 1)
        press(KEYCODE_BACK)
        press(KEYCODE_BACK).assertStaysInTheMenuOn("Home")
        app.answer()

        compose.watch(WHILE).assertStaysInTheMenuOn("Home")
        press(KEYCODE_DPAD_CENTER).assertEndsOn(PLAY)
    }

    // A key held on a placeholder as the titles come never loses focus, and moves on from where it stood.
    @Test
    fun aHeldKeyGoesOnFromThePlaceholder() {
        startCold()
        val seen = mutableListOf<ShownFrame>()
        repeat(3) { seen += press(KEYCODE_DPAD_DOWN, frames = 2) }
        app.answer()
        repeat(12) { seen += press(KEYCODE_DPAD_DOWN, frames = 2) }

        seen.assertMenuStaysClosed()
        seen.assertSomethingAlwaysHasFocus()
        assertTrue("${seen.last()}", !seen.last().focus!!.startsWith("Play"))
    }

    // A screen with nothing in it has nothing to take focus: the menu opens on its row, once, when that is known.
    @Test
    fun anEmptyHomeOpensTheMenuOnce() {
        val loading = startCold()
        loading.assertMenuStaysClosed()
        app.answer(with = emptyServer)
        val empty = compose.watch(WHILE)

        empty.assertSomethingAlwaysHasFocus()
        empty.assertEndsOn("Home")
        val widths = empty.menuWidths()
        assertEquals("the menu only opens", widths.sorted(), widths)
        assertTrue(!empty.last().menuClosed)

        // Films is known to be empty as it is chosen: the menu stays open, on its row.
        press(KEYCODE_DPAD_DOWN, frames = 2)
        press(KEYCODE_DPAD_CENTER).assertStaysInTheMenuOn("Films")
    }

    // A list that fails puts focus on Try again with the menu closed; Try again loads as at launch, and fails again
    // the same way or brings the titles.
    @Test
    fun aFailedHomeTriedAgainNeverOpensTheMenu() {
        val failing = startCold()
        app.answer(with = refusingServer)
        val failed = failing + compose.watch(WHILE)
        failed.assertEndsOn(TRY_AGAIN)

        app.holdAgain()
        val trying = press(KEYCODE_DPAD_CENTER)
        trying.assertEndsOn(PLAY_PLACE)
        app.answer(with = refusingServer)
        val failedAgain = compose.watch(WHILE)
        failedAgain.assertEndsOn(TRY_AGAIN)

        app.holdAgain()
        val tryingAgain = press(KEYCODE_DPAD_CENTER)
        app.answer()
        val brought = compose.watch(WHILE)
        brought.assertEndsOn(PLAY)

        val all = failed + trying + failedAgain + tryingAgain + brought
        all.assertMenuStaysClosed()
        all.assertSomethingAlwaysHasFocus()
    }

    @Test
    fun aFailedFilmsTriedAgainNeverOpensTheMenu() = assertTriedAgainNeverOpensTheMenu(steps = 1, FIRST_FILM)

    @Test
    fun aFailedShowsTriedAgainNeverOpensTheMenu() = assertTriedAgainNeverOpensTheMenu(steps = 2, FIRST_SHOW)

    private fun assertTriedAgainNeverOpensTheMenu(steps: Int, firstCard: String) {
        startCold()
        choose(steps)
        app.answer(with = refusingServer)
        val failed = compose.watch(WHILE)
        failed.assertEndsOn(TRY_AGAIN)

        app.holdAgain()
        val trying = press(KEYCODE_DPAD_CENTER)
        trying.assertEndsOn(CARD_PLACE)
        app.answer()
        val brought = compose.watch(WHILE)
        brought.assertEndsOn(firstCard)

        val all = failed + trying + brought
        all.assertMenuStaysClosed()
        all.assertSomethingAlwaysHasFocus()
    }

    // The viewer in the menu while Try again's answer comes stays there, brought or refused.
    @Test
    fun tryAgainsAnswerLeavesAViewerInTheMenu() {
        startCold()
        app.answer(with = refusingServer)
        compose.watch(WHILE)
        listOf(refusingServer, examples).forEach { answer ->
            app.holdAgain()
            press(KEYCODE_DPAD_CENTER)
            press(KEYCODE_DPAD_LEFT)
            app.answer(with = answer)
            compose.watch(WHILE).assertStaysInTheMenuOn("Home")
            press(KEYCODE_DPAD_RIGHT)
        }
    }

    // Search loads nothing as it opens: focus goes from its row straight to a key, and the menu closes.
    @Test
    fun searchOpensOnItsFirstKey() {
        startCold()
        press(KEYCODE_DPAD_LEFT)
        press(KEYCODE_DPAD_UP, frames = 2)
        val opening = press(KEYCODE_DPAD_CENTER)

        opening.assertSomethingAlwaysHasFocus()
        assertEquals(listOf("Search", "a"), opening.map { it.focus }.distinct())
        assertTrue(opening.last().menuClosed)
    }
}

// Choosing an account opens Home the same way.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = AnswersWhenToldSignedInApp::class)
class OpeningFromAnAccountTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<AnswersWhenToldSignedInApp>()

    @Test
    fun homeOpensOnPlaysPlaceAndPlayArrivesThere() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("media.example.com")
        compose.mainClock.autoAdvance = false
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        // From the first frame with the menu, which the account screen has none of.
        val loading = compose.watch(WHILE).dropWhile { it.menuWidth == null }
        app.answer()
        val all = loading + compose.watch(WHILE)

        all.assertMenuStaysClosed()
        all.assertFocusNeverMoves()
        assertTrue("${all.last()}", all.last().focus!!.startsWith(PLAY))
    }
}
