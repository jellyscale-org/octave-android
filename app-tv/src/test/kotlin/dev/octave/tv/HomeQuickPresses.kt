package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment

// Continue watching without the lead's title, then Recently added.
private val ROWS = listOf(
    listOf("Nine Winters North", "Glasshouse", "Velvet Static", "Harbour Lights", "Signal Fires"),
    listOf(
        "The Long Quiet",
        "East of the Orchard",
        "Paper Lanterns",
        "Hum",
        "Copper Sky",
        "Midnight Laundromat",
        "Low Tide at Marrow Bay",
        "The Cartographer’s Daughter",
        "The Understudies",
        "Atlas of Small Things",
        "Ironwood",
        "Fieldwork",
        "Pip and the Paper Boats",
        "Crumb",
        "Tape 7",
        "Snow Day",
        "The Glass Sea",
    ),
)

// The lead's Resume and Details, above the rows.
private const val LEAD = -1

// The rail's buttons from the top; Home is current.
private val RAIL = listOf("Home", "Films", "Shows", "Account")

// Where a viewer expects focus on Home: the lead's buttons, then the rows, each keeping its own place; or the rail,
// reached by Left from the lead's Resume or a row's first card, and left by Right for where focus was.
internal class ExpectedHome {
    var row = LEAD
    private var onDetails = false
    private var railButton: Int? = null
    private val places = IntArray(ROWS.size)

    val onLead get() = row == LEAD && railButton == null
    val onRail get() = railButton != null

    // The focused card's title, the lead's button's name, or the rail's button's name.
    val card: String
        get() {
            railButton?.let { return RAIL[it] }
            if (row != LEAD) return ROWS[row][places[row]]
            return if (onDetails) "Details" else "Resume"
        }

    fun press(key: Int) {
        val onRail = railButton
        if (onRail != null) return pressOnRail(onRail, key)
        when (key) {
            KEYCODE_DPAD_LEFT -> sideways(-1)
            KEYCODE_DPAD_RIGHT -> sideways(1)
            KEYCODE_DPAD_UP -> up()
            KEYCODE_DPAD_DOWN -> down()
            // Back goes to the rail, on Home's button, from which Right returns to Resume.
            KEYCODE_BACK -> {
                railButton = 0
                row = LEAD
                onDetails = false
            }
        }
    }

    // Up and Down along the rail, stopping at its ends; Right back to where focus was.
    private fun pressOnRail(button: Int, key: Int) {
        when (key) {
            KEYCODE_DPAD_UP -> railButton = (button - 1).coerceAtLeast(0)
            KEYCODE_DPAD_DOWN -> railButton = (button + 1).coerceAtMost(RAIL.lastIndex)
            KEYCODE_DPAD_RIGHT -> railButton = null
        }
    }

    private fun sideways(step: Int) {
        val first = if (row == LEAD) !onDetails else places[row] == 0
        if (step < 0 && first) {
            railButton = 0
            return
        }
        if (row == LEAD) {
            onDetails = step > 0
            return
        }
        places[row] = (places[row] + step).coerceIn(0, ROWS[row].lastIndex)
    }

    // Up from the first row lands on Resume; Up from the lead does nothing.
    private fun up() {
        if (row == LEAD) return
        onDetails = false
        row -= 1
    }

    private fun down() {
        row = (row + 1).coerceAtMost(ROWS.lastIndex)
    }
}

// Presses with nothing drawn between them on Home. Once drawing has caught up, focus is where slow presses would
// have put it, on a card wholly inside the safe area with its ring.
abstract class HomeQuickPresses(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    internal val expected = ExpectedHome()

    // Each test starts on Continue watching's first card, Down from Resume.
    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        slow(KEYCODE_DPAD_DOWN)
    }

    protected fun slow(vararg keys: Int) {
        keys.forEach { key ->
            compose.press(key)
            expected.press(key)
        }
    }

    protected fun quick(vararg keys: Int) {
        compose.pressTogether(*keys)
        keys.forEach(expected::press)
        assertSettled(keys.map(KeyEvent::keyCodeToString).toString())
    }

    // Presses one drawn frame apart, as from a stalled screen catching up or a very quick thumb.
    protected fun frameApart(vararg keys: Int) {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        keys.forEach { key ->
            compose.runOnUiThread {
                compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            }
            compose.mainClock.advanceTimeByFrame()
            expected.press(key)
        }
        compose.mainClock.autoAdvance = true
        assertSettled(keys.map(KeyEvent::keyCodeToString).toString() + " a frame apart")
    }

    protected fun assertSettled(where: String) {
        compose.waitForIdle()
        compose.assertFocused(expected.card)
        if (expected.onRail) return
        val bounds = compose.focusedBounds()
        if (expected.onLead) {
            // At 200% the lead's whole note makes it taller than the safe area's room; its controls are held to the
            // screen.
            val foot = if (textScale >= 2f) SCREEN_FOOT else SAFE_FOOT
            val inside = bounds.left >= SAFE_SIDE && bounds.right <= SAFE_RIGHT && bounds.bottom <= foot
            assertTrue("$where: ${expected.card} is at $bounds", inside && bounds.top >= SAFE_TOP)
            return
        }
        val whole = bounds.width >= fullWidth() && bounds.left >= SAFE_SIDE && bounds.right <= SAFE_RIGHT
        assertTrue("$where: ${expected.card} is at $bounds", whole && bounds.bottom <= SAFE_FOOT)
        compose.assertRingAroundFocus(pictureWidth())
    }

    private fun isLarge() = textScale >= 1.3f

    // A card's whole width: one large card fills the content's room, from beside the rail to the safe area's end.
    private fun fullWidth(): Int {
        if (isLarge()) return SAFE_RIGHT - CONTENT_START
        if (expected.row == 0) return WIDE_CARD
        return POSTER_CARD
    }

    private fun pictureWidth(): Int? = if (isLarge()) LARGE_PICTURE else null

    private companion object {
        const val SAFE_SIDE = 96
        const val SAFE_RIGHT = 1920 - 96
        const val SAFE_FOOT = 1080 - 54
        const val SCREEN_FOOT = 1080
        const val SAFE_TOP = 54
        const val WIDE_CARD = 352
        const val POSTER_CARD = 198
        const val LARGE_PICTURE = 448
    }
}
