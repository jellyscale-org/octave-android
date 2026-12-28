package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.ROWS
import dev.octave.tv.QuietCoastSubtitles.TITLE_WITHOUT_SIGNS
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The text copy of the Japanese pictures, as a server that no longer marks a track as derived lists it.
private val TEXT_COPY = track("sub.ja-text", "jpn", "webvtt")
    .replace(""""forced"""", """"derivedFrom":"$JAPANESE_PICTURES","forced"""")

private val TITLE_WITH_COPY = TITLE_WITHOUT_SIGNS.replace(""""tracks":[""", """"tracks":[$TEXT_COPY,""")

// A server with the simpler contract: its identity lists no optional fields, a Play answer doesn't say how the
// container is sent, and a converted copy of a track is known by the track it was made from.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SimplerContractTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = listOf(audio("0", "en", selected = true, fileId = "1"))).also { players += it } }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.simpler = true
        jellyscale.servesIdentity = true
        jellyscale.title = TITLE_WITH_COPY
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun aFilmSentAsItIsPlaysSaysSoAndTakesASubtitlePick() {
        playTheFilm()

        openHowItPlays()
        compose.waitUntil(TIMEOUT) { shows("Picture plays as it is.") }
        compose.press(KEYCODE_BACK)

        openTracksFromHowItPlays()
        repeat(ROWS.size) { if (compose.focusedName() != "French") compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        assertEquals(FRENCH, jellyscale.plays[1].subtitleTrackId)
    }

    @Test
    fun aConvertedFilmSaysItIsRepackagedNamesTheTextCopyAndTakesAnAudioPick() {
        jellyscale.sound = ::streamWithSound
        playTheFilm()

        openHowItPlays()
        compose.waitUntil(TIMEOUT) { shows("Repackaged for this TV. Picture and sound play as they are.") }
        compose.onNode(hasText("A text copy is in the list.", substring = true)).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows("Container repackaged") }
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)

        openTracksFromHowItPlays()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("English, AAC", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        assertNull(jellyscale.plays[0].audioTrackId)
        assertEquals(FRENCH_SOUND, jellyscale.plays[1].audioTrackId)
    }

    // Play needn't wait to be told what it takes, so the title's tracks may come before its answer.
    @Test
    fun theTracksThatComeBeforePlayAnswersAreListedOnceItDoes() {
        val answerPlay = CountDownLatch(1)
        jellyscale.playWaitsFor = answerPlay
        jellyscale.sound = ::streamWithSound
        compose.openTheLead()
        compose.waitForPagePlay()
        val asked = titleRequests()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { titleRequests() > asked }
        compose.waitForIdle()

        answerPlay.countDown()
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "English, AAC" }
    }

    private fun titleRequests(): Int = jellyscale.requests.count { it.path.startsWith("/api/v1/titles/") }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
    }

    // Down shows the band on Subtitles and audio; How it plays is beside it.
    private fun openHowItPlays() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // Back from How it plays leaves focus on its button, with Subtitles and audio to its left.
    private fun openTracksFromHowItPlays() {
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun shows(words: String): Boolean = compose.onAllNodes(hasText(words)).fetchSemanticsNodes().isNotEmpty()
}
