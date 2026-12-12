package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The focus gate's read right after a key: a tree that lags a drawn ring is waited for; focus that is neither in
// the tree nor drawn is a gap, failed at once however soon the tree would report focus again.
class AfterKeyTest {
    @Test
    fun focusInTheTreeAtOnceIsFound() {
        val result = focusAfterKey(read = { "Films" }, ringDrawn = { false }, pause = {}, pauseMillis = 25, limitMillis = 2_000)

        assertEquals(AfterKey.Found("Films", 0), result)
    }

    @Test
    fun aTreeThatLagsADrawnRingIsWaitedFor() {
        val reads = ArrayDeque(listOf(null, null, "Films"))

        val result = focusAfterKey(read = { reads.removeFirst() }, ringDrawn = { true }, pause = {}, pauseMillis = 25, limitMillis = 2_000)

        assertEquals(AfterKey.Found("Films", 50), result)
    }

    @Test
    fun noFocusAndNoRingIsAGapEvenWhereFocusComesBack() {
        val reads = ArrayDeque(listOf(null, "Films"))

        val result = focusAfterKey(read = { reads.removeFirst() }, ringDrawn = { false }, pause = {}, pauseMillis = 25, limitMillis = 2_000)

        assertTrue("a gap passed: $result", result is AfterKey.Gap)
    }

    @Test
    fun aRingThatGoesWhileTheTreeLagsIsAGap() {
        val reads = ArrayDeque(listOf(null, null, null, "Films"))
        val rings = ArrayDeque(listOf(true, false))

        val result = focusAfterKey(read = { reads.removeFirst() }, ringDrawn = { rings.removeFirst() }, pause = {}, pauseMillis = 25, limitMillis = 2_000)

        assertTrue("a gap passed: $result", result is AfterKey.Gap)
    }

    @Test
    fun aTreeThatNeverReportsFocusIsAGap() {
        val result = focusAfterKey<String>(read = { null }, ringDrawn = { true }, pause = {}, pauseMillis = 25, limitMillis = 2_000)

        assertTrue("a gap passed: $result", result is AfterKey.Gap)
    }
}
