package dev.octave.player

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCrypto
import android.media.MediaFormat
import android.net.Uri
import android.os.Looper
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowAudioTrack
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import java.nio.ByteBuffer
import java.time.Duration

private const val AC3_DECODER = "test.ac3.decoder"
private const val DTS_DECODER = "test.dts.decoder"

// One AC-3 frame decoded: 1536 samples of six 16-bit channels.
private const val DECODED_FRAME_BYTES = 1536 * 6 * 2

/**
 * Silent 5.1 sound made with ffmpeg: `surround.mkv` is four seconds of AC-3, `dts-long.mkv` twenty seconds of DTS, and
 * `ac3-dts.mkv` twenty seconds with an AC-3 track and a DTS track. A receiver is mimicked by the HDMI plug broadcast.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [PacedAudioTrack::class])
@OptIn(UnstableApi::class)
class SurroundTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        ShadowAudioTrack.addAllowedNonPcmEncoding(AudioFormat.ENCODING_AC3)
        ShadowAudioTrack.addAllowedNonPcmEncoding(AudioFormat.ENCODING_DTS)
        MediaCodecUtil.clearDecoderInfoCache()
        plugReceiver(true)
        player = VideoPlayer(context, okhttp3.OkHttpClient())
    }

    @After
    fun stop() {
        player.release()
        SilentAudioTrack.silent = emptySet()
        ShadowAudioTrack.clearAllowedNonPcmEncodings()
        ShadowMediaCodec.clearCodecs()
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
    }

    @Test
    fun passesSurroundSoundToTheReceiverAndReportsIt() {
        play()

        val sound = checkNotNull(player.state.sound)
        assertEquals(MimeTypes.AUDIO_AC3, sound.format)
        assertEquals(6, sound.channels)
        assertEquals(false, sound.atmos)
        assertNull(sound.decoder)
        assertTrue(player.state.speedLosesSurround)
    }

    @Test
    fun decodesASoundFormatTheViewerWillNotSendAsItIsAndPassesItThroughOtherwise() {
        addAc3Decoder()
        player.load(Media(film("surround.mkv"), notSentAsIs = setOf(SoundFormat.DOLBY_DIGITAL)))
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED && !player.state.switchingTrack }

        assertEquals(AC3_DECODER, player.state.sound?.decoder)

        player.load(Media(film("surround.mkv", copy = "surround-again.mkv"), notSentAsIs = setOf(SoundFormat.DTS)))
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH && !player.state.switchingTrack }
    }

    @Test
    fun keepsNormalSpeedWhereThisDeviceCannotDecodeTheSound() {
        play()

        player.setSpeed(1.5f)

        assertEquals(1f, player.state.speed)
        assertEquals(SpeedUnavailable.CANNOT_DECODE, player.state.speedUnavailable)
        assertEquals(SoundOutput.PASSED_THROUGH, player.state.sound?.output)
    }

    @Test
    fun keepsNormalSpeedForDtsPassedThroughAndSaysWhy() {
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        play("dts-long.mkv")

        player.setSpeed(1.5f)
        idle()

        assertEquals(1f, player.state.speed)
        assertEquals(SpeedUnavailable.FORMAT_PASSED_THROUGH, player.state.speedUnavailable)
        assertFalse(player.state.switchingTrack)
        assertEquals(SoundOutput.PASSED_THROUGH, player.state.sound?.output)
    }

    @Test
    fun keepsDtsAtNormalSpeedWhenTheReceiverIsSwitchedOffAndOnAgain() {
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        play("dts-long.mkv")
        player.setSpeed(1.5f)
        plugReceiver(false)
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED && !player.state.switchingTrack }
        val seen = recordStates()

        plugReceiver(true)
        waitUntil(player) { seen.any { it.switchingTrack } }
        waitUntil(player) { settled(seen) }

        assertEquals(SoundOutput.PASSED_THROUGH, player.state.sound?.output)
        assertEquals(1f, player.state.speed)
        assertTrue("another speed while passed through", seen.none(::fastWhilePassedThrough))
    }

    @Test
    fun switchingToADtsTrackAtAnotherSpeedPassesItThroughAtNormalSpeed() {
        addAc3Decoder()
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        play("ac3-dts.mkv")
        player.setSpeed(1.5f)
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED && player.state.speed == 1.5f && !player.state.switchingTrack }
        val seen = recordStates()
        val dts = player.state.audioTracks.first { !it.selected }.id

        player.selectAudio(dts)
        waitUntil(player) { settled(seen) && player.state.sound?.format == MimeTypes.AUDIO_DTS }

        assertEquals(SoundOutput.PASSED_THROUGH, player.state.sound?.output)
        assertEquals(1f, player.state.speed)
        assertTrue("another speed while passed through", seen.none(::fastWhilePassedThrough))
    }

    @Test
    fun aDtsFilmLoadedAfterAnotherSpeedPlaysPassedThroughAtNormalSpeedAndTheSpeedIsKept() {
        addAc3Decoder()
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        play()
        player.setSpeed(1.5f)
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED && player.state.speed == 1.5f && !player.state.switchingTrack }
        val seen = recordStates()

        player.load(Media(film("dts-long.mkv")))
        waitUntil(player) { settled(seen) && player.state.sound?.format == MimeTypes.AUDIO_DTS }

        assertEquals(SoundOutput.PASSED_THROUGH, player.state.sound?.output)
        assertEquals(1f, player.state.speed)
        assertEquals(SpeedUnavailable.FORMAT_PASSED_THROUGH, player.state.speedUnavailable)
        assertTrue("another speed while passed through", seen.none(::fastWhilePassedThrough))

        player.load(Media(film("surround.mkv", copy = "surround-again.mkv")))
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED && player.state.speed == 1.5f && !player.state.switchingTrack }
    }

    @Test
    fun decodesTheSoundAtOtherSpeedsAndPassesItThroughAgainAtNormalSpeed() {
        addAc3Decoder()
        play()

        player.setSpeed(1.5f)
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED && player.state.speed == 1.5f }

        assertEquals(AC3_DECODER, player.state.sound?.decoder)
        assertNull(player.state.speedUnavailable)
        assertTrue("the warning stays while decoding", player.state.speedLosesSurround)

        player.setSpeed(1f)
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH }

        assertNull(player.state.sound?.decoder)
        assertEquals(null, player.state.failure)
    }

    @Test
    fun aSpeedAskedForDuringASoundSwitchWaitsForItToEnd() {
        addAc3Decoder()
        play()
        val seen = recordStates()

        player.setSpeed(1.5f)
        player.setSpeed(1f)
        waitUntil(player) { settled(seen) && seen.any { it.sound?.output == SoundOutput.DECODED } }

        assertEquals(1f, player.state.speed)
        assertNull(player.state.failure)
        assertTrue("another speed while still passed through", seen.none { it.speed != 1f && it.sound?.output == SoundOutput.PASSED_THROUGH })
    }

    @Test
    fun goesBackToNormalSpeedAndPassthroughWhenDecodingForAnotherSpeedFails() {
        addAc3Decoder(starts = false)
        play()

        player.setSpeed(1.5f)
        waitUntil(player) { player.state.trackSwitchFailed }
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH && player.state.isPlaying }

        assertEquals(1f, player.state.speed)
        assertNull(player.state.failure)
    }

    @Test
    fun aFailedSpeedChangeGoesBackToTheSpeedBeforeItAndDropsWhatWasAskedMeanwhile() {
        addAc3Decoder(starts = false)
        play()
        val seen = recordStates()

        player.setSpeed(1.5f)
        player.setSpeed(2f)
        waitUntil(player) { player.state.trackSwitchFailed }
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH && player.state.isPlaying }
        idle()

        assertEquals(1f, player.state.speed)
        assertTrue("a speed shown that never played", seen.all { it.speed == 1f })
        assertNull(player.state.failure)
    }

    @Test
    fun releasesWhileASpeedChangeIsUnderWay() {
        addAc3Decoder()
        play()
        player.setSpeed(1.5f)
        assertTrue(player.state.switchingTrack)
        val heard = recordStates()

        player.release()
        plugReceiver(false)
        idle()

        assertTrue("heard after release: $heard", heard.isEmpty())
    }

    // A TV changing its picture mode drops its HDMI sound and brings it back, and each drop kills the sound output.
    @Test
    @Config(shadows = [DyingAudioTrack::class])
    fun keepsPlayingWhenTheSoundOutputDiesAsTheReceiverDropsAndComesBack() {
        DyingAudioTrack.reset()
        addAc3Decoder()
        play()
        val seen = recordStates()

        DyingAudioTrack.deaths = 3
        plugReceiver(false)
        plugReceiver(true)
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }
        val deathsLeft = DyingAudioTrack.deaths
        DyingAudioTrack.reset()

        assertNull(player.state.failure)
        assertTrue(seen.none { it.phase == PlayerPhase.FAILED })
        assertEquals(0, deathsLeft)
    }

    @Test
    fun keepsPlayingOnTheTvWhenTheReceiverIsSwitchedOff() {
        addAc3Decoder()
        play()

        plugReceiver(false)
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED }

        assertFalse(player.state.speedLosesSurround)
        assertNull(player.state.failure)
    }

    @Test
    @Config(shadows = [SilentAudioTrack::class])
    fun carriesOnFromTheSamePlaceWithTheSoundDecodedWhenPassedThroughItNeverPlays() {
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        SilentAudioTrack.silent = setOf(AudioFormat.ENCODING_DTS)
        val seen = recordStates()

        player.load(Media(film("dts-long.mkv"), startPositionMs = 2_000))
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH }
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED || player.state.phase == PlayerPhase.FAILED }
        val carriedOnFrom = player.positionMs()
        waitUntil(player) { player.positionMs() > 2_500 || player.state.phase == PlayerPhase.FAILED }

        assertTrue("carried on from $carriedOnFrom", carriedOnFrom in 2_000L..2_500L)
        assertTrue(player.state.isPlaying)
        assertTrue("an error shown", seen.none { it.phase == PlayerPhase.FAILED || it.trackSwitchFailed })

        SilentAudioTrack.silent = emptySet()
        player.load(Media(film("dts-long.mkv", copy = "next-film.mkv")))
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH && player.positionMs() > 500 }
    }

    // A seek opens the sound output again, so sound that has played can still fail to start there.
    @Test
    @Config(shadows = [SilentAudioTrack::class])
    fun carriesOnFromTheNewPlaceWithTheSoundDecodedWhenPassedThroughItNeverPlaysAfterASeek() {
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        player.load(Media(film("dts-long.mkv"), startPositionMs = 8_000))
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH && player.positionMs() > 8_500 }
        val seen = recordStates()

        SilentAudioTrack.silent = setOf(AudioFormat.ENCODING_DTS)
        player.seekTo(2_000)
        waitUntil(player) { player.state.sound?.output == SoundOutput.DECODED || player.state.phase == PlayerPhase.FAILED }
        val carriedOnFrom = player.positionMs()
        waitUntil(player) { player.positionMs() > 2_500 || player.state.phase == PlayerPhase.FAILED }

        assertTrue("carried on from $carriedOnFrom", carriedOnFrom in 2_000L..2_500L)
        assertTrue(player.state.isPlaying)
        assertTrue("an error shown", seen.none { it.phase == PlayerPhase.FAILED || it.trackSwitchFailed })
    }

    @Test
    @Config(shadows = [SilentAudioTrack::class])
    fun carriesOnWithAnotherTrackOfTheLanguageWhenTheTvCannotDecodeTheSoundThatNeverPlays() {
        SilentAudioTrack.silent = setOf(AudioFormat.ENCODING_AC3)
        val seen = recordStates()

        player.load(Media(film("ac3-dts.mkv", language = "eng")))
        waitUntil(player) { player.positionMs() > 500 || player.state.phase == PlayerPhase.FAILED }

        assertEquals(MimeTypes.AUDIO_DTS, player.state.sound?.format)
        assertTrue("an error shown", seen.none { it.phase == PlayerPhase.FAILED || it.trackSwitchFailed })
    }

    // The sound reopens as the receiver comes back, with nothing else to go back to.
    @Test
    @Config(shadows = [SilentAudioTrack::class])
    fun carriesOnWhenTheSoundNeverPlaysOnceTheReceiverDroppedAndCameBack() {
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        SilentAudioTrack.silent = setOf(AudioFormat.ENCODING_DTS)
        player.load(Media(film("dts-long.mkv")))
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH }
        val seen = recordStates()

        plugReceiver(false)
        plugReceiver(true)
        waitUntil(player) { player.state.switchingTrack }
        waitUntil(player) { (player.positionMs() > 1_000 && !player.state.switchingTrack) || player.state.phase == PlayerPhase.FAILED }

        assertEquals(SoundOutput.DECODED, player.state.sound?.output)
        assertTrue("an error shown", seen.none { it.phase == PlayerPhase.FAILED || it.trackSwitchFailed })
    }

    // Once a film, even where the second sound could be decoded: with more tracks, each could take over for ever.
    @Test
    @Config(shadows = [SilentAudioTrack::class])
    fun stopsWithTheMessageWhenTheTrackCarriedOnWithNeverPlaysEither() {
        addDecoder(DTS_DECODER, MimeTypes.AUDIO_DTS)
        SilentAudioTrack.silent = setOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS)
        val seen = recordStates()

        player.load(Media(film("ac3-dts.mkv", language = "eng")))
        waitUntil(player, timeoutSeconds = 60) { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.AUDIO_OUTPUT_FAILED, player.state.failure)
        assertTrue("the other track was not tried", seen.any { it.sound?.format == MimeTypes.AUDIO_DTS })
    }

    private fun play(name: String = "surround.mkv") {
        player.load(Media(film(name)))
        waitUntil(player) { player.state.sound?.output == SoundOutput.PASSED_THROUGH && !player.state.switchingTrack }
    }

    private fun recordStates(): List<PlayerState> {
        val seen = mutableListOf<PlayerState>()
        player.setListener { seen += it }
        return seen
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    // Done switching with the sound passed through; reaching the end first means the switch never settled.
    private fun settled(seen: List<PlayerState>): Boolean {
        val summary = seen.takeLast(12).map { "${it.phase}/${it.speed}/${it.sound?.format}/${it.sound?.output}/${it.switchingTrack}" }
        assertTrue("never settled: $summary", player.state.phase != PlayerPhase.ENDED)
        return player.state.sound?.output == SoundOutput.PASSED_THROUGH && !player.state.switchingTrack
    }

    private fun fastWhilePassedThrough(state: PlayerState) = state.speed != 1f && state.sound?.output == SoundOutput.PASSED_THROUGH

    // The clips name no language; [language] is written over Matroska's "und".
    private fun film(name: String, copy: String = name, language: String = "und"): String {
        val file = folder.newFile(copy)
        val clip = checkNotNull(javaClass.getResourceAsStream("/$name")).use { it.readBytes() }
        file.writeBytes(clip.toString(Charsets.ISO_8859_1).replace("\u0083und", "\u0083$language").toByteArray(Charsets.ISO_8859_1))
        return Uri.fromFile(file).toString()
    }

    @Suppress("DEPRECATION")
    private fun plugReceiver(on: Boolean) {
        val plug = Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, if (on) 1 else 0)
            .putExtra(AudioManager.EXTRA_ENCODINGS, intArrayOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_DTS))
            .putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 8)
        context.sendStickyBroadcast(plug)
    }

    // A decoder that turns each AC-3 frame into the same length of silence, or one that cannot start.
    private fun addAc3Decoder(starts: Boolean = true) = addDecoder(AC3_DECODER, MimeTypes.AUDIO_AC3, starts)

    private fun addDecoder(name: String, mime: String, starts: Boolean = true) {
        val format = MediaFormat.createAudioFormat(mime, 48_000, 6)
        val capabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(name).setCapabilities(capabilities).build())
        ShadowMediaCodec.addDecoder(name, ShadowMediaCodec.CodecConfig(64 * 1024, DECODED_FRAME_BYTES, Silence(starts)))
        MediaCodecUtil.clearDecoderInfoCache()
    }
}

private class Silence(private val starts: Boolean) : ShadowMediaCodec.CodecConfig.Codec {
    override fun onConfigured(format: MediaFormat?, surface: Surface?, crypto: MediaCrypto?, flags: Int) = check(starts)

    override fun process(input: ByteBuffer, output: ByteBuffer) {
        input.position(input.limit())
        while (output.hasRemaining()) output.put(0)
    }
}
