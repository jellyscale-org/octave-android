package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.playback.PictureLimit
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.QuietCoastSound.inStream
import dev.octave.tv.QuietCoastSound.unavailable
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import dev.octave.tv.settings.KeptSettings
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PLACE_MS = 40_000L

// The audio description converted in a stream, so choosing it plays in a new playback.
private val DESCRIBED_CONVERTED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${inStream(DESCRIBED)}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"aac","filmChannels":2}""",
)

// What the controls show while the film starts again from where it was, and until its new player knows its length.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class BarWhileRestartingTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound

    @Before
    fun open() {
        // Every player after the first learns the film's length only when told to.
        Players.make = { _, _ ->
            FakePlayer(audio = SOUNDS, lengthLater = players.isNotEmpty()).also { players += it }
        }
        ServerPlaying.clock = Clock { 1_000_000 }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = { TvSound(passedThrough = setOf("truehd", "aac"), plays = setOf("truehd", "aac")) }
        jellyscale.title = TITLE
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        // A film the limit holds as it is, so no start under it is refused.
        jellyscale.pictureSize = 1280 to 720
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo720) }
        app.signInToServer()
        compose.openAsTheAccount()
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.lastOrNull()?.media != null }
        players.last().position = PLACE_MS
        compose.mainClock.advanceTimeBy(1_000)
    }

    @After
    fun restore() {
        jellyscale.playWaitsFor?.countDown()
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        app.server.close()
    }

    @Test
    fun aPlayingFilmKeepsItsPlaceAndPauseOnTheBarUnderANewLimit() {
        val answer = chooseAnotherLimit()

        assertTheBarStands("Pause")
        startAgain(answer)
        assertTheBarStands("Pause")
    }

    @Test
    fun aPausedFilmKeepsItsPlaceAndPlayOnTheBarUnderANewLimit() {
        compose.press(KEYCODE_DPAD_CENTER)

        val answer = chooseAnotherLimit()

        assertTheBarStands("Play")
        startAgain(answer)
        assertTheBarStands("Play")
    }

    @Test
    fun theBarKeepsTheFilmsPlaceWhileAnotherSoundStarts() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(FRENCH_ROW, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.press(KEYCODE_BACK)

        assertTheBarStands("Pause")
    }

    @Test
    fun theBarStandsWhileAPlaybackEndedWhileAwayIsAskedForAgain() {
        compose.press(KEYCODE_DPAD_CENTER)

        val answer = comeBackToAnEndedPlayback()

        assertTheBarStands("Play")
        startAgain(answer, player = 3)
        assertTheBarStands("Play")
    }

    @Test
    fun aFilmOpenedNextDoesNotShowTheLastOnesLength() {
        repeat(2) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && players.last().media != null }

        compose.press(KEYCODE_DPAD_CENTER)

        val timeline = compose.onNode(hasContentDescription("Timeline")).fetchSemanticsNode()
        assertEquals(ProgressBarRangeInfo.Indeterminate, timeline.config[SemanticsProperties.ProgressBarRangeInfo])
        compose.onNode(hasText("Ends at", substring = true)).assertDoesNotExist()
    }

    // Put away, the server ends the playback; brought back, the next one is asked for and not yet answered. The old
    // link's player, made on the return, never learns a length.
    private fun comeBackToAnEndedPlayback(): CountDownLatch {
        val answer = CountDownLatch(1)
        jellyscale.report = { _ -> if (jellyscale.plays.size == 1) answer(410, PLAYBACK_ENDED) else empty(204) }
        jellyscale.playWaitsFor = answer
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 && players.size == 2 }
        compose.waitForIdle()
        return answer
    }

    // How it plays, its menu, the limit above the one in use, and Back to the bar while the server has yet to answer.
    private fun chooseAnotherLimit(): CountDownLatch {
        val answer = CountDownLatch(1)
        compose.press(KEYCODE_INFO)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        jellyscale.playWaitsFor = answer
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.press(KEYCODE_BACK)
        return answer
    }

    private fun startAgain(answer: CountDownLatch, player: Int = 2) {
        answer.countDown()
        compose.waitUntil(TIMEOUT) { players.size == player && players.last().media != null }
        compose.waitForIdle()
    }

    private fun assertTheBarStands(button: String) {
        val timeline = compose.onNode(hasContentDescription("Timeline")).fetchSemanticsNode()
        val place = timeline.config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals("the knob is at the viewer's place", PLACE_MS.toFloat(), place.current)
        assertEquals("the film's length", FILM_MS.toFloat(), place.range.endInclusive)
        compose.onNode(hasText("Ends at", substring = true)).assertExists()
        compose.onNode(hasText("−0:50")).assertExists()
        compose.onNode(hasContentDescription(button)).assertExists()
    }
}
