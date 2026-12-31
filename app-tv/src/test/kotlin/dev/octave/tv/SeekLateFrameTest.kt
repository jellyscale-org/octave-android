package dev.octave.tv

import androidx.compose.ui.input.key.Key
import dev.octave.player.Media
import dev.octave.tv.player.BandControl
import dev.octave.tv.player.PlayerControls
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TWO_HOURS_MS = 7_200_000L
private const val HALFWAY_MS = 3_600_000L
private const val SKIP_MS = 10_000L

// How long a quick press keeps the key down, by the remote's own times, and how soon the next one follows.
private const val PRESS_MS = 80L
private const val NEXT_PRESS_MS = 200L

private val LATE_BY_MS = listOf(600L, 3_000L)

// The screen stalls while Left or Right is down, and its late frame is drawn before the key's release is heard: a press
// the remote says was short is still a press, whatever that frame made of it. The frames are handed over one by one,
// as the test clock never drops one.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = TV_1080P)
class SeekLateFrameTest {
    private class Film(playing: Boolean = true) {
        val player = FakePlayer().apply {
            load(Media("https://tv.example/film", HALFWAY_MS))
            publish(state.copy(durationMs = TWO_HOURS_MS, playWhenReady = playing))
        }
        private val controls = PlayerControls(0L, Locale.ENGLISH, "Unknown") { SKIP_MS }.also { controls ->
            player.setListener { controls.state = it }
            controls.player = player
            controls.state = player.state
            controls.showBand(BandControl.Timeline)
        }
        val bubbleShows get() = controls.bubbleShows
        val marker get() = controls.seekingTo

        // Right goes down at `at`, a frame is drawn at once and the next only `lateBy` later.
        fun stall(at: Long, lateBy: Long) {
            controls.direction(Key.DirectionRight, repeats = 0, atMs = at)
            controls.seekFrame(at)
            controls.seekFrame(at + lateBy)
        }

        fun release(at: Long) = controls.released(Key.DirectionRight, cancelled = false, atMs = at)

        fun press(at: Long) {
            controls.direction(Key.DirectionRight, repeats = 0, atMs = at)
            release(at + PRESS_MS)
        }
    }

    @Test
    fun aShortPressIsOneSkipThoughALateFrameMadeItLookHeld() {
        for (lateBy in LATE_BY_MS) for (pressesBefore in listOf(0, 2)) {
            val film = Film()
            repeat(pressesBefore) { film.press(at = it * NEXT_PRESS_MS) }
            val down = pressesBefore * NEXT_PRESS_MS
            film.stall(at = down, lateBy)
            film.release(at = down + PRESS_MS)

            val case = "a frame $lateBy ms late after $pressesBefore presses"
            assertEquals(case, HALFWAY_MS + (pressesBefore + 1) * SKIP_MS, film.player.position)
            assertEquals(case, pressesBefore + 1, film.player.seeks)
            assertTrue(case, film.player.state.playWhenReady)
            assertFalse(case, film.bubbleShows)
        }
    }

    @Test
    fun aShortPressLeavesAPausedFilmPaused() {
        val film = Film(playing = false)
        film.stall(at = 0, lateBy = 600)
        film.release(at = PRESS_MS)

        assertEquals(HALFWAY_MS + SKIP_MS, film.player.position)
        assertFalse(film.player.state.playWhenReady)
    }

    // Two short presses, the second over a late frame, then a hold: it moves at the third speed, 360 s of a two hour
    // film each second.
    @Test
    fun aShortPressOverALateFrameCountsTowardTheNextHoldsSpeed() {
        val film = Film()
        film.press(at = 0)
        film.stall(at = NEXT_PRESS_MS, lateBy = 600)
        film.release(at = NEXT_PRESS_MS + PRESS_MS)

        film.stall(at = 2 * NEXT_PRESS_MS, lateBy = 1_400)
        assertEquals(HALFWAY_MS + 3 * SKIP_MS + 360_000, film.marker)
    }

    // Held by the remote's times too, the film goes to where the bubble last stood, though the late frame moved it for
    // longer than the key was down.
    @Test
    fun aHoldLetGoDuringAStallSeeksToWhereTheBubbleStood() {
        val film = Film()
        film.stall(at = 0, lateBy = 1_400)
        val shown = film.marker
        film.release(at = 500)

        assertEquals(HALFWAY_MS + SKIP_MS + 30_000, shown)
        assertEquals(shown, film.player.position)
        assertEquals(1, film.player.seeks)
        assertTrue(film.player.state.playWhenReady)
    }

    @Test
    fun aShortPressOnThePictureWithALateFrameShowsAndSeeksOneStep() {
        for (lateBy in listOf(1_400L, 3_000L)) {
            val player = FakePlayer().apply {
                load(Media("https://tv.example/film", HALFWAY_MS))
                publish(state.copy(durationMs = TWO_HOURS_MS, playWhenReady = true))
            }
            val controls = PlayerControls(0L, Locale.ENGLISH, "Unknown") { SKIP_MS }.also { controls ->
                player.setListener { controls.state = it }
                controls.player = player
                controls.state = player.state
            }
            controls.direction(Key.DirectionRight, repeats = 0, atMs = 0)
            controls.seekFrame(0)
            controls.seekFrame(lateBy)
            controls.released(Key.DirectionRight, cancelled = false, atMs = PRESS_MS)

            val case = "picture late frame $lateBy ms"
            assertEquals(case, HALFWAY_MS + SKIP_MS, player.position)
            assertEquals(case, 1, player.seeks)
            assertEquals(case, SKIP_MS, controls.pictureSkip.currentDistanceMs)
            assertEquals(case, HALFWAY_MS + SKIP_MS, controls.pictureSkip.snapshot?.targetMs)
            assertTrue(case, player.state.playWhenReady)
        }
    }
}
