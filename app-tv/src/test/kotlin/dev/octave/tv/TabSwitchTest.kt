package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

// The rail's tabs from the top: where choosing each puts focus (the place the viewer left there), and the card below
// that one.
enum class Destination(val lands: String, val below: String = lands) {
    Home("Resume", "Nine Winters North"),
    Films("The Cartographer’s Daughter", "Grandad’s 80th"),
    Shows("Fieldwork", "Low Orbit Café"),
}

// Choosing a tab and pressing on before the new screen is drawn, between every pair of tabs.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class TabSwitchTest(private val from: Destination, private val to: Destination) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun quickSelectAndDownOpensTheChosenScreenAndKeepsEveryPlace() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        compose.press(KEYCODE_BACK)
        moveAlongTabs(from, to)

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)

        // A screen already drawn takes focus as it is chosen, so Down then moves within it. One not drawn yet
        // has nothing for Down to reach.
        val alreadyDrawn = from == to
        val landed = if (alreadyDrawn) to.below else to.lands
        compose.assertFocused(landed)
        listOf(Destination.Films, Destination.Shows).forEach { grid ->
            val kept = if (grid == to) landed else grid.lands
            assertPlace(grid, kept)
        }
    }

    // The screen chosen last is the one already drawn, so it must still be asked to take focus.
    @Test
    fun quickSelectOfAnotherTabAndBackOpensTheFirstScreenAgain() {
        leaveBothGridsAwayFromTheirStart()
        show(from)
        compose.press(KEYCODE_BACK)
        moveAlongTabs(from, to)
        val there = keysAlongTabs(to, from)

        compose.pressTogether(KEYCODE_DPAD_CENTER, *there, KEYCODE_DPAD_CENTER)

        // A grid already drawn puts focus on its card as its tab is chosen, so the second Select opens that card's
        // page, and Back returns to the card.
        if (from == to && from in listOf(Destination.Films, Destination.Shows)) {
            assertTrue(compose.focusedName().startsWith("Play"))
            compose.press(KEYCODE_BACK)
        }
        // Home already drawn puts focus on Resume as it is chosen, so the second Select plays the lead over Home, and
        // Back leaves the player.
        if (from == to && from == Destination.Home) {
            compose.card(from.lands).assertDoesNotExist()
            repeat(2) { if (compose.onAllNodes(control(from.lands)).fetchSemanticsNodes().isEmpty()) compose.press(KEYCODE_BACK) }
        }
        compose.assertFocused(from.lands)
    }

    // The app opens on Home, with focus on a card.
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
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
    }

    // From the rail on any tab: along to the screen's tab, and open it.
    private fun show(screen: Destination) {
        moveAlongTabs(Destination.Home, screen)
        compose.press(KEYCODE_DPAD_CENTER)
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
        fun pairs(): List<Array<Any>> =
            Destination.entries.flatMap { from -> Destination.entries.map { arrayOf<Any>(from, it) } }
    }
}
