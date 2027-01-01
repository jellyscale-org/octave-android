package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.lifecycle.Lifecycle
import dev.octave.player.DynamicRange
import dev.octave.tv.player.Players
import dev.octave.tv.player.testPictureFacts
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Inside the four seconds the opening gives the TV to change to HDR, and what is left of them after that.
private const val SETTLING_MS = 3_800L
private const val SETTLED_MS = 300L

// A film whose picture turns the TV to HDR though neither its listing nor the server said it would: the O's lights turn
// on over the held first frame while the TV may be black, and only then does the film open, whole.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HdrStartTest : ServerFilmOpening() {
    @Test
    fun anHdrFilmOpensWholeOnceTheTvHasHadTimeToSwitch() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()

        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()
    }

    @Test
    fun anSdrFilmOnAnHdrTvOpensAtOnce() {
        askForAFilmShownIn(DynamicRange.SDR)

        assertOpensThroughTheOAndPlays()
    }

    // With reduced motion the film waits as silently, then crossfades in and plays.
    @Test
    fun withReducedMotionAnHdrFilmWaitsForTheTvToo() {
        reduceMotion()
        askForAFilmShownIn(DynamicRange.HLG)
        assertFalse(player.state.playWhenReady)

        compose.runOnUiThread { player.pictureKnown() }
        showFirstFrame()
        assertWaitsForTheTv()
        assertEquals(0, player.plays)

        move(SETTLED_MS)
        assertTrue(isOpening())
        assertFalse(player.state.playWhenReady)
        assertEquals(0, player.plays)

        move(300)
        assertFalse(isOpening())
        assertFalse(isLoading())
        assertTrue(player.state.isPlaying)
    }

    // A TV can say it shows no HDR while it switches, so the range is lost for a moment: the film is held all the same.
    @Test
    fun aTvThatForgetsItsHdrWhileItSwitchesDoesNotEndTheWait() {
        reduceMotion()
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()

        compose.runOnUiThread { player.publish(player.state.copy(picture = testPictureFacts(range = null))) }

        assertWaitsForTheTv()
        assertEquals(0, player.plays)
    }

    // One that turns out not to switch the TV plays as soon as that is known, before its first frame.
    @Test
    fun withReducedMotionAnSdrFilmOnAnHdrTvPlaysAtOnce() {
        reduceMotion()
        askForAFilmShownIn(DynamicRange.SDR)

        compose.runOnUiThread { player.pictureKnown() }
        move(FRAME_MS)
        assertTrue(player.state.playWhenReady)

        showFirstFrame()
        assertTrue(isOpening())
        assertTrue(player.state.isPlaying)
    }

    // A film with no picture never says what the TV shows of it: once ready, it plays.
    @Test
    fun withReducedMotionAFilmWithNoPicturePlaysOnceReady() {
        reduceMotion()
        askForAFilmShownIn(range = null)

        compose.runOnUiThread { player.ready() }
        move(FRAME_MS)

        assertTrue(player.state.isPlaying)
    }

    @Test
    fun backWhileTheTvSwitchesLeavesAtOnce() {
        askForAFilmShownIn(DynamicRange.DOLBY_VISION)
        showFirstFrame()
        move(500)

        press(KEYCODE_BACK)
        assertTrue(player.released)
        move(SETTLING_MS + OPENED_MS)

        assertFalse(player.state.playWhenReady)
        assertEquals(1, players.size)
    }

    // No key starts the film, or its sound, while the TV switches; a pause made then is kept.
    @Test
    fun keysWhileTheTvSwitchesHoldOnceTheFilmHasOpened() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()

        press(KEYCODE_MEDIA_PLAY)
        assertFalse(player.state.playWhenReady)
        press(KEYCODE_DPAD_CENTER)
        assertWaitsForTheTv()
        move(SETTLED_MS + OPENED_MS)

        assertFalse(isOpening())
        assertFalse(player.state.playWhenReady)
    }

    // The new playback's picture switches the TV afresh as far as anyone can tell, so it has its own whole wait: what
    // was left of the last one never opens it.
    @Test
    fun aPlaybackReplacedWhileTheTvSwitchesWaitsAfresh() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()
        move(500)

        replacePlayback()
        assertTrue(isLoading())
        move(SETTLING_MS + SETTLED_MS)
        assertTrue(isLoading())
        assertFalse(isOpening())

        showFirstFrame()
        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()
    }

    // The server may take longer to start the new playback than is left of the wait: the lights turn on until it comes,
    // and the film it ended never opens.
    @Test
    fun aReplacementStillOnItsWayAsTheWaitEndsIsWaitedFor() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()
        val ended = player
        val answerPlay = CountDownLatch(1)
        jellyscale.playWaitsFor = answerPlay
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        aReportIsDue()
        move(1_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        jellyscale.report = null

        move(SETTLING_MS + OPENED_MS)
        assertTrue(isLoading())
        assertFalse(isOpening())

        answerPlay.countDown()
        moveUntil { players.size == 2 && player.media != null }
        showFirstFrame()
        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()
        assertEquals(0, ended.plays)
    }

    @Test
    fun aFailureWhileTheTvSwitchesShowsWhyAndTryAgainWaitsAfresh() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()
        move(500)

        failAt(SERVER_PLACE_MS)
        waitForTryAgain()
        move(SETTLING_MS)
        assertFalse(isOpening())
        assertFalse(isLoading())

        pressTryAgain()
        showFirstFrame()
        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()
    }

    // As when it is put away while it opens, the film comes back paused, and nothing waits.
    @Test
    fun aFilmPutAwayWhileTheTvSwitchesComesBackPaused() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()
        move(500)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        moveUntil { players.size == 2 && player.media != null }
        showFirstFrame()
        move(200)

        assertFalse(isLoading())
        assertFalse(isOpening())
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // The film came, just in time: the TV's own switch is no reason to say it isn't starting.
    @Test
    fun theTvSwitchingDoesNotCountAsAFilmThatIsNotStarting() {
        askForAFilmShownIn(DynamicRange.HDR10)
        move(14_000)
        showFirstFrame()

        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()
        compose.onNode(hasText("Try again")).assertDoesNotExist()
    }

    // Nobody can tell whether the TV has gone back to SDR since the last episode, so each start waits.
    @Test
    fun anEpisodeStartedStraightAfterAnotherWaitsToo() {
        playIn(DynamicRange.HDR10)
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        startFromThePage()
        showFirstFrame()
        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()

        // The first Back hides the bar showing where the resumed episode opened; the second leaves for the show page.
        press(KEYCODE_BACK)
        press(KEYCODE_BACK)
        compose.mainClock.autoAdvance = true
        startFromThePage()
        assertEquals(2, players.size)
        showFirstFrame()

        assertWaitsForTheTv()
        assertOpensAndPlaysFromWhereItWas()
    }

    // Once the film has opened, a playback that replaces it is no start.
    @Test
    fun anHdrPlaybackReplacedMidFilmPlaysOn() {
        askForAFilmShownIn(DynamicRange.HDR10)
        showFirstFrame()
        move(SETTLING_MS + SETTLED_MS + OPENED_MS)
        assertTrue(player.state.isPlaying)

        replacePlayback()
        showFirstFrame()

        assertFalse(isLoading())
        assertTrue(player.state.isPlaying)
    }

    // A TV that shows HDR, whose player says so of this film's picture.
    private fun askForAFilmShownIn(range: DynamicRange?) {
        playIn(range)
        askForTheFilm()
    }

    private fun playIn(range: DynamicRange?) {
        Players.showsHdr = { true }
        jellyscale.titles = { it.replace("\"hdr\":\"hdr10\"", "\"hdr\":\"sdr\"") }
        Players.make = { _, _ ->
            FakePlayer(settlesLater = true, firstFrameLater = true, screenShowsHdr = true, range = range).also { players += it }
        }
    }

    private fun reduceMotion() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun isLoading() = compose.onAllNodes(hasContentDescription("Loading…")).fetchSemanticsNodes().isNotEmpty()

    private fun assertWaitsForTheTv() {
        move(SETTLING_MS)
        assertTrue(isLoading())
        assertFalse(isOpening())
        assertFalse(player.state.playWhenReady)
    }

    // The settling over, the O fills, holds and grows in full, over a film that hasn't moved.
    private fun assertOpensAndPlaysFromWhereItWas() {
        move(SETTLED_MS)
        assertTrue(opensThroughTheO())
        move(1_500)
        assertTrue(opensThroughTheO())
        assertFalse(player.state.playWhenReady)
        move(500)
        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
        assertEquals(0, player.seeks)
    }
}
