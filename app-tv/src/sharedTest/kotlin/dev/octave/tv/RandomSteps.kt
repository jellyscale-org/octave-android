package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import kotlin.random.Random

private val DIRECTIONS = listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)

// The focus gate's next step at random, from where its oracle is.
internal fun randomStep(random: Random, oracle: HomeOracle): Step {
    if (oracle.onRail) return randomRailStep(random, oracle)
    val roll = random.nextInt(100)
    if (roll < 66) return Step.Tap(oracle.movingKeys.random(random))
    if (roll < 76) return Step.Hold(DIRECTIONS.random(random), random.nextInt(3, 10))
    if (roll < 86) return Step.Burst(List(random.nextInt(3, 7)) { DIRECTIONS.random(random) })
    // Select in Finish by's sheet would choose a time.
    if (roll < 92 && !oracle.maySelect) return Step.Tap(oracle.movingKeys.random(random))
    if (roll < 88) return Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
    if (roll < 92) return Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT))
    if (roll < 96) return Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_BACK))
    return Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_DOWN))
}

// Back on the menu leaves Octave unless it closes a page, so in a burst it only follows a Right that leaves the
// menu first.
private fun randomRailStep(random: Random, oracle: HomeOracle): Step {
    if (random.nextInt(100) < 15) return Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_BACK))
    return Step.Tap(oracle.movingKeys.random(random))
}
