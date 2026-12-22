package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Answers that name picture subtitles as timed cues, or that count a track delivered another way in a file's order,
// reach this app only from a server it never asked. It sends no subtitle formats of its own, plays the film, and takes
// from the answer exactly what an app that knows nothing of cues takes: the text file it was handed, nothing else.
class PlaybackImageSubtitlesTest {
    private val folder = File("../spec/contract/fixtures/subtitles")
    private val cases = Json.parseToJsonElement(File(folder, "cases.json").readText()).jsonObject.getValue("cases").jsonArray
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    @Test
    fun everyPublishedAnswerPlaysTheFilmAndFetchesOnlyWhatAnAppWithoutCuesFetches() {
        assertTrue(cases.isNotEmpty())
        for (element in cases) {
            val case = element.jsonObject
            val name = case.getValue("name").jsonPrimitive.content
            val answer = File(folder, case.getValue("answer").jsonPrimitive.content).readText()
            val picked = case.getValue("sends").jsonObject["subtitleTrackId"]?.jsonPrimitive?.content

            val server = FakeServer(FakeClock()).apply { startAnswer = { _, _ -> ServerAnswer.Answer(201, answer) } }
            val states = mutableListOf<PlaybackState>()
            val session = PlaybackSession(
                server,
                address,
                FakeClock(),
                PlaybackTarget("film", subtitleTrackId = picked),
                { DeviceStatement(delivery = listOf("file", "hls")) },
                { states.add(it) },
            )
            session.start()

            assertFalse(name, server.startRequests.single().getValue("device").jsonObject.containsKey("subtitles"))
            val playing = states.last() as PlaybackState.Playing
            val fetched = (playing.playback.subtitle as? PickedSubtitle.Text)?.link?.url?.removePrefix("https://films.example")
            val expected = case.getValue("shippedFetch").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(name, expected, listOfNotNull(fetched))
        }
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
