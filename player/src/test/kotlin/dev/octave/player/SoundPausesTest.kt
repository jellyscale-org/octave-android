package dev.octave.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Media3 gives a lost sound as the reason for the viewer's own pause too, once the sound is gone. Only a film meant
// to play is the sound's pause; a film the viewer paused stays theirs.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SoundPausesTest {
    @Test
    fun aLostSoundPausesAFilmMeantToPlay() {
        assertTrue(paused(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS, wantedToPlay = true))
    }

    @Test
    fun aLostSoundLeavesTheViewersPauseTheirs() {
        assertFalse(paused(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS, wantedToPlay = false))
    }

    @Test
    fun theViewersOwnPauseIsNotTheSound() {
        assertFalse(paused(Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST, wantedToPlay = true))
    }

    @Test
    fun aFilmStillPlayingIsNotPaused() {
        assertFalse(soundPaused(playWhenReady = true, reason = Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS, wantedToPlay = true))
    }

    private fun paused(reason: Int, wantedToPlay: Boolean) = soundPaused(playWhenReady = false, reason = reason, wantedToPlay = wantedToPlay)
}
