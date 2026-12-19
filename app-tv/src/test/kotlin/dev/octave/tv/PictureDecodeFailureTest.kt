package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.VideoCapability
import dev.octave.playback.Clock
import dev.octave.player.PlayerFailure
import dev.octave.tv.player.FailedPaths
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject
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

// The version the server's Play answers name.
private const val VERSION_ID = "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"

// How long the start's wait runs before the film is given up on.
private const val START_BOUND_MS = 16_000L

private val SOME_VIDEO = VideoCapability("h264", null, false, 60.0, 2160, 51, 3840, listOf("high"), listOf("sdr"))
private val OTHER_VIDEO = SOME_VIDEO.copy(codec = "hevc")

// What this TV tells the server it cannot play: a confirmed failure of the picture's decoder on a playback the server
// keeps is stated by every Play after it, Try again's and a quick restart's alike, until the same way of sending the
// picture plays, or what the TV's decoders and display report changes. A network failure, a decoder that is not the
// picture's and a film that never started say nothing of this TV's decoders.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PictureDecodeFailureTest {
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
    private val failedBefore = ServerPlaying.failed

    // What the TV's decoders report, as a test changes it, and a first frame that never comes, until a test says so.
    @Volatile private var video: List<VideoCapability>? = listOf(SOME_VIDEO)
    private var firstFrameLater = false

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = firstFrameLater).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file"), video = video) }
        ServerPlaying.failed = FailedPaths()
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.failed = failedBefore
        app.server.close()
    }

    @Test
    fun aConfirmedPictureDecoderFailureIsStatedByTryAgainsPlayForThatVersion() {
        playTheFilm()
        assertTrue(cannotPlayOf(0).isEmpty())

        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)

        val entry = cannotPlayOf(1).single()
        assertEquals(VERSION_ID, entry.getString("versionId"))
        assertTrue(entry.isNull("trackId"))
        assertFalse(entry.has("picture"))
    }

    @Test
    fun aNetworkFailureIsNotStated() {
        playTheFilm()

        failAndTryAgain(PlayerFailure.NETWORK)

        assertTrue(cannotPlayOf(1).isEmpty())
    }

    @Test
    fun aDecoderFailureThatIsNotThePicturesIsNotStated() {
        playTheFilm()

        failAndTryAgain(PlayerFailure.DECODER_FAILED)

        assertTrue(cannotPlayOf(1).isEmpty())
    }

    @Test
    fun aFilmThatNeverStartedIsNotStated() {
        firstFrameLater = true
        playTheFilm()
        compose.mainClock.advanceTimeBy(START_BOUND_MS)
        compose.waitForIdle()
        compose.waitForFocus("Try again")

        tryAgain()

        assertTrue(cannotPlayOf(1).isEmpty())
    }

    // The server answers the retry in a new way and then ends that playback: the quick restart states the entry too.
    @Test
    fun aRetryAndAQuickRestartStateTheFailedPathUntilItPlays() {
        jellyscale.pictureSent = { if (jellyscale.plays.size > 1) "re-encoded" else "as-it-is" }
        playTheFilm()
        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)

        endThePlaybackTheServerKeeps()

        assertEquals(3, jellyscale.plays.size)
        assertEquals(1, cannotPlayOf(1).size)
        assertEquals(1, cannotPlayOf(2).size)
    }

    // The same way of sending the picture plays on the next Play: the entry is forgotten, and a later Play states none.
    @Test
    fun aLaterPlayOfTheSameWayThatPlaysClearsTheEntry() {
        playTheFilm()
        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)

        endThePlaybackTheServerKeeps()

        assertEquals(3, jellyscale.plays.size)
        assertEquals(1, cannotPlayOf(1).size)
        assertTrue(cannotPlayOf(2).isEmpty())
    }

    @Test
    fun aConvertedPicturesFailureIsNamedWhereIdentityPublishesThePictureField() {
        jellyscale.pictureSent = { "re-encoded" }
        jellyscale.takesPicturePick = true
        playTheFilm()

        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)

        val entry = cannotPlayOf(1).single()
        assertEquals(VERSION_ID, entry.getString("versionId"))
        assertEquals("re-encoded", entry.getString("picture"))
    }

    // An entry with no picture field would say the film's own picture failed, which it did not.
    @Test
    fun aConvertedPicturesFailureIsNotStatedWhereIdentityDoesNotPublishThePictureField() {
        jellyscale.pictureSent = { "re-encoded" }
        jellyscale.servesIdentity = true
        playTheFilm()

        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)

        assertTrue(cannotPlayOf(1).isEmpty())
    }

    @Test
    fun aChangeOfWhatTheDecodersAndDisplayReportForgetsTheEntry() {
        jellyscale.pictureSent = { if (jellyscale.plays.size > 1) "re-encoded" else "as-it-is" }
        playTheFilm()
        failAndTryAgain(PlayerFailure.PICTURE_DECODER_FAILED)
        assertEquals(1, cannotPlayOf(1).size)

        video = listOf(OTHER_VIDEO)
        failAndTryAgain(PlayerFailure.NETWORK)

        assertTrue(cannotPlayOf(2).isEmpty())
    }

    private fun failAndTryAgain(failure: PlayerFailure) {
        compose.runOnUiThread { player.fail(failure) }
        compose.waitForFocus("Try again")
        tryAgain()
    }

    private fun tryAgain() {
        val playsBefore = jellyscale.plays.size
        val playersBefore = players.size
        compose.press(KEYCODE_DPAD_CENTER)
        // The new player is the one on screen, which the film's next failure and place belong to.
        compose.waitUntil(TIMEOUT) {
            jellyscale.plays.size == playsBefore + 1 && players.size == playersBefore + 1 && player.media != null
        }
        compose.waitForIdle()
        reportsSent()
    }

    // The server ends the playback that plays: the next report is told so, and the app asks again from where it was.
    private fun endThePlaybackTheServerKeeps() {
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }
        compose.waitForIdle()
        reportsSent()
    }

    // The statement of the nth Play's list of what the TV cannot play.
    private fun cannotPlayOf(play: Int): List<JSONObject> {
        val list = jellyscale.plays[play].json.getJSONObject("device").optJSONArray("cannotPlay") ?: return emptyList()
        return (0 until list.length()).map { list.getJSONObject(it) }
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        reportsSent()
    }

    private fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        reportsSent()
    }

    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
