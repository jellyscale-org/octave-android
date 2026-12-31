package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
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

// A show's description, read above its seasons and episodes: it stays open while the viewer looks through the seasons,
// and closes as they go on to an episode.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = BrightAboveTheWordsApp::class)
class ReadShowDescriptionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as BrightAboveTheWordsApp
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
    fun itStaysOpenThroughTheSeasonsWhichNeverMove() {
        compose.openSaltmarshRadio()
        val play = compose.focusedBounds()
        val tabs = compose.card("Season 2").fetchSemanticsNode().boundsInRoot
        openTheDescription()

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(play, compose.focusedBounds())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 2")
        assertEquals(tabs, compose.focusedBounds())
        assertTrue("it closed on a season", compose.reads(READ_LESS))

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_LESS, compose.focusedName())
        compose.card("Season 2").assertIsSelected()
    }

    @Test
    fun itClosesOnTheWayToTheEpisodesByDownOrSelect() {
        compose.openSaltmarshRadio()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER).forEach { key ->
            openTheDescription()
            compose.press(KEYCODE_DPAD_DOWN)
            compose.press(KEYCODE_DPAD_DOWN)

            compose.press(key)

            assertEquals(FIRST_EPISODE, compose.focusedName())
            assertTrue("it stayed open", compose.reads(READ_MORE))
            compose.press(KEYCODE_DPAD_UP)
            compose.press(KEYCODE_DPAD_UP)
        }
    }

    // With one season there are no tabs: Down from the buttons is the episodes, and Up from them the button left.
    @Test
    fun withOneSeasonItClosesOnTheWayToItsEpisodes() {
        app.changed = { it.withNote(LONG_NOTE) }
        compose.openShowCalled("Signal Fires")
        val button = compose.focusedName()
        openTheDescription()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_DOWN)

        assertTrue("it stayed open", compose.reads(READ_MORE))
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(button, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_MORE, compose.focusedName())
    }

    // An episode far enough down to scroll the page: Up comes back a row at a time to the page as it opened.
    @Test
    fun upFromAStillCardComesBackThroughTheTabsToTheWholePage() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        val more = compose.focusedBounds()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)

        val stops = List(3) {
            compose.press(KEYCODE_DPAD_UP)
            compose.focusedName() to compose.focusedBounds()
        }

        assertEquals(listOf("Season 2", "More", READ_MORE), stops.map { (name, _) -> name })
        assertEquals(more, stops[1].second)
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("More")
    }

    // Back from the player: what was pressed has focus again, and the description is as it was left.
    @Test
    fun playWithItOpenAndComeBack() {
        compose.openSaltmarshRadio()
        val play = compose.focusedName()
        openTheDescription()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)

        assertEquals(play, compose.focusedName())
        assertTrue("it closed", compose.reads(READ_LESS))
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_LESS, compose.focusedName())
    }

    @Test
    fun leftFromLessReachesTheRailAndRightReturns() {
        compose.openSaltmarshRadio()
        openTheDescription()

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Shows", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)

        assertEquals(READ_LESS, compose.focusedName())
    }

    private fun openTheDescription() {
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_MORE, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(READ_LESS, compose.focusedName())
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("Less")
    }

    private companion object {
        const val FIRST_EPISODE = "1, Dead Air, Watched"
        val LONG_NOTE = "The night the lighthouse called, the whole harbor heard it. ".repeat(6)
    }
}
