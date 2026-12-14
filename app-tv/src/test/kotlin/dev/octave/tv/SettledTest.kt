package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ROSE = 0xFFF29AC0.toInt()
private const val GROUND = 0xFF101010.toInt()
private const val STROKE = 4
private const val WIDTH = 1000
private const val HEIGHT = 1000
private val SAFE = PixelBox(0, 0, WIDTH - 1, HEIGHT - 1)

// The focus gate judges each capture once focus has settled in the tree: a ring caught partway through its lift is
// taken again until it ends lifted, and so is a tree that names nothing while the screen draws a ring; a ring missing
// or clipped, and focus that is neither named nor drawn, fail at the capture that shows them, whatever follows; a ring
// that never lifts fails at the limit; a failed capture is taken again; and a pass past the limit fails.
class SettledTest {
    // A 300 by 450 poster at (300, 200), lifted to 1.08 about its center: its ring's outer edge, 8 px out.
    private val unlifted = PixelBox(300, 200, 599, 649).grown(8)
    private val partway = lift(unlifted, 1.04f)
    private val lifted = lift(unlifted, 1.08f)

    // Each capture and its pause take this long on the emulator.
    private val step = 150
    private var clock = 0

    @Test
    fun aRingCaughtPartwayThroughItsLiftPassesOnceLifted() {
        val settled = settle(listOf(ring(unlifted), ring(partway), ring(lifted)))

        assertTrue("$settled", settled is Settled.Passed)
        assertNull((settled as Settled.Passed).capture.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    // A busy device can show the same frame again before it draws the lift.
    @Test
    fun aLiftDrawnLateStillPasses() {
        val settled = settle(listOf(ring(unlifted), ring(unlifted), ring(unlifted), ring(lifted)))

        assertTrue("$settled", settled is Settled.Passed)
    }

    @Test
    fun aRingThatNeverLiftsFailsAtTheLimit() {
        val settled = settle(List(10) { ring(unlifted) })

        assertTrue("$settled", settled is Settled.Failed)
        assertTrue("$settled", (settled as Settled.Failed).why.endsWith("still 1050 ms after focus settled"))
    }

    @Test
    fun noRingSeenOnceFailsThoughALaterCaptureIsWhole() {
        val settled = settle(listOf(blank(), ring(lifted), ring(lifted)))

        assertEquals("NO VISIBLE FOCUS RING", (settled as Settled.Failed).why)
    }

    @Test
    fun aClippedRingSeenOnceFailsThoughALaterCaptureIsWhole() {
        val clipped = ring(lifted, cut = PixelBox(lifted.left, lifted.top, lifted.right, lifted.top + 40))

        val settled = settle(listOf(clipped, ring(lifted)))

        assertTrue("$settled", settled is Settled.Failed)
    }

    // A small control's ring seen once three pixels up, past the safe area's top, then where its lift puts it.
    @Test
    fun aRingSeenOnceOutOfPlaceFailsThoughALaterCaptureIsRight() {
        val expected = PixelBox(97, 54, 205, 162)
        val unliftedThere = PixelBox(99, 56, 203, 160)
        val safe = PixelBox(0, 54, WIDTH - 1, HEIGHT - 1)
        val captures = ArrayDeque(listOf(ring(PixelBox(97, 51, 205, 159)), ring(expected)))

        val settled = settledCapture(
            capture = { captures.removeFirst() },
            judge = { judge(it, expected, unliftedThere, safe) },
            release = {},
            elapsed = { clock },
            pause = { clock += step },
        )

        assertTrue("$settled", (settled as Settled.Failed).why.startsWith("RING NOT ROUND FOCUS"))
    }

    @Test
    fun aFailedCaptureIsTakenAgain() {
        val settled = settle(listOf(null, ring(lifted)))

        assertTrue("$settled", settled is Settled.Passed)
    }

    // A tree that names nothing while the screen draws a ring has not caught up with it: the capture is taken again.
    @Test
    fun aReadThatNamesNothingWhileARingIsDrawnIsTakenAgain() {
        val settled = settleReads(listOf(NO_FOCUS, NO_FOCUS, null), listOf(ring(lifted), ring(lifted), ring(lifted)))

        assertTrue("$settled", settled is Settled.Passed)
    }

    // Nothing named and nothing drawn is a gap at the capture that shows it, whatever follows.
    @Test
    fun aReadThatNamesNothingWithNoRingFailsAtOnce() {
        val settled = settleReads(listOf(NO_FOCUS, null), listOf(blank(), ring(lifted)))

        assertEquals(NO_FOCUS, (settled as Settled.Failed).why)
    }

    @Test
    fun noCaptureAtAllFails() {
        val settled = settle(List(10) { null })

        assertEquals(Settled.Failed<Pixels>("NO SCREENSHOT in 1050 ms", null), settled)
    }

    // A capture can take long on a busy device: a pass that comes past the limit is not a pass.
    @Test
    fun aPassPastTheLimitFails() {
        val slow = ArrayDeque(listOf(ring(unlifted), ring(lifted)))
        val settled = settledCapture(
            capture = { slow.removeFirst().also { clock += 800 } },
            judge = { judge(it) },
            release = {},
            elapsed = { clock },
            pause = { clock += step },
        )

        assertTrue("$settled", (settled as Settled.Failed).why.startsWith("UNSETTLED focus"))
    }

    private fun settle(captures: List<Pixels?>): Settled<Pixels> {
        val untaken = ArrayDeque(captures)
        return settledCapture(
            capture = { untaken.removeFirst() },
            judge = { judge(it) },
            release = {},
            elapsed = { clock },
            pause = { clock += step },
        )
    }

    // The gate judging a read its own tree made of each capture.
    private fun settleReads(problems: List<String?>, captures: List<Pixels>): Settled<Pixels> {
        val unread = ArrayDeque(problems)
        val untaken = ArrayDeque(captures)
        return settledCapture(
            capture = { untaken.removeFirst() },
            judge = { shot -> judged(unread.removeFirst()) { shot.anyRing(24, STROKE, ::isRose) != null } },
            release = {},
            elapsed = { clock },
            pause = { clock += step },
        )
    }

    // As the gate judges a capture: only what the screen contradicts is taken again.
    private fun judge(
        capture: Pixels,
        expected: PixelBox = lifted,
        before: PixelBox = unlifted,
        safe: PixelBox = SAFE,
    ): Judged = judged(capture.ringProblem(expected, STROKE, safe, ::isRose, unlifted = before)) {
        capture.anyRing(24, STROKE, ::isRose) != null
    }

    private fun isRose(pixel: Int) = pixel == ROSE

    private fun blank() = Pixels(WIDTH, HEIGHT, IntArray(WIDTH * HEIGHT) { GROUND })

    // The ring's outline, less what `cut` covers.
    private fun ring(box: PixelBox, cut: PixelBox? = null): Pixels {
        val argb = IntArray(WIDTH * HEIGHT) { GROUND }
        for (line in box.top..box.bottom) for (column in box.left..box.right) {
            val onEdge = column < box.left + STROKE || column > box.right - STROKE ||
                line < box.top + STROKE || line > box.bottom - STROKE
            val isCut = cut != null && line in cut.top..cut.bottom && column in cut.left..cut.right
            if (onEdge && !isCut) argb[line * WIDTH + column] = ROSE
        }
        return Pixels(WIDTH, HEIGHT, argb)
    }

    private fun lift(box: PixelBox, lift: Float): PixelBox {
        val middleX = (box.left + box.right) / 2f
        val middleY = (box.top + box.bottom) / 2f
        fun scaled(middle: Float, edge: Int) = Math.round(middle + lift * (edge - middle))
        return PixelBox(scaled(middleX, box.left), scaled(middleY, box.top), scaled(middleX, box.right), scaled(middleY, box.bottom))
    }
}
