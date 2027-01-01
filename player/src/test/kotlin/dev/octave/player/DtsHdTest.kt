package dev.octave.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Looper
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
import org.robolectric.Shadows.shadowOf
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
        soundSystemTakes(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS, AudioFormat.ENCODING_DTS_HD)
    }

    private fun soundSystemTakes(vararg encodings: Int) {
        val plug = Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
            .putExtra(AudioManager.EXTRA_ENCODINGS, encodings)
            .putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 8)
        context.sendStickyBroadcast(plug)
    }

    private fun sinkOf(output: AudioSink, notSentAsIs: Set<SoundFormat>, onlyReported: Boolean) =
        SurroundSink(output, { reportedSound(context) }) {}.also {
            it.notSentAsIs = notSentAsIs
            it.onlyReported = onlyReported
        }

    private fun SurroundSink.passes(mime: String) = getFormatSupport(sound(mime)) == AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY

    @After
    fun stop() {
        ShadowAudioTrack.clearAllowedNonPcmEncodings()
        SilentAudioTrack.silent = emptySet()
    }

    @Test
    fun decodesDtsHdThoughTheSoundSystemSaysItTakesItAndPassesTheRestThrough() {
        val output = DefaultAudioSink.Builder(context).build()
        val sink = sinkOf(output, DECODED_UNLESS_CHOSEN, onlyReported = false)

        assertEquals("the sound system says so", AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, output.getFormatSupport(sound(MimeTypes.AUDIO_DTS_HD)))
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(sound(MimeTypes.AUDIO_DTS_HD)))
        assertEquals(false, sink.passesThrough(MimeTypes.AUDIO_DTS_HD))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(sound(MimeTypes.AUDIO_DTS)))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(sound(MimeTypes.AUDIO_AC3)))
        output.release()
    }

    @Test
    fun passesDtsHdAsItIsOnlyOnceTheViewerChoosesItAndTheSoundSystemReportsIt() {
        val output = DefaultAudioSink.Builder(context).build()
        val sink = sinkOf(output, setOf(SoundFormat.DTS), onlyReported = true)

        assertTrue(sink.passes(MimeTypes.AUDIO_DTS_HD))
        assertEquals(true, sink.passesThrough(MimeTypes.AUDIO_DTS_HD))
        assertFalse(sink.passes(MimeTypes.AUDIO_DTS))
        output.release()
    }

    // Media3 hands DTS-HD to a sound system that takes the DTS core as that core, which is what a Shield's soundbar
    // never started; a format the sound system doesn't report is decoded here, and the core stays untouched.
    @Test
    fun decodesDtsHdWhereTheSoundSystemReportsOnlyDtsEvenThoughMedia3WouldSendItsCore() {
        soundSystemTakes(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS)
        val output = DefaultAudioSink.Builder(context).build()
        val sink = sinkOf(output, notSentAsIs = emptySet(), onlyReported = true)

        assertEquals("Media3's fallback", AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, output.getFormatSupport(sound(MimeTypes.AUDIO_DTS_HD)))
        assertFalse(sink.passes(MimeTypes.AUDIO_DTS_HD))
        assertFalse(sink.passes(MimeTypes.AUDIO_DTS_EXPRESS))
        assertFalse("DTS:X would be sent as its core", sink.passes(MimeTypes.AUDIO_DTS_UHD_P2))
        assertTrue(sink.passes(MimeTypes.AUDIO_DTS))
        assertTrue(sink.passes(MimeTypes.AUDIO_AC3))
        output.release()
    }

    @Test
    fun passesDtsHdAndTheCoreWhereTheSoundSystemReportsBothAndTheViewerLeavesThemOn() {
        val output = DefaultAudioSink.Builder(context).build()
        val sink = sinkOf(output, notSentAsIs = emptySet(), onlyReported = true)

        assertTrue(sink.passes(MimeTypes.AUDIO_DTS_HD))
        assertTrue(sink.passes(MimeTypes.AUDIO_DTS))
        assertFalse("DTS:X is not reported, though its core is", sink.passes(MimeTypes.AUDIO_DTS_UHD_P2))
        output.release()
    }

    // DTS:X has no switch: it is sent as it is only where the sound system reports it and DTS is left on.
    @Test
    fun passesDtsXOnlyWhereTheSoundSystemReportsItAndTheViewerLeavesDtsOn() {
        ShadowAudioTrack.addAllowedNonPcmEncoding(AudioFormat.ENCODING_DTS_UHD_P2)
        soundSystemTakes(AudioFormat.ENCODING_DTS, AudioFormat.ENCODING_DTS_HD, AudioFormat.ENCODING_DTS_UHD_P2)
        val output = DefaultAudioSink.Builder(context).build()

        assertTrue(sinkOf(output, notSentAsIs = emptySet(), onlyReported = true).passes(MimeTypes.AUDIO_DTS_UHD_P2))
        assertFalse(sinkOf(output, setOf(SoundFormat.DTS), onlyReported = true).passes(MimeTypes.AUDIO_DTS_UHD_P2))
        output.release()
    }

    // With DTS off, no stream may reach the DTS core by falling back, whether or not DTS-HD is reported.
    @Test
    fun decodesEveryDtsStreamThatWouldFallBackToTheCoreOnceTheViewerTurnsDtsOff() {
        val output = DefaultAudioSink.Builder(context).build()
        val sink = sinkOf(output, setOf(SoundFormat.DTS), onlyReported = true)

        assertFalse(sink.passes(MimeTypes.AUDIO_DTS))
        assertFalse(sink.passes(MimeTypes.AUDIO_DTS_UHD_P2))
        assertTrue("DTS-HD is its own format, reported and on", sink.passes(MimeTypes.AUDIO_DTS_HD))

        soundSystemTakes(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS)
        assertFalse(sink.passes(MimeTypes.AUDIO_DTS_HD))
        assertFalse(sink.passes(MimeTypes.AUDIO_DTS_EXPRESS))
        output.release()
    }

    // A receiver switched on or off while Settings shows must change what Settings reads.
    @Test
    fun saysWhenTheSoundOutputChangesUntilItIsClosed() {
        var changes = 0
        val watch = watchSoundOutput(context) { changes++ }

        soundSystemTakes(AudioFormat.ENCODING_AC3)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("$changes", changes > 0)

        val heard = changes
        watch.close()
        soundSystemTakes(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(heard, changes)
    }

    // Media3 stops a film whose sound never moves; passed through, that is the sound output failing.
    @Test
    fun aFilmWhosePassedThroughSoundNeverPlaysStopsAsTheSoundOutputAndSaysSoWithoutItsLink() {
        SilentAudioTrack.silent = setOf(AudioFormat.ENCODING_DTS)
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
 * A sound output that plays as fast as the test moves the clock. Sound in the [silent] encodings never plays, as the
 * Shield's did, so it takes writes only until it is full.
 */
@Implements(AudioTrack::class)
class SilentAudioTrack : PacedAudioTrack() {
    private var held = 0

    @Implementation
    override fun getPlaybackHeadPosition(): Int {
        if (track.audioFormat in silent) return 0
        return super.getPlaybackHeadPosition()
    }

    @Implementation
    override fun native_write_native_bytes(buffer: ByteBuffer, position: Int, sizeInBytes: Int, format: Int, blocking: Boolean): Int {
        if (track.audioFormat !in silent) return super.native_write_native_bytes(buffer, position, sizeInBytes, format, blocking)
        val taken = sizeInBytes.coerceAtMost(FULL_BYTES - held)
        held += taken
        return taken
    }

    companion object {
        private const val FULL_BYTES = 64 * 1024

        @Volatile
        var silent = emptySet<Int>()
    }
}
