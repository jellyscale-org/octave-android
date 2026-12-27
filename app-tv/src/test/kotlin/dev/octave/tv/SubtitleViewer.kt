package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import dev.octave.tv.QuietCoastSubtitles.NOTES
import dev.octave.tv.QuietCoastSubtitles.ROWS
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertTrue

private const val STEP_MS = 500L
private const val ANSWERED_MS = 20L

// What a viewer does with the remote in the subtitle tests: play The Quiet Coast, open Subtitles and audio, choose
// rows, and let the film play on. `players` are the players made so far, the last one showing; `now` is the session's
// clock.
internal class SubtitleViewer(
    private val compose: AndroidComposeTestRule<*, MainActivity>,
    private val players: List<FakePlayer>,
    private val now: AtomicLong,
) {
    private val player get() = players.last()

    fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio, and Select opens it on Subtitles. The title's tracks are asked beside
    // Play, so the column waits for them.
    fun openSubtitles() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        waitForTracks()
    }

    // Spanish is a subtitle track only, so its row shows the server's list has come.
    fun waitForTracks() = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasContentDescription("Spanish", substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    // Moves focus to the row at `index` from wherever it is in the column, and chooses it.
    fun chooseRow(index: Int) {
        val focused = NOTES.fold(compose.focusedName()) { name, note -> name.removeSuffix(" $note") }
        val at = ROWS.map { row -> NOTES.fold(row) { name, note -> name.removeSuffix(" $note") } }.indexOf(focused)
        assertTrue(focused, at >= 0)
        val key = if (index > at) KEYCODE_DPAD_DOWN else KEYCODE_DPAD_UP
        repeat(kotlin.math.abs(index - at)) { compose.press(key) }
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // From the Subtitles column, Right to Audio, Down to French, and Select.
    fun chooseFrenchSound() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("French"))
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // The rows checked as showing in the Subtitles column, by name, without their notes.
    fun checked(): List<String> {
        val audioLeft = compose.onNode(hasText("Audio")).fetchSemanticsNode().boundsInRoot.left
        return compose.onAllNodes(isSelected()).fetchSemanticsNodes()
            .filter { it.boundsInRoot.right < audioLeft }
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
    }

    // The film plays on `ms`, and the next tick asks whether a report is due.
    fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        sent()
    }

    // The app's own clock passes `ms` while the server answers in real time.
    fun letPass(ms: Long) = repeat((ms / STEP_MS).toInt()) {
        compose.mainClock.advanceTimeBy(STEP_MS)
        compose.waitForIdle()
        Thread.sleep(ANSWERED_MS)
    }

    // Everything handed to the reporting thread has been sent.
    fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
