package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

private const val FILMS = 39

// Ups and Downs handled with nothing drawn between them land on exactly the card that single presses reach: a
// row up or down each, in the same column, or on the last card where the next row has none below.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class GridBatchTest(private val textScale: Float, private val columns: Int) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private var place = 0

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
    }

    @Test
    fun batchesOfDownsThenUpsFromEachDepth() {
        for (rows in 2..5) {
            batch(List(rows) { KEYCODE_DPAD_DOWN })
            batch(List(rows - 1) { KEYCODE_DPAD_UP })
        }
        batch(List(3) { KEYCODE_DPAD_UP })
    }

    @Test
    fun threeDownsFromTheFourthRow() {
        repeat(3) { slow(KEYCODE_DPAD_DOWN) }

        batch(List(3) { KEYCODE_DPAD_DOWN })
        batch(List(3) { KEYCODE_DPAD_UP })
    }

    @Test
    fun longBatchesFromTheSecondColumnReachBothEnds() {
        // One title a line at the largest text: there is no second column to start from.
        if (columns > 1) slow(KEYCODE_DPAD_RIGHT)

        batch(List(8) { KEYCODE_DPAD_DOWN })
        batch(List(6) { KEYCODE_DPAD_UP })
    }

    @Test
    fun aBatchThatStartsWhileTheListIsStillGliding() {
        compose.mainClock.autoAdvance = false
        // A frame or two after a press, the list is part of the way to the next row.
        listOf(1, 2, 4).forEach { frames ->
            compose.pressTogether(KEYCODE_DPAD_DOWN)
            place = moved(place, KEYCODE_DPAD_DOWN)
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
            val keys = listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN)
            compose.pressTogether(*keys.toIntArray())
            keys.forEach { place = moved(place, it) }
            compose.mainClock.advanceTimeBy(100)
            assertEquals("$frames frames into a glide", place, focusedPlace())
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(isWholeInTheSafeArea())
    }

    // Seeded, and nothing here waits on a clock of its own, so every run presses the same keys.
    @Test
    fun randomBatches() {
        val random = Random(1)
        repeat(60) {
            val keys = mutableListOf<Int>()
            var ahead = place
            repeat(random.nextInt(2, 7)) {
                var key = if (random.nextInt(5) < 3) KEYCODE_DPAD_DOWN else KEYCODE_DPAD_UP
                // Up from the first row would leave the grid.
                if (ahead < columns) key = KEYCODE_DPAD_DOWN
                keys += key
                ahead = moved(ahead, key)
            }
            batch(keys)
        }
    }

    private fun slow(key: Int) {
        compose.press(key)
        place = moved(place, key)
    }

    private fun batch(keys: List<Int>) {
        val from = place
        var possible = keys
        // A batch that would climb past the first row is cut short there.
        var reached = place
        possible = keys.takeWhile { key ->
            val stays = key != KEYCODE_DPAD_UP || reached >= columns
            if (stays) reached = moved(reached, key)
            stays
        }
        if (possible.isEmpty()) return
        compose.pressTogether(*possible.toIntArray())
        place = reached
        val where = "from $from, ${possible.map { if (it == KEYCODE_DPAD_UP) "up" else "down" }}"
        assertEquals(where, place, focusedPlace())
        assertTrue("$where ends at ${compose.focusedBounds()}", isWholeInTheSafeArea())
        compose.assertRingAroundFocus(if (columns == 2) LARGE_PICTURE else null)
    }

    private fun moved(from: Int, key: Int): Int {
        val row = from / columns
        if (key == KEYCODE_DPAD_UP) return if (row == 0) from else from - columns
        if (key == KEYCODE_DPAD_RIGHT) return from + 1
        if (row == (FILMS - 1) / columns) return from
        return (from + columns).coerceAtMost(FILMS - 1)
    }

    private fun focusedPlace(): Int {
        val card = compose.onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.CollectionItemInfo]
        return card.rowIndex * columns + card.columnIndex
    }

    private fun isWholeInTheSafeArea(): Boolean {
        val bounds = compose.focusedBounds()
        return bounds.height > MIN_HEIGHT && bounds.top >= 0 && bounds.bottom <= 1080 - 54
    }

    companion object {
        private const val LARGE_PICTURE = 200
        private const val MIN_HEIGHT = 290

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun layouts(): List<Array<Any>> =
            listOf(arrayOf<Any>(1f, 5), arrayOf<Any>(1.3f, 4), arrayOf<Any>(2f, 1))
    }
}
