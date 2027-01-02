package dev.octave.tv

import dev.octave.tv.grid.MenuOpening
import dev.octave.tv.grid.MenuRowSize
import dev.octave.tv.grid.openingOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ROW = 72
private const val GAP = 4
private const val TOP = 4
private const val FOOT = 40
private const val PAST_MIDDLE = 12
private const val ROOM = 700

// How a menu of more rows than its room opens: on the one in use, whole, with a row cut by the menu's foot.
class MenuOpeningTest {
    @Test
    fun rowsThatFitStandWhole() {
        assertEquals(MenuOpening(TOP + 3 * ROW + 2 * GAP + FOOT, scroll = 0), opening(rows(3), chosen = 2))
    }

    @Test
    fun theFootFallsJustPastTheMiddleOfARowsName() {
        // The ninth row's name has its middle at 648, and the tenth's at 724, past the room.
        assertEquals(MenuOpening(height = 648 + PAST_MIDDLE, scroll = 0), opening(rows(20), chosen = 0))
    }

    // A name of two lines is cut below its first.
    @Test
    fun aTallRowIsCutPastItsFirstLine() {
        val rows = rows(20).toMutableList().also { it[8] = MenuRowSize(height = 120, middle = 30) }

        assertEquals(MenuOpening(height = 642 + PAST_MIDDLE, scroll = 0), opening(rows, chosen = 0))
    }

    @Test
    fun theRowInUseIsWholeWhereverItStands() {
        val rows = rows(20)
        for (chosen in rows.indices) {
            val opening = opening(rows, chosen)
            val top = TOP + chosen * (ROW + GAP)

            assertTrue("row $chosen starts above the menu, $opening", top >= opening.scroll)
            assertTrue("row $chosen ends below the menu, $opening", top + ROW <= opening.scroll + opening.height)
            assertTrue("the menu is taller than its room, $opening", opening.height <= ROOM)
        }
    }

    @Test
    fun theLastRowOpensAtTheEndWithTheFootsPaddingInView() {
        val content = TOP + 20 * ROW + 19 * GAP + FOOT

        assertEquals(MenuOpening(ROOM, content - ROOM), opening(rows(20), chosen = 19))
    }

    private fun rows(count: Int) = List(count) { MenuRowSize(ROW, ROW / 2) }

    private fun opening(rows: List<MenuRowSize>, chosen: Int) =
        openingOf(rows, chosen, ROOM, TOP, GAP, FOOT, PAST_MIDDLE, oneLineRow = ROW)
}
