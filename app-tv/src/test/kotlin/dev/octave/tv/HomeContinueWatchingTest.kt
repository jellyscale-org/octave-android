package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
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

    // Home leads with the newest title in Continue watching, its row first under the lead with the rest of it.
    @Test
    fun homeLeadsWithResumeOnTheNewestTitleAndShowsTheRestInItsRow() {
        openHome()
        compose.waitForFocus(RESUME_FILM)

        compose.onNodeWithText("Continue watching").assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Harbour, no picture, 2012")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus(RESUME_FILM)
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

    // An episode the server gives no length for: Resume names it by its number with no time left, and plays the
    // episode, never the show.
    @Test
    fun resumeOnAnEpisodeWithNoLengthNamesItAndPlaysTheEpisode() {
        jellyscale.continueWatching = { answer(200, ONLY_THE_EPISODE) }
        openHome()
        compose.waitForFocus("Resume episode 4, Season 2, episode 4")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        val play = jellyscale.plays.single().json
        assertEquals(EPISODE_ID, play.getString("titleId"))
        assertFalse(play.has("startMs"))
    }

    // Continue watching that didn't load leaves Home as it is without it, saying so under the lead; Try again, a
    // press Down, brings it.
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

        compose.waitForFocus(RESUME_FILM)
        compose.onNodeWithText("Couldn’t load Continue watching.").assertDoesNotExist()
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
        compose.waitForFocus("The Harbour, ")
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
        compose.waitUntil(TIMEOUT) { jellyscale.requests.last().path == CONTINUE_WATCHING }

        val ended = jellyscale.requests.indexOfFirst { it.method == "DELETE" }
        val askedAgain = jellyscale.requests.indexOfLast { it.path == CONTINUE_WATCHING }
        assertTrue(ended < askedAgain)
        compose.waitForFocus(RESUME_FILM)
    }

    private fun openHome() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForAnAccountRow()
        compose.press(KEYCODE_DPAD_CENTER)
    }
}
