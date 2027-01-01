package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.hasText
import dev.octave.tv.ui.theme.BUTTON_LIFT
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Every control on a film's and a show's page reached with the remote, whole inside the safe area and ringed, at each
// text size the TV offers and at 200%: nothing is lost at large text.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class PageTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    // Play and More, More's Version and the versions, the description's More and Less, then the cast and details, read to
    // their foot.
    @Test
    fun everyControlOnAFilmsPageIsReachedWhole() {
        compose.openNineWintersNorth()

        assertFocusedWhole("Play", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Mark as watched", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("More", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Version")
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("4K HDR")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("1080p")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        assertFocusedWhole("Mark as watched", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_LEFT)
        assertFocusedWhole("Play", lift = BUTTON_LIFT)

        assertDescriptionOpensAndCloses()
        assertFocusedWhole("Play", lift = BUTTON_LIFT)
        assertCastReadToItsFoot("Cast & Crew")
        assertFocusedWhole("Play", lift = BUTTON_LIFT)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
    }

    // From 130% the title is set at the large text's size, as the boards set it: at 130% "Saltmarsh Radio" on one
    // line at 166.4 px, at 200% on two lines at 256 px. Below 130% it keeps the default page's steps.
    @Test
    fun theTitleTakesTheLargeTextsSize() {
        compose.openSaltmarshRadio()
        val expected = when (textScale) {
            1.3f -> 166.4f * ONE_LINE
            2f -> 2 * 256f * WRAPPED_LINES
            else -> return
        }

        // Its own size: scrolled to show what has focus, the page may hold it partly above the screen.
        val title = compose.onNode(hasText("Saltmarsh Radio") and isHeading()).fetchSemanticsNode().size

        assertEquals("the title's height at ${textScale * 100}%", expected, title.height.toFloat(), 2f)
    }

    // From Play and back to it: More's rows, then its picture limits to the last, where the page leaves the menu least
    // room.
    private fun assertEveryLimitInMoreReachedWhole() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Version")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Picture limit")
        compose.press(KEYCODE_DPAD_CENTER)
        LIMITS.forEachIndexed { index, limit ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(limit)
        }
        repeat(2) { compose.press(KEYCODE_BACK) }
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }
    }

    // Up from a button to More; Select, and Less is reached whole, scrolled to where the text is taller than the
    // screen; Down from it to the button, whole; then closed again, and back on the button.
    private fun assertDescriptionOpensAndCloses() {
        val button = compose.focusedName()
        compose.press(KEYCODE_DPAD_UP)
        assertFocusedWhole(READ_MORE)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(READ_LESS, compose.focusedName())
        repeat(MOST_SCREENS) { if (!wordShows()) compose.press(KEYCODE_DPAD_DOWN) }
        assertFocusedWhole(READ_LESS)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole(button, lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_UP)
        assertFocusedWhole(READ_LESS)
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole(READ_MORE)
        compose.press(KEYCODE_DPAD_DOWN)
    }

    // A description that fits has no More, and Up from the buttons goes nowhere.
    private fun assertDescriptionFits() {
        compose.press(KEYCODE_DPAD_UP)
        assertTrue("the description's More shows", !compose.reads(READ_MORE))
    }

    private fun wordShows(): Boolean {
        compose.mainClock.advanceTimeBy(SETTLE)
        val bounds = compose.focusedBounds()
        return !bounds.isEmpty && bounds.bottom <= SAFE_FOOT
    }

    // One Down to the cast and details, with no ring; Down reads them to their foot where the text makes them taller than
    // the screen, and Up goes back through them and out.
    private fun assertCastReadToItsFoot(name: String) {
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith(name))
        compose.assertNoRing()
        compose.readTheCastToItsFoot()
        repeat(MOST_SCREENS) { if (compose.focusedName().startsWith(name)) compose.press(KEYCODE_DPAD_UP) }
    }

    // Play, More's picture limits, the description's More and Less, each season's tab, the episode cards along a row,
    // then the cast and details under them, and back up.
    @Test
    fun everyControlOnAShowsPageIsReachedWhole() {
        compose.openSaltmarshRadio()

        assertFocusedWhole("Play episode 1", lift = BUTTON_LIFT)
        assertEveryLimitInMoreReachedWhole()
        if (textScale == NOTE_FITS_AT) assertDescriptionFits() else assertDescriptionOpensAndCloses()
        assertFocusedWhole("Play episode 1", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_DOWN)
        listOf("Season 1", "Season 2", "Season 3").forEachIndexed { index, tab ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            assertFocusedWhole(tab, roomHangs = true)
        }
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        val cards = listOf("Back on Air", "Spring Tide", "The Lighthouse Keeper", "The Night Ferry", "Interference")
        cards.forEachIndexed { index, episode ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            assertCardWhole("Episode ${index + 1}: $episode")
        }
        assertCastReadToItsFoot("Cast")
        assertCardWhole("Episode 5: Interference")
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        assertFocusedWhole("Play episode 1", lift = BUTTON_LIFT)
    }

    // An episode card is reached whole inside the safe area, the ring round its lifted still.
    private fun assertCardWhole(name: String) {
        assertTrue("$name, focused ${compose.focusedName()}", compose.focusedName().startsWith(name))
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocusedInsideTheSafeArea("$name at ${textScale * 100}%")
        compose.assertRingAroundFocus()
    }

    private fun assertFocusedWhole(name: String, roomHangs: Boolean = false, lift: Float = 1f) {
        assertTrue("$name, focused ${compose.focusedName()}", compose.focusedName().startsWith(name))
        compose.mainClock.advanceTimeBy(SETTLE)
        val where = "$name at ${textScale * 100}%, focused ${compose.focusedName()}"
        compose.assertFocusedInsideTheSafeArea(where, roomHangs)
        try {
            compose.assertRingAroundControl(lift, roomHangs)
        } catch (unringed: AssertionError) {
            throw AssertionError("$where: ${unringed.message}", unringed)
        }
    }

    companion object {
        private const val SETTLE = 1_000L
        private const val MOST_SCREENS = 8

        // The words' column is at its widest and the text not yet at its largest, so the show's note runs to two lines.
        private const val NOTE_FITS_AT = 1.3f

        // The display role's line height on one line, and wrapped lines'.
        private const val ONE_LINE = 1.02f
        private const val WRAPPED_LINES = 0.95f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.15f, 1.29f, 1.3f, 2f)
    }
}
