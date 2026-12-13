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

// The rail's tabs from the top, and where Right enters each screen: the place the viewer left there.
enum class Destination(val lands: String) {
    Home("Resume"),
    Films("The Cartographer’s Daughter"),
    Shows("Fieldwork"),
}

// The rail's buttons from the top.
private val RAIL = listOf("Home", "Films", "Shows", "Account")

// Choosing a screen on the rail and pressing on before it is drawn, between every pair of tabs. Select keeps focus
// on the chosen button, now current; Right then enters the screen where the viewer left it.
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

    // Down after Select only moves along the rail: the chosen screen stays current, and Right still enters it.
    @Test
    fun quickSelectAndDownOnlyMovesAlongTheRail() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        moveAlongTabs(from, to)

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)

        compose.assertFocused(RAIL[to.ordinal + 1])
        compose.card(to.name).assertIsSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(to.lands)
    }

    // The screen chosen last is the one shown, with focus on its button.
    @Test
    fun quickSelectOfAnotherTabAndBackOpensTheFirstScreenAgain() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        moveAlongTabs(from, to)
        val there = keysAlongTabs(to, from)

        compose.pressTogether(KEYCODE_DPAD_CENTER, *there, KEYCODE_DPAD_CENTER)

        compose.assertFocused(from.name)
        compose.card(from.name).assertIsSelected()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused(from.lands)
    }

    // The app opens on Home, with focus on Resume. Each grid is left a card or two along; it ends on Home's button.
    private fun leaveBothGridsAwayFromTheirStart() {
        compose.press(KEYCODE_BACK)
        moveAlongTabs(Destination.Home, Destination.Films)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_BACK)
        moveAlongTabs(Destination.Films, Destination.Shows)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_BACK)
        moveAlongTabs(Destination.Shows, Destination.Home)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // From Home's button: along to the screen's button, and choose it.
    private fun show(screen: Destination) {
        moveAlongTabs(Destination.Home, screen)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun assertPlace(grid: Destination, card: String) {
        if (!isOnTabs()) compose.press(KEYCODE_BACK)
        moveAlongTabs(currentTab(), grid)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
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
        fun pairs(): List<Array<Any>> =
            Destination.entries.flatMap { from -> Destination.entries.map { arrayOf<Any>(from, it) } }
    }
}
