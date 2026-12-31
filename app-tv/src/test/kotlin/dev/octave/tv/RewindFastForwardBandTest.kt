package dev.octave.tv

import androidx.compose.ui.input.key.Key
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.tv.player.BandControl
import dev.octave.tv.player.PlayerControls
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class RewindFastForwardBandTest {
    private fun controlsAt(startMs: Long = 300_000L, playing: Boolean = true): Pair<PlayerControls, FakePlayer> {
        val player = FakePlayer()
        player.play()
        player.seekTo(startMs)
        if (!playing) player.pause()
        val controls = PlayerControls(
            startedAtMs = startMs,
            viewer = Locale.US,
            unknownLanguage = "Unknown",
            skipMs = { 10_000L },
        )
        controls.player = player
        controls.state = PlayerState(
            phase = PlayerPhase.READY,
            playWhenReady = playing,
            firstFrameShown = true,
            durationMs = 3_600_000L,
        )
        controls.showBand(BandControl.Tracks)
        return controls to player
    }

    @Test
    fun holdingFastForwardWithBarOpenMovesMarkerShowsBubbleSeeksOnceAndKeepsFocus() {
        val (controls, player) = controlsAt(startMs = 300_000L, playing = true)
        val seeksBefore = player.seeks

        assertTrue(controls.keyDown(Key.MediaFastForward, repeats = 0, atMs = 1_000L))
        controls.seekFrame(1_000L)
        repeat(10) { step ->
            val now = 1_050L + step * 100L
            assertTrue(controls.keyDown(Key.MediaFastForward, repeats = step + 1, atMs = now))
            controls.seekFrame(now)
        }

        // Repeats must not seek while held; bubble shows and focus stays on Tracks.
        assertEquals(seeksBefore, player.seeks)
        assertTrue(controls.bubbleShows)
        val target = controls.seekingTo
        assertNotNull(target)
        assertTrue(target!! > 310_000L)
        assertEquals(BandControl.Tracks, controls.spot)

        controls.released(Key.MediaFastForward, cancelled = false, atMs = 2_050L)
        assertEquals(seeksBefore + 1, player.seeks)
        assertEquals(target, player.position)
        assertTrue(player.state.playWhenReady)
        assertNull(controls.seekingTo)
        assertEquals(BandControl.Tracks, controls.spot)
    }

    @Test
    fun backWhileHoldingRewindCancelsWithoutSeekingAndKeepsFocus() {
        val (controls, player) = controlsAt(startMs = 300_000L, playing = false)
        val seeksBefore = player.seeks

        assertTrue(controls.keyDown(Key.MediaRewind, repeats = 0, atMs = 1_000L))
        controls.seekFrame(1_000L)
        controls.keyDown(Key.MediaRewind, repeats = 1, atMs = 1_450L)
        controls.seekFrame(1_450L)
        assertTrue(controls.bubbleShows)

        assertTrue(controls.back())
        assertNull(controls.seekingTo)
        assertFalse(controls.bubbleShows)
        assertEquals(seeksBefore, player.seeks)
        assertEquals(300_000L, player.position)
        assertFalse(player.state.playWhenReady)
        assertEquals(BandControl.Tracks, controls.spot)

        // Late repeats and release after Back do nothing.
        controls.keyDown(Key.MediaRewind, repeats = 2, atMs = 1_600L)
        controls.released(Key.MediaRewind, cancelled = false, atMs = 1_650L)
        assertEquals(seeksBefore, player.seeks)
    }

    @Test
    fun shortPressRewindAndFastForwardSkipOneStepImmediately() {
        val (controls, player) = controlsAt(startMs = 300_000L, playing = true)
        val seeksBefore = player.seeks

        assertTrue(controls.keyDown(Key.MediaFastForward, repeats = 0, atMs = 1_000L))
        controls.released(Key.MediaFastForward, cancelled = false, atMs = 1_100L)
        assertEquals(seeksBefore + 1, player.seeks)
        assertEquals(310_000L, player.position)
        assertEquals(BandControl.Tracks, controls.spot)

        assertTrue(controls.keyDown(Key.MediaRewind, repeats = 0, atMs = 2_000L))
        controls.released(Key.MediaRewind, cancelled = false, atMs = 2_100L)
        assertEquals(seeksBefore + 2, player.seeks)
        assertEquals(300_000L, player.position)
        assertEquals(BandControl.Tracks, controls.spot)
    }
}
