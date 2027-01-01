package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.LanguagePreferences
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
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

private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull

private fun JsonObject.bool(name: String) = this[name]?.jsonPrimitive?.booleanOrNull

// The profile's saved language wishes go with every Play so the server decides once. The viewer's own pick or Off
// sends no wishes and wins over the server's choice.
class PlaybackLanguagesTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock).apply { startAnswer = ::hinted }
    private val states = mutableListOf<PlaybackState>()
    private val address = (dev.octave.session.ServerAddress.parse("https://films.example") as dev.octave.session.ParsedAddress.Ready).address

    private var kept: LanguagePreferences? = null
    private val languages = object : ViewerLanguages {
        override fun preferences() = kept
    }

    // Honors what a Play asks for: a pick first, then subtitle wishes, as the contract specifies.
    private fun hinted(count: Int, request: JsonObject): ServerAnswer {
        val audio = request.text("audioTrackId")
            ?: ENGLISH_SOUND.takeIf { request.text("preferredAudioLanguage") == "eng" }
            ?: JAPANESE_SOUND
        val languageWish = request.text("preferredSubtitleLanguage")
        val mode = request.text("subtitleMode") ?: "always"
        val needed = languageWish != null && (mode != "when-needed" || audio != ENGLISH_SOUND)
        val subtitle = request.text("subtitleTrackId")
            ?: ENGLISH_TEXT.takeIf { needed && languageWish == "eng" }
        val wishes = if (request.text("subtitleTrackId") == null && (languageWish != null || request.bool("showSigns") == true)) {
            JsonObject(
                buildMap {
                    if (languageWish != null) {
                        put(
                            "language",
                            JsonPrimitive(
                                when {
                                    !needed -> "not-needed"
                                    subtitle != null -> "shown"
                                    else -> "no-track"
                                },
                            ),
                        )
                    }
                    if (request.bool("showSigns") == true && (languageWish == null || subtitle == null)) {
                        put("signs", JsonPrimitive("no-track"))
                    }
                },
            )
        } else {
            null
        }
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
        val changes = buildMap {
            put("id", JsonPrimitive("p${count + 1}"))
            put("startMs", request["startMs"] ?: JsonPrimitive(0))
            put("link", JsonPrimitive("${folder(count + 1)}main.m3u8"))
            put("selectedAudioTrackId", JsonPrimitive(audio))
            put("selectedSubtitleTrackId", subtitle?.let(::JsonPrimitive) ?: JsonNull)
            put("subtitles", JsonArray(listOfNotNull(delivery)))
            wishes?.let { put("subtitleWishes", it) }
        }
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

    private fun askedBool(name: String) = server.startRequests.map { it.bool(name) }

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
    fun theLanguagesAndModeAndSignsWishGoWithPlayAndNoTrackIsPicked() {
        kept = LanguagePreferences("preferred", "eng", "eng", "always")
        session().start()

        assertEquals(listOf("eng"), asked("preferredAudioLanguage"))
        assertEquals(listOf("eng"), asked("preferredSubtitleLanguage"))
        assertEquals(listOf("always"), asked("subtitleMode"))
        assertEquals(listOf(true), askedBool("showSigns"))
        assertEquals(listOf(null), asked("audioTrackId"))
        assertEquals(listOf(null), asked("subtitleTrackId"))
        assertEquals(ENGLISH_TEXT, playing().subtitle?.trackId)
        assertEquals("shown", playing().subtitleWishes?.language)
        assertFalse(playing().subtitlePicked)
    }

    @Test
    fun howTheFilmIsSentIsKnownBeforePlayingWithNoExtraWait() {
        val news = mutableListOf<String>()
        PlaybackSession(
            server,
            address,
            clock,
            PlaybackTarget("film"),
            { DeviceStatement(delivery = listOf("file", "hls")) },
            { if (it is PlaybackState.Playing) news += "plays" },
            languages,
            onAnswered = { news += "sent in ${it.picture.shown}" },
        ).start()

        assertEquals(listOf("sent in hdr10", "plays"), news)
    }

    // Saved mode of off (or no preferences) still asks for signs, with no preferred subtitle language or mode.
    @Test
    fun savedOffAndNoPreferencesSendOnlyShowSigns() {
        listOf(null, LanguagePreferences("original", null, "eng", "off")).forEach {
            kept = it
            session().start()
            assertTrue(states.last() is PlaybackState.Playing)
        }
        assertEquals(listOf(null, null), asked("preferredAudioLanguage"))
        assertEquals(listOf(null, null), asked("preferredSubtitleLanguage"))
        assertEquals(listOf(null, null), asked("subtitleMode"))
        assertEquals(listOf(true, true), askedBool("showSigns"))
        assertTrue(server.ended.isEmpty())
    }

    // The server decides when-needed on the very first Play: the film never starts twice for a subtitle.
    @Test
    fun subtitlesWhenNeededAreDecidedInOnePlay() {
        kept = LanguagePreferences("original", null, "eng", "when-needed")
        session().start()

        assertEquals(listOf("POST"), server.calls.map { it.method })
        assertEquals(listOf("eng"), asked("preferredSubtitleLanguage"))
        assertEquals(listOf("when-needed"), asked("subtitleMode"))
        assertEquals(listOf(true), askedBool("showSigns"))
        assertTrue(server.ended.isEmpty())
        assertEquals(1, states.size)
        assertEquals(ENGLISH_TEXT, playing().subtitle?.trackId)
        assertEquals("shown", playing().subtitleWishes?.language)
    }

    @Test
    fun subtitlesWhenNeededAreReportedNotNeededOverAudioInTheirLanguage() {
        kept = LanguagePreferences("preferred", "eng", "eng", "when-needed")
        session().start()

        assertEquals(listOf("when-needed"), asked("subtitleMode"))
        assertEquals("not-needed", playing().subtitleWishes?.language)
        assertNull(playing().subtitle)
        assertTrue(server.ended.isEmpty())
    }

    @Test
    fun pickedAudioWinsAndResendsTheWishesForTheNewSound() {
        kept = LanguagePreferences("preferred", "jpn", "eng", "when-needed")
        val session = session()
        session.start()
        session.chooseAudio(ENGLISH_SOUND, at(1))

        assertEquals(listOf("jpn", null), asked("preferredAudioLanguage"))
        assertEquals(listOf(null, ENGLISH_SOUND), asked("audioTrackId"))
        assertEquals(listOf("eng", "eng"), asked("preferredSubtitleLanguage"))
        assertEquals(listOf("when-needed", "when-needed"), asked("subtitleMode"))
        assertEquals(listOf(true, true), askedBool("showSigns"))
        assertEquals("not-needed", playing().subtitleWishes?.language)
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
    fun pickedSubtitlesSendNoWishesAndWinOverTheLanguages() {
        kept = LanguagePreferences("original", null, "eng", "always")
        val session = session()
        session.start()
        session.chooseSubtitles(FRENCH_TEXT, at(1))
        session.takeOver(at(2).link!!, at(1))
        endedByTheServer(session, number = 2)

        assertEquals(listOf(null, FRENCH_TEXT, FRENCH_TEXT), asked("subtitleTrackId"))
        assertEquals(listOf("eng", null, null), asked("preferredSubtitleLanguage"))
        assertEquals(listOf("always", null, null), asked("subtitleMode"))
        assertEquals(listOf(true, null, null), askedBool("showSigns"))
        session.takeOver(at(3).link!!, at(2))
        assertTrue(playing().subtitlePicked)
    }

    // Off is the viewer's choice too: nothing later in the viewing sends wishes, nor does Android rebuilding the app.
    @Test
    fun offSendsNoWishesAndWinsOverTheLanguages() {
        kept = LanguagePreferences("original", null, "eng", "always")
        val session = session()
        session.start()
        session.clearSubtitles()
        endedByTheServer(session, number = 1)
        session.chooseAudio(ENGLISH_SOUND, at(2))
        session(PlaybackTarget("film", subtitlesOff = true)).start()

        // The first Play, before the viewer chose anything, says nothing of Off.
        assertEquals(listOf(null, true, true, true), askedBool("subtitlesOff"))
        assertEquals(listOf("eng", null, null, null), asked("preferredSubtitleLanguage"))
        assertEquals(listOf("always", null, null, null), asked("subtitleMode"))
        assertEquals(listOf(true, null, null, null), askedBool("showSigns"))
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
        assertEquals(listOf(true, null, null), askedBool("showSigns"))
        assertEquals(listOf(null, null, true), askedBool("subtitlesOff"))
    }

    @Test
    fun pickingSubtitlesAgainEndsOff() {
        val session = session()
        session.start()
        session.clearSubtitles()
        session.chooseSubtitles(FRENCH_TEXT, at(1))
        session.takeOver(at(2).link!!, at(1))
        endedByTheServer(session, number = 2)

        assertEquals(listOf(null, null, null), askedBool("subtitlesOff"))
        assertEquals(listOf(null, FRENCH_TEXT, FRENCH_TEXT), asked("subtitleTrackId"))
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

    // A kept language choice refused with track-unavailable asks once more without hints, with no track refusal message.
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
        assertEquals(listOf(true, null), askedBool("showSigns"))
        assertTrue(states.none { it is PlaybackState.AudioRefused || it is PlaybackState.SubtitlesRefused })
        assertTrue(states.last() is PlaybackState.Playing)
    }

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
