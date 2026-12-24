package dev.octave.tv

import dev.octave.tv.player.OpeningClock
import org.junit.Assert.assertEquals
import org.junit.Test

class OpeningClockTest {
    // A film's player starting can hold the screen up for longer than a part of the opening lasts.
    @Test
    fun aLateFrameSkipsNoPartOfTheOpening() {
        val clock = OpeningClock()
        clock.frame(1_000)
        clock.frame(1_016)
        assertEquals(16, clock.sinceMs)

        clock.frame(2_500)
        assertEquals(66, clock.sinceMs)

        clock.frame(2_542)
        assertEquals(108, clock.sinceMs)
    }
}
