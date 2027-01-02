package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.Media
import dev.octave.tv.player.FailedPaths
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerFeed
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val EPISODE_ID = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"
private const val FILM_LENGTH_MS = 5_712_000L
private const val SERVER_COULDNT = "The server couldn’t do that"

// Playing a server's film from its page, signed in through Session's
// real client to a jellyscale on this computer. The Player library stands behind its interface, as a player that plays
// at once; the reports' clock is the test's.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerPlaybackTest {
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
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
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

    // A film with two versions ready offers both in More, each named by its picture; the one chosen is the one Play
    // asks the server for.
    @Test
    fun theVersionChosenInMoreIsTheOnePlayAsksFor() {
        jellyscale.titles = ::withASecondVersionReady
        openTheFilm()

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Version, 4K HDR", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("4K HDR, 2160p · HDR10", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("1080p, 1080p · SDR", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        assertEquals(SECOND_VERSION_ID, jellyscale.plays.single().json.getString("versionId"))
    }

    // Without a choice, Play names no version and the server picks.
    @Test
    fun playWithNoVersionChosenLetsTheServerPick() {
        jellyscale.titles = ::withASecondVersionReady
        playTheFilm()

        assertFalse(jellyscale.plays.single().json.has("versionId"))
    }

    @Test
    fun playStartsAtTheViewersPlaceOnTheServerAndSaysSo() {
        playTheFilm()

        val play = jellyscale.plays.single()
        assertEquals(FILM_ID, play.json.getString("titleId"))
        // No start: the server's place for the viewer, whichever device they watched on.
        assertFalse(play.json.has("startMs"))
        assertTrue(play.json.has("device"))
        assertEquals("Bearer credential-1", play.authorization)
        assertEquals(app.origin + jellyscale.linkPath(1), player.media?.link)
        assertEquals(SERVER_PLACE_MS, player.media?.startPositionMs)
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()
    }

    // The film waits paused for its first frame and its opening through the O, and the reports keep their cadence
    // and say so: the first goes ten seconds after Play, paused, and the next says playing once the picture moves.
    @Test
    fun aFilmHeldForItsOpeningReportsOnTimeAndTruly() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = true).also { players += it } }
        playTheFilm()

        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.single().json.getBoolean("paused"))

        compose.runOnUiThread { player.showFirstFrame() }
        compose.waitForIdle()
        assertTrue(player.state.isPlaying)
        // The ticks taken while the film was held are sent before the test's clock jumps, as a real one never does.
        reportsSent()
        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 2 }
        assertFalse(jellyscale.reports.last().json.getBoolean("paused"))
    }

    // A report is due before the player has said it is paused for the hold, and again after the hold ends but before
    // it has said it plays: each says what the film was asked to do, paused, then playing.
    @Test
    fun aReportDueWhileThePlayerCatchesUpWithTheHoldSaysWhatWasAsked() {
        Players.make = { _, _ -> FakePlayer(firstFrameLater = true, settlesWhenTold = true).also { players += it } }
        playTheFilm()

        assertTrue(player.state.playWhenReady)
        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.single().json.getBoolean("paused"))

        compose.runOnUiThread {
            player.settle()
            player.showFirstFrame()
        }
        compose.waitForIdle()
        assertFalse(player.state.playWhenReady)
        reportsSent()
        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 2 }
        assertFalse(jellyscale.reports.last().json.getBoolean("paused"))
    }

    @Test
    fun aReportGoesEveryTenSecondsWhilePlaying() {
        playTheFilm()

        moveOn(9_000)
        assertTrue(jellyscale.reports.isEmpty())

        moveOn(1_000)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        val report = jellyscale.reports.single()
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}/reports", report.path)
        assertFalse(report.json.getBoolean("paused"))
        assertEquals(SERVER_PLACE_MS + 10_000, report.json.getLong("positionMs"))
    }

    // Paused in front, with the bar showing, the reports keep coming as often as Play asks, from the paused place.
    @Test
    fun aPausedFilmKeepsReportingEveryTenSeconds() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        reportsSent()

        fun pass(ms: Long) {
            now.addAndGet(ms)
            compose.mainClock.advanceTimeBy(1_100)
            compose.waitForIdle()
            reportsSent()
        }
        repeat(2) { round ->
            pass(9_000)
            assertEquals(1 + round, jellyscale.reports.size)
            pass(1_000)
            assertEquals(2 + round, jellyscale.reports.size)
        }

        assertTrue(jellyscale.reports.all { it.json.getBoolean("paused") })
        assertEquals(setOf(SERVER_PLACE_MS), jellyscale.reports.map { it.json.getLong("positionMs") }.toSet())
        assertEquals("Timeline", compose.focusedName())
    }

    // A hold of Right holds the frame but is no pause: nothing is reported as it starts, the report due meanwhile says
    // playing at the playing place, and the release reports once, playing at the place sought.
    @Test
    fun aHoldReportsPlayingAtThePlayingPlaceAndItsReleaseReportsTheNewPlace() {
        playTheFilm()
        // The film is as long as the server says, so the place sought lies inside it.
        compose.runOnUiThread { player.publish(player.state.copy(durationMs = FILM_LENGTH_MS)) }

        val held = compose.holdDown(KEYCODE_DPAD_RIGHT, repeats = 0, everyMillis = 50)
        held.keep(1_000)
        reportsSent()
        assertTrue(jellyscale.reports.isEmpty())

        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        val due = jellyscale.reports.single().json
        assertFalse(due.getBoolean("paused"))
        assertEquals(SERVER_PLACE_MS, due.getLong("positionMs"))

        held.release()
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 2 }
        reportsSent()
        assertEquals(2, jellyscale.reports.size)
        val moved = jellyscale.reports.last().json
        assertFalse(moved.getBoolean("paused"))
        assertTrue(player.position > SERVER_PLACE_MS + 20_000)
        assertEquals(player.position, moved.getLong("positionMs"))
    }

    // A report the server is slow to answer is given up before the next one is due, so paused in front the next report
    // still arrives on time, after it and never alongside it.
    @Test
    fun aSlowAnswerDoesNotStretchTheReportCadence() {
        jellyscale.reportEveryMs = 2_000
        val arrivedAt = CopyOnWriteArrayList<Instant>()
        jellyscale.report = {
            arrivedAt.add(Instant.now())
            if (arrivedAt.size == 1) slow() else empty(204)
        }
        playTheFilm()
        // Pausing reports at once, and the server holds that answer far longer than the cadence.
        compose.press(KEYCODE_DPAD_CENTER)

        val giveUpAt = Instant.now().plusSeconds(20)
        while (arrivedAt.size < 2 && Instant.now().isBefore(giveUpAt)) {
            now.addAndGet(1_000)
            compose.mainClock.advanceTimeBy(1_100)
            compose.waitForIdle()
        }

        assertEquals(2, arrivedAt.size)
        val gapMs = Duration.between(arrivedAt[0], arrivedAt[1]).toMillis()
        assertTrue("the next report arrived $gapMs ms after the slow one", gapMs < SLOW_ANSWER_MS / 2)
        assertTrue(jellyscale.reports.all { it.json.getBoolean("paused") })
    }

    @Test
    fun pausingReportsAtOnceAndLeavingReportsThenEndsThePlayback() {
        playTheFilm()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.single().json.getBoolean("paused"))
        // Select on the timeline plays again, and pauses again, each said at once.
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 2 }
        assertFalse(jellyscale.reports.last().json.getBoolean("paused"))
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 3 }
        assertTrue(jellyscale.reports.last().json.getBoolean("paused"))

        player.position = SERVER_PLACE_MS + 3_000
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.waitUntil(TIMEOUT) { jellyscale.ends.size == 1 }

        val (last, end) = jellyscale.requests.filter { it.path.startsWith(PLAYBACKS) }.takeLast(2)
        assertTrue(last.json.getBoolean("paused"))
        assertEquals(SERVER_PLACE_MS + 3_000, last.json.getLong("positionMs"))
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", end.path)
        compose.waitForPagePlay()
    }

    // The player pausing itself for its sound is reported at once, as a viewer's pause is.
    @Test
    fun aPauseForTheSoundReportsAtOnce() {
        playTheFilm()

        compose.runOnUiThread { player.pauseForSound() }
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.single().json.getBoolean("paused"))
    }

    // The end of the film is reported, so the server marks it played, before the playback ends.
    @Test
    fun theEndIsReportedBeforeThePlaybackEnds() {
        playTheFilm()

        compose.runOnUiThread {
            player.position = FILM_LENGTH_MS
            player.end()
        }
        compose.waitUntil(TIMEOUT) { jellyscale.ends.size == 1 }

        val (last, end) = jellyscale.requests.filter { it.path.startsWith(PLAYBACKS) }.takeLast(2)
        assertEquals(FILM_LENGTH_MS, last.json.getLong("positionMs"))
        assertEquals("DELETE", end.method)
        compose.waitForPagePlay()
    }

    // Home or the screen going off pauses and reports; back in front the film waits paused, and the server hears
    // at once.
    @Test
    fun puttingOctaveAwayReportsPausedAndComingBackReportsAgain() {
        playTheFilm()
        player.position = SERVER_PLACE_MS + 5_000

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.last().json.getBoolean("paused"))
        assertEquals(SERVER_PLACE_MS + 5_000, jellyscale.reports.last().json.getLong("positionMs"))

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 2 }
        assertTrue(jellyscale.reports.last().json.getBoolean("paused"))
        assertEquals(2, players.size)
        assertEquals(app.origin + jellyscale.linkPath(1), player.media?.link)
        assertEquals(SERVER_PLACE_MS + 5_000, player.media?.startPositionMs)
        assertFalse(player.state.playWhenReady)
        assertTrue(jellyscale.ends.isEmpty())
    }

    // A report the server has not answered holds the wire: the ticks meanwhile add none to wait behind it, so none
    // is sent with a sample from before it.
    @Test
    fun aTickWhileAReportIsOnTheWireAddsNoSecondReport() {
        playTheFilm()
        val release = CountDownLatch(1)
        jellyscale.report = {
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            empty(204)
        }

        // The cadence passes, and the report is on the wire, unanswered.
        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }

        // Ticks while it is unanswered, with the cadence long past, add nothing to the queue.
        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(2_100)
        compose.waitForIdle()

        release.countDown()
        reportsSent()
        assertEquals(1, jellyscale.reports.size)
    }

    // The binding gate through the real transport: a report the server hardly answers is cancelled at the app's own
    // 30 s limit, so at the cadence ceiling the next report arrives inside the gate's 45 s.
    @Test
    fun aReportTheServerHardlyAnswersIsCancelledInTimeForTheNextOneAtTheSlowestCadence() {
        // Play asks for a minute, which the app caps at its 40 s ceiling.
        jellyscale.reportEveryMs = 60_000
        val arrivedAt = CopyOnWriteArrayList<Instant>()
        jellyscale.report = {
            arrivedAt.add(Instant.now())
            if (arrivedAt.size == 1) trickling() else empty(204)
        }
        playTheFilm()

        // The frames keep coming, and the cadence with them, however long the first report holds the wire.
        val giveUpAt = Instant.now().plusSeconds(80)
        while (arrivedAt.size < 2 && Instant.now().isBefore(giveUpAt)) {
            now.addAndGet(1_000)
            compose.mainClock.advanceTimeBy(1_100)
            compose.waitForIdle()
        }

        assertEquals(2, jellyscale.reports.size)
        val gapMs = Duration.between(arrivedAt[0], arrivedAt[1]).toMillis()
        assertTrue("the next report arrived $gapMs ms after the one before it", gapMs <= 45_000)
    }

    // The viewer leaves while a report holds the wire, and its answer says the server ended the playback: Octave plays
    // nothing again, and reports nothing more, so the server keeps the last place it took.
    @Test
    fun leavingWhileAReportIsOnItsWayPlaysNothingAgain() {
        playTheFilm()
        val release = CountDownLatch(1)
        jellyscale.report = {
            release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            answer(410, PLAYBACK_ENDED)
        }
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }

        // The first Back hides the bar that says where the film resumed; the second leaves.
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.waitForPagePlay()
        release.countDown()
        reportsSent()

        assertEquals(1, jellyscale.plays.size)
        assertEquals(1, jellyscale.reports.size)
        assertEquals(1, jellyscale.ends.size)
    }

    // A report the viewer's own action started holds the wire, and the viewer acts again: the ticks meanwhile add
    // nothing behind it, so the newer action's report does not wait behind a tick's sample from before it.
    @Test
    fun aNewerViewerActionWaitsBehindNoTickFromBeforeIt() {
        playTheFilm()
        val release = CountDownLatch(1)
        jellyscale.report = {
            if (jellyscale.reports.size == 1) release.await(TIMEOUT, TimeUnit.MILLISECONDS)
            empty(204)
        }

        // Pausing reports at once, and the server does not answer that report.
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.single().json.getBoolean("paused"))

        // The viewer plays again, and ticks pass with the cadence long past, while that report is unanswered.
        player.position += 10_000
        now.addAndGet(20_000)
        compose.mainClock.advanceTimeBy(2_100)
        compose.waitForIdle()
        compose.press(KEYCODE_DPAD_CENTER)

        release.countDown()
        reportsSent()
        assertEquals(2, jellyscale.reports.size)
        assertFalse(jellyscale.reports.last().json.getBoolean("paused"))
    }

    // Hidden, no player reads the place, but the playback stays open and the reports keep coming.
    @Test
    fun aHiddenOctaveKeepsReportingPaused() {
        playTheFilm()
        val savedMs = SERVER_PLACE_MS + 5_000
        player.position = savedMs

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 1 }
        assertTrue(jellyscale.reports.single().json.getBoolean("paused"))

        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        reportsSent()
        compose.waitUntil(TIMEOUT) { jellyscale.reports.size == 2 }
        assertTrue(jellyscale.reports.last().json.getBoolean("paused"))
        assertEquals(
            listOf(savedMs, savedMs),
            jellyscale.reports.map { it.json.getLong("positionMs") },
        )
        assertTrue(jellyscale.ends.isEmpty())
    }

    // The server ended the playback, as after a long silence: Octave plays again from the viewer's place, saying
    // nothing.
    @Test
    fun aPlaybackTheServerEndedPlaysAgainFromThePlace() {
        playTheFilm()
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        jellyscale.play = null

        moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 2 }

        assertEquals(SERVER_PLACE_MS + 10_000, jellyscale.plays.last().json.getLong("startMs"))
        assertEquals(app.origin + jellyscale.linkPath(2), player.media?.link)
        assertEquals(SERVER_PLACE_MS + 10_000, player.media?.startPositionMs)
        assertTrue(players.first().released)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertFalse(compose.hasWords(SERVER_COULDNT))
    }

    // The server ended the playback and Octave is already asking for a new one when the old link's player fails: the
    // failure belongs to the old playback, so the new one plays on.
    @Test
    fun aFailureOfAReplacedLinkLeavesTheNewPlaybackPlaying() {
        playTheFilm()
        val first = player
        val answerPlay = CountDownLatch(1)
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        jellyscale.playWaitsFor = answerPlay

        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        jellyscale.report = null
        compose.runOnUiThread { first.fail() }
        compose.waitForIdle()
        answerPlay.countDown()

        compose.waitUntil(TIMEOUT) { players.size == 2 }
        reportsSent()
        compose.waitForIdle()
        assertEquals(app.origin + jellyscale.linkPath(2), player.media?.link)
        assertFalse(player.released)
        assertEquals(listOf("$PLAYBACKS/${jellyscale.playbackId(1)}"), jellyscale.ends.map { it.path })
        assertFalse(compose.hasWords("Octave couldn’t tell why. Try again, or choose something else."))
    }

    // The server ended the playback, and the new one's link is heard before the screen has replaced the player: the
    // viewer's pause on the old player belongs to the old playback, so the new one hears nothing of it and plays.
    @Test
    fun aPauseBeforeThePlayerIsReplacedIsNotTakenForTheNewPlayback() {
        playTheFilm()
        val first = player
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }

        player.position += 10_000
        now.addAndGet(10_000)
        compose.mainClock.advanceTimeBy(1_100)
        // Frames only when the test moves the clock from here, so the new link is heard but the player not replaced.
        compose.mainClock.autoAdvance = false
        reportsSent()
        assertEquals(2, jellyscale.plays.size)
        jellyscale.report = null
        compose.waitForIdle()
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_CENTER))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_CENTER))
        }
        reportsSent()
        assertEquals(listOf(first), players)
        compose.mainClock.autoAdvance = true

        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        reportsSent()
        assertTrue(jellyscale.requests.none { it.path.startsWith("$PLAYBACKS/${jellyscale.playbackId(2)}") })
        assertEquals(app.origin + jellyscale.linkPath(2), player.media?.link)
        assertFalse(player.released)
    }

    // The same moment for a failure, which the screen hears a moment after the player has it: the old player's
    // failure, heard once the new link is, belongs to the old playback, and the new one keeps playing.
    @Test
    fun aFailureOfThePlayerBeforeItIsReplacedLeavesTheNewPlaybackPlaying() {
        val controls = PlayerControls(0, Locale.US, "Unknown") { 10_000 }
        val request = PlayRequest("The Quiet Coast", KIND_FILM, PlaySource.Server(FILM_ID, app.signIns), startMs = null)
        val feed = ServerFeed(
            request,
            request.source as PlaySource.Server,
            controls,
            { DeviceStatement(delivery = listOf("file")) },
            { TvSound(passedThrough = emptySet(), plays = emptySet()) },
            FailedPaths(),
        )
        val following = CoroutineScope(Dispatchers.Default).launch { feed.follow() }
        try {
            feed.start()
            compose.waitUntil(TIMEOUT) { feed.link != null }
            // Opened as the screen opens a player for a link.
            val first = FakePlayer()
            first.load(Media(checkNotNull(feed.link).url, SERVER_PLACE_MS))
            controls.player = first
            controls.playerLink = checkNotNull(feed.link).url
            controls.state = first.state
            jellyscale.report = { answer(410, PLAYBACK_ENDED) }

            first.position += 10_000
            now.addAndGet(10_000)
            feed.tick()
            compose.waitUntil(TIMEOUT) { feed.link?.url == app.origin + jellyscale.linkPath(2) }
            jellyscale.report = null
            first.fail()
            controls.state = first.state
            feed.playerFailed()
            reportsSent()

            assertTrue(jellyscale.requests.none { it.path.startsWith("$PLAYBACKS/${jellyscale.playbackId(2)}") })
            assertNull(controls.unplayable)
        } finally {
            following.cancel()
        }
    }

    @Test
    fun aRefusalShowsItsReasonWithItsAction() {
        jellyscale.play = {
            answer(422, """{"action":"choose-another","reason":"device-cannot-play","service":"jellyscale"}""")
        }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Back to The Quiet Coast")
        compose.onNode(hasText("The Quiet Coast can’t play on this TV")).assertIsDisplayed()
        compose.onNode(hasText("Couldn’t convert it into a format this TV plays.")).assertIsDisplayed()
        assertTrue(players.isEmpty())

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
    }

    // A delivery this release does not know: says Octave can't play the title without blaming the device, offers only
    // Back to the title, and ends the playback on the server.
    @Test
    fun anUnknownDeliveryShowsTheUnknownAnswerWordsWithBackAndEndsThePlayback() {
        jellyscale.delivery = "dash"
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus("Back to The Quiet Coast")
        compose.onNode(hasText("Octave can’t play The Quiet Coast")).assertIsDisplayed()
        compose.onNode(
            hasText("${app.origin} sent something this version of Octave doesn’t understand. Updating Octave may fix it."),
        ).assertIsDisplayed()
        assertFalse(compose.hasWords("Octave couldn’t tell why. Try again, or choose something else."))
        assertFalse(compose.hasWords("Try again"))
        assertTrue(players.isEmpty())
        compose.waitUntil(TIMEOUT) { jellyscale.ends.size == 1 }
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
    }

    @Test
    fun tryAgainAfterARefusalToRetryAsksAgain() {
        jellyscale.play = { answer(409, """{"action":"retry","reason":"not-ready","service":"jellyscale"}""") }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Try again")
        compose.onNode(hasText("The Quiet Coast can’t play right now")).assertIsDisplayed()
        compose.onNode(hasText("Back to The Quiet Coast")).assertIsDisplayed()

        jellyscale.play = null
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { players.size == 1 }
        assertEquals(2, jellyscale.plays.size)
        // The first playback the server started.
        assertEquals(app.origin + jellyscale.linkPath(1), player.media?.link)
    }

    // The player stopped with an error while the server keeps the playback: this device couldn't play it.
    @Test
    fun aPlayerErrorTheServerKeepsSaysThisDeviceCouldntPlayIt() {
        playTheFilm()

        compose.runOnUiThread { player.fail() }

        compose.waitForFocus("Try again")
        compose.onNode(hasText("Octave couldn’t tell why. Try again, or choose something else.")).assertIsDisplayed()
        assertEquals(1, jellyscale.reports.size)
        assertEquals(1, jellyscale.ends.size)
    }

    // Nothing plays behind the message, so the TV goes back to its own rate.
    @Test
    fun aFilmThatCantPlayGivesTheTvsRateBack() {
        playTheFilm()
        compose.playerAsksForMode(FILM_MODE)

        compose.runOnUiThread { player.fail() }

        compose.waitForFocus("Try again")
        assertEquals(TV_CHOOSES, compose.modeAskedFor())
    }

    // Home shows other apps on the TV, so it goes back to its own rate though the film's page stays open behind.
    @Test
    fun aFilmPutAwayWithHomeGivesTheTvsRateBack() {
        playTheFilm()
        compose.playerAsksForMode(FILM_MODE)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        assertEquals(TV_CHOOSES, compose.modeAskedFor())
    }

    // The server ended the TV's sign-in during the film: the picture stops, then Octave asks to sign in again, and
    // nothing more is sent with the ended sign-in.
    @Test
    fun anEndedSignInStopsThePictureAndAsksToSignIn() {
        playTheFilm()
        jellyscale.report = { answer(401, NOT_SIGNED_IN_REFUSAL) }

        moveOn(10_000)

        // The account's sign-in ended, so Who's watching? comes back with nothing left to choose.
        compose.waitForFocus("Add an account")
        assertTrue(player.released)
        assertTrue(app.signIns.signedIn.value.isEmpty())
        assertTrue(jellyscale.ends.isEmpty())
    }

    @Test
    fun anEpisodePlaysItsOwnFilm() {
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }
        assertEquals(EPISODE_ID, jellyscale.plays.single().json.getString("titleId"))
    }

    private fun openTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
    }

    private fun playTheFilm() {
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        reportsSent()
    }

    // Time passes for the film and the reports' clock alike, and the player is asked about it. What the player was
    // asked is sent before time moves on again: the test's clock jumps, where a real one would have moved on only a
    // moment while the reporting thread took the tick.
    private fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        reportsSent()
    }

    // Everything handed to the reporting thread so far has been sent.
    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
