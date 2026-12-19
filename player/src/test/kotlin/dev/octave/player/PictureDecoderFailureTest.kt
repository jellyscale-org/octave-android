package dev.octave.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Only a decoder of the film's picture that failed to start or stopped on it is the picture's failure; any other
// decoder error, or one that names no picture, is not.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PictureDecoderFailureTest {
    @Test
    fun aPictureDecoderThatFailedToStartIsThePicturesFailure() {
        val error = rendererError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, MimeTypes.VIDEO_H265)

        assertEquals(PlayerFailure.PICTURE_DECODER_FAILED, failureOf(error, soundPassedThrough = false))
    }

    @Test
    fun aPictureDecoderThatStoppedOnThePictureIsThePicturesFailure() {
        val error = rendererError(PlaybackException.ERROR_CODE_DECODING_FAILED, MimeTypes.VIDEO_H264)

        assertEquals(PlayerFailure.PICTURE_DECODER_FAILED, failureOf(error, soundPassedThrough = false))
    }

    @Test
    fun aSoundDecoderThatFailedIsNotThePicturesFailure() {
        val error = rendererError(PlaybackException.ERROR_CODE_DECODING_FAILED, MimeTypes.AUDIO_AC3)

        assertEquals(PlayerFailure.DECODER_FAILED, failureOf(error, soundPassedThrough = false))
    }

    @Test
    fun aPictureDecoderWhoseResourcesWereTakenAwayDidNotFailOnThePicture() {
        val error = rendererError(PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED, MimeTypes.VIDEO_H265)

        assertEquals(PlayerFailure.DECODER_FAILED, failureOf(error, soundPassedThrough = false))
    }

    @Test
    fun aDecoderErrorThatNamesNoFormatIsNotThePicturesFailure() {
        val error = PlaybackException("decoder", null, PlaybackException.ERROR_CODE_DECODING_FAILED)

        assertEquals(PlayerFailure.DECODER_FAILED, failureOf(error, soundPassedThrough = false))
    }

    @Test
    fun aNetworkErrorOnThePictureIsNotADecoderFailure() {
        val error = rendererError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, MimeTypes.VIDEO_H265)

        assertEquals(PlayerFailure.NETWORK, failureOf(error, soundPassedThrough = false))
    }

    private fun rendererError(code: Int, mimeType: String): ExoPlaybackException {
        val format = Format.Builder().setSampleMimeType(mimeType).build()
        return ExoPlaybackException.createForRenderer(
            IllegalStateException("decoder"),
            "renderer",
            0,
            format,
            0,
            true,
            code,
        )
    }
}
