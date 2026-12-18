package dev.octave.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioTrack
import org.robolectric.shadows.ShadowLog
import java.nio.ByteBuffer

/**
 * A sound system that says it takes Dolby Digital, DTS and DTS-HD as they are, mimicked by the HDMI plug broadcast.
 * A Shield sent DTS-HD toward a soundbar that takes the DTS core at most, and its sound never started.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [SilentAudioTrack::class])
@OptIn(UnstableApi::class)
class DtsHdTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun start() {
        listOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS, AudioFormat.ENCODING_DTS_HD)
            .forEach(ShadowAudioTrack::addAllowedNonPcmEncoding)
        val plug = Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
            .putExtra(AudioManager.EXTRA_ENCODINGS, intArrayOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS, AudioFormat.ENCODING_DTS_HD))
            .putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 8)
        context.sendStickyBroadcast(plug)
    }

    @After
    fun stop() {
        ShadowAudioTrack.clearAllowedNonPcmEncodings()
        SilentAudioTrack.silent = false
    }

    @Test
    fun decodesDtsHdThoughTheSoundSystemSaysItTakesItAndPassesTheRestThrough() {
        val output = DefaultAudioSink.Builder(context).build()
        val sink = SurroundSink(output) {}

        assertEquals("the sound system says so", AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, output.getFormatSupport(sound(MimeTypes.AUDIO_DTS_HD)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(sound(MimeTypes.AUDIO_DTS_HD)))
        assertEquals(false, sink.passesThrough(MimeTypes.AUDIO_DTS_HD))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(sound(MimeTypes.AUDIO_DTS)))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(sound(MimeTypes.AUDIO_AC3)))
        output.release()
    }

    @Test
    fun passesDtsHdAsItIsOnlyOnceTheViewerChoosesIt() {
        val output = DefaultAudioSink.Builder(context).build()
        val sink = SurroundSink(output) {}

        sink.refused = SoundFormat.DTS.mimeTypes
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(sound(MimeTypes.AUDIO_DTS_HD)))
        assertEquals(true, sink.passesThrough(MimeTypes.AUDIO_DTS_HD))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(sound(MimeTypes.AUDIO_DTS)))
        output.release()
    }

    // Media3 stops a film whose sound never moves; passed through, that is the sound output failing.
    @Test
    fun aFilmWhosePassedThroughSoundNeverPlaysStopsAsTheSoundOutputAndSaysSoWithoutItsLink() {
        SilentAudioTrack.silent = true
        val player = VideoPlayer(context, okhttp3.OkHttpClient())
        val link = film("dts-long.mkv")
        player.load(Media(link))

        waitUntil(player, timeoutSeconds = 60) { player.state.phase == PlayerPhase.FAILED || player.state.phase == PlayerPhase.ENDED }
        player.release()

        assertEquals("${player.state.phase} ${player.positionMs()}", PlayerFailure.AUDIO_OUTPUT_FAILED, player.state.failure)
        val logged = ShadowLog.getLogsForTag(LOG_TAG).map { it.msg }
        assertTrue(
            "$logged",
            logged.any { "ERROR_CODE_TIMEOUT" in it && "StuckPlayerException" in it && "audio/vnd.dts passed through" in it },
        )
        assertFalse(logged.any { "dts-long.mkv" in it || "file:" in it })
    }

    private fun sound(mime: String): Format = Format.Builder().setSampleMimeType(mime).setChannelCount(6).setSampleRate(48_000).build()

    // `dts-long.mkv` is twenty seconds of silent 5.1 DTS, made with ffmpeg: longer than the output holds.
    private fun film(name: String): String {
        val file = folder.newFile(name)
        checkNotNull(javaClass.getResourceAsStream("/$name")).use { input -> file.outputStream().use(input::copyTo) }
        return Uri.fromFile(file).toString()
    }
}

/**
 * A sound output that plays as fast as the test moves the clock; while [silent] it never plays, as the Shield's did, so
 * it takes writes only until it is full.
 */
@Implements(AudioTrack::class)
class SilentAudioTrack : PacedAudioTrack() {
    private var held = 0

    @Implementation
    override fun getPlaybackHeadPosition(): Int {
        if (silent) return 0
        return super.getPlaybackHeadPosition()
    }

    @Implementation
    override fun native_write_native_bytes(buffer: ByteBuffer, position: Int, sizeInBytes: Int, format: Int, blocking: Boolean): Int {
        if (!silent) return super.native_write_native_bytes(buffer, position, sizeInBytes, format, blocking)
        val taken = sizeInBytes.coerceAtMost(FULL_BYTES - held)
        held += taken
        return taken
    }

    companion object {
        private const val FULL_BYTES = 64 * 1024

        @Volatile
        var silent = false
    }
}
