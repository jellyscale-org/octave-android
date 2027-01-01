package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.AudioCapability
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val secret = "q3J8vX0bF2kT9mN4wZ7cH1sL6pR5yE8uA0dG3jK2nB4"

// The deliveries the contract publishes for Play.
private fun publishedDelivery(delivery: String) = Published.playbacks().filterValues { published ->
    published.getValue("delivery").jsonPrimitive.content == delivery
}

class PlaybackSessionTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock)
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address
    private val device = DeviceStatement(
        audio = listOf(AudioCapability("aac", 2)),
        delivery = listOf("file", "hls"),
        file = DeviceStatementFile(choosesAudio = true, containers = listOf("mkv")),
    )

    private fun session(target: PlaybackTarget = PlaybackTarget("film")) =
        PlaybackSession(server, address, clock, target, { device }, { states.add(it) })

    // The caller ticks once a second with where the player is.
    private fun passSeconds(session: PlaybackSession, count: Int, point: () -> PlayerPoint) {
        repeat(count) {
            clock.now += 1_000
            session.tick(point())
        }
    }

    private fun playing(index: Int = states.lastIndex) = states[index] as PlaybackState.Playing

    @Test
    fun playAsksForTheVersionFromThePlaceAndThePlayerGetsTheLinkAtTheServersAddress() {
        session(PlaybackTarget("film", versionId = "chosen", startMs = 2_712_000)).start()

        val request = server.startRequests.single()
        assertEquals("film", request.getValue("titleId").jsonPrimitive.content)
        assertEquals("chosen", request.getValue("versionId").jsonPrimitive.content)
        assertEquals(2_712_000, request.getValue("startMs").jsonPrimitive.int)
        assertEquals(
            listOf(JsonPrimitive("file"), JsonPrimitive("hls")),
            request.getValue("device").jsonObject.getValue("delivery").jsonArray,
        )
        val started = playing().playback
        assertEquals("https://films.example/api/stream/v1/playbacks/$secret/film.mkv", started.link.url)
        assertEquals(2_712_000L, started.playerStartMs)
        assertEquals("7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69", started.versionId)
        assertEquals("not-ready", started.chosen?.because)
        assertFalse(playing().startPaused)
    }

    @Test
    fun withNoPlaceOrVersionTheServerChooses() {
        session().start()

        val request = server.startRequests.single()
        assertNull(request["startMs"])
        assertNull(request["versionId"])
    }

    @Test
    fun aPlaybackIsReportedEvery10SecondsPlayingAndPausedWithItsPlace() {
        val session = session()
        session.start()
        var positionMs = 0L
        passSeconds(session, 30) {
            positionMs += 1_000
            PlayerPoint(positionMs, paused = false)
        }
        passSeconds(session, 30) { PlayerPoint(positionMs, paused = true) }

        assertEquals(
            listOf(10_000L, 20_000L, 30_000L, 40_000L, 50_000L, 60_000L),
            server.reportCalls.map { it.atMs },
        )
        assertTrue(server.reportCalls.all { it.path == "/api/v1/playbacks/p1/reports" })
        val bodies = server.reportBodies
        assertEquals(listOf(10_000, 20_000, 30_000, 30_000, 30_000, 30_000), bodies.map { it.getValue("positionMs").jsonPrimitive.int })
        assertEquals(listOf(false, false, false, true, true, true), bodies.map { it.getValue("paused").jsonPrimitive.content.toBoolean() })
    }

    @Test
    fun theServerCanAskForAnotherCadencePlayingAndPaused() {
        val asked = JsonObject(Published.playback + ("reportEveryMs" to JsonPrimitive(7_000)))
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, asked.toString()) }
        val session = session()
        session.start()
        var positionMs = 0L
        passSeconds(session, 14) {
            positionMs += 1_000
            PlayerPoint(positionMs, paused = false)
        }
        passSeconds(session, 14) { PlayerPoint(positionMs, paused = true) }

        assertEquals(listOf(7_000L, 14_000L, 21_000L, 28_000L), server.reportCalls.map { it.atMs })
        assertEquals(
            listOf(false, false, true, true),
            server.reportBodies.map { it.getValue("paused").jsonPrimitive.content.toBoolean() },
        )
    }

    @Test
    fun anOverlongCadenceUsesFortySecondsPlayingAndPaused() {
        val asked = JsonObject(
            Published.playback + mapOf(
                "reportEveryMs" to JsonPrimitive(60_000),
                "endsAfterSilenceMs" to JsonPrimitive(150_000),
            ),
        )
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, asked.toString()) }
        val session = session()
        session.start()
        passSeconds(session, 40) { PlayerPoint(1_000, paused = false) }
        passSeconds(session, 40) { PlayerPoint(1_000, paused = true) }

        assertEquals(listOf(40_000L, 80_000L), server.reportCalls.map { it.atMs })
        assertEquals(
            listOf(false, true),
            server.reportBodies.map { it.getValue("paused").jsonPrimitive.content.toBoolean() },
        )
    }

    @Test
    fun anOverlongCadenceUsesAThirdOfTheSilenceWhenThatIsShorter() {
        val asked = JsonObject(
            Published.playback + mapOf(
                "reportEveryMs" to JsonPrimitive(60_000),
                "endsAfterSilenceMs" to JsonPrimitive(95_000),
            ),
        )
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, asked.toString()) }
        val session = session()
        session.start()
        passSeconds(session, 64) { PlayerPoint(1_000, paused = false) }
        passSeconds(session, 36) { PlayerPoint(1_000, paused = true) }

        assertEquals(listOf(32_000L, 64_000L, 96_000L), server.reportCalls.map { it.atMs })
        assertEquals(
            listOf(false, false, true),
            server.reportBodies.map { it.getValue("paused").jsonPrimitive.content.toBoolean() },
        )
    }

    @Test
    fun aSeekPauseOrResumeNearTheCapTimesTheNextReportFromThatSend() {
        val asked = JsonObject(
            Published.playback + mapOf(
                "reportEveryMs" to JsonPrimitive(300_000),
                "endsAfterSilenceMs" to JsonPrimitive(300_000),
            ),
        )
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, asked.toString()) }
        val session = session()
        session.start()

        clock.now = 500
        session.changed(PlayerPoint(10_000, paused = false))
        passSeconds(session, 41) { PlayerPoint(11_000, paused = false) }
        val seekCalls = server.reportCalls.take(2).map { it.atMs }
        assertEquals(listOf(500L, 40_500L), seekCalls)
        assertTrue(seekCalls[1] - seekCalls[0] <= 41_000L)

        clock.now = 41_200
        session.changed(PlayerPoint(11_200, paused = true))
        passSeconds(session, 41) { PlayerPoint(11_200, paused = true) }
        val pauseCalls = server.reportCalls.takeLast(2).map { it.atMs }
        assertEquals(listOf(41_200L, 81_200L), pauseCalls)
        assertTrue(pauseCalls[1] - pauseCalls[0] <= 41_000L)

        clock.now = 82_700
        session.changed(PlayerPoint(11_200, paused = false))
        passSeconds(session, 41) { PlayerPoint(11_200, paused = false) }
        val resumeCalls = server.reportCalls.takeLast(2).map { it.atMs }
        assertEquals(listOf(82_700L, 122_700L), resumeCalls)
        assertTrue(resumeCalls[1] - resumeCalls[0] <= 41_000L)
    }

    // A report the server hardly answers is given up a tick before the next one is due, and the next one goes out on
    // time: a slow answer never stretches the cadence, paused included, and the reports never overlap.
    @Test
    fun aReportThatNeverAnswersLeavesTheNextOneOnTime() {
        // The app's report call spends the whole limit it was given before failing, as one the server hardly answers.
        fun hardlyAnswered(count: Int): ServerAnswer {
            if (count > 0) return ServerAnswer.Answer(204, "")
            clock.now += server.reportLimits.last()
            return ServerAnswer.NoAnswer
        }
        server.reportAnswer = ::hardlyAnswered
        val session = session()
        session.start()
        passSeconds(session, 11) { PlayerPoint(1_000, paused = false) }
        passSeconds(session, 10) { PlayerPoint(1_000, paused = true) }

        assertEquals(listOf(10_000L, 20_000L, 30_000L), server.reportCalls.map { it.atMs })
        assertTrue(server.reportBodies.last().getValue("paused").jsonPrimitive.content.toBoolean())
    }

    // Each report is given up before the next is due, however long the Play answer's cadence: a tick early, never under
    // half the cadence.
    @Test
    fun eachReportIsGivenUpBeforeTheNextIsDue() {
        listOf(10_000 to 9_000L, 1_000 to 500L, 40_000 to 39_000L).forEach { (askedEveryMs, limitMs) ->
            server.calls.clear()
            server.reportLimits.clear()
            clock.now = 0
            val asked = JsonObject(
                Published.playback + mapOf(
                    "reportEveryMs" to JsonPrimitive(askedEveryMs),
                    "endsAfterSilenceMs" to JsonPrimitive(150_000),
                ),
            )
            server.startAnswer = { _, _ -> ServerAnswer.Answer(201, asked.toString()) }
            val session = session()
            session.start()
            passSeconds(session, askedEveryMs / 1_000) { PlayerPoint(1_000, paused = false) }

            assertEquals("$askedEveryMs", listOf(limitMs), server.reportLimits)
        }
    }

    @Test
    fun badCadencesAreRaisedToTheOneSecondFloor() {
        listOf(500, 0, -1_000).forEach { askedEveryMs ->
            states.clear()
            server.calls.clear()
            clock.now = 0
            val asked = JsonObject(Published.playback + ("reportEveryMs" to JsonPrimitive(askedEveryMs)))
            server.startAnswer = { _, _ -> ServerAnswer.Answer(201, asked.toString()) }
            val session = session()
            session.start()
            passSeconds(session, 3) { PlayerPoint(1_000, paused = false) }

            assertEquals(
                "$askedEveryMs",
                listOf(1_000L, 2_000L, 3_000L),
                server.reportCalls.map { it.atMs },
            )
        }
    }

    @Test
    fun pausingReportsAtOnce() {
        val session = session()
        session.start()
        clock.now = 3_000
        session.changed(PlayerPoint(3_000, paused = true))

        assertEquals(listOf(3_000L), server.reportCalls.map { it.atMs })
        passSeconds(session, 12) { PlayerPoint(3_000, paused = true) }
        assertEquals(listOf(3_000L, 13_000L), server.reportCalls.map { it.atMs })
    }

    @Test
    fun aPlaybackTheServerEndedPlaysAgainFromTheViewersPlaceWithTheSameVersion() {
        server.reportAnswer = { count ->
            if (count == 0) FakeServer.refusal(reportsContract, "post", "410", "playback-ended") else ServerAnswer.Answer(204, "")
        }
        val session = session()
        session.start()
        passSeconds(session, 10) { PlayerPoint(42_500, paused = false) }

        assertEquals(listOf("p1"), server.ended)
        val again = server.startRequests[1]
        assertEquals(42_500, again.getValue("startMs").jsonPrimitive.int)
        assertEquals("7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69", again.getValue("versionId").jsonPrimitive.content)
        // No refusal is shown: the viewer sees only the film carry on from the new link. The restart is told, as no track
        // is known to play until the new playback comes.
        assertEquals(PlaybackState.Restarting, states[1])
        assertEquals(3, states.size)
        assertEquals(42_500L, playing(2).playback.playerStartMs)
        passSeconds(session, 10) { PlayerPoint(52_500, paused = false) }
        assertEquals("/api/v1/playbacks/p2/reports", server.reportCalls.last().path)
    }

    // The viewer leaves while a report is on its way, and its answer says the server ended the playback: nothing plays
    // again, and nothing more is reported, so the server keeps the last place it took.
    @Test
    fun aPlaybackTheServerEndedAsTheViewerLeftDoesNotPlayAgain() {
        lateinit var session: PlaybackSession
        server.reportAnswer = { count ->
            if (count == 0) session.leave()
            FakeServer.refusal(reportsContract, "post", "410", "playback-ended")
        }
        session = session()
        session.start()
        passSeconds(session, 10) { PlayerPoint(42_500, paused = false) }
        session.stop(43_000)

        assertEquals(1, server.startRequests.size)
        assertEquals(1, server.reportCalls.size)
        assertEquals(listOf("p1"), server.ended)
        assertEquals(1, states.size)
    }

    @Test
    fun aPlaybackTheServerKeepsEndingBeforeItIsSteadyPlaysAgainTwiceThenSaysWhy() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()
        passSeconds(session, 60) { PlayerPoint(1_000, paused = false) }

        assertEquals(3, server.startRequests.size)
        assertEquals(PlaybackState.Refused("playback-ended", Action.PLAY_AGAIN), states.last())

        // Try again is the viewer's own: it starts afresh.
        session.retry(paused = false)
        assertEquals(4, server.startRequests.size)
        assertEquals(PlaybackState.Starting, states[states.lastIndex - 1])
    }

    @Test
    fun aSteadyPlaybackPlaysAgainEachTimeTheServerEndsIt() {
        val ended = FakeServer.refusal(reportsContract, "post", "410", "playback-ended")
        // Each playback is taken three times, the last 30 s after it started, then ended.
        server.reportAnswer = { count -> if (count % 4 == 3) ended else ServerAnswer.Answer(204, "") }
        val session = session()
        session.start()
        passSeconds(session, 200) { PlayerPoint(1_000, paused = false) }

        assertEquals(6, server.startRequests.size)
        // Only plays and restarts: nothing fails.
        assertTrue(states.all { it is PlaybackState.Playing || it == PlaybackState.Restarting })
    }

    // The viewer's pick plays in a playback of its own, from where they are; the one before it ends.
    @Test
    fun aPickPlaysInANewPlaybackAskingForThatTrackOnly() {
        val session = session()
        session.start()
        session.chooseAudio("french", PlayerPoint(30_000, paused = true))

        assertNull(server.startRequests[0]["audioTrackId"])
        assertEquals("french", server.startRequests[1].getValue("audioTrackId").jsonPrimitive.content)
        assertEquals(30_000, server.startRequests[1].getValue("startMs").jsonPrimitive.int)
        assertEquals(listOf("p1"), server.ended)
        assertTrue(playing().startPaused)
    }

    // The server can't send the pick now: the playback playing goes on, unended, and the session says which track.
    @Test
    fun aPickTheServerCantSendKeepsThePlaybackAndSaysSo() {
        server.startAnswer = { count, request ->
            if (request["audioTrackId"] != null) unavailable() else FakeServer.started(count, request)
        }
        val session = session()
        session.start()
        session.chooseAudio("french", PlayerPoint(30_000, paused = false))

        assertEquals(PlaybackState.AudioRefused("french"), states.last())
        assertTrue(server.ended.isEmpty())
        passSeconds(session, 10) { PlayerPoint(40_000, paused = false) }
        assertEquals("/api/v1/playbacks/p1/reports", server.reportCalls.last().path)
    }

    // The pick holds when the server ends the playback; once the server can't send it, the film plays again with the
    // server's own choice, the session saying which track it couldn't send, and later Plays ask for none.
    @Test
    fun aPickTheServerCanNoLongerSendOnARestartGivesWayToTheServersChoice() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        server.startAnswer = { count, request ->
            if (count >= 2 && request["audioTrackId"] != null) unavailable() else FakeServer.started(count, request)
        }
        val session = session()
        session.start()
        session.chooseAudio("french", PlayerPoint(30_000, paused = false))
        passSeconds(session, 10) { PlayerPoint(40_000, paused = false) }

        val asked = server.startRequests.map { it["audioTrackId"]?.jsonPrimitive?.content }
        assertEquals(listOf(null, "french", "french", null), asked)
        assertEquals(PlaybackState.AudioRefused("french"), states[states.lastIndex - 1])
        assertTrue(states.last() is PlaybackState.Playing)
        assertEquals(listOf("p1", "p2"), server.ended)
    }

    // A pick whose Play fails for any other reason ends the film as a failed Play does, and Try again asks for the
    // same track.
    @Test
    fun aPickWhosePlayFailsIsAskedForAgainByTryAgain() {
        server.startAnswer = { count, request ->
            if (count == 1) ServerAnswer.NoAnswer else FakeServer.started(count, request)
        }
        val session = session()
        session.start()
        session.chooseAudio("french", PlayerPoint(30_000, paused = false))
        assertEquals(PlaybackState.Failed, states.last())
        assertEquals(listOf("p1"), server.ended)

        session.retry(paused = false)
        assertEquals("french", server.startRequests.last().getValue("audioTrackId").jsonPrimitive.content)
        assertTrue(states.last() is PlaybackState.Playing)
    }

    // A pick is of a track of one version: when Try again lets the server choose the version, it asks for no track.
    @Test
    fun tryAgainAfterTheAppIsOutOfDateAsksForNoPick() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "film-gone") }
        val session = session()
        session.start()
        session.chooseAudio("french", PlayerPoint(5_000, paused = false))
        passSeconds(session, 10) { PlayerPoint(5_000, paused = false) }
        assertEquals(PlaybackState.Refused("film-gone", Action.RELOAD), states.last())

        session.retry(paused = false)
        assertNull(server.startRequests.last()["audioTrackId"])
        assertNull(server.startRequests.last()["versionId"])
    }

    private fun unavailable() = FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")

    @Test
    fun tryAgainAfterARefusalSayingTheAppIsOutOfDateLetsTheServerChooseTheVersion() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "film-gone") }
        val session = session(PlaybackTarget("film", versionId = "chosen"))
        session.start()
        passSeconds(session, 10) { PlayerPoint(5_000, paused = false) }
        assertEquals(PlaybackState.Refused("film-gone", Action.RELOAD), states.last())
        passSeconds(session, 60) { PlayerPoint(5_000, paused = false) }
        assertEquals(1, server.reportCalls.size)

        session.retry(paused = true)
        assertEquals("chosen", server.startRequests[0].getValue("versionId").jsonPrimitive.content)
        assertNull(server.startRequests[1]["versionId"])
        assertEquals(5_000, server.startRequests[1].getValue("startMs").jsonPrimitive.int)
        assertTrue(playing().startPaused)
    }

    @Test
    fun aFileChangedMidFilmReportsThePlaceWithoutRestarting() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "film-changed") }
        val session = session()
        session.start()
        passSeconds(session, 10) { PlayerPoint(12_000, paused = false) }

        assertEquals(1, server.startRequests.size)
        assertEquals(PlaybackState.FilmChanged(12_000L), states.last())
    }

    @Test
    fun aReportTheServerCannotTakeYetIsSentAgainWhenNextDue() {
        server.reportAnswer = { count -> if (count == 0) FakeServer.refusal(reportsContract, "post", "503") else ServerAnswer.NoAnswer }
        val session = session()
        session.start()
        passSeconds(session, 30) { PlayerPoint(1_000, paused = false) }

        assertEquals(listOf(10_000L, 20_000L, 30_000L), server.reportCalls.map { it.atMs })
        assertEquals(1, states.size)
        assertTrue(server.ended.isEmpty())
    }

    @Test
    fun aReportRefusedAsAnInvalidRequestKeepsTheFilmPlayingAndReportsGoOn() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "400") }
        val session = session()
        session.start()
        passSeconds(session, 30) { PlayerPoint(1_000, paused = false) }
        session.changed(PlayerPoint(2_000, paused = true))

        assertEquals(listOf(10_000L, 20_000L, 30_000L, 30_000L), server.reportCalls.map { it.atMs })
        assertEquals(1, states.size)
        assertEquals(1, server.startRequests.size)
        assertTrue(server.ended.isEmpty())
    }

    @Test
    fun everyRefusalOfPlayIsShownWithItsReasonAndActionAndLeavesNothingToEnd() {
        val refusals = Published.statuses(playbacksContract, "post").filter { it != "201" }.flatMap { status ->
            Published.examples(playbacksContract, "post", status).keys.map { name -> status to name }
        }
        assertTrue(refusals.size >= 10)
        refusals.forEach { (status, name) ->
            states.clear()
            server.startAnswer = { _, _ -> FakeServer.refusal(playbacksContract, "post", status, name) }
            val session = session()
            session.start()
            passSeconds(session, 15) { PlayerPoint(0, paused = false) }

            val refusal = states.single() as PlaybackState.Refused
            val published = Json.parseToJsonElement(Published.example(playbacksContract, "post", status, name)).jsonObject
            assertEquals(published.getValue("reason").jsonPrimitive.content, refusal.reason)
            assertEquals(published.getValue("action").jsonPrimitive.content, refusal.action.wire)
        }
        assertTrue(server.ended.isEmpty())
        assertTrue(server.reportCalls.isEmpty())
    }

    @Test
    fun everyPublishedPlaybackTheTvTakesPlaysItsLinkFromItsPlace() {
        val playbacks = publishedDelivery("file")
        assertTrue(playbacks.isNotEmpty())
        playbacks.forEach { (name, published) ->
            states.clear()
            server.startAnswer = { _, _ -> ServerAnswer.Answer(201, published.toString()) }
            session().start()

            val started = playing().playback
            val link = published.getValue("link").jsonPrimitive.content
            assertEquals(name, "https://films.example$link", started.link.url)
            val fromMs = published.getValue("startMs").jsonPrimitive.long - published.getValue("fileStartMs").jsonPrimitive.long
            assertEquals(name, fromMs, started.playerStartMs)
        }
        assertTrue(server.ended.isEmpty())
    }

    @Test
    fun everyPublishedHlsPlaybackPlaysItsPlaylistFromItsStreamPlaceAndReportsOnTheVersionsClock() {
        val streams = publishedDelivery("hls")
        assertTrue(streams.isNotEmpty())
        streams.forEach { (name, published) ->
            states.clear()
            server.calls.clear()
            clock.now = 0
            server.startAnswer = { _, _ -> ServerAnswer.Answer(201, published.toString()) }
            val session = session()
            session.start()

            val started = playing().playback
            val link = published.getValue("link").jsonPrimitive.content
            assertEquals(name, "https://films.example$link", started.link.url)
            val startMs = published.getValue("startMs").jsonPrimitive.long
            val streamStartMs = published.getValue("streamStartMs").jsonPrimitive.long
            assertEquals(name, maxOf(0L, startMs - streamStartMs), started.playerStartMs)
            assertTrue(name, server.ended.isEmpty())

            // Ten seconds playing: one report, at the version's place the player is at.
            passSeconds(session, 10) { PlayerPoint(started.playerStartMs + 10_000, paused = false) }
            assertEquals(name, listOf(10_000L), server.reportCalls.map { it.atMs })
            assertEquals(name, startMs + 10_000, server.reportBodies.single().getValue("positionMs").jsonPrimitive.int.toLong())

            // Paused, the next report is due at the server's cadence, still on the version's clock.
            passSeconds(session, 10) { PlayerPoint(started.playerStartMs + 10_000, paused = true) }
            assertEquals(name, listOf(10_000L, 20_000L), server.reportCalls.map { it.atMs })
            assertEquals(name, startMs + 10_000, server.reportBodies.last().getValue("positionMs").jsonPrimitive.int.toLong())
            assertTrue(name, server.ended.isEmpty())

            // Leaving: the last report says where the viewer was, on the version's clock, then it ends.
            session.stop(started.playerStartMs + 20_000, started.link.url)
            assertEquals(name, startMs + 20_000, server.reportBodies.last().getValue("positionMs").jsonPrimitive.int.toLong())
            assertEquals(name, listOf(published.getValue("id").jsonPrimitive.content), server.ended)
        }
    }

    // A move or stop sampled from the player a restart replaced is on that playback's clock: with a different
    // stream zero it must not be applied to the new playback.
    @Test
    fun aSampleFromAReplacedPlaybackIsNotAppliedToItsReplacement() {
        val stream = JsonObject(
            publishedDelivery("hls").values.first() +
                mapOf(
                    "id" to JsonPrimitive("p2"),
                    "startMs" to JsonPrimitive(60_000),
                    "streamStartMs" to JsonPrimitive(5_000),
                ),
        )
        server.startAnswer = { count, request ->
            if (count == 0) FakeServer.started(count, request) else ServerAnswer.Answer(201, stream.toString())
        }
        server.reportAnswer = { count ->
            if (count == 0) FakeServer.refusal(reportsContract, "post", "410", "playback-ended") else ServerAnswer.Answer(204, "")
        }
        val session = session()
        session.start()
        val fileLink = playing().playback.link.url
        passSeconds(session, 10) { PlayerPoint(10_000, paused = false, link = fileLink) }
        val streamLink = playing().playback.link.url
        assertEquals(55_000L, playing().playback.playerStartMs)

        // The old player's queued move reports nothing and moves nothing.
        val reportsWhenReplaced = server.reportCalls.size
        session.changed(PlayerPoint(99_000, paused = true, link = fileLink))
        assertEquals(reportsWhenReplaced, server.reportCalls.size)

        // The new player's own move reports on the new playback's clock.
        session.changed(PlayerPoint(56_000, paused = true, link = streamLink))
        assertEquals(61_000, server.reportBodies.last().getValue("positionMs").jsonPrimitive.int)

        // A stop sampled from the old player ends the new playback at its own known place, not the old sample's.
        session.stop(99_000, fileLink)
        assertEquals(61_000, server.reportBodies.last().getValue("positionMs").jsonPrimitive.int)
        assertEquals(listOf("p1", "p2"), server.ended)
    }

    @Test
    fun anHlsPlaybackAskedToStartBeforeTheStreamStartsAtThePlayersZero() {
        val beforeStream = JsonObject(
            publishedDelivery("hls").values.first() +
                mapOf("startMs" to JsonPrimitive(10), "streamStartMs" to JsonPrimitive(42)),
        )
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, beforeStream.toString()) }
        session().start()

        assertEquals(0L, playing().playback.playerStartMs)
    }

    @Test
    fun aPlaybackInADeliveryThisReleaseDoesNotKnowIsEndedAndSaidSo() {
        val unknown = JsonObject(Published.playback + ("delivery" to JsonPrimitive("dash")))
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, unknown.toString()) }
        session().start()

        assertEquals(PlaybackState.UnknownDelivery, states.single())
        assertEquals(listOf(unknown.getValue("id").jsonPrimitive.content), server.ended)
    }

    @Test
    fun aKnownDeliveryNamingTheWrongKindOfLinkIsEndedAndFailsPlay() {
        // An hls delivery naming a film file is not a playlist.
        val wrongKind = JsonObject(
            publishedDelivery("hls").values.first() +
                mapOf("link" to Published.playback.getValue("link")),
        )
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, wrongKind.toString()) }
        session().start()

        assertEquals(PlaybackState.Failed, states.single())
        assertEquals(listOf(wrongKind.getValue("id").jsonPrimitive.content), server.ended)
    }

    @Test
    fun anAnswerTheContractDoesNotDescribeFailsPlayWithoutACrash() {
        val answers = listOf(
            ServerAnswer.NoAnswer,
            ServerAnswer.Answer(201, "{\"id\":\"p1\"}"),
            ServerAnswer.Answer(200, "not json"),
            ServerAnswer.Answer(302, ""),
            ServerAnswer.Answer(500, "{\"action\":\"retry\",\"reason\":\"failed\",\"service\":\"another\"}"),
        )
        answers.forEach { answer ->
            states.clear()
            server.startAnswer = { _, _ -> answer }
            session().start()
            assertEquals(listOf(PlaybackState.Failed), states)
        }
    }

    @Test
    fun tryAgainBeforePlayIsAskedStartsNothingAndPlayIsAskedOnce() {
        val session = session()
        session.retry(paused = false)
        assertTrue(server.calls.isEmpty())

        session.start()
        assertEquals(1, server.startRequests.size)
        assertEquals(1, states.size)
    }

    @Test
    fun aRedirectIsAnErrorEvenWhenItsBodyReadsAsARefusal() {
        val redirected = ServerAnswer.Answer(302, Published.example(reportsContract, "post", "410", "playback-ended"))
        server.startAnswer = { _, _ -> redirected }
        session().start()
        assertEquals(listOf(PlaybackState.Failed), states)

        states.clear()
        server.startAnswer = { count, request -> FakeServer.started(count, request) }
        server.reportAnswer = { redirected }
        val session = session()
        session.start()
        passSeconds(session, 20) { PlayerPoint(1_000, paused = false) }
        // Not taken as the server ending the playback: nothing starts again, and the next report goes when due.
        assertEquals(2, server.startRequests.size)
        assertEquals(listOf(10_000L, 20_000L), server.reportCalls.map { it.atMs })
        assertEquals(1, states.size)
    }

    @Test
    fun aPlaybackWithNoIdFailsAndIsNeverReportedOrEnded() {
        val noId = JsonObject(Published.playback + ("id" to JsonPrimitive(""))).toString()
        server.startAnswer = { _, _ -> ServerAnswer.Answer(201, noId) }
        val session = session()
        session.start()
        passSeconds(session, 20) { PlayerPoint(1_000, paused = false) }
        session.stop(1_000)

        assertEquals(listOf(PlaybackState.Failed), states)
        assertEquals(listOf(startPath), server.calls.map { it.path })
    }

    @Test
    fun leavingSendsTheLastReportThenEndsThePlaybackAndNothingAfter() {
        val session = session()
        session.start()
        clock.now = 4_000
        session.stop(12_000)

        assertEquals(listOf("POST", "POST", "DELETE"), server.calls.map { it.method })
        val last = server.reportBodies.single()
        assertEquals(12_000, last.getValue("positionMs").jsonPrimitive.int)
        assertEquals("true", last.getValue("paused").jsonPrimitive.content)
        assertEquals(listOf("p1"), server.ended)

        passSeconds(session, 60) { PlayerPoint(12_000, paused = false) }
        session.retry(paused = false)
        session.start()
        assertEquals(3, server.calls.size)
        assertEquals(1, states.size)
    }

    @Test
    fun leavingWhilePlayIsAskedEndsThePlaybackItsAnswerBringsAndPlaysNothing() {
        val session = session()
        server.duringStart = { session.stop(null) }
        session.start()

        assertEquals(listOf("p1"), server.ended)
        assertTrue(states.isEmpty())
        assertTrue(server.reportCalls.isEmpty())
    }

    // The player gave up waiting: the server hears the place, paused, and the playback ends; nothing more is reported
    // or played until Try again, which plays from that place.
    @Test
    fun stoppingHereReportsThePlacePausedEndsThePlaybackAndTryAgainPlaysFromThere() {
        val session = session()
        session.start()
        session.halt()
        session.stopHere(PlayerPoint(20_000, paused = true))

        val last = server.reportBodies.single()
        assertEquals(20_000, last.getValue("positionMs").jsonPrimitive.int)
        assertEquals("true", last.getValue("paused").jsonPrimitive.content)
        assertEquals(listOf("p1"), server.ended)
        passSeconds(session, 60) { PlayerPoint(20_000, paused = false) }
        assertEquals(1, server.reportCalls.size)
        assertEquals(1, states.size)

        session.retry(paused = false)
        assertEquals(PlaybackState.Starting, states[1])
        assertEquals(20_000, server.startRequests.last().getValue("startMs").jsonPrimitive.int)
        assertEquals(20_000L, playing().playback.playerStartMs)
    }

    // The start gave up before Play was answered: the playback its answer brings is ended and nothing plays behind
    // the message; Try again asks again.
    @Test
    fun stoppingWhilePlayIsAskedEndsThePlaybackItsAnswerBringsAndTryAgainAsksAgain() {
        val session = session()
        server.duringStart = { session.halt() }
        session.start()
        server.duringStart = {}
        session.stopHere(PlayerPoint(null, paused = true))

        assertEquals(listOf("p1"), server.ended)
        assertTrue(states.isEmpty())
        assertTrue(server.reportCalls.isEmpty())

        session.retry(paused = false)
        assertEquals(2, server.startRequests.size)
        assertTrue(states.last() is PlaybackState.Playing)
        assertEquals(listOf("p1"), server.ended)
    }

    @Test
    fun checkDeliveryAnswersTrueOnlyForAValidDeliveryAnswerBeforeEnding() {
        val session = session()
        assertFalse(session.checkDelivery())

        session.start()
        server.deliveryAnswer = { ServerAnswer.Answer(200, Published.example("/api/{version}/playbacks/{playbackId}/delivery", "get", "200")) }
        assertTrue(session.checkDelivery())
        assertEquals(listOf(DELIVERY_CHECK_LIMIT_MS), server.getLimits)
        assertEquals("/api/v1/playbacks/p1/delivery", server.calls.last().path)

        server.deliveryAnswer = { ServerAnswer.NoAnswer }
        assertFalse(session.checkDelivery())

        server.deliveryAnswer = { ServerAnswer.Answer(503, "") }
        assertFalse(session.checkDelivery())

        server.deliveryAnswer = { ServerAnswer.Answer(200, "not-json") }
        assertFalse(session.checkDelivery())

        session.halt()
        session.stopHere(PlayerPoint(20_000, paused = true))
        server.deliveryAnswer = { ServerAnswer.Answer(200, Published.example("/api/{version}/playbacks/{playbackId}/delivery", "get", "200")) }
        assertFalse(session.checkDelivery())
    }

    @Test
    fun aLinkOutsideOnePlaybacksFolderAtTheServersAddressIsNeverPlayedAndItsPlaybackEnds() {
        val links = listOf(
            "https://elsewhere.example/api/stream/v1/playbacks/$secret/film.mkv",
            "//elsewhere.example/api/stream/v1/playbacks/$secret/film.mkv",
            "http://films.example/api/stream/v1/playbacks/$secret/film.mkv",
            "https://films.example:8443/api/stream/v1/playbacks/$secret/film.mkv",
            "https://user@films.example/api/stream/v1/playbacks/$secret/film.mkv",
            "/api/v1/me",
            "/api/stream/v1/playbacks/$secret/../../../v1/me",
            "/api/stream/v1/playbacks/$secret/%2e%2e/film.mkv",
            "/api/stream/v1/playbacks/$secret/film.mkv?token=secret",
            "/api/stream/v1/playbacks/$secret/film.mkv#t=10",
            "/api/stream/v1/playbacks/short/film.mkv",
            "https://elsewhere.example/api/stream/v1/playbacks/$secret/main.m3u8",
            "/api/stream/v1/playbacks/$secret/main.m3u8?token=secret",
            "/api/stream/v1/playbacks/$secret/stream/index.m3u8",
            "",
        )
        links.forEach { link ->
            states.clear()
            server.startAnswer = { count, request -> FakeServer.started(count, request, link) }
            session().start()
            assertEquals(link, listOf(PlaybackState.Failed), states)
        }
        assertEquals(links.size, server.ended.size)

        // The same guard applies to a playlist link: an hls answer naming anything but this playback's
        // playlist at the server's address is never played.
        val playlistLinks = listOf(
            "https://elsewhere.example/api/stream/v1/playbacks/$secret/main.m3u8",
            "//elsewhere.example/api/stream/v1/playbacks/$secret/main.m3u8",
            "http://films.example/api/stream/v1/playbacks/$secret/main.m3u8",
            "https://films.example:8443/api/stream/v1/playbacks/$secret/main.m3u8",
            "https://user@films.example/api/stream/v1/playbacks/$secret/main.m3u8",
            "/api/stream/v1/playbacks/$secret/main.m3u8?token=secret",
            "/api/stream/v1/playbacks/$secret/main.m3u8#t=10",
            "/api/stream/v1/playbacks/$secret/%2e%2e/main.m3u8",
            "/api/stream/v1/playbacks/$secret/stream/index.m3u8",
            "/api/stream/v1/playbacks/$secret/film.mkv",
            "",
        )
        val endedBefore = server.ended.size
        playlistLinks.forEach { link ->
            states.clear()
            server.startAnswer = { count, request -> FakeServer.started(count, request, link, delivery = "hls") }
            session().start()
            assertEquals(link, listOf(PlaybackState.Failed), states)
        }
        assertEquals(endedBefore + playlistLinks.size, server.ended.size)
    }

    @Test
    fun theMediaLinkIsNeverPrinted() {
        session().start()

        val answer = FakeServer.started(0, server.startRequests.single())
        val point = PlayerPoint(0, paused = false, link = playing().playback.link.url)
        val printed = listOf(states.last(), playing().playback, playing().playback.link, point, answer).joinToString()
        assertFalse(printed.contains(secret))
        assertFalse(printed.contains("/api/stream/"))
    }

    @Test
    fun aPlayerErrorOnAPlaybackTheServerEndedPlaysAgainFromThePlace() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()
        session.playerFailed(PlayerPoint(20_000, paused = false))

        assertEquals(listOf("p1"), server.ended)
        assertEquals(20_000, server.startRequests[1].getValue("startMs").jsonPrimitive.int)
        assertEquals(listOf(PlaybackState.Restarting), states.filterNot { it is PlaybackState.Playing })
        assertEquals(3, states.size)
    }

    @Test
    fun aPlayerErrorOnALivePlaybackEndsItAndFails() {
        val session = session()
        session.start()
        session.playerFailed(PlayerPoint(20_000, paused = false))

        assertEquals(listOf("p1"), server.ended)
        assertEquals(PlaybackState.Failed, states.last())
        assertEquals(1, server.startRequests.size)
        passSeconds(session, 60) { PlayerPoint(20_000, paused = false) }
        assertEquals(1, server.reportCalls.size)
    }

    @Test
    fun aPictureDecoderErrorOnALivePlaybackNamesTheVersionAndHowItsPictureWasSent() {
        val session = session()
        session.start()
        session.playerFailed(PlayerPoint(20_000, paused = false), onPicture = true)

        assertEquals(PlaybackState.PictureFailed(versionId = "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69", picture = "as-it-is"), states.last())
        assertEquals(listOf("p1"), server.ended)
    }

    @Test
    fun aPictureDecoderErrorOnAPlaybackTheServerEndedIsNotHeldAgainstTheDevice() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()
        session.playerFailed(PlayerPoint(20_000, paused = false), onPicture = true)

        assertEquals(listOf(PlaybackState.Restarting), states.filterNot { it is PlaybackState.Playing })
    }

    @Test
    fun aPictureDecoderErrorTheServerDidNotAnswerForIsNotHeldAgainstTheDevice() {
        server.reportAnswer = { ServerAnswer.NoAnswer }
        val session = session()
        session.start()
        session.playerFailed(PlayerPoint(20_000, paused = false), onPicture = true)

        assertEquals(PlaybackState.Failed, states.last())
    }

    // The player opens an MPEG-TS file at 0, and any other at the file's own clock.
    @Test
    fun aFilesLateClockCountsInEveryPlace() {
        assertPlacesOnALateClock("video/mp2t", playerStartMs = 60_000, reportedMs = 71_000)
        assertPlacesOnALateClock("video/x-matroska", playerStartMs = 61_000, reportedMs = 70_000)
        assertPlacesOnALateClock("video/mp4", playerStartMs = 61_000, reportedMs = 70_000)
    }

    // The player goes to a late file's first picture by itself, and a start there is no place to have resumed at.
    @Test
    fun aLateFileFromItsBeginningStartsAtThePlayersZero() {
        server.startAnswer = { count, request -> lateFile("video/x-matroska", FakeServer.started(count, request)) }
        session(PlaybackTarget("film", startMs = 1_000)).start()
        assertEquals(0L, playing().playback.playerStartMs)
    }

    private fun lateFile(mimeType: String, started: ServerAnswer): ServerAnswer {
        val answer = started as ServerAnswer.Answer
        val changes = mapOf("fileStartMs" to JsonPrimitive(1_000), "mimeType" to JsonPrimitive(mimeType))
        return ServerAnswer.Answer(201, JsonObject(Json.parseToJsonElement(answer.body).jsonObject + changes).toString())
    }

    // A file whose clock starts at 1 s, started at 61 s and paused with the player at 70 s.
    private fun assertPlacesOnALateClock(mimeType: String, playerStartMs: Long, reportedMs: Int) {
        server.startAnswer = { count, request -> lateFile(mimeType, FakeServer.started(count, request)) }
        val session = session(PlaybackTarget("film", startMs = 61_000))
        session.start()
        assertEquals(mimeType, playerStartMs, playing().playback.playerStartMs)

        session.changed(PlayerPoint(70_000, paused = true))
        assertEquals(mimeType, reportedMs, server.reportBodies.last().getValue("positionMs").jsonPrimitive.int)
    }
}
