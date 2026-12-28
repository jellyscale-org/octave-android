package dev.octave.player

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

private val SOUND_THAT_STOPS_EARLY = """
    #EXTM3U
    #EXT-X-VERSION:3
    #EXT-X-TARGETDURATION:2
    #EXT-X-PLAYLIST-TYPE:VOD
    #EXTINF:2.016000,
    seg0.ts
    #EXT-X-ENDLIST
""".trimIndent()

private val WITH_SUBTITLES = """
    #EXTM3U
    #EXT-X-VERSION:7
    #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="en",URI="subtitles.m3u8"
    #EXT-X-STREAM-INF:BANDWIDTH=100000,CODECS="avc1.42c00a",SUBTITLES="subs"
    picture/index.m3u8
""".trimIndent()

// One segment, far longer than the six-second picture.
private val LONG_SUBTITLES = """
    #EXTM3U
    #EXT-X-VERSION:3
    #EXT-X-TARGETDURATION:30
    #EXT-X-PLAYLIST-TYPE:VOD
    #EXTINF:30.000000,
    subtitles.vtt
    #EXT-X-ENDLIST
""".trimIndent()

private val SUBTITLE = """
    WEBVTT

    00:00:00.000 --> 00:00:02.000
    Hello
""".trimIndent()

/** Streams of one film that end at different times, which `separate/` provides in part and these playlists in full. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [PacedAudioTrack::class])
class StreamEndsTest {
    private val server = MockWebServer()
    private val replaced = mutableMapOf<String, String>()
    private var slow: String? = null
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        addAacDecoder()
        addPictureDecoder()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.url.encodedPath.removePrefix("/media/")
                val body = replaced[name]?.toByteArray()
                    ?: javaClass.getResourceAsStream("/separate/$name")!!.use { it.readBytes() }
                val response = MockResponse.Builder().body(Buffer().write(body))
                if (name == slow) response.headersDelay(500, TimeUnit.MILLISECONDS)
                return response.build()
            }
        }
        server.start()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), OkHttpClient())
    }

    @After
    fun stop() {
        player.release()
        server.close()
        removeDecoders()
    }

    // The sound's only segment is slow, so the picture is already further on and waiting when the sound finds its end.
    @Test
    fun aFilmEndsWhenItsSoundStopsBeforeItsPicture() {
        replaced["en/index.m3u8"] = SOUND_THAT_STOPS_EARLY
        slow = "en/seg0.ts"
        loadPaused("main.m3u8")

        playToTheEnd()
    }

    @Test
    fun aFilmEndsWhenItsSubtitlesRunPastItsPicture() {
        replaced["subtitled.m3u8"] = WITH_SUBTITLES
        replaced["subtitles.m3u8"] = LONG_SUBTITLES
        replaced["subtitles.vtt"] = SUBTITLE
        loadPaused("subtitled.m3u8")
        player.selectSubtitles(SubtitleChoice.Track(player.state.subtitleTracks.single().id))

        playToTheEnd()

        assertEquals("en", player.state.subtitleTracks.single { it.selected }.language)
    }

    private fun loadPaused(name: String) {
        player.load(Media(server.url("/media/$name").toString()))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY }
    }

    private fun playToTheEnd() {
        player.play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }
        assertEquals(PlayerPhase.ENDED, player.state.phase)
    }
}
