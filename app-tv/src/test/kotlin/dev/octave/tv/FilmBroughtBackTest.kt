package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.Lifecycle
import dev.octave.tv.QuietCoastSound.DESCRIBED
import dev.octave.tv.QuietCoastSound.ENGLISH
import dev.octave.tv.QuietCoastSound.FILE
import dev.octave.tv.QuietCoastSound.FRENCH
import dev.octave.tv.QuietCoastSound.SOUNDS
import dev.octave.tv.QuietCoastSound.TITLE
import dev.octave.tv.QuietCoastSound.inStream
import dev.octave.tv.QuietCoastSound.unavailable
import dev.octave.tv.player.Players
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The server can't play the film now, and offers Try again.
private const val UNAVAILABLE_NOW = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

private const val DESCRIBED_ROW = "English, audio description, AAC"

// The audio description, which only a new playback brings, converted in a stream.
private val DESCRIBED_CONVERTED = PlayedSound(
    "hls",
    "[${unavailable(ENGLISH, "not-yet")},${unavailable(FRENCH, "not-yet")},${inStream(DESCRIBED)}]",
)

// Octave put away and brought back, or rebuilt by Android: the film waits paused, and Play plays it from there. What
// starts it after that is a start of its own, or plays on, as in a film never put away.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class FilmBroughtBackTest : ServerFilmOpening() {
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

    // Rebuilt by Android, the film keeps its place but not its length: the bar draws no dot until the new player knows
    // the length, and then draws it at the place.
    @Test
    fun aRebuiltScreenDrawsNoDotUntilItCanDrawItAtThePlace() {
        Players.make = { _, _ ->
            FakePlayer(settlesLater = true, firstFrameLater = true, lengthLater = players.isNotEmpty()).also { players += it }
        }
        jellyscale.placeMs = FILM_MS / 2
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        compose.activityRule.scenario.recreate()
        moveUntil { players.size == 2 && player.media != null }
        move(OPENED_MS)

        compose.onNode(hasText("0:45")).assertIsDisplayed()
        assertEquals(0, dotPixels().size)

        compose.runOnUiThread { player.lengthArrives() }
        move(OPENED_MS)

        val track = timeline().boundsInRoot
        assertEquals(track.center.x, dotPixels().average().toFloat(), 2f)
    }

    // Asked of the server and not yet answered, the film's place is not known: the bar says no time for it, and draws no
    // dot.
    @Test
    fun theBarSaysNoPlaceBeforeTheServerDoes() {
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        moveUntil { jellyscale.plays.size == 1 }
        press(KEYCODE_DPAD_UP)

        try {
            timeline()
            compose.onNode(hasText("0:00")).assertDoesNotExist()
            assertEquals(0, dotPixels().size)
        } finally {
            answer.countDown()
        }
    }

    private fun timeline() = compose.onNode(hasContentDescription("Timeline")).fetchSemanticsNode()

    // The columns of the timeline where its dot is drawn, read along a row above the track, where only the dot reaches.
    private fun dotPixels(): List<Int> {
        val area = timeline().boundsInRoot
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        val row = (area.center.y - area.height / 3).toInt()
        val dot = StandardColors.scrubberThumb.toArgb()
        return (area.left.toInt() until area.right.toInt()).filter { screen.getPixel(it, row) == dot }
    }

    // Try again on a film that was brought back is a start as any other.
    @Test
    fun tryAgainOnAFilmBroughtBackOpensThroughTheO() {
        playAFilmBroughtBack()

        failAt(SERVER_PLACE_MS + 60_000)
        pressTryAgain()

        assertOpensThroughTheOAndPlays()
    }

    // The server ends the playback once a film brought back plays: the new one plays on, with no O.
    @Test
    fun aPlaybackReplacedInAFilmBroughtBackPlaysOn() {
        playAFilmBroughtBack()

        replacePlayback()
        showFirstFrame()

        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
    }

    // A sound only a new playback brings, picked in a film brought back: the panel stays open on it, and the film plays.
    @Test
    fun aSoundPickedInAFilmBroughtBackKeepsThePanelOpen() {
        jellyscale.title = TITLE
        jellyscale.sound = { asked -> if (asked.audioTrackId == DESCRIBED) DESCRIBED_CONVERTED else FILE }
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = true, audio = SOUNDS).also { players += it } }
        playAFilmBroughtBack()
        press(KEYCODE_DPAD_RIGHT)
        press(KEYCODE_DPAD_CENTER)
        press(KEYCODE_DPAD_RIGHT)
        // The title's answer brings its row.
        moveUntil { compose.onAllNodes(hasContentDescription(DESCRIBED_ROW)).fetchSemanticsNodes().isNotEmpty() }
        press(KEYCODE_DPAD_DOWN)
        press(KEYCODE_DPAD_DOWN)
        assertEquals(DESCRIBED_ROW, compose.focusedName())

        press(KEYCODE_DPAD_CENTER)
        moveUntil { players.size == 3 && player.media != null }
        showFirstFrame()

        assertEquals(DESCRIBED_ROW, compose.focusedName())
        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
    }

    // Android rebuilt Octave, and the server refused the film before it could come back: Try again is a start.
    @Test
    fun tryAgainOnceARebuiltOctaveIsRefusedOpensThroughTheO() {
        askForTheFilm()
        jellyscale.play = { answer(503, UNAVAILABLE_NOW) }
        compose.activityRule.scenario.recreate()

        waitForTryAgain()
        jellyscale.play = null
        pressTryAgain()

        assertOpensThroughTheOAndPlays()
    }

    // The server ended the playback while Octave was put away, and refused the one asked for on the return: Try again
    // is a start.
    @Test
    fun tryAgainOnceThePlaybackEndedWhileAwayOpensThroughTheO() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        jellyscale.play = { answer(503, UNAVAILABLE_NOW) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        reportsSent()
        assertEquals(1, jellyscale.plays.size)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitForTryAgain()
        jellyscale.report = null
        jellyscale.play = null
        pressTryAgain()

        assertOpensThroughTheOAndPlays()
    }

    // Put away, Octave asks for no Play however long the server has ended the playback; brought back, it asks for one,
    // and the film waits paused where it was.
    @Test
    fun aPlaybackEndedWhileAwayIsAskedForOnceTheViewerIsBack() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        compose.runOnUiThread { player.position = SERVER_PLACE_MS + 60_000 }
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        repeat(3) {
            aReportIsDue()
            move(2_000)
        }
        reportsSent()
        assertEquals(1, jellyscale.plays.size)

        jellyscale.report = { asked -> if (jellyscale.plays.size == 1) answer(410, PLAYBACK_ENDED) else empty(204) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        // The second player is the ended playback's, opened again; the third is the new one's.
        moveUntil(betweenFrames = ::reportsSent) { jellyscale.plays.size == 2 && players.size == 3 && player.media != null }
        showFirstFrame()

        assertEquals(2, jellyscale.plays.size)
        assertEquals(SERVER_PLACE_MS + 60_000, jellyscale.plays.last().json.getLong("startMs"))
        assertEquals(SERVER_PLACE_MS + 60_000, player.media?.startPositionMs)
        assertFalse(player.state.playWhenReady)
    }

    // Play pressed while the return still waits on the server is heeded once the new playback arrives, with nothing more
    // asked, and nothing said of the ended one, meanwhile.
    @Test
    fun playPressedWhileTheNextPlaybackIsAwaitedPlaysOnceItArrives() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        compose.runOnUiThread { player.position = SERVER_PLACE_MS + 60_000 }
        jellyscale.report = { _ -> if (jellyscale.plays.size == 1) answer(410, PLAYBACK_ENDED) else empty(204) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        reportsSent()
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        moveUntil { jellyscale.plays.size == 2 && players.size == 2 && player.media != null }
        // The ended playback's link answers gone.
        compose.runOnUiThread { player.fail() }
        move(2 * FRAME_MS)
        val reportsBefore = jellyscale.reports.size

        press(KEYCODE_MEDIA_PLAY)
        answer.countDown()
        moveUntil { players.size == 3 && player.media != null }
        showFirstFrame()
        reportsSent()

        assertEquals(2, jellyscale.plays.size)
        val since = jellyscale.reports.drop(reportsBefore)
        assertTrue(since.none { jellyscale.playbackId(1) in it.path })
        assertEquals(SERVER_PLACE_MS + 60_000, player.media?.startPositionMs)
        assertTrue(player.state.isPlaying)
    }

    // Put away mid-film and brought back, the film plays again from there.
    private fun playAFilmBroughtBack() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        moveUntil { players.size == 2 && player.media != null }
        showFirstFrame()
        assertFalse(player.state.playWhenReady)
        press(KEYCODE_MEDIA_PLAY)
        assertTrue(player.state.isPlaying)
    }
}
