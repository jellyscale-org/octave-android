package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

private const val ENDS_SOON = "conversion-stopped"

// What the server says about a conversion that may stop, and the stop.
class PlaybackConversionTest {
    private val clock = FakeClock()
    private val server = FakeServer(clock)
    private val states = mutableListOf<PlaybackState>()
    private val address = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address
    private val device = DeviceStatement(delivery = listOf("file"), file = DeviceStatementFile(containers = listOf("mkv")))

    private fun session() = PlaybackSession(server, address, clock, PlaybackTarget("film"), { device }, { states.add(it) })

    private fun live(endsSoon: String?) = ServerAnswer.Answer(204, "", endsSoon)

    // Reports are due every 10 seconds, so each pass of this many seconds sends one.
    private fun report(session: PlaybackSession, positionMs: Long = 20_000L) {
        repeat(10) {
            clock.now += 1_000
            session.tick(PlayerPoint(positionMs, paused = false))
        }
    }

    // The warning is told when it starts and when it ends, comes again, and never pauses or restarts the film.
    @Test
    fun theWarningIsToldWhenItBeginsAndEndsAndCanComeBack() {
        val answers = listOf(live(ENDS_SOON), live(ENDS_SOON), live(null), live(ENDS_SOON))
        server.reportAnswer = { count -> answers[count] }
        val session = session()
        session.start()

        answers.indices.forEach { report(session) }

        assertEquals(
            listOf(PlaybackState.EndsSoon(true), PlaybackState.EndsSoon(false), PlaybackState.EndsSoon(true)),
            states.filterIsInstance<PlaybackState.EndsSoon>(),
        )
        assertEquals(1, server.startRequests.size)
        assertEquals(emptyList<String>(), server.ended)
        assertFalse(server.reportBodies.any { it.getValue("paused").jsonPrimitive.content.toBoolean() })
    }

    // A value that isn't the one reason, or isn't a single value, is no warning.
    @Test
    fun anUnknownOrMalformedValueIsNoWarning() {
        val values = listOf("playback-ended", "slower", "", "Conversion-Stopped", " conversion-stopped", "conversion-stopped, conversion-stopped")
        server.reportAnswer = { count -> live(values[count]) }
        val session = session()
        session.start()

        values.forEach { report(session) }

        assertEquals(emptyList<PlaybackState>(), states.filterIsInstance<PlaybackState.EndsSoon>())
    }

    // The stop is told with the place the film was, without the silent restart other ends get, and Try again plays
    // from that place.
    @Test
    fun aConversionThatStoppedIsToldAndPlaysAgainFromWhereTheFilmWas() {
        server.reportAnswer = { FakeServer.refusal(reportsContract, "post", "410", "conversion-stopped") }
        val session = session()
        session.start()

        report(session, positionMs = 42_500L)

        assertEquals(PlaybackState.ConversionStopped(42_500L), states.last())
        assertEquals(1, server.startRequests.size)

        server.reportAnswer = { live(null) }
        session.retry(paused = false)

        assertEquals(2, server.startRequests.size)
        assertEquals(42_500, server.startRequests.last().getValue("startMs").jsonPrimitive.int)
    }

    // A warning back on the new playback was already said; one after a report without it is a new one.
    @Test
    fun aWarningBackOnANewPlayWasAlreadySaid() {
        val answers = listOf(live(ENDS_SOON), null, live(ENDS_SOON), live(null), live(ENDS_SOON))
        server.reportAnswer = { count -> answers[count] ?: FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()

        answers.indices.forEach { report(session) }

        assertEquals(
            listOf(false, true, false),
            states.filterIsInstance<PlaybackState.EndsSoon>().filter { it.coming }.map { it.alreadySaid },
        )
    }

    // A new play after a warning clears it before the film opens, so the notice never outlives the stream it was about.
    @Test
    fun aNewPlayClearsTheWarningBeforeTheFilmOpens() {
        server.reportAnswer = { count -> if (count == 0) live(ENDS_SOON) else FakeServer.refusal(reportsContract, "post", "410", "playback-ended") }
        val session = session()
        session.start()

        report(session)
        report(session)

        val told = states.filter { it is PlaybackState.EndsSoon || it is PlaybackState.Playing }
        assertEquals(
            listOf("Playing", "EndsSoon", "EndsSoon", "Playing"),
            told.map { it::class.simpleName },
        )
        assertEquals(listOf(true, false), told.filterIsInstance<PlaybackState.EndsSoon>().map { it.coming })
    }
}
