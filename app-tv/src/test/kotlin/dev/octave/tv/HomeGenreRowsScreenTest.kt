package dev.octave.tv

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.home.HomeScreen
import dev.octave.tv.home.HomeState
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import dev.octave.design.R as SharedR

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi", application = TestOctaveApp::class)
class HomeGenreRowsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private fun card(id: String) = SampleCard(id, SampleKind.Film(2023), note = null, id = id)

    @Test
    fun genreRowHeadingFormatsLibraryNameAndLateArrivalLeavesFocusAlone() {
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(card("Recent 1")))
        val sciFi = SampleRow(
            R.string.heading_genre_unwatched,
            wide = false,
            cards = (1..6).map { card("SciFi $it") },
            genre = "Science Fiction",
        )
        val home = HomeState.of(listOf(recent), lead = null).apply {
            topRow = 0
            hasFocus = true
        }

        rule.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                HomeScreen(home = home, onOpen = { _, _, _ -> }, onPlay = {})
            }
        }
        rule.waitForIdle()
        assertEquals(0, home.topRow)

        rule.runOnIdle {
            home.update(newRows = listOf(recent, sciFi), newLead = null, newContinueFailed = false)
        }
        rule.waitForIdle()

        assertEquals(0, home.topRow)
        assertEquals("Recent 1", home.activeCard?.title)
        rule.onNodeWithText("Science Fiction you haven’t watched yet", useUnmergedTree = true).assertIsDisplayed()
    }
}
