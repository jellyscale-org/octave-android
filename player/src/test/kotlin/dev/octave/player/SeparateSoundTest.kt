package dev.octave.player

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

private const val PACKET = 188
private const val PICTURE_PID = 0x100
private const val PICTURE_SEGMENT_BYTES = 68 * 1024 * 1024
private const val FRAMES_PER_SEGMENT = 48
private const val ENGLISH_RENDITION = "track.0.aac"
private const val FRENCH_RENDITION = "track.1.aac"
private val STABLE_PLAYLIST = """
    #EXTM3U
    #EXT-X-VERSION:7
    #EXT-X-INDEPENDENT-SEGMENTS
    #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,STABLE-RENDITION-ID="$ENGLISH_RENDITION",URI="en/index.m3u8"
    #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="French",LANGUAGE="fr",AUTOSELECT=YES,STABLE-RENDITION-ID="$FRENCH_RENDITION",URI="fr/index.m3u8"
    #EXT-X-STREAM-INF:BANDWIDTH=100000000,CODECS="avc1.42c00a,mp4a.40.2",AUDIO="aac"
    picture/index.m3u8
""".trimIndent()

/**
 * Picture and sound in separate HLS streams. `separate/` is six seconds of a red picture with an English and a French
 * tone, in two-second MPEG-TS segments made with ffmpeg. Each picture segment is served padded to 68 MiB, so one of
 * them is more than the player's buffer budget and two are more than its ceiling.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [PacedAudioTrack::class])
class SeparateSoundTest {
    private val server = MockWebServer()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        addAacDecoder()
        addPictureDecoder(inputBytes = 2 * PICTURE_SEGMENT_BYTES / FRAMES_PER_SEGMENT)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.url.encodedPath.removePrefix("/media/")
                if (name == "main_stable.m3u8") {
                    return MockResponse.Builder().body(STABLE_PLAYLIST).build()
                }
                val file = javaClass.getResourceAsStream("/separate/$name")!!.use { it.readBytes() }
                val picture = name.startsWith("picture/") && name.endsWith(".ts")
                val body = if (picture) padded(file) else file
                return MockResponse.Builder().body(Buffer().write(body)).build()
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

    @Test
    fun aNewSoundPlaysWhenThePictureAloneFillsTheBuffer() {
        loadPaused()

        changeSound("fr", thenPlay = true)
    }

    // The first change must leave the picture where it was: a segment more of it would leave no room for the second.
    // Paused throughout: once the position moves, under two seconds is buffered and the picture rightly reads on.
    @Test
    fun aSecondNewSoundLoadsOnceTheFirstHas() {
        loadPaused()
        changeSound("fr")
        waitUntil(player) { !player.state.loading }

        changeSound("en")
    }

    @Test
    fun selectsTheServersRenditionBeforePlaybackStartsAndExposesStableIds() {
        player.load(
            Media(
                server.url("/media/main_stable.m3u8").toString(),
                audioRenditionIds = listOf(FRENCH_RENDITION),
            ),
        )
        waitUntil(player) { player.state.phase == PlayerPhase.READY && player.state.audioTracks.isNotEmpty() }

        val selected = player.state.audioTracks.single { it.selected }
        assertEquals("fr", selected.language)
        assertEquals(FRENCH_RENDITION, selected.hlsRenditionId)
        assertEquals(setOf(ENGLISH_RENDITION, FRENCH_RENDITION), player.state.audioTracks.mapNotNull { it.hlsRenditionId }.toSet())
    }

    @Test
    fun resumeSeekAndEndOfFilmWorkOnSeparateStreams() {
        player.load(Media(server.url("/media/main_stable.m3u8").toString(), startPositionMs = 2_000L))
        waitUntil(player) { player.state.phase == PlayerPhase.READY }
        assertEquals(true, player.positionMs() >= 1_500L)

        player.seekTo(4_500L)
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }
    }

    // Loading stops here with more of the film still to read: the buffer is full.
    private fun loadPaused() {
        player.load(Media(server.url("/media/main.m3u8").toString()))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY && !player.state.loading }
    }

    private fun changeSound(language: String, thenPlay: Boolean = false) {
        val chosen = player.state.audioTracks.single { it.language == language }

        player.selectAudio(chosen.id)
        if (thenPlay) player.play()
        waitUntil(player) { !player.state.switchingTrack }

        assertFalse(player.state.trackSwitchFailed)
        assertEquals(language, player.state.audioTracks.single { it.selected }.language)
    }

    // The segment with filler after each frame, as a high-bitrate picture is larger. The filler holds no start code, so
    // each frame only grows. The picture's packets are numbered again, as a gap would read as lost data.
    private fun padded(segment: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(PICTURE_SEGMENT_BYTES + segment.size)
        val fillers = PICTURE_SEGMENT_BYTES / FRAMES_PER_SEGMENT / PACKET
        var counter = 0
        var frames = 0

        fun writePicture(packet: ByteArray) {
            packet[3] = ((packet[3].toInt() and 0xF0) or (counter++ and 0x0F)).toByte()
            output.write(packet)
        }

        fun fill() = repeat(fillers) {
            val filler = ByteArray(PACKET) { 0xFF.toByte() }
            byteArrayOf(0x47, (PICTURE_PID shr 8).toByte(), PICTURE_PID.toByte(), 0x10).copyInto(filler)
            writePicture(filler)
        }

        for (start in segment.indices step PACKET) {
            val packet = segment.copyOfRange(start, start + PACKET)
            val pid = (packet[1].toInt() and 0x1F shl 8) or (packet[2].toInt() and 0xFF)
            if (pid != PICTURE_PID) {
                output.write(packet)
                continue
            }
            val startsFrame = packet[1].toInt() and 0x40 != 0
            if (startsFrame && frames++ > 0) fill()
            writePicture(packet)
        }
        fill()
        return output.toByteArray()
    }
}
