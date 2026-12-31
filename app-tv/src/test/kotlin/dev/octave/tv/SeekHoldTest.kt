package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import dev.octave.tv.player.Players
import dev.octave.tv.player.ShownSpeed
import kotlinx.coroutines.Dispatchers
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

private const val FILM = "The Long Quiet"

// Where the film has played on to before each test's keys.
private const val PLACE_MS = 45_900L

// How long Right is held, and how far that moves the marker of the 90 s test film: the skip step at once, then 10 s a
// second once the key has been down 0.4 s, less the frame or two it takes the marker to start.
private const val HELD_MS = 1_500L
private val AHEAD_MS = 20_500L..21_000L
private const val AHEAD = "+0:20"

// Holding Left or Right when something else happens before the release: the system cancels the key, Octave leaves the
// front, the other key is pressed, the sound system pauses the film, Select plays, or the film's length is unknown.
// The player opens the debug build's test film behind its interface, as a player that plays at once.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SeekHoldTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    private fun playTheFilm() {
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.position = PLACE_MS }
        compose.mainClock.advanceTimeBy(POSITION_MS)
        compose.waitForIdle()
    }

    private fun hold(key: Int, onTimeline: Boolean = true): HeldDown {
        if (onTimeline && compose.focusedName() != "Timeline") compose.press(KEYCODE_DPAD_UP)
        return compose.holdDown(key, repeats = 0, everyMillis = 50).also { it.keep(HELD_MS) }
    }

    private fun holdRight(onTimeline: Boolean = true): HeldDown = hold(KEYCODE_DPAD_RIGHT, onTimeline)

    private fun assertAhead(by: Long) = assertTrue("$by ms ahead", by in AHEAD_MS)

    // A film whose length is not known, as a live one, has no place to seek to: a hold neither shows the band nor
    // stops the picture, and Back still leaves as it would.
    @Test
    fun aHoldOnAFilmOfUnknownLengthChangesNothing() {
        playTheFilm()
        compose.runOnUiThread { player.publish(player.state.copy(durationMs = null)) }

        val held = holdRight(onTimeline = false)
        assertTrue(player.state.playWhenReady)
        assertEquals(FILM, compose.focusedName())
        held.release()

        assertEquals(0, player.seeks)
        assertEquals(PLACE_MS, player.position)
        assertTrue(player.state.playWhenReady)
        assertEquals(FILM, compose.focusedName())
    }

    // A release the system cancels, as when another window takes the keys, cancels the seek as Back would.
    @Test
    fun aCancelledReleaseCancelsTheSeek() {
        playTheFilm()

        val held = holdRight()
        compose.onNode(hasText(AHEAD)).assertExists()
        held.cancel()

        assertEquals(0, player.seeks)
        assertEquals(PLACE_MS, player.position)
        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText(AHEAD)).assertDoesNotExist()
    }

    // Octave leaving the front mid-hold, its release may never come: the seek is cancelled and the film plays on, and
    // the release once back moves nothing.
    @Test
    fun leavingTheFrontMidHoldCancelsTheSeekOfAPlayingFilm() {
        playTheFilm()

        val held = holdRight()
        compose.onNode(hasText(AHEAD)).assertExists()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.waitForIdle()

        assertTrue(player.state.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        held.keep(HELD_MS)
        compose.onNode(hasText(AHEAD)).assertDoesNotExist()
        held.release()
        assertEquals(0, player.seeks)
        assertTrue(player.state.playWhenReady)
    }

    @Test
    fun leavingTheFrontMidHoldCancelsTheSeekOfAPausedFilm() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        val held = holdRight()
        compose.onNode(hasText(AHEAD)).assertExists()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.waitForIdle()

        assertFalse(player.state.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        held.keep(HELD_MS)
        compose.onNode(hasText(AHEAD)).assertDoesNotExist()
        held.release()
        assertEquals(0, player.seeks)
        assertFalse(player.state.playWhenReady)
    }

    // The key pressed last owns the hold: Right pressed during a hold of Left seeks on its own release, and Left's
    // repeats and release then move nothing.
    @Test
    fun theOtherKeyPressedMidHoldTakesTheHoldOver() {
        playTheFilm()

        val left = hold(KEYCODE_DPAD_LEFT)
        val right = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 0)
        right.release()
        assertEquals(1, player.seeks)
        // Left moved the marker back, and Right forward 10 s from there.
        val place = player.position
        assertAhead(PLACE_MS - place + 10_000)
        assertTrue(player.state.playWhenReady)

        left.repeat()
        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText("−0:10")).assertDoesNotExist()
        left.release()
        assertEquals(1, player.seeks)
        assertEquals(place, player.position)
    }

    // A hold Back cancelled stays cancelled when the other key is pressed meanwhile.
    @Test
    fun theOtherKeyDoesNotBringBackAHoldBackCancelled() {
        playTheFilm()

        val right = holdRight()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(1, player.seeks)
        assertEquals(PLACE_MS - 10_000, player.position)

        right.repeat()
        assertTrue(player.state.playWhenReady)
        right.release()
        assertEquals(1, player.seeks)
        assertEquals(PLACE_MS - 10_000, player.position)
    }

    // The sound system pausing the film mid-hold is a pause the viewer sees: the film stays paused after the release
    // and after Back.
    @Test
    fun aPauseForTheSoundMidHoldStaysAfterTheRelease() {
        playTheFilm()

        val held = holdRight()
        compose.runOnUiThread { player.pauseForSound() }
        compose.waitForIdle()
        held.release()

        assertEquals(1, player.seeks)
        assertAhead(player.position - PLACE_MS)
        assertFalse(player.state.playWhenReady)
    }

    @Test
    fun aPauseForTheSoundMidHoldStaysAfterBack() {
        playTheFilm()

        val held = holdRight()
        compose.runOnUiThread { player.pauseForSound() }
        compose.waitForIdle()
        compose.press(KEYCODE_BACK)
        held.release()

        assertEquals(0, player.seeks)
        assertFalse(player.state.playWhenReady)
    }

    // Select mid-hold plays from the marker at once; the bubble goes, and the key's repeats and release move nothing.
    @Test
    fun selectMidHoldPlaysFromTheMarkerAndEndsTheHold() {
        playTheFilm()

        val held = holdRight()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, player.seeks)
        assertAhead(player.position - PLACE_MS)
        assertTrue(player.state.playWhenReady)
        held.keep(HELD_MS)
        compose.onNode(hasText(AHEAD)).assertDoesNotExist()

        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText("+0:10")).assertDoesNotExist()
        held.release()
        assertEquals(1, player.seeks)
    }

    // Held Left at the very start, the distance is nothing, and has no sign.
    @Test
    fun noDistanceShowsWithoutASign() {
        playTheFilm()
        compose.runOnUiThread { player.position = 0 }
        compose.mainClock.advanceTimeBy(POSITION_MS)
        compose.waitForIdle()

        val held = hold(KEYCODE_DPAD_LEFT)
        compose.onNode(SemanticsMatcher.expectValue(ShownSpeed, 0)).assertExists()
        compose.onNode(hasText("+0:00")).assertDoesNotExist()
        compose.onNode(hasText("−0:00")).assertDoesNotExist()
        held.release()
    }
}

// The player reads its place this often.
private const val POSITION_MS = 300L
