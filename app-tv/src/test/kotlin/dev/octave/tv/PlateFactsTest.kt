package dev.octave.tv

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.grid.plateFacts
import dev.octave.tv.sample.SampleTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The facts beside the plate's title: a film's year and running time, a show's year and seasons, its new episode.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlateFactsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aFilmGivesItsYearAndRunningTime() {
        facts(SampleTitle.Film("Bumper Cars", 2024, 81))

        compose.onNodeWithText("2024 · 1 h 21 min").assertExists()
    }

    // The first release's server carries no running times, so a film keeps only what it has.
    @Test
    fun aFilmWithNoRunningTimeGivesItsYear() {
        facts(SampleTitle.Film("Glasshouse", 2019, null))

        compose.onNodeWithText("2019").assertExists()
    }

    @Test
    fun aShowGivesItsSeasonsAndItsNewEpisode() {
        facts(SampleTitle.Show("Saltmarsh Radio", 3, 54, newEpisode = true, year = 2018))

        compose.onNodeWithText("2018 · 3 seasons · New episode").assertExists()
    }

    @Test
    fun aShowWithNoSeasonsGivesItsYear() {
        facts(SampleTitle.Show("Pip and the Paper Boats", null, 11, year = 2021))

        compose.onNodeWithText("2021").assertExists()
    }

    private fun facts(title: SampleTitle) {
        compose.setContent { BasicText(plateFacts(title)) }
    }
}
