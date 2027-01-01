package dev.octave.tv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.player.BandControl
import dev.octave.tv.player.KIND_EPISODE
import dev.octave.tv.player.NextEpisode
import dev.octave.tv.player.NextOffer
import dev.octave.tv.player.OfferButton
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.PlayerScreen
import dev.octave.tv.player.Players
import dev.octave.tv.player.Shown
import dev.octave.tv.player.TestFilm
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

private val NEXT_EPISODE = NextEpisode(
    id = "ep-5",
    showId = "show-1",
    showName = "Saltmarsh Radio",
    seasonNumber = 2,
    seasonSpecials = false,
    episodeNumber = 5,
    title = "The Long Wave",
)

private object NoPicturesHere : PictureSource {
    override suspend fun fetch(name: String): Fetched = Fetched.Missing
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class NextEpisodeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var player = FakePlayer()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext
    private var nowMs = 1_000L
    private var left = false
    private var backedToTitle = false
    private var playedNext: PlayAsk? = null

    @Before
    fun setUp() {
        player = FakePlayer()
        nowMs = 1_000L
        left = false
        backedToTitle = false
        playedNext = null
        Players.make = { _, _ -> player }
        Players.linkContext = Dispatchers.Main
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
    }

    private fun openEpisode(episodesWithoutPress: Int = 0, withNext: NextEpisode? = NEXT_EPISODE): PlayerControls {
        val request = PlayRequest(
            title = "Storm Signal",
            kind = KIND_EPISODE,
            source = PlaySource.Bundled(TestFilm("test-films/test-film.mkv", FILM_MS)),
            startMs = 0L,
            showName = "Saltmarsh Radio",
            seasonNumber = 2,
            episodeNumber = 4,
            showId = "show-1",
            episodesWithoutPress = episodesWithoutPress,
        )
        val controls = PlayerControls(
            startedAtMs = 0L,
            viewer = Locale.ENGLISH,
            unknownLanguage = "Unknown",
            episodesWithoutPress = episodesWithoutPress,
            nextClockMs = { nowMs },
        ) { 10_000L }
        controls.setNextEpisode(withNext)
        compose.setContent {
            DeviceOctaveTheme {
                CompositionLocalProvider(LocalPictureSource provides NoPicturesHere) {
                    PlayerScreen(
                        request,
                        controls,
                        onLeave = { left = true },
                        onBackToTitle = { _, _ -> backedToTitle = true },
                        onPlayNext = { playedNext = it },
                    )
                }
            }
        }
        compose.waitForIdle()
        return controls
    }

    @Test
    fun offerShowsStandInAndGuardsSelectForHalfSecond() {
        val controls = openEpisode()
        player.position = 70_000L
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()

        compose.onNodeWithText("Season 2, episode 5: The Long Wave").assertIsDisplayed()
        compose.onNodeWithText("Episode 5").assertIsDisplayed()
        compose.onNodeWithText("Play now").assertIsDisplayed()
        compose.onNodeWithText("Watch the credits").assertIsDisplayed()

        // First half second: Select does nothing.
        nowMs = 1_200L
        compose.runOnIdle { controls.press(Key.DirectionCenter) }
        assertNull(playedNext)
        assertTrue(controls.next.isCounting)

        // Move focus to Watch the credits and back; Up/Down do nothing.
        compose.runOnIdle {
            controls.press(Key.DirectionRight)
            controls.press(Key.DirectionUp)
            controls.press(Key.DirectionDown)
        }
        assertEquals(OfferButton.Secondary, (controls.next.offer as NextOffer.Counting).focused)
        compose.runOnIdle { controls.press(Key.DirectionLeft) }
        assertEquals(OfferButton.Primary, (controls.next.offer as NextOffer.Counting).focused)

        // After half a second, Select chooses Play now.
        nowMs = 2_000L
        compose.runOnIdle { controls.press(Key.DirectionCenter) }
        assertEquals("ep-5", playedNext?.titleId)
        assertEquals(0, playedNext?.episodesWithoutPress)
    }

    @Test
    fun playPauseHoldsCountWithoutOpeningBarAndBackDismissesOffer() {
        val controls = openEpisode()
        player.position = 75_000L
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()

        // Play/Pause pauses the episode behind the offer without opening the bar.
        compose.runOnIdle { controls.press(Key.MediaPlayPause) }
        assertEquals(Shown.Nothing, controls.shown)
        assertTrue(controls.paused)
        assertTrue(controls.next.isCounting)

        // Back dismisses the offer without closing the player.
        val handled = compose.runOnIdle { controls.back() }
        assertTrue(handled)
        assertEquals(NextOffer.Dismissed, controls.next.offer)
        assertFalse(left)

        // Reaching the end after dismissing closes the player instead of playing next.
        compose.runOnIdle { player.end() }
        compose.waitForIdle()
        assertTrue(left)
        assertNull(playedNext)
    }

    @Test
    fun barShowsNextEpisodeButtonOnlyWhenNextEpisodeExists() {
        val controls = openEpisode(withNext = NEXT_EPISODE)
        compose.runOnIdle { controls.showBand(BandControl.NextEpisode) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Next episode").assertIsDisplayed()

        compose.runOnIdle { controls.activate(BandControl.NextEpisode) }
        assertEquals("ep-5", playedNext?.titleId)
    }

    @Test
    fun barOmitsNextEpisodeButtonWhenNoNextEpisode() {
        val controls = openEpisode(withNext = null)
        compose.runOnIdle { controls.showBand(BandControl.Tracks) }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasContentDescription("Next episode")).fetchSemanticsNodes().size)
    }

    @Test
    fun mediaNextPlaysNextEpisodeImmediatelyAndResetsStreak() {
        val controls = openEpisode(episodesWithoutPress = 2)
        compose.runOnIdle { controls.press(Key.MediaNext) }
        assertEquals("ep-5", playedNext?.titleId)
        assertEquals(0, playedNext?.episodesWithoutPress)
    }

    @Test
    fun stillWatchingShowsAfterThreeUnattendedEpisodesAndBackReturnsToShow() {
        val controls = openEpisode(episodesWithoutPress = 2)
        compose.runOnIdle { player.end() }
        compose.waitForIdle()

        compose.onNodeWithText("Still watching?").assertIsDisplayed()
        compose.onNodeWithText("Next is season 2, episode 5: The Long Wave").assertIsDisplayed()
        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.onNodeWithText("Back to the show").assertIsDisplayed()
        assertNull(playedNext)
        assertFalse(left)

        val handled = compose.runOnIdle { controls.back() }
        assertTrue(handled)
        assertTrue(backedToTitle)
    }

    @Test
    @Config(fontScale = 1.3f)
    fun largeTextHidesStillAndKeepsWordsAndButtons() {
        openEpisode()
        player.position = 70_000L
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()

        compose.onNodeWithText("Season 2, episode 5: The Long Wave").assertIsDisplayed()
        compose.onNodeWithText("Play now").assertIsDisplayed()
        compose.onNodeWithText("Watch the credits").assertIsDisplayed()
        assertEquals(0, compose.onAllNodes(hasText("Episode 5")).fetchSemanticsNodes().size)
    }

    @Test
    fun announcementKeepsInitialCountOnce() {
        openEpisode()
        player.position = 70_000L
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()

        val initialAnnouncement = compose
            .onAllNodes(hasContentDescription("Season 2, episode 5: The Long Wave. Next episode in 10"))
            .fetchSemanticsNodes()
        assertEquals(1, initialAnnouncement.size)
        assertEquals(
            androidx.compose.ui.semantics.LiveRegionMode.Polite,
            initialAnnouncement.single().config.getOrNull(SemanticsProperties.LiveRegion),
        )

        // Advancing into the countdown does not update the live-region announcement.
        player.position = 83_000L
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()
        assertEquals(
            1,
            compose.onAllNodes(hasContentDescription("Season 2, episode 5: The Long Wave. Next episode in 10"))
                .fetchSemanticsNodes().size,
        )
    }
}
