package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val AT_1080 = 15_792_000L
private const val AT_720 = 7_152_000L

// What a Play sends under the viewer's picture limit, and what is said when the limit can't be met.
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

    private fun sent(name: String) = server.startRequests.map { it.text(name) }

    private fun last() = server.startRequests.last()

    // A re-encode of a film of `width` by `height`, in a box of `boxWidth` by `boxHeight`.
    private fun reEncoded(id: String, boxWidth: Int, boxHeight: Int, width: Int, height: Int, shown: String = "sdr") =
        """{"delivery":"hls","id":"$id","picture":{"codec":"h264","filmWidth":$width,"filmHeight":$height,""" +
            """"hdr":"sdr","sent":"re-encoded","shown":"$shown","width":$boxWidth,"height":$boxHeight}}"""

    private fun asItIs(width: Int, height: Int, shown: String = "sdr") =
        """{"delivery":"file","id":"original","picture":{"codec":"hevc","hdr":"sdr","sent":"as-it-is",""" +
            """"shown":"$shown","width":$width,"height":$height}}"""

    private fun version(id: String, vararg renditions: String) =
        """{"id":"$id","playableHere":{"playable":true,"renditions":[${renditions.joinToString(",")}]}}"""

    private fun large(id: String, width: Int = 3840, height: Int = 2160) = version(
        id,
        asItIs(width, height),
        reEncoded("$id-1080", 1920, 1080, width, height),
        reEncoded("$id-720", 1280, 720, width, height),
    )

    private fun playability(vararg versions: String) {
        server.playabilityAnswer = { ServerAnswer.Answer(200, """{"versions":[${versions.joinToString(",")}]}""") }
    }

    // The server plays the asked version, or the first of `versions`, its picture boxed by a rendition asked for.
    private fun answers(width: Int, height: Int) {
        server.startAnswer = { count, request -> playing(count, request, width, height) }
    }

    private fun playing(count: Int, request: JsonObject, width: Int, height: Int, versionId: String? = null): ServerAnswer {
        val started = FakeServer.started(count, request) as ServerAnswer.Answer
        val playback = Json.parseToJsonElement(started.body).jsonObject
        val how = playback.getValue("how").jsonObject
        val picture = how.getValue("picture").jsonObject +
            mapOf("width" to JsonPrimitive(width), "height" to JsonPrimitive(height))
        val played = versionId ?: request.text("versionId") ?: "server-choice"
        val changes = mapOf(
            "how" to JsonObject(how + ("picture" to JsonObject(picture))),
            "versionId" to JsonPrimitive(played),
        )
        return ServerAnswer.Answer(201, JsonObject(playback + changes).toString())
    }

    private fun refusedNotMet() {
        server.startAnswer = { _, _ -> FakeServer.refusal(playbacksContract, "post", "422", "data-cap-not-met") }
    }

    @Test
    fun withNoLimitAPlaySendsNoneAndAsksNothingMore() {
        limit = null

        session().start()

        assertNull(last()["maxBitrate"])
        assertEquals(listOf(startPath), server.calls.map { it.path })
    }

    @Test
    fun aFilmLargerThanTheLimitIsAskedForAtTheLimitsSize() {
        playability(large("uhd"))
        answers(1280, 720)

        session(PlaybackTarget("film", startMs = 90_000)).start()

        assertEquals(AT_720.toString(), last().text("maxBitrate"))
        assertEquals("uhd-720", last().text("renditionId"))
        assertNull(last()["versionId"])
        assertEquals("90000", last().text("startMs"))
    }

    @Test
    fun theHdrPictureOfTheLimitsSizeIsChosenWhereOneIsListed() {
        playability(
            version(
                "uhd",
                reEncoded("sdr-720", 1280, 720, 3840, 2160),
                reEncoded("hdr-720", 1280, 720, 3840, 2160, shown = "hdr10"),
            ),
        )
        answers(1280, 720)

        session().start()

        assertEquals("hdr-720", last().text("renditionId"))
    }

    @Test
    fun aFilmExactlyTheSizeOfTheLimitIsSentAsItIs() {
        playability(version("hd", asItIs(1280, 720)))
        answers(1280, 720)

        session().start()

        assertEquals("hd", last().text("versionId"))
        assertEquals(AT_720.toString(), last().text("maxBitrate"))
        assertNull(last()["renditionId"])
    }

    @Test
    fun aPictureOfNoKnownSizeIsLeftToTheServer() {
        playability(version("unknown"))
        answers(1280, 720)

        session().start()

        assertNull(last()["versionId"])
        assertNull(last()["renditionId"])
        assertEquals(AT_720.toString(), last().text("maxBitrate"))
    }

    @Test
    fun ofTheVersionsWithinTheLimitTheHdrOneThenTheLargerPlays() {
        limit = PictureLimit.UpTo1080
        playability(large("uhd"), version("sd", asItIs(720, 576)), version("hd", asItIs(1920, 1080)))
        answers(1920, 1080)
        session().start()

        playability(version("sdr", asItIs(1920, 1080)), version("hdr", asItIs(1280, 720, shown = "hdr10")))
        session().start()

        assertEquals(listOf("hd", "hdr"), sent("versionId"))
        assertEquals(listOf(null, null), sent("renditionId"))
    }

    @Test
    fun aVersionPickedByHandIsNeverSwappedForASmallerOne() {
        playability(large("uhd"), version("hd", asItIs(1280, 720)))
        answers(1280, 720)

        session(PlaybackTarget("film", versionId = "uhd", versionPicked = true)).start()

        assertEquals("uhd", last().text("versionId"))
        assertEquals("uhd-720", last().text("renditionId"))
    }

    @Test
    fun aVersionTheAppTookInAnotherPlaceGivesWayToOneWithinTheLimit() {
        playability(large("uhd"), version("hd", asItIs(1280, 720)))
        answers(1280, 720)

        session(PlaybackTarget("film", versionId = "uhd")).start()

        assertEquals("hd", last().text("versionId"))
    }

    @Test
    fun aLargerPictureThanAskedForIsNotOpenedAndItsVersionIsAskedAtTheLimitsSize() {
        playability(large("uhd"), version("hd", asItIs(1280, 720)))
        server.startAnswer = { count, request ->
            // The smaller version can't start, so the server gives way to the larger one.
            if (count == 0) playing(count, request, 3840, 2160, versionId = "uhd") else playing(count, request, 1280, 720)
        }

        session().start()

        assertEquals(listOf("hd", "uhd"), sent("versionId"))
        assertEquals(listOf(null, "uhd-720"), sent("renditionId"))
        assertEquals(listOf("p1"), server.ended)
        assertEquals(1, states.filterIsInstance<PlaybackState.Playing>().size)
    }

    @Test
    fun aVersionTheLimitChoseIsNotShownAsOneTheViewerAskedFor() {
        playability(version("hd", asItIs(1280, 720)))
        answers(1280, 720)

        session().start()

        val started = (states.last() as PlaybackState.Playing).playback
        assertNull(started.chosen)
        assertEquals(PictureLimit.UpTo720, started.limit)
    }

    @Test
    fun aSizeNoRenditionIsListedAtCantBeMetAndAsksNoPlay() {
        limit = PictureLimit.UpTo360
        playability(large("uhd"))

        session().start()

        assertEquals(0, server.startRequests.size)
        assertEquals(
            PlaybackState.LimitNotMet(PictureLimit.UpTo360, largerPicked = false, filmWidth = 3840),
            states.last(),
        )
    }

    @Test
    fun theServersRefusalOfTheLimitSaysSo() {
        playability(large("uhd"))
        refusedNotMet()

        session(PlaybackTarget("film", versionId = "uhd", versionPicked = true, startMs = 90_000)).start()

        assertEquals(
            PlaybackState.LimitNotMet(PictureLimit.UpTo720, largerPicked = true, filmWidth = 3840),
            states.last(),
        )
    }

    @Test
    fun playingWithoutTheLimitKeepsThePlaceAndLastsForThatPlay() {
        playability(large("uhd"))
        refusedNotMet()
        val session = session(PlaybackTarget("film", startMs = 90_000))
        session.start()

        server.startAnswer = { count, request -> FakeServer.started(count, request) }
        session.playWithoutLimit()
        session.retry(paused = false)
        // A later Try again in the same play stays without it.
        session.retry(paused = false)

        assertEquals(listOf(AT_720.toString(), null, null), sent("maxBitrate"))
        assertNull(last()["renditionId"])
        assertEquals("90000", last().text("startMs"))
    }

    @Test
    fun changingTheLimitPlaysAgainFromTheSamePlaceAndRemovingItLeavesTheChoiceToTheServer() {
        playability(large("uhd"), version("hd", asItIs(1920, 1080)))
        limit = PictureLimit.UpTo1080
        answers(1920, 1080)
        val session = session()
        session.start()

        limit = null
        session.relimit(PlayerPoint(42_000, paused = true))

        assertEquals(listOf("hd", null), sent("versionId"))
        assertNull(last()["maxBitrate"])
        assertEquals("42000", last().text("startMs"))
        assertEquals(listOf("p1"), server.ended)
        assertTrue((states.last() as PlaybackState.Playing).startPaused)
    }

    @Test
    fun aPickedSoundKeepsItsVersionUnderANewLimit() {
        playability(large("uhd"), version("hd", asItIs(1280, 720)))
        limit = null
        server.startAnswer = { count, request -> playing(count, request, 3840, 2160, versionId = "uhd") }
        val session = session()
        session.start()
        session.chooseAudio("commentary", PlayerPoint(10_000, paused = false))

        limit = PictureLimit.UpTo720
        answers(1280, 720)
        session.relimit(PlayerPoint(20_000, paused = false))

        assertEquals("commentary", last().text("audioTrackId"))
        assertEquals("uhd", last().text("versionId"))
        assertEquals("uhd-720", last().text("renditionId"))
    }

    @Test
    fun theCapIsNeverUnderTheSmallestTheServerHolds() {
        limit = PictureLimit.UpTo1080
        playability(version("hd", asItIs(1920, 1080)))
        answers(1920, 1080)
        server.identityAnswer = {
            ServerAnswer.Answer(
                200,
                """{"service":"jellyscale","release":"1.0.0","versions":[{"version":"v1","operations":[],""" +
                    """"minimums":{"startPlayback":{"maxBitrate":20000000}}}]}""",
            )
        }

        session().start()

        assertEquals("20000000", last().text("maxBitrate"))
    }

    @Test
    fun theCapIsTheSizesCeilingWhereTheServerHoldsLess() {
        limit = PictureLimit.UpTo1080
        playability(version("hd", asItIs(1920, 1080)))
        answers(1920, 1080)

        session().start()

        assertEquals(AT_1080.toString(), last().text("maxBitrate"))
    }

    @Test
    fun aPlayabilityNotAnsweredFailsThePlayRatherThanIgnoringTheLimit() {
        server.playabilityAnswer = { ServerAnswer.NoAnswer }

        session().start()

        assertEquals(0, server.startRequests.size)
        assertEquals(PlaybackState.Failed, states.last())
    }

    private fun serverHolds(smallestCap: Long) = ServerAnswer.Answer(
        200,
        """{"service":"jellyscale","release":"1.0.0","versions":[{"version":"v1","operations":[],""" +
            """"minimums":{"startPlayback":{"maxBitrate":$smallestCap}}}]}""",
    )

    @Test
    fun aSmallestCapTheServerDidNotSayIsAskedAgainAtTheNextPlay() {
        limit = PictureLimit.UpTo1080
        playability(version("hd", asItIs(1920, 1080)))
        answers(1920, 1080)
        val session = session()
        session.start()

        server.identityAnswer = { serverHolds(20_000_000) }
        session.retry(paused = false)
        session.retry(paused = false)

        assertEquals(listOf(AT_1080.toString(), "20000000", "20000000"), sent("maxBitrate"))
        assertEquals(2, server.calls.count { it.method == "GET" })
    }

    private fun whileThePlayabilityIsAsked(then: () -> Unit) {
        playability(large("uhd"))
        val answer = server.playabilityAnswer
        server.playabilityAnswer = {
            then()
            answer()
        }
    }

    @Test
    fun leavingWhileHowTheTitlePlaysIsAskedAsksNothingMore() {
        lateinit var session: PlaybackSession
        whileThePlayabilityIsAsked { session.leave() }
        session = session()

        session.start()

        assertEquals(listOf(playabilityPath("film")), server.calls.map { it.path })
    }

    @Test
    fun givingUpWhileHowTheTitlePlaysIsAskedAsksNothingMore() {
        lateinit var session: PlaybackSession
        whileThePlayabilityIsAsked { session.halt() }
        session = session()

        session.start()

        assertEquals(listOf(playabilityPath("film")), server.calls.map { it.path })
    }

    @Test
    fun aRefusalAfterTheServerGaveWayNamesThePictureItGaveWayTo() {
        playability(version("uhd", asItIs(3840, 2160)), version("hd", asItIs(1280, 720, shown = "hdr10")))
        // The smaller version can't start, and the larger one has no picture of the limit's size.
        server.startAnswer = { count, request -> playing(count, request, 3840, 2160, versionId = "uhd") }

        session().start()

        assertEquals(
            PlaybackState.LimitNotMet(PictureLimit.UpTo720, largerPicked = false, filmWidth = 3840),
            states.last(),
        )
    }
}
