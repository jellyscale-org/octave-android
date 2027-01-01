package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.playback.PictureLimit
import dev.octave.tv.library.Library
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.player.Players
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.ui.theme.BUTTON_LIFT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A show's page with the remote, at 21:40 on the test evening. Saltmarsh Radio has three seasons; the debug build's
// sample has the viewer partway through season 2, which the first release doesn't show: its page offers the first
// episode.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ShowPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The film's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // The page opens on "Play episode 1", which plays season 1's first episode from its start; Season 1 is open.
    @Test
    fun aShowOpensOnPlayForItsFirstEpisode() {
        compose.openSaltmarshRadio()

        assertEquals(PLAY, compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.onNode(hasText("Drama · 2023 · 3 seasons")).assertIsDisplayed()
        // The words end above the seasons, which keep their place.
        assertTrue("Play reaches the seasons", compose.focusedBounds().bottom < compose.card("Season 1").fetchSemanticsNode().boundsInRoot.top)
        compose.card("Season 1").assertIsSelected()
        compose.onNode(hasContentDescription(FIRST_EPISODE)).assertIsDisplayed()
        listOf("Resume", "Audio", "Subtitles", "Quality").forEach { compose.onNode(hasText(it)).assertDoesNotExist() }

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(1, players.size)
        assertEquals(0L, players.last().position)
    }

    @Test
    fun aPictureLimitLeadsPlaysLine() {
        val kept = KeptSettings.of(ApplicationProvider.getApplicationContext())
        runBlocking { kept.choosePictureLimit(PictureLimit.UpTo720) }

        compose.openSaltmarshRadio()

        assertEquals(PLAY_UP_TO_720, compose.focusedName())
    }

    // Saltmarsh Radio's episodes come in two versions, so More stands beside Play: its versions are named over what
    // they hold, choosing one closes the menu on More, Down goes on to the seasons, and Back steps out of the menu a
    // level at a time.
    @Test
    fun withTwoVersionsMoreStandsBesidePlay() {
        compose.openSaltmarshRadio()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Mark as watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("More", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 1080p", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("720p, 720p · SDR · 1.4 GB", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("Version, 1080p", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 720p", compose.focusedName())
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Season 1")
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(PLAY, compose.focusedName())
    }

    // The limit Settings keeps, chosen in More: it is kept at once, the menu closes on More, Play's line starts with it
    // or loses it, and a version picked by hand stays picked.
    @Test
    fun aPictureLimitChosenInMoreIsKeptAndLeadsPlaysLineAtOnce() {
        val kept = KeptSettings.of(ApplicationProvider.getApplicationContext())
        fun keptLimit() = runBlocking { kept.choices.first() }.pictureLimit
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Picture limit, Best for this TV, every film and show", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Best for this TV", compose.focusedName())
        compose.card("Best for this TV").assertIsSelected()
        compose.press(KEYCODE_BACK)
        assertEquals("Picture limit, Best for this TV, every film and show", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")
        assertEquals(PictureLimit.UpTo720, keptLimit())
        compose.onNode(hasContentDescription(PLAY_UP_TO_720)).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 720p", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Picture limit, Up to 720p, every film and show", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Up to 720p", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")
        assertEquals(null, keptLimit())
        compose.onNode(hasContentDescription(PLAY)).assertIsDisplayed()
    }

    // A tab with focus opens its season at once: its episodes show in the next frame, with no Select and no wait.
    @Test
    fun focusingASeasonsTabShowsItsEpisodesAtOnce() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Season 1")

        compose.mainClock.autoAdvance = false
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()

        compose.assertFocused("Season 2")
        compose.card("Season 2").assertIsSelected()
        compose.onNode(hasContentDescription(SEASON_2_FIRST)).assertIsDisplayed()
        compose.onNode(hasContentDescription(FIRST_EPISODE)).assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    // A tab and Down pressed together reach the new season's episodes: the presses wait for its tiles to be drawn.
    @Test
    fun aTabAndDownTogetherEnterTheNewSeason() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.pressTogether(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN)

        assertEquals(SEASON_2_FIRST, compose.focusedName())
        compose.card("Season 2").assertIsSelected()
    }

    // At the default text size the seasons and episodes stand in place: focus moving down to them moves nothing.
    @Test
    fun focusMovingToTheSeasonsAndEpisodesMovesNothing() {
        compose.openSaltmarshRadio()

        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, 2)
        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_RIGHT, 2)
    }

    // Presses that arrive before the page is drawn act on the page, and those before the screen left is back act
    // there.
    @Test
    fun quickPressesActInTheOrderTheyArrive() {
        compose.openShows()
        compose.goToSaltmarshRadio()

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 2")

        compose.pressTogether(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Signal Fires")
        compose.onNode(androidx.compose.ui.test.hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_BACK, KEYCODE_DPAD_LEFT)
        compose.assertFocused("Saltmarsh Radio")
    }

    // At 4K, as at 1080p, the tabs and every episode along the row are reached whole inside the safe area.
    @Test
    @Config(qualifiers = TV_4K)
    fun at4kEveryEpisodeAlongTheRowIsReachedWhole() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocusedInsideTheSafeAreaAt4k("Season 1")
        compose.press(KEYCODE_DPAD_DOWN)

        var last = ""
        while (compose.focusedName() != last) {
            last = compose.focusedName()
            compose.assertFocusedInsideTheSafeAreaAt4k(last)
            compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    // Down goes from Play to the tabs, to the episodes, then to the cast and details, one screen with nothing ringed; Up
    // comes back the same way, to the episode they were left from, and on past Play to the description's More.
    @Test
    fun downRunsFromPlayToTheCastAndUpComesBackTheSameWay() {
        compose.openSaltmarshRadio()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Season 1")
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(FIRST_EPISODE, compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(SECOND_EPISODE, compose.focusedName())
        repeat(2) {
            compose.press(KEYCODE_DPAD_DOWN)
            assertTrue(compose.focusedName(), compose.focusedName().startsWith("Cast, "))
            compose.assertNoRing()
        }

        compose.press(KEYCODE_DPAD_UP)
        assertEquals("the row keeps its place", SECOND_EPISODE, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Season 1")
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(PLAY, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(READ_MORE, compose.focusedName())
    }

    // Up from the cast hands focus straight back to the episode: no frame is drawn with nothing focused, and none with
    // focus passing through whatever stands first on the page.
    @Test
    fun upFromTheCastNeverLeavesThePageWithoutFocus() {
        compose.openSaltmarshRadio()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }

        val frames = compose.focusFrameByFrame(KEYCODE_DPAD_UP)

        assertHandedStraightTo(FIRST_EPISODE, frames)
    }

    // A season of tall still cards is left whole too: Up from the cast brings the card back inside the safe area with
    // its ring, and no frame before is drawn with focus anywhere else.
    @Test
    fun upFromTheCastBringsAStillCardBackWhole() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SEASON_2_FIRST, compose.focusedName())
        val card = compose.focusedBounds()
        compose.press(KEYCODE_DPAD_DOWN)

        val frames = compose.focusFrameByFrame(KEYCODE_DPAD_UP)

        assertHandedStraightTo(SEASON_2_FIRST, frames)
        assertEquals(card, compose.focusedBounds())
        compose.assertRingAroundFocus()
    }

    // The show's studio is in its details, on the cast's screen, with no TMDB score; none of it is on the page itself.
    @Test
    fun theShowsStudioIsInItsDetailsWithNoScore() {
        compose.openSaltmarshRadio()
        compose.onNode(hasText("TMDB", substring = true)).assertDoesNotExist()

        repeat(DOWNS_TO_THE_CAST) { compose.press(KEYCODE_DPAD_DOWN) }

        listOf("Nell Garrow", "Studio", "Tidewater Television")
            .forEach { compose.onNode(hasText(it), useUnmergedTree = true).assertIsDisplayed() }
        listOf("TMDB rating", "/ 10")
            .forEach { compose.onNode(hasText(it, substring = true), useUnmergedTree = true).assertDoesNotExist() }
    }

    // A season whose episodes have stills shows them as cards, each reached whole with its ring round its still; an
    // episode with no still has a quiet tile in its place that names it. Season 1, with none, keeps its text tiles.
    @Test
    fun aSeasonWithStillsShowsThemAsCardsReachedWhole() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(SEASON_2_FIRST, compose.focusedName())

        val reached = mutableListOf<String>()
        while (compose.focusedName() !in reached) {
            reached += compose.focusedName()
            compose.assertRingAroundFocus()
            compose.assertFocusedInsideTheSafeArea(reached.last())
            compose.press(KEYCODE_DPAD_RIGHT)
        }
        assertEquals(7, reached.size)
        listOf("Episode 6", "Episode 7").forEach { compose.onNode(hasText(it), useUnmergedTree = true).assertExists() }
        compose.onNode(hasText("Episode 5"), useUnmergedTree = true).assertDoesNotExist()
    }

    // Select on an episode plays it from its start. Back from the player returns to that episode, its season open.
    @Test
    fun anEpisodePlaysAndBackFromThePlayerReturnsToIt() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(SPRING_TIDE, compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(1, players.size)
        assertEquals(0L, players.last().position)
        compose.press(KEYCODE_BACK)

        assertEquals(SPRING_TIDE, compose.focusedName())
        compose.card("Season 2").assertIsSelected()
    }

    // Back leaves the page from anywhere on it, for the poster that opened it.
    @Test
    fun backFromAnEpisodeLeavesThePage() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Saltmarsh Radio")
        compose.onNode(androidx.compose.ui.test.hasTestTag("plate-title"), useUnmergedTree = true).assertIsDisplayed()
        compose.assertRingAroundFocus()
    }

    // Left from the first tab or the first episode reaches the rail's Shows; Right returns there.
    @Test
    fun leftFromTheFirstTabOrEpisodeReachesTheRail() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Shows", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 1")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Shows", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(FIRST_EPISODE, compose.focusedName())
    }

    // With one season its heading stands alone, taking no focus: Down from Play reaches its first episode.
    @Test
    fun withOneSeasonItsHeadingStandsAlone() {
        compose.openShowCalled("Signal Fires")

        compose.onNode(hasText("2025 · 1 season")).assertIsDisplayed()
        compose.onNode(hasText("Season 1") and isHeading()).assertHasNoClickAction()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("1", compose.focusedName().substringBefore(","))
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Play episode 1", compose.focusedName().substringBefore(","))
    }

    // Seven seasons' tabs all fit; the last is reached whole inside the safe area, and entered at its first episode.
    @Test
    fun aShowWithManySeasonsShowsEveryTab() {
        compose.openShowCalled("Orrery Lane")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Season 1")
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Season 7")
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("the seventh season", roomHangs = true)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("1, Episode 1, 47 min", compose.focusedName())
        compose.card("Season 7").assertIsSelected()
    }

    // Along a long row, each episode is reached whole inside the safe area, its ring closed round it, and the row
    // stops at its last.
    @Test
    fun everyEpisodeAlongTheRowIsReachedWhole() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)

        var last = ""
        while (compose.focusedName() != last) {
            last = compose.focusedName()
            compose.assertRingAroundControl(lift = BUTTON_LIFT)
            compose.assertFocusedInsideTheSafeArea(last)
            compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    @Test
    fun dPadNavigatesShowWatchedMenuAndConfirmation() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Mark as watched", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("1 · Dead Air", compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Season 1", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Whole show", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Season 1", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Cancel", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Mark as not watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Cancel", compose.focusedName())

        compose.press(KEYCODE_BACK)
        assertEquals("Season 1", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("Mark as watched", compose.focusedName())
    }

    private companion object {
        const val PLAY = "Play episode 1, Season 1, episode 1 · 52 min"
        const val PLAY_UP_TO_720 = "Play episode 1, Up to 720p, Season 1, episode 1 · 52 min"
        const val FIRST_EPISODE = "1, Dead Air, Watched"
        const val SECOND_EPISODE = "2, The Shipping Forecast, Watched"
        const val SEASON_2_FIRST = "Episode 1: Back on Air, Watched"
        const val SPRING_TIDE = "Episode 2: Spring Tide, Watched"

        // The seasons, the first episode, then the cast and details.
        const val DOWNS_TO_THE_CAST = 3
    }
}

// The sample, but no episode's still can be read: each card's still gives way to the quiet tile that names it.
internal class StillsFailApp : Application(), LibraryOwner {
    override val library: Library = object : Library by SampleLibrary {
        override fun pictures(assets: AssetManager): PictureSource = object : PictureSource {
            private val art = AssetPictures(assets)

            override val server = "stills-fail"

            override suspend fun fetch(name: String): Fetched =
                if (name.startsWith("e-")) Fetched.Missing else art.fetch(name)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = StillsFailApp::class)
class StillsFailTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aStillThatCannotBeReadGivesWayToItsNamedTile() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)

        assertEquals("Episode 1: Back on Air, Watched", compose.focusedName())
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasText("Episode 1"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.assertRingAroundFocus()
    }
}
