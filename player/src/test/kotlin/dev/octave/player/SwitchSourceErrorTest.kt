package dev.octave.player

import android.media.AudioTrack
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.BufferedSink
import org.junit.After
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
import org.robolectric.annotation.RealObject
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val NOT_FOUND = 404
private const val PARTIAL = 206
private const val CUT_WAIT_SECONDS = 30L
private const val PAST_THE_CUT_MS = 3_000L

/**
 * The server stops sending the film while a new sound track is still being switched to: the sound isn't what failed,
 * so no sound track is said to have failed. `switch.mkv` is four seconds of silence: mono PCM, stereo PCM, then AC-3
 * 5.1 sound. The server holds back the film's second half until the test cuts it off; asked again, it refuses, so a seek past
 * the cut finds no film.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [StereoHeldBack::class])
class SwitchSourceErrorTest {
    private val server = MockWebServer()
    private val cut = CountDownLatch(1)
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        val film = javaClass.getResourceAsStream("/switch.mkv")!!.use { it.readBytes() }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (cut.count == 0L) return MockResponse.Builder().code(NOT_FOUND).build()
                val from = request.headers["Range"]?.substringAfter("bytes=")?.substringBefore("-")?.toIntOrNull() ?: 0
                return MockResponse.Builder()
                    .code(PARTIAL)
                    .addHeader("Content-Range", "bytes $from-${film.size - 1}/${film.size}")
                    .body(HeldAtHalf(film, from, cut))
                    .build()
            }
        }
        server.start()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), OkHttpClient())
    }

    @After
    fun stop() {
        cut.countDown()
        player.release()
        server.close()
    }

    @Test
    fun aFilmCutOffDuringASoundSwitchSaysNoSoundTrackFailed() {
        player.load(Media(server.url("/media/switch.mkv").toString()))
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.sound != null }
        val (_, stereo, _) = player.state.audioTracks

        player.selectAudio(stereo.id)
        assertTrue(player.state.switchingTrack)
        cut.countDown()
        player.seekTo(PAST_THE_CUT_MS)
        waitUntil(player) { player.state.phase == PlayerPhase.FAILED }

        assertNull(player.state.failedAudioId)
    }
}

/**
 * The film from [from]: what lies past its middle at once, and what lies before only up to the middle, then nothing
 * until [cut], then a dropped connection.
 */
private class HeldAtHalf(private val film: ByteArray, private val from: Int, private val cut: CountDownLatch) : MockResponseBody {
    override val contentLength = (film.size - from).toLong()

    override fun writeTo(sink: BufferedSink) {
        val half = film.size / 2
        if (from >= half) {
            sink.write(film, from, film.size - from)
            return
        }
        sink.write(film, from, half - from)
        sink.flush()
        cut.await(CUT_WAIT_SECONDS, TimeUnit.SECONDS)
        throw IOException("cut off")
    }
}

/** A sound output on which stereo is taken but never plays, so a switch to it stays under way. Mono plays. */
@Implements(AudioTrack::class)
class StereoHeldBack : PacedAudioTrack() {
    @RealObject
    private lateinit var output: AudioTrack

    @Implementation
    override fun getPlaybackHeadPosition(): Int {
        if (output.channelCount == 2) return 0
        return super.getPlaybackHeadPosition()
    }
}
