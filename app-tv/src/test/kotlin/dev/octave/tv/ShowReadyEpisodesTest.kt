package dev.octave.tv

import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.ShowPageState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// A show whose first episode has no version ready yet: Play takes the first that is, and an episode not ready plays
// nothing.
class ShowReadyEpisodesTest {
    private val page = SampleShowPage(
        show = SampleTitle.Show("A Show", seasons = 1, episodeMinutes = 30, id = "show"),
        note = null,
        art = SampleArt(),
        firstYear = 2020,
        lastYear = null,
        seasons = listOf(
            SampleSeason(
                1,
                listOf(
                    SampleEpisodeFacts(number = 1, title = "Pilot", minutes = 30, id = "first", ready = false),
                    SampleEpisodeFacts(number = 2, title = "Second", minutes = 30, id = "second"),
                ),
            ),
        ),
    )

    private val asked = mutableListOf<PlayAsk>()
    private val state = ShowPageState(page, KeyGate(), play = { asked += it })

    @Test
    fun playTakesTheFirstEpisodeReadyToPlay() {
        assertEquals(EpisodeAt(0, 1), state.first)

        state.playFirst()

        assertEquals(listOf("second"), asked.map { it.titleId })
    }

    @Test
    fun anEpisodeNotReadyPlaysNothing() {
        state.playEpisode(EpisodeAt(0, 0))

        assertTrue(asked.isEmpty())
    }
}
