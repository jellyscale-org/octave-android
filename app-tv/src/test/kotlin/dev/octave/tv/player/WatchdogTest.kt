package dev.octave.tv.player

import dev.octave.player.LoadTrouble
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

private const val PLACE_MS = 600_000L

// Waiting for more of the film, meant to play.
private fun waiting(firstFrameShown: Boolean = true, loading: Boolean = false, trouble: LoadTrouble? = null) = PlayerState(
    phase = PlayerPhase.BUFFERING,
    playWhenReady = true,
    firstFrameShown = firstFrameShown,
    loading = loading,
    loadTrouble = trouble,
)

private val PLAYING = PlayerState(phase = PlayerPhase.READY, playWhenReady = true, firstFrameShown = true)

private fun midFilm(player: PlayerState, positionMs: Long = PLACE_MS, paused: Boolean = false) =
    Sight(player, positionMs, paused, pausedStart = false)

// A start: the film is held paused for its opening, which is not the viewer's pause.
private fun starting(player: PlayerState?) = Sight(player, player?.let { 0L }, paused = true, pausedStart = false)

// How long, in looks a second apart, until the watchdog gives up; null if not within `seconds`.
private fun Watchdog.givesUpAfter(seconds: Int, sight: () -> Sight): Int? =
    (1..seconds).firstOrNull { look(sight()) != null }

// The bounds and what counts as a wait, as the viewer meets them.
internal class WatchdogTest {
    // No first frame: the start gives up at 15 s, whether or not the player is still fetching, and says it never
    // started. A playback still being asked for, with no player yet, counts too.
    @Test
    fun aStartWithNoFirstFrameGivesUpAtFifteenSeconds() {
        assertEquals(15, Watchdog().givesUpAfter(120) { starting(waiting(firstFrameShown = false)) })
        assertEquals(15, Watchdog().givesUpAfter(120) { starting(waiting(firstFrameShown = false, loading = true)) })
        assertEquals(15, Watchdog().givesUpAfter(120) { starting(null) })

        val watchdog = Watchdog()
        repeat(14) { watchdog.look(starting(waiting(firstFrameShown = false))) }
        val gaveUp = checkNotNull(watchdog.look(starting(waiting(firstFrameShown = false))))
        assertFalse(gaveUp.started)
    }

    // Mid-film, still fetching gets a minute; a wait with nothing being fetched gets 15 s. Either says it started.
    @Test
    fun aWaitMidFilmGivesUpAtAMinuteWhileFetchingAndFifteenSecondsOtherwise() {
        assertEquals(60, Watchdog().givesUpAfter(120) { midFilm(waiting(loading = true)) })
        assertEquals(15, Watchdog().givesUpAfter(120) { midFilm(waiting(loading = false)) })

        val watchdog = Watchdog()
        watchdog.look(midFilm(PLAYING))
        val gaveUp = (1..15).firstNotNullOfOrNull { watchdog.look(midFilm(waiting())) }
        assertEquals(true, gaveUp?.started)
    }

    // A film that started before a silent restart still started: its new player, from the same place, waits mid-film.
    @Test
    fun aFilmThatShowedAPictureKeepsStoppingRatherThanNotStarting() {
        val watchdog = Watchdog()
        watchdog.look(midFilm(PLAYING))
        val gaveUp = (1..15).firstNotNullOfOrNull { watchdog.look(midFilm(waiting(firstFrameShown = false))) }

        assertEquals(true, gaveUp?.started)
    }

    // A playback that replaces the one playing gets a new player, which has shown no picture yet: fetching, it has the
    // start's bound and not the minute, though the film is still one that had started.
    @Test
    fun aNewPlayerThatNeverShowsAPictureGivesUpAtFifteenSeconds() {
        val watchdog = Watchdog()
        watchdog.look(midFilm(PLAYING))
        val replacement = midFilm(waiting(firstFrameShown = false, loading = true))

        assertEquals(15, watchdog.givesUpAfter(120) { replacement })
    }

    // The replacement's seconds count from when the old playback ended, not from when the film ran dry, and not over
    // again when its player arrives.
    @Test
    fun aReplacementGetsTheStartsBoundFromWhenTheOldPlaybackEnded() {
        val watchdog = Watchdog()
        watchdog.look(midFilm(PLAYING))
        val fetching = waiting(loading = true)
        assertNull(watchdog.givesUpAfter(40) { midFilm(fetching) })

        val ended = Sight(fetching, PLACE_MS, paused = false, pausedStart = false, replaced = true)
        assertNull(watchdog.givesUpAfter(5) { ended })
        val replacement = midFilm(waiting(firstFrameShown = false, loading = true))

        assertEquals(10, watchdog.givesUpAfter(120) { replacement })
    }

    // Waits just short of the bound, with the film moving between them, never add up, however many there are.
    @Test
    fun repeatedWaitsUnderTheBoundNeverGiveUp() {
        val watchdog = Watchdog()
        var position = PLACE_MS
        repeat(20) {
            repeat(14) { assertNull(watchdog.look(midFilm(waiting(), position))) }
            position += 1_000
            assertNull(watchdog.look(midFilm(PLAYING, position)))
        }
    }

    // Any movement of the film ends a wait, even one the player still calls a wait.
    @Test
    fun theFilmMovingEndsTheWait() {
        val watchdog = Watchdog()
        repeat(14) { watchdog.look(midFilm(waiting(), PLACE_MS)) }
        assertNull(watchdog.look(midFilm(waiting(), PLACE_MS + 40)))

        assertEquals(15, watchdog.givesUpAfter(120) { midFilm(waiting(), PLACE_MS + 40) })
    }

    // A film paused by the viewer, a start that waits paused for them, a film held back while another app has the
    // sound, and a film that ended wait on nothing, for as long as it takes.
    @Test
    fun nothingTheViewerOrTheTvHoldsGivesUp() {
        val pausedStart = Sight(waiting(firstFrameShown = false), 0L, paused = true, pausedStart = true)
        val suppressed = PLAYING.copy(suppressed = true)
        val ended = PLAYING.copy(phase = PlayerPhase.ENDED)

        assertNull(Watchdog().givesUpAfter(600) { midFilm(waiting(), paused = true) })
        assertNull(Watchdog().givesUpAfter(600) { pausedStart })
        assertNull(Watchdog().givesUpAfter(600) { midFilm(suppressed) })
        assertNull(Watchdog().givesUpAfter(600) { midFilm(ended) })
    }

    // Paused, a film whose loads keep failing is still waiting on the server, not on the viewer: it gives up at the
    // fetching bound rather than asking forever.
    @Test
    fun aPausedFilmWhoseLoadsKeepFailingGivesUpAtTheFetchingBound() {
        val failing = waiting(firstFrameShown = false, loading = true, trouble = LoadTrouble.NO_ANSWER)
        val pausedStart = Sight(failing, 0L, paused = true, pausedStart = true)
        val pausedMidFilm = midFilm(waiting(loading = true, trouble = LoadTrouble.NOT_READY), paused = true)

        assertEquals(60, Watchdog().givesUpAfter(120) { pausedStart })
        assertEquals(60, Watchdog().givesUpAfter(120) { pausedMidFilm })
    }

    // It gives up once, with what the player last saw go wrong; a rest, as while Octave is put away, starts the wait
    // again.
    @Test
    fun itGivesUpOnceWithWhatThePlayerSawAndARestStartsTheWaitAgain() {
        val watchdog = Watchdog()
        repeat(14) { watchdog.look(midFilm(waiting())) }
        watchdog.rest()
        assertNull(watchdog.givesUpAfter(14) { midFilm(waiting()) })

        val gaveUp = watchdog.look(midFilm(waiting(trouble = LoadTrouble.NOT_READY)))
        assertEquals(LoadTrouble.NOT_READY, gaveUp?.trouble)
        assertNull(watchdog.givesUpAfter(120) { midFilm(waiting()) })
    }
}
