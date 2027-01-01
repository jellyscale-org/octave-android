package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// The published answers that name picture subtitles as timed cues, or that count a track delivered another way in a
// file's order. Each is asked for as its case says, and the app takes from it the picked track's link, the tracks
// it can switch to without a new Play, and where cue zero is.
class PlaybackImageSubtitlesTest {
    private val folder = File("../spec/contract/fixtures/subtitles")
    private val cases = Json.parseToJsonElement(File(folder, "cases.json").readText()).jsonObject.getValue("cases").jsonArray
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    @Test
    fun everyPublishedAnswerNamesWhatToFetchAndWhatIsOffered() {
        assertTrue(cases.isNotEmpty())
        for (element in cases) {
            val case = element.jsonObject
            val name = case.getValue("name").jsonPrimitive.content
            val answer = File(folder, case.getValue("answer").jsonPrimitive.content).readText()
            val sends = case.getValue("sends").jsonObject
            val picked = sends["subtitleTrackId"]?.jsonPrimitive?.content
            val stated = sends["device"]?.let { Json.decodeFromJsonElement(DeviceStatement.serializer(), it) }?.subtitles

            val server = FakeServer(FakeClock()).apply { startAnswer = { _, _ -> ServerAnswer.Answer(201, answer) } }
            val states = mutableListOf<PlaybackState>()
            val session = PlaybackSession(
                server,
                address,
                FakeClock(),
                PlaybackTarget("film", subtitleTrackId = picked, subtitlesOff = "subtitlesOff" in sends),
                { DeviceStatement(delivery = listOf("file", "hls"), subtitles = stated) },
                { states.add(it) },
            )
            session.start()

            assertEquals(name, sends["subtitlesOff"], server.startRequests.single()["subtitlesOff"])
            val playing = states.last() as PlaybackState.Playing
            assertEquals(name, stated?.externalBitmap != null, playing.playback.drawsPictures)
            val picture = playing.playback.subtitle as? PickedSubtitle.Pictures
            val fetched = (playing.playback.subtitle as? PickedSubtitle.Text)?.link ?: picture?.manifest
            val expected = case.getValue("fetch").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(name, expected, listOfNotNull(fetched?.url?.removePrefix("https://films.example")))
            val offered = playing.playback.pictures
            assertEquals(name, case.getValue("unselectedLinks").jsonPrimitive.boolean, offered.any { it.trackId != picked })

            // The one late file is an MP4, which the player opens at the file's own clock.
            val clocks = case["clock"]?.jsonArray.orEmpty().map { it.jsonObject }
                .filter { it["player"]?.jsonPrimitive?.content != "opens-at-0" }
            for (clock in clocks) {
                val cueClockMs = clock.getValue("positionMs").jsonPrimitive.long - offered.first().shiftMs
                assertEquals(name, clock.getValue("cueClockMs").jsonPrimitive.long, cueClockMs)
            }
        }
    }

    private val hd = Json.parseToJsonElement(File(folder, "playback-picture-pick.json").readText()).jsonObject
    private val pictureTrack = hd.getValue("selectedSubtitleTrackId").jsonPrimitive.content
    private val inItsFolder = hd.getValue("link").jsonPrimitive.content.substringBeforeLast('/') + "/subtitles"

    // The picture track's playback, with [link] as the track's own.
    private fun playingWith(link: String): StartedPlayback {
        val subtitles = hd.getValue("subtitles").jsonArray.map { it.jsonObject }.map { entry ->
            if (entry.getValue("trackId").jsonPrimitive.content != pictureTrack) return@map entry
            JsonObject(entry + ("link" to JsonPrimitive(link)))
        }
        val answer = JsonObject(hd + ("subtitles" to JsonArray(subtitles))).toString()
        val server = FakeServer(FakeClock()).apply { startAnswer = { _, _ -> ServerAnswer.Answer(201, answer) } }
        val states = mutableListOf<PlaybackState>()
        val target = PlaybackTarget("film", subtitleTrackId = pictureTrack)
        PlaybackSession(server, address, FakeClock(), target, { DeviceStatement(delivery = listOf("hls")) }, { states.add(it) }).start()
        return (states.last() as PlaybackState.Playing).playback
    }

    @Test
    fun eachPartIsReadFromBesideItsManifestAndNoLinkIsPrinted() {
        val pictures = playingWith("$inItsFolder/$pictureTrack/bitmap/manifest.json").subtitle as PickedSubtitle.Pictures
        assertEquals("https://films.example$inItsFolder/$pictureTrack/bitmap/windows/3.pack", pictures.packOf(3).url)
        assertFalse(pictures.toString().contains("playbacks"))
    }

    // A link that isn't this track's own, in this playback's own folder on the signed-in server, is never asked for.
    @Test
    fun picturesAtAnyOtherLinkAreNotTaken() {
        val path = "$pictureTrack/bitmap/manifest.json"
        val links = listOf(
            "https://elsewhere.example$inItsFolder/$path",
            "https://someone@films.example$inItsFolder/$path",
            "http://films.example$inItsFolder/$path",
            "$inItsFolder/$path?token=1",
            "$inItsFolder/$path#part",
            "/api/stream/v1/playbacks/${"z".repeat(43)}/subtitles/$path",
            "$inItsFolder/another-track/bitmap/manifest.json",
            "$inItsFolder/$pictureTrack/../another-track/bitmap/manifest.json",
            "$inItsFolder/$pictureTrack/bitmap/more/manifest.json",
            "$inItsFolder/selected.vtt",
        )
        for (link in links) {
            val playing = playingWith(link)
            assertNull(link, playing.subtitle)
            assertTrue(link, playing.pictures.isEmpty())
        }
    }

    private val now = PlayerPoint(1_000, paused = false)

    // The pictures come beside the film in parts, so nothing waits for them: an audio pick made while they show plays
    // at once.
    @Test
    fun anAudioPickPlaysAtOnceWhilePicturesShow() {
        val server = FakeServer(FakeClock()).apply { startAnswer = { _, _ -> ServerAnswer.Answer(201, hd.toString()) } }
        val states = mutableListOf<PlaybackState>()
        val target = PlaybackTarget("film", subtitleTrackId = pictureTrack)
        val session = PlaybackSession(server, address, FakeClock(), target, { DeviceStatement(delivery = listOf("hls")) }, { states.add(it) })
        session.start()
        session.chooseAudio("another-sound", now)

        assertTrue(states.none { it is PlaybackState.SubtitlesReady })
        val playing = (states.last() as PlaybackState.Playing).playback
        assertEquals(pictureTrack, (playing.subtitle as PickedSubtitle.Pictures).trackId)
        assertEquals(2, server.startRequests.size)
    }

    // An offered track shows with no new Play, and the Plays after it ask for it.
    @Test
    fun aSwitchToOfferedPicturesIsKeptForLaterPlays() {
        val offers = File(folder, "playback-offers-no-pick.json").readText()
        val server = FakeServer(FakeClock()).apply { startAnswer = { _, _ -> ServerAnswer.Answer(201, offers) } }
        val states = mutableListOf<PlaybackState>()
        val session = PlaybackSession(server, address, FakeClock(), PlaybackTarget("film"), { DeviceStatement(delivery = listOf("file")) }, { states.add(it) })
        session.start()
        val offered = (states.last() as PlaybackState.Playing).playback.pictures.first()

        session.keepSubtitles(offered.trackId)
        assertEquals(1, server.startRequests.size)
        session.chooseAudio("another-sound", now)
        assertEquals(offered.trackId, server.startRequests.last().getValue("subtitleTrackId").jsonPrimitive.content)
    }

    // The file's order counts every subtitle track in it, so a track delivered another way leaves a gap: the third
    // track is at place 2 as given, never recounted to 1.
    @Test
    fun aTrackInAFileKeepsItsPlaceWhenOneBeforeItIsDeliveredAnotherWay() {
        fun entry(id: String, delivery: String, order: Int?) = JsonObject(
            mapOf(
                "delivery" to JsonPrimitive(delivery),
                "fileOrder" to (order?.let(::JsonPrimitive) ?: JsonNull),
                "reason" to JsonNull,
                "trackId" to JsonPrimitive(id),
            ),
        )
        val subtitles = listOf(entry("first", "in-file", 0), entry("second", "bitmap-cues", null), entry("third", "in-file", 2))
        val answer = JsonObject(Published.playback + mapOf("selectedSubtitleTrackId" to JsonPrimitive("third"), "subtitles" to JsonArray(subtitles)))
        val server = FakeServer(FakeClock()).apply { startAnswer = { _, _ -> ServerAnswer.Answer(201, answer.toString()) } }
        val states = mutableListOf<PlaybackState>()
        val session = PlaybackSession(server, address, FakeClock(), PlaybackTarget("film", subtitleTrackId = "third"), { DeviceStatement(delivery = listOf("file")) }, { states.add(it) })
        session.start()

        val picked = (states.last() as PlaybackState.Playing).playback.subtitle
        assertEquals(PickedSubtitle.InFile("third", 2), picked)
    }
}
