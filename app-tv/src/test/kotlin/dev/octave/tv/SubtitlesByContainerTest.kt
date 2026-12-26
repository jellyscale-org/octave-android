package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.player.DeviceCapabilities
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.statementOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The film's page and Play both tell the server what this TV shows from inside each kind of file.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SubtitlesByContainerTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        val device = DeviceCapabilities(emptyList(), emptyList(), emptyList(), emptyList())
        ServerPlaying.device = { statementOf(device, FakeCodecs()) }
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // The server lists no such field in its identity, and is told all the same.
    @Test
    fun theFilmsPageAndPlayTellTheServerTheSubtitlesOfEachContainer() {
        jellyscale.servesIdentity = true
        compose.openAsTheAccount()
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && players.last().media != null }

        val asked = listOf(jellyscale.playabilityAsks.first(), jellyscale.plays.single())
        asked.map { it.json.getJSONObject("device").getJSONObject("file") }.forEach { file ->
            assertEquals("""["mov_text","dvd_subtitle"]""", file.getJSONObject("subtitlesByContainer").getJSONArray("mp4").toString())
            // The list for every container alike, which this one replaces.
            assertFalse(file.has("subtitles"))
        }
    }
}
