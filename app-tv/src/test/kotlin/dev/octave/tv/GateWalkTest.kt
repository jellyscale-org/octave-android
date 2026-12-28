package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

// The focus gate walks its whole scripted tour, however long, and only then presses at random.
class GateWalkTest {
    private val tour = times(1_000, KEYCODE_DPAD_UP) + Step.Burst(listOf(KEYCODE_DPAD_UP))
    private val random = Step.Tap(KEYCODE_DPAD_DOWN)

    @Test
    fun theWholeTourIsWalkedBeforeTheRandomTapsHoweverLongItIs() {
        val walked = gateSteps(tour) { random }.toList()

        assertEquals(tour, walked.take(tour.size))
        assertEquals(List(RANDOM_TAPS) { random }, walked.drop(tour.size))
        requireWholeWalk(tour, walked)
    }

    @Test
    fun heldKeysAndBurstsAreExtraToTheRandomTaps() {
        val randoms = ArrayDeque<Step>()
        repeat(RANDOM_TAPS) { randoms.addAll(listOf(Step.Hold(KEYCODE_DPAD_DOWN, 3), random)) }

        val walked = gateSteps(tour) { randoms.removeFirst() }.toList()

        assertEquals(RANDOM_TAPS * 2, walked.size - tour.size)
    }

    // Where a random step goes depends on where the steps before it left the app.
    @Test
    fun aRandomStepIsAskedForOnlyOnceTheStepsBeforeItAreTaken() {
        var taken = 0
        val askedAfter = mutableListOf<Int>()

        for (step in gateSteps(tour) { random.also { askedAfter.add(taken) } }) taken++

        assertEquals(List(RANDOM_TAPS) { tour.size + it }, askedAfter)
    }

    @Test
    fun aWalkCutShortOfTheToursEndFails() {
        val walked = gateSteps(tour) { random }.take(tour.size - 1).toList()

        assertThrows(IllegalStateException::class.java) { requireWholeWalk(tour, walked) }
    }

    @Test
    fun aWalkCutShortOfItsRandomTapsFails() {
        val walked = gateSteps(tour) { random }.take(tour.size + RANDOM_TAPS - 1).toList()

        assertThrows(IllegalStateException::class.java) { requireWholeWalk(tour, walked) }
    }

    @Test
    fun threeEndingsEachWholeAndNoTwoAlikeAreTheShortGates() {
        requireThreeEndings(listOf(ending(KEYCODE_DPAD_UP), ending(KEYCODE_DPAD_DOWN), ending(KEYCODE_DPAD_LEFT)))
    }

    @Test
    fun aMissingShortOrRepeatedEndingFails() {
        val two = listOf(ending(KEYCODE_DPAD_UP), ending(KEYCODE_DPAD_DOWN))
        val short = ending(KEYCODE_DPAD_LEFT).drop(1)

        assertThrows(IllegalStateException::class.java) { requireThreeEndings(two) }
        assertThrows(IllegalStateException::class.java) { requireThreeEndings(two + listOf(short)) }
        assertThrows(IllegalStateException::class.java) { requireThreeEndings(two + listOf(two.last())) }
    }

    private fun ending(key: Int): List<Step> = times(RANDOM_TAPS, key)
}
