package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSound.ENGLISH_ROW
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FILM_ID
import dev.octave.tv.QuietCoastSound.LEFT_ONE_OUT
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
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

private const val AUDIO_NOT_LOADED = "Couldn’t load the audio tracks."
private const val TRY_AGAIN_AUDIO = "Try again: load the audio tracks"
private const val NEITHER_LOADED = "Couldn’t load subtitles and audio."
private const val TRY_AGAIN_BOTH = "Try again: load subtitles and audio"
private const val UNAVAILABLE = "Not available right now"

// The connection drops before the title's answer.
private fun dropped(): MockResponse = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

// The title's tracks didn't load into Subtitles and audio: what it says, where focus goes, and Try again, while the
// film plays on. The Player library stands behind its interface, with the file's sounds.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class TracksNotLoadedTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac"))
        }
        jellyscale.title = TITLE
        jellyscale.sound = { FILE }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        app.server.close()
    }

    // Subtitles and audio both didn't load from the same answer: one message for both, announced as a status, with
    // one Try again, which takes focus as the panel opens; no row of the player's own tracks is under it, Left and
    // Right keep it there, and Back closes the panel on the bar's Subtitles and audio.
    @Test
    fun subtitlesAndAudioThatDidntLoadShareOneMessage() {
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { answer(500, "") } })
        openTracks()
        compose.waitUntil(TIMEOUT) { shows(NEITHER_LOADED) }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == TRY_AGAIN_BOTH }
        compose.onNode(announced(NEITHER_LOADED)).assertExists()
        assertFalse(shows(AUDIO_NOT_LOADED))
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(TRY_AGAIN_BOTH, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(TRY_AGAIN_BOTH, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(TRY_AGAIN_BOTH, compose.focusedName())

        compose.press(KEYCODE_BACK)
        assertEquals("Subtitles and audio", compose.focusedName())
        assertTrue(player.state.playWhenReady)
    }

    // Try again from the one message: one that fails keeps focus on it, and one that loads shows both columns, with
    // focus on the subtitles in use and the track playing checked.
    @Test
    fun tryAgainFromTheOneMessage() {
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { answer(500, "") } })
        openTracks()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == TRY_AGAIN_BOTH }

        tryAgainAndWait()
        assertEquals(TRY_AGAIN_BOTH, compose.focusedName())
        assertTrue(shows(NEITHER_LOADED))

        jellyscale.titleAnswer = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { !shows(NEITHER_LOADED) }
        compose.waitForIdle()
        assertEquals("Off", compose.focusedName())
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertPlaysOn()
    }

    // Try again on the audio alone that then fails for subtitles and audio together: focus moves with Try again to
    // the one message.
    @Test
    fun focusFollowsTryAgainFromAudioToTheOneMessage() {
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm()
        openTracks()
        compose.waitUntil(TIMEOUT) { shows(AUDIO_NOT_LOADED) }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())

        jellyscale.titleAnswer = { answer(500, "") }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows(NEITHER_LOADED) }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == TRY_AGAIN_BOTH }
        assertPlaysOn()
    }

    // Try again from the one message that loads tracks whose audio can't be matched: focus goes to the subtitles in
    // use, and Audio keeps its own Try again.
    @Test
    fun focusStaysInThePanelFromTheOneMessageToAudioAlone() {
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { answer(500, "") } })
        openTracks()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == TRY_AGAIN_BOTH }

        jellyscale.titleAnswer = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows(AUDIO_NOT_LOADED) }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Off" }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())
        assertPlaysOn()
    }

    // A title request the connection drops before it answers: the one message, then the rows once Try again gets an
    // answer.
    @Test
    fun aTitleRequestWithNoAnswerOffersTryAgain() {
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { dropped() } })
        openTracks()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == TRY_AGAIN_BOTH }

        jellyscale.titleAnswer = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { !shows(NEITHER_LOADED) }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(ENGLISH_ROW, compose.focusedName())
        assertPlaysOn()
    }

    // The tracks don't wait for identity: the server's rows show while it fails.
    @Test
    fun identityThatFailsLeavesTheTracksToLoad() {
        playTheFilm(beforePlay = { jellyscale.identityAnswer = { answer(503, "") } })
        openTracks()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == ENGLISH_ROW }
        assertFalse(shows(AUDIO_NOT_LOADED))
        assertPlaysOn()
    }

    // The title's tracks came, but the player left one of the file's out, so none of its own can be matched to the
    // server's and the Play answer names none: Audio says its tracks didn't load, never a list that can't be chosen,
    // and Subtitles is as it was. Try again that matches nothing keeps focus on it; once the player's tracks match,
    // the rows show with focus on the track playing.
    @Test
    fun audioTracksThatCantBeMatchedOfferTryAgain() {
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        playTheFilm()
        openTracks()
        compose.waitUntil(TIMEOUT) { shows(AUDIO_NOT_LOADED) }
        assertEquals("Off", compose.focusedName())
        assertFalse(shows(UNAVAILABLE))
        compose.onNode(announced(AUDIO_NOT_LOADED)).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())

        tryAgainAndWait()
        assertEquals(TRY_AGAIN_AUDIO, compose.focusedName())
        assertTrue(shows(AUDIO_NOT_LOADED))

        compose.runOnUiThread { player.publish(player.state.copy(audioTracks = SOUNDS)) }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == ENGLISH_ROW }
        assertEquals(listOf(ENGLISH_ROW), checkedAudio())
        assertFalse(shows(AUDIO_NOT_LOADED))
        assertTrue(player.audioChoices.isEmpty())
        assertPlaysOn()
    }

    // `beforePlay` sets up the server once the title's page has loaded.
    private fun playTheFilm(beforePlay: () -> Unit = {}) {
        compose.openTheLead()
        compose.waitForPagePlay()
        beforePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio; Select opens it.
    private fun openTracks() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // Select on Try again, waiting until it has asked again and its answer has shown.
    private fun tryAgainAndWait() {
        val asked = titleRequests()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { titleRequests() > asked }
        compose.waitForIdle()
    }

    private fun assertPlaysOn() {
        assertEquals(1, players.size)
        assertFalse(player.released)
        assertTrue(player.state.playWhenReady)
        assertEquals(1, jellyscale.plays.size)
    }

    private fun announced(words: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite).and(hasText(words))

    private fun shows(words: String): Boolean =
        compose.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun titleRequests(): Int = jellyscale.requests.count { it.path == "/api/v1/titles/$FILM_ID" }

    // The rows of Audio checked as playing, by what a screen reader says of them.
    private fun checkedAudio(): List<String> = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        .filter { it.startsWith("English") || it.startsWith("French") }

    // Everything handed to the reporting thread has been sent.
    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
