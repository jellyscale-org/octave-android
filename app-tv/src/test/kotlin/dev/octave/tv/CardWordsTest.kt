package dev.octave.tv

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.octave.tv.home.leadLine
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisode
import dev.octave.tv.sample.SampleKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CardWordsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun yearNumberedSeasonsAndLongRunningEpisodesHaveNoThousandsSeparator() {
        val card = SampleCard("Tide Almanac", SampleKind.Episode(SampleEpisode(2024, 1050)), note = "")

        compose.setContent { BasicText(leadLine(card)) }

        compose.onNodeWithText("Season 2024, episode 1050").assertExists()
    }
}
