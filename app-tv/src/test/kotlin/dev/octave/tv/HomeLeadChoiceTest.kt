package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.player.Players
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val EPISODE_ID = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"
private const val NO_FILMS = """{"films":[],"next":null}"""
private const val UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""
private const val ANSWER_WAIT_SECONDS = 10L

// Shows of these tests' own, newest first, each with one episode.
private val ASH = TestShow("1a000000-0000-4000-8000-000000000001", "Ash Lane", ready = false)
private val BRIGHTWATER = TestShow("1a000000-0000-4000-8000-000000000002", "Brightwater", ready = false)
private val CINDER = TestShow("1a000000-0000-4000-8000-000000000003", "Cinder Hill", ready = false)
private val DUNMORE = TestShow("1a000000-0000-4000-8000-000000000004", "Dunmore", ready = true)

private class TestShow(val id: String, val name: String, ready: Boolean) {
    val path = "/api/v1/titles/$id"
    val episodeId = id.replaceFirst("1a", "2b")
    val listed = """{"id":"$id","name":"$name","poster":null,"widePicture":null,"year":2012}"""
    val page = """{"id":"$id","kind":"show","name":"$name","poster":null,"seasons":[{"episodes":[{"id":"$episodeId",""" +
        """"lastNumber":null,"name":null,"number":1,"ready":$ready,"seasonName":null,"seasonNumber":1,""" +
        """"seasonSpecials":false,"showName":"$name"}],"id":"3c${id.drop(2)}","name":null,"number":1,""" +
        """"specials":false}],"widePicture":null,"year":2012}"""
}

private fun showsList(vararg shows: TestShow) = """{"next":null,"shows":[${shows.joinToString(",") { it.listed }}]}"""

// Home's lead waits on its page before it shows: Play's place holds the ring and does nothing, and Play then comes
// once, with its words, so Details never moves. A show with no episode ready gives way to the next of the newest three
// that plays. A page refused leaves a film to play by its id, and a show to open its page.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HomeLeadChoiceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make

    @Before
    fun signIn() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        app.server.close()
    }

    @Test
    fun aFilmLeadWaitsForItsPageThenPlaysIt() {
        val answer = holdTitles()
        openHome()
        assertPlayPlaceDoesNothing()

        answer.countDown()
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")
        assertDetailsStays()
        assertPlays(FILM_ID)
    }

    @Test
    fun aFilmLeadWhosePageIsRefusedSaysPlayAndPlaysTheFilm() {
        jellyscale.titleAnswer = { answer(503, UNAVAILABLE) }
        openHome()

        compose.waitForLead("The Quiet Coast")
        assertEquals("Play", compose.focusedName())
        assertPlays(FILM_ID)
    }

    @Test
    fun aShowLeadWaitsForItsPageThenPlaysItsFirstEpisode() {
        jellyscale.films = NO_FILMS
        val answer = holdTitles()
        openHome()
        assertPlayPlaceDoesNothing()

        answer.countDown()
        compose.waitForFocus("Play episode 1, Season 1, episode 1")
        assertDetailsStays()
        assertPlays(EPISODE_ID)
    }

    @Test
    fun aShowLeadWhosePageIsRefusedSaysPlayAndOpensItsPage() {
        jellyscale.films = NO_FILMS
        jellyscale.titleAnswer = { answer(503, UNAVAILABLE) }
        openHome()

        compose.waitForLead("The Harbour")
        assertEquals("Play", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Try again")
        assertTrue(jellyscale.plays.isEmpty())
    }

    @Test
    fun aShowWithNoEpisodeReadyGivesWayToTheNextThatPlays() {
        serveShows(ASH, DUNMORE)
        openHome()

        compose.waitForLead("Dunmore")
        compose.waitForFocus("Play episode 1, Season 1, episode 1")
        // The newest stays in Recently added.
        compose.waitForCard("Ash Lane")
        assertPlays(DUNMORE.episodeId)
    }

    @Test
    fun withNoneOfTheNewestThreePlayingTheNewestLeadsAndOpensItsPage() {
        serveShows(ASH, BRIGHTWATER, CINDER, DUNMORE)
        openHome()

        compose.waitForLead("Ash Lane")
        assertEquals("Play", compose.focusedName())
        assertTrue("Dunmore's page was asked for", jellyscale.requests.none { it.path == DUNMORE.path })
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.shows("Not ready yet") }
        assertTrue(jellyscale.plays.isEmpty())
    }

    // A page refused ends the search: that show leads, though a later one plays.
    @Test
    fun aRefusedShowPageEndsTheSearch() {
        serveShows(ASH, BRIGHTWATER, DUNMORE)
        val pages = listOf(ASH, DUNMORE).associate { it.path to it.page }
        jellyscale.titleAnswer = { path ->
            if (path == BRIGHTWATER.path) answer(503, UNAVAILABLE) else pages[path]?.let { answer(200, it) }
        }
        openHome()

        compose.waitForLead("Brightwater")
        assertEquals("Play", compose.focusedName())
        assertTrue("Dunmore's page was asked for", jellyscale.requests.none { it.path == DUNMORE.path })
    }

    private fun openHome() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // Every title's answer waits until the test counts the latch down.
    private fun holdTitles(): CountDownLatch {
        val answer = CountDownLatch(1)
        jellyscale.titleAnswer = {
            answer.await(ANSWER_WAIT_SECONDS, TimeUnit.SECONDS)
            null
        }
        return answer
    }

    private fun serveShows(vararg shows: TestShow) {
        jellyscale.films = NO_FILMS
        jellyscale.shows = showsList(*shows)
        val pages = shows.associate { it.path to it.page }
        jellyscale.titleAnswer = { path -> pages[path]?.let { answer(200, it) } }
    }

    // While the lead's page is coming, the ring is on Play's place, with no Details beside it, and Select there does
    // nothing.
    private fun assertPlayPlaceDoesNothing() {
        compose.waitForFocus("Play, Loading")
        assertTrue("Details shows", compose.onAllNodes(hasContentDescription("Details")).fetchSemanticsNodes().isEmpty())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue("focused ${compose.focusedName()}", compose.focusedName().startsWith("Play, Loading"))
        assertTrue(jellyscale.plays.isEmpty())
    }

    // Details, once shown, stays where it is.
    private fun assertDetailsStays() {
        val shown = details()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(shown, details())
    }

    private fun details(): Rect = compose.onNode(hasContentDescription("Details")).fetchSemanticsNode().boundsInRoot

    private fun assertPlays(titleId: String) {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }
        val play = jellyscale.plays.single().json
        assertEquals(titleId, play.getString("titleId"))
        assertEquals(0L, play.getLong("startMs"))
    }
}

private fun AndroidComposeTestRule<*, *>.shows(words: String): Boolean {
    val text = onAllNodes(hasText(words, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
    val named = onAllNodes(hasContentDescription(words, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
    return text.isNotEmpty() || named.isNotEmpty()
}
