package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.title.EPISODE_PICTURE
import dev.octave.tv.title.EPISODE_ROW
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.liftedRingReach
import org.junit.After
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

// Every control on a film's and a show's page reached with the remote, whole inside the safe area and ringed, at each
// text size the TV offers and at 200%: nothing is lost at large text.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class PageTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val large get() = textScale >= LARGE_TEXT

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun everyControlOnAFilmsPageIsReachedWhole() {
        compose.openNineWintersNorth(large)

        val rows = listOf(
            "Audio, English 5.1, original", "Subtitles, Off", "Version, 4K HDR, original", "Quality, Automatic",
        )
        // The stage at every size: the round buttons beside Resume, the choices along a row under them.
        assertFocusedWhole(RESUME, lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Watched", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("More", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_CENTER)
        settle()
        assertFocusedWhole("Start over")
        compose.press(KEYCODE_BACK)
        rows.forEachIndexed { index, row ->
            compose.press(if (index == 0) KEYCODE_DPAD_DOWN else KEYCODE_DPAD_RIGHT)
            settle()
            assertFocusedWhole(row, roomHangs = true)
        }

        // Below the stage, Cast and crew as one item, which opens About; Up returns to the first choice.
        compose.press(KEYCODE_DPAD_DOWN)
        settle()
        assertFocusedWhole("Cast and crew. Ingrid Hale, Maren Voss")
        compose.press(KEYCODE_DPAD_CENTER)
        assertAbout()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        settle()
        assertFocusedWhole(rows.first(), roomHangs = true)

        // A menu shows every value whole, beside its row.
        compose.press(KEYCODE_DPAD_CENTER)
        listOf("English 5.1, original", "English stereo", "English, audio description", "French 5.1").forEachIndexed {
                index, value ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(value)
        }
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName().startsWith("Audio"))

        // Above Resume: the description's More where it is cut, else at 200% the description as a block, read by Up
        // and Down a line at a time, which Down from its last line leaves for Resume.
        compose.press(KEYCODE_DPAD_UP)
        settle()
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        settle()
        if (textScale >= LARGEST_TEXT) {
            assertTrue(compose.focusedName().startsWith("A surveyor sent to map"))
            compose.assertFocusedInsideTheSafeArea("the description at ${textScale * 100}%")
            var downs = 0
            while (compose.focusedName().startsWith("A surveyor") && downs < MOST_LINES) {
                compose.press(KEYCODE_DPAD_DOWN)
                downs++
            }
            assertTrue("the description did not scroll", downs > 1)
            assertFocusedWhole(RESUME, lift = BUTTON_LIFT)
            compose.press(KEYCODE_DPAD_UP)
            compose.press(KEYCODE_DPAD_CENTER)
            assertAbout()
            compose.press(KEYCODE_BACK)
            compose.press(KEYCODE_BACK)
        } else {
            assertFocusedWhole("More")
            compose.press(KEYCODE_DPAD_CENTER)
            assertAbout()
            compose.press(KEYCODE_BACK)
            compose.press(KEYCODE_DPAD_DOWN)
        }
        assertFocusedWhole(RESUME, lift = BUTTON_LIFT)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
    }

    @Test
    fun everyControlOnAShowsPageIsReachedWhole() {
        compose.openSaltmarshRadio(large)

        assertFocusedWhole("Resume episode 4, 22 minutes left, ends at 22:02", lift = BUTTON_LIFT)
        walkTheShowStage()
    }

    // The stage at every size: the watched button beside Resume, the choices along a row, then the tabs and the cards
    // below it, which above the default size take the page with only the title above them.
    private fun walkTheShowStage() {
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Watched", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_DOWN)
        listOf("Audio, English 5.1, original", "Subtitles, Off", "Quality, Automatic").forEachIndexed { index, choice ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            assertFocusedWhole(choice, roomHangs = true)
        }
        compose.press(KEYCODE_DPAD_LEFT)
        assertSubtitlesMenuWhole()

        leaveTheChoices()
        settle()
        assertFocusedWhole("Season 2", roomHangs = true)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Season 3", roomHangs = true)
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }
        assertFocusedWhole("Season 1", roomHangs = true)
        compose.press(KEYCODE_DPAD_RIGHT)
        settle()

        compose.press(KEYCODE_DPAD_DOWN)
        settle()
        val cards = listOf("4, The Night Ferry", "5, Interference", "6, Last Request", "7, Low Pressure")
        cards.forEachIndexed { index, card ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            settle()
            assertEpisodeWhole(card)
        }
        repeat(3) { compose.press(KEYCODE_DPAD_LEFT) }
        settle()
        assertEpisodeMenuWhole()
        compose.press(KEYCODE_BACK)
        settle()
        assertFocusedWhole("Resume episode 4", lift = BUTTON_LIFT)
    }

    // From 115% text, with focus on the tabs or a card, only the title stays above them; the cards take the sizes the
    // design gives them, and the tabs stay put as the season changes.
    @Test
    fun withFocusOnTheSeasonsOnlyTheTitleStaysAboveThem() {
        compose.openSaltmarshRadio(large)

        compose.press(KEYCODE_DPAD_DOWN)
        listOf("Subtitles", "Quality").forEach {
            compose.press(KEYCODE_DPAD_RIGHT)
        }
        leaveTheChoices()
        settle()
        assertFocusedWhole("Season 2", roomHangs = true)
        compose.onNode(hasText("Show · 2023 · 3 seasons")).assertDoesNotExist()
        compose.onNode(hasText("Resume episode 4")).assertDoesNotExist()
        compose.onNode(hasText("Saltmarsh Radio")).assertIsDisplayed()

        val tabs = compose.card("Season 2").fetchSemanticsNode().boundsInRoot
        listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT).forEach { key ->
            compose.press(key)
            settle()
            assertEquals("the tabs moved", tabs, compose.card("Season 2").fetchSemanticsNode().boundsInRoot)
            assertWhole(compose.focusedName(), roomHangs = true)
        }
        // Back to the action's season, whose cards the page opens at the viewer's place.
        compose.press(KEYCODE_DPAD_RIGHT)
        settle()
        compose.card("Season 2").assertIsSelected()

        compose.press(KEYCODE_DPAD_DOWN)
        settle()
        assertEpisodeWhole("4, The Night Ferry")
        val still = compose.onNode(hasTestTag(EPISODE_PICTURE) and hasAnyAncestor(isFocused()), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertEquals("a card's still", cardWidth.toFloat(), still.width, 1f)
        assertEquals("a card's still", cardHeight.toFloat(), still.height, 1f)
        // The row rests on whole cards, the least that shows episode 4 whole, so no card is cut at its left.
        assertEquals("the row's rest", wholeCardRest(3).toFloat(), rowOffset(), 1f)
    }

    // Where the row rests for a card, in canvas pixels: the least whole-card offset that shows it wholly inside the
    // safe area.
    private fun wholeCardRest(card: Int): Int {
        // Cards stand the gutter apart, or a pixel past a lifted card's ring where that reaches further, so a
        // lifted card touches no neighbor.
        val stride = cardWidth + maxOf(CARD_GUTTER, liftedRingReach(cardWidth, PICTURE_LIFT) + 1)
        val least = (card * stride + cardWidth + 2 * PAGE_SAFE_LEFT - SCREEN_WIDTH).coerceAtLeast(0)
        return (least + stride - 1) / stride * stride
    }

    // How far the open season's row has scrolled, as a screen reader is told.
    private fun rowOffset(): Float =
        compose.onNode(hasTestTag(EPISODE_ROW)).fetchSemanticsNode()
            .config[SemanticsProperties.HorizontalScrollAxisRange].value()

    // From Subtitles: its menu's values, then Back to it.
    private fun assertSubtitlesMenuWhole() {
        compose.press(KEYCODE_DPAD_CENTER)
        listOf("Off", "English", "English for deaf and hard of hearing").forEachIndexed { index, value ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(value)
        }
        compose.press(KEYCODE_BACK)
    }

    // The episode menu, held open from the viewer's place; Back returns to it.
    private fun assertEpisodeMenuWhole() {
        assertEpisodeWhole("4, The Night Ferry")
        compose.holdSelect()
        assertFocusedWhole("Resume")
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertFocusedWhole("Episode page")
        compose.press(KEYCODE_BACK)
        settle()
        assertEpisodeWhole("4, The Night Ferry")
    }

    // An episode's card, ringed round its still, whole inside the safe area.
    private fun assertEpisodeWhole(name: String) {
        assertTrue("$name, focused ${compose.focusedName()}", compose.focusedName().startsWith(name))
        compose.assertFocusedInsideTheSafeArea("$name at ${textScale * 100}%")
        compose.assertRingAroundFocus(cardWidth)
    }

    // The episode card's still at this text size: above the default size it grows to 447 by 252, and 620 by 349 at
    // 200%.
    private val cardWidth: Int
        get() = when {
            textScale >= LARGEST_TEXT -> 620
            textScale > 1f -> 447
            else -> 344
        }

    private val cardHeight: Int
        get() = when {
            textScale >= LARGEST_TEXT -> 349
            textScale > 1f -> 252
            else -> 194
        }

    // Down from the choices' last line reaches the open season's tab; where the choices wrap, one press a line.
    private fun leaveTheChoices() {
        var presses = 0
        while (presses < 3 && !compose.focusedName().startsWith("Season")) {
            compose.press(KEYCODE_DPAD_DOWN)
            presses++
        }
    }

    private fun settle() = compose.mainClock.advanceTimeBy(SETTLE)

    // About, read as one block with the whole description and where the facts come from, inside the safe area.
    private fun assertAbout() {
        val where = "About at ${textScale * 100}%, focused ${compose.focusedName()}"
        assertTrue(where, compose.focusedName().startsWith("A surveyor sent to map"))
        assertTrue(where, compose.focusedName().endsWith(SOURCES))
        compose.assertFocusedInsideTheSafeArea(where)
    }

    private fun assertFocusedWhole(name: String, roomHangs: Boolean = false, lift: Float = 1f) {
        assertTrue("$name, focused ${compose.focusedName()}", compose.focusedName().startsWith(name))
        assertWhole(name, roomHangs, lift)
    }

    private fun assertWhole(name: String, roomHangs: Boolean, lift: Float = 1f) {
        val where = "$name at ${textScale * 100}%, focused ${compose.focusedName()}"
        compose.assertFocusedInsideTheSafeArea(where, roomHangs)
        try {
            compose.assertRingAroundControl(lift, roomHangs)
        } catch (unringed: AssertionError) {
            throw AssertionError("$where: ${unringed.message}", unringed)
        }
    }

    companion object {
        private const val RESUME = "Resume, 1 hour 12 minutes left, ends at 22:52"
        private const val LARGE_TEXT = 1.3f
        private const val LARGEST_TEXT = 2f
        private const val SOURCES = "Facts and pictures come from your server, which may take them from TMDB."
        private const val SETTLE = 1_000L
        private const val MOST_LINES = 40
        private const val SCREEN_WIDTH = 1920
        private const val CARD_GUTTER = 32

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1.15f, 1.29f, 1.3f, 2f)
    }
}
