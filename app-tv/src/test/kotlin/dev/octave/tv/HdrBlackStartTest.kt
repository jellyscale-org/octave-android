package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.lifecycle.Lifecycle
import dev.octave.player.DynamicRange
import dev.octave.player.PlayerPhase
import dev.octave.tv.player.FilmOpens
import dev.octave.tv.player.FilmStart
import dev.octave.tv.player.Players
import dev.octave.tv.player.RememberedRanges
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TheOTurns
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LISTED_HDR = """"hdr":"hdr10""""
private const val LISTED_SDR = """"hdr":"sdr""""

// The Quiet Coast part-way through, as the contract's example has it.
private const val COAST_PART_WATCHED = """{"entries":[{"film":{"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","label":null,""" +
    """"name":"The Quiet Coast","poster":null,"widePicture":null,"year":1961},"lengthMs":6840000,"positionMs":3120000}],"next":null}"""

// Inside the four seconds the TV has to switch, and past them.
private const val STILL_SWITCHING_MS = 3_800L
private const val SWITCHED_MS = 300L

// A film listed as HDR, on a TV that shows HDR: its first picture turns the TV, which may go black for it. So the screen
// is plain black from Play until the TV has had its time, and the O comes once, to open the film.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HdrBlackStartTest : ServerFilmOpening() {
    // On the test's clock.
    private var pressedAtMs = 0L
    private val reportAnswered = CountDownLatch(1)

    @Before
    fun anHdrTv() {
        RememberedRanges.of(app).clear()
        Players.showsHdr = { true }
        sends(DynamicRange.HDR10, "hdr10")
    }

    // The test server can't close while a Play still waits, and the reporting thread is every test's.
    @After
    fun letTheCallsGo() {
        reportAnswered.countDown()
        jellyscale.playWaitsFor?.countDown()
    }

    @Test
    fun theScreenIsBlackFromPlayAndTheOComesOnceToOpenTheFilm() {
        val answerPlay = holdPlay()
        pressPlayOnTheFilm()
        assertBlack()
        val loading = loadingNode()

        answerPlay.countDown()
        playerOpens()
        assertBlack()

        showFirstFrame()
        assertBlack()
        move(STILL_SWITCHING_MS)
        assertBlack()
        assertFalse(player.state.playWhenReady)
        assertEquals("heard once", loading, loadingNode())

        assertOpensAndPlays()
    }

    @Test
    fun theOTurnsOnceThePictureIsFiveSecondsLateAndGoesOutAsItComes() {
        val answerPlay = holdPlay()
        pressPlayOnTheFilm()
        val loading = loadingNode()
        moveTo(4_900)
        assertBlack()
        moveTo(5_100)
        assertTrue(theOTurns())
        assertEquals("heard once", loading, loadingNode())

        answerPlay.countDown()
        playerOpens()
        assertTrue(theOTurns())

        showFirstFrame()
        assertFalse(theOTurns())
        assertTrue(opensWith(FilmStart.LightsOutOnBlack))
        move(200)
        assertBlack()
        assertEquals("heard once", loading, loadingNode())

        move(STILL_SWITCHING_MS - 200)
        assertBlack()
        assertOpensAndPlays()
    }

    // The TV may go black as it takes the film's frame rate too, so the lateness counts from the end of that.
    @Test
    fun theFiveSecondsCountFromTheEndOfTheWaitForTheFilmsFrameRate() {
        pressPlayOnTheFilm()
        playerOpens()
        takesTheFilmsRate(true)
        moveTo(8_000)
        assertBlack()

        takesTheFilmsRate(false)
        move(4_800)
        assertBlack()
        move(200)
        assertTrue(theOTurns())
    }

    @Test
    fun theOGoesOutWhileTheTvTakesTheFilmsFrameRate() {
        val answerPlay = holdPlay()
        pressPlayOnTheFilm()
        moveTo(5_100)
        answerPlay.countDown()
        playerOpens()
        assertTrue(theOTurns())

        takesTheFilmsRate(true)
        move(200)

        assertBlack()
    }

    @Test
    fun aPlaybackReplacedDuringTheBlackHasFiveSecondsOfItsOwn() {
        pressPlayOnTheFilm()
        playerOpens()
        moveTo(3_000)
        val answerPlay = holdPlay()
        endThePlayback()
        val replacedAtMs = now() - pressedAtMs
        moveTo(replacedAtMs + 4_800)
        assertBlack()
        moveTo(replacedAtMs + 5_200)
        assertTrue(theOTurns())

        answerPlay.countDown()
        moveUntil { players.size == 2 && player.media != null }
        assertTrue(theOTurns())
    }

    @Test
    fun theOGoesOutWhenThePlaybackIsReplacedAndComesBackWhenThatIsLateToo() {
        pressPlayOnTheFilm()
        playerOpens()
        moveTo(5_100)
        assertTrue(theOTurns())
        val answerPlay = holdPlay()
        endThePlayback()
        move(200)
        assertBlack()

        move(5_000)
        assertTrue(theOTurns())
        answerPlay.countDown()
    }

    @Test
    fun aPlaybackReplacedWhileTheTvSwitchesHasFiveSecondsOfItsOwnToo() {
        pressPlayOnTheFilm()
        playerOpens()
        showFirstFrame()
        val answerPlay = holdPlay()
        endThePlayback()
        val replacedAtMs = now() - pressedAtMs
        moveTo(replacedAtMs + 4_800)
        assertBlack()
        moveTo(replacedAtMs + 5_200)
        assertTrue(theOTurns())
        answerPlay.countDown()
    }

    @Test
    fun aFailureDuringTheBlackSaysWhyAndTryAgainStartsOnBlack() {
        pressPlayOnTheFilm()
        playerOpens()
        failAt(SERVER_PLACE_MS)
        waitForTryAgain()
        assertFalse(isLoading())

        pressTryAgain()

        assertBlack()
        showFirstFrame()
        move(STILL_SWITCHING_MS)
        assertBlack()
        assertOpensAndPlays()
    }

    // What the server said of the playback before says nothing of the next one.
    @Test
    fun tryAgainAfterAnAnswerInSdrStaysBlackForOneInHdr() {
        val answerPlay = tryAgainAfterAnAnswerInSdr()

        sends(DynamicRange.HDR10, "hdr10")
        answerPlay.countDown()
        nextPlayerOpensOnBlack()
        showFirstFrame()
        move(STILL_SWITCHING_MS)
        assertBlack()
        assertOpensAndPlays()
    }

    @Test
    fun tryAgainAfterAnAnswerInSdrShowsTheOOnceTheNextIsInSdrToo() {
        val answerPlay = tryAgainAfterAnAnswerInSdr()

        answerPlay.countDown()
        moveUntil { players.size == 2 && player.media != null }
        assertTrue(theOTurns())
    }

    @Test
    fun aPlaybackReplacedAfterAnAnswerInSdrGoesBackToBlack() {
        sends(DynamicRange.SDR, "sdr")
        pressPlayOnTheEpisode()
        playerOpens()
        compose.runOnUiThread { player.pictureKnown() }
        move(2 * FRAME_MS)
        assertTrue(theOTurns())

        val answerPlay = holdPlay()
        sends(DynamicRange.HDR10, "hdr10")
        endThePlayback()
        move(200)
        assertBlack()

        answerPlay.countDown()
        nextPlayerOpensOnBlack()
    }

    // A film listed as HDR can be sent in SDR, as when it is converted: that turns no TV.
    @Test
    fun theOTurnsAsSoonAsTheServerSaysItSendsSdr() {
        sends(DynamicRange.SDR, "sdr")
        val answerPlay = holdPlay()
        pressPlayOnTheFilm()
        assertBlack()

        answerPlay.countDown()
        playerOpens()

        assertEquals(PlayerPhase.BUFFERING, player.state.phase)
        assertTrue(theOTurns())
        assertOpensThroughTheOAndPlays()
    }

    @Test
    fun theOTurnsAsSoonAsThePlayerSaysThePictureIsInSdr() {
        sends(DynamicRange.SDR, "hdr10")
        pressPlayOnTheFilm()
        playerOpens()
        assertBlack()

        compose.runOnUiThread { player.pictureKnown() }
        move(2 * FRAME_MS)

        assertTrue(theOTurns())
        assertOpensThroughTheOAndPlays()
    }

    @Test
    fun withReducedMotionTheFilmFadesInFromBlackWithNoO() {
        reduceMotion()
        pressPlayOnTheFilm()
        playerOpens()
        assertBlack()
        showFirstFrame()
        move(STILL_SWITCHING_MS)
        assertBlack()
        assertFalse(player.state.playWhenReady)

        move(SWITCHED_MS)
        assertTrue(opensWith(FilmStart.FadesIn))
        assertFalse(player.state.playWhenReady)
        move(200)

        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
    }

    @Test
    fun withReducedMotionTheOStillTurnsForALatePicture() {
        reduceMotion()
        val answerPlay = holdPlay()
        pressPlayOnTheFilm()
        moveTo(4_900)
        assertBlack()
        moveTo(5_100)
        assertTrue(theOTurns())

        answerPlay.countDown()
        playerOpens()
        showFirstFrame()
        move(200)
        assertBlack()
        move(STILL_SWITCHING_MS)
        assertTrue(opensWith(FilmStart.FadesIn))
    }

    @Test
    fun backDuringTheBlackLeaves() {
        pressPlayOnTheFilm()
        playerOpens()
        assertBlack()

        press(KEYCODE_BACK)

        assertTrue(player.released)
        assertFalse(isLoading())
    }

    @Test
    fun homesPlayStartsOnBlackToo() {
        val answerPlay = holdPlay()
        pressPlay()
        assertBlack()

        answerPlay.countDown()
        playerOpens()
        assertBlack()
    }

    @Test
    fun homesPlayOfAFilmListedInSdrShowsTheOFromPlay() {
        lists(LISTED_SDR)
        openHomeAfresh()
        compose.waitForFocus("Play")
        holdPlay()

        pressPlay()

        assertTrue(theOTurns())
    }

    // Continue watching doesn't say a film's range either.
    @Test
    fun homesResumeStaysBlackUntilTheServerSaysItSendsSdr() {
        sends(DynamicRange.SDR, "sdr")
        jellyscale.continueWatching = { answer(200, COAST_PART_WATCHED) }
        openHomeAfresh()
        compose.waitForFocus("Resume")
        val answerPlay = holdPlay()
        pressPlay()
        assertBlack()

        answerPlay.countDown()
        playerOpens()
        assertTrue(theOTurns())
        assertOpensThroughTheOAndPlays()
    }

    // Once an SDR film has played, resuming it from Home shows the O at once without waiting for Play.
    @Test
    fun homesResumeOfARememberedSdrFilmShowsTheOAtOnce() {
        sends(DynamicRange.SDR, "sdr")
        jellyscale.continueWatching = { answer(200, COAST_PART_WATCHED) }
        openHomeAfresh()
        compose.waitForFocus("Resume")
        pressPlay()
        playerOpens()
        assertTrue(theOTurns())
        assertOpensThroughTheOAndPlays()

        repeat(2) { if (!player.released) compose.press(KEYCODE_BACK) }
        compose.mainClock.autoAdvance = true
        compose.waitForFocus("Resume")
        val answerPlay = holdPlay()
        pressPlay()

        assertTrue(theOTurns())
        answerPlay.countDown()
        moveUntil(betweenFrames = { Thread.sleep(20) }) { players.size == 2 && player.media != null }
        assertTrue(theOTurns())
        assertOpensThroughTheOAndPlays()
    }

    // If a remembered SDR film later answers with HDR, the memory updates so the next resume starts on black.
    @Test
    fun aRememberedSdrFilmThatPlaysHdrStartsOnBlackNextTime() {
        sends(DynamicRange.SDR, "sdr")
        jellyscale.continueWatching = { answer(200, COAST_PART_WATCHED) }
        openHomeAfresh()
        compose.waitForFocus("Resume")
        pressPlay()
        playerOpens()
        assertOpensThroughTheOAndPlays()
        repeat(2) { if (!player.released) compose.press(KEYCODE_BACK) }
        compose.mainClock.autoAdvance = true
        compose.waitForFocus("Resume")

        sends(DynamicRange.HDR10, "hdr10")
        pressPlay()
        moveUntil(betweenFrames = { Thread.sleep(20) }) { players.size == 2 && player.media != null }
        showFirstFrame()
        move(STILL_SWITCHING_MS)
        assertOpensAndPlays()
        repeat(2) { if (!player.released) compose.press(KEYCODE_BACK) }
        compose.mainClock.autoAdvance = true
        compose.waitForFocus("Resume")

        val answerPlay = holdPlay()
        pressPlay()
        assertBlack()
        answerPlay.countDown()
    }

    // The lists don't say an episode's range, so only the answer to its Play does.
    @Test
    fun anEpisodeStaysBlackWhenTheServerSaysItSendsHdr() {
        val answerPlay = holdPlay()
        pressPlayOnTheEpisode()
        assertBlack()

        answerPlay.countDown()
        playerOpens()
        assertBlack()
        showFirstFrame()
        move(STILL_SWITCHING_MS)
        assertBlack()
        assertOpensAndPlays()
    }

    @Test
    fun theServersAnswerDoesNotStartTheFiveSecondsAgain() {
        val answerPlay = holdPlay()
        pressPlayOnTheEpisode()
        moveTo(2_000)

        answerPlay.countDown()
        playerOpens()
        moveTo(4_900)
        assertBlack()
        moveTo(5_100)
        assertTrue(theOTurns())
    }

    @Test
    fun anEpisodeSentInSdrShowsTheOFromTheServersAnswer() {
        sends(DynamicRange.SDR, "sdr")
        pressPlayOnTheEpisode()
        playerOpens()

        assertTrue(theOTurns())
        assertOpensThroughTheOAndPlays()
    }

    @Test
    fun aFilmListedInSdrShowsTheOFromPlay() {
        lists(LISTED_SDR)
        holdPlay()

        pressPlayOnTheFilm()

        assertTrue(theOTurns())
    }

    @Test
    fun aTvThatShowsNoHdrShowsTheOFromPlay() {
        Players.showsHdr = { false }
        holdPlay()

        pressPlayOnTheFilm()

        assertTrue(theOTurns())
    }

    // Before Android 12, Match frame rate can blank the TV even for an SDR film, so start on plain black until the
    // first frame arrives instead of cutting the O in two.
    @Test
    @Config(sdk = [30])
    fun anSdrFilmStartsOnBlackWithMatchFrameRateOnAndroid11() {
        lists(LISTED_SDR)
        sends(DynamicRange.SDR, "sdr")
        enableMatchFrameRate()
        val answerPlay = holdPlay()

        pressPlayOnTheFilm()
        assertBlack()
        val loading = loadingNode()

        answerPlay.countDown()
        playerOpens()
        assertEquals(true, player.media?.matchFrameRate)
        assertBlack()

        takesTheFilmsRate(true)
        assertBlack()
        assertEquals("heard once", loading, loadingNode())

        takesTheFilmsRate(false)
        assertBlack()

        showFirstFrame()
        assertTrue(opensThroughTheO())
        assertFalse(isLoading())
        move(1_500)
        assertTrue(opensThroughTheO())
        assertFalse(player.state.playWhenReady)
        move(500)
        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
    }

    // Coming back paused, it is no start: nothing holds its picture on black.
    @Test
    fun aFilmPutAwayDuringTheBlackComesBackPaused() {
        pressPlayOnTheFilm()
        playerOpens()
        assertBlack()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        moveUntil { players.size == 2 && player.media != null }
        showFirstFrame()
        move(200)

        assertFalse(isLoading())
        assertFalse(isOpening())
        assertFalse(player.state.playWhenReady)
    }

    // What the server says it sends, and what the player then shows.
    private fun sends(range: DynamicRange, said: String) {
        jellyscale.rangeSent = { said }
        Players.make = { _, _ ->
            FakePlayer(settlesLater = true, firstFrameLater = true, screenShowsHdr = true, range = range).also { players += it }
        }
    }

    private fun lists(range: String) {
        jellyscale.titles = { it.replace(LISTED_HDR, range) }
    }

    private fun enableMatchFrameRate() {
        compose.openSettings()
        while (!compose.focusedName().startsWith("Playback")) compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName().startsWith("Match frame rate, Off"))
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedName().startsWith("Match frame rate, On") }
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    // Home asks the server for everything again.
    private fun openHomeAfresh() {
        compose.activityRule.scenario.recreate()
    }

    // Play goes unanswered until the latch is let go.
    private fun holdPlay() = CountDownLatch(1).also { jellyscale.playWaitsFor = it }

    private fun pressPlayOnTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        pressPlay()
    }

    private fun pressPlayOnTheEpisode() {
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        pressPlay()
    }

    private fun pressPlay() {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        pressedAtMs = now()
        press(KEYCODE_DPAD_CENTER)
    }

    // The server gets time enough for each frame that the test's clock never reaches the five seconds before it answers.
    private fun playerOpens() = moveUntil(betweenFrames = { Thread.sleep(20) }) { players.isNotEmpty() && player.media != null }

    private fun nextPlayerOpensOnBlack() {
        moveUntil {
            assertFalse(theOTurns())
            players.size == 2 && player.media != null
        }
        assertBlack()
    }

    // An episode, whose range isn't listed, is sent in SDR and fails. Try again is pressed while a report is still on the
    // wire, and Play then goes unanswered.
    private fun tryAgainAfterAnAnswerInSdr(): CountDownLatch {
        sends(DynamicRange.SDR, "sdr")
        pressPlayOnTheEpisode()
        playerOpens()
        assertTrue(theOTurns())
        failAt(SERVER_PLACE_MS)
        waitForTryAgain()

        val answerPlay = holdPlay()
        ServerPlaying.reports.execute { reportAnswered.await() }
        press(KEYCODE_DPAD_CENTER)
        assertBlack()
        reportAnswered.countDown()
        move(1_000)
        assertBlack()
        return answerPlay
    }

    // The next report hears that the playback ended, and Play is asked again. The reporting thread then waits for a Play
    // that is held, so it isn't waited for here.
    private fun endThePlayback() {
        val asked = jellyscale.plays.size
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        aReportIsDue()
        moveUntil(betweenFrames = { Thread.sleep(20) }) { jellyscale.plays.size == asked + 1 }
        jellyscale.report = null
    }

    private fun takesTheFilmsRate(takes: Boolean) {
        compose.runOnUiThread { player.publish(player.state.copy(tvTakesRate = takes)) }
        move(2 * FRAME_MS)
    }

    private fun reduceMotion() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun now() = compose.mainClock.currentTime

    // To this long after Play was pressed.
    private fun moveTo(ms: Long) {
        val left = pressedAtMs + ms - now()
        assertTrue("already past $ms ms", left >= 0)
        move(left)
    }

    private fun loadingNode() = compose.onNode(hasContentDescription("Loading…")).fetchSemanticsNode().id

    private fun isLoading() = compose.onAllNodes(hasContentDescription("Loading…")).fetchSemanticsNodes().isNotEmpty()

    private fun theOTurns() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(TheOTurns)).fetchSemanticsNodes().isNotEmpty()

    private fun opensWith(start: FilmStart) =
        compose.onAllNodes(SemanticsMatcher.expectValue(FilmOpens, start)).fetchSemanticsNodes().isNotEmpty()

    // Nothing on the black, and a screen reader hears that the film is loading.
    private fun assertBlack() {
        assertTrue(isLoading())
        assertFalse(theOTurns())
        assertFalse(isOpening())
    }

    // The TV has had its time: the O fills, holds and grows over a film that hasn't moved, then the film plays.
    private fun assertOpensAndPlays() {
        move(SWITCHED_MS)
        assertTrue(opensThroughTheO())
        assertFalse(isLoading())
        move(1_500)
        assertTrue(opensThroughTheO())
        assertFalse(player.state.playWhenReady)
        move(500)
        assertFalse(isOpening())
        assertTrue(player.state.isPlaying)
    }
}
