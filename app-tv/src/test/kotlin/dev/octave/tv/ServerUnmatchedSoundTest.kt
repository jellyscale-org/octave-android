package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.ENGLISH_ROW
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.FRENCH_ROW
import dev.octave.tv.QuietCoastSound.LEFT_ONE_OUT
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.QuietCoastSound.inStream
import dev.octave.tv.QuietCoastSound.unavailable
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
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

private const val FRAMES = 60
private const val STREAM_ONLY = """["hls"]"""
private const val FILE_OR_STREAM = """["file","hls"]"""
private const val CANNOT_PLAY = """{"action":"choose-another","reason":"device-cannot-play","service":"jellyscale"}"""

// The French sound converted in a stream, as a Play that takes only streams is answered.
private val FRENCH_STREAMED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${inStream(FRENCH)},${unavailable(DESCRIBED, "not-yet")}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"dts","filmChannels":6}""",
)

// The server's own choice in a stream: the default track.
private val ENGLISH_STREAMED = PlayedSound(
    "hls",
    "[${inStream(ENGLISH)},${unavailable(FRENCH, "not-yet")},${unavailable(DESCRIBED, "not-yet")}]",
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"truehd","filmChannels":8}""",
)

// Choosing a sound the file holds where the player's own tracks can't be matched to it: a new Play brings it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerUnmatchedSoundTest {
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
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "dts", "aac"), plays = setOf("truehd", "dts", "aac"))
        }
        jellyscale.title = TITLE
        jellyscale.sound = { asked -> if (asked.delivery == STREAM_ONLY) FRENCH_STREAMED else FILE }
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

    @Test
    fun aSoundThePlayerCantBeSwitchedToPlaysInAStreamFromTheSamePlace() {
        playTheFilm()

        pickFrench()
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        val asked = jellyscale.plays.last()
        assertEquals(FRENCH, asked.audioTrackId)
        assertEquals(STREAM_ONLY, asked.delivery)
        assertEquals(SERVER_PLACE_MS, asked.json.getLong("startMs"))
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
    }

    // The film plays on whatever the server says against a stream, and a later Play takes a file again.
    @Test
    fun aRefusedStreamLeavesTheFilmPlayingAndSaysSoOnTheRow() {
        jellyscale.play = { asked -> if (asked.delivery == STREAM_ONLY) answer(422, CANNOT_PLAY) else null }
        playTheFilm()

        pickFrench()
        compose.waitUntil(TIMEOUT) { shows("$FRENCH_ROW Not available right now") }

        assertEquals(2, jellyscale.plays.size)
        assertFalse(player.released)
        assertEquals(emptyList<String>(), checkedAudio())

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        assertEquals(FILE_OR_STREAM, jellyscale.plays.last().delivery)
    }

    // Frame by frame: the panel and the ring stay on the chosen row while the server takes its time, and after.
    @Test
    fun theRingStaysOnTheChosenRowWhileASlowStreamComes() {
        val frames = framesOfASlowPick()

        frames.assertFocusNeverMoves()
        assertTrue(frames.first().focus!!.startsWith(FRENCH_ROW))
        assertEquals(2, players.size)
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
    }

    @Test
    fun theRingStaysOnTheChosenRowWhileASlowStreamIsRefused() {
        jellyscale.play = { asked -> if (asked.delivery == STREAM_ONLY) answer(422, CANNOT_PLAY) else null }

        val frames = framesOfASlowPick()

        frames.assertFocusNeverMoves()
        assertTrue(frames.last().focus!!.startsWith("$FRENCH_ROW Not available right now"))
        assertEquals(1, players.size)
        assertFalse(player.released)
    }

    @Test
    fun aPlaybackTheServerEndedPlaysTheStreamedSoundAgain() {
        playTheFilm()
        pickFrench()
        compose.waitUntil(TIMEOUT) { players.size == 2 }

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 3 }

        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)
        assertEquals(STREAM_ONLY, jellyscale.plays.last().delivery)
    }

    @Test
    fun backDuringTheWaitClosesThePanelAndTheSoundStillComes() {
        playTheFilm()
        val answers = CountDownLatch(1)
        jellyscale.playWaitsFor = answers
        pickFrench()

        compose.press(KEYCODE_BACK)
        val waiting = compose.watch(FRAMES)
        answers.countDown()
        val answered = compose.watch(FRAMES)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        (waiting + answered).assertFocusNeverMoves()
        assertEquals(2, players.size)
        assertEquals(FRENCH, jellyscale.plays.last().audioTrackId)
        compose.onNode(hasContentDescription(FRENCH_ROW, substring = true)).assertDoesNotExist()
    }

    // The later pick is asked once the earlier one is answered, and is the one that stays.
    @Test
    fun aSecondPickDuringTheWaitIsTheSoundThatPlays() {
        jellyscale.sound = { asked ->
            when {
                asked.delivery != STREAM_ONLY -> FILE
                asked.audioTrackId == ENGLISH -> ENGLISH_STREAMED
                else -> FRENCH_STREAMED
            }
        }
        playTheFilm()
        val answers = CountDownLatch(1)
        jellyscale.playWaitsFor = answers
        pickFrench()

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        answers.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        assertEquals(listOf(null, FRENCH, ENGLISH), jellyscale.plays.map { it.audioTrackId })
        assertEquals(listOf("$ENGLISH_ROW Plays in 5.1"), checkedAudio())
    }

    // Picked while a stream played, the sound comes back in a file the player can't be switched in: it is asked for
    // once more, as a stream, even from a server that sends the file again.
    @Test
    fun aPickThePlayAnswersWithAFileItCantSwitchInIsAskedAsAStreamOnce() {
        jellyscale.sound = { asked -> if (asked.audioTrackId == null) ENGLISH_STREAMED else FILE }
        playTheFilm()

        pickFrench()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }
        compose.waitUntil(TIMEOUT) { players.size == 3 }
        compose.waitForIdle()
        sent()

        assertEquals(listOf(null, FRENCH, FRENCH), jellyscale.plays.map { it.audioTrackId })
        assertEquals(listOf(FILE_OR_STREAM, FILE_OR_STREAM, STREAM_ONLY), jellyscale.plays.map { it.delivery })
        assertEquals(emptyList<String>(), checkedAudio())
    }

    // As the Player library does, the new file lists its tracks after it has loaded: the stream asked for then plays.
    @Test
    fun aStreamAskedOnceTheNewFilesTracksArrivePlaysOn() {
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT, tracksLater = true).also { players += it } }
        jellyscale.sound = { asked -> if (asked.audioTrackId == null) ENGLISH_STREAMED else FILE }
        playTheFilm()
        pickFrench()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()

        compose.runOnUiThread { player.tracksArrive() }
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        assertTrue(player.state.playWhenReady)
        assertEquals(STREAM_ONLY, jellyscale.plays.last().delivery)
        assertEquals(SERVER_PLACE_MS, jellyscale.plays.last().json.getLong("startMs"))
    }

    // Looked at between the two restarts: a sound is checked only once it's known to play, and nothing says one
    // couldn't.
    @Test
    fun betweenTheTwoRestartsNoSoundIsCheckedAndNoneIsSaidToHaveFailed() {
        Players.make = { _, _ -> FakePlayer(audio = LEFT_ONE_OUT, tracksLater = true).also { players += it } }
        jellyscale.sound = { asked ->
            when {
                asked.delivery == STREAM_ONLY -> FRENCH_STREAMED
                asked.audioTrackId == null -> ENGLISH_STREAMED
                else -> FILE
            }
        }
        playTheFilm()
        pickFrench()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        assertNothingCheckedOrFailed()

        val answers = CountDownLatch(1)
        jellyscale.playWaitsFor = answers
        compose.runOnUiThread { player.tracksArrive() }
        compose.waitForIdle()
        assertNothingCheckedOrFailed()

        answers.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(listOf(FRENCH_ROW), checkedAudio())
    }

    // The profile asks for French and the answer names it: nobody picked, so the film isn't started again, no row is
    // checked, and it isn't said to lack French.
    @Test
    fun aSoundOnlyTheProfileNamedStartsNothingAgain() {
        jellyscale.keep(audio = "fra")
        jellyscale.namesAudio = { FRENCH }
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows(FRENCH_ROW) }
        sent()

        assertEquals("fra", jellyscale.plays.single().json.getString("preferredAudioLanguage"))
        assertEquals(null, jellyscale.plays.single().audioTrackId)
        assertEquals(1, players.size)
        assertEquals(emptyList<String>(), checkedAudio())
        compose.onNode(hasText("No French audio", substring = true)).assertDoesNotExist()
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
    }

    // Down shows the band on Subtitles and audio, Select opens it, Right reaches Audio, and French is its second row.
    private fun pickFrench() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows(FRENCH_ROW) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
    }

    // Every frame from the pick, first with the answer held, then with it given.
    private fun framesOfASlowPick(): List<ShownFrame> {
        playTheFilm()
        val answers = CountDownLatch(1)
        jellyscale.playWaitsFor = answers
        pickFrench()
        val waiting = compose.watch(FRAMES)
        answers.countDown()
        val answered = compose.watch(FRAMES)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        return waiting + answered
    }

    private fun endThePlayback() {
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        sent()
        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
    }

    private fun assertNothingCheckedOrFailed() {
        assertEquals(emptyList<String>(), checkedAudio())
        assertFalse(shows("Couldn't"))
        compose.onNode(hasText("Couldn't", substring = true)).assertDoesNotExist()
    }

    private fun shows(name: String) =
        compose.onAllNodes(hasContentDescription(name, substring = true)).fetchSemanticsNodes().isNotEmpty()

    // The names of the checked sound rows; the subtitle column checks Off.
    private fun checkedAudio(): List<String> = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        .filter { it.startsWith("English") || it.startsWith("French") }

    // Waits for the reporting thread to send what the app asked it to.
    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.waitForIdle()
    }
}
