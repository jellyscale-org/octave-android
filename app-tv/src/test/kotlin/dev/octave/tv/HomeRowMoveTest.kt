package dev.octave.tv

import android.graphics.Bitmap
import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import dev.octave.design.OctaveTokensTvDark
import dev.octave.tv.home.PICTURE_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

// Moving between the lead and Home's first row: where the row has room under the lead the page stays still; where it
// moves, it glides once, easing out, ending about 200 ms after the key with the row in its place; some ring is drawn in every frame, on the control focus left until
// the ring moves, once, to the one it reached. At the default text sizes that ring is whole in every frame; at large
// text a picture taller than half the screen may be cut by the screen's edge for part of the glide. With reduced
// motion the page jumps instead.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeRowMoveTest(private val textScale: Float) : HomeQuickPresses(textScale) {
    // A frame drawn after a key: where the page is, whether a whole ring is drawn, and how much rose stands beside the
    // control focus left and the one it reached.
    private data class Seen(val page: Float, val whole: Boolean, val onLeft: Int, val onReached: Int)

    @Test
    fun upIntoTheLeadGlidesWithTheRingInSight() = assertGlides(KEYCODE_DPAD_UP)

    @Test
    fun downFromTheLeadGlidesWithTheRingInSight() {
        slow(KEYCODE_DPAD_UP)
        assertGlides(KEYCODE_DPAD_DOWN)
    }

    // Keys pressed, and held, three frames apart while the page is still gliding: some ring in every frame.
    @Test
    fun keysWhileThePageGlidesKeepARingInSight() {
        val names = listOf("Play", "The Long Quiet")
        val down = KEYCODE_DPAD_DOWN
        val up = KEYCODE_DPAD_UP
        val presses = listOf(up to 0, up to 1, down to 0, down to 1, up to 0)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        presses.forEachIndexed { step, (key, repeat) ->
            compose.runOnUiThread {
                compose.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, key, repeat))
                compose.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, key, 0))
            }
            expected.press(key)
            repeat(if (step == presses.lastIndex) FRAMES else 3) { frame ->
                compose.mainClock.advanceTimeByFrame()
                val screen = compose.onRoot().captureToImage().asAndroidBitmap()
                val after = "${frame + 1} frames after key ${step + 1}"
                assertTrue("no ring $after", names.sumOf { roseBeside(screen, it) } > 0)
                val whole = screen.pixels().anyRing(RING_LEAST, RING_BAND, ::isRing) != null
                assertTrue("no whole ring $after", isLarge() || whole)
            }
        }
        compose.mainClock.autoAdvance = true
        assertSettled("keys while the page glides")
    }

    @Test
    fun withReducedMotionThePageJumps() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.waitForIdle()

        val seen = afterKey(KEYCODE_DPAD_UP)

        val moving = seen.zipWithNext { before, after -> before.page != after.page }
        assertTrue("the page moved in more than one frame: ${seen.map { it.page }}", moving.count { it } <= 1)
        assertRingInEveryFrame(seen)
        assertSettled("reduced motion")
    }

    private fun assertGlides(key: Int) {
        val name = KeyEvent.keyCodeToString(key)
        val seen = afterKey(key)

        val steps = seen.zipWithNext { before, after -> after.page - before.page }
        val firstMove = if (steps.any { it != 0f }) steps.indexOfFirst { it != 0f } else 0
        if (steps.any { it != 0f }) {
            val lastMove = steps.indexOfLast { it != 0f } + 1
            val distance = abs(seen.last().page - seen.first().page)
            val landing = landingFrame(distance)
            // Compose Animatable begins moving 1-3 frames after the key (LaunchedEffect dispatch + startTime latch).
            assertTrue("$name: the page started moving $firstMove frames after the key", firstMove <= 3)
            val elapsed = lastMove - firstMove
            val moved = "$name: the page moved for $elapsed frames, not about $landing (first=$firstMove, last=$lastMove)"
            assertTrue(moved, abs(elapsed - landing) <= 2)
            assertEasedOutMidway(name, abs(seen[firstMove + MIDWAY].page - seen.first().page), distance)
            val directions = steps.filter { it != 0f }.map { sign(it) }.distinct()
            assertEquals("$name: the page turned back on its way: $steps", 1, directions.size)
        }
        assertRingInEveryFrame(seen, firstMove)
        assertSettled(name)
    }

    // The frame after the key in which a glide this long comes to rest on its last whole pixel: easing out over 200 ms,
    // a short one is within half a pixel of its place sooner than a long one.
    private fun landingFrame(distance: Float): Int =
        (1..GLIDE_FRAMES).first { frame -> distance * (1f - eased(frame)) < 0.5f }

    // Halfway through its time the page has come as far as easing out takes it, most of the way, give or take a frame
    // and half a pixel.
    private fun assertEasedOutMidway(name: String, come: Float, distance: Float) {
        val least = distance * eased(MIDWAY - 1) - 0.5f
        val most = distance * eased(MIDWAY + 1) + 0.5f
        assertTrue("$name: $MIDWAY frames after the key the page had come $come of $distance px", come in least..most)
    }

    // How much of its way a glide has come that many frames after the key.
    private fun eased(frame: Int): Float {
        val (startX, startY, endX, endY) = OctaveTokensTvDark.sysMotionEasingEnter.toList()
        return CubicBezierEasing(startX, startY, endX, endY).transform(frame / GLIDE_FRAMES.toFloat())
    }

    // Some ring in every frame; once Animatable starts gliding the leaving row clear of Play / past the bottom edge,
    // check no overlap and a whole ring at the default text sizes.
    private fun assertRingInEveryFrame(seen: List<Seen>, firstMove: Int = 0) {
        var moved = false
        seen.drop(1).forEachIndexed { frame, it ->
            val after = "${frame + 1} frames after the key: $it"
            assertTrue("no ring $after", it.onLeft + it.onReached > 0)
            if (it.onReached > 0) moved = true
            if (frame + 1 > firstMove + 1) {
                assertTrue("a ring on both $after", it.onLeft == 0 || it.onReached == 0)
                assertTrue("the ring went back $after", !moved || it.onLeft == 0)
                assertTrue("no whole ring $after", isLarge() || it.whole)
            }
        }
        assertTrue("the ring never moved to ${expected.card}", moved)
    }

    // The frame before the key, then each frame after it.
    private fun afterKey(key: Int): List<Seen> {
        compose.waitForIdle()
        val left = expected.card
        compose.mainClock.autoAdvance = false
        val before = seen(left, left)
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        expected.press(key)
        val reached = expected.card
        val frames = List(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            seen(left, reached)
        }
        compose.mainClock.autoAdvance = true
        return listOf(before) + frames
    }

    private fun seen(left: String, reached: String): Seen {
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        val page = compose.onAllNodes(hasText("Recently added")).fetchSemanticsNodes().first().positionInRoot.y
        val whole = screen.pixels().anyRing(RING_LEAST, RING_BAND, ::isRing) != null
        val onReached = if (reached == left) 0 else roseBeside(screen, reached)
        return Seen(page, whole, roseBeside(screen, left), onReached)
    }

    // Rose in the bands beside a control's picture, or beside the control, where its ring is and a place line never.
    private fun roseBeside(screen: Bitmap, name: String): Int {
        val shape = shapeOf(name) ?: return 0
        val rose = StandardColors.focusRing.toArgb()
        val lines = shape.top.roundToInt().coerceAtLeast(0) until shape.bottom.roundToInt().coerceAtMost(screen.height)
        val bands = listOf(shape.left - BAND to shape.left, shape.right to shape.right + BAND)
        return bands.sumOf { (from, to) ->
            val columns = from.roundToInt().coerceAtLeast(0) until to.roundToInt().coerceAtMost(screen.width)
            lines.sumOf { line -> columns.count { column -> screen.getPixel(column, line) == rose } }
        }
    }

    // Where the control's picture, or else the control, is laid out, whether on screen or not.
    private fun shapeOf(name: String): Rect? {
        val picture = hasTestTag(PICTURE_TAG) and hasAnyAncestor(control(name))
        val node = compose.onAllNodes(picture, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
            ?: compose.onAllNodes(control(name)).fetchSemanticsNodes().firstOrNull()
            ?: return null
        return node.laidOut()
    }

    private fun SemanticsNode.laidOut(): Rect {
        val at = positionInRoot
        return Rect(at.x, at.y, at.x + size.width, at.y + size.height)
    }

    private fun isLarge() = textScale >= 1.3f

    companion object {
        // Long enough for any glide to have finished.
        private const val FRAMES = 30

        // 200 ms at 60 frames a second.
        private const val GLIDE_FRAMES = 12
        private const val MIDWAY = GLIDE_FRAMES / 2

        // As the focus gate reads a ring on a 1080p TV.
        private const val RING_LEAST = 48
        private const val RING_BAND = 8

        // Wide enough to hold a lifted picture's ring beside it, narrower than the gap to the next card.
        private const val BAND = 28f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales(): List<Array<Any>> =
            listOf(arrayOf<Any>(1f), arrayOf<Any>(1.15f), arrayOf<Any>(1.29f), arrayOf<Any>(2f))
    }
}
