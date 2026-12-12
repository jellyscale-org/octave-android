package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The focus gate's read right after a key: a tree that lags a drawn ring is waited for, and the frame the key lands
// in may show no ring; past that, focus that is neither in the tree nor drawn is a gap, failed at once however soon
// the tree would report focus again, and a tree that never reports focus fails at the limit.
class AfterKeyTest {
    // Each read and screen takes this long, as a screenshot does on the emulator.
    private val step = 80
    private var clock = 0

    @Test
    fun focusInTheTreeAtOnceIsFound() {
        val result = readAfterKey(reads = listOf("Films"), rings = emptyList())

        assertEquals(AfterKey.Found("Films", 0), result)
    }

    // As measured on Home: no ring as the key lands, the ring drawn again before 200 ms, the tree catching up later.
    @Test
    fun noRingAsTheKeyLandsThenATreeThatLagsTheRingIsWaitedFor() {
        val reads = List(7) { null } + "The Long Quiet"

        val result = readAfterKey(reads, rings = listOf(false, false, true, true, true, true, true))

        assertEquals(AfterKey.Found("The Long Quiet", 7 * step), result)
    }

    @Test
    fun noRingPastTheKeysFrameIsAGapEvenWhereFocusComesBack() {
        val result = readAfterKey(reads = listOf(null, null, null, null, "Films"), rings = listOf(false, false, false, false))

        assertTrue("a gap passed: $result", result is AfterKey.Gap)
        assertTrue("$result", (result as AfterKey.Gap).why.contains("no ring"))
    }

    @Test
    fun aRingThatGoesWhileTheTreeLagsIsAGap() {
        val reads = List(6) { null } + "Films"

        val result = readAfterKey(reads, rings = listOf(true, true, true, false, true, true))

        assertTrue("a gap passed: $result", result is AfterKey.Gap)
    }

    @Test
    fun aTreeThatNeverReportsFocusIsAGapAtTheLimit() {
        val reads = List(40) { null }

        val result = readAfterKey(reads, rings = List(40) { true })

        assertTrue("a gap passed: $result", result is AfterKey.Gap)
        assertTrue("$result", (result as AfterKey.Gap).why.startsWith("no focus in the tree 2"))
    }

    private fun readAfterKey(reads: List<String?>, rings: List<Boolean>): AfterKey<String> {
        val unread = ArrayDeque(reads)
        val screens = ArrayDeque(rings)
        return focusAfterKey(
            read = { unread.removeFirst() },
            ringDrawn = { screens.removeFirst() },
            elapsed = { clock },
            pause = { clock += step },
        )
    }
}
