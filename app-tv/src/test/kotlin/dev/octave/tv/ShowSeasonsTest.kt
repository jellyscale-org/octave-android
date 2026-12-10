package dev.octave.tv

import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.ShowPageState
import dev.octave.tv.title.ShowSpot
import org.junit.Assert.assertEquals
import org.junit.Test

// The season tabs' dwell: the episodes follow the season with focus once it rests there, and only that season.
class ShowSeasonsTest {
    // The first season played, the second to watch.
    private val page = SampleShowPage(
        show = SampleTitle.Show("A Show", seasons = 2, episodeMinutes = 30),
        note = null,
        art = SampleArt(),
        firstYear = 2020,
        lastYear = null,
        seasons = listOf(
            SampleSeason(1, listOf(SampleEpisodeFacts(number = 1, title = null, minutes = 30, watched = true))),
            SampleSeason(2, listOf(SampleEpisodeFacts(number = 1, title = null, minutes = 30))),
        ),
    )

    // The viewer moves along the tabs and enters Season 1 before Season 2's dwell ends: Season 1 stays open when it
    // does.
    @Test
    fun aSeasonLeftBeforeItShowsNeverShows() {
        val state = showState()

        state.focused(ShowSpot.Season(1))
        state.focused(ShowSpot.Season(0))
        state.enterSeason(0)
        state.showSeason(1)

        assertEquals("the season the viewer entered stayed open", 0, state.season)
    }

    // Focus resting on Season 2 opens it once its dwell ends.
    @Test
    fun aSeasonFocusRestsOnShows() {
        val state = showState()

        state.focused(ShowSpot.Season(1))
        state.showSeason(1)

        assertEquals(1, state.season)
    }

    // The season the action resumes in opens, so entering Season 1 before Season 2 shows is a change of season.
    private fun showState() = ShowPageState(page, KeyGate(), play = {}).also {
        assertEquals(EpisodeAt(1, 0), it.next)
    }
}
