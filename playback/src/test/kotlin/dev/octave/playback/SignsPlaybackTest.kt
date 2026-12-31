package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Track
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ENGLISH_SOUND = "sound.eng"
private const val JAPANESE_SOUND = "sound.jpn"
private const val SIGNS = "signs.eng"
private const val OTHER_SIGNS = "signs.eng.2"

private fun folder(number: Int) = "/api/stream/v1/playbacks/${"q".repeat(41)}${"%02d".format(number)}/"

private fun track(
    id: String,
    language: String,
    kind: String = "subtitle",
    forced: Boolean = false,
    text: Boolean = kind == "subtitle",
    commentary: Boolean = false,
    beside: Boolean = false,
    derivedFrom: String? = null,
) = Track(
    audioDescription = false,
    beside = beside,
    channels = null,
    codec = "codec",
    commentary = commentary,
    default = id == ENGLISH_SOUND,
    derivedFrom = derivedFrom,
    forced = forced,
    hearingImpaired = false,
    id = id,
    image = kind == "subtitle" && !text,
    kind = kind,
    language = language,
    text = text,
    title = null,
)

private val sounds = listOf(track(ENGLISH_SOUND, "eng", "audio"), track(JAPANESE_SOUND, "jpn", "audio"))
private val withSigns = sounds + track(SIGNS, "eng", forced = true)

private fun delivery(
    trackId: String,
    delivery: String,
    fileOrder: Int? = null,
    link: String? = null,
    reason: String? = null,
) = JsonObject(
    mapOf(
        "delivery" to JsonPrimitive(delivery),
        "fileOrder" to JsonPrimitive(fileOrder),
        "link" to JsonPrimitive(link),
        "reason" to JsonPrimitive(reason),
        "trackId" to JsonPrimitive(trackId),
    ),
)

private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull

// The signs that show by themselves, against what the server answers and what the app has heard of the title.
class SignsPlaybackTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock).apply { startAnswer = ::answer }
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    private var kept: LanguagePreferences? = null
    private var tracks: List<Track>? = withSigns
    private var tracksAsked = 0
    private val languages = object : ViewerLanguages {
        override fun preferences() = kept
        override fun tracks(versionId: String) = tracks.also { tracksAsked++ }
    }

    private var serverSound = ENGLISH_SOUND
    private var serverVersion = "version.one"
    private var refusesSigns = false
    private var inFile = emptyList<String>()
    private var cannotBeShown = emptyList<String>()
    private var device = DeviceStatement(delivery = listOf("file", "hls"))
    private var limit: PictureLimit? = null

    // Plays the asked sound or its own, with the subtitle named beside the film and `inFile` in the file.
    private fun answer(count: Int, request: JsonObject): ServerAnswer {
        val named = request.text("subtitleTrackId")
        if (named != null && refusesSigns) {
            return FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")
        }
        val fromFile = inFile.isNotEmpty()
        val name = if (fromFile) "film.mkv" else "main.m3u8"
        val subtitles = inFile.mapIndexed { order, id -> delivery(id, "in-file", fileOrder = order) } +
            listOfNotNull(named?.let { delivery(it, "webvtt", link = "${folder(count + 1)}subtitles/selected.vtt") }) +
            (cannotBeShown + listOfNotNull(SIGNS.takeIf { refusesSigns }))
                .map { delivery(it, "unavailable", reason = "player-cannot-show") }
        val published = Published.playbacks().getValue("hls")
        val how = published.getValue("how").jsonObject
        val small = how.getValue("picture").jsonObject +
            mapOf("width" to JsonPrimitive(1280), "height" to JsonPrimitive(720))
        val changes = mapOf(
            "id" to JsonPrimitive("p${count + 1}"),
            "versionId" to JsonPrimitive(serverVersion),
            "delivery" to JsonPrimitive(if (fromFile) "file" else "hls"),
            "how" to JsonObject(how + ("picture" to JsonObject(small))),
            "startMs" to (request["startMs"] ?: JsonPrimitive(0)),
            "link" to JsonPrimitive("${folder(count + 1)}$name"),
            "audio" to JsonArray(emptyList()),
            "selectedAudioTrackId" to JsonPrimitive(request.text("audioTrackId") ?: serverSound),
            "selectedSubtitleTrackId" to JsonPrimitive(named),
            "subtitles" to JsonArray(subtitles),
        )
        return ServerAnswer.Answer(201, JsonObject(published + changes).toString())
    }

    private fun session() = PlaybackSession(
        server,
        address,
        clock,
        PlaybackTarget("film"),
        { device },
        { states.add(it) },
        languages,
        limit = { limit },
    )

    private fun asked(name: String) = server.startRequests.map { it.text(name) }

    private fun at(number: Int) =
        PlayerPoint(1_000, paused = false, link = "https://films.example${folder(number)}main.m3u8")

    // As a server that ends the playback last asked for says so to its next report.
    private fun endedByTheServer(session: PlaybackSession) {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        session.changed(at(server.startRequests.size))
        server.reportAnswer = { ServerAnswer.Answer(204, "") }
    }

    private fun whenNeededOverJapanese() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        serverSound = JAPANESE_SOUND
    }

    // A playback that won't end may hold the account's one stream, so it is the one that plays.
    @Test
    fun aFirstPlaybackThatWontEndPlaysRatherThanBeingAskedAgain() {
        whenNeededOverJapanese()
        server.deleteAnswer = { ServerAnswer.Answer(500, "{}") }

        session().start()

        assertEquals(1, server.startRequests.size)
        assertTrue(states.single() is PlaybackState.Playing)
    }

    @Test
    fun aViewerWhoLeftDuringTheSecondPlayIsNotKeptWaitingForTheTracks() {
        whenNeededOverJapanese()
        tracks = null
        lateinit var session: PlaybackSession
        server.duringStart = { if (server.startRequests.size == 2) session.leave() }
        session = session()

        session.start()

        assertEquals(2, server.startRequests.size)
        assertEquals(1, tracksAsked)
    }

    // Asking for the title again would hold up the reports, which wait on the same lock.
    @Test
    fun aSoundChangedInTheFileUsesTheTracksHeardAndLaterOnesShowAsTheyCome() {
        inFile = listOf(SIGNS)
        tracks = null
        val session = session()
        session.start()

        session.keepAudio(ENGLISH_SOUND)
        assertEquals(1, tracksAsked)

        tracks = withSigns
        session.tracksCame()
        val shown = (states.last() as PlaybackState.SignsChanged).signs
        assertEquals(SIGNS, shown?.trackId)
    }

    // The server, having refused them, lists them as ones this player can't show, which leaves the next forced track.
    @Test
    fun signsTheServerDidNotPlayAreNotFollowedByOthersForTheSameStart() {
        tracks = withSigns + track(OTHER_SIGNS, "eng", forced = true)
        serverSound = JAPANESE_SOUND
        val session = session()
        session.start()
        refusesSigns = true

        session.chooseAudio(ENGLISH_SOUND, at(1))

        assertEquals(listOf(null, SIGNS, null), asked("subtitleTrackId"))
    }

    @Test
    fun signsGoWhileTheSoundPlayingIsNotKnown() {
        inFile = listOf(SIGNS)
        val session = session()
        session.start()

        session.keepAudio(null)
        assertEquals(PlaybackState.SignsChanged(null), states.last())

        session.tracksCame()
        assertEquals(2, states.size)
    }

    @Test
    fun aPlayAfterASoundThePlayerCantNameCarriesNoSigns() {
        val session = session()
        session.start()

        session.keepAudio(null)
        endedByTheServer(session)

        // The answer says what plays, and its signs are asked for then.
        assertEquals(listOf(null, SIGNS, null, SIGNS), asked("subtitleTrackId"))
    }

    // The server's hint picks none of these, so they don't stand in the way of naming the signs at once.
    @Test
    fun onlyTracksAHintCanPickDelayTheSigns() {
        kept = LanguagePreferences("original", null, "fra", "always")
        val neverHinted = listOf(
            track("other", "fra", commentary = true),
            track("other", "fra", derivedFrom = "other-pictures"),
            track("other", "fra", beside = true),
            track("other", "fra", text = false),
        )
        (neverHinted + track("other", "fra")).forEach { other ->
            val before = server.startRequests.size
            tracks = withSigns + other
            val session = session()
            session.start()

            endedByTheServer(session)

            val again = if (other in neverHinted) listOf(SIGNS) else listOf(null, SIGNS)
            assertEquals("$other", listOf(null, SIGNS) + again, asked("subtitleTrackId").drop(before))
        }
    }

    // A device that draws pictures beside the film may be sent ones its player can't show from inside the file.
    @Test
    fun aDeviceThatDrawsPicturesMayBeSentAnyOfThem() {
        kept = LanguagePreferences("original", null, "fra", "always")
        tracks = withSigns + track("other", "fra", text = false)
        cannotBeShown = listOf("other")
        device = device.copy(subtitles = DeviceStatementSubtitles(externalBitmap = listOf("bitmap-cues-png")))
        val session = session()
        session.start()

        endedByTheServer(session)

        assertEquals(listOf(null, SIGNS, null, SIGNS), asked("subtitleTrackId"))
    }

    // A film can be moved to another version only while no Play has named signs, as naming them names the version too.
    @Test
    fun afterAMoveToAnotherVersionNoPlayNamesTheSignsHeardOfTheOneBefore() {
        tracks = null
        val session = session()
        session.start()
        tracks = withSigns
        session.tracksCame()
        serverVersion = "version.two"
        tracks = sounds + track(OTHER_SIGNS, "eng", forced = true)
        val published = Published.examples("/api/{version}/playbacks/{playbackId}/delivery", "get", "200")
        val moved = published.getValue("200").jsonObject + mapOf(
            "revision" to JsonPrimitive(1),
            "versionId" to JsonPrimitive(serverVersion),
            "selectedAudioTrackId" to JsonPrimitive(ENGLISH_SOUND),
        )
        server.reportAnswer = { ServerAnswer.Answer(204, "", deliveryRevision = "1") }
        server.deliveryAnswer = { ServerAnswer.Answer(200, JsonObject(moved).toString()) }
        session.changed(at(1))
        assertTrue(states.last() is PlaybackState.DeliveryChanged)

        session.relimit(at(1))

        assertEquals(listOf(null, null, OTHER_SIGNS), asked("subtitleTrackId"))
        assertEquals("version.two", asked("versionId").last())
    }

    // The server gave way to another version than the one asked for: its signs are asked for in it.
    @Test
    fun underAPictureLimitTheSignsAreNamedInTheirOwnVersion() {
        limit = PictureLimit.UpTo720
        serverVersion = "second"
        val renditions = """[{"delivery":"file","id":"original","picture":{"codec":"h264","hdr":"sdr",""" +
            """"sent":"as-it-is","shown":"sdr","width":1280,"height":720}}]"""
        val versions = listOf("first", "second").joinToString(",") {
            """{"id":"$it","playableHere":{"playable":true,"renditions":$renditions}}"""
        }
        server.playabilityAnswer = { ServerAnswer.Answer(200, """{"versions":[$versions]}""") }

        session().start()

        assertEquals(listOf("first", "second"), asked("versionId"))
        assertEquals(listOf(null, SIGNS), asked("subtitleTrackId"))
    }
}
