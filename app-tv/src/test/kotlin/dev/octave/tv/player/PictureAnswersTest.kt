package dev.octave.tv.player

import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.playback.PickedSubtitle
import dev.octave.playback.PlaybackCalls
import dev.octave.playback.PlaybackSession
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlaybackTarget
import dev.octave.playback.ServerAnswer
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.serverClient
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val SUBTITLES = File("../spec/contract/fixtures/subtitles")

// A picture subtitle's list and parts asked of a server over HTTP, and what each answer comes to.
class PictureAnswersTest {
    private val server = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
    private val origin = "http://127.0.0.1:${server.port}"
    private val address = (ServerAddress.parse("$origin/") as ParsedAddress.NeedsWarning).address
    private val client = serverClient(address)
    private val pictures = ServedPictures(client, pickedPictures())

    @After
    fun close() = server.close()

    // The published playback with a picture subtitle picked, as this server's.
    private fun pickedPictures(): PickedSubtitle.Pictures {
        val answer = SUBTITLES.resolve("playback-picture-pick.json").readText()
        val calls = object : PlaybackCalls {
            override fun post(path: String, body: String) = ServerAnswer.Answer(201, answer)
            override fun report(path: String, body: String, limitMs: Long) = ServerAnswer.NoAnswer
            override fun put(path: String, body: String) = ServerAnswer.NoAnswer
            override fun delete(path: String) = ServerAnswer.NoAnswer
            override fun get(path: String) = ServerAnswer.NoAnswer
        }
        val track = Regex("\"selectedSubtitleTrackId\":\\s*\"([^\"]+)\"").find(answer)!!.groupValues[1]
        val states = mutableListOf<PlaybackState>()
        val target = PlaybackTarget("film", subtitleTrackId = track)
        PlaybackSession(calls, address, Clock { 0L }, target, { DeviceStatement(delivery = listOf("hls")) }, { states.add(it) }).start()
        return (states.last() as PlaybackState.Playing).playback.subtitle as PickedSubtitle.Pictures
    }

    private fun served(file: String) = Buffer().write(SUBTITLES.resolve("bitmap/$file").readBytes())

    private fun asked(status: Int, body: Buffer = Buffer(), retryAfter: String? = null): PictureAnswer {
        server.enqueue(response(status, body, retryAfter))
        return runBlocking { pictures.cues() }
    }

    private fun response(status: Int, body: Buffer, retryAfter: String?): MockResponse {
        val response = MockResponse.Builder().code(status).body(body)
        retryAfter?.let { response.addHeader("Retry-After", it) }
        return response.build()
    }

    // The list and each part come from the playback's own folder, with no credential. A part with nothing in it is an
    // answer like any other.
    @Test
    fun theListAndItsPartsAreReadFromThePlaybacksFolder() {
        val list = asked(200, served("hd/manifest.json")) as PictureAnswer.Cues
        assertTrue(list.cues.fits(0, SUBTITLES.resolve("bitmap/hd/windows/0.pack").readBytes()))
        val listAsked = server.takeRequest()

        server.enqueue(response(200, served("hd/windows/2.pack"), null))
        val pack = runBlocking { pictures.pack(2) } as PictureAnswer.Pack
        assertEquals(2, pack.window)
        assertArrayEquals(SUBTITLES.resolve("bitmap/hd/windows/2.pack").readBytes(), pack.bytes)
        val packAsked = server.takeRequest()
        val folder = listAsked.url.encodedPath.substringBeforeLast("/manifest.json")
        assertEquals("$folder/windows/2.pack", packAsked.url.encodedPath)
        for (request in listOf<RecordedRequest>(listAsked, packAsked)) assertNull(request.headers["Authorization"])

        server.enqueue(response(200, Buffer(), null))
        assertEquals(0, (runBlocking { pictures.pack(1) } as PictureAnswer.Pack).bytes.size)
    }

    // Each refusal the contract names, and any other answer.
    @Test
    fun eachRefusalComesToItsOwnAnswer() {
        assertEquals(PictureAnswer.Missing, asked(404))
        assertEquals(PictureAnswer.Ended, asked(410))
        assertEquals(PictureAnswer.Unavailable, asked(422))
        for (status in listOf(302, 400, 401, 429, 500, 503)) assertEquals("$status", PictureAnswer.Failed, asked(status))
    }

    // The server is asked again when it says, but neither at once nor so late that it would look like no answer.
    @Test
    fun theTimeToAskAgainIsKeptWithinBounds() {
        val times = mapOf("2" to 2_000L, "-4" to 1_000L, "900" to 5_000L, "Fri, 01 Jan 2027 00:00:00 GMT" to 1_000L)
        for ((said, expected) in times) {
            assertEquals(said, expected, (asked(503, retryAfter = said) as PictureAnswer.Reading).afterMs)
        }
    }

    // A body that is broken, cut short, larger than any list or part, or at odds with itself is no answer.
    @Test
    fun aBodyThatIsNoUseIsNoAnswer() {
        assertEquals(PictureAnswer.Failed, asked(200, Buffer().writeUtf8("{\"canvas\":")))
        val wrong = SUBTITLES.resolve("bitmap/hd/manifest.json").readText().replace(Regex("\"windowMs\":\\s*\\d+"), "\"windowMs\":0")
        assertEquals(PictureAnswer.Failed, asked(200, Buffer().writeUtf8(wrong)))
        assertEquals(PictureAnswer.Failed, asked(200, Buffer().write(ByteArray(4 * 1024 * 1024 + 1) { ' '.code.toByte() })))

        val cut = MockResponse.Builder().code(200).body(served("hd/windows/0.pack")).onResponseBody(SocketEffect.CloseSocket())
        server.enqueue(cut.build())
        assertEquals(PictureAnswer.Failed, runBlocking { pictures.pack(0) })
        server.enqueue(response(200, Buffer().write(ByteArray(8 * 1024 * 1024 + 1)), null))
        assertEquals(PictureAnswer.Failed, runBlocking { pictures.pack(0) })
    }

    // Stopped, as by Off or leaving the player, a request on its way ends at once.
    @Test
    fun aStoppedRequestEndsAtOnce() {
        server.enqueue(MockResponse.Builder().code(200).body(served("hd/manifest.json")).headersDelay(5, TimeUnit.SECONDS).build())
        runBlocking(Dispatchers.Default) {
            val asking = async(start = CoroutineStart.UNDISPATCHED) { pictures.cues() }
            server.takeRequest()
            asking.cancel()
            withTimeout(3_000) {
                asking.join()
                while (client.dispatcher.runningCallsCount() > 0) delay(10)
            }
        }
    }
}
