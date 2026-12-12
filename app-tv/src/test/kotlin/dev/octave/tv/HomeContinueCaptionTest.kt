package dev.octave.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.design.R as SharedR
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleEpisode
import dev.octave.tv.sample.SampleHomeData
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleRow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A Continue watching card whose place takes more than one line, read from the words the viewer can see.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = LongContinueApp::class)
class HomeContinueCaptionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun theEpisodeAndTheTimeLeftAreBothDrawn() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LONG_CARD.title)

        val meta = "Season 1, episode 3,\n1 h 38 min left"
        val area = compose.onNode(hasText(meta), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val lines = compose.screen().wordLines(area)
        assertTrue("only $lines lines of words drawn for $meta in $area", lines >= 2)
    }
}

private val LONG_CARD = SampleCard(
    "The Long Wait",
    SampleKind.Episode(SampleEpisode(1, 3, "Slack Water")),
    note = "The night docks are quiet until the tide turns.",
    progress = SampleProgress(0.4f, 98),
    art = SampleArt(wide = "b-harbour-lights.webp"),
)

internal class LongContinueApp : Application(), LibraryOwner {
    override val library: Library = object : Library by SampleLibrary {
        override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(
            SampleHomeData.rows.map { row ->
                if (row.heading == SharedR.string.heading_continue_watching) {
                    row.copy(cards = listOf(row.cards.first(), LONG_CARD) + row.cards.drop(1))
                } else {
                    row
                }
            },
        )
    }
}
