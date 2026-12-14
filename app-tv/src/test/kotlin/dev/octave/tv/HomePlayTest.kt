package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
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

// What Select plays on Home: the lead's Play, focused as Home opens, starts the lead's film from its start with one
// press, and a Recently added card opens its title's page rather than playing. The sample's titles play the debug
// build's test film.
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

    // The lead is The Long Quiet, 1 h 57 min: Play says so, and plays it from the start.
    @Test
    fun onePressFromOpeningPlaysTheLeadFromItsStart() {
        compose.waitForFocus("Play, 1 hour 57 minutes, ends at ")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        assertEquals(1, players.size)
        assertEquals(0L, player.media?.startPositionMs)
    }

    // Down from Play reaches Recently added's first card, East of the Orchard; Select opens its page, and plays
    // nothing.
    @Test
    fun selectOnACardOpensItsPage() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("East of the Orchard")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForPagePlay()
        assertTrue(players.isEmpty())
    }

    // Back from the film played on Home returns to Play, and the remote still moves focus there. Back hides the band
    // where it shows, then leaves the film.
    @Test
    fun backFromTheLeadsFilmReturnsToPlay() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        repeat(2) { if (!player.released) compose.press(KEYCODE_BACK) }
        assertTrue(player.released)
        compose.waitForFocus("Play, ")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertNotEquals("Play", compose.focusedName().substringBefore(","))
    }
}
