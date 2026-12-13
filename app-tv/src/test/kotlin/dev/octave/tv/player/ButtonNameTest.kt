package dev.octave.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

// Where a focused button's name starts: centered under the button, and moved inward only as far as it must to stay
// between the safe edges, at 0 and 1000 here.
class ButtonNameTest {
    @Test
    fun aNameRoomEnoughIsCentered() = assertEquals(400, nameLeft(center = 500, width = 200, rightEdge = 1000))

    @Test
    fun aNameAtTheLeftEdgeStartsOnIt() = assertEquals(0, nameLeft(center = 60, width = 200, rightEdge = 1000))

    @Test
    fun aNameAtTheRightEdgeEndsOnIt() = assertEquals(800, nameLeft(center = 960, width = 200, rightEdge = 1000))
}
