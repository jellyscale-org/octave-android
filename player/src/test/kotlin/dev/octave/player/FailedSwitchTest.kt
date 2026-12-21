package dev.octave.player

import android.media.AudioTrack
import android.net.Uri
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.nio.ByteBuffer

/**
 * A sound switched to can start, and only then lose its output for good, as an HDMI output that drops a format it took
 * a moment before. `switch.mkv` is four seconds of silence: mono PCM, stereo PCM, then AC-3 5.1 sound.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [StereoOutputDies::class])
class FailedSwitchTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val seen = mutableListOf<PlayerState>()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        StereoOutputDies.broke = false
        player = VideoPlayer(RuntimeEnvironment.getApplication(), okhttp3.OkHttpClient())
        player.setListener { seen += it }
    }

    @After
    fun stop() = player.release()

    @Test
    fun aSoundThatStartsAndThenLosesItsOutputGoesBackToTheSoundBeforeAndPlaysOn() {
        player.load(Media(film()))
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (mono, stereo, _) = player.state.audioTracks

        player.selectAudio(stereo.id)
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }

        assertTrue("the stereo sound started", seen.any { !it.switchingTrack && it.audioTracks.any { track -> track.id == stereo.id && track.selected } })
        assertNull(player.state.failure)
        assertTrue(seen.none { it.phase == PlayerPhase.FAILED })
        assertTrue(player.state.trackSwitchFailed)
        assertEquals(stereo.id, player.state.failedAudioId)
        assertEquals(mono.id, player.state.audioTracks.single { it.selected }.id)
    }

    private fun film(): String {
        val file = folder.newFile("switch.mkv")
        javaClass.getResourceAsStream("/switch.mkv")!!.use { input -> file.outputStream().use(input::copyTo) }
        return Uri.fromFile(file).toString()
    }
}

// A tenth of a second of the film's 8 kHz sound, and what the output holds: half a second, so it is still taking sound
// once it has played that tenth.
private const val PLAYS_FRAMES = 800
private const val HOLDS_FRAMES = 4_000
private const val STEREO_FRAME_BYTES = 4

/** A sound output on which stereo plays a moment, then dies, and never takes stereo again. Mono plays on. */
@Implements(AudioTrack::class)
class StereoOutputDies : PacedAudioTrack() {
    @RealObject
    private lateinit var output: AudioTrack

    private var writtenFrames = 0

    @Implementation
    override fun native_write_native_bytes(buffer: ByteBuffer, position: Int, sizeInBytes: Int, format: Int, blocking: Boolean): Int {
        if (output.channelCount != 2) return super.native_write_native_bytes(buffer, position, sizeInBytes, format, blocking)
        val played = playbackHeadPosition
        if (broke || played >= PLAYS_FRAMES) {
            broke = true
            return AudioTrack.ERROR_DEAD_OBJECT
        }
        val roomBytes = (HOLDS_FRAMES - (writtenFrames - played)) * STEREO_FRAME_BYTES
        val taken = super.native_write_native_bytes(buffer, position, sizeInBytes.coerceAtMost(roomBytes), format, blocking)
        writtenFrames += taken.coerceAtLeast(0) / STEREO_FRAME_BYTES
        return taken
    }

    companion object {
        // Written to only from the player's playback thread.
        @Volatile
        var broke = false
    }
}
