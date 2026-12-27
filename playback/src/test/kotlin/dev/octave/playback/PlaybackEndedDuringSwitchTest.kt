package dev.octave.playback

import dev.octave.contract.Action
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun reportRefusal(status: String, name: String = status) = FakeServer.refusal(reportsContract, "post", status, name)

// What a report says of the playing playback while a switch of sound or subtitles still waits: at most one playback
// is live afterwards, at most one more Play is asked, and the pick is not lost.
class PlaybackEndedDuringSwitchTest {
    private val viewing = SlowViewing()
    private val server = viewing.server
    private val session = viewing.session

    // The film plays, then the switch's Play takes 40 seconds and answers as `second` does.
    private fun switchWhile(report: ServerAnswer, second: (Int, JsonObject) -> ServerAnswer) {
        val first = server.startAnswer
        server.startAnswer = { count, request ->
            if (count != 1) {
                first(count, request)
            } else {
                viewing.wait(40)
                second(count, request)
            }
        }
        session.start()
        viewing.tick(19)
        viewing.firstPlaybackAnswers(report)
    }

    private fun endedSwitchingAudio(second: (Int, JsonObject) -> ServerAnswer) {
        switchWhile(reportRefusal("410", "playback-ended"), second)
        session.chooseAudio("french-sound", viewing.point())
    }

    private fun endedSwitchingSubtitles(report: ServerAnswer, second: (Int, JsonObject) -> ServerAnswer) {
        switchWhile(report, second)
        session.chooseSubtitles("english-text", viewing.point())
    }

    // The server says once that the playback ended: nothing more is reported of it.
    private fun assertOneReportOfTheEndedPlayback() = assertEquals(1, viewing.reportsOf("p1", fromMs = 19_000).size)

    @Test
    fun aPlaybackEndedDuringAnAudioSwitchIsReplacedByThePick() {
        endedSwitchingAudio(::ownLink)
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertEquals(2, server.startRequests.size)
        assertEquals("french-sound", viewing.asked("audioTrackId"))
        assertEquals(listOf("p1"), server.ended)
        assertTrue(viewing.states.last() is PlaybackState.Playing)
    }

    @Test
    fun aPickTheServerCannotSendPlaysTheEndedFilmAgainOnce() {
        endedSwitchingAudio { _, _ -> refusedPlay(422, "track-unavailable") }
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertTrue(PlaybackState.AudioRefused("french-sound") in viewing.states)
        assertEquals(3, server.startRequests.size)
        assertNull(viewing.asked("audioTrackId"))
        assertEquals(listOf("p1"), server.ended)
    }

    @Test
    fun putAwayAFilmEndedDuringASwitchIsAskedAgainOnceTheViewerIsBack() {
        session.putAway()
        endedSwitchingAudio { _, _ -> refusedPlay(422, "track-unavailable") }
        viewing.tick(40)
        assertEquals(2, server.startRequests.size)

        session.comeBack()
        viewing.tick(40)

        assertEquals(3, server.startRequests.size)
    }

    @Test
    fun aSwitchRefusedOutrightEndsTheFilmWithoutAnotherPlay() {
        endedSwitchingAudio { _, _ -> refusedPlay(422, "device-cannot-play") }
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertEquals(PlaybackState.Refused("device-cannot-play", Action.CHOOSE_ANOTHER), viewing.states.last())
        assertEquals(2, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
    }

    @Test
    fun aSwitchThatGetsNoAnswerFailsWithoutAnotherPlay() {
        endedSwitchingAudio { _, _ -> ServerAnswer.NoAnswer }
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertEquals(PlaybackState.Failed, viewing.states.last())
        assertEquals(2, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
    }

    @Test
    fun aPlaybackEndedWhileNewSubtitlesLoadIsReplacedByTheirs() {
        server.startAnswer = ::withText
        endedSwitchingSubtitles(reportRefusal("410", "playback-ended"), ::withText)
        viewing.tick(20)
        assertEquals(2, server.startRequests.size)
        assertEquals(emptyList<String>(), server.ended)

        session.takeOver(viewing.heldLink, viewing.point())
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertEquals(2, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
        assertTrue(viewing.states.last() is PlaybackState.Playing)
    }

    @Test
    fun newSubtitlesThatDoNotLoadPlayTheEndedFilmAgainOnce() {
        server.startAnswer = ::withText
        endedSwitchingSubtitles(reportRefusal("410", "playback-ended"), ::withText)

        session.clearSubtitles()
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertEquals(3, server.startRequests.size)
        assertEquals(listOf("p2", "p1"), server.ended)
        assertTrue(viewing.states.last() is PlaybackState.Playing)
    }

    @Test
    fun aSubtitleSwitchThatFailsPlaysTheEndedFilmAgainOnce() {
        server.startAnswer = ::withText
        endedSwitchingSubtitles(reportRefusal("410", "playback-ended")) { _, _ -> ServerAnswer.NoAnswer }
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertTrue(PlaybackState.SubtitlesRefused("english-text", unavailable = false) in viewing.states)
        assertEquals(3, server.startRequests.size)
        assertEquals(listOf("p1"), server.ended)
        assertTrue(viewing.states.last() is PlaybackState.Playing)
    }

    @Test
    fun aSignOutHeardDuringASwitchIsSaidWithoutAnotherPlay() {
        server.startAnswer = ::withText
        endedSwitchingSubtitles(reportRefusal("401")) { _, _ -> refusedPlay(401, "not-signed-in", "sign-in") }
        viewing.tick(20)

        assertOneReportOfTheEndedPlayback()
        assertEquals(PlaybackState.Refused("not-signed-in", Action.SIGN_IN), viewing.states.last())
        assertEquals(2, server.startRequests.size)
    }

    @Test
    fun aConversionStoppedDuringAFailedSwitchSaysWhere() {
        server.startAnswer = ::withText
        endedSwitchingSubtitles(reportRefusal("410", "conversion-stopped")) { _, _ -> ServerAnswer.NoAnswer }
        viewing.tick(1)

        assertOneReportOfTheEndedPlayback()
        assertTrue(viewing.states.last() is PlaybackState.ConversionStopped)
        assertEquals(2, server.startRequests.size)
    }

    @Test
    fun aReportThatFailsDuringASwitchIsSentAgainWhenDue() {
        switchWhile(ServerAnswer.NoAnswer, ::ownLink)

        session.chooseAudio("french-sound", viewing.point())

        assertEquals(listOf(20_000L, 30_000L, 40_000L, 50_000L), viewing.reportsOf("p1", fromMs = 19_000).map { it.atMs })
        assertEquals(2, server.startRequests.size)
        assertTrue(viewing.states.last() is PlaybackState.Playing)
    }
}
