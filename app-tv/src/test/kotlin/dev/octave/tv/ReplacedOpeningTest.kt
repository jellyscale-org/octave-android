package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Which starts open through the O when more than one player makes them: a playback the server replaces, and Try again.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ReplacedOpeningTest : ServerFilmOpening() {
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

    // The marker of a held Right means nothing to the player that takes over mid-hold: it plays on from its own place,
    // and the key still down moves nothing and seeks nowhere.
    @Test
    fun aPlaybackReplacedWhileRightIsHeldSeeksNowhere() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        compose.runOnUiThread { player.lengthArrives() }
        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        held.keep(1_000)
        assertFalse(player.state.playWhenReady)

        replacePlayback()
        showFirstFrame()
        compose.runOnUiThread { player.lengthArrives() }
        held.keep(1_000)
        held.release()

        assertEquals(listOf(0, 0), players.map { it.seeks })
        move(OPENED_MS)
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

    // A panel puts the bar away too.
    @Test
    fun whereItResumedStaysAwayOnceAPanelHasOpened() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS + 100)
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()

        press(KEYCODE_INFO)
        press(KEYCODE_BACK)

        compose.onNode(hasText("The Quiet Coast")).assertIsDisplayed()
        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
    }

    // Seen on a bar brought up while the film opens, and put away again, it isn't said a second time as the film starts.
    @Test
    fun whereItResumedStaysAwayOnceTheBarHidesWhileTheFilmOpens() {
        askForTheFilm()
        press(KEYCODE_DPAD_UP)
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()
        press(KEYCODE_BACK)

        showFirstFrame()
        move(OPENED_MS + 100)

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
}
