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

    // The switch holds when the server ends the playback after it: the next Play asks for the same track.
    @Test
    fun theChosenTrackIsAskedForAgainAfterTheServerEndsThePlayback() {
        limitOfOne()
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()
        session.chooseAudio(FRENCH, PlayerPoint(30_000, paused = false))
        clock.now += 1_000
        session.tick(PlayerPoint(31_000, paused = false))

        assertEquals(FRENCH, asked("audioTrackId").last())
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
        assertEquals(PlaybackState.SubtitlesRefused(MISSING), states.last())
        assertTrue(server.ended.isEmpty())
        assertFalse(states.contains(PlaybackState.Restarting))
    }
}
