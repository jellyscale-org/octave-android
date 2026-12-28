package dev.octave.player

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Call
import okhttp3.EventListener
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
import java.util.concurrent.CountDownLatch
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
    private var soundHeld = false
    private val soundAsked = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val pictureRead = CountDownLatch(1)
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
                if (soundHeld) holdBack(name)
                return MockResponse.Builder().body(Buffer().write(body)).build()
            }
        }
        server.start()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), OkHttpClient.Builder().eventListener(reads()).build())
    }

    // The picture's first segment waits for the sound's to be asked for. A picture that got in before the sound's
    // playlist would otherwise wait for the sound to catch up, which it cannot while its segment is held.
    private fun holdBack(name: String) {
        if (name == "picture/seg0.ts") soundAsked.await(30, TimeUnit.SECONDS)
        if (name != "en/seg0.ts") return
        soundAsked.countDown()
        release.await(30, TimeUnit.SECONDS)
    }

    private fun reads() = object : EventListener() {
        override fun responseBodyEnd(call: Call, byteCount: Long) {
            if (call.request().url.encodedPath.endsWith("/picture/seg1.ts")) pictureRead.countDown()
        }
    }

    @After
    fun stop() {
        release.countDown()
        player.release()
        server.close()
        removeDecoders()
    }

    // The sound's only segment is held until the picture is a segment further on and idle, so that nothing is loading
    // when the sound then finds its end.
    @Test
    fun aFilmEndsWhenItsSoundStopsBeforeItsPicture() {
        replaced["en/index.m3u8"] = SOUND_THAT_STOPS_EARLY
        soundHeld = true
        load("main.m3u8")
        waitUntil(player) { pictureRead.count == 0L && !playerIsWorking() }
        release.countDown()
        waitUntilReady()

        playToTheEnd()
    }

    @Test
    fun aFilmEndsWhenItsSubtitlesRunPastItsPicture() {
        replaced["subtitled.m3u8"] = WITH_SUBTITLES
        replaced["subtitles.m3u8"] = LONG_SUBTITLES
        replaced["subtitles.vtt"] = SUBTITLE
        load("subtitled.m3u8")
        waitUntilReady()
        player.selectSubtitles(SubtitleChoice.Track(player.state.subtitleTracks.single().id))

        playToTheEnd()

        assertEquals("en", player.state.subtitleTracks.single { it.selected }.language)
    }

    private fun load(name: String) {
        player.load(Media(server.url("/media/$name").toString()))
        player.pause()
    }

    private fun waitUntilReady() = waitUntil(player) { player.state.phase == PlayerPhase.READY }

    private fun playToTheEnd() {
        player.play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED || player.state.phase == PlayerPhase.FAILED }
        assertEquals(PlayerPhase.ENDED, player.state.phase)
    }
}
