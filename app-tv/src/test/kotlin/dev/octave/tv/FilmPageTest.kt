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
// versions, and the facts a server takes from TMDB: its genres, director, studio and people. The first release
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
    // the year, and nothing marks the film new while the server can't say when it was added. Everything else under the
    // buttons waits for Down: nothing peeks in. No watched control, no track choice, no Resume, no TMDB score.
    @Test
    fun aFilmOpensOnPlayWithItsRunningTimeAndWhenItEnds() {
        compose.openNineWintersNorth()

        assertEquals(PLAY, compose.focusedName())
        assertEquals(984f, compose.focusedBounds().bottom, 0.5f)
        compose.onNode(hasText("2 h 28 min, ends at 00:08")).assertIsDisplayed()
        compose.onNode(hasText("Drama, Adventure · 2021")).assertIsDisplayed()
        listOf("TMDB", "Cast & Crew", "Directed by", SOURCES)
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
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.focusInGrid("Films", FILMS_BY_TITLE, "Nine Winters North")
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(PLAY, compose.focusedName())
        assertEquals(2, titleLines("Nine Winters North"))
        val underTwoLines = compose.focusedBounds()
        assertEquals(underOneLine.left, underTwoLines.left, 0.5f)
        assertEquals(underOneLine.bottom, underTwoLines.bottom, 0.5f)
    }

    // At 200% text, Play's lifted focus ring and its outer dark edge stay clear of More beside it.
    @Test
    @Config(fontScale = 2f)
    fun at200TextPlaysRingClearsMore() {
        compose.openNineWintersNorth()
        val play = compose.focusedBounds()
        val more = compose.onNode(hasContentDescription("More")).fetchSemanticsNode().boundsInRoot
        val lift = (play.width / 2f) * (BUTTON_LIFT - 1f)
        val ringReach = dev.octave.tv.ui.theme.FOCUS_RING_REACH * BUTTON_LIFT

        assertTrue(
            "Play's ring reaches ${play.right + lift + ringReach}, More starts at ${more.left}",
            play.right + lift + ringReach < more.left,
        )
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

    // One Down past the buttons shows the cast and details, all on one screen with nothing ringed, the description left
    // behind; Down again does nothing. Up returns to Play and the page as it was.
    @Test
    fun downShowsTheCastAndDetailsOnOneScreenAndUpReturnsToPlay() {
        compose.openNineWintersNorth()
        val play = compose.focusedBounds()

        repeat(2) {
            compose.press(KEYCODE_DPAD_DOWN)

            assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
            compose.assertNoRing()
            compose.onNode(hasText("Nine Winters North")).assertIsDisplayed()
            listOf(
                "Cast & Crew", "Ingrid Hale", "Maren Voss", "Directed by", "Studio", "Northlight Pictures",
                SOURCES,
            ).forEach { compose.onNode(hasText(it), useUnmergedTree = true).assertIsDisplayed() }
            listOf("TMDB rating", "/ 10")
                .forEach { compose.onNode(hasText(it, substring = true), useUnmergedTree = true).assertDoesNotExist() }
            compose.onNode(hasText(DESCRIPTION_START, substring = true)).assertDoesNotExist()
        }
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(PLAY, compose.focusedName())
        assertEquals(play, compose.focusedBounds())
        compose.onNode(hasText("Cast & Crew")).assertDoesNotExist()
        compose.onAllNodes(hasText(DESCRIPTION_START, substring = true)).assertCountEquals(1)
    }

    // Down to the cast and details, and Up from them to the button they were left from: no frame is drawn with nothing
    // focused.
    @Test
    fun theWayToTheCastAndBackNeverLeavesThePageWithoutFocus() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)

        val down = compose.focusFrameByFrame(KEYCODE_DPAD_DOWN)
        val up = compose.focusFrameByFrame(KEYCODE_DPAD_UP)

        assertTrue("$down", down.none { it == null } && down.last()!!.startsWith("Cast & Crew"))
        assertHandedStraightTo("More", up)
    }

    // More holds Version, its value the version in use; Version lists each by its name over what it holds, the one
    // in use chosen. Choosing one closes the menu on More, which then names it, and Play plays the film. (That Play
    // asks the server for the version chosen is ServerPlaybackTest's: the sample plays one test film.)
    @Test
    fun moreHoldsVersionAndChoosingOneAppliesAtOnce() {
        compose.openNineWintersNorth()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Mark as watched", compose.focusedName())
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
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_BACK)
        assertEquals("Version, 4K HDR", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
        compose.onNode(androidx.compose.ui.test.hasContentDescription("39 films")).assertExists()
    }

    // Back from the cast and details leaves the page at once, for the poster that opened it.
    @Test
    fun backFromTheCastLeavesThePage() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Nine Winters North")
        compose.onNode(androidx.compose.ui.test.hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    // Recently added opens a page; Back comes back to the same card, the row scrolled as it was.
    @Test
    fun homeOpensAPageAndBackReturnsToTheSameCard() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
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

    // At 4K, as at 1080p, More, Version and the description's own More are reached whole inside the safe area.
    @Test
    @Config(qualifiers = TV_4K)
    fun at4kEveryControlIsReachedWhole() {
        compose.openNineWintersNorth()

        compose.assertFocusedInsideTheSafeAreaAt4k(PLAY)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocusedInsideTheSafeAreaAt4k("Mark as watched")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocusedInsideTheSafeAreaAt4k("More")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocusedInsideTheSafeAreaAt4k("1080p")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocusedInsideTheSafeAreaAt4k(READ_MORE)
    }

    // A film with no facts from TMDB, whose description shows whole at rest, has nothing below its buttons: no genres,
    // cast or source, and Down stays on Play.
    @Test
    fun aFilmWithNothingBelowStaysOnPlay() {
        compose.openFilmCalled("Midnight Laundromat")

        compose.press(KEYCODE_DPAD_DOWN)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 34 minutes"))
        compose.onNode(hasText("2021")).assertIsDisplayed()
        listOf("Cast", "Cast & Crew", "Directed by").forEach { compose.onNode(hasText(it)).assertDoesNotExist() }
        compose.onNode(hasText("TMDB", substring = true)).assertDoesNotExist()
    }

    // A film with one version has More too, holding the picture limit alone, which says it is for everything.
    @Test
    fun aFilmWithOneVersionHasOnlyThePictureLimitInMore() {
        compose.openFilmCalled("Midnight Laundromat")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("More", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Picture limit, Best for this TV, every film and show", compose.focusedName())
        compose.onNode(hasContentDescription("Version", substring = true)).assertDoesNotExist()
    }

    // Left from Play, or from the cast and details, reaches the rail's Films; Right returns where focus was.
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
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast & Crew"))
    }

    private companion object {
        const val PLAY = "Play, 2 hours 28 minutes, ends at 00:08"
        const val DESCRIPTION_START = "A surveyor sent to map"
        const val FOUR_K = "4K HDR, 2160p · HDR10 · 62 GB"
        const val SOURCES = "Facts and pictures come from media.example.com, which may take them from TMDB."
        const val MINUTE = 60_000L
        val POSTER_PLACE = Rect(1255f, 54f, 1824f, 908f)
    }
}

// At 129% text, Play's lifted focus ring and its outer dark edge stay clear of More even with a long Play line.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 1.29f)
class PageButtonsGapTest {
    @get:Rule
    val compose = androidx.compose.ui.test.junit4.v2.createComposeRule()

    @Test
    fun at129TextLongPlayLineRingClearsMore() {
        compose.setContent {
            dev.octave.tv.ui.theme.OctaveTheme(higherContrast = false, reducedMotion = false) {
                dev.octave.tv.title.PageButtons {
                    val playFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    val moreFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    androidx.compose.runtime.LaunchedEffect(Unit) { playFocus.requestFocus() }
                    dev.octave.tv.title.PlayButton(
                        action = "Resume",
                        line = "Season 12, episode 24 · 2 h 58 min left, ends at 11:59 PM",
                        spoken = "Resume",
                        watched = 0.4f,
                        requester = playFocus,
                        onFocused = {},
                        onClick = {},
                    )
                    dev.octave.tv.title.RoundButton(
                        icon = dev.octave.design.R.drawable.ic_more,
                        caption = "More",
                        spoken = "More",
                        requester = moreFocus,
                        onFocused = {},
                        onClick = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        val play = compose.onNode(hasContentDescription("Resume")).fetchSemanticsNode().boundsInRoot
        val more = compose.onNode(hasContentDescription("More")).fetchSemanticsNode().boundsInRoot
        val lift = (play.width / 2f) * (BUTTON_LIFT - 1f)
        val ringReach = dev.octave.tv.ui.theme.FOCUS_RING_REACH * BUTTON_LIFT

        assertTrue(
            "Play's ring reaches ${play.right + lift + ringReach}, More starts at ${more.left}",
            play.right + lift + ringReach < more.left,
        )
    }
}
