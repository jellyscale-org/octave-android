package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.toSize
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The tabs of a show with more seasons than fit across the screen: each can be reached and read, and the one with
// focus is whole, its ring uncut, in every frame.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ManySeasonsApp::class)
class SeasonTabsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer() }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
    }

    @Test
    fun everySeasonIsReachedAndEntered() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)

        (1..SEASONS).forEach { season ->
            assertEquals("Season $season", compose.focusedName())
            compose.assertRingAroundControl()
            compose.assertFocusedInsideTheSafeArea("season $season")
            compose.press(KEYCODE_DPAD_RIGHT)
        }
        assertEquals("the row stops at its last", "Season $SEASONS", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.card("Season $SEASONS").assertIsSelected()
        assertEquals("Episode 1: Back on Air, Watched", compose.focusedName())
    }

    // With the page scrolled too, where a tab that rested any further left would have its ring over the side menu's icons.
    @Test
    fun goingBackEachTabRestsNoFurtherLeftThanTheFirst() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        val first = compose.focusedBounds()
        repeat(SEASONS - 1) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_UP)
        assertTrue("the page never scrolled", compose.focusedBounds().top < first.top)

        (SEASONS - 1 downTo 1).forEach { season ->
            compose.press(KEYCODE_DPAD_LEFT)
            assertEquals("Season $season", compose.focusedName())
            compose.assertRingAroundControl()
            val left = compose.focusedBounds().left
            assertTrue("season $season rests at $left, the first at ${first.left}", left >= first.left)
        }
    }

    @Test
    fun theTabWithFocusStaysWholeWhileAKeyIsHeld() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)

        holdAlong(KEYCODE_DPAD_RIGHT, SEASONS - 1)
        assertEquals("Season $SEASONS", compose.focusedName())
        holdAlong(KEYCODE_DPAD_LEFT, SEASONS - 1)
        assertEquals("Season 1", compose.focusedName())
    }

    @Test
    fun theTabWithFocusStaysWholeAsTheViewerTurnsBackMidSlide() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)

        holdAlong(KEYCODE_DPAD_RIGHT, SEASONS - 3, settling = MID_SLIDE)
        holdAlong(KEYCODE_DPAD_LEFT, 2, settling = MID_SLIDE)
        holdAlong(KEYCODE_DPAD_RIGHT, 1)
        assertEquals("Season ${SEASONS - 3}", compose.focusedName())
    }

    @Test
    fun downWhileTheTabsSlideEntersTheSeasonWhoseTabHadFocus() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        holdAlong(KEYCODE_DPAD_RIGHT, SEASONS - 3, settling = MID_SLIDE)
        assertEquals("Season 13", compose.focusedName())
        val sliding = placeOf("Season 13")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.autoAdvance = true

        compose.card("Season 13").assertIsSelected()
        assertEquals("Episode 1: Back on Air, Watched", compose.focusedName())
        assertNotEquals("the tabs had stopped before Down", sliding?.x, placeOf("Season 13")?.x)
    }

    // The open season's tab stands where focus will find it from the page's first frame, so Down moves nothing.
    @Test
    @Config(application = LateSeasonApp::class)
    fun aShowResumedInALateSeasonOpensWithItsTabInView() {
        compose.openShows()
        compose.goToSaltmarshRadio()
        val places = drawnPlacesOf("Season 12")
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        repeat(OPENING_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.mainClock.autoAdvance = true

        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("Season 12", compose.focusedName())
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("season 12")
        assertEquals("the tab moved", listOf(placeOf("Season 12")), places.distinct())
    }

    @Test
    fun backFromThePlayerTheTabsStandWhereTheyWere() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(SEASONS - 1) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        val before = placeOf("Season 14")

        compose.press(KEYCODE_DPAD_CENTER)
        assertNotEquals("the player never opened", before, placeOf("Season 14"))
        compose.press(KEYCODE_BACK)

        assertEquals(before, placeOf("Season 14"))
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Season 14", compose.focusedName())
        compose.assertRingAroundControl()
        assertEquals(before?.x, placeOf("Season 14")?.x)
    }

    // A key held for `presses` tabs at a remote's pace, then `settling` frames more: each frame drawn and looked at.
    private fun holdAlong(key: Int, presses: Int, settling: Int = SETTLING) {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val held = compose.holdDown(key, repeats = 0, everyMillis = REPEAT_MILLIS)
        repeat(presses - 1) {
            watchTheRing(FRAMES_A_REPEAT)
            held.repeat()
        }
        held.release()
        watchTheRing(settling)
    }

    private fun watchTheRing(frames: Int) = repeat(frames) {
        compose.mainClock.advanceTimeByFrame()
        val screen = compose.screen()
        val tab = compose.onNode(isFocused()).fetchSemanticsNode()
        val place = Rect(tab.positionInRoot, tab.size.toSize())
        val whole = PixelBox(0, 0, screen.width - 1, screen.height - 1)
        val problem = screen.pixels().ringProblem(liftedRing(place, 1f), ringStroke(1f), whole, ::isRing)
        assertNull("${compose.focusedName()} at $place", problem)
    }

    private fun placeOf(tab: String): Offset? =
        compose.onAllNodes(hasText(tab)).fetchSemanticsNodes().singleOrNull()?.positionInRoot

    // Where the tab stands in each frame from here on, read as the frame is drawn: once the page has settled is too late.
    private fun drawnPlacesOf(tab: String): List<Offset> {
        val places = mutableListOf<Offset>()
        val page = compose.onRoot().fetchSemanticsNode().root as RootForTest
        compose.runOnUiThread {
            compose.activity.window.decorView.viewTreeObserver.addOnPreDrawListener {
                val shown = page.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                shown.singleOrNull { hasText(tab).matches(it) }?.let { places += it.positionInRoot }
                true
            }
        }
        return places
    }

    private companion object {
        const val SEASONS = 15
        const val REPEAT_MILLIS = 50L
        const val FRAMES_A_REPEAT = 3
        const val SETTLING = 30

        // Still gliding, and past the one frame a season's opening holds the next key for.
        const val MID_SLIDE = 2
        const val OPENING_FRAMES = 30
    }
}
