package dev.octave.tv.player

import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FILM_MS = 7_200_000L
private const val EPISODE_MS = 1_320_000L

// How far a held Left or Right moves the marker: a title is crossed in 4 min, 1 min or 20 s, never slower than 10 s
// of it a second, and a hold goes up a speed every 1.5 s.
class SeekSpeedsTest {
    // How far each speed goes in one second, starting there.
    private fun perSecond(lengthMs: Long) = (1..SEEK_SPEEDS).map { seekDistance(1_000, it, lengthMs) }

    @Test
    fun eachSpeedCrossesATitleInItsOwnTime() {
        assertEquals(listOf(30_000L, 120_000L, 360_000L), perSecond(FILM_MS))
        assertEquals(listOf(10_000L, 22_000L, 66_000L), perSecond(EPISODE_MS))
        assertEquals(listOf(10_000L, 10_000L, 10_000L), perSecond(90_000))
    }

    @Test
    fun aHoldGoesUpASpeedEverySecondAndAHalfToTheThird() {
        val times = listOf(0L, 1_499L, 1_500L, 2_999L, 3_000L, 60_000L)
        assertEquals(listOf(1, 1, 2, 2, 3, 3), times.map { seekSpeed(it, firstSpeed = 1) })
        assertEquals(listOf(2, 2, 3, 3, 3, 3), times.map { seekSpeed(it, firstSpeed = 2) })
        assertEquals(listOf(45_000L, 225_000L, 585_000L), listOf(1_500L, 3_000L, 4_000L).map { seekDistance(it, 1, FILM_MS) })
    }

    // Frames drawn late or dropped, and a remote that repeats unevenly, end in the same place.
    @Test
    fun unevenFramesAndRepeatsMoveTheMarkerAsFar() {
        val steady = (0L..3_000L step 10).toList()
        val dropped = listOf(0L, 16L, 390L, 410L, 1_300L, 1_350L, 2_900L, 3_000L)
        val places = listOf(steady, dropped).map { frames ->
            val hold = SeekHold().apply { begin(Key.DirectionRight, 0) }
            frames.sumOf { frame ->
                hold.repeated(Key.DirectionRight)
                hold.moved(frame, FILM_MS)
            }
        }

        val due = seekDistance(3_000 - HELD_AFTER_MS, 1, FILM_MS)
        assertEquals(listOf(due, due), places)
    }

    // The release was lost: with no repeat for a while the marker stops where it is, and a repeat after all moves it on.
    @Test
    fun aKeyNoLongerHeardStopsTheMarkerUntilItIsHeardAgain() {
        val hold = SeekHold().apply { begin(Key.DirectionLeft, 0) }
        val moved = (0L..10_000L step 100).sumOf { hold.moved(it, FILM_MS) }
        assertEquals(-seekDistance(UNHEARD_AFTER_MS - HELD_AFTER_MS, 1, FILM_MS), moved)
        assertFalse(hold.underWay)

        hold.repeated(Key.DirectionLeft)
        assertTrue(hold.underWay)
        assertEquals(0L, hold.moved(20_000, FILM_MS))
        assertTrue(hold.moved(20_100, FILM_MS) < 0)
        assertTrue(hold.released(Key.DirectionLeft, 20_100))
    }
}
