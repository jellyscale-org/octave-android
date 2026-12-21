package dev.octave.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack

/**
 * Sound formats the viewer chose to send as they are, on a sound system that takes Dolby Digital and TrueHD, mimicked by
 * the HDMI plug broadcast. What the sound output reports when read afresh is handed in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(UnstableApi::class)
class ChosenSoundTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun start() {
        listOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DOLBY_TRUEHD).forEach(ShadowAudioTrack::addAllowedNonPcmEncoding)
        val plug = Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
            .putExtra(AudioManager.EXTRA_ENCODINGS, intArrayOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DOLBY_TRUEHD))
            .putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 8)
        context.sendStickyBroadcast(plug)
    }

    @After
    fun stop() = ShadowAudioTrack.clearAllowedNonPcmEncodings()

    // Choosing the formats must never make sound worse than Automatic, which goes by Media3's own reading of the sound
    // output, taken once and again when Media3 hears it change. The chosen formats went by a reading taken afresh at
    // each check, so wherever the two differed, TrueHD was decoded though Automatic sent it as it is.
    @Test
    fun sendsTrueHdAsItIsWhereverAutomaticWouldThoughTheOutputReadAfreshSaysOtherwise() {
        val output = DefaultAudioSink.Builder(context).build()
        val readAfresh = ReportedSound(setOf(SoundFormat.DOLBY_DIGITAL), dtsX = false)
        val automatic = SurroundSink(output, { readAfresh }) {}
        val chosen = SurroundSink(output, { readAfresh }) {}.also {
            it.notSentAsIs = emptySet()
            it.onlyReported = true
        }

        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, automatic.getFormatSupport(sound(MimeTypes.AUDIO_TRUEHD)))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, chosen.getFormatSupport(sound(MimeTypes.AUDIO_TRUEHD)))
        assertEquals(true, chosen.passesThrough(MimeTypes.AUDIO_TRUEHD))
        output.release()
    }

    private fun sound(mime: String): Format = Format.Builder().setSampleMimeType(mime).setChannelCount(8).setSampleRate(48_000).build()
}
