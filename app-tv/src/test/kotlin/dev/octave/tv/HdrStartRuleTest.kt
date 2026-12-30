package dev.octave.tv

import dev.octave.tv.player.shouldStartOnBlack
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrStartRuleTest {
    @Test
    fun sdrWithFrameRateSwitchStartsOnBlack() {
        assertTrue(
            shouldStartOnBlack(
                tvShowsHdr = true,
                inSdr = true,
                switchesFrameRateWithBlank = true,
                isStart = true,
                returning = false,
            ),
        )
    }

    @Test
    fun sdrWithoutFrameRateSwitchShowsTheO() {
        assertFalse(
            shouldStartOnBlack(
                tvShowsHdr = true,
                inSdr = true,
                switchesFrameRateWithBlank = false,
                isStart = true,
                returning = false,
            ),
        )
    }

    @Test
    fun hdrWithoutFrameRateSwitchStartsOnBlack() {
        assertTrue(
            shouldStartOnBlack(
                tvShowsHdr = true,
                inSdr = false,
                switchesFrameRateWithBlank = false,
                isStart = true,
                returning = false,
            ),
        )
    }

    @Test
    fun nonHdrTvWithSdrAndFrameRateSwitchStartsOnBlack() {
        assertTrue(
            shouldStartOnBlack(
                tvShowsHdr = false,
                inSdr = true,
                switchesFrameRateWithBlank = true,
                isStart = true,
                returning = false,
            ),
        )
    }

    @Test
    fun returningPlaybackDoesNotStartOnBlackEvenWithFrameRateSwitch() {
        assertFalse(
            shouldStartOnBlack(
                tvShowsHdr = true,
                inSdr = true,
                switchesFrameRateWithBlank = true,
                isStart = true,
                returning = true,
            ),
        )
    }

    @Test
    fun postStartDoesNotStartOnBlackEvenWithFrameRateSwitch() {
        assertFalse(
            shouldStartOnBlack(
                tvShowsHdr = true,
                inSdr = true,
                switchesFrameRateWithBlank = true,
                isStart = false,
                returning = false,
            ),
        )
    }
}
