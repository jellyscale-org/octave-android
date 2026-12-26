package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FRENCH = "french"
private const val ENGLISH = "subtitle.en"
private const val MISSING = "missing"

private fun refusal(status: Int, reason: String, action: String) =
    ServerAnswer.Answer(status, """{"action":"$action","reason":"$reason","service":"jellyscale"}""")

// Switching audio or subtitles while the account may hold one live playback: the playback being replaced counts, so
// it ends first and its replacement is asked once more.
class PlaybackAccountLimitTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock)
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address

    private fun session() = PlaybackSession(
        server,
        address,
        clock,
        PlaybackTarget("film"),
        { DeviceStatement(delivery = listOf("file", "hls")) },
        { states.add(it) },
    )

    // A server as the account limit of one makes it: the server judges a track before the limit, and a Play that would
    // be the second live playback is refused, starting nothing and ending nothing.
    private fun limitOfOne(otherDeviceHolds: Boolean = false) {
        var started = 0
        server.startAnswer = { count, request ->
            val missing = listOf("audioTrackId", "subtitleTrackId").any { request[it]?.jsonPrimitive?.content == MISSING }
            val live = started - server.ended.size
            when {
                missing -> refusal(422, "track-unavailable", "choose-another")
                live >= 1 || (otherDeviceHolds && started > 0) -> refusal(409, "account-stream-limit", "retry")
                else -> FakeServer.started(count, request).also { started += 1 }
            }
        }
    }

    private fun asked(key: String) = server.startRequests.map { it[key]?.jsonPrimitive?.content }

    private fun assertSwitched(paused: Boolean) {
        assertEquals(listOf("p1"), server.ended)
        assertTrue(states.contains(PlaybackState.Restarting))
        assertTrue(states.none { it is PlaybackState.AudioRefused || it is PlaybackState.SubtitlesRefused })
        assertTrue(states.none { it is PlaybackState.Refused || it == PlaybackState.Failed })
        assertEquals(paused, (states.last() as PlaybackState.Playing).startPaused)
    }

    private fun switchAudio(paused: Boolean) {
        limitOfOne()
        val session = session()
        session.start()
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = paused))

        assertSwitched(paused)
        assertEquals(listOf(null, FRENCH, FRENCH), asked("audioTrackId"))
        assertEquals(30_000, server.startRequests.last().getValue("startMs").jsonPrimitive.content.toInt())
    }

    private fun switchSubtitles(paused: Boolean) {
        limitOfOne()
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(30_000, paused = paused))

        assertSwitched(paused)
        assertEquals(listOf(null, ENGLISH, ENGLISH), asked("subtitleTrackId"))
    }

    @Test
    fun anAudioSwitchFromAPlayingFilmPlaysTheChosenTrack() = switchAudio(paused = false)

    @Test
    fun anAudioSwitchFromAPausedFilmPlaysTheChosenTrackPaused() = switchAudio(paused = true)

    @Test
    fun aSubtitleSwitchFromAPlayingFilmPlaysTheChosenTrack() = switchSubtitles(paused = false)

    @Test
    fun aSubtitleSwitchFromAPausedFilmPlaysTheChosenTrackPaused() = switchSubtitles(paused = true)

    // The switch holds when the server ends the playback after it: the next Play asks for the same tracks.
    @Test
    fun theChosenTracksAreAskedForAgainAfterTheServerEndsThePlayback() {
        limitOfOne()
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(20_000, paused = false))
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))
        clock.now += 10_000
        session.tick(PlayerPoint(31_000, paused = false))

        // Start, two switches, each asked twice, and the restart after the report the server refused.
        assertEquals(6, server.startRequests.size)
        assertEquals(1, server.reportCalls.size)
        assertEquals(FRENCH, asked("audioTrackId").last())
        assertEquals(ENGLISH, asked("subtitleTrackId").last())
    }

    // The playback couldn't be ended: it stays the one playing, nothing is asked again, and the pick says it isn't
    // available. Leaving still ends it.
    @Test
    fun aPlaybackThatCouldNotBeEndedStaysTheOnePlaying() {
        limitOfOne()
        server.deleteAnswer = { ServerAnswer.NoAnswer }
        val session = session()
        session.start()
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))

        assertEquals(PlaybackState.AudioRefused(FRENCH), states.last())
        assertEquals(2, server.startRequests.size)
        clock.now += 10_000
        session.tick(PlayerPoint(40_000, paused = false))
        assertEquals("/api/v1/playbacks/p1/reports", server.reportCalls.last().path)
        session.stop(41_000)
        assertEquals(listOf("p1", "p1"), server.ended)
    }

    @Test
    fun aSubtitlePickWhoseOldPlaybackCouldNotBeEndedSaysSoAndKeepsTheFilm() {
        limitOfOne()
        server.deleteAnswer = { refusal(503, "unavailable", "retry") }
        val session = session()
        session.start()
        session.chooseSubtitles(ENGLISH, PlayerPoint(30_000, paused = false))

        assertEquals(PlaybackState.SubtitlesRefused(ENGLISH, unavailable = false), states.last())
        assertEquals(2, server.startRequests.size)
    }

    // The server says the TV is signed out: that is the answer, not a failed Play.
    @Test
    fun aSignedOutAnswerWhileEndingTheOldPlaybackFollowsTheSignInPath() {
        limitOfOne()
        server.deleteAnswer = { refusal(401, "not-signed-in", "sign-in") }
        val session = session()
        session.start()
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))

        assertEquals(PlaybackState.Refused("not-signed-in", Action.SIGN_IN), states.last())
        assertEquals(2, server.startRequests.size)
    }

    // The player gave up waiting while the first ask was out: nothing ends and nothing is asked again.
    @Test
    fun aSwitchOvertakenByTheWatchdogAsksNothingMore() {
        limitOfOne()
        val session = session()
        session.start()
        server.duringStart = { session.halt() }
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))

        assertEquals(2, server.startRequests.size)
        assertTrue(server.ended.isEmpty())
    }

    // The viewer left while the old playback was ending: the replacement is never asked for.
    @Test
    fun leavingWhileTheOldPlaybackEndsAsksNothingMore() {
        limitOfOne()
        val session = session()
        session.start()
        server.deleteAnswer = {
            session.leave()
            ServerAnswer.Answer(204, "")
        }
        session.chooseSubtitles(ENGLISH, PlayerPoint(30_000, paused = false))

        assertEquals(2, server.startRequests.size)
    }

    // The track went away between the two asks: the film plays again with the server's own choice, and the pick says so.
    @Test
    fun aPickTheServerCantPlayOnTheSecondAskGivesWayToTheServersChoice() {
        server.startAnswer = { count, request ->
            when {
                count == 1 -> refusal(409, "account-stream-limit", "retry")
                request["audioTrackId"] != null -> refusal(422, "track-unavailable", "choose-another")
                else -> FakeServer.started(count, request)
            }
        }
        val session = session()
        session.start()
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))

        assertEquals(listOf(null, FRENCH, FRENCH, null), asked("audioTrackId"))
        assertTrue(states.contains(PlaybackState.AudioRefused(FRENCH)))
        assertTrue(states.last() is PlaybackState.Playing)
    }

    // Another device took the room meanwhile: the film has ended, and Try again asks for the chosen track.
    @Test
    fun aSecondRefusalAtTheLimitEndsTheFilmAndKeepsThePickForTryAgain() {
        limitOfOne(otherDeviceHolds = true)
        val session = session()
        session.start()
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))

        assertEquals(PlaybackState.Refused("account-stream-limit", Action.RETRY), states.last())
        assertEquals(listOf("p1"), server.ended)
        session.retry(paused = false)
        assertEquals(FRENCH, asked("audioTrackId").last())
    }

    // A track the server can't play is refused as that, not as the limit: nothing ends, and the film goes on.
    @Test
    fun aTrackTheServerCantPlayKeepsThePlaybackAtTheLimit() {
        limitOfOne()
        val session = session()
        session.start()
        session.chooseAudio(MISSING, PlayerPoint(30_000, paused = false))
        assertEquals(PlaybackState.AudioRefused(MISSING), states.last())

        session.chooseSubtitles(MISSING, PlayerPoint(31_000, paused = false))
        assertEquals(PlaybackState.SubtitlesRefused(MISSING, unavailable = true), states.last())
        assertTrue(server.ended.isEmpty())
        assertFalse(states.contains(PlaybackState.Restarting))
    }
}
