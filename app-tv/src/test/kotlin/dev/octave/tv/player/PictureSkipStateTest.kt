package dev.octave.tv.player

import androidx.compose.ui.input.key.Key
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
        val seek = SeekHoldState()
        val state = PictureSkipState()
        var timeMs = 0L

        fun tap(key: Key, fallbackPositionMs: Long): Long {
            val started = checkNotNull(
                seek.beginPicture(
                    key = key,
                    atMs = timeMs,
                    durationMs = 90_000L,
                    fallbackPositionMs = fallbackPositionMs,
                    skipMs = 10_000L,
                    visibleReadout = state.readout,
                ),
            )
            state.onPressStarted(started.readout, started.directionChanged, loading = false)
            var sought = fallbackPositionMs
            timeMs += 50L
            seek.release(
                key = key,
                cancelled = false,
                atMs = timeMs,
                onDrop = {},
                onSeekPicture = { readout ->
                    sought = readout.targetMs
                    state.onSeeked(readout, loading = false)
                },
                onSeekTimeline = {},
                onLetFrameGo = {},
            )
            timeMs += 50L
            return sought
        }

        assertEquals(55_000L, tap(Key.DirectionRight, 45_000L))
        assertEquals(10_000L, state.currentDistanceMs)

        assertEquals(65_000L, tap(Key.DirectionRight, 55_000L))
        assertEquals(20_000L, state.currentDistanceMs)

        assertEquals(75_000L, tap(Key.DirectionRight, 65_000L))
        assertEquals(30_000L, state.currentDistanceMs)

        // Changing direction starts the count over.
        assertEquals(65_000L, tap(Key.DirectionLeft, 75_000L))
        assertEquals(10_000L, state.currentDistanceMs)
        assertFalse(checkNotNull(state.snapshot).forward)

        // Forward to the end stops at the exact remaining distance.
        assertEquals(75_000L, tap(Key.DirectionRight, 65_000L))
        assertEquals(85_000L, tap(Key.DirectionRight, 75_000L))
        assertEquals(90_000L, tap(Key.DirectionRight, 85_000L))
        assertEquals(25_000L, state.currentDistanceMs)
    }

    @Test
    fun pressTurnEasesOutWithinLimitAndQuickPressesCapTurnsWithoutSnapping() {
        val state = PictureSkipState()
        state.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        state.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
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
        state.onPressStarted(SkipReadout(true, 0L, 20_000L), directionChanged = false, loading = false)
        state.onSeeked(SkipReadout(true, 0L, 20_000L), loading = false)
        state.frame(900L, loading = false, reducedMotion = false)
        state.frame(1_200L, loading = false, reducedMotion = false)
        repeat(4) {
            state.onPressStarted(SkipReadout(true, 0L, 30_000L), directionChanged = false, loading = false)
            state.onSeeked(SkipReadout(true, 0L, 30_000L), loading = false)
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
        state.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        state.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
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
        while (state.loadingState is SkipLoading.FinishingTurn && t < 3_000L) {
            t += 50L
            state.frame(t, loading = false, reducedMotion = false)
        }
        assertEquals(0f, state.angle, 0.01f)
        state.frame(t + 50L, loading = false, reducedMotion = false)
        assertTrue(state.display is SkipDisplay.Fading)
        assertTrue(state.alpha in 0.01f..0.99f)
        state.frame(t + 250L, loading = false, reducedMotion = false)
        assertNull(state.snapshot)
    }

    @Test
    fun pressingOrHoldingDuringSlowLoadStaysRoseAndNeverDropsLoading() {
        val state = PictureSkipState()
        state.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        state.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
        state.frame(0L, loading = true, reducedMotion = false)
        state.frame(350L, loading = true, reducedMotion = false)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)

        // Second press while still buffering keeps arrow rose and owning loading.
        state.onPressStarted(SkipReadout(true, 0L, 20_000L), directionChanged = false, loading = true)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)

        // Holding while still buffering keeps arrow rose and owning loading.
        state.onHoldFrame(SkipReadout(true, 0L, 40_000L), speed = 1)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)

        // Releasing while still buffering keeps arrow rose with zero gap.
        state.onSeeked(SkipReadout(true, 0L, 40_000L), loading = true)
        assertTrue(state.rose)
        assertTrue(state.loadsOnPicture)
        assertEquals(40_000L, state.currentDistanceMs)
    }

    @Test
    fun onSeekedReplacesUnsoughtHoldPreviewWithThePlaceReallySought() {
        val state = PictureSkipState()
        state.onPressStarted(SkipReadout(true, 3_600_000L, 3_610_000L), directionChanged = false, loading = false)
        state.onHoldFrame(SkipReadout(true, 3_600_000L, 3_640_000L), speed = 1)
        assertEquals(40_000L, state.currentDistanceMs)

        // Short press after a late frame actually seeks only one step (3_610_000).
        state.onSeeked(SkipReadout(true, 3_600_000L, 3_610_000L), loading = false)
        val snap = checkNotNull(state.snapshot)
        assertEquals(10_000L, snap.distanceMs)
        assertEquals(3_610_000L, snap.targetMs)
    }

    @Test
    fun twoKeysAtOnceStartsFromRealPositionNotUnsoughtHoldTarget() {
        val seek = SeekHoldState()
        val state = PictureSkipState()
        val first = checkNotNull(
            seek.beginPicture(
                key = Key.DirectionRight,
                atMs = 0L,
                durationMs = TWO_HOURS_MS,
                fallbackPositionMs = 3_600_000L,
                skipMs = 10_000L,
                visibleReadout = state.readout,
            ),
        )
        state.onPressStarted(first.readout, first.directionChanged, loading = false)
        state.onHoldFrame(SkipReadout(true, 3_600_000L, 3_640_000L), speed = 1)

        // Left pressed while Right is still held (never sought).
        val second = checkNotNull(
            seek.beginPicture(
                key = Key.DirectionLeft,
                atMs = 1_000L,
                durationMs = TWO_HOURS_MS,
                fallbackPositionMs = 3_600_000L,
                skipMs = 10_000L,
                visibleReadout = state.readout,
            ),
        )
        assertEquals(3_590_000L, second.readout.targetMs)
        state.onPressStarted(second.readout, second.directionChanged, loading = false)
        state.onSeeked(second.readout, loading = false)
        val snap = checkNotNull(state.snapshot)
        assertFalse(snap.forward)
        assertEquals(10_000L, snap.distanceMs)
        assertEquals(3_590_000L, snap.targetMs)
    }

    @Test
    fun hidesAfterOneAndAHalfSecondsAndFadesOver150Ms() {
        val state = PictureSkipState()
        state.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        state.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
        state.frame(0L, loading = false, reducedMotion = false)
        state.frame(1_400L, loading = false, reducedMotion = false)
        assertTrue(state.visible)
        assertEquals(1f, state.alpha, 0.01f)

        state.frame(1_500L, loading = false, reducedMotion = false)
        assertTrue(state.display is SkipDisplay.Fading)
        state.frame(1_575L, loading = false, reducedMotion = false)
        assertEquals(0.5f, state.alpha, 0.05f)
        state.frame(1_660L, loading = false, reducedMotion = false)
        assertFalse(state.visible)
    }

    @Test
    fun holdTurnsAt360_540And720DegreesPerSecond() {
        listOf(1 to 360f, 2 to 540f, 3 to 720f).forEach { (speed, degPerSec) ->
            val state = PictureSkipState()
            state.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
            state.frame(0L, loading = false, reducedMotion = false)
            state.onHoldFrame(SkipReadout(true, 0L, 20_000L), speed = speed)
            val start = state.angle
            state.frame(250L, loading = false, reducedMotion = false)
            assertEquals("speed $speed", (start + degPerSec * 0.25f) % 360f, state.angle, 0.5f)
        }
    }

    @Test
    fun reducedMotionNeverTurnsAndPulsesGentlyWhileLoading() {
        val state = PictureSkipState()
        state.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        state.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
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
        roseState.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        roseState.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
        roseState.frame(0L, loading = true, reducedMotion = false)
        roseState.frame(350L, loading = true, reducedMotion = false)
        assertTrue(roseState.rose)

        roseState.dismissForBar(loading = true)
        assertFalse(roseState.visible)
        assertTrue(roseState.handedOverToO)

        val earlyState = PictureSkipState()
        earlyState.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        earlyState.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
        earlyState.frame(0L, loading = true, reducedMotion = false)
        earlyState.frame(100L, loading = true, reducedMotion = false)
        assertFalse(earlyState.rose)

        earlyState.dismissForBar(loading = true)
        assertFalse(earlyState.visible)
        assertFalse(earlyState.handedOverToO)
    }

    @Test
    fun loadingStateChangesOnlyAtRealTransitionsDuringGraceAndSlowLoad() {
        // Case A: grace period with fast load transitions only once at 300 ms.
        val fast = PictureSkipState()
        fast.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        fast.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
        val fastChanges = mutableListOf<Triple<Long, SkipLoading, SkipLoading>>()
        for (atMs in 0L..400L step 50L) {
            val before = fast.loadingState
            fast.frame(atMs, loading = false, reducedMotion = false)
            if (fast.loadingState != before) {
                fastChanges.add(Triple(atMs, before, fast.loadingState))
            }
        }
        assertEquals(1, fastChanges.size)
        val fastChange = fastChanges.single()
        assertEquals(300L, fastChange.first)
        assertTrue(fastChange.second is SkipLoading.Grace)
        assertEquals(SkipLoading.None, fastChange.third)

        // Case B: slow load transitions only at entering buffering (0 ms) and turning rose (300 ms).
        val slow = PictureSkipState()
        slow.onPressStarted(SkipReadout(true, 0L, 10_000L), directionChanged = false, loading = false)
        slow.onSeeked(SkipReadout(true, 0L, 10_000L), loading = false)
        val slowChanges = mutableListOf<Triple<Long, SkipLoading, SkipLoading>>()
        for (atMs in 0L..1_500L step 50L) {
            val before = slow.loadingState
            slow.frame(atMs, loading = true, reducedMotion = false)
            if (slow.loadingState != before) {
                slowChanges.add(Triple(atMs, before, slow.loadingState))
            }
        }
        assertEquals(2, slowChanges.size)
        assertEquals(0L, slowChanges[0].first)
        assertTrue(slowChanges[0].second is SkipLoading.Grace)
        assertTrue(slowChanges[0].third is SkipLoading.Buffering)
        assertFalse((slowChanges[0].third as SkipLoading.Buffering).rose)
        assertEquals(300L, slowChanges[1].first)
        assertTrue(slowChanges[1].second is SkipLoading.Buffering)
        assertFalse((slowChanges[1].second as SkipLoading.Buffering).rose)
        assertTrue(slowChanges[1].third is SkipLoading.Buffering)
        assertTrue((slowChanges[1].third as SkipLoading.Buffering).rose)

        // After loading completes, only real post-load transitions occur.
        val postChanges = mutableListOf<Triple<Long, SkipLoading, SkipLoading>>()
        var atMs = 1_550L
        while (slow.loadingState != SkipLoading.None && atMs <= 3_000L) {
            val before = slow.loadingState
            slow.frame(atMs, loading = false, reducedMotion = false)
            if (slow.loadingState != before) {
                postChanges.add(Triple(atMs, before, slow.loadingState))
            }
            atMs += 50L
        }
        assertEquals(SkipLoading.None, slow.loadingState)
        assertTrue(postChanges.size in 1..2)
        assertTrue((postChanges.first().second as SkipLoading.Buffering).rose)
        assertEquals(SkipLoading.None, postChanges.last().third)
        if (postChanges.size == 2) {
            assertEquals(SkipLoading.FinishingTurn, postChanges[0].third)
            assertEquals(SkipLoading.FinishingTurn, postChanges[1].second)
        }
    }
}
