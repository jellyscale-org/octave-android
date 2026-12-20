package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.octave.tv.player.Players
import dev.octave.tv.ui.theme.BUTTON_LIFT
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A film's page with the remote, on the evening the Finish by tests are set in: 21:40. Nine Winters North has two
// versions, and the facts a server takes from TMDB: its genres, rating, director, studio and people. The first release
// shows no place, so the page offers Play, never Resume.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FilmPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    private lateinit var clock: TestClock

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The film's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        clock = compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // The page opens on Play, which says how long the film runs and when it ends; the meta line names the genres and
    // the year, and nothing marks the film new while the server can't say when it was added. TMDB's rating and
    // everything else under the buttons waits for Down: nothing peeks in. No watched control, no track choice, no
    // Resume.
    @Test
    fun aFilmOpensOnPlayWithItsRunningTimeAndWhenItEnds() {
        compose.openNineWintersNorth()

        assertEquals(PLAY, compose.focusedName())
        compose.onNode(hasText("2 h 28 min, ends at 00:08")).assertIsDisplayed()
        compose.onNode(hasText("Drama, Adventure · 2021")).assertIsDisplayed()
        listOf("TMDB", "Cast & Crew", "DIRECTED BY", SOURCES)
            .forEach { compose.onNode(hasText(it, substring = true)).assertDoesNotExist() }
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        listOf("Resume", "Audio", "Subtitles", "Quality", "Cast").forEach { compose.onNode(hasText(it)).assertDoesNotExist() }
        compose.onNode(hasContentDescription("Watched")).assertDoesNotExist()
    }

    // Android rebuilding the app leaves the film's page open, and it opens again on Play.
    @Test
    fun aFilmPageStaysOpenWhenAndroidRebuildsTheApp() {
        compose.openNineWintersNorth()

        compose.activityRule.scenario.recreate()
        compose.waitForIdle()

        compose.onNode(hasText("Drama, Adventure · 2021")).assertIsDisplayed()
        assertEquals(PLAY, compose.focusedName())
    }

    // The words grow upward from above the screen's foot, so Play keeps its place from page to page: under a title in
    // one line, and under one in two.
    @Test
    fun playKeepsItsPlaceWhateverTheTitlesLength() {
        compose.openFilmCalled("Copper Sky")
        assertEquals(1, titleLines("Copper Sky"))
        val underOneLine = compose.focusedBounds()

        compose.press(KEYCODE_BACK)
        repeat(GRID_ROWS_TO_NINE_WINTERS) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Nine Winters North")
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(PLAY, compose.focusedName())
        assertEquals(2, titleLines("Nine Winters North"))
        val underTwoLines = compose.focusedBounds()
        assertEquals(underOneLine.left, underTwoLines.left, 0.5f)
        assertEquals(underOneLine.bottom, underTwoLines.bottom, 0.5f)
    }

    private fun titleLines(title: String): Int {
        val node = compose.onNode(hasText(title) and isHeading()).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single().lineCount
    }

    @Test
    fun whenItEndsMovesOnWithTheClock() {
        compose.openNineWintersNorth()

        clock.now += MINUTE
        compose.mainClock.advanceTimeBy(MINUTE)

        compose.onNode(hasText("2 h 28 min, ends at 00:09")).assertIsDisplayed()
        assertEquals("Play, 2 hours 28 minutes, ends at 00:09", compose.focusedName())
    }

    @Test
    fun selectOnPlayPlaysTheFilmFromTheStart() {
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(1, players.size)
        assertEquals(0L, players.last().position)
    }

    // Down from the buttons shows the description whole under them, once, then Cast & Crew, the Details strip and
    // where the facts come from; the description takes focus. Up returns to Play and the page as it was.
    @Test
    fun downShowsTheDescriptionCastAndDetailsAndUpReturnsToPlay() {
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals(DESCRIPTION, compose.focusedName())
        compose.assertRingAroundControl()
        compose.onAllNodes(hasText(DESCRIPTION_START, substring = true)).assertCountEquals(1)
        listOf(
            "Cast & Crew", "Petra Lind", "Ingrid Hale", "Maren Voss", "DIRECTED BY", "STUDIO", "Northlight Pictures",
            "TMDB RATING", "7.6 / 10",
        ).forEach { assertTrue(it, compose.hasWords(it)) }
        compose.onNode(hasText(SOURCES)).assertExists()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(PLAY, compose.focusedName())
        compose.onNode(hasText("Cast & Crew")).assertDoesNotExist()
        compose.onAllNodes(hasText(DESCRIPTION_START, substring = true)).assertCountEquals(1)
    }

    // Down moves focus on, section by section, to Cast & Crew, the Details strip and the address the facts come from,
    // which the long description leaves below the screen; each comes whole into the safe area with its ring. Up
    // returns to Play.
    @Test
    fun downFromTheDescriptionMovesThroughEachSectionWithItsRing() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(DESCRIPTION, compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
        compose.assertFocusedInsideTheSafeArea("Cast & Crew")
        compose.assertRingAroundControl()
        compose.onNode(hasText("Ingrid Hale")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("DIRECTED BY"))
        compose.assertFocusedInsideTheSafeArea("Details")
        compose.assertRingAroundControl()

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SOURCES, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("the address")
        compose.assertRingAroundControl()

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SOURCES, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(PLAY, compose.focusedName())
        compose.onNode(hasText("Ingrid Hale")).assertDoesNotExist()
    }

    // Up from any section under the buttons hands focus straight back to Play: no frame is drawn with nothing focused.
    @Test
    fun upFromASectionNeverLeavesThePageWithoutFocus() {
        compose.openNineWintersNorth()
        listOf(1, 4).forEach { downs ->
            repeat(downs) { compose.press(KEYCODE_DPAD_DOWN) }

            val frames = compose.focusFrameByFrame(KEYCODE_DPAD_UP)

            assertTrue("after $downs Down: $frames", frames.none { it == null })
            assertEquals(PLAY, frames.last())
        }
    }

    // More holds Version, its value the version in use; Version lists each by its name over what it holds, the one
    // in use chosen. Choosing one closes the menu on More, which then names it, and Play plays the film. (That Play
    // asks the server for the version chosen is ServerPlaybackTest's: the sample plays one test film.)
    @Test
    fun moreHoldsVersionAndChoosingOneAppliesAtOnce() {
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("More", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 4K HDR", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(FOUR_K, compose.focusedName())
        compose.card(FOUR_K).assertIsSelected()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("1080p, 1080p · SDR · 14 GB", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 1080p", compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, players.size)
    }

    // Nine Winters North's two-line title and long description put More low: its menu, which would pass the safe
    // area's foot 16 under the button, opens 16 above it instead, its left edge the button's, at both its levels.
    @Test
    fun whereItWouldPassTheSafeFootMoresMenuOpensAboveTheButton() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_RIGHT)
        val more = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue("the Version row is above More", compose.focusedBounds().bottom < more.top)
        compose.assertFocusedInsideTheSafeArea("the Version row")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue("the last version is above More", compose.focusedBounds().bottom < more.top)
        compose.assertFocusedInsideTheSafeArea("the last version")
    }

    // Back steps out of More a level at a time, then leaves the page for the poster that opened it.
    @Test
    fun backStepsOutOfVersionThenMoreThenLeaves() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_BACK)
        assertEquals("Version, 4K HDR", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
        compose.onNode(hasText("39 films")).assertIsDisplayed()
    }

    // Back from the description leaves the page at once, for the poster that opened it.
    @Test
    fun backFromTheDescriptionLeavesThePage() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Nine Winters North")
        compose.assertFocusedCaption()
    }

    // Recently added opens a page; Back comes back to the same card, the row scrolled as it was.
    @Test
    fun homeOpensAPageAndBackReturnsToTheSameCard() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Midnight Laundromat")
        val before = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 34 minutes"))
        compose.press(KEYCODE_BACK)

        compose.assertFocused("Midnight Laundromat")
        assertEquals(before, compose.focusedBounds())
        compose.assertRingAroundFocus()
    }

    // With only a poster, the poster stands whole against the trailing safe edge, and no word or control reaches
    // its place.
    @Test
    fun withOnlyAPosterNothingCoversItsPlace() {
        compose.openFilmCalled("Paper Lanterns")
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, "))

        assertNothingIn(POSTER_PLACE)
    }

    private fun assertNothingIn(place: Rect) {
        val words = SemanticsMatcher("words") {
            SemanticsProperties.Text in it.config || SemanticsProperties.ContentDescription in it.config
        }
        compose.onAllNodes(words).fetchSemanticsNodes().forEach { node ->
            val name = node.config.getOrNull(SemanticsProperties.ContentDescription)
                ?: node.config.getOrNull(SemanticsProperties.Text)
            assertFalse("$name reaches the poster's place", node.boundsInRoot.overlaps(place))
        }
    }

    // At 4K, as at 1080p, More, Version and the description are reached whole inside the safe area.
    @Test
    @Config(qualifiers = TV_4K)
    fun at4kEveryControlIsReachedWhole() {
        compose.openNineWintersNorth()

        compose.assertFocusedInsideTheSafeAreaAt4k(PLAY)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocusedInsideTheSafeAreaAt4k("More")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocusedInsideTheSafeAreaAt4k("1080p")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocusedInsideTheSafeAreaAt4k(DESCRIPTION)
    }

    // A film with no facts from TMDB, whose description shows whole at rest, has nothing below its buttons: no rating,
    // genres, cast or source, and Down stays on Play.
    @Test
    fun aFilmWithNothingBelowStaysOnPlay() {
        compose.openFilmCalled("Midnight Laundromat")

        compose.press(KEYCODE_DPAD_DOWN)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 34 minutes"))
        compose.onNode(hasText("2021")).assertIsDisplayed()
        listOf("Cast", "Cast & Crew", "DIRECTED BY").forEach { compose.onNode(hasText(it)).assertDoesNotExist() }
        compose.onNode(hasText("TMDB", substring = true)).assertDoesNotExist()
    }

    // A film with one version has no More: Right from Play stays on Play.
    @Test
    fun aFilmWithOneVersionHasNoMore() {
        compose.openFilmCalled("Midnight Laundromat")

        compose.press(KEYCODE_DPAD_RIGHT)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 34 minutes"))
        compose.onNode(hasContentDescription("More")).assertDoesNotExist()
    }

    // Left from Play, or from the description, reaches the rail's Films; Right returns where focus was.
    @Test
    fun leftReachesTheRailAndRightReturns() {
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Films", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(PLAY, compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Films", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(DESCRIPTION, compose.focusedName())
    }

    private companion object {
        const val PLAY = "Play, 2 hours 28 minutes, ends at 00:08"
        const val DESCRIPTION = "Nine Winters North: description"
        const val DESCRIPTION_START = "A surveyor sent to map"
        const val FOUR_K = "4K HDR, 2160p · HDR10 · 62 GB"
        const val SOURCES = "Facts and pictures come from media.example.com, which may take them from TMDB."
        const val MINUTE = 60_000L

        // Copper Sky to Nine Winters North, five posters a row.
        const val GRID_ROWS_TO_NINE_WINTERS = 3
        val POSTER_PLACE = Rect(1255f, 54f, 1824f, 908f)
    }
}
