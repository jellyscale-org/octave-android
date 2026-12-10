package dev.octave.tv

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.grid.Tonight
import dev.octave.tv.grid.plateFacts
import dev.octave.tv.sample.SampleTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The facts under the plate's title (LP1): a film's year and running time, a show's seasons and new episode, and when
// it ends while a time to finish by is chosen.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlateFactsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aFilmGivesItsYearAndRunningTime() {
        facts(SampleTitle.Film("Bumper Cars", 2024, 81))

        compose.onNodeWithText("2024, 1 h 21 min").assertExists()
    }

    @Test
    fun aShowGivesItsSeasonsAndItsNewEpisode() {
        facts(SampleTitle.Show("Saltmarsh Radio", 3, 54, newEpisode = true))

        compose.onNodeWithText("3 seasons · New episode").assertExists()
    }

    @Test
    fun aShowWithNoSeasonsGivesItsYear() {
        facts(SampleTitle.Show("Pip and the Paper Boats", null, 11, year = 2021))

        compose.onNodeWithText("2021").assertExists()
    }

    @Test
    fun withFinishByAFilmGivesWhenItEnds() {
        facts(SampleTitle.Film("Bumper Cars", 2024, 81), Tonight(System.currentTimeMillis() + 3 * 60 * 60 * 1000))

        compose.onNodeWithText("2024, 1 h 21 min, ends at", substring = true).assertExists()
    }

    private fun facts(title: SampleTitle, tonight: Tonight = Tonight()) {
        compose.setContent { BasicText(plateFacts(title, tonight)) }
    }
}
