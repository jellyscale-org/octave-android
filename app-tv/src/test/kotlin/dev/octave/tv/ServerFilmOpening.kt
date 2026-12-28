package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule

internal const val FRAME_MS = 16L

// Past the opening's end, and far enough inside it that a report, due within a second, is sent before that end.
internal const val OPENED_MS = 2_000L
internal const val OPENING_MS = 500L

// A film from a jellyscale on this computer, watched as it opens. The Player library stands behind its interface, its
// first frame coming when the test says. Once the film is asked for, the screen moves only as the test moves it.
abstract class ServerFilmOpening {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    internal val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    internal val jellyscale get() = app.jellyscale
    internal val players = mutableListOf<FakePlayer>()
    internal val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val showsHdrBefore = Players.showsHdr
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
        Players.showsHdr = showsHdrBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // The new player holds its first frame until the O has opened, then plays.
    protected fun assertOpensThroughTheOAndPlays() {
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

    protected fun askForTheFilm() {
        compose.openTheLead()
        startFromThePage()
    }

    // Play on the title's page that is open or opening.
    protected fun startFromThePage() {
        val before = players.size
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        moveUntil { players.size > before && player.media != null }
    }

    // The next report hears that the server ended the playback, and a new one opens. The server answers between frames,
    // so that how fast this computer is never decides how far the opening has come.
    protected fun replacePlayback() {
        val before = players.size
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        aReportIsDue()
        moveUntil(betweenFrames = ::reportsSent) { players.size == before + 1 && player.media != null }
        jellyscale.report = null
    }

    protected fun failAt(positionMs: Long) = compose.runOnUiThread {
        player.position = positionMs
        player.fail()
    }

    protected fun aReportIsDue() {
        reportsSent()
        now.addAndGet(10_000)
    }

    protected fun waitForTryAgain() {
        moveUntil { compose.onAllNodes(hasText("Try again")).fetchSemanticsNodes().isNotEmpty() }
        moveUntil { compose.focusedName() == "Try again" }
    }

    protected fun pressTryAgain() {
        waitForTryAgain()
        val before = players.size
        press(KEYCODE_DPAD_CENTER)
        moveUntil { players.size == before + 1 && player.media != null }
    }

    protected fun showFirstFrame() {
        compose.runOnUiThread { player.showFirstFrame() }
        move(2 * FRAME_MS)
    }

    protected fun press(key: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        move(2 * FRAME_MS)
    }

    protected fun opensThroughTheO() =
        compose.onAllNodes(SemanticsMatcher.expectValue(FilmOpens, FilmStart.OpensThroughTheO)).fetchSemanticsNodes().isNotEmpty()

    protected fun isOpening() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(FilmOpens)).fetchSemanticsNodes().isNotEmpty()

    // Frames pass, and what they asked of the player reaches its state.
    protected fun move(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    // Frames pass while the server, on its own threads, gets to what the test waits for.
    protected fun moveUntil(betweenFrames: () -> Unit = { Thread.sleep(5) }, condition: () -> Boolean) {
        val giveUpAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)
        while (!condition()) {
            assertTrue("it never came", System.nanoTime() < giveUpAt)
            move(FRAME_MS)
            betweenFrames()
        }
        move(2 * FRAME_MS)
    }

    // Everything handed to the reporting thread so far has been sent.
    protected fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
