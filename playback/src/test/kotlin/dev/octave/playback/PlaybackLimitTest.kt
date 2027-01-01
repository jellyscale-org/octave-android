package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// What Play sends under the viewer's picture limit, and when it offers to play without it.
class PlaybackLimitTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock)
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address
    private val device = DeviceStatement(delivery = listOf("file"), file = DeviceStatementFile(containers = listOf("mkv")))
    private var limit: PictureLimit? = PictureLimit.UpTo720

    private fun session(target: PlaybackTarget = PlaybackTarget("film")) =
        PlaybackSession(server, address, clock, target, { device }, { states.add(it) }, limit = { limit })

    private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull

    private fun JsonObject.box(): Pair<Int, Int>? = get("maxPicture")?.jsonObject?.let {
        it.getValue("width").jsonPrimitive.int to it.getValue("height").jsonPrimitive.int
    }

    private fun sent(name: String) = server.startRequests.map { it.text(name) }

    private fun last() = server.startRequests.last()

    private fun playing(count: Int, request: JsonObject, versionId: String = "server-choice"): ServerAnswer {
        val started = FakeServer.started(count, request) as ServerAnswer.Answer
        val playback = Json.parseToJsonElement(started.body).jsonObject
        return ServerAnswer.Answer(201, JsonObject(playback + ("versionId" to JsonPrimitive(versionId))).toString())
    }

    private fun refusal(
        status: Int,
        reason: String,
        action: String,
        playsWithout: String? = null,
    ): ServerAnswer {
        val extra = playsWithout?.let { ""","playsWithout":$it""" }.orEmpty()
        return ServerAnswer.Answer(status, """{"service":"jellyscale","reason":"$reason","action":"$action"$extra}""")
    }

    @Test
    fun withNoLimitAPlaySendsNeitherMaxPictureNorMaxBitrate() {
        limit = null

        session().start()

        assertNull(last()["maxPicture"])
        assertNull(last()["maxBitrate"])
        assertEquals(listOf(startPath), server.calls.map { it.path })
    }

    @Test
    fun underALimitAPlaySendsOnlyMaxPictureAndNoExtraCalls() {
        session(PlaybackTarget("film", startMs = 90_000)).start()

        assertEquals(1280 to 720, last().box())
        assertNull(last()["maxBitrate"])
        assertNull(last()["versionId"])
        assertNull(last()["renditionId"])
        assertEquals("90000", last().text("startMs"))
        assertEquals(listOf(startPath), server.calls.map { it.path })
    }

    @Test
    fun aVersionNotPickedByHandIsNotNamedUnderALimit() {
        session(PlaybackTarget("film", versionId = "uhd", versionPicked = false)).start()

        assertEquals(1280 to 720, last().box())
        assertNull(last()["versionId"])
    }

    @Test
    fun aVersionPickedByHandIsNamedAndKeptAcrossLimitChanges() {
        server.startAnswer = { count, request -> playing(count, request, versionId = "uhd") }
        val session = session(PlaybackTarget("film", versionId = "uhd", versionPicked = true))
        session.start()

        limit = PictureLimit.UpTo1080
        session.relimit(PlayerPoint(25_000, paused = false))

        assertEquals(listOf("uhd", "uhd"), sent("versionId"))
        assertEquals(listOf(1280 to 720, 1920 to 1080), server.startRequests.map { it.box() })
        assertTrue(server.startRequests.all { it["maxBitrate"] == null })
    }

    @Test
    fun switchingFromNoLimitToALimitWithoutPickingClearsTheVersionId() {
        limit = null
        server.startAnswer = { count, request -> playing(count, request, versionId = "uhd") }
        val session = session()
        session.start()

        limit = PictureLimit.UpTo1080
        session.relimit(PlayerPoint(30_000, paused = false))

        assertEquals(listOf(null, null), sent("versionId"))
        assertEquals(listOf(null, 1920 to 1080), server.startRequests.map { it.box() })
    }

    @Test
    fun aVersionTheLimitChoseIsNotShownAsOneTheViewerAskedFor() {
        server.startAnswer = { count, request -> playing(count, request, versionId = "hd") }

        session().start()

        val started = (states.last() as PlaybackState.Playing).playback
        assertNull(started.chosen)
        assertEquals(PictureLimit.UpTo720, started.limit)
    }

    @Test
    fun playsWithoutExactlyMaxPictureOffersPlayWithoutTheLimit() {
        server.startAnswer = { _, _ -> refusal(422, "picture-limit-not-met", "choose-another", """["maxPicture"]""") }

        session().start()

        assertEquals(PlaybackState.LimitNotMet(PictureLimit.UpTo720, largerPicked = false), states.last())
    }

    @Test
    fun playsWithoutMaxPictureForAPickedVersionMarksLargerPicked() {
        server.startAnswer = { _, _ -> refusal(422, "picture-limit-not-met", "choose-another", """["maxPicture"]""") }

        session(PlaybackTarget("film", versionId = "uhd", versionPicked = true)).start()

        assertEquals(PlaybackState.LimitNotMet(PictureLimit.UpTo720, largerPicked = true), states.last())
    }

    @Test
    fun otherRefusalsAndNonExactPlaysWithoutKeepTheirUsualRefusalState() {
        val cases = listOf(
            refusal(422, "picture-limit-not-met", "choose-another", """["maxPicture","maxBitrate"]""") to
                PlaybackState.Refused("picture-limit-not-met", Action.CHOOSE_ANOTHER),
            refusal(422, "picture-limit-not-met", "choose-another", """["maxBitrate"]""") to
                PlaybackState.Refused("picture-limit-not-met", Action.CHOOSE_ANOTHER),
            refusal(422, "picture-limit-not-met", "choose-another", """[]""") to
                PlaybackState.Refused("picture-limit-not-met", Action.CHOOSE_ANOTHER),
            refusal(422, "picture-limit-not-met", "choose-another", playsWithout = null) to
                PlaybackState.Refused("picture-limit-not-met", Action.CHOOSE_ANOTHER),
            refusal(503, "machines-busy", "retry", playsWithout = null) to
                PlaybackState.Refused("machines-busy", Action.RETRY),
            refusal(422, "machines-too-slow", "choose-another", playsWithout = null) to
                PlaybackState.Refused("machines-too-slow", Action.CHOOSE_ANOTHER),
        )
        for ((answer, expected) in cases) {
            states.clear()
            server.startAnswer = { _, _ -> answer }
            session().start()
            assertEquals(expected, states.last())
        }
    }

    @Test
    fun playingWithoutTheLimitKeepsThePlaceAndLastsForThatPlay() {
        server.startAnswer = { _, _ -> refusal(422, "picture-limit-not-met", "choose-another", """["maxPicture"]""") }
        val session = session(PlaybackTarget("film", startMs = 90_000))
        session.start()

        server.startAnswer = { count, request -> FakeServer.started(count, request) }
        session.playWithoutLimit()
        session.retry(paused = false)
        // A later Try again in the same play stays without it.
        session.retry(paused = false)

        assertEquals(listOf(1280 to 720, null, null), server.startRequests.map { it.box() })
        assertTrue(server.startRequests.all { it["maxBitrate"] == null })
        assertEquals("90000", last().text("startMs"))
    }

    @Test
    fun changingTheLimitPlaysAgainFromTheSamePlaceAndRemovingItLeavesTheChoiceToTheServer() {
        limit = PictureLimit.UpTo1080
        server.startAnswer = { count, request -> playing(count, request, versionId = "hd") }
        val session = session()
        session.start()

        limit = null
        session.relimit(PlayerPoint(42_000, paused = true))

        assertEquals(listOf(null, null), sent("versionId"))
        assertEquals(listOf(1920 to 1080, null), server.startRequests.map { it.box() })
        assertNull(last()["maxBitrate"])
        assertEquals("42000", last().text("startMs"))
        assertEquals(listOf("p1"), server.ended)
        assertTrue((states.last() as PlaybackState.Playing).startPaused)
    }

    @Test
    fun theLimitHoldsAcrossRetriesTrackChangesAndRelimitAndAPickedTrackKeepsItsVersion() {
        limit = PictureLimit.UpTo1080
        server.startAnswer = { count, request -> playing(count, request, versionId = "uhd") }
        val session = session()
        session.start()

        session.chooseAudio("fr", PlayerPoint(50_000, paused = false))
        assertEquals(1920 to 1080, last().box())
        assertEquals("fr", last().text("audioTrackId"))
        assertEquals("uhd", last().text("versionId"))

        session.chooseSubtitles("sub-fr", PlayerPoint(55_000, paused = false))
        assertEquals(1920 to 1080, last().box())
        assertEquals("sub-fr", last().text("subtitleTrackId"))
        assertEquals("fr", last().text("audioTrackId"))
        assertEquals("uhd", last().text("versionId"))

        limit = PictureLimit.UpTo720
        session.relimit(PlayerPoint(60_000, paused = false))
        assertEquals(1280 to 720, last().box())
        assertEquals("fr", last().text("audioTrackId"))
        assertEquals("uhd", last().text("versionId"))
        assertEquals("60000", last().text("startMs"))

        session.retry(paused = false)
        assertEquals(1280 to 720, last().box())
        assertTrue(server.startRequests.all { it["maxBitrate"] == null })
    }

    @Test
    fun theLimitHoldsAfterTheServerMovesTheFilmToAnotherVersion() {
        limit = PictureLimit.UpTo1080
        server.startAnswer = { count, request -> playing(count, request, versionId = "v1") }
        val session = session()
        session.start()
        val link = (states.last() as PlaybackState.Playing).playback.link.url

        server.reportAnswer = { ServerAnswer.Answer(204, "", deliveryRevision = "1") }
        server.deliveryAnswer = {
            ServerAnswer.Answer(
                200,
                """{"revision":1,"versionId":"v2","selectedAudioTrackId":"moved-audio",""" +
                    """"how":{"as":"as-it-is","picture":{"codec":"hevc","hdr":"sdr","height":1080,"sent":"as-it-is",""" +
                    """"shown":"sdr","width":1920},"sound":{"sent":"as-it-is"},"why":["picture-limit"]}}""",
            )
        }
        clock.now += 10_000
        session.tick(PlayerPoint(10_000, paused = false, link = link))

        session.retry(paused = false)

        assertEquals(1920 to 1080, last().box())
        assertNull(last()["maxBitrate"])
        assertNull(last()["versionId"])
    }

    @Test
    fun aRefusedAudioOrSubtitlePickStillPlaysWithTheLimit() {
        limit = PictureLimit.UpTo720
        server.startAnswer = { count, request ->
            if (request.text("audioTrackId") == "bad-audio") {
                refusal(422, "track-unavailable", "choose-another")
            } else {
                playing(count, request, versionId = "hd")
            }
        }
        val session = session()
        session.start()

        session.chooseAudio("bad-audio", PlayerPoint(15_000, paused = false))
        session.retry(paused = false)

        assertEquals(1280 to 720, last().box())
        assertNull(last()["maxBitrate"])
        assertTrue(states.any { it == PlaybackState.AudioRefused("bad-audio") })
    }
}
