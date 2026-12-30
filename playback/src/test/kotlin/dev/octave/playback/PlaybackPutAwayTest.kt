package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

// Each playback's media link has a folder of its own.
private fun folder(number: Int) = "/api/stream/v1/playbacks/${"q".repeat(41)}${"%02d".format(number)}/"

// The app put away, or the TV off: it starts no new Play, and the viewer's return asks for one.
class PlaybackPutAwayTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock)
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address
    private val device = DeviceStatement(delivery = listOf("file"), file = DeviceStatementFile(containers = listOf("mkv")))
    private var limit: PictureLimit? = null

    private fun playingFilm() =
        PlaybackSession(server, address, clock, PlaybackTarget("film"), { device }, { states.add(it) }, limit = { limit })
            .also { it.start() }

    // The version asked for plays, its picture 1080p.
    private fun startedAt1080(count: Int, request: JsonObject): ServerAnswer {
        val started = FakeServer.started(count, request) as ServerAnswer.Answer
        val playback = Json.parseToJsonElement(started.body).jsonObject
        val how = playback.getValue("how").jsonObject
        val picture = how.getValue("picture").jsonObject +
            mapOf("width" to JsonPrimitive(1920), "height" to JsonPrimitive(1080))
        val changes = mapOf(
            "how" to JsonObject(how + ("picture" to JsonObject(picture))),
            "versionId" to request.getValue("versionId"),
        )
        return ServerAnswer.Answer(201, JsonObject(playback + changes).toString())
    }

    private fun ended() =FakeServer.refusal(reportsContract, "post", "410", "playback-ended")

    private val paused = PlayerPoint(20_000, paused = true)

    // Long enough for several reports to fall due.
    private fun passAMinute(session: PlaybackSession) {
        repeat(60) {
            clock.now += 1_000
            session.tick(paused)
        }
    }

    private fun putAway(session: PlaybackSession) {
        session.putAway()
        session.changed(paused)
    }

    private fun comeBack(session: PlaybackSession) {
        session.comeBack()
        session.changed(paused)
    }

    @Test
    fun aPlaybackTheServerEndsWhileAwayIsPlayedAgainOnlyOnceTheViewerIsBack() {
        val session = playingFilm()
        putAway(session)

        server.reportAnswer = { ended() }
        passAMinute(session)

        assertEquals(1, server.startRequests.size)
        // The one report before it ended, and the one that heard of the end: none after.
        assertEquals(2, server.reportCalls.size)

        server.reportAnswer = { count -> if (count == 2) ended() else ServerAnswer.Answer(204, "") }
        comeBack(session)
        passAMinute(session)

        assertEquals(2, server.startRequests.size)
        assertEquals(20_000, server.startRequests.last().getValue("startMs").jsonPrimitive.int)
        assertEquals(listOf("p1"), server.ended)
        assertEquals(true, (states.last() as PlaybackState.Playing).startPaused)
        assertEquals("/api/v1/playbacks/p2/reports", server.reportCalls.last().path)
    }

    @Test
    fun theReturnsPlayKeepsThePickedSoundAndSubtitles() {
        val session = playingFilm()
        session.keepAudio("picked-audio")
        session.keepSubtitles("picked-subtitles")
        putAway(session)
        server.reportAnswer = { ended() }
        passAMinute(session)

        comeBack(session)

        val request = server.startRequests.last()
        assertEquals(2, server.startRequests.size)
        assertEquals("picked-audio", request.getValue("audioTrackId").jsonPrimitive.content)
        assertEquals("picked-subtitles", request.getValue("subtitleTrackId").jsonPrimitive.content)
    }

    @Test
    fun theReturnsPlayIsHeldToThePictureLimit() {
        limit = PictureLimit.UpTo1080
        server.playabilityAnswer = {
            val original = """{"delivery":"file","id":"original","picture":{"codec":"h264","hdr":"sdr",""" +
                """"sent":"as-it-is","shown":"sdr","width":1920,"height":1080}}"""
            val version = """{"id":"hd","playableHere":{"playable":true,"renditions":[$original]}}"""
            ServerAnswer.Answer(200, """{"versions":[$version]}""")
        }
        server.startAnswer = { count, request -> startedAt1080(count, request) }
        val session = playingFilm()
        putAway(session)
        server.reportAnswer = { ended() }
        passAMinute(session)

        comeBack(session)

        val asked = server.startRequests.map { it["maxBitrate"] }
        assertEquals(2, asked.size)
        assertEquals(asked.first(), asked.last())
    }

    @Test
    fun aPlayerErrorWhileAwayAsksForNoPlay() {
        val session = playingFilm()
        session.putAway()
        server.reportAnswer = { ended() }

        session.playerFailed(paused)

        assertEquals(1, server.startRequests.size)

        comeBack(session)

        assertEquals(2, server.startRequests.size)
    }

    // The report sent while away may be answered only after the viewer is back, ahead of the return's own report, which
    // still comes from the ended playback's player.
    @Test
    fun aReportAnsweredAsTheViewerComesBackAndTheReturnsOwnReportAskForOnePlay() {
        server.startAnswer = { count, request -> FakeServer.started(count, request, link = "${folder(count)}film.mkv") }
        val session = playingFilm()
        val link = (states.last() as PlaybackState.Playing).playback.link.url
        val fromTheEnded = PlayerPoint(20_000, paused = true, link = link)
        val endedReports = "/api/v1/playbacks/p1/reports"
        server.reportAnswer = {
            session.comeBack()
            if (server.reportCalls.last().path == endedReports) ended() else ServerAnswer.Answer(204, "")
        }

        session.putAway()
        session.changed(fromTheEnded)
        session.changed(fromTheEnded)

        assertEquals(2, server.startRequests.size)
        assertEquals(listOf(endedReports), server.reportCalls.map { it.path })
    }

    @Test
    fun aRefusalOtherThanAnEndIsToldWhileAway() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "401") }
        val session = playingFilm()

        putAway(session)

        assertEquals(Action.SIGN_IN, (states.last() as PlaybackState.Refused).action)
    }

    @Test
    fun aConversionThatStoppedIsToldWhileAway() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "conversion-stopped") }
        val session = playingFilm()

        putAway(session)

        assertEquals(PlaybackState.ConversionStopped(20_000L), states.last())
    }

    @Test
    fun aPlayStillBeingAskedAsTheAppIsPutAwayIsReported() {
        lateinit var session: PlaybackSession
        server.duringStart = { session.putAway() }
        session = PlaybackSession(server, address, clock, PlaybackTarget("film"), { device }, { states.add(it) })
        session.start()

        passAMinute(session)

        assertEquals("/api/v1/playbacks/p1/reports", server.reportCalls.last().path)
    }

    @Test
    fun puttingAwayAgainAfterReturningWithoutAReportDoesNotKeepStaleEndedAway() {
        val session = playingFilm()
        putAway(session)

        server.reportAnswer = { ended() }
        passAMinute(session)
        assertEquals(2, server.reportCalls.size)

        // Return and immediately go away again before any new report is sent.
        session.comeBack()
        session.putAway()
        clock.now += 1_000
        session.tick(paused)

        // Because returning cleared endedAway, the playback is reported again rather than suppressed.
        assertEquals(3, server.reportCalls.size)
        assertEquals(1, server.startRequests.size)
    }
}
