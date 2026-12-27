package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ENGLISH = "subtitle.en"
private const val FRENCH = "subtitle.fr"
private const val IN_THE_FILE = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3"

// Each playback's own folder: 43 characters of secret, ending in its number.
private fun folder(number: Int) = "/api/stream/v1/playbacks/${"q".repeat(41)}${"%02d".format(number)}/"

// A playback carrying the picked subtitle as WebVTT in its own folder, with hls, as the contract's hls example does.
internal fun withText(count: Int, request: JsonObject, textFolder: String = folder(count + 1)): ServerAnswer {
    val hls = Published.playbacks().getValue("hls")
    val picked = request["subtitleTrackId"]?.jsonPrimitive?.content
    val changes = buildMap {
        put("id", JsonPrimitive("p${count + 1}"))
        put("startMs", request["startMs"] ?: JsonPrimitive(0))
        put("link", JsonPrimitive("${folder(count + 1)}main.m3u8"))
        put("selectedSubtitleTrackId", picked?.let(::JsonPrimitive) ?: JsonNull)
        val delivery = picked?.let {
            JsonObject(
                mapOf(
                    "delivery" to JsonPrimitive("webvtt"),
                    "fileOrder" to JsonNull,
                    "link" to JsonPrimitive("${textFolder}subtitles/selected.vtt"),
                    "reason" to JsonNull,
                    "trackId" to JsonPrimitive(it),
                ),
            )
        }
        put("subtitles", JsonArray(listOfNotNull(delivery)))
    }
    return ServerAnswer.Answer(201, JsonObject(hls + changes).toString())
}

// The contract's file playback, whose file has a subtitle of its own, carrying the pick beside it as WebVTT.
private fun fileWithText(count: Int, request: JsonObject): ServerAnswer {
    val picked = request.getValue("subtitleTrackId").jsonPrimitive.content
    val text = mapOf(
        "delivery" to JsonPrimitive("webvtt"),
        "fileOrder" to JsonNull,
        "link" to JsonPrimitive("${folder(count + 1)}subtitles/selected.vtt"),
        "reason" to JsonNull,
        "trackId" to JsonPrimitive(picked),
    )
    val inFile = Published.playback.getValue("subtitles").jsonArray.first()
    val changes = mapOf(
        "id" to JsonPrimitive("p${count + 1}"),
        "startMs" to (request["startMs"] ?: JsonPrimitive(0)),
        "link" to JsonPrimitive("${folder(count + 1)}film.mkv"),
        "selectedSubtitleTrackId" to JsonPrimitive(picked),
        "subtitles" to JsonArray(listOf(inFile, JsonObject(text))),
    )
    return ServerAnswer.Answer(201, JsonObject(Published.playback + changes).toString())
}

private fun refusal(status: Int, reason: String, action: String = "retry") =
    ServerAnswer.Answer(status, """{"action":"$action","reason":"$reason","service":"jellyscale"}""")

// Choosing subtitles while the film plays: a new Play carries the pick, and the playback playing goes on until the
// app has loaded the new one's subtitle.
class PlaybackSubtitlesTest {
    private val clock = FakeClock()
    private var server = FakeServer(clock).apply { startAnswer = ::withText }
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    private fun session(target: PlaybackTarget = PlaybackTarget("film")) =
        PlaybackSession(server, address, clock, target, { DeviceStatement(delivery = listOf("file", "hls")) }, { states.add(it) })

    private fun asked() = server.startRequests.map { it["subtitleTrackId"]?.jsonPrimitive?.content }

    private fun linkOf(number: Int) = "https://films.example${folder(number)}main.m3u8"

    private fun fileLinkOf(number: Int) = "https://films.example${folder(number)}film.mkv"

    // A change of picture limit stops listening for the answer on its way, and then asks again.
    @Test
    fun picksStillBeingAskedForAreKeptByTheNextPlay() {
        val session = session()
        session.start()

        server.duringStart = { session.halt() }
        session.chooseAudio("french-sound", PlayerPoint(1_000, paused = false, link = linkOf(1)))
        server.duringStart = {}
        session.relimit(PlayerPoint(2_000, paused = false))
        assertEquals("french-sound", server.startRequests.last().getValue("audioTrackId").jsonPrimitive.content)

        server.duringStart = { session.halt() }
        session.chooseSubtitles(ENGLISH, PlayerPoint(3_000, paused = false))
        server.duringStart = {}
        session.relimit(PlayerPoint(4_000, paused = false))
        assertEquals(ENGLISH, asked().last())
    }

    @Test
    fun aPickAsksForANewPlayAndThePlaybackPlayingGoesOnUntilTheNewOneTakesOver() {
        val session = session()
        session.start()
        session.chooseAudio("french-sound", PlayerPoint(1_000, paused = false, link = linkOf(1)))
        session.chooseSubtitles(ENGLISH, PlayerPoint(30_000, paused = false, link = linkOf(2)))

        // Asked with the audio pick in force, from where the film is.
        val request = server.startRequests.last()
        assertEquals(ENGLISH, request.getValue("subtitleTrackId").jsonPrimitive.content)
        assertEquals("french-sound", request.getValue("audioTrackId").jsonPrimitive.content)
        val ready = (states.last() as PlaybackState.SubtitlesReady).playback
        val text = ready.subtitle as PickedSubtitle.Text
        assertEquals("https://films.example${folder(3)}subtitles/selected.vtt", text.link.url)
        // The contract's hls example: cue zero at the file's start, 0, and the stream's zero at 42.
        assertEquals(-42L, text.shiftMs)

        // While the subtitle loads, the playback playing reports and nothing ends.
        clock.now += 10_000
        session.tick(PlayerPoint(40_000, paused = false, link = linkOf(2)))
        assertEquals("/api/v1/playbacks/p2/reports", server.reportCalls.last().path)
        assertEquals(listOf("p1"), server.ended)

        // Handed over, it starts where the film is now, and the playback before it ends.
        session.takeOver(ready.link.url, PlayerPoint(45_000, paused = true, link = linkOf(2)))
        val playing = states.last() as PlaybackState.Playing
        assertEquals(ready.link.url, playing.playback.link.url)
        assertTrue(playing.startPaused)
        val versionMs = 42L + 45_000
        assertEquals(versionMs - 42, playing.playback.playerStartMs)
        assertEquals(listOf("p1", "p2"), server.ended)
        clock.now += 10_000
        session.tick(PlayerPoint(46_000, paused = false, link = ready.link.url))
        assertEquals(versionMs + 1_000, server.reportBodies.last().getValue("positionMs").jsonPrimitive.int.toLong())
        assertEquals("/api/v1/playbacks/p3/reports", server.reportCalls.last().path)
    }

    // The pick that plays is asked for again when the server ends the playback, until the viewer turns subtitles off.
    @Test
    fun aPickThatPlaysHoldsForRestartsUntilOff() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false))
        session.takeOver(linkOf(2), PlayerPoint(2_000, paused = false))
        session.changed(PlayerPoint(3_000, paused = true))
        assertEquals(listOf(null, ENGLISH, ENGLISH), asked())
        session.takeOver(linkOf(3), PlayerPoint(3_000, paused = true))

        session.clearSubtitles()
        session.changed(PlayerPoint(4_000, paused = true))
        assertEquals(listOf(null, ENGLISH, ENGLISH, null), asked())
    }

    // A playback taking over after its subtitle loaded reports as often as Play asked, counted from Play's answer: the
    // wait for the subtitle doesn't push its first report back.
    @Test
    fun reportsAreDueFromPlaysAnswerNotFromTheTakeOver() {
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false, link = linkOf(1)))
        val answeredAtMs = clock.now

        // The subtitle takes six seconds to load.
        clock.now += 6_000
        session.takeOver(linkOf(2), PlayerPoint(7_000, paused = false, link = linkOf(1)))
        val reports = server.reportCalls.size

        // The contract's example asks for a report every ten seconds.
        clock.now = answeredAtMs + 9_000
        session.tick(PlayerPoint(10_000, paused = false, link = linkOf(2)))
        assertEquals(reports, server.reportCalls.size)
        clock.now = answeredAtMs + 10_000
        session.tick(PlayerPoint(11_000, paused = false, link = linkOf(2)))
        assertEquals("/api/v1/playbacks/p2/reports", server.reportCalls.last().path)
    }

    // An audio pick while a subtitle from a file beside the stream shows: its new playback waits for its own subtitle
    // while the one playing goes on and reports, then starts where the film is then.
    @Test
    fun anAudioPickWithATextSubtitleWaitsForItWhileThePlaybackPlayingGoesOn() {
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false, link = linkOf(1)))
        session.takeOver(linkOf(2), PlayerPoint(2_000, paused = false, link = linkOf(1)))

        session.chooseAudio("french-sound", PlayerPoint(30_000, paused = false, link = linkOf(2)))
        val request = server.startRequests.last()
        assertEquals("french-sound", request.getValue("audioTrackId").jsonPrimitive.content)
        assertEquals(ENGLISH, request.getValue("subtitleTrackId").jsonPrimitive.content)
        val ready = (states.last() as PlaybackState.SubtitlesReady).playback
        assertEquals(linkOf(3), ready.link.url)
        clock.now += 10_000
        session.tick(PlayerPoint(40_000, paused = false, link = linkOf(2)))
        assertEquals("/api/v1/playbacks/p2/reports", server.reportCalls.last().path)
        assertEquals(listOf("p1"), server.ended)

        session.takeOver(linkOf(3), PlayerPoint(45_000, paused = true, link = linkOf(2)))
        val playing = (states.last() as PlaybackState.Playing).playback
        assertEquals(linkOf(3), playing.link.url)
        assertEquals(45_000L, playing.playerStartMs)
        assertEquals(ENGLISH, (playing.subtitle as PickedSubtitle.Text).trackId)
        assertEquals(listOf("p1", "p2"), server.ended)
    }

    // Off while an audio pick's playback waits for its subtitle: the audio pick still takes over, showing no subtitle,
    // and later Plays ask for none.
    @Test
    fun offWhileAnAudioPickWaitsStillTakesItOverWithNoSubtitle() {
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false, link = linkOf(1)))
        session.takeOver(linkOf(2), PlayerPoint(2_000, paused = false, link = linkOf(1)))
        session.chooseAudio("french-sound", PlayerPoint(30_000, paused = false, link = linkOf(2)))

        session.clearSubtitles()
        assertEquals(listOf("p1"), server.ended)
        session.takeOver(linkOf(3), PlayerPoint(31_000, paused = false, link = linkOf(2)))

        val playing = (states.last() as PlaybackState.Playing).playback
        assertEquals(linkOf(3), playing.link.url)
        assertNull(playing.subtitle)
        assertNull(playing.selectedSubtitleTrackId)
        assertEquals(listOf("p1", "p2"), server.ended)
    }

    // A switch to a subtitle in the file while an audio pick's playback waits for its text: the new playback shows the
    // file's track, which its file has too, not the text it was asked with.
    @Test
    fun aSubtitleInTheFilePickedWhileAnAudioPickWaitsIsWhatItShows() {
        server.startAnswer = ::fileWithText
        val session = session(PlaybackTarget("film", subtitleTrackId = ENGLISH))
        session.start()
        session.chooseAudio("french-sound", PlayerPoint(30_000, paused = false, link = fileLinkOf(1)))
        assertTrue(states.last() is PlaybackState.SubtitlesReady)

        session.keepSubtitles(IN_THE_FILE)
        session.takeOver(fileLinkOf(2), PlayerPoint(31_000, paused = false, link = fileLinkOf(1)))

        val playing = (states.last() as PlaybackState.Playing).playback
        assertEquals(fileLinkOf(2), playing.link.url)
        assertEquals(PickedSubtitle.InFile(IN_THE_FILE, 0), playing.subtitle)
        assertEquals(IN_THE_FILE, playing.selectedSubtitleTrackId)
    }

    // The server ended the playback while its subtitle showed: the Play that replaces it carries the pick and waits for
    // its subtitle while the player goes on, then starts where the film reached, not where Play answered.
    @Test
    fun aRestartWithATextSubtitleWaitsForItThenStartsWhereTheFilmIs() {
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false, link = linkOf(1)))
        session.takeOver(linkOf(2), PlayerPoint(2_000, paused = false, link = linkOf(1)))
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }

        session.changed(PlayerPoint(20_000, paused = false, link = linkOf(2)))
        assertEquals(ENGLISH, asked().last())
        assertTrue(states[states.size - 2] is PlaybackState.Restarting)
        val ready = (states.last() as PlaybackState.SubtitlesReady).playback
        assertEquals(linkOf(3), ready.link.url)

        session.takeOver(linkOf(3), PlayerPoint(26_000, paused = false, link = linkOf(2)))
        val playing = (states.last() as PlaybackState.Playing).playback
        assertEquals(linkOf(3), playing.link.url)
        assertEquals(26_000L, playing.playerStartMs)
        assertEquals(ENGLISH, (playing.subtitle as PickedSubtitle.Text).trackId)
    }

    // Whatever the reason the server doesn't play the pick, the playback playing goes on, unended, and later Plays ask
    // for no subtitles.
    @Test
    fun everyAnswerThatDoesntPlayThePickLeavesThePlaybackPlaying() {
        val answers = mapOf(
            "track-unavailable" to refusal(422, "track-unavailable", "choose-another"),
            "too-busy" to refusal(429, "too-busy"),
            "unavailable" to refusal(503, "unavailable"),
            "failed" to refusal(500, "failed"),
            "a reason this release doesn't know" to refusal(500, "some-new-reason", "some-new-action"),
            "no answer" to ServerAnswer.NoAnswer,
            "a playback without the pick" to FakeServer.started(1, JsonObject(emptyMap())),
            "a text link outside the playback's folder" to withText(1, pickOf(ENGLISH), textFolder = folder(9)),
        )
        answers.forEach { (name, answer) ->
            states.clear()
            server = FakeServer(clock)
            server.startAnswer = { count, request -> if (count == 1) answer else withText(count, request) }
            server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
            val session = session()
            session.start()
            session.chooseSubtitles(ENGLISH, PlayerPoint(30_000, paused = false))

            assertEquals(name, PlaybackState.SubtitlesRefused(ENGLISH, unavailable = name == "track-unavailable"), states.last())
            // A playback the answer brought is ended; the one playing never is.
            assertTrue(name, "p1" !in server.ended)
            session.changed(PlayerPoint(31_000, paused = false))
            assertNull(name, asked().last())
        }
    }

    // Off, another pick, a restart or leaving overtakes a playback waiting for its subtitle: it ends, and is never
    // taken over.
    @Test
    fun aPlaybackWaitingForItsSubtitleEndsWhenOvertaken() {
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false))
        session.chooseSubtitles(FRENCH, PlayerPoint(2_000, paused = false))
        assertEquals(listOf("p2"), server.ended)

        session.clearSubtitles()
        assertEquals(listOf("p2", "p3"), server.ended)
        session.takeOver(linkOf(3), PlayerPoint(3_000, paused = false))
        assertEquals(listOf("p2", "p3"), server.ended)
        assertTrue(states.last() is PlaybackState.SubtitlesReady)

        session.chooseSubtitles(ENGLISH, PlayerPoint(4_000, paused = false))
        session.stop(5_000)
        assertEquals(listOf("p2", "p3", "p4", "p1"), server.ended)
    }

    // A pick the player entry kept is asked for on the first Play; if the server can't send it, the film plays with
    // the server's own choice and the pick is dropped.
    @Test
    fun aKeptPickIsAskedForFirstAndGivesWayIfTheServerCantSendIt() {
        server.startAnswer = { count, request ->
            if (request["subtitleTrackId"] != null) refusal(422, "track-unavailable", "choose-another") else withText(count, request)
        }
        session(PlaybackTarget("film", subtitleTrackId = ENGLISH)).start()

        assertEquals(listOf(ENGLISH, null), asked())
        assertEquals(PlaybackState.SubtitlesRefused(ENGLISH, unavailable = true), states[0])
        assertNull((states.last() as PlaybackState.Playing).playback.subtitle)
    }

    // Asked for with a sound the server can't send either, the subtitle isn't known to be at fault: it may be asked for
    // again.
    @Test
    fun aKeptPickRefusedTogetherWithASoundIsNotSaidToBeUndeliverable() {
        val session = session(PlaybackTarget("film", subtitleTrackId = ENGLISH))
        session.keepAudio("another sound")
        server.startAnswer = { count, request ->
            if (request["subtitleTrackId"] != null) refusal(422, "track-unavailable", "choose-another") else withText(count, request)
        }
        session.start()

        assertTrue(states.contains(PlaybackState.SubtitlesRefused(ENGLISH, unavailable = false)))
    }

    // In a file the player plays, the pick is the file's own track, at its place among the file's subtitles.
    @Test
    fun aPickInTheFileIsTheFilesOwnTrack() {
        server.startAnswer = { count, request -> FakeServer.started(count, request, link = "${folder(count + 1)}film.mkv") }
        session(PlaybackTarget("film", subtitleTrackId = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3")).start()

        val subtitle = (states.last() as PlaybackState.Playing).playback.subtitle
        assertEquals(PickedSubtitle.InFile("b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3", 0), subtitle)
    }

    @Test
    fun theTextLinkIsNeverPrinted() {
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(1_000, paused = false))
        val ready = (states.last() as PlaybackState.SubtitlesReady).playback

        assertTrue(ready.subtitle.toString().contains("[redacted]"))
        assertTrue(!ready.subtitle.toString().contains("selected.vtt"))
    }

    private fun pickOf(trackId: String) = JsonObject(mapOf("subtitleTrackId" to JsonPrimitive(trackId)))
}
