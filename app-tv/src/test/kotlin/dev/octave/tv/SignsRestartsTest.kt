package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_INFO
import androidx.lifecycle.Lifecycle
import dev.octave.playback.PictureLimit
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.SignsFilm.ENGLISH_SIGNS
import dev.octave.tv.SignsFilm.FRENCH_SIGNS
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.settings.KeptSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The signs where the film starts again: under a picture limit, after the server ends a playback, and after Android
// rebuilds the app.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SignsRestartsTest : SignsViewing() {
    // A player brought back shows its band with focus on Play: Back puts it away first.
    private fun openSubtitlesOverTheBand() {
        compose.press(KEYCODE_BACK)
        viewer.openSubtitles()
    }

    @Test
    fun signsComeUnderAPictureLimit() {
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo1080) }
        viewer.playTheFilm()
        waitForText()

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        viewer.sent()

        val box = jellyscale.plays.last().json.getJSONObject("maxPicture")
        assertEquals(1920, box.getInt("width"))
        assertEquals(1080, box.getInt("height"))
        assertEquals(false, jellyscale.plays.last().json.has("maxBitrate"))
        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(true, jellyscale.plays.last().showSigns)
    }

    @Test
    fun aLimitChosenDuringTheFilmKeepsTheSigns() {
        viewer.playTheFilm()
        waitForText()
        compose.press(KEYCODE_INFO)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(8) { if (!compose.focusedName().startsWith("Up to 1080p")) compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        val last = jellyscale.plays.last()
        val box = last.json.getJSONObject("maxPicture")
        assertEquals(1920, box.getInt("width"))
        assertEquals(1080, box.getInt("height"))
        assertEquals(false, last.json.has("maxBitrate"))
        assertNull(last.subtitleTrackId)
        assertEquals(true, last.showSigns)
    }

    @Test
    fun theSignsComeBackInOnePlayWhenTheStreamStartsAgain() {
        viewer.playTheFilm()
        waitForText()

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        viewer.sent()

        assertEquals(listOf(null, null), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(listOf(true, true), jellyscale.plays.map { it.showSigns })
    }

    @Test
    fun signsComeBackAfterAndroidRebuildsTheAppAndAreStillNotTheViewersPick() {
        viewer.playTheFilm()
        waitForText()

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()
        openSubtitlesOverTheBand()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.showsText }
        compose.waitForIdle()

        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
    }

    @Test
    fun signsComeBackWithTheViewerWhereThePlaybackEndedWhileAway() {
        viewer.playTheFilm()
        waitForText()
        val beforeAway = jellyscale.reports.size
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        // Putting the app away reports the pause, which is answered before the server ends the playback.
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size > beforeAway }
        val answered = CountDownLatch(1)
        ServerPlaying.reports.execute { answered.countDown() }
        assertTrue(answered.await(TIMEOUT, TimeUnit.MILLISECONDS))
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        val reported = jellyscale.reports.size
        compose.waitUntil(TIMEOUT) {
            now.addAndGet(10_000)
            jellyscale.reports.size > reported
        }
        jellyscale.report = null

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()
        openSubtitlesOverTheBand()

        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(true, jellyscale.plays.last().showSigns)
    }
}
