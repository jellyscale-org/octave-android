package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.octave.contract.decodeBitmapCueManifest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Reading a picture subtitle in parts as the film plays, against the published examples: what is asked for and when,
// what is drawn, and what ends it.
@OptIn(ExperimentalCoroutinesApi::class)
class PictureReadingTest : PictureReadingBench() {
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

    // A part that failed while it was ahead is asked for as the film comes to need it, however lately it was tried, and
    // before the part after it: in the film's last part, and in one before.
    @Test
    fun aPartThatFailedAheadIsAskedForAsTheFilmReachesIt() {
        for (window in listOf(2, 1)) reading(
            startMs = window * PART_MS - 5_000,
            server = { instead = { if (it == "$window") PictureAnswer.Failed else null } },
        ) { reading, server, _ ->
            advanceTimeBy(5_000)
            assertEquals(1, server.asked.count { it == "$window" })
            server.instead = { null }
            server.silent = setOf("${window + 1}")
            seek(window * PART_MS + 5_000)
            assertEquals(2, server.asked.count { it == "$window" })
            assertTrue(reading.startsDrawn().any { it >= window * PART_MS })
        }
    }

    // A seek asks for the part it lands in at once, though a request for the part it left is still open.
    @Test
    fun aSeekDoesNotWaitForTheRequestBeforeIt() = reading(
        startMs = PART_MS + 5_000,
        server = { silent = setOf("1") },
    ) { reading, server, _ ->
        assertEquals(listOf("list", "1"), server.asked)
        seek(1_000)
        assertEquals("0", server.asked[2])
        assertTrue(0L in reading.startsDrawn())
    }

    // An answer that comes just as the film moves away holds nothing up.
    @Test
    fun anAnswerForAPartTheFilmHasLeftIsNotRestedOn() {
        for ((left, reached) in listOf(0 to 2, 1 to 0)) reading(
            startMs = left * PART_MS + 5_000,
            server = {
                instead = { name ->
                    if (name == "$left") place = reached * PART_MS + 5_000
                    PictureAnswer.Reading(5_000).takeIf { name == "$left" }
                }
            },
        ) { _, server, _ ->
            assertEquals(listOf("list", "$left", "$reached"), server.asked.take(3))
        }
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
