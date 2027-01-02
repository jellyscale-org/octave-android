package dev.octave.tv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Loaded
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleContinue
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.title.LocalEpisodeVersions
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.MoreMenu
import dev.octave.tv.title.ShowPage
import dev.octave.tv.title.ShowPageState
import dev.octave.tv.title.VersionChoice
import dev.octave.tv.ui.theme.OctaveTheme
import kotlinx.coroutines.CompletableDeferred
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
class ShowEpisodeVersionTest {
    @get:Rule
    val compose = createComposeRule()

    private val twoVersions = listOf(
        SampleVersion("4K HDR", "2160p · HDR10", id = "v-4k", minutes = 50),
        SampleVersion("1080p", "1080p · SDR", id = "v-1080", minutes = 50),
    )

    private val otherTwoVersions = listOf(
        SampleVersion("1080p", "1080p · SDR", id = "v-other-1080", minutes = 48),
        SampleVersion("720p", "720p · SDR", id = "v-other-720", minutes = 48),
    )

    private fun twoSeasonShow(
        continueEpisode: SampleContinue? = null,
        ep21Ready: Boolean = true,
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
                    SampleEpisodeFacts(1, "Pilot", 45, id = "ep-1-1", watched = true),
                    SampleEpisodeFacts(2, "Tide Line", 45, id = "ep-1-2", watched = true),
                ),
            ),
            SampleSeason(
                number = 2,
                episodes = listOf(
                    SampleEpisodeFacts(1, "Breakwater", 50, id = "ep-2-1", ready = ep21Ready),
                    SampleEpisodeFacts(2, "Lantern", 48, id = "ep-2-2", ready = true),
                ),
            ),
        ),
        continueEpisode = continueEpisode,
    )

    private fun resumeBreakwater() = SampleContinue(
        SampleFirstEpisode(season = 2, number = 1, minutes = 50, id = "ep-2-1", name = "Breakwater"),
        SampleProgress(watched = 0.4f, minutesLeft = 30, started = true),
    )

    private fun resumeLantern() = SampleContinue(
        SampleFirstEpisode(season = 2, number = 2, minutes = 48, id = "ep-2-2", name = "Lantern"),
        SampleProgress(watched = 0.25f, minutesLeft = 36, started = true),
    )

    @Test
    fun laterEpisodeWithTwoVersionsOffersThemInMoreWithoutMovingOrTakingFocus() {
        val played = mutableListOf<PlayAsk>()
        val deferred = CompletableDeferred<List<SampleVersion>?>()
        val state = ShowPageState(twoSeasonShow(resumeBreakwater()), KeyGate(), { played += it })

        compose.setContent {
            val inputMode = LocalInputModeManager.current
            SideEffect { inputMode.requestInputMode(InputMode.Keyboard) }
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(
                    LocalEpisodeVersions provides { id -> if (id == "ep-2-1") deferred.await() else null },
                    LocalSetTitleWatched provides { _, _ -> Loaded.Ready(Unit) },
                ) {
                    ShowPage(state) {}
                }
            }
        }
        compose.runOnIdle { state.focusOpening() }
        compose.waitForIdle()

        val resumeNode = compose.onNode(hasContentDescription("Resume “Breakwater”", substring = true))
        resumeNode.assertIsFocused()
        assertFalse(state.more.offersVersions)
        val titleBefore = compose.onNode(hasText("Harbor Light") and isHeading()).fetchSemanticsNode().boundsInRoot
        val resumeBefore = resumeNode.fetchSemanticsNode().boundsInRoot
        val startOverBefore = compose.onNodeWithContentDescription("Start over").fetchSemanticsNode().boundsInRoot
        val seasonBefore = compose.onNodeWithText("Season 2").fetchSemanticsNode().boundsInRoot

        deferred.complete(twoVersions)
        compose.waitForIdle()

        assertTrue(state.more.offersVersions)
        compose.onNodeWithContentDescription("More").assertIsDisplayed()
        resumeNode.assertIsFocused()
        assertEquals(titleBefore.top, compose.onNode(hasText("Harbor Light") and isHeading()).fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(resumeBefore, resumeNode.fetchSemanticsNode().boundsInRoot)
        assertEquals(startOverBefore, compose.onNodeWithContentDescription("Start over").fetchSemanticsNode().boundsInRoot)
        assertEquals(seasonBefore, compose.onNodeWithText("Season 2").fetchSemanticsNode().boundsInRoot)

        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Version", substring = true)).performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("1080p", substring = true)).performClick()
        compose.waitForIdle()

        state.playFirst()
        state.startOver()
        assertEquals(2, played.size)
        played.forEach { ask ->
            assertEquals("ep-2-1", ask.titleId)
            assertEquals("v-1080", ask.versionId)
            assertTrue(ask.versionPicked)
            assertTrue(ask.versionChoiceOffered)
            assertEquals(listOf("v-4k", "v-1080"), ask.readyVersionIds)
        }
        assertFalse(played[0].fromStart)
        assertTrue(played[1].fromStart)
    }

    // The versions come and go under an open menu, as the server answers or the viewer's place moves on.
    @Test
    fun anOpenMenuStaysOpenWithFocusAsItsVersionsComeAndGo() {
        val state = ShowPageState(twoSeasonShow(resumeBreakwater()), KeyGate(), {})
        compose.setContent {
            val inputMode = LocalInputModeManager.current
            SideEffect { inputMode.requestInputMode(InputMode.Keyboard) }
            OctaveTheme(higherContrast = false, reducedMotion = true) { ShowPage(state) {} }
        }
        compose.onNodeWithContentDescription("More").performClick()
        val limitRow = compose.onNode(hasContentDescription("Picture limit", substring = true))
        val versionRow = compose.onNode(hasContentDescription("Version, ", substring = true))
        limitRow.assertIsFocused()

        compose.runOnIdle { state.updateTargetVersions("ep-2-1", twoVersions) }
        versionRow.assertIsDisplayed()
        limitRow.assertIsFocused()

        compose.runOnIdle { state.press(Key.DirectionUp) }
        versionRow.assertIsFocused()
        compose.runOnIdle { state.updateServerPage(twoSeasonShow(resumeLantern())) }
        versionRow.assertDoesNotExist()
        limitRow.assertIsFocused()
    }

    @Test
    fun oneVersionIsNotOfferedInMoreAndLeavesChoiceToServer() {
        val played = mutableListOf<PlayAsk>()
        val state = ShowPageState(twoSeasonShow(resumeBreakwater()), KeyGate(), { played += it })

        compose.setContent {
            val inputMode = LocalInputModeManager.current
            SideEffect { inputMode.requestInputMode(InputMode.Keyboard) }
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(
                    LocalEpisodeVersions provides { listOf(twoVersions.first()) },
                ) {
                    ShowPage(state) {}
                }
            }
        }
        compose.waitForIdle()

        assertFalse(state.more.offersVersions)
        state.playFirst()
        assertEquals("ep-2-1", played.single().titleId)
        assertNull(played.single().versionId)
        assertFalse(played.single().versionPicked)
        assertFalse(played.single().versionChoiceOffered)
        assertEquals(listOf("v-4k"), played.single().readyVersionIds)
    }

    @Test
    fun pickedVersionNeverCarriesToAnotherEpisodeOrAfterWatchingOn() {
        val played = mutableListOf<PlayAsk>()
        val state = ShowPageState(twoSeasonShow(resumeBreakwater()), KeyGate(), { played += it })
        state.updateTargetVersions("ep-2-1", twoVersions)
        state.more.choose(1)
        assertEquals("v-1080", state.more.picked?.id)

        // Playing another episode directly from the episode list never carries the pick or version choices.
        state.playEpisode(EpisodeAt(1, 1))
        val directPlay = played.last()
        assertEquals("ep-2-2", directPlay.titleId)
        assertNull(directPlay.versionId)
        assertFalse(directPlay.versionPicked)
        assertFalse(directPlay.versionChoiceOffered)
        assertNull(directPlay.readyVersionIds)
        assertTrue(directPlay.triedVersionIds.isEmpty())

        // Watching on moves the server's continueEpisode to ep-2-2; the old pick and More menu are cleared immediately.
        state.updateServerPage(twoSeasonShow(resumeLantern()))
        assertEquals(EpisodeAt(1, 1), state.targetAt)
        assertFalse(state.more.offersVersions)
        assertNull(state.more.picked)

        // A stale response for the previous episode is ignored.
        state.updateTargetVersions("ep-2-1", twoVersions)
        assertFalse(state.more.offersVersions)
        assertNull(state.more.picked)

        // Even when ep-2-2 also has two versions, it starts with no pick carried over.
        state.updateTargetVersions("ep-2-2", otherTwoVersions)
        assertTrue(state.more.offersVersions)
        assertNull(state.more.picked)
        state.playFirst()
        val nextPlay = played.last()
        assertEquals("ep-2-2", nextPlay.titleId)
        assertNull(nextPlay.versionId)
        assertFalse(nextPlay.versionPicked)
        assertTrue(nextPlay.versionChoiceOffered)
        assertEquals(listOf("v-other-1080", "v-other-720"), nextPlay.readyVersionIds)
    }

    @Test
    fun versionChoiceAppliesOnlyToItsOwnEpisode() {
        val played = mutableListOf<PlayAsk>()
        val state = ShowPageState(twoSeasonShow(resumeBreakwater()), KeyGate(), { played += it })
        state.updateTargetVersions("ep-2-1", twoVersions)

        assertFalse(state.openVersionChoice(VersionChoice(listOf("v-4k"), "v-1080", "v-4k", episodeId = "ep-1-1")))
        assertEquals(MoreMenu.Level.Closed, state.more.level)

        assertTrue(state.openVersionChoice(VersionChoice(listOf("v-4k"), "v-1080", "v-4k", episodeId = "ep-2-1")))
        assertEquals(MoreMenu.Level.Versions, state.more.level)
        state.playFirst()
        assertEquals(listOf("v-4k"), played.single().triedVersionIds)
    }

    @Test
    fun pageVersionsBelongOnlyToFirstReadyEpisode() {
        val played = mutableListOf<PlayAsk>()
        val pageWithFirstEpisodeVersions = twoSeasonShow(resumeBreakwater()).copy(versions = twoVersions)
        val state = ShowPageState(pageWithFirstEpisodeVersions, KeyGate(), { played += it })

        assertEquals(EpisodeAt(1, 0), state.targetAt)
        assertFalse(state.more.offersVersions)
        assertTrue(state.targetVersions.isEmpty())
        state.playFirst()
        assertEquals("ep-2-1", played.single().titleId)
        assertNull(played.single().versionId)
        assertFalse(played.single().versionChoiceOffered)
        assertNull(played.single().readyVersionIds)
    }

    @Test
    fun unreadyEpisodeNeverOffersVersions() {
        val state = ShowPageState(twoSeasonShow(resumeBreakwater(), ep21Ready = false), KeyGate(), {})
        state.updateTargetVersions("ep-2-1", twoVersions)
        assertFalse(state.more.offersVersions)
    }

    @Test
    fun catalogLibraryFetchesReadyVersionsWithPictureForEpisode() {
        val body = """
            {
              "kind": "episode",
              "id": "ep-2-1",
              "number": 1,
              "lastNumber": null,
              "name": "Breakwater",
              "seasonNumber": 2,
              "seasonSpecials": false,
              "seasonName": null,
              "showName": "Harbor Light",
              "ready": true,
              "watched": false,
              "showId": "show-1",
              "seasonId": "s-2",
              "positionMs": 120000,
              "lengthMs": 3000000,
              "versions": [
                {"id": "v-4k", "state": "ready", "lengthMs": 3000000, "tracks": [], "chapters": [], "picture": {"codec": "hevc", "hdr": "hdr10", "width": 3840, "height": 1600}},
                {"id": "v-pending", "state": "processing", "lengthMs": 3000000, "tracks": null, "chapters": null, "picture": {"codec": "h264", "hdr": "sdr", "width": 1920, "height": 1080}},
                {"id": "v-1080", "state": "ready", "lengthMs": 3000000, "tracks": [], "chapters": [], "picture": {"codec": "h264", "hdr": "sdr", "width": 1920, "height": 800}},
                {"id": "v-nopicture", "state": "ready", "lengthMs": 3000000, "tracks": [], "chapters": [], "picture": null}
              ]
            }
        """.trimIndent()
        val library = CatalogLibrary(
            Catalog { path, _ ->
                if (path == "/api/v1/titles/ep-2-1") ServerAnswer.Answer(200, body)
                else ServerAnswer.Answer(500, "{}")
            },
        )

        val versions = library.episodeVersions("ep-2-1")
        assertEquals(listOf("v-4k", "v-1080"), versions?.map { it.id })
        assertEquals(listOf("4K HDR", "1080p"), versions?.map { it.name })
        assertEquals(listOf("1600p · HDR10", "800p · SDR"), versions?.map { it.facts })
        assertNull(library.episodeVersions("missing"))
    }
}
