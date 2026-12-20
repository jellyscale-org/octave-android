package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

// The menu's screens from the top, and where focus enters each: the place the viewer left there.
enum class Destination(val lands: String) {
    Home("Play"),
    Films("The Cartographer’s Daughter"),
    Shows("Fieldwork"),
}

// The menu's rows below Home, from the top.
private val ROWS = listOf("Home", "Films", "Shows", "Settings")

// Choosing another screen on the menu and pressing on before it is drawn, between every pair of screens. Select
// opens the chosen screen and moves focus into it once it is drawn, if the viewer is still on its row.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class TabSwitchTest(private val from: Destination, private val to: Destination) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Right pressed before the chosen screen is drawn still enters it, at its place, and every grid keeps its own.
    @Test
    fun quickSelectAndRightEntersTheChosenScreenAndKeepsEveryPlace() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        moveAlongTabs(from, to)

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT)

        compose.assertFocused(to.lands)
        listOf(Destination.Films, Destination.Shows).forEach { grid -> assertPlace(grid, grid.lands) }
    }

    // Down after Select only moves along the menu: the chosen screen is current but takes no focus, and Right enters it.
    @Test
    fun quickSelectAndDownOnlyMovesAlongTheMenu() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        moveAlongTabs(from, to)

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)

        compose.assertFocused(ROWS[to.ordinal + 1])
        compose.card(to.name).assertIsSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(to.lands)
    }

    // The screen chosen last is the one shown, and focus moves into it.
    @Test
    fun quickSelectOfAnotherTabAndBackOpensTheFirstScreenAgain() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        moveAlongTabs(from, to)
        val there = keysAlongTabs(to, from)

        compose.pressTogether(KEYCODE_DPAD_CENTER, *there, KEYCODE_DPAD_CENTER)

        compose.assertFocused(from.lands)
        compose.card(from.name).assertIsSelected()
    }

    // The app opens on Home, with focus on Play. Each grid is left a card or two along; it ends on the menu's Home row,
    // with Shows shown.
    private fun leaveBothGridsAwayFromTheirStart() {
        compose.press(KEYCODE_BACK)
        moveAlongTabs(Destination.Home, Destination.Films)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        moveAlongTabs(Destination.Films, Destination.Shows)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_BACK)
        moveAlongTabs(Destination.Shows, Destination.Home)
    }

    // From the Home row: along to the screen's row, choose it, and come back to the menu on its row.
    private fun show(screen: Destination) {
        moveAlongTabs(Destination.Home, screen)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused(screen.lands)
        compose.press(KEYCODE_BACK)
        compose.assertFocused(screen.name)
    }

    private fun assertPlace(grid: Destination, card: String) {
        if (!isOnTabs()) compose.press(KEYCODE_BACK)
        moveAlongTabs(currentTab(), grid)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused(card)
    }

    private fun isOnTabs(): Boolean = Destination.entries.any { isFocusedControl(it.name) }

    private fun currentTab(): Destination = Destination.entries.first { isFocusedControl(it.name) }

    private fun isFocusedControl(name: String): Boolean =
        compose.onAllNodes(control(name) and isFocused())
            .fetchSemanticsNodes().isNotEmpty()

    private fun moveAlongTabs(start: Destination, end: Destination) {
        keysAlongTabs(start, end).forEach { compose.press(it) }
    }

    private fun keysAlongTabs(start: Destination, end: Destination): IntArray {
        val steps = end.ordinal - start.ordinal
        val key = if (steps < 0) KEYCODE_DPAD_UP else KEYCODE_DPAD_DOWN
        return IntArray(abs(steps)) { key }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} to {1}")
        // Select on the row of the screen shown enters it at once, with nothing to wait for.
        fun pairs(): List<Array<Any>> =
            Destination.entries.flatMap { from ->
                Destination.entries.filter { it != from }.map { arrayOf<Any>(from, it) }
            }
    }
}
