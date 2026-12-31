package dev.octave.tv

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performSemanticsAction
import dev.octave.contract.Action
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.GridScreen
import dev.octave.tv.grid.GridState
import dev.octave.tv.home.HOLD_SELECT_MS
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.SearchPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFilmPage
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.sample.allRegularEpisodesWatched
import dev.octave.tv.sample.allWatched
import dev.octave.tv.search.SearchResults
import dev.octave.tv.search.SearchState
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

        // Single episode with a place names that episode; multiple episodes with places fall back to the show name.
        val onePlace = SampleSeason(
            1,
            listOf(
                SampleEpisodeFacts(1, "First Light", 45, watched = true, id = "e1"),
                SampleEpisodeFacts(2, "Storm Signal", 45, place = SampleProgress(0.3f, 30, started = true), id = "e2"),
            ),
        )
        val onePlaceState = ShowPageState(show.copy(seasons = listOf(onePlace)), KeyGate(), play = {})
        assertEquals("Storm Signal", onePlaceState.seasonForgetInfo(0).placeName)
        assertTrue(onePlaceState.seasonForgetInfo(0).hasWatched)

        val twoPlaces = SampleSeason(
            1,
            listOf(
                SampleEpisodeFacts(1, "First Light", 45, place = SampleProgress(0.2f, 35, started = true), id = "e1"),
                SampleEpisodeFacts(2, "Storm Signal", 45, place = SampleProgress(0.3f, 30, started = true), id = "e2"),
            ),
        )
        val twoPlacesState = ShowPageState(show.copy(seasons = listOf(twoPlaces)), KeyGate(), play = {})
        assertEquals("Signal", twoPlacesState.showForgetInfo().placeName)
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
            page = SampleFilmPage(
                film,
                note = null,
                art = SampleArt(),
                tracks = null,
                versions = listOf(SampleVersion("4K HDR"), SampleVersion("1080p")),
            ),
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
        rule.onNodeWithContentDescription("Start over").assertExists()

        rule.onNodeWithContentDescription("Mark as watched").performClick()
        rule.waitForIdle()
        assertEquals(listOf("film-1" to true), calls)
        assertTrue(state.watched)
        val checkBounds = rule.onNodeWithContentDescription("Watched").assertExists().fetchSemanticsNode().boundsInRoot
        val moreBefore = rule.onNodeWithContentDescription("More").fetchSemanticsNode().boundsInRoot
        rule.onNodeWithContentDescription("Start over").assertDoesNotExist()
        rule.onNode(hasContentDescription("Play", substring = true)).assertExists()

        // Failure keeps watched state unchanged, leaves More unmoved, and starts the inline error at the check button.
        result = Loaded.Problem("failed", Action.RETRY)
        rule.onNodeWithContentDescription("Watched").performClick()
        rule.waitForIdle()
        assertTrue(state.watched)
        val errorBounds = rule.onNode(hasText("Couldn’t mark it as not watched. Try again.")).assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val moreAfter = rule.onNodeWithContentDescription("More").fetchSemanticsNode().boundsInRoot
        assertEquals(moreBefore, moreAfter)
        assertEquals(checkBounds.left, errorBounds.left, 48f)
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

        // Open menu -> episode row keeps its title and check when watched.
        rule.onNodeWithContentDescription("Mark as watched").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("1 · Opening").assertIsDisplayed().assertIsSelected()

        // Season row uses custom name -> confirmation asks by that name and focuses Cancel.
        rule.onNodeWithContentDescription("The Last Winter").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("Mark all of The Last Winter as watched?")).assertIsDisplayed()
        rule.onNode(hasText("Octave will forget which episodes you had already watched.")).assertIsDisplayed()
        rule.onNode(hasContentDescription("Cancel")).assertIsFocused()

        // Cancel returns focus to the season row that opened the confirmation.
        rule.onNodeWithContentDescription("Cancel").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("The Last Winter").assertIsFocused()

        // Back from the whole-show confirmation returns focus to Whole show.
        rule.onNodeWithContentDescription("Whole show").performClick()
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Cancel")).performKeyPress(
            ComposeKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)),
        )
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Whole show").assertIsFocused()
    }

    @Test
    fun filmPosterHoldMenuClosesAndNextShortSelectOpensTitle() {
        val opened = mutableListOf<String>()
        val filmsGrid = GridState(
            Collection.Films,
            listOf(
                SampleTitle.Film("Copper Sky", 2023, 95, id = "f-1", watched = false),
                SampleTitle.Film("Paper Lanterns", 2022, 88, id = "f-2", watched = false),
            ),
        )
        rule.mainClock.autoAdvance = false

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) }) {
                    GridScreen(filmsGrid, onOpen = { id, _, _ -> opened += id })
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val poster = rule.onNode(hasContentDescription("Copper Sky, no picture, 2023 · 1 h 35 min"))
        val second = rule.onNode(hasContentDescription("Paper Lanterns, no picture, 2022 · 1 h 28 min"))
        val downAt = SystemClock.uptimeMillis()
        // Focus moving away mid-hold cancels the hold so the menu never opens.
        poster.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        poster.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        rule.mainClock.advanceTimeBy(HOLD_SELECT_MS / 2)
        second.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.mainClock.advanceTimeBy(HOLD_SELECT_MS)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNode(hasText("Mark as watched")).assertDoesNotExist()

        // Focus back, hold Select past 500 ms with repeats, release into menu, Back closes it, then short Select opens.
        poster.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        poster.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 30, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        rule.mainClock.advanceTimeBy(HOLD_SELECT_MS + 100L)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val menuRow = rule.onNodeWithContentDescription("Mark as watched")
        menuRow.assertIsDisplayed()
        assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1, KeyEvent.FLAG_LONG_PRESS))))
        assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 620, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))))
        assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 640, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))))
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNode(hasText("Mark as watched")).assertDoesNotExist()

        poster.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 700, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        poster.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 740, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        rule.waitForIdle()
        assertEquals(listOf("f-1"), opened)
    }

    @Test
    fun setTitleWatchedFinishesAndRefreshesEvenIfCallerCancels() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val refreshed = CompletableDeferred<Unit>()
        var marked = false
        var continuingCalls = 0
        val fakeLibrary = object : Library by SampleLibrary {
            override val atHand: Boolean = true
            override fun setTitleWatched(titleId: String, watched: Boolean): Loaded<Unit> {
                started.complete(Unit)
                runBlocking { gate.await() }
                marked = watched
                return Loaded.Ready(Unit)
            }
            override fun continueWatching(): Loaded<List<SampleCard>> {
                continuingCalls++
                if (continuingCalls >= 2) refreshed.complete(Unit)
                return Loaded.Ready(emptyList())
            }
        }
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val lists = LibraryLists(fakeLibrary, appScope)
            val callerJob = launch(Dispatchers.IO) { lists.setTitleWatched("film-1", true) }
            withTimeout(5_000) { started.await() }
            callerJob.cancel()
            gate.complete(Unit)
            withTimeout(5_000) { refreshed.await() }
            assertTrue(marked)
            assertTrue(continuingCalls >= 2)
        } finally {
            appScope.cancel()
        }
    }

    @Test
    fun showEpisodeHoldMenuReturnsFocusAfterBackAndAfterMark() {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val s1 = SampleSeason(
            number = 1,
            id = "s-1",
            episodes = listOf(SampleEpisodeFacts(1, "Opening", 45, watched = false, id = "e-1", ready = true)),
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
        rule.mainClock.autoAdvance = false

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalSetTitleWatched provides { id, w -> calls += id to w; Loaded.Ready(Unit) }) {
                    ShowPage(state, rail = {})
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val ep = rule.onNode(hasContentDescription("1, Opening, 45 min"))
        ep.performSemanticsAction(SemanticsActions.RequestFocus)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val downAt = SystemClock.uptimeMillis()
        ep.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        rule.mainClock.advanceTimeBy(HOLD_SELECT_MS + 100L)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val menuRow = rule.onNode(hasContentDescription("Mark as watched") and hasText("Mark as watched"))
        menuRow.assertIsDisplayed()
        assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1, KeyEvent.FLAG_LONG_PRESS))))
        assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 620, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))))
        assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 640, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))))
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        ep.assertIsFocused()

        // Hold again and select Mark as watched: episode updates and focus returns to the episode after the flash.
        rule.mainClock.autoAdvance = false
        ep.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 700, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        rule.mainClock.advanceTimeBy(HOLD_SELECT_MS + 100L)
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val markRow = rule.onNode(hasContentDescription("Mark as watched") and hasText("Mark as watched"))
        markRow.assertIsDisplayed()
        markRow.performClick()
        rule.mainClock.advanceTimeBy(700L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertEquals(listOf("e-1" to true), calls)
        rule.onNode(hasContentDescription("1, Opening, Watched")).assertIsFocused()
    }

    @Test
    fun searchFilmPosterHoldMenuReturnsFocusAfterBackAndAfterMark() {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val firstFilm = SampleTitle.Film("Copper Sky", 2023, 95, id = "f-1", watched = false)
        val secondFilm = SampleTitle.Film("Paper Lanterns", 2022, 88, id = "f-2", watched = false)
        val fakeLibrary = object : Library by SampleLibrary {
            override val atHand: Boolean = true
            override fun search(query: String, from: String?): Loaded<SearchPage> =
                Loaded.Ready(SearchPage(listOf(firstFilm, secondFilm), next = null))
        }
        val searchScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val search = SearchState(fakeLibrary, searchScope)
        search.replace("copper")

        try {
            rule.setContent {
                OctaveTheme(higherContrast = false, reducedMotion = true) {
                    CompositionLocalProvider(LocalSetTitleWatched provides { id, w -> calls += id to w; Loaded.Ready(Unit) }) {
                        SearchResults(
                            search = search,
                            server = null,
                            tryAgain = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() },
                            onOpen = {},
                        )
                    }
                }
            }
            rule.waitUntil(5_000) {
                rule.onAllNodes(hasContentDescription("Paper Lanterns", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.mainClock.autoAdvance = false
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()

            val poster = rule.onNode(hasContentDescription("Paper Lanterns", substring = true))
            poster.performSemanticsAction(SemanticsActions.RequestFocus)
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            poster.assertIsFocused()

            val downAt = SystemClock.uptimeMillis()
            poster.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
            rule.mainClock.advanceTimeBy(HOLD_SELECT_MS + 100L)
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            val menuRow = rule.onNodeWithContentDescription("Mark as watched")
            menuRow.assertIsDisplayed()
            assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1, KeyEvent.FLAG_LONG_PRESS))))
            assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 620, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))))
            assertTrue(menuRow.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 640, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0))))
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
            poster.assertIsFocused()

            // Hold again and select Mark as watched: focus returns to the second poster after the flash.
            rule.mainClock.autoAdvance = false
            poster.performKeyPress(ComposeKeyEvent(KeyEvent(downAt, downAt + 700, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
            rule.mainClock.advanceTimeBy(HOLD_SELECT_MS + 100L)
            rule.mainClock.advanceTimeByFrame()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            val markRow = rule.onNodeWithContentDescription("Mark as watched")
            markRow.assertIsDisplayed()
            markRow.performClick()
            rule.mainClock.advanceTimeBy(700L)
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()

            assertEquals(listOf("f-2" to true), calls)
            poster.assertIsFocused()
        } finally {
            searchScope.cancel()
        }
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
