package dev.octave.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// After a change of sound track, a failure that may be the new sound's goes back to the sound before; any other ends
// the film as before.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SoundFailureTest {
    @Test
    fun aDeadSoundOutputIsTheSounds() {
        val error = PlaybackException("output", null, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED)

        assertTrue(failedOnSound(error, soundPassedThrough = false))
    }

    @Test
    fun aFilmThatStoppedMovingAsItPlayedMayBeTheSounds() {
        val error = stuck(StuckPlayerException.STUCK_PLAYING_NO_PROGRESS)

        assertTrue(failedOnSound(error, soundPassedThrough = true))
        assertTrue(failedOnSound(error, soundPassedThrough = false))
    }

    @Test
    fun aFilmStuckLoadingIsNotTheSounds() {
        assertFalse(failedOnSound(stuck(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING), soundPassedThrough = false))
    }

    @Test
    fun aSoundDecoderThatFailedIsTheSounds() {
        val error = rendererError(PlaybackException.ERROR_CODE_DECODING_FAILED, MimeTypes.AUDIO_DTS)

        assertTrue(failedOnSound(error, soundPassedThrough = false))
    }

    @Test
    fun aPictureDecoderThatFailedIsNotTheSounds() {
        val error = rendererError(PlaybackException.ERROR_CODE_DECODING_FAILED, MimeTypes.VIDEO_H265)

        assertFalse(failedOnSound(error, soundPassedThrough = false))
    }

    @Test
    fun aNetworkErrorIsNotTheSounds() {
        val error = PlaybackException("network", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)

        assertFalse(failedOnSound(error, soundPassedThrough = true))
    }

    private fun stuck(type: Int) =
        PlaybackException("stuck", StuckPlayerException(type, 10_000), PlaybackException.ERROR_CODE_TIMEOUT)

    private fun rendererError(code: Int, mimeType: String): ExoPlaybackException {
        val format = Format.Builder().setSampleMimeType(mimeType).build()
        return ExoPlaybackException.createForRenderer(IllegalStateException("decoder"), "renderer", 0, format, 0, true, code)
    }
}
