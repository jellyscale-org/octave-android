package dev.octave.playback

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val gateMs = 45_000L

// A switch of sound or subtitles while the film plays, against a server slow to answer.
class PlaybackSlowSwitchTest {
    private val viewing = SlowViewing()
    private val server = viewing.server
    private val session = viewing.session

    // The film starts and plays to one tick before a report is due.
    private fun startAndPlay() {
        session.start()
        viewing.tick(19)
    }

    private fun assertWithinTheGate() {
        val gap = viewing.longestGapMs()
        assertTrue("longest gap between reports: $gap ms", gap <= gateMs)
    }

    // What `during` does happens while the next Play is out.
    private fun duringNextPlay(during: () -> Unit) {
        val answer = server.startAnswer
        server.startAnswer = { count, request ->
            during()
            answer(count, request)
        }
    }

    @Test
    fun theOldPlaybackIsReportedWhileAnAudioSwitchWaits() {
        startAndPlay()
        viewing.slowPlays(60)

        session.chooseAudio("french-sound", viewing.point())
        // Play asks for the place the pick was made at.
        assertEquals(19_000, viewing.askedStartMs())
        val whileWaiting = viewing.reportsOf("p1", fromMs = 19_000)
        viewing.tick(40)

        assertWithinTheGate()
        assertEquals(listOf(20_000L, 30_000L, 40_000L, 50_000L, 60_000L, 70_000L), whileWaiting.map { it.atMs })
        // The film goes on meanwhile, and so does the place reported.
        assertEquals(whileWaiting.map { it.atMs }, whileWaiting.map { it.positionMs() })
    }

    // At the longest cadence, the Play answers while a report the server hardly answers is still out: the new
    // playback's reports are due from the answer, not from when the session gets to it.
    @Test
    fun aSlowReportBesideThePlayDoesNotPutOffTheNewPlaybacksReports() {
        server.startAnswer = { count, request ->
            val answer = ownLink(count, request) as ServerAnswer.Answer
            val playback = Json.parseToJsonElement(answer.body).jsonObject
            ServerAnswer.Answer(201, JsonObject(playback + ("reportEveryMs" to JsonPrimitive(40_000))).toString())
        }
        session.start()
        viewing.tick(39)
        server.reportAnswer = {
            if (server.calls.last().path.contains("/p1/")) viewing.clock.now += 30_000
            ServerAnswer.Answer(204, "")
        }
        viewing.afterAnswer = { meanwhile ->
            viewing.clock.now += 1_000
            meanwhile()
        }

        session.chooseAudio("french-sound", viewing.point())
        viewing.tick(45)

        assertWithinTheGate()
    }

    @Test
    fun theOldPlaybackIsReportedWhileASubtitleSwitchWaits() {
        server.startAnswer = ::withText
        startAndPlay()
        viewing.slowPlays(60)

        session.chooseSubtitles("english-text", viewing.point())
        session.takeOver(viewing.heldLink, viewing.point())
        viewing.tick(40)

        assertWithinTheGate()
    }

    // Playability, the server's smallest cap, a Play that falls back to a larger picture, its end and a second Play:
    // each answers just inside the client's read timeout.
    @Test
    fun aLimitedSwitchOfSeveralSlowCallsIsReportedThroughout() {
        val versions = """{"id":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69","playableHere":{"playable":true,"renditions":[""" +
            """{"delivery":"hls","id":"small","picture":{"codec":"h264","filmWidth":3840,"filmHeight":2160,""" +
            """"hdr":"sdr","sent":"re-encoded","shown":"sdr","width":640,"height":360}}]}}"""
        startAndPlay()
        // The contract's playback is larger than 360, so the limit asks a second Play.
        viewing.limit = PictureLimit.UpTo360
        server.playabilityAnswer = {
            viewing.wait(19)
            ServerAnswer.Answer(200, """{"versions":[$versions]}""")
        }
        server.identityAnswer = {
            viewing.wait(19)
            ServerAnswer.NoAnswer
        }
        server.deleteAnswer = {
            viewing.wait(19)
            ServerAnswer.Answer(204, "")
        }
        viewing.slowPlays(19)

        session.chooseAudio("french-sound", viewing.point())
        viewing.tick(40)

        assertWithinTheGate()
    }

    @Test
    fun aPauseMadeWhileASwitchWaitsIsReported() {
        startAndPlay()
        duringNextPlay {
            viewing.paused = true
            viewing.wait(20)
        }

        session.chooseAudio("french-sound", viewing.point())

        assertEquals(listOf(true, true), viewing.reportsOf("p1", fromMs = 19_000).map { it.paused() })
        assertTrue(viewing.startsPaused)
    }

    @Test
    fun aSampleFromAnotherPlayerNeverMovesThePlace() {
        startAndPlay()
        duringNextPlay {
            viewing.wait(10) { PlayerPoint(999_000, paused = false, link = "https://films.example/another") }
            viewing.wait(10) { PlayerPoint(999_000, paused = false) }
        }

        session.chooseAudio("french-sound", viewing.point())

        assertEquals(listOf(19_000L, 19_000L), viewing.reportsOf("p1", fromMs = 19_000).map { it.positionMs() })
    }

    // Ends the old playback slowly and without an answer, with the player on the old one for half of that.
    private fun endOfTheOldIsSlow(old: String) {
        server.deleteAnswer = {
            viewing.wait(30) { PlayerPoint(999_000, paused = false, link = old) }
            viewing.wait(30)
            ServerAnswer.NoAnswer
        }
    }

    private fun assertTheNewPlaybackWasReportedWhileTheOldOneEnded() {
        val end = server.calls.indexOfFirst { it.method == "DELETE" }
        val after = server.calls.drop(end + 1).filter { it.path.endsWith("/reports") }
        assertTrue("no report while the old playback ended", after.size >= 5)
        assertTrue(after.all { it.path.contains("/p2/") })
        assertTrue(after.none { it.positionMs() == 999_000L })

        // The end that got no answer leaves the new playback the one playing.
        val reported = viewing.reportsOf("p2").size
        viewing.tick(20)
        assertTrue(viewing.states.last() is PlaybackState.Playing)
        assertEquals(reported + 2, viewing.reportsOf("p2").size)
        assertEquals(2, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
    }

    @Test
    fun aNewAudioPlaybackIsReportedWhileTheOldOnesEndGetsNoAnswer() {
        startAndPlay()
        endOfTheOldIsSlow(viewing.link)

        session.chooseAudio("french-sound", viewing.point())

        assertTheNewPlaybackWasReportedWhileTheOldOneEnded()
    }

    @Test
    fun aNewSubtitlePlaybackIsReportedWhileTheOldOnesEndGetsNoAnswer() {
        server.startAnswer = ::withText
        startAndPlay()
        endOfTheOldIsSlow(viewing.link)

        session.chooseSubtitles("english-text", viewing.point())
        session.takeOver(viewing.heldLink, viewing.point())

        assertTheNewPlaybackWasReportedWhileTheOldOneEnded()
    }

    @Test
    fun leavingWhileASwitchWaitsSendsNothingMoreUntilTheStop() {
        startAndPlay()
        duringNextPlay {
            viewing.wait(15)
            session.leave()
            viewing.wait(30)
        }

        session.chooseAudio("french-sound", viewing.point())

        assertEquals(listOf(10_000L, 20_000L, 30_000L), server.reportCalls.map { it.atMs })
        session.stop(viewing.clock.now, viewing.link)
        assertEquals(listOf("p2", "p1"), server.ended)
        assertEquals(1, viewing.states.filterIsInstance<PlaybackState.Playing>().size)
    }

    @Test
    fun aSwitchOutlastingTheWaitForTheFilmIsReportedPausedUntilItStops() {
        startAndPlay()
        duringNextPlay {
            viewing.wait(5)
            session.halt()
            viewing.wait(20)
        }

        session.chooseAudio("french-sound", viewing.point())
        session.stopHere(viewing.point())

        assertEquals(listOf(false, true, true, true), viewing.reportsOf("p1", fromMs = 19_000).map { it.paused() })
        assertEquals(listOf("p2", "p1"), server.ended)
    }

    // The account's limit ends the old playback first, and its end may be slow while it still lives.
    @Test
    fun aPlaybackEndedToMakeRoomIsReportedUntilItsEndAnswers() {
        startAndPlay()
        server.startAnswer = { count, request ->
            if (count == 1) refusedPlay(409, "account-stream-limit", "retry") else ownLink(count, request)
        }
        server.deleteAnswer = {
            viewing.firstPlaybackAnswers(FakeServer.refusal(reportsContract, "post", "410", "playback-ended"))
            viewing.wait(30)
            ServerAnswer.Answer(204, "")
        }

        session.chooseAudio("french-sound", viewing.point())
        viewing.tick(20)

        assertEquals(1, viewing.reportsOf("p1", fromMs = 19_000).size)
        assertEquals(3, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
    }
}
