package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSubtitles.FILM_ID
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.TITLE_WITHOUT_SIGNS
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val OFF_ROW = 0
private const val FRENCH_ROW = 4

private const val SHOW_ID = "0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11"

// An episode of The Harbour part-way through, whose card doesn't say which show it is of to the player.
private const val ONLY_THE_EPISODE = """{"entries":[{"episode":{"id":"9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12",""" +
    """"lastNumber":null,"name":null,"number":4,"ready":true,"seasonName":null,"seasonNumber":2,""" +
    """"seasonSpecials":false,"showName":"The Harbour"},"lengthMs":null,"positionMs":0,"show":{"id":"$SHOW_ID",""" +
    """"name":"The Harbour","poster":null,"widePicture":null,"year":2012}}],"next":null}"""

// What the viewer picks in Subtitles and audio is kept on the server for the next play of the film or show.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class KeptChoiceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = emptyList()).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.delivery = "hls"
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun eachPickIsKeptForTheFilmWithTheOnesBefore() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.sound = ::streamWithSound
        compose.openAsTheAccount()
        viewer.playTheFilm()
        viewer.openSubtitles()

        viewer.chooseRow(FRENCH_ROW)
        waitUntilKept(FILM_ID, trackPicksOf(subtitles = FRENCH))
        waitForPlayer(2)
        viewer.chooseFrenchSound()
        waitUntilKept(FILM_ID, trackPicksOf(FRENCH_SOUND, FRENCH))
        waitForPlayer(3)
        compose.press(KEYCODE_DPAD_LEFT)
        viewer.chooseRow(OFF_ROW)
        waitUntilKept(FILM_ID, trackPicksOf(FRENCH_SOUND, off = true))
    }

    @Test
    fun anEpisodesPickIsKeptForItsShow() {
        jellyscale.continueWatching = { answer(200, ONLY_THE_EPISODE) }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Play episode 4, Season 2, episode 4")
        compose.press(KEYCODE_DPAD_CENTER)
        waitForPlayer(1)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Off")

        compose.press(KEYCODE_DPAD_CENTER)

        waitUntilKept(SHOW_ID, trackPicksOf(off = true))
    }

    private fun waitUntilKept(titleId: String, picks: String) =
        compose.waitUntil(TIMEOUT) { jellyscale.trackPicks[titleId] == picks }

    private fun waitForPlayer(count: Int) {
        compose.waitUntil(TIMEOUT) { players.size == count && players.last().media != null }
        compose.waitForIdle()
    }
}
