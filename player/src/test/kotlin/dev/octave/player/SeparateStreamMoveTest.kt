package dev.octave.player

import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val MOVED = 409
private const val PLAY_PAST_MS = 2_500L
private const val SEGMENT_TWO_MS = 4_000L
private const val END_MS = 5_900L
private const val NOT_RELOADED = -1L
private const val DECODED_AAC_BYTES = 2048

private val COMBINED_PLAYLIST = """
    #EXTM3U
    #EXT-X-VERSION:7
    #EXT-X-INDEPENDENT-SEGMENTS
    #EXT-X-STREAM-INF:BANDWIDTH=100000000,CODECS="avc1.42c00a,mp4a.40.2"
    p1/combined/index.m3u8
""".trimIndent()

/**
 * The server moves a film playing as separate sound and picture HLS streams to one combined HLS stream mid-play:
 * main.m3u8 then names a single playlist whose segments hold both sound and picture (with no separate sound group),
 * and every playlist and segment of the old stream answers 409. `separate/` and `combined/` hold six seconds of red
 * picture with tone sound in two-second MPEG-TS segments.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [PacedAudioTrack::class])
class SeparateStreamMoveTest {
    private val server = MockWebServer()
    private val seen = mutableListOf<PlayerState>()
    private val pictureFrames = AtomicInteger()
    private val soundFrames = AtomicInteger()
    private val moveGate = CountDownLatch(1)
    private lateinit var stream: SeparateToCombinedStream
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        installCountingDecoders()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), OkHttpClient())
        player.setListener { seen += it }
        stream = SeparateToCombinedStream(moveGate)
        server.dispatcher = stream
        server.start()
    }

    @After
    fun stop() {
        moveGate.countDown()
        player.release()
        server.close()
        removeDecoders()
    }

    @Test
    fun aMoveMetFirstOnASoundSegmentCarriesOnInTheCombinedStream() {
        verifyMove("en/seg2.ts")
    }

    @Test
    fun aMoveMetFirstOnAPictureSegmentCarriesOnInTheCombinedStream() {
        verifyMove("picture/seg2.ts")
    }

    private fun verifyMove(moveAt: String) {
        stream.moveAt = moveAt
        val currentPositionMs = AtomicLong(0L)
        val reloadAtMs = AtomicLong(NOT_RELOADED)
        val pictureFramesAtReload = AtomicInteger()
        val soundFramesAtReload = AtomicInteger()
        var startedPlaying = false
        var everPausedAfterStart = false
        var everPausedForSound = false
        var minAfterReloadMs: Long? = null
        stream.onReload = {
            if (reloadAtMs.compareAndSet(NOT_RELOADED, currentPositionMs.get())) {
                pictureFramesAtReload.set(pictureFrames.get())
                soundFramesAtReload.set(soundFrames.get())
            }
        }

        player.load(Media(server.url("/api/stream/v1/playbacks/canary/main.m3u8").toString()))
        waitUntil(player) {
            val pos = player.positionMs()
            currentPositionMs.set(pos)
            if (player.state.phase == PlayerPhase.READY && player.state.playWhenReady) {
                startedPlaying = true
            }
            if (startedPlaying && !player.state.playWhenReady) everPausedAfterStart = true
            if (player.state.pausedForSound) everPausedForSound = true
            if (pos >= PLAY_PAST_MS && player.state.phase == PlayerPhase.READY) moveGate.countDown()
            if (reloadAtMs.get() != NOT_RELOADED) {
                minAfterReloadMs = minOf(minAfterReloadMs ?: pos, pos)
            }
            player.state.phase == PlayerPhase.ENDED ||
                player.state.phase == PlayerPhase.FAILED ||
                (startedPlaying && !player.state.playWhenReady)
        }

        assertTrue("unexpected failure: $seen", seen.none { it.phase == PlayerPhase.FAILED })
        assertTrue("playWhenReady turned false after playback started", startedPlaying && !everPausedAfterStart)
        assertFalse("player paused for sound during move", everPausedForSound)
        assertTrue("playWhenReady must stay true at end", player.state.playWhenReady)
        assertTrue(
            "playWhenReady dropped in listener states: ${seen.dropWhile { !it.playWhenReady }.map { it.phase to it.playWhenReady }}",
            seen.dropWhile { !it.playWhenReady }.all { it.playWhenReady },
        )

        assertEquals(moveAt, stream.firstMoved())
        assertEquals(2, stream.mainAsked())
        val playlists = stream.playlistsAsked()
        assertEquals(
            "expected only p/picture and p/en before move and p1/combined after: $playlists",
            setOf("p/picture/index.m3u8", "p/en/index.m3u8", "p1/combined/index.m3u8"),
            playlists.toSet(),
        )
        assertEquals("expected exactly 3 playlist loads: $playlists", 3, playlists.size)
        assertEquals("expected p1/combined playlist last: $playlists", "p1/combined/index.m3u8", playlists.last())

        val atReload = reloadAtMs.get()
        assertTrue("player never reloaded main.m3u8", atReload != NOT_RELOADED)
        assertTrue("expected move mid-play at or after $PLAY_PAST_MS ms, was $atReload ms", atReload >= PLAY_PAST_MS)
        val minAfter = checkNotNull(minAfterReloadMs)
        assertTrue("position jumped backward after reload from $atReload ms to $minAfter ms", minAfter >= atReload - 500L)
        assertTrue("expected playback to reach end, stopped at ${player.positionMs()} ms", player.positionMs() >= END_MS)

        assertNotNull("picture missing after move", player.state.picture)
        assertNotNull("sound missing after move", player.state.sound)
        assertTrue("picture decoded no frames after reload", pictureFrames.get() > pictureFramesAtReload.get())
        assertTrue("sound decoded no frames after reload", soundFrames.get() > soundFramesAtReload.get())

        val combinedSegments = stream.segmentsAsked("p1", "combined")
        assertFalse("combined stream restarted from seg0 on p1: $combinedSegments", "seg0.ts" in combinedSegments)
        val allowedStarts = when {
            atReload < SEGMENT_TWO_MS - 100L -> setOf("seg1.ts")
            atReload > SEGMENT_TWO_MS + 100L -> setOf("seg2.ts")
            else -> setOf("seg1.ts", "seg2.ts")
        }
        assertTrue(
            "combined stream resumed at unexpected segment ${combinedSegments.firstOrNull()} for $atReload ms (asked=$combinedSegments)",
            combinedSegments.firstOrNull() in allowedStarts,
        )
        assertTrue("combined stream did not play through seg2 on p1: $combinedSegments", "seg2.ts" in combinedSegments)
    }

    private fun installCountingDecoders() {
        val videoFormat = MediaFormat.createVideoFormat(MimeTypes.VIDEO_H264, 64, 64)
        val videoCaps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
            .setMediaFormat(videoFormat)
            .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
            .build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("test.h264").setCapabilities(videoCaps).build(),
        )
        ShadowMediaCodec.addDecoder(
            "test.h264",
            ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 64 * 3 / 2) { input, _ ->
                pictureFrames.incrementAndGet()
                input.position(input.limit())
            },
        )

        val audioFormat = MediaFormat.createAudioFormat("audio/mp4a-latm", 32_000, 1)
        val audioCaps = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(audioFormat).build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("test.aac").setCapabilities(audioCaps).build(),
        )
        ShadowMediaCodec.addDecoder(
            "test.aac",
            ShadowMediaCodec.CodecConfig(64 * 1024, 64 * 1024) { input, output ->
                soundFrames.incrementAndGet()
                input.position(input.limit())
                output.put(ByteArray(DECODED_AAC_BYTES))
            },
        )
        MediaCodecUtil.clearDecoderInfoCache()
    }
}

/**
 * A server holding one HLS folder at a time: `p` serves separate sound and picture streams, and after the move `p1`
 * serves one combined stream with no separate sound group.
 */
private class SeparateToCombinedStream(private val moveGate: CountDownLatch) : Dispatcher() {
    @Volatile
    var moveAt: String? = null

    @Volatile
    var onReload: (() -> Unit)? = null

    private val asked: MutableList<String> = CopyOnWriteArrayList()
    private val firstMovedRef = AtomicReference<String?>(null)

    @Volatile
    private var moves = 0

    private fun active() = if (moves == 0) "p" else "p$moves"

    fun firstMoved(): String? = firstMovedRef.get()

    fun mainAsked(): Int = asked.count { it == "canary/main.m3u8" }

    fun playlistsAsked(): List<String> =
        asked.map { it.removePrefix("canary/") }.filter { it.endsWith("/index.m3u8") }

    fun segmentsAsked(stream: String, track: String): List<String> =
        asked.map { it.removePrefix("canary/") }
            .filter { it.startsWith("$stream/$track/") && it.endsWith(".ts") }
            .map { it.substringAfterLast('/') }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.substringAfter("/playbacks/")
        asked += path
        val file = path.substringAfter('/')
        if (file == "main.m3u8") {
            if (moves > 0) onReload?.invoke()
            return playlist()
        }
        val stream = file.substringBefore('/')
        val name = file.substringAfter('/')
        if (stream != active()) {
            firstMovedRef.compareAndSet(null, name)
            return code(MOVED)
        }
        if (moveAt == name && moves == 0) {
            moveGate.await()
            firstMovedRef.compareAndSet(null, name)
            moves++
            return code(MOVED)
        }
        return body(bytes(name))
    }

    private fun playlist(): MockResponse {
        if (moves > 0) return body(COMBINED_PLAYLIST.toByteArray())
        val rewritten = String(bytes("main.m3u8"))
            .replace("en/index.m3u8", "p/en/index.m3u8")
            .replace("fr/index.m3u8", "p/fr/index.m3u8")
            .replace("picture/index.m3u8", "p/picture/index.m3u8")
        return body(rewritten.toByteArray())
    }

    private fun code(code: Int) = MockResponse.Builder().code(code).build()

    private fun body(bytes: ByteArray) = MockResponse.Builder().body(Buffer().write(bytes)).build()

    private fun bytes(name: String): ByteArray {
        val resource = if (name.startsWith("combined/")) "/$name" else "/separate/$name"
        return javaClass.getResourceAsStream(resource)!!.use { it.readBytes() }
    }
}
