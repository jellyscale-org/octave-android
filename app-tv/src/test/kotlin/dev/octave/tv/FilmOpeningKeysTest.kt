package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.FilmOpens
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

// The remote while the film opens through the O: no key starts the film, or its sound, under the O, and what the viewer
// asked for holds once it has opened.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FilmOpeningKeysTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    // The film is opening, its first frame held, and the test's clock moves only when told.
    @Before
    fun openAFilm() {
        Players.make = { _, _ -> FakePlayer(firstFrameLater = true).also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { player.showFirstFrame() }
        move(500)
        assertTrue(isOpening())
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    @Test
    fun playStartsNothingUntilTheOHasOpened() {
        press(KEYCODE_MEDIA_PLAY)

        move(1_000)
        assertTrue(isOpening())
        assertFalse(player.state.playWhenReady)
        move(500)
        assertTrue(player.state.isPlaying)
    }

    @Test
    fun aPauseTakenBackPlaysOnceTheOHasOpened() {
        press(KEYCODE_DPAD_CENTER)
        press(KEYCODE_DPAD_CENTER)

        move(900)
        assertTrue(isOpening())
        assertFalse(player.state.playWhenReady)
        move(500)
        assertTrue(player.state.isPlaying)
    }

    // The film is meant to play, so the bar offers Pause, and Select on its timeline pauses.
    @Test
    fun selectOnTheTimelinePausesAFilmStillOpening() {
        press(KEYCODE_DPAD_UP)
        assertTrue(isShown("Pause"))
        press(KEYCODE_DPAD_CENTER)
        assertTrue(isShown("Play"))

        move(1_500)
        assertFalse(isOpening())
        assertFalse(player.state.playWhenReady)
        assertEquals("Timeline", compose.focusedName())
    }

    // Right held as the O finishes opening holds the frame, as it does mid-film, and the release plays from the marker.
    @Test
    fun aKeyHeldAsTheOOpensKeepsTheFrameUntilItsRelease() {
        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        held.keep(1_600)
        assertFalse(isOpening())
        assertFalse(player.state.playWhenReady)

        held.release()
        move(100)
        assertEquals(1, player.seeks)
        assertTrue(player.state.isPlaying)
    }

    private fun press(key: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        move(50)
    }

    private fun move(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun isShown(control: String) =
        compose.onAllNodes(hasContentDescription(control)).fetchSemanticsNodes().isNotEmpty()

    private fun isOpening() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(FilmOpens)).fetchSemanticsNodes().isNotEmpty()
}
