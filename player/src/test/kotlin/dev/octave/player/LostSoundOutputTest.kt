package dev.octave.player

import android.media.AudioTrack
import android.os.SystemClock
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.nio.ByteBuffer

private const val LONG_FILM = "/media/long-film.wav"

/**
 * A TV that changes its picture mode, as for Dolby Vision or the film's frame rate, can drop and restore its HDMI
 * sound several times within a second. Each drop kills the sound output the player writes to.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [DyingAudioTrack::class])
class LostSoundOutputTest {
    private val server = MockWebServer()
    private val seen = mutableListOf<PlayerState>()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        DyingAudioTrack.reset()
        server.dispatcher = object : Dispatcher() {
            private val film = wav(seconds = 4)
            private val longFilm = wav(seconds = 125)

            override fun dispatch(request: RecordedRequest): MockResponse {
                val asked = if (request.url.encodedPath == LONG_FILM) longFilm else film
                return MockResponse.Builder().body(Buffer().write(asked)).build()
            }
        }
        server.start()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), OkHttpClient())
        player.setListener { seen += it }
    }

    @After
    fun stop() {
        player.release()
        server.close()
        DyingAudioTrack.reset()
    }

    @Test
    fun keepsPlayingWhenTheSoundOutputDropsSeveralTimesInARow() {
        DyingAudioTrack.deaths = 3
        play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }

        assertNull(player.state.failure)
        assertEquals(PlayerPhase.ENDED, player.state.phase)
        assertTrue(seen.none { it.phase == PlayerPhase.FAILED })
        assertEquals(0, DyingAudioTrack.deaths)
    }

    // A TV can take seconds to bring its HDMI sound back. Until then every sound output opened dies like the first.
    @Test
    fun keepsPlayingWhenTheSoundStaysAwayForTwoSeconds() {
        DyingAudioTrack.diesForMs = 2_000
        play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }

        assertNull(player.state.failure)
        assertEquals(PlayerPhase.ENDED, player.state.phase)
        assertTrue(seen.none { it.phase == PlayerPhase.FAILED || it.phase == PlayerPhase.IDLE })
    }

    @Test
    fun failsWithTheSoundOutputWhenItNeverComesBack() {
        DyingAudioTrack.deaths = Int.MAX_VALUE
        play()
        waitUntil(player) { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.AUDIO_OUTPUT_FAILED, player.state.failure)
        assertTrue(player.state.soundFailed)
    }

    // A new playback of the same film starts where the one before it stood. How long a trial lasts: SoundTrialTest.
    @Test
    fun theSoundOfAFilmStartedLateAndMovedOnIsOnTrial() {
        player.load(Media(server.url(LONG_FILM).toString(), startPositionMs = 2 * SOUND_TRIAL_MS))
        waitUntil(player) { player.positionMs() > 2 * SOUND_TRIAL_MS }
        assertTrue(player.soundOnTrial())

        player.seekTo(4 * SOUND_TRIAL_MS)
        waitUntil(player) { player.positionMs() > 4 * SOUND_TRIAL_MS }
        assertTrue(player.soundOnTrial())
    }

    private fun play() = player.load(Media(server.url("/media/film.wav").toString()))
}

/**
 * A sound output that takes the first write, then dies, as on an HDMI drop, on the next [deaths] writes, or on every
 * write for [diesForMs] from the first that died.
 */
@Implements(AudioTrack::class)
class DyingAudioTrack : PacedAudioTrack() {
    @Implementation
    override fun native_write_native_bytes(buffer: ByteBuffer, position: Int, sizeInBytes: Int, format: Int, blocking: Boolean): Int {
        val dies = healthyWrites == 0 && (deaths > 0 || away())
        if (!dies) {
            healthyWrites = (healthyWrites - 1).coerceAtLeast(0)
            return super.native_write_native_bytes(buffer, position, sizeInBytes, format, blocking)
        }
        deaths = (deaths - 1).coerceAtLeast(0)
        return AudioTrack.ERROR_DEAD_OBJECT
    }

    companion object {
        // Written to only from the player's playback thread.
        @Volatile
        var deaths = 0

        @Volatile
        var diesForMs = 0L

        @Volatile
        private var backAtMs: Long? = null

        @Volatile
        private var healthyWrites = 1

        private fun away(): Boolean {
            if (diesForMs == 0L) return false
            val now = SystemClock.uptimeMillis()
            return now < (backAtMs ?: (now + diesForMs).also { backAtMs = it })
        }

        fun reset() {
            deaths = 0
            diesForMs = 0
            backAtMs = null
            healthyWrites = 1
        }
    }
}
