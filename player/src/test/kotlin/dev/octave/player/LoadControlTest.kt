package dev.octave.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val MIB = 1024 * 1024
private const val OVER_BUDGET = 40 * MIB
private const val AT_THE_CEILING = 128 * MIB

/** The player's load control, asked as Media3 asks it while it plays a film from a server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoadControlTest {
    private val control = playerLoadControl()
    private val player = PlayerId("test")
    private val timeline = SinglePeriodTimeline(
        7_200_000_000L, true, false, false, null, MediaItem.fromUri("http://server.test/main.m3u8"),
    )
    private val period = MediaPeriodId(timeline.getUidOfPeriod(0))

    @Before
    fun start() {
        control.onPrepared(player)
        control.onTracksSelected(parameters(bufferedMs = 0), TrackGroupArray.EMPTY, arrayOf())
    }

    @Test
    fun aSoundWithNothingBufferedLoadsWhenThePictureFilledTheBudget() {
        hold(OVER_BUDGET)

        assertTrue(control.shouldContinueLoading(parameters(bufferedMs = 0)))
    }

    @Test
    fun theBudgetStillHoldsOnceThereIsEnoughToPlay() {
        hold(OVER_BUDGET)

        assertFalse(control.shouldContinueLoading(parameters(bufferedMs = 2_000)))
    }

    @Test
    fun loadingStopsAtTheCeilingEvenWithNothingBuffered() {
        hold(AT_THE_CEILING)

        assertFalse(control.shouldContinueLoading(parameters(bufferedMs = 0)))
    }

    private fun hold(bytes: Int) {
        val allocator = control.getAllocator(player)
        val step = allocator.individualAllocationLength
        repeat((bytes + step - 1) / step) { allocator.allocate() }
    }

    private fun parameters(bufferedMs: Long) = LoadControl.Parameters(
        player, timeline, period, 0, bufferedMs * 1_000, 1f, true, false, C.TIME_UNSET, C.TIME_UNSET,
    )
}
