package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.ui.theme.BUTTON_LIFT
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

// A title's description of any length, at any text size: More shows only where two lines cut it, and what Select opens is
// read whole, scrolled where it is taller than the screen.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = BrightAboveTheWordsApp::class)
class DescriptionLengthsTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as BrightAboveTheWordsApp

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
    }

    // One word more than two lines hold, and More takes its place among them; one word fewer, and there is none.
    @Test
    fun moreShowsFromTheFirstWordThatDoesNotFit() {
        app.changed = { it.withNote(words(1)) }
        compose.openNineWintersNorth()
        // More words than fit in the widest two lines.
        val most = 60
        val fitting = (1..most).toList().binarySearch { count -> if (hasMoreWith(words(count))) 1 else -1 }.let { -it - 1 }
        assertTrue("$fitting words fit", fitting in 5 until most)

        reopenWith(words(fitting))
        compose.onNode(hasText(words(fitting))).assertIsDisplayed()
        assertEquals(2, compose.onNode(hasText(words(fitting))).textLayout().lineCount)
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))

        reopenWith(words(fitting + 1))
        compose.press(KEYCODE_DPAD_UP)
        assertWordWhole(READ_MORE)
        compose.press(KEYCODE_DPAD_CENTER)
        assertWordWhole(READ_LESS)
        val shown = compose.onNode(hasText(words(fitting + 1))).textLayout().layoutInput.text.text
        assertTrue(shown, shown.startsWith(words(fitting + 1)))
        compose.press(KEYCODE_DPAD_CENTER)
        assertWordWhole(READ_MORE)
    }

    // Opened, a description taller than the screen shows its start, Less keeping focus out of sight. Down reads on until
    // Less shows, then goes to Play; Up from Less reads back to the start, and Select closes it from anywhere.
    @Test
    fun aDescriptionTallerThanTheScreenIsReadByScrolling() {
        val note = words(TALL)
        app.changed = { it.withNote(note) }
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(READ_LESS, compose.focusedName())
        val start = top(note)
        assertTrue("it opens at $start", start >= PAGE_SAFE_TOP)
        val line = compose.onNode(hasText(note)).textLayout().run { getLineBottom(1) - getLineTop(1) }
        val down = tops(KEYCODE_DPAD_DOWN, note)
        assertTrue("$down", down.size > 1)
        val read = (listOf(start) + down).zipWithNext { from, to -> from - to }
        assertTrue("two lines stay in view: $read", read.all { it in 1f..SAFE_HEIGHT - 2 * line + 1 })
        assertWordWhole(READ_LESS)

        val up = tops(KEYCODE_DPAD_UP, note)
        assertEquals(start, up.last(), 1f)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertWordWhole(READ_MORE)

        compose.press(KEYCODE_DPAD_CENTER)
        tops(KEYCODE_DPAD_DOWN, note)
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
        compose.assertFocusedInsideTheSafeArea("Play under the open description")
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    // Left open and read to its foot, it is closed by going to the cast, here one Down from a season with no episodes yet.
    // The way back finds the page where it was before it opened, whether the viewer stays at the cast or turns straight back.
    @Test
    fun theCastAndBackFindsThePageWhereItWasBeforeItOpened() {
        val note = words(TALL)
        app.changed = { it.withNote(note).withNoEpisodesInTheFirstSeason() }
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Season 1", compose.focusedName())
        val before = pageTop()

        readToItsFootAndOnToTheSeason(note)
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast"))
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Season 1", compose.focusedName())
        assertEquals("back from the cast", before, pageTop(), 1f)

        readToItsFootAndOnToTheSeason(note)
        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP)
        assertEquals("Season 1", compose.focusedName())
        assertEquals("turned straight back", before, pageTop(), 1f)
    }

    private fun readToItsFootAndOnToTheSeason(note: String) {
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        tops(KEYCODE_DPAD_DOWN, note)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Season 1", compose.focusedName())
    }

    // Where the page's own title rests, which scrolls with it.
    private fun pageTop(): Float {
        compose.mainClock.advanceTimeBy(SETTLE)
        return compose.onNode(hasText("Saltmarsh Radio") and isHeading()).fetchSemanticsNode().positionInRoot.y
    }

    // Written right to left, it is cut and opened the same way, its More and Less whole.
    @Test
    fun aDescriptionWrittenRightToLeftOpensAndCloses() {
        app.changed = { it.withNote(RIGHT_TO_LEFT) }
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)
        assertWordWhole(READ_MORE)

        compose.press(KEYCODE_DPAD_CENTER)
        assertWordWhole(READ_LESS)
        compose.press(KEYCODE_DPAD_CENTER)
        assertWordWhole(READ_MORE)
    }

    @Test
    fun aFilmWithNoDescriptionHasNoMoreAndStillShowsItsCast() {
        app.changed = { it.withNote(null) }
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
        repeat(MOST_PRESSES) { if (!compose.focusedName().startsWith("Play")) compose.press(KEYCODE_DPAD_UP) }
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play"))
    }

    private fun hasMoreWith(note: String): Boolean {
        reopenWith(note)
        return compose.reads(READ_MORE)
    }

    private fun reopenWith(note: String) {
        compose.press(KEYCODE_BACK)
        app.changed = { it.withNote(note) }
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun assertWordWhole(name: String) {
        assertEquals(name, compose.focusedName())
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocusedInsideTheSafeArea("$name at ${textScale * 100}%")
        compose.assertRingAroundControl()
    }

    // Where the description's top comes to rest after each press that scrolls it.
    private fun tops(key: Int, note: String): List<Float> = buildList {
        repeat(MOST_PRESSES) {
            val before = top(note)
            // The press after the last would leave for the buttons.
            if (key == KEYCODE_DPAD_DOWN && wordShows()) return@buildList
            compose.press(key)
            if (top(note) == before) return@buildList
            add(top(note))
        }
    }

    private fun wordShows() = compose.focusedBounds().run { !isEmpty && bottom <= SAFE_FOOT - RING_REACH }

    private fun top(note: String): Float {
        compose.mainClock.advanceTimeBy(SETTLE)
        return compose.onNode(hasText(note)).fetchSemanticsNode().positionInRoot.y
    }

    companion object {
        private const val SETTLE = 1_000L
        private const val MOST_PRESSES = 20
        private const val TALL = 400
        private const val SAFE_HEIGHT = 1080f - 2 * 54f
        private const val RING_REACH = 8
        private const val RIGHT_TO_LEFT_WORDS = "בלילה שבו המגדלור קרא שמע כל הנמל את הקול הישן"
        private val RIGHT_TO_LEFT = List(9) { RIGHT_TO_LEFT_WORDS }.joinToString(" ")

        private fun words(count: Int) = List(count) { "harbor${it + 1}" }.joinToString(" ")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.15f, 1.29f, 1.3f, 2f)
    }
}
