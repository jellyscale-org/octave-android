package dev.octave.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

private const val SKIP_MS = 10_000L

// A held Left or Right moves the marker by the skip step for the first second, then by 30 s, then 1 min, then 2 min.
class HeldStepsTest {
    @Test
    fun theStepGrowsTheLongerTheKeyIsHeld() {
        val steps = listOf(0L, 999L, 1_000L, 1_999L, 2_000L, 2_999L, 3_000L, 60_000L).map { heldStepMs(it, SKIP_MS) }

        assertEquals(listOf(SKIP_MS, SKIP_MS, 30_000L, 30_000L, 60_000L, 60_000L, 120_000L, 120_000L), steps)
    }

    @Test
    fun theFirstSecondKeepsTheSkipStepChosenInSettings() {
        assertEquals(30_000L, heldStepMs(500L, 30_000L))
    }
}
