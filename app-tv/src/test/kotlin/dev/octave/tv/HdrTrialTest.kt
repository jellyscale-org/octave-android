package dev.octave.tv

import android.hardware.display.DisplayManager
import android.view.Display
import android.view.KeyEvent.KEYCODE_BACK
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import dev.octave.player.DynamicRange
import dev.octave.tv.player.Players
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Inside the black after the film's first frame, and well past its end.
private const val STILL_BLACK_MS = 3_000L
private const val BLACK_OVER_MS = 1_200L

// A film listed as HDR on a TV that shows it opens on plain black, whatever is to switch the TV. No clip can play here,
// so its turn falls back to the film's own picture.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HdrTrialTest : ServerFilmOpening() {
    @Before
    fun aTvThatShowsHdr() {
        val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        shadowOf(display).setDisplayHdrCapabilities(
            Display.DEFAULT_DISPLAY, 1000f, 400f, 0f, Display.HdrCapabilities.HDR_TYPE_HDR10,
        )
        showsIn(DynamicRange.HDR10)
    }

    @Test
    fun everyWayShowsTheOOnceAfterTheBlack() {
        askForTheFilm()
        repeat(3) { play ->
            if (play > 0) startFromThePage()
            assertBlack()
            showFirstFrame()
            move(STILL_BLACK_MS)
            assertBlack()
            assertFalse(player.state.playWhenReady)

            move(BLACK_OVER_MS)
            assertTrue(opensThroughTheO())
            move(OPENED_MS)
            assertFalse(isOpening())
            assertTrue(player.state.isPlaying)
            // The first hides the bar that says where the film resumed.
            press(KEYCODE_BACK)
            press(KEYCODE_BACK)
            assertTrue(player.released)
        }
    }

    @Test
    fun backDuringTheBlackLeaves() {
        askForTheFilm()
        showFirstFrame()
        move(500)

        press(KEYCODE_BACK)
        assertTrue(player.released)
        move(STILL_BLACK_MS + OPENED_MS)
        assertEquals(1, players.size)
    }

    @Test
    fun aFilmThatFailsDuringTheBlackSaysSo() {
        askForTheFilm()
        failAt(0)

        waitForTryAgain()
    }

    @Test
    fun aFilmSentInSdrOpensAsEver() {
        showsIn(DynamicRange.SDR)
        askForTheFilm()

        showFirstFrame()
        move(2 * FRAME_MS)
        assertTrue(opensThroughTheO())
    }

    private fun showsIn(range: DynamicRange) {
        Players.make = { _, _ ->
            FakePlayer(settlesLater = true, firstFrameLater = true, screenShowsHdr = true, range = range).also { players += it }
        }
    }

    private fun assertBlack() {
        val words = listOf(hasContentDescription("Loading…"), hasText("Loading…"))
        assertTrue(words.all { compose.onAllNodes(it).fetchSemanticsNodes().isEmpty() })
        assertFalse(isOpening())
    }
}
