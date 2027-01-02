package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.KeptChoice
import dev.octave.contract.LanguagePreferences
import dev.octave.contract.Track
import dev.octave.contract.TrackDelivery
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ENGLISH_SOUND = "sound.eng"
private const val COMMENTARY_SOUND = "sound.commentary"
private const val FRENCH_SOUND = "sound.fra"
private const val SIGNS = "signs.eng"
private const val FRENCH_SIGNS = "signs.fra"

private fun folder(number: Int) = "/api/stream/v1/playbacks/${"q".repeat(41)}${"%02d".format(number)}/"

private fun delivery(
    trackId: String,
    delivery: String,
    fileOrder: Int? = null,
    link: String? = null,
    reason: String? = null,
    autoSubtitle: String? = null,
    autoNeedsNewPlay: Boolean? = null,
) = JsonObject(
    buildMap {
        put("delivery", JsonPrimitive(delivery))
        put("fileOrder", JsonPrimitive(fileOrder))
        put("link", JsonPrimitive(link))
        put("reason", JsonPrimitive(reason))
        put("trackId", JsonPrimitive(trackId))
        if (autoSubtitle != null) {
            put("automaticSubtitleTrackId", JsonPrimitive(autoSubtitle))
            put("automaticSubtitleNeedsNewPlay", JsonPrimitive(autoNeedsNewPlay ?: false))
        }
    },
)

private fun wishes(signs: String, signsTrackId: String? = null) = JsonObject(
    buildMap {
        put("signs", JsonPrimitive(signs))
        signsTrackId?.let { put("signsTrackId", JsonPrimitive(it)) }
    },
)

private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull
private fun JsonObject.bool(name: String) = this[name]?.jsonPrimitive?.booleanOrNull

// How Play answers subtitle wishes (showSigns, subtitleWishes, automaticSubtitleTrackId, and subtitle reason values).
class SignsPlaybackTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock).apply { startAnswer = ::answer }
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    private var kept: LanguagePreferences? = null
    private val languages = object : ViewerLanguages {
        override fun preferences() = kept
    }

    private var fromFile = false
    private var answerWishes: JsonObject? = null
    private var answerKeptChoice: KeptChoice? = null
    private var answerSelectedSubtitle: String? = null
    private var answerSubtitles: List<JsonObject> = emptyList()
    private var answerAudio: List<JsonObject> = emptyList()
    private var refusesSigns = false
    private var device = DeviceStatement(delivery = listOf("file", "hls"))

    private fun answer(count: Int, request: JsonObject): ServerAnswer {
        val named = request.text("subtitleTrackId")
        if (named != null && refusesSigns) {
            return FakeServer.refusal(playbacksContract, "post", "422", "track-unavailable")
        }
        val selected = named ?: answerSelectedSubtitle
        val name = if (fromFile) "film.mkv" else "main.m3u8"
        val subtitles = if (named != null) {
            listOf(delivery(named, "webvtt", link = "${folder(count + 1)}subtitles/selected.vtt"))
        } else {
            answerSubtitles
        }
        val published = Published.playbacks().getValue("hls")
        val how = published.getValue("how").jsonObject
        val changes = buildMap {
            put("id", JsonPrimitive("p${count + 1}"))
            put("delivery", JsonPrimitive(if (fromFile) "file" else "hls"))
            put("how", how)
            put("startMs", request["startMs"] ?: JsonPrimitive(0))
            put("link", JsonPrimitive("${folder(count + 1)}$name"))
            put("audio", JsonArray(answerAudio))
            put("selectedAudioTrackId", JsonPrimitive(request.text("audioTrackId") ?: ENGLISH_SOUND))
            put("selectedSubtitleTrackId", JsonPrimitive(selected))
            put("subtitles", JsonArray(subtitles))
            if (named == null) answerWishes?.let { put("subtitleWishes", it) }
            if (named == null) answerKeptChoice?.let { put("keptChoice", Json.encodeToJsonElement(it)) }
        }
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
    )

    private fun asked(name: String) = server.startRequests.map { it.text(name) }
    private fun askedBool(name: String) = server.startRequests.map { it.bool(name) }
    private fun playing() = states.filterIsInstance<PlaybackState.Playing>().last().playback

    private fun at(number: Int) =
        PlayerPoint(1_000, paused = false, link = "https://films.example${folder(number)}${if (fromFile) "film.mkv" else "main.m3u8"}")

    @Test
    fun signsChosenByTheServerShowInASinglePlay() {
        answerSelectedSubtitle = SIGNS
        answerSubtitles = listOf(delivery(SIGNS, "webvtt", link = "${folder(1)}subtitles/selected.vtt"))
        answerWishes = wishes("shown")

        session().start()

        assertEquals(1, server.startRequests.size)
        assertEquals(listOf(true), askedBool("showSigns"))
        assertEquals(SIGNS, playing().selectedSubtitleTrackId)
        assertEquals("shown", playing().subtitleWishes?.signs)
        assertFalse(playing().subtitlePicked)
        assertTrue(playing().subtitle is PickedSubtitle.Text)
    }

    @Test
    fun notDeliveredSignsMarkedNotYetAreAskedForOnceMoreByTrackIdWithoutWishes() {
        answerSubtitles = listOf(delivery(SIGNS, "unavailable", reason = "not-yet"))
        answerWishes = wishes("not-delivered", SIGNS)

        session().start()

        assertEquals(listOf(null, SIGNS), asked("subtitleTrackId"))
        assertEquals(listOf(true, null), askedBool("showSigns"))
        assertEquals(listOf("p1"), server.ended)
        assertEquals(SIGNS, playing().selectedSubtitleTrackId)
        assertFalse(playing().subtitlePicked)
    }

    @Test
    fun notDeliveredNotYetSignsGiveUpWithoutFailingTheFilmIfFirstWontEnd() {
        answerSubtitles = listOf(delivery(SIGNS, "unavailable", reason = "not-yet"))
        answerWishes = wishes("not-delivered", SIGNS)
        server.deleteAnswer = { ServerAnswer.Answer(500, "{}") }

        session().start()

        assertEquals(1, server.startRequests.size)
        assertNull(playing().selectedSubtitleTrackId)
        assertEquals(PlaybackState.SignsNotShown(SIGNS, unavailable = false), states.last())
    }

    @Test
    fun notDeliveredNotYetSignsThatAreRefusedFallBackWithoutCrashingAndEmitNotice() {
        answerSubtitles = listOf(delivery(SIGNS, "unavailable", reason = "not-yet"))
        answerWishes = wishes("not-delivered", SIGNS)
        refusesSigns = true

        session().start()

        assertEquals(listOf(null, SIGNS, null), asked("subtitleTrackId"))
        assertNull(playing().selectedSubtitleTrackId)
        assertEquals(PlaybackState.SignsNotShown(SIGNS, unavailable = true), states.last())
    }

    @Test
    fun notDeliveredSignsMarkedPlayerCannotShowDoNotAskAgain() {
        answerSubtitles = listOf(delivery(SIGNS, "unavailable", reason = "player-cannot-show"))
        answerWishes = wishes("not-delivered", SIGNS)

        session().start()

        assertEquals(1, server.startRequests.size)
        assertNull(playing().selectedSubtitleTrackId)
        assertEquals(PlaybackState.SignsNotShown(SIGNS, unavailable = true), states.last())
    }

    @Test
    fun unknownWishValuesAreTreatedAsNotShown() {
        answerWishes = JsonObject(mapOf("language" to JsonPrimitive("future-value"), "signs" to JsonPrimitive("future-signs")))

        session().start()

        assertEquals(1, server.startRequests.size)
        assertNull(playing().selectedSubtitleTrackId)
        assertTrue(states.none { it is PlaybackState.SignsNotShown })
    }

    @Test
    fun switchingToCommentaryInFileRemovesSignsAndSwitchingBackBringsThemBack() {
        fromFile = true
        answerSelectedSubtitle = SIGNS
        answerSubtitles = listOf(delivery(SIGNS, "in-file", fileOrder = 0))
        answerAudio = listOf(
            delivery(ENGLISH_SOUND, "in-file", fileOrder = 0, autoSubtitle = SIGNS, autoNeedsNewPlay = false),
            delivery(COMMENTARY_SOUND, "in-file", fileOrder = 1),
        )
        answerWishes = wishes("shown")
        val session = session()
        session.start()

        session.keepAudio(COMMENTARY_SOUND, at(1))
        assertEquals(PlaybackState.SignsChanged(null), states.last())

        session.keepAudio(ENGLISH_SOUND, at(1))
        val back = (states.last() as PlaybackState.SignsChanged).signs
        assertEquals(SIGNS, back?.trackId)
        assertEquals(1, server.startRequests.size)
    }

    @Test
    fun switchingAudioInFileWithNeedsNewPlayAsksPlayWithSameWishesAndWithoutForcingStream() {
        fromFile = true
        answerSelectedSubtitle = SIGNS
        answerSubtitles = listOf(delivery(SIGNS, "in-file", fileOrder = 0))
        answerAudio = listOf(
            delivery(ENGLISH_SOUND, "in-file", fileOrder = 0, autoSubtitle = SIGNS, autoNeedsNewPlay = false),
            delivery(FRENCH_SOUND, "in-file", fileOrder = 1, autoSubtitle = FRENCH_SIGNS, autoNeedsNewPlay = true),
        )
        answerWishes = wishes("shown")
        val session = session()
        session.start()

        answerSelectedSubtitle = FRENCH_SIGNS
        answerSubtitles = listOf(delivery(FRENCH_SIGNS, "webvtt", link = "${folder(2)}subtitles/selected.vtt"))
        session.keepAudio(FRENCH_SOUND, at(1))

        assertEquals(2, server.startRequests.size)
        val second = server.startRequests.last()
        assertEquals(FRENCH_SOUND, second.text("audioTrackId"))
        assertNull(second.text("subtitleTrackId"))
        assertEquals(true, second.bool("showSigns"))
        // Not forced to HLS streamOnly just because automaticSubtitleNeedsNewPlay was true.
        assertEquals("""["file","hls"]""", second["device"]?.jsonObject?.get("delivery").toString())
        assertTrue(states.last() is PlaybackState.Playing)
        assertEquals(FRENCH_SIGNS, playing().selectedSubtitleTrackId)
    }

    @Test
    fun viewerOffAndPickWinOverAutomaticSubtitleOnInFileAudioSwitch() {
        fromFile = true
        answerSelectedSubtitle = SIGNS
        answerSubtitles = listOf(delivery(SIGNS, "in-file", fileOrder = 0))
        answerAudio = listOf(
            delivery(ENGLISH_SOUND, "in-file", fileOrder = 0, autoSubtitle = SIGNS, autoNeedsNewPlay = false),
            delivery(FRENCH_SOUND, "in-file", fileOrder = 1, autoSubtitle = FRENCH_SIGNS, autoNeedsNewPlay = true),
        )
        answerWishes = wishes("shown")
        val session = session()
        session.start()

        session.clearSubtitles()
        session.keepAudio(FRENCH_SOUND, at(1))
        assertEquals(1, server.startRequests.size)
        assertTrue(states.none { it is PlaybackState.SignsChanged })
    }

    // The Play that names the signs says nothing of the kept subtitles, and the viewer is still told.
    @Test
    fun keptSubtitlesThatAreNotSentAreToldOfBesideSignsThatNeedAPlay() {
        answerKeptChoice = KeptChoice(audio = "used", subtitles = "not-delivered", subtitleTrackId = "kept")
        answerSubtitles = listOf(delivery(SIGNS, "unavailable", reason = "not-yet"))
        answerWishes = wishes("not-delivered", SIGNS)
        val session = session()

        session.start()

        assertEquals(2, server.startRequests.size)
        val playing = states.filterIsInstance<PlaybackState.Playing>().single().playback
        assertEquals(SIGNS, playing.selectedSubtitleTrackId)
        assertEquals("not-delivered", playing.keptChoice?.subtitles)
        assertEquals("kept", playing.keptChoice?.subtitleTrackId)
    }

    @Test
    fun aKeptOffStaysOffOnAnInFileSoundSwitchAndAsksForNoSigns() {
        fromFile = true
        answerKeptChoice = KeptChoice(subtitles = "used")
        answerAudio = listOf(
            delivery(ENGLISH_SOUND, "in-file", fileOrder = 0),
            delivery(FRENCH_SOUND, "in-file", fileOrder = 1, autoSubtitle = FRENCH_SIGNS, autoNeedsNewPlay = true),
        )
        answerSubtitles = listOf(delivery(SIGNS, "unavailable", reason = "not-yet"))
        answerWishes = wishes("not-delivered", SIGNS)
        val session = session()
        session.start()

        session.keepAudio(FRENCH_SOUND, at(1))

        assertEquals(1, server.startRequests.size)
        assertNull(playing().selectedSubtitleTrackId)
        assertTrue(states.none { it is PlaybackState.SignsChanged })
    }

    @Test
    fun leftOutSignsAreNotShownAgainInTheSameViewing() {
        fromFile = true
        answerSelectedSubtitle = SIGNS
        answerSubtitles = listOf(delivery(SIGNS, "in-file", fileOrder = 0))
        answerAudio = listOf(
            delivery(ENGLISH_SOUND, "in-file", fileOrder = 0, autoSubtitle = SIGNS, autoNeedsNewPlay = false),
            delivery(COMMENTARY_SOUND, "in-file", fileOrder = 1),
        )
        answerWishes = wishes("shown")
        val session = session()
        session.start()

        session.leaveOutSigns(SIGNS)
        session.keepAudio(COMMENTARY_SOUND, at(1))
        session.keepAudio(ENGLISH_SOUND, at(1))
        assertTrue(states.none { it is PlaybackState.SignsChanged })

        session.relimit(at(1))
        assertNull(playing().selectedSubtitleTrackId)
    }

    @Test
    fun cannotShowRespectsPlayerCannotShowAndAllowsNotYet() {
        val track = Track(
            audioDescription = false,
            beside = false,
            channels = null,
            codec = "subrip",
            commentary = false,
            default = false,
            forced = true,
            hearingImpaired = false,
            id = SIGNS,
            image = false,
            kind = "subtitle",
            language = "eng",
            text = true,
            title = null,
        )
        val unshowable = listOf(TrackDelivery(delivery = "unavailable", fileOrder = null, reason = "player-cannot-show", trackId = SIGNS))
        val notYet = listOf(TrackDelivery(delivery = "unavailable", fileOrder = null, reason = "not-yet", trackId = SIGNS))

        assertTrue(cannotShow(track, "hls", unshowable, drawsPictures = true))
        assertFalse(cannotShow(track, "hls", notYet, drawsPictures = true))
    }
}
