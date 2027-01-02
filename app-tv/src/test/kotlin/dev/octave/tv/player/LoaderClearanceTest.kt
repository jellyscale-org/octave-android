package dev.octave.tv.player

import org.junit.Assert.assertEquals
import org.junit.Test

private const val HALF_THE_O = 0.05f
private const val O_LEFT = 912.5f
private const val O_RIGHT = 1007.5f
private const val HALF_O_PX = 52f
private const val GAP_PX = 8f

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

    @Test
    fun theLoaderStaysWhenTextIsClearVerticallyOrHorizontally() {
        val wait = WaitOCenter()
        val lines = listOf(
            // Exactly 8 px below the O's bottom (540 + 52 = 592 -> 600).
            ScreenRect(600f, 600f, 1320f, 720f),
            // Exactly 8 px above the O's top (540 - 52 = 488 -> 480).
            ScreenRect(600f, 400f, 1320f, 480f),
            // Horizontally more than 8 px away from the O.
            ScreenRect(0f, 500f, O_LEFT - GAP_PX, 580f),
        )

        assertEquals(540f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, lines))
    }

    @Test
    fun theLoaderMovesToMiddleAboveTextWithinEightPxAndStaysUntilReset() {
        val wait = WaitOCenter()
        val near = listOf(ScreenRect(600f, 599f, 1320f, 720f))

        assertEquals(299.5f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, near))
        // Line disappears while the wait continues: O stays put.
        assertEquals(299.5f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, emptyList()))
        // A higher line still comes within 8 px of 299.5 (top 247.5, bottom 351.5): moves up again.
        val higher = listOf(ScreenRect(600f, 355f, 1320f, 480f))
        assertEquals(177.5f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, higher))
        // Reset for the next wait restores the natural middle.
        wait.reset()
        assertEquals(540f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, emptyList()))
    }

    @Test
    fun theLoaderUsesTheClearPicturesTopForLetterboxedFilms() {
        val wait = WaitOCenter()
        val near = listOf(ScreenRect(600f, 560f, 1320f, 700f))

        assertEquals(350f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 140f, near))
    }

    @Test
    fun theLoaderKeepsEightPxFromTheTopWhenAVeryTallLineReachesIt() {
        val wait = WaitOCenter()
        val tall = listOf(ScreenRect(600f, 80f, 1320f, 500f))

        // Top of screen + 8 px gap + 52 px half height = 60 px.
        assertEquals(60f, wait.resolve(270f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, tall))
    }

    @Test
    fun theLoaderClearsStackedSimultaneousLinesInOneStep() {
        val wait = WaitOCenter()
        val stacked = listOf(
            ScreenRect(600f, 560f, 1320f, 680f),
            ScreenRect(600f, 260f, 1320f, 340f),
        )

        assertEquals(130f, wait.resolve(540f, O_LEFT, O_RIGHT, HALF_O_PX, GAP_PX, 0f, stacked))
    }
}

private fun assertEquals(expected: Float, actual: Float) = assertEquals(expected, actual, 0f)
