package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.player.Players
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOW_ID = "0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11"
private const val EPISODE_ID = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"

// What Home asks a real server to play: a Continue watching card is one of a show's episodes, and the server takes the
// episode's id, never the show's, or it refuses the Play as an invalid request.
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

    // The episode's season and number are known, so Home shows its line under the show's name.
    @Test
    fun resumeOnAContinueWatchingEpisodeStartsThatEpisodeNotItsShow() {
        openHome(continueWatching(number = 4))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertEquals(EPISODE_ID, jellyscale.plays.single().json.getString("titleId"))
    }

    // The episode's number is unknown, so Home shows the show itself: Select still plays that episode, not the show.
    @Test
    fun selectOnAShowsContinueWatchingCardStartsItsEpisode() {
        openHome(continueWatching(number = null))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertEquals(EPISODE_ID, jellyscale.plays.single().json.getString("titleId"))
    }

    private fun openHome(continues: String) {
        jellyscale.continues = continues
        compose.openSignedIn(app.signIn, FIRST_CODE)
        compose.waitForFocus("Resume")
    }
}

// Continue watching's one entry: The Harbour at an episode, 20 minutes into 50, so its card carries a place.
private fun continueWatching(number: Int?): String = """
    {"entries":[{"episode":{"id":"$EPISODE_ID","lastNumber":null,"name":null,"number":$number,"ready":true,
    "seasonName":null,"seasonNumber":2,"seasonSpecials":false,"showName":"The Harbour"},
    "lengthMs":3000000,"positionMs":1200000,
    "show":{"id":"$SHOW_ID","name":"The Harbour","poster":null,"widePicture":null,"year":2012}}],"next":null}
""".trimIndent()
