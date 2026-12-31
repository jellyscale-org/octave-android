package dev.octave.tv

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import dev.octave.tv.grid.HeldLetter
import dev.octave.tv.grid.LETTER_HOLD_DELAY_MS
import dev.octave.tv.grid.LETTER_HOLD_STEP_MS
import dev.octave.tv.grid.LetterHoldController
import dev.octave.tv.grid.LetterHoldPhase
import dev.octave.tv.grid.letterCounts
import dev.octave.tv.grid.letterStarts
import dev.octave.tv.grid.nextLetterByHold
import dev.octave.tv.grid.nextLetterByMediaKey
import dev.octave.tv.home.HOME_BACKDROP_REST_MS
import dev.octave.tv.sample.SampleTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterHoldTest {
    private fun film(title: String) = SampleTitle.Film(title, 2024, 90)

    // 6 columns:
    // Row 0: B(0) C(1) C(2) E(3) G(4) G(5)
    // Row 1: G(6) H(7) I(8) J(9) K(10) L(11)
    // Row 2: L(12) L(13) M(14) M(15) N(16) N(17)
    // Row 3: O(18) P(19) P(20) P(21) Q(22) R(23)
    // Row 4: S(24) S(25) S(26) S(27) S(28) T(29)
    // Row 5: T(30) T(31) U(32) U(33) V(34) W(35)
    // Row 6: W(36) Y(37) #(38)
    private val library = FILMS_BY_TITLE.map(::film)
    private val starts = letterStarts(library)

    @Test
    fun downHoldStepsAtLeastOneRowAndSkipsLettersAlreadyOnTheCurrentRow() {
        // From row 1 (G, index 6), H/I/J/K/L start on row 1 so are passed; lands on M (14, row 2).
        assertEquals(14, nextLetterByHold(library, starts, fromIndex = 6, direction = 1, columns = 6))
        // From M (14, row 2), N (16) is on row 2 so passed; lands on O (18, row 3).
        assertEquals(18, nextLetterByHold(library, starts, fromIndex = 14, direction = 1, columns = 6))
        // From O (18, row 3), P/Q/R are on row 3 so passed; lands on S (24, row 4).
        assertEquals(24, nextLetterByHold(library, starts, fromIndex = 18, direction = 1, columns = 6))
        // From S (24, row 4), T (29) is on row 4 so passed; lands on U (32, row 5).
        assertEquals(32, nextLetterByHold(library, starts, fromIndex = 24, direction = 1, columns = 6))
        // From U (32, row 5), V/W are on row 5 so passed; lands on Y (37, row 6).
        assertEquals(37, nextLetterByHold(library, starts, fromIndex = 32, direction = 1, columns = 6))
        // On the last row, stops.
        assertNull(nextLetterByHold(library, starts, fromIndex = 37, direction = 1, columns = 6))
    }

    @Test
    fun upHoldGoesToStartOfCurrentLetterFirstThenPreviousLetterOnAnEarlierRow() {
        val longRun = listOf(
            "Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Foxtrot",
            "S1", "S2", "S3", "S4", "S5", "S6",
            "S7", "S8", "S9", "S10", "S11", "S12",
            "T1", "T2",
        ).map(::film)
        val longStarts = letterStarts(longRun)
        // S starts at index 6 (row 1). From S10 (index 15, row 2), Up goes to S1 (6, row 1) first.
        assertEquals(6, nextLetterByHold(longRun, longStarts, fromIndex = 15, direction = -1, columns = 6))
        // From S1 (6, row 1), Up goes to the latest letter starting on row 0 (Foxtrot, index 5).
        assertEquals(5, nextLetterByHold(longRun, longStarts, fromIndex = 6, direction = -1, columns = 6))
        // From row 0, stops instead of jumping past the top.
        assertNull(nextLetterByHold(longRun, longStarts, fromIndex = 5, direction = -1, columns = 6))
    }

    @Test
    fun mediaKeysMoveOneLetterPerPressIncludingWithinTheSameRow() {
        // Row 0 has B(0), C(1), E(3), G(4). Fast-forward visits each letter on row 0.
        assertEquals(1, nextLetterByMediaKey(library, starts, fromIndex = 0, direction = 1))
        assertEquals(3, nextLetterByMediaKey(library, starts, fromIndex = 1, direction = 1))
        assertEquals(4, nextLetterByMediaKey(library, starts, fromIndex = 3, direction = 1))
        // Rewind from second C (2) goes to first C (1) first, then B (0), then stops.
        assertEquals(1, nextLetterByMediaKey(library, starts, fromIndex = 2, direction = -1))
        assertEquals(0, nextLetterByMediaKey(library, starts, fromIndex = 1, direction = -1))
        assertNull(nextLetterByMediaKey(library, starts, fromIndex = 0, direction = -1))
        // Fast-forward stops on the last letter (#, index 38).
        assertNull(nextLetterByMediaKey(library, starts, fromIndex = 38, direction = 1))
    }

    @Test
    fun letterCountsFollowTheShownSlice() {
        val narrowed = library.filter { it.title.startsWith("S") || it.title.startsWith("M") }
        val counts = letterCounts(narrowed)
        assertEquals(mapOf('M' to 2, 'S' to 5), counts)
        assertEquals(mapOf('M' to 0, 'S' to 2), letterStarts(narrowed))
    }

    @Test
    fun stateMachineWaitsHalfASecondStepsFiveASecondAndRestsAfterRelease() {
        val controller = LetterHoldController()
        var steps = 0
        val sequence = listOf(HeldLetter('M', 2) to 14, HeldLetter('O', 1) to 18, HeldLetter('S', 5) to 24)
        val onStep: (Int) -> Pair<HeldLetter, Int>? = { sequence.getOrNull(steps++) }

        controller.startPending(Key.DirectionDown, direction = 1)
        assertTrue(controller.blocksBackdrop)
        assertNull(controller.shownLetter)

        // Frame 0 establishes the clock origin; 499 ms later is still pending.
        controller.onFrame(1_000L, onStep)
        controller.onFrame(1_000L + LETTER_HOLD_DELAY_MS - 1L, onStep)
        assertTrue(controller.phase is LetterHoldPhase.Pending)
        assertEquals(0, steps)

        // At 500 ms the first step fires.
        controller.onFrame(1_000L + LETTER_HOLD_DELAY_MS, onStep)
        assertEquals(HeldLetter('M', 2), controller.shownLetter)
        assertEquals(1, steps)
        assertNull(controller.announcement)

        // At 699 ms no second step yet; at 700 ms (200 ms later) the second step fires.
        controller.onFrame(1_000L + LETTER_HOLD_DELAY_MS + LETTER_HOLD_STEP_MS - 1L, onStep)
        assertEquals(1, steps)
        controller.onFrame(1_000L + LETTER_HOLD_DELAY_MS + LETTER_HOLD_STEP_MS, onStep)
        assertEquals(HeldLetter('O', 1), controller.shownLetter)
        assertEquals(2, steps)

        // Release announces once and holds the letter through the rest period before returning to Idle.
        controller.release(Key.DirectionDown, screenReader = false)
        assertFalse(controller.blocksBackdrop)
        assertTrue(controller.phase is LetterHoldPhase.Resting)
        assertEquals(HeldLetter('O', 1), controller.shownLetter)
        assertEquals('O', controller.announcement?.letter)
        assertEquals(1, controller.announcement?.count)

        controller.onFrame(2_000L, onStep)
        controller.onFrame(2_000L + HOME_BACKDROP_REST_MS - 1L, onStep)
        assertTrue(controller.phase is LetterHoldPhase.Resting)
        controller.onFrame(2_000L + HOME_BACKDROP_REST_MS, onStep)
        assertEquals(LetterHoldPhase.Idle, controller.phase)
        assertNull(controller.shownLetter)
    }

    @Test
    fun stalledFrameAdvancesOnlyOnceInsteadOfBursting() {
        val controller = LetterHoldController()
        var steps = 0
        val onStep: (Int) -> Pair<HeldLetter, Int>? = {
            steps++
            HeldLetter('A' + steps, 1) to steps * 6
        }

        controller.startPending(Key.DirectionDown, 1)
        controller.onFrame(0L, onStep)
        controller.onFrame(500L, onStep)
        assertEquals(1, steps)

        // A 1-second stall steps once and schedules the next step 200 ms ahead.
        controller.onFrame(1_500L, onStep)
        assertEquals(2, steps)
        controller.onFrame(1_699L, onStep)
        assertEquals(2, steps)
        controller.onFrame(1_700L, onStep)
        assertEquals(3, steps)
    }

    @Test
    fun hittingEndBeforeFirstStepEntersAtEndWithoutShowingALetter() {
        val controller = LetterHoldController()
        controller.startPending(Key.DirectionUp, -1)
        controller.onFrame(0L) { null }
        controller.onFrame(500L) { null }

        assertTrue(controller.phase is LetterHoldPhase.AtEnd)
        assertNull(controller.shownLetter)
        assertTrue(controller.blocksBackdrop)

        controller.release(Key.DirectionUp)
        assertEquals(LetterHoldPhase.Idle, controller.phase)
        assertNull(controller.announcement)
    }

    @Test
    fun releasingFromQuickPressReturnsToIdleWithoutAnnouncement() {
        val controller = LetterHoldController()
        controller.startPending(Key.DirectionDown, 1)
        controller.onFrame(0L) { error("must not step on quick press") }
        controller.onFrame(250L) { error("must not step on quick press") }
        controller.release(Key.DirectionDown)

        assertEquals(LetterHoldPhase.Idle, controller.phase)
        assertNull(controller.shownLetter)
        assertNull(controller.announcement)
    }

    @Test
    fun movingToAnotherCardWhileRestingClearsImmediatelyAndReEmittingProducesNewSeq() {
        val controller = LetterHoldController()
        controller.showMediaStep(HeldLetter('M', 2), targetIndex = 14)
        val firstSeq = controller.announcement?.seq

        // Focusing the same card does not clear Resting.
        controller.onCardFocused(14)
        assertTrue(controller.phase is LetterHoldPhase.Resting)

        // Focusing another card clears immediately.
        controller.onCardFocused(15)
        assertEquals(LetterHoldPhase.Idle, controller.phase)
        assertNull(controller.shownLetter)

        controller.showMediaStep(HeldLetter('M', 2), targetIndex = 14)
        assertNotEquals(firstSeq, controller.announcement?.seq)
    }

    @Test
    fun frameTicksDoNotNotifySnapshotStateBetweenVisibleChanges() {
        val controller = LetterHoldController()
        var notifications = 0
        val handle = Snapshot.registerApplyObserver { _, _ -> notifications++ }
        try {
            var stepped = false
            val onStep: (Int) -> Pair<HeldLetter, Int>? = {
                if (stepped) {
                    null
                } else {
                    stepped = true
                    HeldLetter('M', 2) to 14
                }
            }

            controller.startPending(Key.DirectionDown, direction = 1)
            Snapshot.sendApplyNotifications()
            notifications = 0

            // Every frame during the 500 ms wait produces zero snapshot notifications.
            for (frameMs in 0L..496L step 16L) {
                controller.onFrame(frameMs, onStep)
            }
            Snapshot.sendApplyNotifications()
            assertEquals("Pending ticks must not write snapshot state", 0, notifications)

            // Crossing 500 ms transitions to Holding (1 notification).
            controller.onFrame(512L, onStep)
            Snapshot.sendApplyNotifications()
            assertEquals(1, notifications)
            notifications = 0

            // Frames between steps, and even a step that hits the end of the list, produce zero notifications.
            for (frameMs in 528L..912L step 16L) {
                controller.onFrame(frameMs, onStep)
            }
            Snapshot.sendApplyNotifications()
            assertEquals("Holding ticks and end-of-list must not write snapshot state", 0, notifications)

            // Release transitions to Resting (1 notification).
            controller.release(Key.DirectionDown)
            Snapshot.sendApplyNotifications()
            assertEquals(1, notifications)
            notifications = 0

            // Frames during the 300 ms rest produce zero notifications.
            for (frameMs in 1_000L..1_288L step 16L) {
                controller.onFrame(frameMs, onStep)
            }
            Snapshot.sendApplyNotifications()
            assertEquals("Resting ticks must not write snapshot state", 0, notifications)

            // Finishing the rest transitions to Idle (1 notification).
            controller.onFrame(1_300L, onStep)
            Snapshot.sendApplyNotifications()
            assertEquals(1, notifications)
        } finally {
            handle.dispose()
        }
    }
}
