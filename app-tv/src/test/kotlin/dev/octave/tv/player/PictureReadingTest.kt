package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.octave.contract.decodeBitmapCueManifest
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PART_MS = 300_000L
private val BITMAP = File("../spec/contract/fixtures/subtitles/bitmap")

// Reading a picture subtitle in parts as the film plays, against the published examples: what is asked for and when,
// what is drawn, and when a wait is said or given up on. A server answers after the time a test gives it.
@OptIn(ExperimentalCoroutinesApi::class)
class PictureReadingTest {
    private var place by mutableLongStateOf(0L)

    // A server that has read every part unless a test says otherwise.
    private class Server(private val clock: () -> Long, film: String = "hd") : PictureSource {
        private val folder = BITMAP.resolve(film)
        private val whole = decodeBitmapCueManifest(folder.resolve("manifest.json").readText())
        val asked = mutableListOf<String>()
        val stopped = mutableListOf<String>()
        val times = mutableListOf<Long>()

        // The parts read so far, where the server hasn't read all.
        var read: Set<Int>? = null

        // An answer in place of the server's own, by what is asked for: "list", or the part's number.
        var instead: (String) -> PictureAnswer? = { null }

        // What never answers, so that its request runs out.
        var silent: Set<String> = emptySet()

        val packsAsked get() = asked.filter { it != "list" }

        private fun packFile(window: Int): ByteArray = folder.resolve("windows/$window.pack").readBytes()

        override suspend fun cues() = answer("list") {
            val done = read
            val listed = if (done == null) whole else whole.copy(
                complete = false,
                readyWindows = done.sorted(),
                cues = whole.cues.filter { it.window in done },
            )
            PictureAnswer.Cues(checkNotNull(pictureCuesOf(listed)))
        }

        override suspend fun pack(window: Int) = answer("$window") {
            if (read?.contains(window) == false) PictureAnswer.Reading(1_000) else PictureAnswer.Pack(window, packFile(window))
        }

        private suspend fun answer(name: String, own: () -> PictureAnswer): PictureAnswer {
            asked += name
            times += clock()
            if (name in silent) {
                try {
                    delay(7_000)
                } catch (stop: CancellationException) {
                    stopped += name
                    throw stop
                }
                return PictureAnswer.Failed
            }
            return instead(name) ?: own()
        }
    }

    // Runs `test` with a track being read from `server`, the film at `startMs`.
    private fun reading(
        startMs: Long = 0,
        shiftMs: Long = 0,
        film: String = "hd",
        server: Server.() -> Unit = {},
        test: suspend TestScope.(PictureReading, Server, Deferred<PicturesEnd>) -> Unit,
    ) = runTest {
        val written = Channel<Unit>(Channel.CONFLATED)
        val observer = Snapshot.registerGlobalWriteObserver { written.trySend(Unit) }
        backgroundScope.launch { for (write in written) Snapshot.sendApplyNotifications() }
        try {
            place = startMs
            val from = Server({ currentTime }, film).apply(server)
            val reading = PictureReading(from, shiftMs) { place }
            val end = async { reading.follow() }
            runCurrent()
            test(reading, from, end)
            end.cancel()
        } finally {
            observer.dispose()
        }
    }

    private fun TestScope.seek(ms: Long) {
        place = ms
        runCurrent()
    }

    private fun PictureReading.startsDrawn() = drawn?.cues.orEmpty().map { it.startMs }

    // The list, the part the film is in, then the one after, and nothing more until the film moves on. A cue with no
    // picture draws nothing. The film's end asks for none past the last.
    @Test
    fun thePartTheFilmIsInComesFirstThenTheNext() = reading { reading, server, _ ->
        assertEquals(listOf("list", "0", "1"), server.asked)
        assertEquals(1920 to 1038, reading.drawn?.let { it.canvasWidth to it.canvasHeight })
        assertEquals(listOf(0L, 3_000, 5_500, 10_000, 15_000, 20_000, 22_000, 299_000, 300_000, 450_000), reading.startsDrawn())

        seek(PART_MS + 1)
        assertEquals(listOf("list", "0", "1", "2"), server.asked)
        seek(2 * PART_MS + 1)
        advanceTimeBy(60_000)
        assertEquals(4, server.asked.size)
        assertFalse(reading.late)
    }

    // As the film plays through its parts, no more than three are held: the one it is in and those beside it.
    @Test
    fun noMoreThanThreePartsAreHeld() = reading(film = "tv-small-memory") { reading, server, _ ->
        for (window in 1..2) seek(window * PART_MS + 1)
        assertEquals(listOf("list", "0", "1", "2", "3"), server.asked)
        assertEquals(setOf(1L, 2L, 3L), reading.startsDrawn().map { it / PART_MS }.toSet())
    }

    // A seek into a part asks for the part before only while a cue from it still shows.
    @Test
    fun theCueRunningInFromThePartBeforeIsReadToo() {
        reading(startMs = 301_000) { reading, server, _ ->
            assertEquals(listOf("list", "0", "1", "2"), server.asked)
            assertTrue(299_000L in reading.startsDrawn())
        }
        reading(startMs = 302_000) { _, server, _ -> assertEquals(listOf("list", "1", "2"), server.asked) }
    }

    // The cues are placed on the player's clock, which opened late in the film's.
    @Test
    fun cuesAreOnThePlayersClock() = reading(startMs = 0, shiftMs = -PART_MS) { reading, server, _ ->
        assertEquals("1", server.packsAsked.first { it != "0" })
        assertTrue(0L in reading.startsDrawn() && 150_000L in reading.startsDrawn())
    }

    // While the server is still reading, the part the film needs is asked for though it isn't listed, again after the
    // time the server gives, and the list is read again once it comes. No other part is asked for meanwhile.
    @Test
    fun aPartNotReadYetIsAskedForUntilItComes() = reading(server = { read = emptySet() }) { reading, server, _ ->
        advanceTimeBy(1_500)
        assertEquals(listOf("list", "0", "0"), server.asked)
        assertEquals(listOf(0L, 0, 1_000), server.times)
        assertEquals(emptyList<Long>(), reading.startsDrawn())

        server.read = setOf(0)
        advanceTimeBy(600)
        assertEquals(listOf("list", "0", "0", "0", "list", "1"), server.asked)
        assertTrue(0L in reading.startsDrawn())
    }

    // The wait shows on the row at two seconds and in one notice at ten, and both only while the pictures are missing.
    @Test
    fun aWaitIsLateAtTwoSecondsAndSlowAtTen() = reading(server = { read = emptySet() }) { reading, server, _ ->
        advanceTimeBy(1_900)
        assertFalse(reading.late)
        advanceTimeBy(200)
        assertTrue(reading.late)
        advanceTimeBy(7_800)
        assertFalse(reading.slow)
        advanceTimeBy(200)
        assertTrue(reading.slow)

        server.read = setOf(0)
        advanceTimeBy(1_100)
        assertFalse(reading.late)
    }

    // A part that is read and has no line, as an empty part or the time between two lines, is not a wait.
    @Test
    fun aPartWithNoLineHereIsNotLate() {
        reading(startMs = PART_MS + 1, film = "gap") { reading, server, end ->
            assertEquals(listOf("list", "2"), server.asked)
            advanceTimeBy(120_000)
            assertFalse(reading.late)
            assertTrue(end.isActive)
        }
        reading(startMs = 100_000, server = { silent = setOf("0") }) { reading, _, _ ->
            advanceTimeBy(5_000)
            assertFalse(reading.late)
            seek(299_500)
            assertTrue(reading.late)
        }
    }

    // While the server says it is reading, the track fails a minute after the last part it listed.
    @Test
    fun aServerStillReadingIsGivenAMinuteAfterEachNewPart() = reading(server = { read = emptySet() }) { _, server, end ->
        advanceTimeBy(50_000)
        server.read = setOf(2)
        seek(2 * PART_MS)
        advanceTimeBy(100)
        assertTrue(end.isActive)
        seek(0)
        advanceTimeBy(59_000)
        assertTrue(end.isActive)
        advanceTimeBy(1_100)
        assertEquals(PicturesEnd.Failed, end.getCompleted())
    }

    // No answer at all, and any answer that isn't "still reading", get ten seconds: from the start, and after a seek into
    // a part that isn't read. The film asks more than once, and one good answer starts the ten seconds again.
    @Test
    fun noAnswerAndErrorsAreGivenTenSeconds() {
        reading(server = { silent = setOf("list") }) { reading, _, end ->
            advanceTimeBy(9_900)
            assertTrue(end.isActive)
            advanceTimeBy(200)
            assertEquals(PicturesEnd.Failed, end.getCompleted())
            assertFalse(reading.slow)
        }
        reading(server = { instead = { PictureAnswer.Failed } }) { reading, server, end ->
            advanceTimeBy(9_900)
            assertTrue(end.isActive)
            assertTrue(server.asked.size in 5..12)
            advanceTimeBy(200)
            assertEquals(PicturesEnd.Failed, end.getCompleted())
            assertFalse(reading.slow)
        }
        reading(server = { read = setOf(0) }) { _, server, end ->
            advanceTimeBy(100_000)
            server.instead = { PictureAnswer.Failed }
            advanceTimeBy(100_000)
            assertTrue("trouble ahead of the film fails nothing", end.isActive)
            seek(PART_MS)
            advanceTimeBy(9_900)
            assertTrue(end.isActive)
            advanceTimeBy(200)
            assertEquals(PicturesEnd.Failed, end.getCompleted())
        }
    }

    // One part that never comes, with the next one coming, is lost alone: the track goes on. It is asked for again when the
    // film comes back to it.
    @Test
    fun onePartLostIsNotAFailedTrack() = reading(server = { instead = { if (it == "0") PictureAnswer.Failed else null } }) { reading, server, end ->
        advanceTimeBy(30_000)
        assertTrue(end.isActive)
        assertFalse(reading.late)
        assertEquals(listOf(300_000L, 450_000), reading.startsDrawn())

        seek(PART_MS + 5_000)
        server.instead = { null }
        seek(1_000)
        advanceTimeBy(2_000)
        assertTrue(0L in reading.startsDrawn())
    }

    // The last part has none after it to show that the track still works, so losing it is a failure, said like any other.
    @Test
    fun theLastPartNotComingFailsTheTrack() = reading(
        startMs = PART_MS + 5_000,
        server = { instead = { if (it == "2") PictureAnswer.Failed else null } },
    ) { _, _, end ->
        advanceTimeBy(200_000)
        assertTrue(end.isActive)
        seek(2 * PART_MS)
        advanceTimeBy(10_100)
        assertEquals(PicturesEnd.Failed, end.getCompleted())
    }

    // An answer that settles it ends the reading at once: no such track, a track the server can't deliver, and a playback
    // that has ended, for the list or for a part.
    @Test
    fun answersThatSettleItEndTheReadingAtOnce() {
        val settled = mapOf(
            PictureAnswer.Missing to PicturesEnd.Failed,
            PictureAnswer.Unavailable to PicturesEnd.Unavailable,
            PictureAnswer.Ended to PicturesEnd.PlaybackEnded,
        )
        for ((answer, expected) in settled) for (part in listOf("list", "0")) {
            reading(server = { instead = { name -> answer.takeIf { name == part } } }) { _, _, end ->
                assertTrue(end.isCompleted)
                assertEquals(expected, end.getCompleted())
            }
        }
    }

    // Pictures that don't fill the places the list names are no answer.
    @Test
    fun aPackThatDoesNotMatchTheListIsNotDrawn() = reading(
        server = { instead = { if (it == "list") null else PictureAnswer.Pack(it.toInt(), ByteArray(10)) } },
    ) { reading, _, end ->
        assertEquals(emptyList<Long>(), reading.startsDrawn())
        advanceTimeBy(10_100)
        assertEquals(PicturesEnd.Failed, end.getCompleted())
    }

    // A seek stops a request only when the film no longer needs its part.
    @Test
    fun aSeekStopsOnlyWhatIsNoLongerNeeded() = reading(server = { silent = setOf("1") }) { _, server, _ ->
        assertEquals(listOf("list", "0", "1"), server.asked)
        seek(PART_MS + 10_000)
        assertEquals(emptyList<String>(), server.stopped)
        seek(1_000)
        assertEquals(emptyList<String>(), server.stopped)
        server.silent = emptySet()
        seek(2 * PART_MS + 1)
        assertEquals(listOf("1"), server.stopped)
        assertEquals("2", server.asked.last())
    }

    // Stopped, as by Off, another pick or leaving, it asks for nothing more. Read on, it goes on from the same arrays.
    @Test
    fun stoppedItAsksForNothingAndGoesOnFromWhatItHolds() = reading(server = { read = setOf(0) }) { reading, server, end ->
        advanceTimeBy(3_000)
        val before = checkNotNull(reading.drawn)
        end.cancel()
        runCurrent()
        val asked = server.asked.size
        advanceTimeBy(60_000)
        assertEquals(asked, server.asked.size)

        server.read = null
        val again = async { reading.follow() }
        advanceTimeBy(100)
        val after = checkNotNull(reading.drawn)
        assertEquals(1, server.asked.count { it == "0" })
        assertSame(before.cues.first().pictures.single().pack, after.cues.first().pictures.single().pack)
        assertTrue(300_000L in reading.startsDrawn())
        again.cancel()
    }

    // A list at odds with itself, or longer than any film's, is refused whole.
    @Test
    fun aListAtOddsWithItselfIsRefused() {
        val list = decodeBitmapCueManifest(BITMAP.resolve("hd/manifest.json").readText())
        val cue = list.cues.first()
        val picture = cue.objects.first()
        assertTrue(pictureCuesOf(list) != null)
        val broken = mapOf(
            "no canvas" to list.copy(canvas = list.canvas.copy(width = 0)),
            "parts of no length" to list.copy(windowMs = 0),
            "a part past the last" to list.copy(readyWindows = listOf(3)),
            "a cue in the wrong part" to list.copy(cues = listOf(cue.copy(window = 1))),
            "a cue that ends before it starts" to list.copy(cues = listOf(cue.copy(startMs = 10, endMs = 9))),
            "a cue before the film" to list.copy(cues = listOf(cue.copy(startMs = -5))),
            "a picture before its pack" to list.copy(cues = listOf(cue.copy(objects = listOf(picture.copy(off = -1))))),
            "a picture of no bytes" to list.copy(cues = listOf(cue.copy(objects = listOf(picture.copy(len = 0))))),
            "a picture past any pack" to
                list.copy(cues = listOf(cue.copy(objects = listOf(picture.copy(off = Int.MAX_VALUE, len = Int.MAX_VALUE))))),
            "a picture of no size" to list.copy(cues = listOf(cue.copy(objects = listOf(picture.copy(height = 0))))),
            "too many cues" to list.copy(cues = List(20_001) { cue }),
            "too many pictures" to list.copy(cues = listOf(cue.copy(objects = List(40_001) { picture }))),
        )
        for ((why, wrong) in broken) assertNull(why, pictureCuesOf(wrong))
    }
}
