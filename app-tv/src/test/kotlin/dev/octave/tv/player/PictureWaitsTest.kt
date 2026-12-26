package dev.octave.tv.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Waiting for a picture subtitle the server hasn't read yet, or doesn't send: when it is asked again, and when a wait is
// said or given up on.
@OptIn(ExperimentalCoroutinesApi::class)
class PictureWaitsTest : PictureReadingBench() {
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
        assertFalse(reading.slow)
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

    // The server's own time to ask again holds for the part the film needs, though a cue from the part before ends
    // meanwhile.
    @Test
    fun theServersTimeToAskAgainIsKept() = reading(
        startMs = 301_000,
        server = { instead = { name -> mapOf("0" to PictureAnswer.Failed, "1" to PictureAnswer.Reading(5_000))[name] } },
    ) { _, server, _ ->
        advanceTimeBy(2_000)
        assertEquals(listOf("list", "0", "1"), server.asked)
        seek(303_000)
        advanceTimeBy(3_900)
        assertEquals(listOf("list", "0", "1"), server.asked)
        advanceTimeBy(200)
        assertEquals("1", server.asked.last())
        assertEquals(6_000L, server.times.last())
    }

    // It holds too as the film comes to the part it was given for.
    @Test
    fun theServersTimeForThePartAheadIsKeptAsTheFilmReachesIt() = reading(
        server = { instead = { name -> PictureAnswer.Reading(5_000).takeIf { name == "1" } } },
    ) { _, server, _ ->
        advanceTimeBy(1_000)
        seek(PART_MS + 5_000)
        advanceTimeBy(3_900)
        assertEquals(1, server.asked.count { it == "1" })
        advanceTimeBy(200)
        assertEquals(2, server.asked.count { it == "1" })
    }

    // A server that says when to ask again, and then takes as long to answer as a request may, is not silent: where the
    // film is, and in a part it comes to while that time runs.
    @Test
    fun aSlowServerStillReadingIsNotTakenForASilentOne() {
        reading(server = { instead = { PictureAnswer.Reading(5_000) }; takesMs = 6_500 }) { _, _, end ->
            advanceTimeBy(59_000)
            assertTrue(end.isActive)
            advanceTimeBy(1_100)
            assertEquals(PicturesEnd.Failed, end.getCompleted())
        }
        reading(server = { instead = { PictureAnswer.Reading(5_000).takeIf { _ -> it == "1" } } }) { _, server, end ->
            server.takesMs = 6_500
            seek(PART_MS + 5_000)
            advanceTimeBy(30_000)
            assertTrue(end.isActive)
        }
    }

    // Read on after a stop, no wait of the time before is said, and the server isn't taken to be reading still.
    @Test
    fun eachRunStartsClean() = reading(server = { read = emptySet() }) { reading, server, end ->
        advanceTimeBy(10_100)
        assertTrue(reading.late && reading.slow)
        end.cancel()
        runCurrent()
        assertFalse(reading.late || reading.slow)

        server.silent = setOf("0")
        val again = async { reading.follow() }
        advanceTimeBy(1_900)
        assertFalse(reading.late)
        advanceTimeBy(8_099)
        assertTrue(reading.late)
        assertFalse(reading.slow)
        again.cancel()
    }

    // The long wait is said only of a part the server is reading: not of a silent one the film has moved to.
    @Test
    fun aLongWaitIsOnlyForThePartTheFilmNeeds() {
        for (movedAtMs in listOf(5_000L, 11_000)) reading(server = { read = emptySet() }) { reading, server, end ->
            server.silent = setOf("2")
            advanceTimeBy(movedAtMs)
            seek(2 * PART_MS + 5_000)
            assertFalse(reading.slow)
            advanceTimeBy(8_000)
            assertTrue(end.isActive)
            assertFalse(reading.slow)
            server.silent = emptySet()
            advanceTimeBy(1_500)
            assertTrue(reading.slow)
        }
        // The part left is still wanted, as the one after the film's.
        reading(startMs = PART_MS + 5_000, server = { read = emptySet(); silent = setOf("0") }) { reading, _, _ ->
            advanceTimeBy(11_000)
            assertTrue(reading.slow)
            seek(1_000)
            assertFalse(reading.slow)
        }
    }

    // What the server said of a part before the film left it doesn't count when the film comes back.
    @Test
    fun aPartComeBackToIsWaitedForAfresh() = reading(
        server = { instead = { name -> PictureAnswer.Reading(5_000).takeIf { name == "0" } } },
    ) { reading, server, end ->
        advanceTimeBy(1_500)
        seek(2 * PART_MS + 5_000)
        server.silent = setOf("0", "1")
        seek(0)
        advanceTimeBy(9_900)
        assertTrue(end.isActive)
        advanceTimeBy(200)
        assertEquals(PicturesEnd.Failed, end.getCompleted())
        assertFalse(reading.slow)
    }
}
