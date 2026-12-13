package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ROSE = 0xFFF29AC0.toInt()
private const val GROUND = 0xFF101010.toInt()
private const val STROKE = 4
private val SAFE = PixelBox(96, 54, 1823, 1025)

// The ring reader the checks of the focus ring rest on: a focused poster's ring is read as drawn only where its
// rose closes round the poster where the lift puts it, inside the safe area.
class RingsTest {
    // A 300 by 450 poster at (400, 300), lifted to 1.08 about its center: its ring's outer edge, 8 px out, lifted.
    private val poster = PixelBox(400, 300, 699, 749)
    private val lifted = lift(poster.grown(8), 1.08f)
    private val unlifted = poster.grown(8)

    @Test
    fun aClosedRingWhereTheLiftPutsItIsDrawn() {
        val screen = screen { outline(lifted) }

        assertNull(screen.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    // A rose word beside the ring, as the current letter beside a focused one, touches it and is not part of it.
    @Test
    fun roseTouchingTheRingIsNotTheRing() {
        val screen = screen {
            outline(lifted)
            fill(PixelBox(lifted.centerX, lifted.top - 12, lifted.centerX + 20, lifted.top))
            fill(PixelBox(lifted.centerX, lifted.bottom, lifted.centerX + 20, lifted.bottom + 12))
        }

        assertNull(screen.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    @Test
    fun roseOnlyAtTheMiddleOfEachEdgeIsNoRing() {
        val screen = screen {
            listOf(
                lifted.left to lifted.centerY,
                lifted.right to lifted.centerY,
                lifted.centerX to lifted.top,
                lifted.centerX to lifted.bottom,
            ).forEach { (column, line) -> this[line * WIDTH + column] = ROSE }
        }

        assertEquals("NO VISIBLE FOCUS RING", screen.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    @Test
    fun aRingThatDidNotLiftIsNotRoundFocus() {
        val screen = screen { outline(unlifted) }

        assertNotNull("an unlifted ring passed", screen.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    // The account button's avatar lifts to 1.04, which moves its ring a pixel at each edge, inside the slack.
    @Test
    fun aSmallControlsRingThatDidNotLiftIsNotLifted() {
        val avatarLifted = PixelBox(103, 103, 176, 176)
        val avatarUnlifted = PixelBox(104, 104, 175, 175)

        fun problem(drawn: PixelBox) =
            screen { outline(drawn) }.ringProblem(avatarLifted, STROKE, SAFE, ::isRose, unlifted = avatarUnlifted)
        val still = problem(avatarUnlifted)
        // A pixel in at the left and top from where the lift puts it: as near the unlifted ring as the lifted one.
        val halfway = problem(PixelBox(105, 105, 176, 176))
        val moved = problem(avatarLifted)

        assertTrue("an unlifted ring passed: $still", still?.startsWith(NOT_YET_LIFTED) == true)
        assertTrue("a ring as near unlifted passed: $halfway", halfway?.startsWith("RING NOT LIFTED") == true)
        assertNull(moved)
    }

    // The player's round Play button as the emulator draws it lifted: a pixel out from its unlifted ring at every
    // edge, where the lift's own box is two out, the outermost pixel too faint to read.
    @Test
    fun aSmallControlsRingLiftedAPixelOutIsLifted() {
        val unliftedPlay = PixelBox(178, 936, 265, 1023)
        val liftedPlay = PixelBox(176, 934, 267, 1025)

        val problem = screen { outline(PixelBox(177, 935, 266, 1024)) }
            .ringProblem(liftedPlay, STROKE, SAFE, ::isRose, unlifted = unliftedPlay)

        assertNull(problem)
    }

    @Test
    fun aRingCutByAClipIsNoRing() {
        // A scroller's clip ten pixels inside the ring's left edge.
        val clip = lifted.left + 10
        val screen = screen {
            outline(lifted)
            for (line in 0 until HEIGHT) for (column in 0 until clip) this[line * WIDTH + column] = GROUND
        }

        assertEquals("NO VISIBLE FOCUS RING", screen.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    @Test
    fun aGapInOneEdgeIsNoRing() {
        val screen = screen {
            outline(lifted)
            for (line in lifted.top until lifted.top + STROKE) for (column in 500 until 520) this[line * WIDTH + column] = GROUND
        }

        assertEquals("NO VISIBLE FOCUS RING", screen.ringProblem(lifted, STROKE, SAFE, ::isRose))
    }

    @Test
    fun aWholeRingPastTheSafeAreaIsOutsideIt() {
        val atEdge = PixelBox(80, 300, 400, 700)
        val screen = screen { outline(atEdge) }

        val problem = screen.ringProblem(atEdge, STROKE, SAFE, ::isRose)
        assertTrue("a ring past the safe area passed: $problem", problem.orEmpty().startsWith("OUTSIDE THE SAFE AREA"))
    }

    @Test
    fun aRingIsFoundAnywhereButARoseDiscIsNot() {
        val disc = PixelBox(1200, 300, 1295, 395)
        val screen = screen {
            fill(disc)
            // The disc's mark, cut out of it.
            for (line in 330..365) for (column in 1230..1265) this[line * WIDTH + column] = GROUND
        }
        assertNull("a disc read as a ring", screen.anyRing(least = 40, band = 8, ::isRose))

        val ringed = screen { outline(lifted) }
        assertNotNull("no ring found", ringed.anyRing(least = 40, band = 8, ::isRose))
    }

    private fun isRose(pixel: Int) = pixel == ROSE

    private fun screen(draw: IntArray.() -> Unit): Pixels {
        val argb = IntArray(WIDTH * HEIGHT) { GROUND }
        argb.draw()
        return Pixels(WIDTH, HEIGHT, argb)
    }

    private fun IntArray.outline(box: PixelBox) {
        for (line in box.top..box.bottom) for (column in box.left..box.right) {
            val onEdge = column < box.left + STROKE || column > box.right - STROKE ||
                line < box.top + STROKE || line > box.bottom - STROKE
            if (onEdge) this[line * WIDTH + column] = ROSE
        }
    }

    private fun IntArray.fill(box: PixelBox) {
        for (line in box.top..box.bottom) for (column in box.left..box.right) this[line * WIDTH + column] = ROSE
    }

    private fun lift(box: PixelBox, lift: Float): PixelBox {
        val middleX = (box.left + box.right) / 2f
        val middleY = (box.top + box.bottom) / 2f
        fun scaled(middle: Float, edge: Int) = Math.round(middle + lift * (edge - middle))
        return PixelBox(scaled(middleX, box.left), scaled(middleY, box.top), scaled(middleX, box.right), scaled(middleY, box.bottom))
    }

    private companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
    }
}
