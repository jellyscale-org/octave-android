package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.FilmOpens
import dev.octave.tv.player.FilmStart
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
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

private const val FRAME_MS = 16L

// Past the opening's end, and far enough inside it that a report, due within a second, is sent before that end.
private const val OPENED_MS = 2_000L
private const val OPENING_MS = 500L

// Which starts open through the O when more than one player makes them: a playback the server replaces, Try again, and
// coming back. The film comes from a jellyscale on this computer; the Player library stands behind its interface, its
// first frame coming when the test says. Once the film is asked for, the screen moves only as the test moves it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ReplacedOpeningTest {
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

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = true).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // The server ends the playback before the film has opened, as when its first part takes long to make: the new one
    // opens through the O, and plays.
    @Test
    fun aPlaybackReplacedBeforeTheFilmOpensStillOpensThroughTheO() {
        askForTheFilm()

        replacePlayback()

        assertOpensThroughTheOAndPlays()
    }

    // The same while the O is already opening: it starts again with the new playback, never on a film that isn't there.
    @Test
    fun aPlaybackReplacedWhileTheOOpensOpensThroughItAgain() {
        askForTheFilm()
        showFirstFrame()
        move(OPENING_MS)

        replacePlayback()

        assertFalse(opensThroughTheO())
        assertOpensThroughTheOAndPlays()
    }

    // The report that finds the playback ended was sent while the film was held, and its replacement comes once the
    // film has opened: the viewer is watching, so the new one plays on, and no O opens again.
    @Test
    fun aReplacementThatComesAfterTheFilmOpenedPlaysOn() {
        askForTheFilm()
        showFirstFrame()
        val answerPlay = CountDownLatch(1)
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        jellyscale.playWaitsFor = answerPlay
        aReportIsDue()
        moveUntil { jellyscale.plays.size == 2 }
        move(OPENED_MS)
        assertTrue(player.state.isPlaying)

        jellyscale.report = null
        answerPlay.countDown()
        moveUntil { players.size == 2 && player.media != null }
        showFirstFrame()

        assertFalse(opensThroughTheO())
        move(FRAME_MS)
        assertTrue(player.state.isPlaying)
    }

    // The player stops with an error while the O opens, and the server had ended the playback: the new one opens
    // through the O. Nothing opens while the server judges.
    @Test
    fun aPlayerErrorWhileTheOOpensOpensTheNewPlaybackThroughIt() {
        askForTheFilm()
        showFirstFrame()
        move(OPENING_MS)
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        val answerPlay = CountDownLatch(1)
        jellyscale.playWaitsFor = answerPlay

        compose.runOnUiThread { player.fail() }
        moveUntil { jellyscale.plays.size == 2 }
        jellyscale.report = null
        move(OPENED_MS)
        assertFalse(isOpening())
        answerPlay.countDown()
        moveUntil { players.size == 2 && player.media != null }

        assertOpensThroughTheOAndPlays()
    }

    // Try again before the film has opened is a start, with no bar over it.
    @Test
    fun tryAgainBeforeTheFilmOpensStillOpensThroughTheO() {
        askForTheFilm()
        move(16_000)
        pressTryAgain()

        compose.onNode(hasText("The Quiet Coast")).assertDoesNotExist()
        assertOpensThroughTheOAndPlays()
    }

    // Try again on a film that stopped once it was playing is a start too, and the bar says where it picks up.
    @Test
    fun tryAgainOnAFilmThatStoppedOpensThroughTheO() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        failAt(SERVER_PLACE_MS + 60_000)
        pressTryAgain()

        assertOpensThroughTheOAndPlays()
        compose.onNode(hasText("Resumed at 46:12")).assertIsDisplayed()
    }

    // Where the film resumed stays on the bar until the bar hides, so that nothing on it moves while it shows.
    @Test
    fun whereItResumedStaysUntilTheBarHides() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS + 4_500)
        compose.onNode(hasText("The Quiet Coast")).assertIsDisplayed()
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()

        move(1_000)
        compose.onNode(hasText("The Quiet Coast")).assertDoesNotExist()

        press(KEYCODE_DPAD_UP)
        compose.onNode(hasText("The Quiet Coast")).assertIsDisplayed()
        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
    }

    // A film that stopped in its first second starts at 0:00 again, which is no place to have resumed at.
    @Test
    fun tryAgainAtTheVeryStartShowsNoBar() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        failAt(400)
        pressTryAgain()

        assertOpensThroughTheOAndPlays()
        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
    }

    // A second start that never shows a frame is given up on as a first is, though the film had begun to open before.
    @Test
    fun aReplacementThatNeverStartsSaysSo() {
        askForTheFilm()
        showFirstFrame()
        move(OPENING_MS)
        replacePlayback()

        move(16_500)

        assertEquals("Try again", compose.focusedName())
    }

    // Put away before it opened, the film comes back paused; Play plays it from there with no O, and one the server
    // replaces then plays with none either.
    @Test
    fun aFilmBroughtBackPlaysFromThereWithNoO() {
        askForTheFilm()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        moveUntil { players.size == 2 && player.media != null }
        press(KEYCODE_MEDIA_PLAY)
        assertTrue(player.state.playWhenReady)
        showFirstFrame()
        assertFalse(opensThroughTheO())
        assertTrue(player.state.isPlaying)

        replacePlayback()
        showFirstFrame()
        assertFalse(opensThroughTheO())
        assertTrue(player.state.isPlaying)
    }

    // Coming back is no start: the paused film's bar says nothing of where the film resumed earlier, however soon after
    // that Octave was put away.
    @Test
    fun aFilmBroughtBackDoesNotSayWhereItResumed() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS + 1_000)
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        moveUntil { players.size == 2 && player.media != null }

        compose.onNode(hasText("The Quiet Coast")).assertIsDisplayed()
        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
    }

    // A film the viewer paused while it was held stays paused in the playback that replaces it.
    @Test
    fun aFilmPausedBeforeItOpensStaysPausedWhenReplaced() {
        askForTheFilm()
        press(KEYCODE_DPAD_CENTER)

        replacePlayback()
        showFirstFrame()
        move(OPENED_MS)

        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // The new player holds its first frame until the O has opened, then plays.
    private fun assertOpensThroughTheOAndPlays() {
        move(500)
        assertFalse(player.state.playWhenReady)
        showFirstFrame()
        assertTrue(opensThroughTheO())
        move(1_500)
        assertTrue(opensThroughTheO())
        assertFalse(player.state.playWhenReady)
        move(500)
        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
    }

    private fun askForTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        moveUntil { players.isNotEmpty() && player.media != null }
    }

    // The next report hears that the server ended the playback, and a new one opens. The server answers between frames,
    // so that how fast this computer is never decides how far the opening has come.
    private fun replacePlayback() {
        val before = players.size
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        aReportIsDue()
        moveUntil(betweenFrames = ::reportsSent) { players.size == before + 1 && player.media != null }
        jellyscale.report = null
    }

    private fun failAt(positionMs: Long) = compose.runOnUiThread {
        player.position = positionMs
        player.fail()
    }

    private fun aReportIsDue() {
        reportsSent()
        now.addAndGet(10_000)
    }

    private fun pressTryAgain() {
        moveUntil { compose.onAllNodes(hasText("Try again")).fetchSemanticsNodes().isNotEmpty() }
        moveUntil { compose.focusedName() == "Try again" }
        val before = players.size
        press(KEYCODE_DPAD_CENTER)
        moveUntil { players.size == before + 1 && player.media != null }
    }

    private fun showFirstFrame() {
        compose.runOnUiThread { player.showFirstFrame() }
        move(2 * FRAME_MS)
    }

    private fun press(key: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        move(2 * FRAME_MS)
    }

    private fun opensThroughTheO() =
        compose.onAllNodes(SemanticsMatcher.expectValue(FilmOpens, FilmStart.OpensThroughTheO)).fetchSemanticsNodes().isNotEmpty()

    private fun isOpening() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(FilmOpens)).fetchSemanticsNodes().isNotEmpty()

    // Frames pass, and what they asked of the player reaches its state.
    private fun move(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    // Frames pass while the server, on its own threads, gets to what the test waits for.
    private fun moveUntil(betweenFrames: () -> Unit = { Thread.sleep(5) }, condition: () -> Boolean) {
        val giveUpAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)
        while (!condition()) {
            assertTrue("it never came", System.nanoTime() < giveUpAt)
            move(FRAME_MS)
            betweenFrames()
        }
        move(2 * FRAME_MS)
    }

    // Everything handed to the reporting thread so far has been sent.
    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
