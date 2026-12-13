package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// What Select plays on Home: the lead's Resume and a Continue watching card each start the title's film where the
// viewer left it, as the film and show pages do. The sample's titles play the debug build's test film.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomePlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The film's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
    }

    // The lead is Saltmarsh Radio, 60% of the way through the test film.
    @Test
    fun resumeOnHomeStartsTheLeadsFilmWhereItWasLeft() {
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        assertEquals(1, players.size)
        assertEquals(LEAD_PLACE_MS, player.media?.startPositionMs)
        compose.onNode(hasText("Resumed at 0:54")).assertIsDisplayed()
    }

    // Continue watching's first card after the lead is Nine Winters North, 51% of the way through.
    @Test
    fun selectOnAContinueWatchingCardStartsItsFilmWhereItWasLeft() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        assertEquals(1, players.size)
        assertEquals(CARD_PLACE_MS, player.media?.startPositionMs)
        compose.onNode(hasText("Resumed at 0:45")).assertIsDisplayed()
    }

    // Back from a film played on Home returns to Home, and the remote still moves focus there. The first Back hides
    // the bar that says where the film resumed; the second leaves the film.
    @Test
    fun backFromAFilmPlayedOnHomeLeavesTheRemoteWorking() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        assertTrue(player.released)
        val returnedTo = compose.focusedName()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertNotEquals(returnedTo, compose.focusedName())
    }

    private companion object {
        const val LEAD_PLACE_MS = 54_000L
        const val CARD_PLACE_MS = 45_900L
    }
}
