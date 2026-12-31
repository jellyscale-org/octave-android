package dev.octave.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TWO_HOURS_MS = 7_200_000L

class PictureSkipStateTest {
    @Test
    fun formatsSecondsMinutesAndHoursWithTheRightSizes() {
        assertEquals("0", formatSkipDistance(0L))
        assertEquals("10", formatSkipDistance(10_000L))
        assertEquals("30", formatSkipDistance(30_000L))
        assertEquals("59", formatSkipDistance(59_999L))
        assertEquals("1:00", formatSkipDistance(60_000L))
        assertEquals("3:00", formatSkipDistance(180_000L))
        assertEquals("9:59", formatSkipDistance(599_999L))
        assertEquals("10:00", formatSkipDistance(600_000L))
        assertEquals("1:00:00", formatSkipDistance(3_600_000L))

        assertEquals(46, skipNumberSizePx(30_000L))
        assertEquals(46, skipNumberSizePx(59_999L))
        assertEquals(37, skipNumberSizePx(60_000L))
        assertEquals(37, skipNumberSizePx(599_999L))
        assertEquals(30, skipNumberSizePx(600_000L))
        assertEquals(30, skipNumberSizePx(3_600_000L))
    }

    @Test
    fun steppedHoldDistanceUsesTenThirtyAndSixtySecondStepsWithoutGoingBack() {
        assertEquals(10_000L, stepForSpeed(1))
        assertEquals(30_000L, stepForSpeed(2))
        assertEquals(60_000L, stepForSpeed(3))

        var distance = 10_000L
        distance = steppedHoldDistance(rawTotalMs = 19_999L, distance, speed = 1, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(10_000L, distance)
        distance = steppedHoldDistance(rawTotalMs = 20_000L, distance, speed = 1, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(20_000L, distance)
        distance = steppedHoldDistance(rawTotalMs = 55_000L, distance, speed = 1, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(50_000L, distance)

        // Entering speed 2 must never jump backwards from 50 s to 30 s.
        distance = steppedHoldDistance(rawTotalMs = 55_000L, distance, speed = 2, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(50_000L, distance)
        distance = steppedHoldDistance(rawTotalMs = 60_000L, distance, speed = 2, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(60_000L, distance)
        distance = steppedHoldDistance(rawTotalMs = 95_000L, distance, speed = 2, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(90_000L, distance)

        // Entering speed 3 steps to whole minutes and never jumps backwards.
        distance = steppedHoldDistance(rawTotalMs = 110_000L, distance, speed = 3, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(90_000L, distance)
        distance = steppedHoldDistance(rawTotalMs = 120_000L, distance, speed = 3, maxDistanceMs = TWO_HOURS_MS)
        assertEquals(120_000L, distance)

        // Reaching the end reports the exact distance really moved.
        assertEquals(45_000L, steppedHoldDistance(rawTotalMs = 45_000L, 40_000L, speed = 1, maxDistanceMs = 45_000L))
        assertEquals(45_000L, steppedHoldDistance(rawTotalMs = 80_000L, 40_000L, speed = 2, maxDistanceMs = 45_000L))
    }

    @Test
    fun pressesAccumulateResetOnDirectionChangeAndClampToEnds() {
        val state = PictureSkipState()
        assertEquals(55_000L, state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 45_000L, durationMs = 90_000L))
        state.onSeeked(55_000L)
        assertEquals(10_000L, state.currentDistanceMs)

        assertEquals(65_000L, state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 55_000L, durationMs = 90_000L))
        state.onSeeked(65_000L)
        assertEquals(20_000L, state.currentDistanceMs)

        assertEquals(75_000L, state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 65_000L, durationMs = 90_000L))
        state.onSeeked(75_000L)
        assertEquals(30_000L, state.currentDistanceMs)

        // Changing direction starts the count over.
        assertEquals(65_000L, state.beginPress(forward = false, skipMs = 10_000L, fallbackPositionMs = 75_000L, durationMs = 90_000L))
        state.onSeeked(65_000L)
        assertEquals(10_000L, state.currentDistanceMs)
        assertFalse(checkNotNull(state.snapshot).forward)

        // Forward to the end stops at the exact remaining distance.
        assertEquals(75_000L, state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 65_000L, durationMs = 90_000L))
        state.onSeeked(75_000L)
        assertEquals(85_000L, state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 75_000L, durationMs = 90_000L))
        state.onSeeked(85_000L)
        assertEquals(90_000L, state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 85_000L, durationMs = 90_000L))
        state.onSeeked(90_000L)
        assertEquals(25_000L, state.currentDistanceMs)
    }

    @Test
    fun pressTurnEasesOutWithinLimitAndQuickPressesCapTurnsWithoutSnapping() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        state.onSeeked(10_000L)
        state.frame(0L, loading = false, reducedMotion = false)
        state.frame(100L, loading = false, reducedMotion = false)
        val firstAngle = state.angle
        assertTrue("expected forward turn, got $firstAngle", firstAngle in 1f..54f)

        state.frame(500L, loading = false, reducedMotion = false)
        val midAngle = state.angle
        val firstRate = (midAngle - firstAngle) / 0.4f
        state.frame(900L, loading = false, reducedMotion = false)
        val lateRate = (state.angle - midAngle) / 0.4f
        assertTrue("expected ease-out: firstRate=$firstRate, lateRate=$lateRate", firstRate > lateRate)

        // Rapid presses mid-turn must never queue more than about one turn and must finish without snapping.
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 10_000L, durationMs = TWO_HOURS_MS)
        state.onSeeked(20_000L)
        state.frame(900L, loading = false, reducedMotion = false)
        state.frame(1_200L, loading = false, reducedMotion = false)
        repeat(4) {
            state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 20_000L, durationMs = TWO_HOURS_MS)
            state.onSeeked(30_000L)
        }
        var t = 1_200L
        var totalTurned = 0f
        var prev = state.angle
        state.frame(t, loading = false, reducedMotion = false)
        repeat(60) {
            t += 20L
            state.frame(t, loading = false, reducedMotion = false)
            val cur = state.angle
            val rawDelta = cur - prev
            val step = if (rawDelta < -180f) rawDelta + 360f else rawDelta
            assertTrue("unexpected snap between frames: $prev -> $cur", step in -0.5f..15f)
            totalTurned += step
            prev = cur
        }
        assertTrue("queued too many turns: turned $totalTurned deg", totalTurned <= 450f)
        assertEquals(0f, state.angle, 0.01f)
    }

    @Test
    fun loadingTurnsRoseAfter300msAndFinishesTurnThenFades() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        state.onSeeked(10_000L)
        state.frame(0L, loading = true, reducedMotion = false)
        state.frame(250L, loading = true, reducedMotion = false)
        assertFalse(state.rose)
        assertTrue(state.loadsOnPicture)

        state.frame(350L, loading = true, reducedMotion = false)
        assertTrue(state.rose)
        val angleAtRose = state.angle
        state.frame(550L, loading = true, reducedMotion = false)
        // 200 ms at 450 deg/s = 90 deg.
        assertEquals((angleAtRose + 90f) % 360f, state.angle, 1f)

        // Long load past 1.5 s: still visible while loading.
        state.frame(1_800L, loading = true, reducedMotion = false)
        assertTrue(state.visible)
        assertTrue(state.rose)
        assertEquals(1f, state.alpha, 0.01f)

        // Picture returns: finishes turn, then fades over 150 ms without waiting another 1.5 s.
        state.frame(1_850L, loading = false, reducedMotion = false)
        assertFalse(state.rose)
        var t = 1_850L
        while (state.phase is PictureSkipPhase.Loading && t < 3_000L) {
            t += 50L
            state.frame(t, loading = false, reducedMotion = false)
        }
        assertEquals(0f, state.angle, 0.01f)
        state.frame(t + 50L, loading = false, reducedMotion = false)
        assertTrue(state.phase is PictureSkipPhase.Fading)
        assertTrue(state.alpha in 0.01f..0.99f)
        state.frame(t + 250L, loading = false, reducedMotion = false)
        assertNull(state.snapshot)
    }

    @Test
    fun pressingOrHoldingDuringSlowLoadStaysRoseAndNeverDropsLoading() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        state.onSeeked(10_000L)
        state.frame(0L, loading = true, reducedMotion = false)
        state.frame(350L, loading = true, reducedMotion = false)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)

        // Second press while still buffering keeps arrow rose and owning loading.
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 10_000L, durationMs = TWO_HOURS_MS)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)

        // Holding while still buffering keeps arrow rose and owning loading.
        state.updateHold(forward = true, distanceMs = 40_000L, targetMs = 40_000L, speed = 1)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)

        // Releasing while still buffering keeps arrow rose with zero gap.
        state.onSeeked(40_000L)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)
        assertEquals(40_000L, state.currentDistanceMs)
    }

    @Test
    fun onSeekedReplacesUnsoughtHoldPreviewWithThePlaceReallySought() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 3_600_000L, durationMs = TWO_HOURS_MS)
        state.updateHold(forward = true, distanceMs = 40_000L, targetMs = 3_640_000L, speed = 1)
        assertEquals(40_000L, state.currentDistanceMs)

        // Short press after a late frame actually seeks only one step (3_610_000).
        state.onSeeked(3_610_000L)
        val snap = checkNotNull(state.snapshot)
        assertEquals(10_000L, snap.distanceMs)
        assertEquals(3_610_000L, snap.targetMs)
    }

    @Test
    fun twoKeysAtOnceStartsFromRealPositionNotUnsoughtHoldTarget() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 3_600_000L, durationMs = TWO_HOURS_MS)
        state.updateHold(forward = true, distanceMs = 40_000L, targetMs = 3_640_000L, speed = 1)

        // Left pressed while Right is still held (never sought).
        val target = state.beginPress(forward = false, skipMs = 10_000L, fallbackPositionMs = 3_600_000L, durationMs = TWO_HOURS_MS)
        assertEquals(3_590_000L, target)
        state.onSeeked(target)
        val snap = checkNotNull(state.snapshot)
        assertFalse(snap.forward)
        assertEquals(10_000L, snap.distanceMs)
        assertEquals(3_590_000L, snap.targetMs)
    }

    @Test
    fun hidesAfterOneAndAHalfSecondsAndFadesOver150Ms() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        state.onSeeked(10_000L)
        state.frame(0L, loading = false, reducedMotion = false)
        state.frame(1_400L, loading = false, reducedMotion = false)
        assertTrue(state.visible)
        assertEquals(1f, state.alpha, 0.01f)

        state.frame(1_500L, loading = false, reducedMotion = false)
        assertTrue(state.phase is PictureSkipPhase.Fading)
        state.frame(1_575L, loading = false, reducedMotion = false)
        assertEquals(0.5f, state.alpha, 0.05f)
        state.frame(1_660L, loading = false, reducedMotion = false)
        assertFalse(state.visible)
    }

    @Test
    fun holdTurnsAt360_540And720DegreesPerSecond() {
        listOf(1 to 360f, 2 to 540f, 3 to 720f).forEach { (speed, degPerSec) ->
            val state = PictureSkipState()
            state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
            state.frame(0L, loading = false, reducedMotion = false)
            state.updateHold(forward = true, distanceMs = 20_000L, targetMs = 20_000L, speed = speed)
            val start = state.angle
            state.frame(250L, loading = false, reducedMotion = false)
            assertEquals("speed $speed", (start + degPerSec * 0.25f) % 360f, state.angle, 0.5f)
        }
    }

    @Test
    fun reducedMotionNeverTurnsAndPulsesGentlyWhileLoading() {
        val state = PictureSkipState()
        state.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        state.onSeeked(10_000L)
        state.frame(0L, loading = true, reducedMotion = true)
        state.frame(400L, loading = true, reducedMotion = true)
        assertTrue(state.rose)
        assertEquals(0f, state.angle, 0f)

        val alphas = (500L..2_100L step 100L).map { at ->
            state.frame(at, loading = true, reducedMotion = true)
            assertEquals(0f, state.angle, 0f)
            state.alpha
        }
        assertTrue("expected opacity pulse while loading, got $alphas", alphas.max() - alphas.min() > 0.2f)
        assertTrue("expected readable minimum opacity, got ${alphas.min()}", alphas.min() >= 0.5f)
        assertNotNull(state.snapshot)
    }

    @Test
    fun dismissForBarHandsOverToOOnlyWhenAlreadyRoseAndLoading() {
        val roseState = PictureSkipState()
        roseState.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        roseState.onSeeked(10_000L)
        roseState.frame(0L, loading = true, reducedMotion = false)
        roseState.frame(350L, loading = true, reducedMotion = false)
        assertTrue(roseState.rose)

        roseState.dismissForBar(loading = true)
        assertFalse(roseState.visible)
        assertTrue(roseState.handedOverToO)

        val earlyState = PictureSkipState()
        earlyState.beginPress(forward = true, skipMs = 10_000L, fallbackPositionMs = 0L, durationMs = TWO_HOURS_MS)
        earlyState.onSeeked(10_000L)
        earlyState.frame(0L, loading = true, reducedMotion = false)
        earlyState.frame(100L, loading = true, reducedMotion = false)
        assertFalse(earlyState.rose)

        earlyState.dismissForBar(loading = true)
        assertFalse(earlyState.visible)
        assertFalse(earlyState.handedOverToO)
    }
}
