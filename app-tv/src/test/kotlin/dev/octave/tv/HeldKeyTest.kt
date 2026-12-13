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
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private const val CARDS = 40
private const val PRESSES = 25

// The most the row moves in one frame holding Right (ahead) and Left (behind), measured frame by frame, for a hold
// that starts with the row at rest. Holding a key must do no worse. At default text these are what Compose's own
// bring-into-view scrolling did. Where one card fills the row, a card behind trails by its words, and may trail by
// no more than the inset and its picture less 8 px, 536 px, before its ring leaves: the frame after each Left moves
// a card's stride less that, 1224 px, plus however far the row still lagged the card before. A hold that starts
// while the row still glides the other way adds that glide, so these bounds are for holds from rest. Ahead at 83
// and 100 ms the bounds are not forced by the ring: they are the most today's motion moves, because once the row
// has had to hurry it glides on twice as stiff, which keeps a 50 ms hold at default text moving as it did.
data class Smoothness(
    val everyMillis: Int,
    val textScale: Float,
    val stride: Int,
    val largestAhead: Int,
    val largestBehind: Int,
) {
    override fun toString() = "a repeat every $everyMillis ms, text at $textScale"
}

// Left or Right held on a long row of Home.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HeldKeyTest(private val smooth: Smoothness) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aHeldKeyGlidesAlongALongRow() {
        RuntimeEnvironment.setFontScale(smooth.textScale)
        val home = longRowHome(CARDS)
        compose.showToRemote(compose.activityRule.scenario, home)

        val right = compose.hold(home, KEYCODE_DPAD_RIGHT, PRESSES, smooth.everyMillis, smooth.stride)
        assertGlides("right", right, card = PRESSES, largestStep = smooth.largestAhead)
        val left = compose.hold(home, KEYCODE_DPAD_LEFT, PRESSES, smooth.everyMillis, smooth.stride)
        assertGlides("left", left, card = 0, largestStep = smooth.largestBehind)
    }

    private fun assertGlides(way: String, frames: List<Frame>, card: Int, largestStep: Int) {
        // Every frame drawn shows the focused card's ring.
        val ringless = frames.count { it.ring < RING_PIXELS }
        assertEquals("$way frames without the focus ring", 0, ringless)
        val steps = frames.zipWithNext { before, after -> abs(after.scroll - before.scroll) }
        val largest = steps.max()
        assertTrue("$way moved $largest px in a frame", largest <= largestStep)

        // From the first frame that scrolls to the last while the key is held, the row never stands still.
        val held = steps.take(frames.count { it.held } - 1)
        val scrolling = held.drop(held.indexOfFirst { it > 0 })
        assertEquals("$way stood still while the key was held: $held", 0, scrolling.count { it == 0 })

        val last = frames.last()
        assertEquals("$way ended on another card", card, last.card)
        assertTrue("$way ended with the card cut: $last", last.visible >= smooth.stride - GUTTER)
    }

    companion object {
        private const val GUTTER = 32

        // The ring's top and bottom, each as wide as the ring reaches past the picture: 2 x 4 px x 8 px.
        private const val RING_PIXELS = 64
        private const val POSTER_STRIDE = 230

        // One large card, filling the content's room beside the rail, and its gutter.
        private const val LARGE_STRIDE = 1736

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun measured(): List<Smoothness> = listOf(1f, 1.29f).flatMap { scale ->
            listOf(
                // Measured at 198 px posters from beside the rail: a row starting to move catches up once by up to
                // 111 px ahead and 108 px behind, then steps 80 to 84 px a frame.
                Smoothness(50, scale, POSTER_STRIDE, largestAhead = 111, largestBehind = 108),
                Smoothness(83, scale, POSTER_STRIDE, largestAhead = 68, largestBehind = 68),
                Smoothness(100, scale, POSTER_STRIDE, largestAhead = 63, largestBehind = 63),
            )
        } + listOf(1.3f, 2f).flatMap { scale ->
            // Re-measured with the large picture's ring room counted out of the follower's least-in-view: the
            // row hurries a little more to keep the lifted ring in sight.
            listOf(
                Smoothness(50, scale, LARGE_STRIDE, largestAhead = 1120, largestBehind = 1500),
                Smoothness(83, scale, LARGE_STRIDE, largestAhead = 547, largestBehind = 1320),
                Smoothness(100, scale, LARGE_STRIDE, largestAhead = 549, largestBehind = 1290),
            )
        }
    }
}
