package dev.octave.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleContinue
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.ShowPage
import dev.octave.tv.title.ShowPageState
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ShowContinueEpisodeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun twoSeasonShow(
        continueEpisode: SampleContinue? = null,
        ep21Ready: Boolean = true,
        ep11Watched: Boolean = false,
    ) = SampleShowPage(
        show = SampleTitle.Show("Harbor Light", seasons = 2, episodeMinutes = null, poster = null, id = "show-1"),
        note = null,
        art = SampleArt(poster = null, wide = null),
        firstYear = 2024,
        lastYear = null,
        seasons = listOf(
            SampleSeason(
                number = 1,
                episodes = listOf(
                    SampleEpisodeFacts(1, "Pilot", 45, id = "ep-1-1", watched = ep11Watched),
                    SampleEpisodeFacts(2, "Tide Line", 45, id = "ep-1-2"),
                ),
            ),
            SampleSeason(
                number = 2,
                episodes = listOf(
                    SampleEpisodeFacts(1, "Breakwater", 50, id = "ep-2-1", ready = ep21Ready),
                    SampleEpisodeFacts(2, "Lantern", 50, id = "ep-2-2", ready = true),
                ),
            ),
        ),
        continueEpisode = continueEpisode,
    )

    @Test
    fun continueWatchingTakesPriorityOverServerContinueEpisode() {
        val played = mutableListOf<PlayAsk>()
        val page = twoSeasonShow(
            continueEpisode = SampleContinue(
                SampleFirstEpisode(season = 2, number = 1, minutes = 50, id = "ep-2-1", name = "Breakwater"),
                SampleProgress(watched = 0.2f, minutesLeft = 40, started = true),
            ),
        )
        val cwCard = SampleCard(
            title = "Harbor Light",
            kind = SampleKind.Show(seasons = 2, year = 2024),
            note = null,
            progress = SampleProgress(watched = 0.5f, minutesLeft = 22, started = true),
            art = SampleArt(poster = null, wide = null),
            id = "show-1",
            firstEpisode = SampleFirstEpisode(season = 1, number = 2, minutes = 45, id = "ep-1-2", name = "Tide Line"),
        )
        val state = ShowPageState(page, KeyGate(), { played.add(it) }, continuing = { cwCard })

        assertEquals(EpisodeAt(0, 1), state.targetAt)
        assertEquals(0, state.season)
        assertTrue(state.hasStartOver)
        state.playFirst()
        assertEquals("ep-1-2", played.single().titleId)
        assertEquals(0.5f, played.single().place)
        assertFalse(played.single().fromStart)
    }

    @Test
    fun serverContinueEpisodeWithPositionShowsResumeStartOverAndOpensItsSeason() {
        val played = mutableListOf<PlayAsk>()
        val page = twoSeasonShow(
            continueEpisode = SampleContinue(
                SampleFirstEpisode(season = 2, number = 1, minutes = 50, id = "ep-2-1", name = "Breakwater"),
                SampleProgress(watched = 0.4f, minutesLeft = 30, started = true),
            ),
        )
        val state = ShowPageState(page, KeyGate(), { played.add(it) })

        assertEquals(EpisodeAt(1, 0), state.targetAt)
        assertEquals(1, state.season)
        assertTrue(state.hasStartOver)
        state.playFirst()
        assertEquals("ep-2-1", played.single().titleId)
        assertEquals(0.4f, played.single().place)
        assertFalse(played.single().fromStart)

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                ShowPage(state) {}
            }
        }
        compose.onNodeWithText("Resume “Breakwater”").assertIsDisplayed()
        compose.onNodeWithContentDescription("Start over").assertIsDisplayed()
    }

    @Test
    fun serverContinueEpisodeWithoutPositionShowsPlayFromStartWithoutStartOver() {
        val played = mutableListOf<PlayAsk>()
        val page = twoSeasonShow(
            continueEpisode = SampleContinue(
                SampleFirstEpisode(season = 2, number = 1, minutes = 50, id = "ep-2-1", name = "Breakwater"),
                SampleProgress(watched = null, minutesLeft = 50, started = false),
            ),
        )
        val state = ShowPageState(page, KeyGate(), { played.add(it) })

        assertEquals(EpisodeAt(1, 0), state.targetAt)
        assertEquals(1, state.season)
        assertFalse(state.hasStartOver)
        state.playFirst()
        assertEquals("ep-2-1", played.single().titleId)
        assertNull(played.single().place)
        assertTrue(played.single().fromStart)

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                ShowPage(state) {}
            }
        }
        compose.onNodeWithText("Play “Breakwater”").assertIsDisplayed()
        compose.onNodeWithContentDescription("Start over").assertDoesNotExist()
    }

    @Test
    fun unreadyServerContinueEpisodeSaysNotReadyAndDoesNotSkipAhead() {
        val played = mutableListOf<PlayAsk>()
        val page = twoSeasonShow(
            continueEpisode = SampleContinue(
                SampleFirstEpisode(season = 2, number = 1, minutes = 50, id = "ep-2-1", name = "Breakwater"),
                SampleProgress(watched = 0.2f, minutesLeft = 40, started = true),
            ),
            ep21Ready = false,
        )
        val state = ShowPageState(page, KeyGate(), { played.add(it) })

        assertEquals(EpisodeAt(1, 0), state.targetAt)
        assertEquals(1, state.season)
        assertFalse(state.hasStartOver)
        state.playFirst()
        assertTrue("unready episode must not play or skip ahead", played.isEmpty())

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                ShowPage(state) {}
            }
        }
        compose.onNodeWithText("Season 2, episode 1 · Not ready yet").assertIsDisplayed()
    }

    @Test
    fun noServerContinueEpisodeKeepsFirstReadyInsteadOfComputingNextEpisode() {
        val page = twoSeasonShow(continueEpisode = null, ep11Watched = true)
        val state = ShowPageState(page, KeyGate(), {})

        assertEquals(EpisodeAt(0, 0), state.targetAt)
        assertEquals(0, state.season)
        assertFalse(state.hasStartOver)
    }

    @Test
    fun updateServerPageReflectsNewContinueEpisodeAfterPlayOrMark() {
        val initial = twoSeasonShow(
            continueEpisode = SampleContinue(
                SampleFirstEpisode(season = 1, number = 1, minutes = 45, id = "ep-1-1", name = "Pilot"),
                SampleProgress(watched = 0.3f, minutesLeft = 32, started = true),
            ),
        )
        val state = ShowPageState(initial, KeyGate(), {})
        assertEquals(EpisodeAt(0, 0), state.targetAt)
        assertTrue(state.hasStartOver)

        val updated = twoSeasonShow(
            continueEpisode = SampleContinue(
                SampleFirstEpisode(season = 1, number = 2, minutes = 45, id = "ep-1-2", name = "Tide Line"),
                SampleProgress(watched = null, minutesLeft = 45, started = false),
            ),
            ep11Watched = true,
        )
        state.updateServerPage(updated)

        assertEquals(EpisodeAt(0, 1), state.targetAt)
        assertFalse(state.hasStartOver)
    }
}
