package dev.octave.tv

import dev.octave.tv.player.FilmStart
import dev.octave.tv.player.OpeningClock
import org.junit.Assert.assertEquals
import org.junit.Test

class OpeningClockTest {
    // A film's player starting can hold the screen up for longer than a part of the opening lasts.
    @Test
    fun aLateFrameSkipsNoPartOfAnOpeningThatHoldsTheFilm() {
        val clock = OpeningClock(FilmStart.OpensThroughTheO)
        clock.frame(1_000)
        clock.frame(1_016)
        assertEquals(16, clock.sinceMs)

        clock.frame(2_500)
        assertEquals(66, clock.sinceMs)

        clock.frame(2_542)
        assertEquals(108, clock.sinceMs)
    }

    // The film already plays under a fade, so late frames must not keep the O over it for longer.
    @Test
    fun lateFramesDoNotLengthenAFadeOverAFilmThatPlays() {
        val clock = OpeningClock(FilmStart.LightsOut)
        clock.frame(1_000)
        clock.frame(1_120)
        assertEquals(120, clock.sinceMs)
    }
}
