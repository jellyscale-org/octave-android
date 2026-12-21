package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.ENGLISH_ROW
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockResponse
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

private const val ENDS_SOON = "Jellyscale-Ends-Soon"
private const val ENDS_SOON_TITLE = "This may stop soon"
private const val DESCRIBED_ROW = "English, audio description, AAC"
private const val SIX_SECONDS = 6_000L

private val FRENCH_FELL_BACK = "Couldn’t play $FRENCH_ROW on this TV. Playing $ENGLISH_ROW."
private val DESCRIBED_FELL_BACK = "Couldn’t play $DESCRIBED_ROW on this TV. Playing $ENGLISH_ROW."

// All three sound tracks in the file, each played by the player itself.
private val ALL_IN_FILE = PlayedSound("file", "[${inFile(ENGLISH, 0)},${inFile(FRENCH, 1)},${inFile(DESCRIBED, 2)}]")

private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

// A sound switched to in the file that can't play on this TV: the film plays on with the track before it, and a short
// notice over the picture says so for a few seconds, without taking focus or pausing anything.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class AudioFallbackNoticeTest {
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
        Players.make = { _, _ -> FakePlayer(audio = SOUNDS.map { it.copy(supported = true) }).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac"))
        }
        jellyscale.takesAudioPick = true
        jellyscale.title = TITLE
        jellyscale.sound = { ALL_IN_FILE }
        jellyscale.namesAudio = { ENGLISH }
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

    // The notice names the track and the one that plays on, is announced once and politely, leaves the film playing and
    // the keys where they were, and is gone six seconds after it came.
    @Test
    fun aFailedSwitchSaysWhatPlaysInsteadForSixSeconds() {
        playTheFilm()
        openAudio()
        pickNextRow()

        failSound()

        compose.onNode(hasText(FRENCH_FELL_BACK)).assertIsDisplayed()
        assertPolite(FRENCH_FELL_BACK)
        assertTrue(player.state.playWhenReady)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(ENGLISH_ROW, compose.focusedName())

        compose.mainClock.advanceTimeBy(SIX_SECONDS - 100)
        compose.onNode(hasText(FRENCH_FELL_BACK)).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(200)
        compose.waitForIdle()
        assertFalse(compose.hasWords(FRENCH_FELL_BACK))
    }

    // A second failed switch inside the window takes the place of the first, and its six seconds start again.
    @Test
    fun aSecondFailedSwitchReplacesItAndStartsTheSixSecondsAgain() {
        playTheFilm()
        openAudio()
        pickNextRow()
        failSound()
        compose.mainClock.advanceTimeBy(4_000)

        pickNextRow()
        failSound()

        assertFalse(compose.hasWords(FRENCH_FELL_BACK))
        compose.onNode(hasText(DESCRIBED_FELL_BACK)).assertIsDisplayed()
        assertPolite(DESCRIBED_FELL_BACK)

        compose.mainClock.advanceTimeBy(4_000)
        compose.onNode(hasText(DESCRIBED_FELL_BACK)).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_100)
        compose.waitForIdle()
        assertFalse(compose.hasWords(DESCRIBED_FELL_BACK))
    }

    // A switch that went back for a reason that isn't its sound names no track, and one that worked says nothing.
    @Test
    fun aSwitchThatNamesNoFailedTrackOrWorksShowsNothing() {
        playTheFilm()
        openAudio()
        pickNextRow()

        compose.runOnUiThread { player.switchUndone(backTo = "0") }
        compose.waitForIdle()
        assertFalse(fellBackShown())

        pickNextRow()
        compose.waitForIdle()
        assertFalse(fellBackShown())
    }

    // The warning that the film may stop soon outranks it: with that up, the track notice doesn't show, and when the
    // warning arrives while it shows, the warning replaces it, and it doesn't return when the warning clears.
    @Test
    fun theEndsSoonWarningTakesTheCornerAndTheTrackNoticeDoesNotComeBack() {
        playTheFilm()
        openAudio()
        pickNextRow()

        failSound()
        compose.onNode(hasText(FRENCH_FELL_BACK)).assertIsDisplayed()
        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)

        compose.onNode(hasText(ENDS_SOON_TITLE)).assertIsDisplayed()
        assertFalse(compose.hasWords(FRENCH_FELL_BACK))

        answerWith(null)
        moveOn(10_000)
        assertFalse(compose.hasWords(ENDS_SOON_TITLE))
        assertFalse(compose.hasWords(FRENCH_FELL_BACK))

        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        pickNextRow()
        failSound()
        compose.onNode(hasText(ENDS_SOON_TITLE)).assertIsDisplayed()
        assertFalse(compose.hasWords(DESCRIBED_FELL_BACK))

        answerWith(null)
        moveOn(10_000)
        assertFalse(compose.hasWords(DESCRIBED_FELL_BACK))
    }

    // Leaving the film and playing it again starts without the notice.
    @Test
    fun aNewFilmStartsWithoutIt() {
        playTheFilm()
        openAudio()
        pickNextRow()
        failSound()
        compose.onNode(hasText(FRENCH_FELL_BACK)).assertIsDisplayed()

        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()

        assertFalse(compose.hasWords(FRENCH_FELL_BACK))
    }

    // Down moves to the next row of the open Audio column, Select picks it.
    private fun pickNextRow() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun fellBackShown() = compose.onAllNodes(hasText("Playing $ENGLISH_ROW", substring = true)).fetchSemanticsNodes().isNotEmpty()

    // The player says the sound it switched to couldn't play, and goes back to the English one.
    private fun failSound() {
        compose.runOnUiThread { player.soundFailed(backTo = "0") }
        compose.waitForIdle()
        sent()
    }

    private fun answerWith(value: String?) {
        jellyscale.report = {
            val response = MockResponse.Builder().code(204)
            if (value != null) response.addHeader(ENDS_SOON, value)
            response.build()
        }
    }

    // One polite live region holds the whole line as a single node, so it is spoken once.
    private fun assertPolite(line: String) {
        val polite = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        polite.assertCountEquals(1)
        val spoken = polite[0].fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf(line), spoken)
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio, Select opens it on Subtitles, Right reaches Audio.
    private fun openAudio() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    private fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        sent()
        compose.waitForIdle()
    }

    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}

private const val ENDS_SOON_HEADER = "conversion-stopped"
