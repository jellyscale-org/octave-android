package dev.octave.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

private const val HALF_THE_O = 0.05f

// A panel whose facts change its height under the loader.
class LoaderClearanceTest {
    @Test
    fun theLoaderStaysWhereItIsWhileThePanelLeavesItWhole() {
        val clearance = Clearance(0.5f)

        assertEquals(0.5f, clearance.under(0.6f, HALF_THE_O))
        assertEquals(0.5f, clearance.under(0.4f, HALF_THE_O))
    }

    @Test
    fun theLoaderMovesUpBeforeThePanelCoversAnyOfIt() {
        val clearance = Clearance(0.5f)

        assertEquals(0.75f, clearance.under(0.75f, HALF_THE_O))
        assertEquals(0.75f, clearance.under(0.6f, HALF_THE_O))
    }
}

private fun assertEquals(expected: Float, actual: Float) = assertEquals(expected, actual, 0f)
