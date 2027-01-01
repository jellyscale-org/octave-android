package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Track
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val JAPANESE_SOUND = "sound.jpn"
private const val ENGLISH_SOUND = "sound.eng"
private const val ENGLISH_TEXT = "text.eng"
private const val FRENCH_TEXT = "text.fra"

private fun folder(number: Int) = "/api/stream/v1/playbacks/${"q".repeat(41)}${"%02d".format(number)}/"

private fun sound(id: String, language: String?, default: Boolean = false) = Track(
    audioDescription = false,
    beside = false,
    channels = 2,
    codec = "aac",
    commentary = false,
    default = default,
    forced = false,
    hearingImpaired = false,
    id = id,
    image = false,
    kind = "audio",
    language = language,
    text = false,
    title = null,
)

private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.content

// The profile's languages go with every Play as hints. The viewer's own pick comes first, then the languages, then
// whatever the server chooses. The server here plays Japanese sound unless asked otherwise, and has English and French.
class PlaybackLanguagesTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock).apply { startAnswer = ::hinted }
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    private var kept: LanguagePreferences? = null
    private var tracks: List<Track>? = listOf(sound(JAPANESE_SOUND, "jpn", default = true), sound(ENGLISH_SOUND, "eng"))
    private val languages = object : ViewerLanguages {
        override fun preferences() = kept
        override fun tracks(versionId: String) = tracks
    }

    // Honors what a Play asks for: a pick first, then a hint, as the contract's selected ids say.
    private fun hinted(count: Int, request: JsonObject): ServerAnswer {
        val audio = request.text("audioTrackId") ?: ENGLISH_SOUND.takeIf { request.text("preferredAudioLanguage") == "eng" }
        val subtitle = request.text("subtitleTrackId")
            ?: ENGLISH_TEXT.takeIf { request.text("preferredSubtitleLanguage") == "eng" }
        val delivery = subtitle?.let {
            JsonObject(
                mapOf(
                    "delivery" to JsonPrimitive("webvtt"),
                    "fileOrder" to JsonNull,
                    "link" to JsonPrimitive("${folder(count + 1)}subtitles/selected.vtt"),
                    "reason" to JsonNull,
                    "trackId" to JsonPrimitive(it),
                ),
            )
        }
        val changes = mapOf(
            "id" to JsonPrimitive("p${count + 1}"),
            "startMs" to (request["startMs"] ?: JsonPrimitive(0)),
            "link" to JsonPrimitive("${folder(count + 1)}main.m3u8"),
            "selectedAudioTrackId" to (audio?.let(::JsonPrimitive) ?: JsonNull),
            "selectedSubtitleTrackId" to (subtitle?.let(::JsonPrimitive) ?: JsonNull),
            "subtitles" to JsonArray(listOfNotNull(delivery)),
        )
        return ServerAnswer.Answer(201, JsonObject(Published.playbacks().getValue("hls") + changes).toString())
    }

    private fun session(target: PlaybackTarget = PlaybackTarget("film")) = PlaybackSession(
        server,
        address,
        clock,
        target,
        { DeviceStatement(delivery = listOf("file", "hls")) },
        { states.add(it) },
        languages,
    )

    private fun asked(name: String) = server.startRequests.map { it.text(name) }

    private fun playing() = (states.last() as PlaybackState.Playing).playback

    private fun at(number: Int, positionMs: Long = 1_000) =
        PlayerPoint(positionMs, paused = false, link = "https://films.example${folder(number)}main.m3u8")

    // As a server that ends the playback says so to its next report.
    private fun endedByTheServer(session: PlaybackSession, number: Int) {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        session.changed(at(number))
        server.reportAnswer = { ServerAnswer.Answer(204, "") }
    }

    @Test
    fun theLanguagesGoWithPlayAndNoTrackIsPicked() {
        kept = LanguagePreferences("preferred", "eng", "eng", "always")
        session().start()

        assertEquals(listOf("eng"), asked("preferredAudioLanguage"))
        assertEquals(listOf("eng"), asked("preferredSubtitleLanguage"))
        assertEquals(listOf(null), asked("audioTrackId"))
        assertEquals(listOf(null), asked("subtitleTrackId"))
        assertEquals(ENGLISH_TEXT, playing().subtitle?.trackId)
        assertFalse(playing().subtitlePicked)
    }

    // The title may answer long after Play does, and the film waits for it.
    @Test
    fun howTheFilmIsSentIsKnownBeforeTheWaitForItsTracks() {
        val news = mutableListOf<String>()
        val slowTitle = object : ViewerLanguages by languages {
            override fun tracks(versionId: String): List<Track>? {
                news += "waits for the tracks"
                return null
            }
        }
        PlaybackSession(
            server,
            address,
            clock,
            PlaybackTarget("film"),
            { DeviceStatement(delivery = listOf("file", "hls")) },
            { if (it is PlaybackState.Playing) news += "plays" },
            slowTitle,
            onAnswered = { news += "sent in ${it.picture.shown}" },
        ).start()

        assertEquals(listOf("sent in hdr10", "waits for the tracks", "plays"), news)
    }

    // The film's own audio and no subtitles, as a profile starts, and languages that can't be had, ask for nothing.
    @Test
    fun theFilmPlaysAsItIsWithNoLanguagesToAskFor() {
        val none = listOf(null, LanguagePreferences("original", null, "eng", "off"))
        none.forEach {
            kept = it
            session().start()
            assertTrue(states.last() is PlaybackState.Playing)
        }
        assertEquals(listOf(null, null), asked("preferredAudioLanguage"))
        assertEquals(listOf(null, null), asked("preferredSubtitleLanguage"))
        assertTrue(server.ended.isEmpty())
    }

    // Which audio plays is known only once Play answers: where it isn't in the subtitles' language, that playback ends
    // and one with them is asked for, before the player hears of either.
    @Test
    fun subtitlesWhenNeededAreAskedForOnceTheAudioIsKnown() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        session().start()

        assertEquals(listOf("POST", "DELETE", "POST"), server.calls.map { it.method })
        assertEquals(listOf(null, "eng"), asked("preferredSubtitleLanguage"))
        assertEquals(listOf("p1"), server.ended)
        assertEquals(1, states.size)
        assertEquals(ENGLISH_TEXT, playing().subtitle?.trackId)
    }

    @Test
    fun subtitlesWhenNeededStayAwayOverAudioInTheirLanguage() {
        kept = LanguagePreferences("preferred", "eng", "eng", "when-needed")
        session().start()
        // A region doesn't make it another language.
        kept = LanguagePreferences("preferred", "eng", "eng-GB", "when-needed")
        session().start()

        assertEquals(listOf(null, null), asked("preferredSubtitleLanguage"))
        assertTrue(server.ended.isEmpty())
    }

    // Audio in no known language may be one the viewer doesn't speak.
    @Test
    fun subtitlesWhenNeededShowOverAudioInAnUnknownLanguage() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        listOf(listOf(sound(JAPANESE_SOUND, null, default = true)), null).forEach {
            tracks = it
            session().start()
            assertEquals(ENGLISH_TEXT, playing().subtitle?.trackId)
        }
    }

    // It is asked once more at most, whatever the second answer says.
    @Test
    fun aServerThatNeverPlaysTheSubtitlesIsAskedForThemOnce() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        server.startAnswer = { count, request -> hinted(count, JsonObject(request - "preferredSubtitleLanguage")) }
        session().start()

        assertEquals(2, server.startRequests.size)
        assertNull(playing().subtitle)
        assertEquals("eng", playing().askedSubtitleLanguage)
    }

    // Playing again after the server ended the film asks for the subtitles at once, as the audio is known by then.
    @Test
    fun aRestartAsksForTheSubtitlesStraightAway() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        val session = session()
        session.start()
        endedByTheServer(session, number = 2)

        assertEquals(listOf(null, "eng", "eng"), asked("preferredSubtitleLanguage"))
        // Hinted text loads before it takes over, as a picked one does.
        assertTrue(states.last() is PlaybackState.SubtitlesReady)
        session.takeOver(at(3).link!!, at(2))
        assertEquals(ENGLISH_TEXT, playing().subtitle?.trackId)
        assertFalse(playing().subtitlePicked)
    }

    @Test
    fun pickedAudioWinsAndDecidesWhetherSubtitlesAreNeeded() {
        kept = LanguagePreferences("preferred", "jpn", "eng", "when-needed")
        val session = session()
        session.start()
        session.chooseAudio(ENGLISH_SOUND, at(2))

        assertEquals(listOf("jpn", "jpn", null), asked("preferredAudioLanguage"))
        assertEquals(listOf(null, null, ENGLISH_SOUND), asked("audioTrackId"))
        assertEquals(listOf(null, "eng", null), asked("preferredSubtitleLanguage"))
        assertNull(playing().subtitle)
    }

    // The player went back from a track it couldn't play: asking for its language again would only bring it back.
    @Test
    fun audioThePlayerLeftIsNotAskedForByItsLanguageAgain() {
        kept = LanguagePreferences("preferred", "eng", null, "off")
        val session = session()
        session.start()
        session.keepAudio(null)
        endedByTheServer(session, number = 1)

        assertEquals(listOf("eng", null), asked("preferredAudioLanguage"))
    }

    @Test
    fun pickedSubtitlesWinOverTheLanguages() {
        kept = LanguagePreferences("original", null, "eng", "always")
        val session = session()
        session.start()
        session.chooseSubtitles(FRENCH_TEXT, at(1))
        session.takeOver(at(2).link!!, at(1))
        endedByTheServer(session, number = 2)

        assertEquals(listOf(null, FRENCH_TEXT, FRENCH_TEXT), asked("subtitleTrackId"))
        assertEquals(listOf("eng", null, null), asked("preferredSubtitleLanguage"))
        session.takeOver(at(3).link!!, at(2))
        assertTrue(playing().subtitlePicked)
    }

    // Off is the viewer's choice too: nothing later in the viewing brings subtitles back, nor does Android rebuilding
    // the app.
    @Test
    fun offWinsOverTheLanguages() {
        kept = LanguagePreferences("original", null, "eng", "always")
        val session = session()
        session.start()
        session.clearSubtitles()
        endedByTheServer(session, number = 1)
        session.chooseAudio(ENGLISH_SOUND, at(2))
        session(PlaybackTarget("film", subtitlesOff = true)).start()

        assertEquals(listOf("eng", null, null, null), asked("preferredSubtitleLanguage"))
        assertNull(playing().subtitle)
    }

    // A pick the server didn't play leaves subtitles off, as the player shows.
    @Test
    fun aRefusedPickLeavesSubtitlesOff() {
        kept = LanguagePreferences("original", null, "eng", "always")
        val session = session()
        session.start()
        server.startAnswer = { _, _ ->
            FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")
        }
        session.chooseSubtitles(FRENCH_TEXT, at(1))
        assertEquals(PlaybackState.SubtitlesRefused(FRENCH_TEXT, unavailable = true), states.last())
        server.startAnswer = ::hinted
        endedByTheServer(session, number = 1)

        assertEquals(listOf("eng", null, null), asked("preferredSubtitleLanguage"))
    }

    // Subtitles turned off while a playback with the languages' own waits to take over: it takes over without them.
    @Test
    fun offWhileHintedSubtitlesLoadLeavesThemOut() {
        kept = LanguagePreferences("original", null, "eng", "always")
        val session = session()
        session.start()
        session.chooseAudio(ENGLISH_SOUND, at(1))
        session.clearSubtitles()
        session.takeOver(at(2).link!!, at(1))

        assertNull(playing().subtitle)
        assertNull(playing().selectedSubtitleTrackId)
    }

    // Languages that didn't come are asked for again at Try again, and those that did are asked for once.
    @Test
    fun tryAgainAsksForLanguagesThatDidntCome() {
        val session = session()
        session.start()
        kept = LanguagePreferences("preferred", "eng", null, "off")
        session.retry(paused = false)
        kept = LanguagePreferences("preferred", "fra", null, "off")
        session.retry(paused = false)

        assertEquals(listOf(null, "eng", "eng"), asked("preferredAudioLanguage"))
    }

    // A viewer who leaves while the audio is looked up is asked nothing more for, and the playback started ends.
    @Test
    fun leavingBeforeTheSubtitlesAreAskedForEndsThePlayback() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        lateinit var session: PlaybackSession
        server.duringStart = { session.leave() }
        session = session()
        session.start()

        assertEquals(1, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
        assertTrue(states.isEmpty())
    }

    // A kept language choice refused with track-unavailable asks once more without it, with no track refusal message,
    // and plays.
    @Test
    fun trackUnavailableOnLanguageChoicesAsksOnceMoreWithoutThemAndPlays() {
        kept = LanguagePreferences("preferred", "jpn", "eng", "always")
        server.startAnswer = { count, request ->
            if (request.containsKey("preferredAudioLanguage") || request.containsKey("preferredSubtitleLanguage")) {
                FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")
            } else {
                hinted(count, request)
            }
        }
        session().start()

        assertEquals(listOf("jpn", null), asked("preferredAudioLanguage"))
        assertEquals(listOf("eng", null), asked("preferredSubtitleLanguage"))
        assertTrue(states.none { it is PlaybackState.AudioRefused || it is PlaybackState.SubtitlesRefused })
        assertTrue(states.last() is PlaybackState.Playing)
    }

    // A kept language choice refused with track-not-found asks once more without it, with no track refusal message,
    // and plays.
    @Test
    fun trackNotFoundOnLanguageChoicesAsksOnceMoreWithoutThemAndPlays() {
        kept = LanguagePreferences("preferred", "jpn", "eng", "always")
        server.startAnswer = { count, request ->
            if (request.containsKey("preferredAudioLanguage") || request.containsKey("preferredSubtitleLanguage")) {
                FakeServer.refusal(playbacksContract, "post", "404", "track-not-found")
            } else {
                hinted(count, request)
            }
        }
        session().start()

        assertEquals(listOf("jpn", null), asked("preferredAudioLanguage"))
        assertEquals(listOf("eng", null), asked("preferredSubtitleLanguage"))
        assertTrue(states.none { it is PlaybackState.AudioRefused || it is PlaybackState.SubtitlesRefused })
        assertTrue(states.last() is PlaybackState.Playing)
    }

    // If the second ask without the language hints is still refused, it stops after that single retry.
    @Test
    fun refusedLanguageChoicesRetryOnlyOnce() {
        kept = LanguagePreferences("preferred", "jpn", "eng", "always")
        server.startAnswer = { _, _ ->
            FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")
        }
        session().start()

        assertEquals(2, server.startRequests.size)
        assertEquals(listOf("jpn", null), asked("preferredAudioLanguage"))
        assertEquals(listOf("eng", null), asked("preferredSubtitleLanguage"))
        assertEquals(PlaybackState.Refused("track-unavailable", dev.octave.contract.Action.CHOOSE_ANOTHER), states.last())
    }

    // When a picked track is refused and then a Languages choice is refused on the second ask, the film drops the
    // Languages choice without a notice and plays on the third ask.
    @Test
    fun refusedLanguageChoiceAfterRefusedPickStillPlays() {
        kept = LanguagePreferences("preferred", "jpn", "eng", "always")
        server.startAnswer = { count, request ->
            val hasPick = request.containsKey("audioTrackId") || request.containsKey("subtitleTrackId")
            val hasHint = request.containsKey("preferredAudioLanguage") || request.containsKey("preferredSubtitleLanguage")
            if (hasPick || hasHint) {
                FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")
            } else {
                hinted(count, request)
            }
        }
        session(PlaybackTarget("film", subtitleTrackId = FRENCH_TEXT)).start()

        assertEquals(listOf(FRENCH_TEXT, null, null), asked("subtitleTrackId"))
        assertEquals(listOf("jpn", "jpn", null), asked("preferredAudioLanguage"))
        assertEquals(listOf(null, null, null), asked("preferredSubtitleLanguage"))
        assertEquals(1, states.count { it is PlaybackState.SubtitlesRefused })
        assertTrue(states.none { it is PlaybackState.AudioRefused })
        assertTrue(states.last() is PlaybackState.Playing)
    }
}
