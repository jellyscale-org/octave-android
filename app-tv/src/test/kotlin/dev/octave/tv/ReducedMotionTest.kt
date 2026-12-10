package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private const val CARDS = 40
private const val POSTER_STRIDE = 230
private const val LARGE_STRIDE = 1760
private const val GUTTER = 32

// The ring's top and bottom, each as wide as the ring reaches past the picture: 2 x 4 px x 8 px.
private const val RING_PIXELS = 64

// With the device asking for less motion, Home's rows jump to the focused card instead of gliding.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ReducedMotionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aRowGlidesWithFullMotion() {
        val frames = pressRightAlongARow(reducedMotion = false)
        val glides = movingFrames(frames).zipWithNext().count { (before, after) -> before && after }
        assertTrue("the row never glided", glides > 0)
    }

    @Test
    fun aRowJumpsWithReducedMotion() {
        val frames = pressRightAlongARow(reducedMotion = true)
        val moving = movingFrames(frames)
        assertTrue("the row never moved", moving.any { it })
        val glides = moving.zipWithNext().count { (before, after) -> before && after }
        assertEquals("the row moved in two frames running", 0, glides)
        assertEveryFrameShowsTheWholeCard(frames, POSTER_STRIDE)
    }

    @Test
    fun aHeldKeyJumpsAlongARowWithReducedMotion() = assertHeldKeyJumps(POSTER_STRIDE, presses = 25)

    @Test
    @Config(fontScale = 2f)
    fun aHeldKeyJumpsAlongARowOfLargeCardsWithReducedMotion() = assertHeldKeyJumps(LARGE_STRIDE, presses = 8)

    private fun assertHeldKeyJumps(stride: Int, presses: Int) {
        val home = longRowHome(CARDS)
        compose.showToRemote(compose.activityRule.scenario, home, reducedMotion = true)

        val right = compose.hold(home, KEYCODE_DPAD_RIGHT, presses, everyMillis = 50, stride = stride)
        assertEveryFrameShowsTheWholeCard(right, stride)
        assertEquals("right ended on another card", presses, right.last().card)
        val left = compose.hold(home, KEYCODE_DPAD_LEFT, presses, everyMillis = 50, stride = stride)
        assertEveryFrameShowsTheWholeCard(left, stride)
        assertEquals("left ended on another card", 0, left.last().card)
        // Once the key is let go, the row is already where it rests.
        val settled = left.filterNot { it.held }.drop(1).map { it.scroll }.distinct()
        assertEquals("the row moved after the key was let go", 1, settled.size)
    }

    // Right, slowly, along a row long enough to scroll.
    private fun pressRightAlongARow(reducedMotion: Boolean): List<Frame> {
        val home = longRowHome(CARDS)
        compose.showToRemote(compose.activityRule.scenario, home, reducedMotion)
        return compose.hold(home, KEYCODE_DPAD_RIGHT, presses = 10, everyMillis = 400, stride = POSTER_STRIDE)
    }

    private fun movingFrames(frames: List<Frame>): List<Boolean> =
        frames.zipWithNext { before, after -> abs(after.scroll - before.scroll) > 0 }

    private fun assertEveryFrameShowsTheWholeCard(frames: List<Frame>, stride: Int) {
        frames.forEachIndexed { index, frame ->
            assertTrue("frame $index has no ring: $frame", frame.ring >= RING_PIXELS)
            assertTrue("frame $index cuts the focused card: $frame", frame.visible >= stride - GUTTER)
        }
    }
}
