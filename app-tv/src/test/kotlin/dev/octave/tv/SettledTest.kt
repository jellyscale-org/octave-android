package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ROSE = 0xFFF29AC0.toInt()
private const val GROUND = 0xFF101010.toInt()
private const val STROKE = 4
private const val WIDTH = 1000
private const val HEIGHT = 1000
private val SAFE = PixelBox(0, 0, WIDTH - 1, HEIGHT - 1)

// The focus gate judges a ring only once the screen round focus has settled: a capture caught partway through a lift
// is taken again, a ring that settles where no lift put it still fails, a screen still changing at the limit fails,
// and a failed capture is taken again, never skipped.
class SettledTest {
    // A 300 by 450 poster at (300, 200), lifted to 1.08 about its center: its ring's outer edge, 8 px out.
    private val unlifted = PixelBox(300, 200, 599, 649).grown(8)
    private val partway = lift(unlifted, 1.04f)
    private val lifted = lift(unlifted, 1.08f)
    private val area = lifted.grown(STROKE)

    // Each capture takes this long, as a screenshot and its pause do on the emulator.
    private val step = 150
    private var clock = 0

    @Test
    fun aCaptureTakenPartwayThroughALiftIsJudgedOnceSettled() {
        val settled = settle(listOf(ring(unlifted), ring(partway), ring(lifted), ring(lifted)))

        assertTrue("$settled", settled is Settled.Shown)
        assertNull((settled as Settled.Shown).capture.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    @Test
    fun aRingThatSettlesUnliftedFails() {
        val settled = settle(listOf(ring(unlifted), ring(unlifted)))

        assertTrue("$settled", settled is Settled.Shown)
        val problem = (settled as Settled.Shown).capture.ringProblem(lifted, STROKE, SAFE, ::isRose)
        assertNotNull("an unlifted ring passed", problem)
    }

    @Test
    fun aRingStillChangingAtTheLimitFails() {
        val settled = settle(List(10) { if (it % 2 == 0) ring(unlifted) else ring(partway) })

        assertTrue("$settled", settled is Settled.Unsettled)
        assertTrue("$settled", (settled as Settled.Unsettled).why.startsWith("UNSETTLED focus"))
    }

    // A field's rose caret blinks inside its ring, which has stopped moving.
    @Test
    fun aRingWithACaretBlinkingInsideSettles() {
        val caret = PixelBox(lifted.left + 40, lifted.centerY - 20, lifted.left + 42, lifted.centerY + 20)

        val settled = settle(listOf(ring(lifted, caret), ring(lifted), ring(lifted, caret), ring(lifted)))

        assertTrue("$settled", settled is Settled.Shown)
    }

    @Test
    fun aFailedCaptureIsTakenAgain() {
        val settled = settle(listOf(null, ring(lifted), null, ring(lifted)))

        assertTrue("$settled", settled is Settled.Shown)
        assertNull((settled as Settled.Shown).capture.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    @Test
    fun noCaptureAtAllFails() {
        val settled = settle(List(10) { null })

        assertEquals(Settled.Unsettled<Pixels>("NO SCREENSHOT in 1050 ms", null), settled)
    }

    private fun settle(captures: List<Pixels?>): Settled<Pixels> {
        val untaken = ArrayDeque(captures)
        return settledCapture(
            capture = { untaken.removeFirst() },
            agree = { earlier, next -> earlier.roseBox(area, ::isRose) == next.roseBox(area, ::isRose) },
            release = {},
            elapsed = { clock },
            pause = { clock += step },
        )
    }

    private fun isRose(pixel: Int) = pixel == ROSE

    private fun ring(box: PixelBox, filled: PixelBox? = null): Pixels {
        val argb = IntArray(WIDTH * HEIGHT) { GROUND }
        for (line in box.top..box.bottom) for (column in box.left..box.right) {
            val onEdge = column < box.left + STROKE || column > box.right - STROKE ||
                line < box.top + STROKE || line > box.bottom - STROKE
            if (onEdge) argb[line * WIDTH + column] = ROSE
        }
        if (filled != null) {
            for (line in filled.top..filled.bottom) for (column in filled.left..filled.right) argb[line * WIDTH + column] = ROSE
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
