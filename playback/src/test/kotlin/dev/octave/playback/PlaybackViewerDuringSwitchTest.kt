package dev.octave.playback

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The contract's tracks.
private const val firstSound = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.1"
private const val secondSound = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.2"
private const val contractSubtitle = "b6c1d9a2-4e8f-4a37-9b25-7c0d1e2f3a45.3"

// What the viewer did last, pause, place or pick, is what counts once the server has answered.
class PlaybackViewerDuringSwitchTest {
    private val viewing = SlowViewing()
    private val server = viewing.server
    private val session = viewing.session

    private fun startAndPlay() {
        session.start()
        viewing.tick(19)
    }

    // The answers from the second Play on: the account is at its limit once, then `then` answers.
    private fun atTheLimit(then: (Int, JsonObject) -> ServerAnswer) {
        server.startAnswer = { count, request ->
            if (count == 1) refusedPlay(409, "account-stream-limit", "retry") else then(count, request)
        }
    }

    // The viewer pauses while the Play after `count` others is out.
    private fun pausingDuringPlay(count: Int) {
        val answer = server.startAnswer
        server.startAnswer = { asked, request ->
            if (asked == count) {
                viewing.paused = true
                viewing.wait(5)
            }
            answer(asked, request)
        }
    }

    @Test
    fun aPauseMadeJustBeforeAQuickSwitchIsKept() {
        startAndPlay()
        val picked = viewing.point()
        viewing.paused = true
        session.sample(viewing.point())

        session.chooseAudio("french-sound", picked)

        assertTrue(viewing.startsPaused)
    }

    @Test
    fun aPauseOnTheReplacedPlayerHoldsForTheNextPickFromIt() {
        startAndPlay()
        val first = viewing.link
        session.chooseAudio(secondSound, viewing.point(first))
        val picked = viewing.point(first)
        viewing.paused = true
        session.sample(viewing.point(first))

        session.chooseAudio(firstSound, picked)

        assertEquals(3, server.startRequests.size)
        assertTrue(viewing.startsPaused)
    }

    @Test
    fun aPauseMadeWhileASoundIsAskedAgainAtTheLimitIsKept() {
        atTheLimit(::ownLink)
        pausingDuringPlay(2)
        startAndPlay()

        session.chooseAudio("french-sound", viewing.point())

        assertTrue(viewing.startsPaused)
    }

    @Test
    fun aPauseMadeWhileSubtitlesAreAskedAgainAtTheLimitIsKept() {
        atTheLimit(::ownLink)
        pausingDuringPlay(2)
        startAndPlay()

        session.chooseSubtitles(contractSubtitle, viewing.point())

        assertTrue(viewing.startsPaused)
    }

    @Test
    fun aPauseMadeWhileAnEndedFilmIsAskedAgainIsKept() {
        pausingDuringPlay(1)
        startAndPlay()
        viewing.firstPlaybackAnswers(FakeServer.refusal(reportsContract, "post", "410", "playback-ended"))

        viewing.tick(1)

        assertTrue(viewing.startsPaused)
    }

    // A playback with a text subtitle waits to take over, and ending it takes 20 seconds, in which `during` happens.
    private fun endingAWaitingPlaybackTakesLong() {
        server.startAnswer = ::withText
        startAndPlay()
        session.chooseSubtitles("english-text", viewing.point())
        server.deleteAnswer = {
            server.deleteAnswer = { ServerAnswer.Answer(204, "") }
            viewing.paused = true
            viewing.wait(20)
            ServerAnswer.Answer(204, "")
        }
    }

    @Test
    fun aSoundAskedAfterAWaitingPlaybackIsEndedStartsWhereTheViewerIsByThen() {
        endingAWaitingPlaybackTakesLong()
        // The new sound's playback has no text to load, so it shows at once.
        server.startAnswer = ::ownLink

        session.chooseAudio("french-sound", viewing.point())

        assertTrue("asked from ${viewing.askedStartMs()}", viewing.askedStartMs() >= 39_000)
        assertTrue(viewing.startsPaused)
    }

    @Test
    fun subtitlesAskedAfterAWaitingPlaybackIsEndedStartWhereTheViewerIsByThen() {
        endingAWaitingPlaybackTakesLong()

        session.chooseSubtitles("french-text", viewing.point())

        assertTrue("asked from ${viewing.askedStartMs()}", viewing.askedStartMs() >= 39_000)
    }

    @Test
    fun aFailedPlayersLastReportSaysWhereTheViewerGotWhileAWaitingPlaybackWasEnded() {
        endingAWaitingPlaybackTakesLong()

        session.playerFailed(viewing.point())

        assertTrue(viewing.reportsOf("p1").last().positionMs() >= 39_000)
    }

    @Test
    fun subtitlesAlreadyPlayingAskNoSecondPlayAndAreKept() {
        // The new sound comes with subtitles by the profile's language, so nobody has picked them yet.
        server.startAnswer = { count, request ->
            val changes = mapOf("selectedSubtitleTrackId" to JsonPrimitive(contractSubtitle))
            if (count == 1) ownLink(count, request).with(changes) else ownLink(count, request)
        }
        session.start()
        val first = viewing.link
        session.chooseAudio("french-sound", viewing.point(first))

        session.chooseSubtitles(contractSubtitle, viewing.point(first))

        assertEquals(2, server.startRequests.size)
        session.relimit(viewing.point())
        assertEquals(contractSubtitle, viewing.asked("subtitleTrackId"))
    }

    @Test
    fun subtitlesTheAnswerLeavesOutAreSaidRefusedAndNoLongerAsked() {
        atTheLimit { count, request ->
            ownLink(count, request).with(mapOf("selectedSubtitleTrackId" to JsonNull))
        }
        startAndPlay()

        session.chooseSubtitles(contractSubtitle, viewing.point())

        assertTrue(PlaybackState.SubtitlesRefused(contractSubtitle, unavailable = false) in viewing.states)
        session.relimit(viewing.point())
        assertNull(viewing.asked("subtitleTrackId"))
    }

    // The film plays, and a text subtitle the viewer picked waits for the app to load it.
    private fun pickTextStillLoading() {
        server.startAnswer = ::withText
        startAndPlay()
        session.chooseSubtitles("english-text", viewing.point())
    }

    @Test
    fun aSubtitlePickStillLoadingIsAskedWithTheSoundPickedNext() {
        pickTextStillLoading()

        session.chooseAudio("french-sound", viewing.point())

        assertEquals("english-text", viewing.asked("subtitleTrackId"))
        assertEquals("french-sound", viewing.asked("audioTrackId"))
    }

    @Test
    fun aSubtitlePickStillLoadingIsAskedAgainWhenTheSoundPickedNextIsRefused() {
        pickTextStillLoading()
        server.startAnswer = { count, request ->
            if (count == 2) refusedPlay(422, "track-unavailable") else withText(count, request)
        }

        session.chooseAudio("french-sound", viewing.point())

        assertEquals(4, server.startRequests.size)
        assertEquals("english-text", viewing.asked("subtitleTrackId"))
        assertNull(viewing.asked("audioTrackId"))
        assertTrue(PlaybackState.AudioRefused("french-sound") in viewing.states)
        session.takeOver(viewing.heldLink, viewing.point())
        assertEquals("english-text", viewing.playing.selectedSubtitleTrackId)
    }

    @Test
    fun aSubtitlePickStillLoadingIsAskedAgainWhenThePlaybackEnds() {
        pickTextStillLoading()
        viewing.firstPlaybackAnswers(FakeServer.refusal(reportsContract, "post", "410", "playback-ended"))

        viewing.tick(10)

        assertEquals(3, server.startRequests.size)
        assertEquals("english-text", viewing.asked("subtitleTrackId"))
    }

    @Test
    fun aSubtitlePickStillLoadingIsAskedUnderANewPictureLimit() {
        pickTextStillLoading()

        session.halt()
        session.takeOver(viewing.heldLink, viewing.point())
        session.relimit(viewing.point())

        assertEquals("english-text", viewing.asked("subtitleTrackId"))
    }

    @Test
    fun subtitlesPickedAsTheFilmEndedAreAskedByTryAgain() {
        startAndPlay()
        viewing.firstPlaybackAnswers(FakeServer.refusal(reportsContract, "post", "401"))
        viewing.tick(1)

        session.chooseSubtitles(contractSubtitle, viewing.point())
        session.retry(paused = false)

        assertEquals(contractSubtitle, viewing.asked("subtitleTrackId"))
    }

    @Test
    fun subtitlesAskedByTryAgainAndLeftOutOfTheAnswerAreSaidRefused() {
        startAndPlay()
        viewing.firstPlaybackAnswers(FakeServer.refusal(reportsContract, "post", "401"))
        viewing.tick(1)
        server.startAnswer = { count, request ->
            ownLink(count, request).with(mapOf("selectedSubtitleTrackId" to JsonNull))
        }

        session.chooseSubtitles(contractSubtitle, viewing.point())
        session.retry(paused = false)

        assertTrue(PlaybackState.SubtitlesRefused(contractSubtitle, unavailable = false) in viewing.states)
    }
}
