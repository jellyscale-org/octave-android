package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.player.Players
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val EPISODE_ID = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"

// The Quiet Coast, 52 of its 114 minutes watched, as the contract's example has it.
private const val RESUME_FILM = "Resume, 1 hour 2 minutes left, ends at "
private const val PLAY_LEAD = "Play, 1 hour 35 minutes, ends at "

// The Harbour's fourth episode of season two alone, its length not given.
private const val ONLY_THE_EPISODE = """{"entries":[{"episode":{"id":"$EPISODE_ID","lastNumber":null,"name":null,""" +
    """"number":4,"ready":true,"seasonName":null,"seasonNumber":2,"seasonSpecials":false,"showName":"The Harbour"},""" +
    """"lengthMs":null,"positionMs":0,"show":{"id":"0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11","name":"The Harbour",""" +
    """"poster":null,"widePicture":null,"year":2012}}],"next":null}"""

// One episode of The Harbour, as Continue watching gives it, with its own number, season, name, place and length.
private fun onlyAnEpisode(number: String, specials: Boolean, name: String, positionMs: Int, lengthMs: String) =
    """{"entries":[{"episode":{"id":"$EPISODE_ID","lastNumber":null,"name":$name,"number":$number,"ready":true,""" +
        """"seasonName":null,"seasonNumber":${if (specials) 0 else 2},"seasonSpecials":$specials,""" +
        """"showName":"The Harbour"},"lengthMs":$lengthMs,"positionMs":$positionMs,"show":{"id":""" +
        """"0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11","name":"The Harbour","poster":null,"widePicture":null,""" +
        """"year":2012}}],"next":null}"""

private const val UNAVAILABLE = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

// Home and the title pages over a server whose Continue watching holds the viewer's places: Resume starts where the
// server keeps the place, so it never sends a start of its own.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HomeContinueWatchingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make

    @Before
    fun signIn() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        // The contract's example: a film part-way through, then an episode.
        jellyscale.continueWatching = null
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        app.server.close()
    }

    // Home leads with the newest title in Continue watching, and keeps it as the first card in its row.
    @Test
    fun homeLeadsWithResumeOnTheNewestTitleAndShowsTheRestInItsRow() {
        openHome()
        compose.waitForFocus(RESUME_FILM)

        compose.onNodeWithText("Continue watching").assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Quiet Coast, no picture, 1961")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus(RESUME_FILM)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour, no picture, 2012")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForLead("The Harbour")
    }

    // Resume plays the film from the place the server keeps.
    @Test
    fun resumeOnHomePlaysTheFilmFromItsPlace() {
        openHome()
        compose.waitForFocus(RESUME_FILM)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        val play = jellyscale.plays.single().json
        assertEquals(FILM_ID, play.getString("titleId"))
        assertFalse(play.has("startMs"))
    }

    // An episode still at its start, whose length the server doesn't give: it has no place to resume, so Play names
    // it by its number with no time, shows no place, and plays the episode, never the show.
    @Test
    fun anEpisodeAtItsStartSaysPlayAndPlaysTheEpisode() {
        jellyscale.continueWatching = { answer(200, ONLY_THE_EPISODE) }
        openHome()
        compose.waitForFocus("Play episode 4, Season 2, episode 4")
        val places = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals(0, places.fetchSemanticsNodes().size)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        val play = jellyscale.plays.single().json
        assertEquals(EPISODE_ID, play.getString("titleId"))
        assertFalse(play.has("startMs"))
    }

    // A special at its start reads among the specials, never as season 0, with when it ends if started now.
    @Test
    fun aSpecialAtItsStartSaysPlayAndWhenItEnds() {
        val special = onlyAnEpisode("3", specials = true, "null", positionMs = 0, lengthMs = "3000000")
        jellyscale.continueWatching = { answer(200, special) }
        openHome()

        compose.waitForFocus("Play Specials, episode 3, Specials, episode 3 · Ends at ")
    }

    // A special part-way through resumes by its place among the specials, with the time left.
    @Test
    fun aSpecialPartWayThroughResumesAmongTheSpecials() {
        val special = onlyAnEpisode("3", specials = true, "null", positionMs = 600_000, lengthMs = "3000000")
        jellyscale.continueWatching = { answer(200, special) }
        openHome()

        compose.waitForFocus("Resume Specials, episode 3, Specials, episode 3 · 40 minutes left, ends at ")
    }

    // An episode the server gives no number stays in Continue watching, named the unnumbered episode of its season,
    // and resumes the episode.
    @Test
    fun anUnnumberedEpisodeStaysAndResumes() {
        val unnumbered = onlyAnEpisode("null", specials = false, "null", positionMs = 600_000, lengthMs = "null")
        jellyscale.continueWatching = { answer(200, unnumbered) }
        openHome()
        compose.waitForFocus("Resume the unnumbered episode, Season 2")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertEquals(EPISODE_ID, jellyscale.plays.single().json.getString("titleId"))
    }

    // A named episode at its start is played by its name.
    @Test
    fun aNamedEpisodeAtItsStartIsPlayedByItsName() {
        val named = onlyAnEpisode("5", specials = false, "\"The Night Ferry\"", positionMs = 0, lengthMs = "3000000")
        jellyscale.continueWatching = { answer(200, named) }
        openHome()

        compose.waitForFocus("Play “The Night Ferry”, Season 2, episode 5 · Ends at ")
    }

    // Continue watching that didn't load leaves Home as it is without it, saying so under the lead; Try again, a
    // press Down, brings it, and focus moves to the first card of its row.
    @Test
    fun continueWatchingThatFailsSaysSoAndTryAgainBringsIt() {
        jellyscale.continueWatching = { answer(503, UNAVAILABLE) }
        openHome()
        compose.waitForFocus(PLAY_LEAD)
        compose.onNodeWithText("Couldn’t load Continue watching.").assertIsDisplayed()

        jellyscale.continueWatching = null
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("The Quiet Coast, ")
        compose.onNodeWithText("Couldn’t load Continue watching.").assertDoesNotExist()
        compose.onNodeWithText("Continue watching").assertIsDisplayed()
    }

    // Try again that brings a single title shows the Continue watching row too and focuses its first card.
    @Test
    fun tryAgainThatBringsOneTitleFocusesTheLead() {
        jellyscale.continueWatching = { answer(503, UNAVAILABLE) }
        openHome()
        compose.waitForFocus(PLAY_LEAD)

        jellyscale.continueWatching = { answer(200, ONLY_THE_EPISODE) }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("The Harbour, ")
    }

    // Try again keeps focus while it asks, and a press meanwhile asks nothing more; failing again, the message stays
    // and focus stays on Try again.
    @Test
    fun tryAgainThatFailsAgainKeepsFocusAndAsksOnceAPress() {
        jellyscale.continueWatching = { answer(503, UNAVAILABLE) }
        openHome()
        compose.waitForFocus(PLAY_LEAD)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")

        val answers = CountDownLatch(1)
        jellyscale.continueWatching = {
            answers.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(503, UNAVAILABLE)
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.continueWatchingAsks.size == 2 }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Try again")
        answers.countDown()

        compose.waitForIdle()
        compose.waitForFocus("Try again")
        compose.onNodeWithText("Couldn’t load Continue watching.").assertIsDisplayed()
        assertEquals(2, jellyscale.continueWatchingAsks.size)
    }

    // Where Continue watching didn't load, Try again stands between the lead and the rows: Down from it reaches the
    // first card and Up from there returns to it; Right keeps it, Left reaches the rail, and Up the lead's Play.
    @Test
    fun tryAgainStandsBetweenTheLeadAndTheRows() {
        jellyscale.continueWatching = { answer(503, UNAVAILABLE) }
        openHome()
        compose.waitForFocus(PLAY_LEAD)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Quiet Coast, ")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Try again")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus(PLAY_LEAD)
    }

    // The film's page shows Resume in Play's place, focused, and plays from the place.
    @Test
    fun aTitleInContinueWatchingShowsResumeOnItsPage() {
        openHome()
        compose.waitForFocus(RESUME_FILM)
        // Right once lands on Start over; Right again reaches Details.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus(RESUME_FILM)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertFalse(jellyscale.plays.single().json.has("startMs"))
    }

    // Leaving the player asks for Continue watching again, after the playback has ended, so Home has the place the
    // viewer just left.
    @Test
    fun leavingThePlayerAsksForContinueWatchingAgainOnceThePlaybackEnds() {
        openHome()
        compose.waitForFocus(RESUME_FILM)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }
        compose.waitForIdle()

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { jellyscale.ends.size == 1 }
        val ended = jellyscale.requests.indexOfFirst { it.method == "DELETE" }
        compose.waitUntil(TIMEOUT) { jellyscale.requests.indexOfLast { it.path == CONTINUE_WATCHING } > ended }

        compose.waitForFocus(RESUME_FILM)
    }

    private fun openHome() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_CENTER)
    }
}
