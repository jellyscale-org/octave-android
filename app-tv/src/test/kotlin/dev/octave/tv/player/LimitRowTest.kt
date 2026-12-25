package dev.octave.tv.player

import dev.octave.playback.PictureLimit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// The store can answer a choice after the viewer has made another.
class LimitRowTest {
    private val row = LimitRow()

    @Test
    fun anEarlierChoiceAnsweredLateLeavesTheNewerOneStanding() {
        val first = row.pick(PictureLimit.UpTo720, startsAgain = true)
        val second = row.pick(PictureLimit.UpTo540, startsAgain = true)

        row.answered(first, kept = false)

        assertSame(second, row.picked)
        assertTrue(row.startingAgain)
        row.answered(second, kept = true)
        assertFalse(row.startingAgain)
    }

    @Test
    fun theSameLimitChosenAgainIsStillTheNewerChoice() {
        row.pick(PictureLimit.UpTo720, startsAgain = true)
        val again = row.pick(PictureLimit.UpTo720, startsAgain = true)

        assertSame(again, row.picked)
    }
}
