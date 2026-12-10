package dev.octave.tv

import dev.octave.tv.title.keepDayPeriod
import org.junit.Assert.assertEquals
import org.junit.Test

// A clock time on the play button never breaks from its AM or PM; the rest of the line wraps as words do.
class PlayButtonWordsTest {
    @Test
    fun aTwelveHourTimeKeepsItsDayPeriod() {
        assertEquals("51 min left, ends at 10:52 PM", keepDayPeriod("51 min left, ends at 10:52 PM"))
        assertEquals("Ends at 10:52 p.m.", keepDayPeriod("Ends at 10:52 p.m."))
    }

    @Test
    fun aTwentyFourHourTimeIsLeftAsItIs() {
        assertEquals("1 h 12 min left, ends at 22:52", keepDayPeriod("1 h 12 min left, ends at 22:52"))
        assertEquals("Watched", keepDayPeriod("Watched"))
    }
}
