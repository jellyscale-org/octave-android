package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import dev.octave.tv.player.Players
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

// The bubble's distance after a hold of Right with one repeat past the first second: the skip step, then 30 s.
private const val AHEAD = "+0:40"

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

    private fun holdRight(): HeldDown = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 1, everyMillis = 1_100)

    // A film whose length is not known, as a live one, has no place to seek to: a hold neither shows the band nor
    // stops the picture, and Back still leaves as it would.
    @Test
    fun aHoldOnAFilmOfUnknownLengthChangesNothing() {
        playTheFilm()
        compose.runOnUiThread { player.publish(player.state.copy(durationMs = null)) }

        val held = holdRight()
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
        compose.waitForIdle()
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
        compose.waitForIdle()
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

        val left = compose.holdDown(KEYCODE_DPAD_LEFT, repeats = 1, everyMillis = 1_100)
        val right = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 0)
        right.release()
        assertEquals(1, player.seeks)
        // Left moved the marker back 40 s, and Right forward 10 s from there.
        assertEquals(PLACE_MS - 30_000, player.position)
        assertTrue(player.state.playWhenReady)

        left.repeat()
        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText("−0:30")).assertDoesNotExist()
        left.release()
        assertEquals(1, player.seeks)
        assertEquals(PLACE_MS - 30_000, player.position)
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
        assertEquals(PLACE_MS + 40_000, player.position)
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
        assertEquals(PLACE_MS + 40_000, player.position)
        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText(AHEAD)).assertDoesNotExist()

        held.repeat()
        assertTrue(player.state.playWhenReady)
        compose.onNode(hasText("+0:30")).assertDoesNotExist()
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

        val held = compose.holdDown(KEYCODE_DPAD_LEFT, repeats = 1, everyMillis = 1_100)
        compose.onNode(hasText("+0:00")).assertDoesNotExist()
        compose.onNode(hasText("−0:00")).assertDoesNotExist()
        held.release()
    }
}

// The player reads its place this often.
private const val POSITION_MS = 300L
