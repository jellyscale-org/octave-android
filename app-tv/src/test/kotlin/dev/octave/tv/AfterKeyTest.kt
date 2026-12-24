package dev.octave.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The focus gate's read right after a key: a tree that lags a drawn ring is waited for; focus that is neither in the
// tree nor drawn is a gap, failed at once however soon after the key and however soon the tree would report focus
// again; and a tree that never reports focus fails at the limit. A key to or from a title's cast has one more read.
class AfterKeyTest {
    // Each read and screen takes this long, as a screenshot does on the emulator.
    private val step = 80
    private var clock = 0

    @Test
    fun focusInTheTreeAtOnceIsFound() {
        val result = readAfterKey(reads = listOf("Films"), rings = emptyList())

        assertEquals(AfterKey.Found("Films", 0), result)
    }

    @Test
    fun aTreeThatLagsTheRingIsWaitedFor() {
        val reads = List(7) { null } + "The Long Quiet"

        val result = readAfterKey(reads, rings = List(7) { true })

        assertEquals(AfterKey.Found("The Long Quiet", 7 * step), result)
    }

    // No ring as the key lands is a gap too, though the ring is drawn again at the next read.
    @Test
    fun noRingAsTheKeyLandsIsAGap() {
        val reads = List(7) { null } + "The Long Quiet"

        val result = readAfterKey(reads, rings = listOf(false, true, true, true, true, true, true))

        assertEquals(AfterKey.Gap("no focus in the tree and no ring on the screen 0 ms after the key"), result)
    }

    @Test
    fun noRingIsAGapEvenWhereFocusComesBack() {
        val result = readAfterKey(reads = listOf(null, null, null, null, "Films"), rings = listOf(true, true, false, false))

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

    @Test
    fun focusFoundOnlyPastTheLimitIsAGap() {
        clock = 2_100

        val result = readAfterKey(reads = listOf("Films"), rings = listOf(true))

        assertEquals(AfterKey.Gap("no focus in the tree 2100 ms after the key"), result)
    }

    // The read a move to or from the cast caught part-way. No ring is asked for and nothing waits before the next.
    @Test
    fun aKeyToOrFromTheCastHasOneMoreReadAtOnce() {
        val result = readAfterKey(reads = listOf(null, "Cast"), rings = emptyList(), mayReadAgain = true)

        assertEquals(AfterKey.Found("Cast", 0), result)
    }

    @Test
    fun focusMissingFromBothReadsIsAGap() {
        val result = readAfterKey(reads = listOf(null, null, "Cast"), rings = listOf(false), mayReadAgain = true)

        assertEquals(AfterKey.Gap("no focus in the tree and no ring on the screen 0 ms after the key"), result)
    }

    // A ring drawn after the second read is waited on as for any key, and its going is a gap: no further read is given.
    @Test
    fun aKeyToOrFromTheCastHasOnlyOneMoreRead() {
        val reads = listOf(null, null, null, "Cast")

        val result = readAfterKey(reads, rings = listOf(true, false), mayReadAgain = true)

        assertEquals(AfterKey.Gap("no focus in the tree and no ring on the screen $step ms after the key"), result)
    }

    private fun readAfterKey(
        reads: List<String?>,
        rings: List<Boolean>,
        mayReadAgain: Boolean = false,
    ): AfterKey<String> {
        val unread = ArrayDeque(reads)
        val screens = ArrayDeque(rings)
        return focusAfterKey(
            read = { unread.removeFirst() },
            ringDrawn = { screens.removeFirst() },
            elapsed = { clock },
            pause = { clock += step },
            mayReadAgain = mayReadAgain,
        )
    }
}
