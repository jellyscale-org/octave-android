package dev.octave.tv

import dev.octave.contract.DeviceStatement
import dev.octave.playback.CallBeside
import dev.octave.playback.Clock
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlayerPoint
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.ServerViewing
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockWebServer
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WAIT_SECONDS = 10L

// A viewing against a server on this computer that holds back the Play of a new sound: the player's place still
// reaches the server while the viewing's one thread waits for that answer.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SlowSwitchViewingTest {
    private val jellyscale = PlaybackJellyscale()
    private val server = MockWebServer().apply { dispatcher = jellyscale }
    private val signIns = SignIns()
    private val now = AtomicLong(1_000_000)
    private val play = CountDownLatch(1)
    private val clockBefore = ServerPlaying.clock
    private val callWaitBefore = ServerPlaying.callWait

    @Before
    fun start() {
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.callWait = CallBeside(everyMs = 1)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val address = (ServerAddress.parse("http://127.0.0.1:${server.port}/") as ParsedAddress.NeedsWarning).address
        signIns.choose(signIns.add(address, "credential", Dns.SYSTEM, 1_796_288_400_000L))
    }

    @After
    fun stop() {
        play.countDown()
        ServerPlaying.clock = clockBefore
        ServerPlaying.callWait = callWaitBefore
        server.close()
    }

    @Test
    fun whereThePlayerIsIsReportedWhileASoundSwitchWaits() {
        val viewing = ServerViewing(PlaySource.Server("5eb97db7-0e14-4f7e-a883-38f7173f875f", signIns), null) {
            DeviceStatement(delivery = listOf("file"))
        }
        viewing.start()
        awaitReportsFinish()
        val link = generateSequence { viewing.states.tryReceive().getOrNull() }
            .filterIsInstance<PlaybackState.Playing>().first().playback.link.url
        jellyscale.playWaitsFor = play
        viewing.chooseAudio("french-sound", PlayerPoint(1_000, paused = false, link = link))
        awaitUntil("the second Play") { jellyscale.plays.size == 2 }

        viewing.tick(PlayerPoint(12_000, paused = false, link = link))
        awaitReport("the place from a tick", 12_000, paused = false)
        viewing.changed(PlayerPoint(13_000, paused = true, link = link))
        awaitReport("the pause", 13_000, paused = true)

        assertTrue("the Play still waits", play.count == 1L)
        play.countDown()
        viewing.stop(13_000)
        awaitReportsFinish()
    }

    @Test
    fun anEarlierPlaceIsNotReportedAfterALaterOne() {
        val viewing = ServerViewing(PlaySource.Server("5eb97db7-0e14-4f7e-a883-38f7173f875f", signIns), null) {
            DeviceStatement(delivery = listOf("file"))
        }
        viewing.start()
        awaitReportsFinish()
        val link = generateSequence { viewing.states.tryReceive().getOrNull() }
            .filterIsInstance<PlaybackState.Playing>().first().playback.link.url
        viewing.changed(PlayerPoint(5_000, paused = false, link = link))
        awaitReportsFinish()
        viewing.tick(PlayerPoint(60_000, paused = false, link = link))
        awaitReportsFinish()
        val before = jellyscale.reports.size
        jellyscale.playWaitsFor = play
        viewing.chooseAudio("french-sound", PlayerPoint(60_000, paused = false, link = link))
        awaitUntil("a report while the Play waits") {
            now.addAndGet(10_000)
            jellyscale.reports.size > before
        }

        assertEquals(60_000, jellyscale.reports[before].json.getLong("positionMs"))
        play.countDown()
        viewing.stop(60_000)
        awaitReportsFinish()
    }

    @Test
    fun aFilmPlayedSinceTheLastTickGoesOnUnderANewLimit() {
        val viewing = ServerViewing(PlaySource.Server("5eb97db7-0e14-4f7e-a883-38f7173f875f", signIns), null) {
            DeviceStatement(delivery = listOf("file"))
        }
        viewing.start()
        awaitReportsFinish()
        val link = generateSequence { viewing.states.tryReceive().getOrNull() }
            .filterIsInstance<PlaybackState.Playing>().first().playback.link.url
        viewing.tick(PlayerPoint(12_000, paused = true, link = link))
        awaitReportsFinish()
        viewing.relimit(PlayerPoint(12_000, paused = false, link = link))
        awaitReportsFinish()

        val again = generateSequence { viewing.states.tryReceive().getOrNull() }
            .filterIsInstance<PlaybackState.Playing>().last()
        assertFalse(again.startPaused)
        viewing.stop(12_000)
        awaitReportsFinish()
    }

    // Each look lets another report fall due, so it doesn't matter which side of a report the sample arrived.
    private fun awaitReport(what: String, positionMs: Long, paused: Boolean) = awaitUntil(what) {
        now.addAndGet(10_000)
        jellyscale.reports.any {
            it.json.getLong("positionMs") == positionMs && it.json.getBoolean("paused") == paused
        }
    }

    private fun awaitReportsFinish() {
        val finished = CountDownLatch(1)
        ServerPlaying.reports.execute { finished.countDown() }
        assertTrue("the reports thread did not finish", finished.await(WAIT_SECONDS, TimeUnit.SECONDS))
    }

    private fun awaitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "waited too long for $what" }
            Thread.sleep(10)
        }
    }
}
