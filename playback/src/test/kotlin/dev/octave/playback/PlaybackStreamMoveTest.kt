package dev.octave.playback

import dev.octave.contract.LanguagePreferences
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val OLD_SOUND = "old-english"
private const val NEW_SOUND = "new-english"
private const val NEW_VERSION = "moved-version"
private const val DELIVERY_CONTRACT = "/api/{version}/playbacks/{playbackId}/delivery"

// What the session holds of a film the server moved to another stream: the report says the delivery changed, and the
// delivery answer says what plays now.
class PlaybackStreamMoveTest {
    // The profile wants English subtitles always.
    private val languages = object : ViewerLanguages {
        override fun preferences() = LanguagePreferences("original", null, "eng", "always")
    }
    private val viewing = SlowViewing(languages = languages)
    private val server = viewing.server
    private val session = viewing.session

    private fun changedAt(revision: Int) = ServerAnswer.Answer(204, "", deliveryRevision = revision.toString())

    private fun delivering(
        revision: Int,
        versionId: String = NEW_VERSION,
        soundId: String = NEW_SOUND,
        subtitleId: String? = null,
        wishes: JsonObject? = null,
    ): ServerAnswer {
        val published = Published.examples(DELIVERY_CONTRACT, "get", "200").getValue("200").jsonObject
        val changes = buildMap {
            put("revision", JsonPrimitive(revision))
            put("versionId", JsonPrimitive(versionId))
            put("selectedAudioTrackId", JsonPrimitive(soundId))
            subtitleId?.let { put("selectedSubtitleTrackId", JsonPrimitive(it)) }
            wishes?.let { put("subtitleWishes", it) }
        }
        return ServerAnswer.Answer(200, JsonObject(published + changes).toString())
    }

    private val changes get() = viewing.states.filterIsInstance<PlaybackState.DeliveryChanged>()

    private val reads get() = server.calls.filter { it.path.endsWith("/delivery") }.map { it.path }

    // Reports are due every ten seconds.
    private fun reports(count: Int) = viewing.tick(count * 10)

    private fun startWithSound() {
        server.startAnswer = { count, request ->
            ownLink(count, request).with(mapOf("selectedAudioTrackId" to JsonPrimitive(OLD_SOUND)))
        }
        session.start()
    }

    @Test
    fun theVersionNowPlayingIsReadOnceForEachChangeTheReportsTellOf() {
        startWithSound()
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1) }

        reports(3)

        assertEquals(listOf("/api/v1/playbacks/p1/delivery"), reads)
        assertEquals(listOf(NEW_VERSION to NEW_SOUND), changes.map { it.versionId to it.selectedAudioTrackId })
        assertEquals(1, server.startRequests.size)
        assertEquals(3, viewing.reportsOf("p1").size)
    }

    @Test
    fun aReadThatFailsChangesNothingAndIsMadeAgainAfterTheNextReport() {
        startWithSound()
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { ServerAnswer.NoAnswer }

        reports(1)
        assertEquals(emptyList<PlaybackState.DeliveryChanged>(), changes)

        server.deliveryAnswer = { delivering(1) }
        reports(2)

        assertEquals(2, reads.size)
        assertEquals(listOf(NEW_VERSION), changes.map { it.versionId })
    }

    @Test
    fun aLaterPlayNamesTheVersionAndTheSoundNowPlaying() {
        startWithSound()
        session.keepAudio(OLD_SOUND)
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1) }
        reports(1)

        session.relimit(viewing.point())

        assertEquals(NEW_VERSION, viewing.asked("versionId"))
        assertEquals(NEW_SOUND, viewing.asked("audioTrackId"))
    }

    @Test
    fun nothingSaysAnotherVersionPlaysOnceTheFilmMovesToTheOneAskedFor() {
        val chosen = JsonObject(mapOf("asked" to JsonPrimitive(NEW_VERSION), "because" to JsonPrimitive("not-ready")))
        server.startAnswer = { count, request -> ownLink(count, request).with(mapOf("chosen" to chosen)) }
        session.start()
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1) }

        reports(1)

        val started = viewing.states.filterIsInstance<PlaybackState.Playing>().last().playback
        assertEquals(NEW_VERSION, started.chosen?.asked)
        assertNull(started.delivering(changes.single()).chosen)
    }

    // The film moves to what `delivering` says, and a Play follows.
    private fun moveAndPlayAgain(delivering: ServerAnswer = delivering(1)) {
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering }
        reports(1)
        session.relimit(viewing.point())
    }

    // A subtitle track belongs to its version, so the version moved to has no such track.
    @Test
    fun aSubtitleKeptFromTheVersionBeforeIsNotAskedOfTheOneNowPlaying() {
        startWithSound()
        session.keepSubtitles("kept-text")

        moveAndPlayAgain()

        assertNull(viewing.asked("subtitleTrackId"))
        assertEquals("eng", viewing.asked("preferredSubtitleLanguage"))
    }

    @Test
    fun subtitlesTurnedOffStayOffOnTheVersionMovedTo() {
        startWithSound()
        session.clearSubtitles()

        moveAndPlayAgain()

        assertNull(viewing.asked("subtitleTrackId"))
        assertNull(viewing.asked("preferredSubtitleLanguage"))
    }

    @Test
    fun aSubtitleKeptIsStillAskedWhenTheMoveStaysOnTheVersion() {
        startWithSound()
        session.keepSubtitles("kept-text")

        moveAndPlayAgain(delivering(1, versionId = viewing.playing.versionId))

        assertEquals("kept-text", viewing.asked("subtitleTrackId"))
    }

    @Test
    fun aSubtitleStillLoadingWhenTheFilmMovesIsNotAskedOfTheVersionNowPlaying() {
        server.startAnswer = ::withText
        session.start()
        session.chooseSubtitles("english-text", viewing.point())
        viewing.firstPlaybackAnswers(changedAt(1))
        server.deliveryAnswer = { delivering(1) }
        reports(1)

        session.chooseAudio(NEW_SOUND, viewing.point())

        assertEquals(NEW_VERSION, viewing.asked("versionId"))
        assertNull(viewing.asked("subtitleTrackId"))
    }

    // Reports go on while the change is read, and one of them can say the playback has ended.
    @Test
    fun aPlaybackThatEndedWhileTheChangeWasReadTakesNothingFromIt() {
        startWithSound()
        val version = viewing.playing.versionId
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = {
            server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
            viewing.wait(25)
            delivering(1)
        }

        reports(1)

        assertEquals(2, viewing.reportsOf("p1").size)
        assertEquals(emptyList<PlaybackState.DeliveryChanged>(), changes)

        server.reportAnswer = { ServerAnswer.Answer(204, "") }
        viewing.tick(1)

        assertEquals(2, server.startRequests.size)
        assertEquals(version, viewing.asked("versionId"))
    }

    // A report goes out while a slow Play does, and hears of the change then.
    private fun changeHeardWhileAPickIsOut(answer: (count: Int, request: JsonObject) -> ServerAnswer) {
        startWithSound()
        server.startAnswer = answer
        viewing.slowPlays(15)
        viewing.firstPlaybackAnswers(changedAt(1))
        server.deliveryAnswer = { delivering(1) }
        session.chooseAudio(NEW_SOUND, viewing.point())
    }

    @Test
    fun aChangeHeardWhileAPickIsOutSaysNothingOfThePlaybackThatReplacesThatOne() {
        changeHeardWhileAPickIsOut(::ownLink)

        reports(2)

        assertEquals(emptyList<String>(), reads)
        assertEquals(emptyList<PlaybackState.DeliveryChanged>(), changes)
    }

    @Test
    fun aChangeHeardWhileARefusedPickWasOutIsReadAfterTheNextReport() {
        changeHeardWhileAPickIsOut { _, _ -> refusedPlay(422, "track-unavailable") }

        reports(1)

        assertEquals(listOf(NEW_VERSION), changes.map { it.versionId })
    }

    // A subtitle pick waits for its text to load while the film still on screen reports on.
    @Test
    fun aChangeHeardWhileASubtitlePickLoadsIsSaidOfTheFilmShownAndThePickStillTakesOver() {
        server.startAnswer = ::withText
        session.start()
        session.chooseSubtitles("english-text", viewing.point())
        viewing.firstPlaybackAnswers(changedAt(1))
        server.deliveryAnswer = { delivering(1) }

        reports(1)
        session.takeOver(viewing.heldLink, viewing.point())
        reports(1)

        assertEquals(listOf("/api/v1/playbacks/p1/delivery"), reads)
        assertEquals(listOf(NEW_VERSION), changes.map { it.versionId })
        val playing = viewing.states.filterIsInstance<PlaybackState.Playing>().last().playback
        assertEquals("english-text", playing.selectedSubtitleTrackId)
    }

    // Each Play counts its changes afresh.
    @Test
    fun theFirstChangeOfTheNextPlaybackIsReadToo() {
        startWithSound()
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1) }
        reports(1)

        session.relimit(viewing.point())
        reports(1)

        assertEquals(listOf("/api/v1/playbacks/p1/delivery", "/api/v1/playbacks/p2/delivery"), reads)
    }

    @Test
    fun aStreamMoveUpdatesTheAutomaticSubtitleToSelectedVtt() {
        server.startAnswer = ::withText
        session.start()
        val wishes = JsonObject(mapOf("signs" to JsonPrimitive("shown")))
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1, versionId = viewing.playing.versionId, subtitleId = "moved-signs", wishes = wishes) }

        reports(1)

        val change = changes.single()
        assertEquals("moved-signs", change.selectedSubtitleTrackId)
        assertEquals("shown", change.subtitleWishes?.signs)
        assertTrue(change.subtitle is PickedSubtitle.Text)
        assertTrue((change.subtitle as PickedSubtitle.Text).link.url.endsWith("/subtitles/selected.vtt"))
    }

    @Test
    fun aStreamMoveWithNoSubtitleClearsTheAutomaticSubtitle() {
        server.startAnswer = ::withText
        session.start()
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1, versionId = viewing.playing.versionId, subtitleId = null) }

        reports(1)

        val change = changes.single()
        assertNull(change.selectedSubtitleTrackId)
        assertNull(change.subtitle)
    }

    @Test
    fun viewerOffAndSameVersionPickWinOverAStreamMove() {
        server.startAnswer = ::withText
        session.start()
        session.clearSubtitles()
        server.reportAnswer = { changedAt(1) }
        server.deliveryAnswer = { delivering(1, versionId = viewing.playing.versionId, subtitleId = "moved-signs") }

        reports(1)

        val offChange = changes.single()
        assertNull(offChange.selectedSubtitleTrackId)
        assertNull(offChange.subtitle)

        session.keepSubtitles("kept-text")
        server.reportAnswer = { changedAt(2) }
        server.deliveryAnswer = { delivering(2, versionId = viewing.playing.versionId, subtitleId = "other-signs") }
        reports(1)

        assertNull(changes.last().selectedSubtitleTrackId)
        assertNull(changes.last().subtitle)
    }
}
