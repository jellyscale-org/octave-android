package dev.octave.tv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.octave.contract.Action
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.GridScreen
import dev.octave.tv.grid.GridState
import dev.octave.tv.library.Loaded
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.allRegularEpisodesWatched
import dev.octave.tv.sample.allWatched
import dev.octave.tv.title.FilmPage
import dev.octave.tv.title.FilmPageState
import dev.octave.tv.title.ForgetDetail
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.ShowPage
import dev.octave.tv.title.ShowPageState
import dev.octave.tv.title.forgetDetail
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class WatchedControlsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun forgetDetailAndWatchedHelpersIgnoreSpecials() {
        assertEquals(ForgetDetail.None, forgetDetail(hasPlace = false, hasWatched = false))
        assertEquals(ForgetDetail.PlaceOnly, forgetDetail(hasPlace = true, hasWatched = false))
        assertEquals(ForgetDetail.WatchedOnly, forgetDetail(hasPlace = false, hasWatched = true))
        assertEquals(ForgetDetail.PlaceAndWatched, forgetDetail(hasPlace = true, hasWatched = true))

        val specials = SampleSeason(0, listOf(SampleEpisodeFacts(1, "Special", 20, watched = false, id = "sp-1")))
        val s1 = SampleSeason(1, listOf(SampleEpisodeFacts(1, "Pilot", 45, watched = true, id = "e1")))
        val show = SampleShowPage(
            show = SampleTitle.Show("Signal", 1, 45, id = "sh-1"),
            note = null,
            art = SampleArt(),
            firstYear = 2024,
            lastYear = null,
            seasons = listOf(specials, s1),
        )
        assertTrue(s1.allWatched())
        assertFalse(specials.allWatched())
        assertTrue(show.allRegularEpisodesWatched())
    }

    @Test
    fun filmCheckButtonTogglesWatchedClearsResumeAndHandlesFailure() {
        val calls = mutableListOf<Pair<String, Boolean>>()
        var result: Loaded<Unit> = Loaded.Ready(Unit)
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
            play = {},
            continuing = { continuing },
        )

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { id, w -> calls.add(id to w); result }) {
                    FilmPage(state, rail = {})
                }
            }
        }
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Resume", substring = true)).assertExists()

        rule.onNodeWithContentDescription("Mark as watched").performClick()
        rule.waitForIdle()
        assertEquals(listOf("film-1" to true), calls)
        assertTrue(state.watched)
        rule.onNodeWithContentDescription("Watched").assertExists()
        rule.onNode(hasContentDescription("Play", substring = true)).assertExists()

        // Failure keeps watched state unchanged and shows inline error.
        result = Loaded.Problem("failed", Action.RETRY)
        rule.onNodeWithContentDescription("Watched").performClick()
        rule.waitForIdle()
        assertTrue(state.watched)
        rule.onNode(hasText("Couldn’t mark it as not watched. Try again.")).assertIsDisplayed()
    }

    @Test
    fun showCheckMenuUsesCustomSeasonNameAndConfirmationFocusesCancel() {
        val s1 = SampleSeason(
            number = 1,
            name = "The Last Winter",
            id = "s-1",
            episodes = listOf(
                SampleEpisodeFacts(1, "Opening", 45, watched = true, id = "e-1", ready = true),
                SampleEpisodeFacts(2, "Thaw", 45, watched = false, id = "e-2", ready = true),
                SampleEpisodeFacts(3, "Pending", 45, watched = false, id = "e-3", ready = false),
            ),
        )
        val showPage = SampleShowPage(
            show = SampleTitle.Show("Storm Signal", 1, 45, id = "sh-1"),
            note = null,
            art = SampleArt(),
            firstYear = 2024,
            lastYear = null,
            seasons = listOf(s1),
        )
        val state = ShowPageState(showPage, KeyGate(), play = {})

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    ShowPage(state, rail = {})
                }
            }
        }
        rule.waitForIdle()

        // Ready watched episode shows Watched and offers Mark as not watched; unready episode offers nothing.
        val watchedActions = rule.onNode(hasContentDescription("1, Opening, Watched"))
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Mark as not watched"), watchedActions.map { it.label })

        val unreadyConfig = rule.onNode(hasContentDescription("3, Pending, Not ready yet")).fetchSemanticsNode().config
        assertFalse(unreadyConfig.contains(SemanticsActions.CustomActions))

        // Open menu -> season row uses custom name -> confirmation asks by that name and focuses Cancel.
        rule.onNodeWithContentDescription("Mark as watched").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("The Last Winter").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Mark all of The Last Winter as watched?")).assertIsDisplayed()
        rule.onNode(hasText("Octave will forget which episodes you had already watched.")).assertIsDisplayed()
        assertTrue(rule.onNode(hasContentDescription("Cancel")).fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused))
    }

    @Test
    fun filmPostersOfferWatchedAction() {
        val filmsGrid = GridState(
            Collection.Films,
            listOf(SampleTitle.Film("Copper Sky", 2023, 95, id = "f-1", watched = false)),
        )

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    GridScreen(filmsGrid, onOpen = { _, _, _ -> })
                }
            }
        }
        rule.waitForIdle()
        val filmActions = rule.onNode(hasContentDescription("Copper Sky, no picture, 2023 · 1 h 35 min"))
            .fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Mark as watched"), filmActions.map { it.label })
    }

    @Test
    fun showPostersOfferNoWatchedAction() {
        val showsGrid = GridState(
            Collection.Shows,
            listOf(SampleTitle.Show("Saltmarsh Radio", 1, 45, id = "s-1", year = 2022)),
        )

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    GridScreen(showsGrid, onOpen = { _, _, _ -> })
                }
            }
        }
        rule.waitForIdle()
        val showConfig = rule.onNode(hasContentDescription("Saltmarsh Radio, no picture, 2022 · 1 season"))
            .fetchSemanticsNode().config
        assertFalse(showConfig.contains(SemanticsActions.CustomActions))
    }
}
