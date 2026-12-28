package dev.octave.tv

import android.os.SystemClock
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// The focus gate tells its oracle of a step's keys before it presses them, to know a key to or from a title's cast.
@RunWith(RobolectricTestRunner::class)
class OracleTest {
    @Test
    fun tellingBeforeThePressChangesNothingTheGateExpects() {
        for (seed in 1..3) {
            val toldAfter = walk(seed) { oracle, step ->
                press()
                oracle.tell(step)
            }
            val toldBefore = walk(seed) { oracle, step ->
                oracle.tell(step)
                press()
            }

            assertEquals("seed $seed", toldAfter, toldBefore)
        }
    }

    // Home's Details opens a show on Resume, with its seasons and episodes above the cast.
    @Test
    fun onlyAKeyThatShowsOrLeavesTheCastIsToldAsOne() {
        val oracle = HomeOracle("Maya")
        taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_CENTER).forEach(oracle::tell)
        val keys = taps(
            KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP,
        )

        val toOrFromCast = keys.map(oracle::tell)

        assertEquals(listOf(false, false, true, false, false, false, true, false), toOrFromCast)
    }

    // The short gate's second and third endings open Home afresh and walk only what rebuilds the whole tour's end.
    @Test
    fun anEndingFromTheRebuiltWalkEndPressesWhatItPressesAfterTheWholeTour() {
        for (seed in listOf(2, 3)) {
            assertEquals("seed $seed", ending(tour(), seed), ending(walkEnd(), seed))
        }
    }

    // What one of the gate's endings presses and expects, after the steps walked before it.
    private fun ending(before: List<Step>, seed: Int): List<Pair<Step, Expected>> {
        val random = Random(seed)
        val oracle = HomeOracle("Maya")
        var walked = 0
        return gateSteps(before) { randomStep(random, oracle) }.map { step ->
            val atRandom = walked++ >= before.size
            oracle.tell(step)
            if (atRandom && KEYCODE_DPAD_CENTER in step.keys && oracle.playing) oracle.tell(Step.Tap(KEYCODE_BACK))
            val expected = oracle.expected
            oracle.settle()
            step to expected
        }.toList().drop(before.size)
    }

    // The gate's opening walk and then its random steps: each step, and what the gate expects after it.
    private fun walk(seed: Int, take: (HomeOracle, Step) -> Unit): List<Pair<Step, Expected>> {
        val random = Random(seed)
        val oracle = HomeOracle("Maya")
        val opening = homePages()
        return List(opening.size + 500) { index ->
            val step = opening.getOrNull(index) ?: randomStep(random, oracle)
            take(oracle, step)
            // As the gate leaves the player a random Select opens.
            if (index >= opening.size && oracle.playing) oracle.tell(Step.Tap(KEYCODE_BACK))
            val expected = oracle.expected
            oracle.settle()
            step to expected
        }
    }

    // A press and the read after it take time on the emulator.
    private fun press() = SystemClock.sleep(600)
}
