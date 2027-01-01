package dev.octave.tv

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performSemanticsAction
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.tv.library.Loaded
import dev.octave.tv.player.Band
import dev.octave.tv.player.BandControl
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.SubtitleLift
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.title.FilmPage
import dev.octave.tv.title.FilmPageState
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.ShowPage
import dev.octave.tv.title.ShowPageState
import dev.octave.tv.ui.theme.OctaveTheme
import java.util.Locale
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
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class StartOverTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun filmWithPlaceShowsStartOverAfterResumeAndPlaysFromZero() {
        val played = mutableListOf<PlayAsk>()
        val film = SampleTitle.Film("Glasshouse", 2024, 103, id = "film-1", watched = false)
        val continuing = SampleCard(
            "Glasshouse",
            SampleKind.Film(2024),
            note = null,
            progress = SampleProgress(0.4f, 60, started = true),
            id = "film-1",
        )
        val state = FilmPageState(
            page = SampleFilmPage(film, note = null, art = SampleArt(), tracks = null),
            gate = KeyGate(),
            play = { played += it },
            continuing = { continuing },
        )

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    FilmPage(state, rail = {})
                }
            }
        }
        rule.waitForIdle()

        val resume = rule.onNode(hasContentDescription("Resume", substring = true))
        val startOver = rule.onNodeWithContentDescription("Start over")
        val watched = rule.onNodeWithContentDescription("Mark as watched")
        resume.assertIsDisplayed()
        startOver.assertIsDisplayed()
        watched.assertIsDisplayed()
        assertTrue(resume.fetchSemanticsNode().boundsInRoot.right < startOver.fetchSemanticsNode().boundsInRoot.left)
        assertTrue(startOver.fetchSemanticsNode().boundsInRoot.right < watched.fetchSemanticsNode().boundsInRoot.left)

        startOver.performClick()
        assertEquals(1, played.size)
        assertTrue(played.single().fromStart)
        assertNull(played.single().place)
    }

    @Test
    fun filmWithoutPlaceHasNoStartOver() {
        val film = SampleTitle.Film("Copper Sky", 2023, 95, id = "film-2", watched = false)
        val state = FilmPageState(
            page = SampleFilmPage(film, note = null, art = SampleArt(), tracks = null),
            gate = KeyGate(),
            play = {},
        )

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                FilmPage(state, rail = {})
            }
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription("Start over").assertDoesNotExist()
    }

    @Test
    fun showWithResumeStartsResumedEpisodeFromZeroAndClearsWhenMarkedWatched() {
        val played = mutableListOf<PlayAsk>()
        val s1 = SampleSeason(
            number = 1,
            id = "s-1",
            episodes = listOf(
                SampleEpisodeFacts(1, "Pilot", 45, watched = false, id = "ep-1", ready = true),
                SampleEpisodeFacts(2, "Storm", 48, watched = false, id = "ep-2", ready = true),
            ),
        )
        val showPage = SampleShowPage(
            show = SampleTitle.Show("Saltmarsh", 1, 48, id = "sh-1"),
            note = null,
            art = SampleArt(),
            firstYear = 2024,
            lastYear = null,
            seasons = listOf(s1),
        )
        val card = SampleCard(
            "Saltmarsh",
            SampleKind.Show(1, 2024),
            note = null,
            progress = SampleProgress(0.5f, 24, started = true),
            firstEpisode = SampleFirstEpisode(1, 2, 48, name = "Storm", id = "ep-2"),
            id = "sh-1",
        )
        val state = ShowPageState(showPage, KeyGate(), play = { played += it }, continuing = { card })

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    ShowPage(state, rail = {})
                }
            }
        }
        rule.waitForIdle()

        val startOver = rule.onNodeWithContentDescription("Start over")
        startOver.assertIsDisplayed().performClick()
        assertEquals(1, played.size)
        assertEquals("ep-2", played.single().titleId)
        assertTrue(played.single().fromStart)
        assertNull(played.single().place)

        state.applyEpisodeWatchedById("ep-2", true)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Start over").assertDoesNotExist()
    }

    @Test
    fun showStartOverUsesVersionPickedInMore() {
        val played = mutableListOf<PlayAsk>()
        val s1 = SampleSeason(
            number = 1,
            id = "s-1",
            episodes = listOf(SampleEpisodeFacts(1, "Pilot", 45, watched = false, id = "ep-1", ready = true)),
        )
        val showPage = SampleShowPage(
            show = SampleTitle.Show("Saltmarsh", 1, 45, id = "sh-1"),
            note = null,
            art = SampleArt(),
            firstYear = 2024,
            lastYear = null,
            seasons = listOf(s1),
            versions = listOf(SampleVersion("4K HDR", id = "v-4k"), SampleVersion("1080p", id = "v-1080")),
        )
        val card = SampleCard(
            "Saltmarsh",
            SampleKind.Show(1, 2024),
            note = null,
            progress = SampleProgress(0.5f, 22, started = true),
            firstEpisode = SampleFirstEpisode(1, 1, 45, name = "Pilot", id = "ep-1"),
            id = "sh-1",
        )
        val state = ShowPageState(showPage, KeyGate(), play = { played += it }, continuing = { card })

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    ShowPage(state, rail = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription("More").performClick()
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Version", substring = true)).performClick()
        rule.waitForIdle()
        rule.onNode(hasContentDescription("1080p", substring = true)).performClick()
        rule.waitForIdle()

        rule.onNodeWithContentDescription("Start over").performClick()
        assertEquals(1, played.size)
        assertEquals("v-1080", played.single().versionId)
        assertTrue(played.single().versionPicked)
        assertTrue(played.single().fromStart)
    }

    @Test
    fun playerBarPlacesStartOverFirstAndSeeksToZeroWhilePlaying() {
        val player = FakePlayer()
        val controls = PlayerControls(
            startedAtMs = 300_000L,
            viewer = Locale.US,
            unknownLanguage = "Unknown",
            skipMs = { 10_000L },
        )
        controls.player = player
        controls.state = PlayerState(
            phase = PlayerPhase.READY,
            playWhenReady = false,
            firstFrameShown = true,
            durationMs = 3_600_000L,
        )
        controls.showBand(BandControl.StartOver)

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                androidx.compose.foundation.layout.Box {
                    Band(title = "Saltmarsh", controls = controls, lift = SubtitleLift(controls))
                }
            }
        }
        rule.waitForIdle()

        val startOver = rule.onNodeWithContentDescription("Start over")
        val play = rule.onNodeWithContentDescription("Play")
        startOver.assertIsDisplayed()
        startOver.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        rule.waitForIdle()
        assertTrue(startOver.fetchSemanticsNode().boundsInRoot.right < play.fetchSemanticsNode().boundsInRoot.left)
        rule.onNode(hasText("Start over")).assertIsDisplayed()

        startOver.performClick()
        assertEquals(0L, player.position)
        assertTrue(player.state.playWhenReady)

        // Remote Previous key does the same from partway through playback.
        player.seekTo(120_000L)
        player.pause()
        controls.state = player.state
        assertTrue(controls.press(Key.MediaPrevious))
        assertEquals(0L, player.position)
        assertTrue(player.state.playWhenReady)
        assertFalse(controls.paused)
    }
}
