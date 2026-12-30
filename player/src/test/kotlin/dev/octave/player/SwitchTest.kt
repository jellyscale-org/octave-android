package dev.octave.player

import android.content.Context
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCrypto
import android.media.MediaFormat
import android.net.Uri
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import java.nio.ByteBuffer

private const val BROKEN_DECODER = "test.broken.decoder"

/** `switch.mkv` is four seconds of silence: mono PCM, stereo PCM, then AC-3 5.1 sound. Made with ffmpeg. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [PacedAudioTrack::class])
@OptIn(UnstableApi::class)
class SwitchTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        player = VideoPlayer(context, okhttp3.OkHttpClient())
    }

    @After
    fun stop() {
        StereoDiesOnCue.dies = false
        player.release()
        ShadowMediaCodec.clearCodecs()
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Test
    fun saysASwitchIsUnderWayAndThenThatItFailedWithTheOldSoundPlayingOn() {
        addBrokenAc3Decoder(BrokenWhileDecoding)
        player.load(Media(film()))
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (mono, _, surround) = player.state.audioTracks

        player.selectAudio(surround.id)
        assertTrue(player.state.switchingTrack)
        waitUntil(player) { player.state.trackSwitchFailed }
        waitUntil(player) { player.state.isPlaying }

        assertNull(player.state.failure)
        assertEquals(mono.id, player.state.audioTracks.single { it.selected }.id)
        assertEquals(MimeTypes.AUDIO_RAW, player.state.sound?.format)
        assertEquals(surround.id, player.state.failedAudioId)
    }

    // Stereo plays, but is still on trial when AC-3 is asked for and can't decode: the film goes back to stereo, the
    // last sound that worked, which stays on trial, so when its output then dies the film goes back to mono.
    @Test
    @Config(shadows = [StereoDiesOnCue::class])
    fun aSecondSwitchThatFailsGoesBackToTheLastSoundStillOnTrial() {
        addBrokenAc3Decoder(BrokenWhileDecoding)
        player.load(Media(film()))
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (mono, stereo, surround) = player.state.audioTracks
        player.selectAudio(stereo.id)
        waitUntil(player) { !player.state.switchingTrack && player.state.isPlaying }

        player.selectAudio(surround.id)
        waitUntil(player) { player.state.trackSwitchFailed }
        waitUntil(player) { player.state.isPlaying }
        assertEquals(stereo.id, player.state.audioTracks.single { it.selected }.id)
        assertEquals(surround.id, player.state.failedAudioId)

        // The short film has written all its sound by now: from the start, stereo writes again, still on trial.
        StereoDiesOnCue.dies = true
        player.seekTo(0)
        waitUntil(player) { player.state.audioTracks.singleOrNull { it.selected }?.id == mono.id && player.state.isPlaying }

        assertNull(player.state.failure)
        assertEquals(stereo.id, player.state.failedAudioId)
    }

    // A fault Media3 can't place, with no format to blame, still undoes the switch but says no sound track failed.
    @Test
    fun aSwitchUndoneByAFaultNotOfTheSoundNamesNoFailedTrack() {
        addBrokenAc3Decoder(FaultsWhileDecoding)
        player.load(Media(film()))
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (mono, _, surround) = player.state.audioTracks

        player.selectAudio(surround.id)
        waitUntil(player) { player.state.trackSwitchFailed }
        waitUntil(player) { player.state.isPlaying }

        assertNull(player.state.failure)
        assertEquals(mono.id, player.state.audioTracks.single { it.selected }.id)
        assertNull(player.state.failedAudioId)
    }

    @Test
    fun aSwitchWhilePausedEndsAndALaterFailureGoesBackToIt() {
        addBrokenAc3Decoder(BrokenAtStart)
        player.load(Media(film()))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (_, stereo, surround) = player.state.audioTracks

        player.selectAudio(stereo.id)
        waitUntil(player) { !player.state.switchingTrack }
        assertFalse(player.state.trackSwitchFailed)

        player.selectAudio(surround.id)
        waitUntil(player) { player.state.trackSwitchFailed }
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.audioTracks.any { it.selected } }

        assertEquals(stereo.id, player.state.audioTracks.single { it.selected }.id)
        assertEquals(surround.id, player.state.failedAudioId)
        assertNull(player.state.failure)
        player.play()
        waitUntil(player) { player.state.isPlaying }
    }

    @Test
    fun audioAndSpeedRequestedDuringASwitchBothApplyWithoutChangingSpeedMidSwitch() {
        val seen = mutableListOf<PlayerState>()
        player.setListener { seen += it }
        player.load(Media(film()))
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (mono, stereo, _) = player.state.audioTracks

        player.selectAudio(stereo.id)
        assertTrue(player.state.switchingTrack)
        player.selectAudio(mono.id)
        player.setSpeed(1.5f)
        waitUntil(player) { !player.state.switchingTrack && player.state.speed == 1.5f && player.state.isPlaying }

        assertNull(player.state.failure)
        assertEquals(mono.id, player.state.audioTracks.single { it.selected }.id)
        assertEquals(1.5f, player.state.speed)
        assertTrue("speed changed mid-switch", seen.none { it.switchingTrack && it.speed != 1f })
    }

    private fun film(): String {
        val file = folder.newFile("switch.mkv")
        javaClass.getResourceAsStream("/switch.mkv")!!.use { input -> file.outputStream().use(input::copyTo) }
        return Uri.fromFile(file).toString()
    }

    private fun addBrokenAc3Decoder(decoder: ShadowMediaCodec.CodecConfig.Codec) {
        val format = MediaFormat.createAudioFormat(MimeTypes.AUDIO_AC3, 48_000, 6)
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(BROKEN_DECODER).setCapabilities(capabilities).build())
        ShadowMediaCodec.addDecoder(BROKEN_DECODER, ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 1024, decoder))
        MediaCodecUtil.clearDecoderInfoCache()
    }
}

// Throws as a device's decoder does: the platform's codec error, which Media3 tells apart from a fault of its own.
private object BrokenWhileDecoding : ShadowMediaCodec.CodecConfig.Codec {
    override fun process(input: ByteBuffer, output: ByteBuffer): Unit = throw codecError()
}

// Throws as no platform codec does: Media3 reports it as its own unexpected fault, with no format.
private object FaultsWhileDecoding : ShadowMediaCodec.CodecConfig.Codec {
    override fun process(input: ByteBuffer, output: ByteBuffer) = error("fault")
}

private fun codecError(): MediaCodec.CodecException {
    val make = MediaCodec.CodecException::class.java.getDeclaredConstructor(Int::class.java, Int::class.java, String::class.java)
    make.isAccessible = true
    return make.newInstance(0, 0, "broken")
}

private object BrokenAtStart : ShadowMediaCodec.CodecConfig.Codec {
    override fun onConfigured(format: MediaFormat?, surface: Surface?, crypto: MediaCrypto?, flags: Int) = error("broken")

    override fun process(input: ByteBuffer, output: ByteBuffer) = Unit
}

/** A sound output on which stereo plays until the test says it dies; then it never takes stereo again. Mono plays. */
@Implements(AudioTrack::class)
class StereoDiesOnCue : PacedAudioTrack() {
    @RealObject
    private lateinit var output: AudioTrack

    @Implementation
    override fun native_write_native_bytes(buffer: ByteBuffer, position: Int, sizeInBytes: Int, format: Int, blocking: Boolean): Int {
        if (dies && output.channelCount == 2) return AudioTrack.ERROR_DEAD_OBJECT
        return super.native_write_native_bytes(buffer, position, sizeInBytes, format, blocking)
    }

    companion object {
        @Volatile
        var dies = false
    }
}
