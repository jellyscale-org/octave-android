package dev.octave.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.video.VideoRendererEventListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder

// The first two seconds of a quiet opening, measured in a film whose TrueHD never started on a Shield.
private const val TWO_QUIET_SECONDS_BYTES = 221_370

/**
 * Android 11 starts sound passed through only once its whole buffer is full, and a film heavy on picture is sure to
 * load only two seconds ahead, so a larger buffer never fills and the film stands still.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@OptIn(UnstableApi::class)
class SoundBufferTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun start() {
        val encodings = intArrayOf(AudioFormat.ENCODING_DOLBY_TRUEHD, AudioFormat.ENCODING_DTS_HD)
        encodings.forEach(ShadowAudioTrack::addAllowedNonPcmEncoding)
        val plug = Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
            .putExtra(AudioManager.EXTRA_ENCODINGS, encodings)
            .putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 8)
        context.sendStickyBroadcast(plug)
    }

    @After
    fun stop() = ShadowAudioTrack.clearAllowedNonPcmEncodings()

    @Test
    fun twoQuietSecondsFillTheBufferOfLosslessSoundPassedThrough() {
        for (mime in listOf(MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_DTS_HD)) {
            val bytes = bufferBytes(playerSink(), sound(mime))
            assertTrue("$mime waits for $bytes bytes", bytes <= TWO_QUIET_SECONDS_BYTES)
        }
    }

    @Test
    fun decodedSoundKeepsMedia3sBuffer() {
        val decoded = sound(MimeTypes.AUDIO_RAW).buildUpon().setPcmEncoding(C.ENCODING_PCM_16BIT).build()

        assertEquals(bufferBytes(DefaultAudioSink.Builder(context).build(), decoded), bufferBytes(playerSink(), decoded))
    }

    private fun playerSink(): AudioSink {
        val renderers = SurroundRenderers(context, Decoders(context, Screen(context)), onOutputChanged = {})
        val nothing = object : VideoRendererEventListener, AudioRendererEventListener {}
        renderers.createRenderers(Handler(Looper.getMainLooper()), nothing, nothing, {}, {})
        return checkNotNull(renderers.sink).also { it.notSentAsIs = emptySet() }
    }

    private fun bufferBytes(sink: AudioSink, format: Format): Int {
        var bytes: Int? = null
        sink.setListener(object : AudioSink.Listener {
            override fun onPositionDiscontinuity() = Unit

            override fun onUnderrun(bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) = Unit

            override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = Unit

            override fun onAudioTrackInitialized(audioTrackConfig: AudioSink.AudioTrackConfig) {
                bytes = audioTrackConfig.bufferSize
            }
        })
        sink.configure(format, 0, null)
        sink.handleBuffer(ByteBuffer.allocateDirect(1_024).order(ByteOrder.nativeOrder()), 0, 1)
        sink.release()
        return checkNotNull(bytes)
    }

    private fun sound(mime: String): Format = Format.Builder().setSampleMimeType(mime).setChannelCount(8).setSampleRate(48_000).build()
}
