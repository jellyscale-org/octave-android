package dev.octave.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.grid.FullPictureTitleBlock
import dev.octave.tv.grid.HeldLetter
import dev.octave.tv.grid.PLATE_FACTS_TAG
import dev.octave.tv.grid.PLATE_TITLE_TAG
import dev.octave.tv.grid.plateFacts
import dev.octave.tv.sample.SampleTitle
import dev.octave.design.R as SharedR
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The facts beside the plate's title: a film's year and running time, a show's year and seasons, its new episode.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

    @Test
    fun fullPictureTitleKeepsItsPlaceWithAndWithoutAYearOrCount() {
        val withYear = SampleTitle.Film("Glasshouse", 2019, null)
        val withoutYear = SampleTitle.Film("Glasshouse", null, null)
        compose.setContent {
            Column {
                FullPictureTitleBlock(withYear)
                FullPictureTitleBlock(withoutYear)
                FullPictureTitleBlock(withYear, heldLetter = HeldLetter('G', 2), countWordsRes = SharedR.string.format_film_count)
                FullPictureTitleBlock(withYear, heldLetter = HeldLetter('G', 2), countWordsRes = 0)
            }
        }
        val titles = compose.onAllNodes(hasTestTag(PLATE_TITLE_TAG), useUnmergedTree = true).fetchSemanticsNodes()
        val facts = compose.onAllNodes(hasTestTag(PLATE_FACTS_TAG), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(4, titles.size)
        assertEquals(4, facts.size)
        val withYearGap = facts[0].boundsInRoot.bottom - titles[0].boundsInRoot.bottom
        val withoutYearGap = facts[1].boundsInRoot.bottom - titles[1].boundsInRoot.bottom
        val withCountGap = facts[2].boundsInRoot.bottom - titles[2].boundsInRoot.bottom
        val withoutCountGap = facts[3].boundsInRoot.bottom - titles[3].boundsInRoot.bottom
        assertEquals("title without a year must keep the year line's room", withYearGap, withoutYearGap, 0.5f)
        assertEquals("letter without a count must keep the count line's room", withCountGap, withoutCountGap, 0.5f)
    }

    private fun facts(title: SampleTitle) {
        compose.setContent { BasicText(plateFacts(title)) }
    }
}
