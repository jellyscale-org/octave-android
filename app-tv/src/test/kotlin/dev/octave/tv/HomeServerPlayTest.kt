package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.player.Players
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

// What Home's lead asks a real server to play with one press from opening: the newest film from its start, or a
// show's first episode, since the server takes a film's or an episode's id, never a show's. The first release shows
// no Continue watching, so Home never asks for the viewer's places.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HomeServerPlayTest {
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

    // The Quiet Coast is the newest film: Play names its running time, from its page, and plays it from the start.
    @Test
    fun playOnAFilmLeadPlaysTheFilmFromItsStart() {
        openHome()
        compose.waitForFocus("Play, 1 hour 35 minutes, ends at ")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        val play = jellyscale.plays.single().json
        assertEquals(FILM_ID, play.getString("titleId"))
        assertEquals(0L, play.getLong("startMs"))
        assertNeverAskedForPlaces()
    }

    // With no films, The Harbour leads: Play names and plays its first episode, never the show.
    @Test
    fun playOnAShowLeadPlaysItsFirstEpisode() {
        jellyscale.films = NO_FILMS
        openHome()
        compose.waitForFocus("Play episode 1, Season 1, episode 1")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertEquals(EPISODE_ID, jellyscale.plays.single().json.getString("titleId"))
        assertNeverAskedForPlaces()
    }

    private fun openHome() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForAnAccountRow()
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun assertNeverAskedForPlaces() {
        assertTrue(jellyscale.requests.none { it.path == "/api/v1/continue-watching" })
    }
}
