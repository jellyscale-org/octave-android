package dev.octave.tv

import org.junit.Assert.assertFalse
import org.junit.Test

// Tried on the rules themselves: an empty list has nothing to replace it, so no press shows what it leaves behind.
class ShellFocusTest {
    // Right pressed before a list is drawn asks to enter it. Drawn empty, it has nothing to enter, and the press must not
    // take a viewer out of the menu for whatever is drawn later.
    @Test
    fun aRightAnEmptyListCouldNotTakeIsForgotten() {
        val rail = RailState(withAccount = false)
        val focus = ShellFocus(rail, MenuScreens())
        rail.hasFocus = true
        focus.rightPressedEarly()

        focus.restOnRail()

        assertFalse("a later screen takes the viewer out of the menu", focus.takesFocus(Tab.Home, ShownScreen()))
    }
}
