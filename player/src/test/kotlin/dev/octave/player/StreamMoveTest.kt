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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

private const val MOVED = 409
private const val GONE = 410

/**
 * The server moves a playing film to a new stream, as the contract says it does: main.m3u8 then names the new stream,
 * and every playlist, init segment and segment of the one left answers 409. The stream is three one-second segments of
 * sound.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StreamMoveTest {
    private val server = MockWebServer()
    private val stream = MovingStream()
    private val seen = mutableListOf<PlayerState>()
    private lateinit var player: VideoPlayer

    @Before
    fun start() {
        server.dispatcher = stream
        server.start()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), OkHttpClient())
        player.setListener { seen += it }
    }

    @After
    fun stop() {
        player.release()
        server.close()
    }

    @Test
    fun aFilmMovedTwiceBeforeItStartsStartsWhereAsked() {
        stream.movesAt += listOf("index.m3u8", "index.m3u8")

        player.load(media(startPositionMs = 2_000))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY }

        assertEquals(2_000L, player.positionMs())
        assertNeverFailed()
        assertEquals(listOf("p", "p1", "p2"), stream.playlistsAsked())
    }

    @Test
    fun aFilmMovedWhileItPlaysGoesOnToItsEnd() {
        stream.movesAt += "seg001.m4s"

        player.load(media())
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }

        assertNeverFailed()
        assertEquals(listOf("p", "p1"), stream.playlistsAsked())
        assertTrue(player.positionMs() >= 2_900)
    }

    @Test
    fun aMovedInitSegmentIsReadFromTheNewStream() {
        stream.movesAt += "init.mp4"

        player.load(media())
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }

        assertNeverFailed()
        assertEquals(listOf("p", "p1"), stream.playlistsAsked())
    }

    @Test
    fun aMoveMetWhileLoadingAheadLetsTheFilmHeldPlayFirstAndKeepsTheSpeed() {
        stream.movesAt += "seg002.m4s"

        player.load(media())
        player.setSpeed(2f)
        player.pause()
        waitUntil(player) { stream.movesAt.isEmpty() && player.state.phase == PlayerPhase.READY && !player.state.loading }
        // Film already loaded is not thrown away for a move.
        assertEquals(listOf("p"), stream.playlistsAsked())

        player.play()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }

        assertNeverFailed()
        assertEquals(listOf("p", "p1"), stream.playlistsAsked())
        assertEquals(2f, player.state.speed)
    }

    @Test
    fun aMoveMetBySeekingWhilePausedLeavesTheFilmPausedThere() {
        player.load(media(startPositionMs = 2_500))
        player.pause()
        waitUntil(player) { player.state.phase == PlayerPhase.READY }
        stream.movesAt += "seg000.m4s"

        player.seekTo(500)
        waitUntil(player) { stream.playlistsAsked().size == 2 && player.state.phase == PlayerPhase.READY }

        assertNeverFailed()
        assertFalse(player.state.playWhenReady)
        assertEquals(500L, player.positionMs())
    }

    @Test
    fun aServerThatOnlyAnswersMovedEndsInAFailure() {
        stream.movesAt += List(20) { "seg000.m4s" }

        player.load(media())
        waitUntil(player) { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.SOURCE, player.state.failure)
        assertEquals(listOf("p", "p1", "p2", "p3"), stream.playlistsAsked())
    }

    @Test
    fun aPlaylistGoneAfterAMoveFailsAsAnyOtherDoes() {
        stream.movesAt += "seg001.m4s"
        stream.goneAfterAMove = true

        player.load(media())
        waitUntil(player) { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.SOURCE, player.state.failure)
    }

    @Test
    fun aMoveAnsweredAfterTheFilmWasReplacedChangesNothing() {
        stream.held = CountDownLatch(1)
        stream.movesAt += "seg000.m4s"
        player.load(media())
        waitUntil(player) { stream.movesAt.isEmpty() }

        player.load(media(link = "other"))
        stream.held?.countDown()
        waitUntil(player) { player.state.phase == PlayerPhase.ENDED }

        assertNeverFailed()
        assertEquals(1, stream.mainAsked("other"))
    }

    private fun assertNeverFailed() = assertTrue(seen.none { it.phase == PlayerPhase.FAILED })

    private fun media(startPositionMs: Long = 0, link: String = "canary") =
        Media(server.url("/api/stream/v1/playbacks/$link/main.m3u8").toString(), startPositionMs = startPositionMs)
}

/** A server holding one stream at a time: `p`, then `p1`, `p2` and on after each move. */
private class MovingStream : Dispatcher() {
    /** The stream moves as each of these files of the active one is asked for, in order. */
    val movesAt: MutableList<String> = CopyOnWriteArrayList()

    /** Holds back the answer that says of a move until it is counted down. */
    var held: CountDownLatch? = null

    /** The playlist is refused as gone once the stream has moved. */
    var goneAfterAMove = false

    private val asked: MutableList<String> = CopyOnWriteArrayList()
    private var moves = 0

    private fun active() = if (moves == 0) "p" else "p$moves"

    /** The streams whose playlists were asked for, in order. */
    fun playlistsAsked() = asked.filter { it.endsWith("/index.m3u8") }.map { it.split('/')[1] }

    fun mainAsked(link: String) = asked.count { it == "$link/main.m3u8" }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.substringAfter("/playbacks/")
        asked += path
        val file = path.substringAfter('/')
        if (file == "main.m3u8") return playlist()
        val name = file.substringAfter('/')
        // Only the first link's stream ever moves.
        if (path.startsWith("other/")) return body(bytes("stream/$name"))
        if (file.substringBefore('/') != active()) return code(MOVED)
        if (movesAt.firstOrNull() != name) return body(bytes("stream/$name"))
        movesAt.removeAt(0)
        moves++
        held?.await()
        return code(MOVED)
    }

    private fun playlist(): MockResponse {
        if (goneAfterAMove && moves > 0) return code(GONE)
        return body(String(bytes("main.m3u8")).replace("stream/", "${active()}/").toByteArray())
    }

    private fun code(code: Int) = MockResponse.Builder().code(code).build()

    private fun body(bytes: ByteArray) = MockResponse.Builder().body(Buffer().write(bytes)).build()

    private fun bytes(name: String) = javaClass.getResourceAsStream("/hls/$name")!!.use { it.readBytes() }
}
