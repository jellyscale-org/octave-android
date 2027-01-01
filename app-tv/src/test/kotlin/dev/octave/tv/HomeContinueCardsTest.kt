package dev.octave.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleHomeData
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val RESUME_EPISODE = "Resume “The Night Ferry”, Season 2, episode 4 · 22 minutes left, ends at "

// The sample's titles with its Continue watching.
internal class ContinueSampleApp : Application(), LibraryOwner {
    override val library: Library = object : Library by SampleLibrary {
        override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(SampleHomeData.continuing)
    }
}

// Continue watching's cards carry the viewer's place, where the server gives the length, and a show's Resume names
// the episode it plays.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ContinueSampleApp::class)
class HomeContinueCardsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Saltmarsh Radio leads, part-way through its fourth episode of season two.
    @Test
    fun aShowLeadsWithResumeNamingItsEpisode() {
        compose.waitForFocus(RESUME_EPISODE)
    }

    // A card shows how far in the viewer is; one whose length isn't known shows no place. Select resumes it, and
    // plays one still at its start, which has no place either.
    @Test
    fun aCardShowsThePlaceOnlyWhereTheLengthIsKnown() {
        compose.waitForFocus("Resume")
        val place = SemanticsProperties.ProgressBarRangeInfo
        compose.onNode(hasContentDescription("Nine Winters North", substring = true))
            .assert(SemanticsMatcher.expectValue(place, ProgressBarRangeInfo(0.51f, 0f..1f)))
            .assert(hasClickLabel("Resume"))
        compose.onNode(hasContentDescription("Velvet Static", substring = true))
            .assert(SemanticsMatcher.keyNotDefined(place))
        // Scroll to the end of Continue watching so Signal Fires is composed and checked.
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.onNode(hasContentDescription("Signal Fires", substring = true))
            .assert(SemanticsMatcher.keyNotDefined(place))
            .assert(hasClickLabel("Play"))
    }

    // The show's page puts Resume in Play's place, focused, naming the same episode, and opens on its season, where
    // Down reaches that episode. The versions More offers are the first episode's, so beside Resume, which plays
    // another, it holds no Version.
    @Test
    fun theShowsPageResumesTheSameEpisode() {
        compose.waitForFocus("Resume")
        // Right once lands on Start over; Right again reaches Details.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForFocus(RESUME_EPISODE)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Start over")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Mark as watched")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("More")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Picture limit")
        compose.onNodeWithContentDescription("Version", substring = true).assertDoesNotExist()
        compose.press(KEYCODE_BACK)
        compose.waitForFocus("More")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Season 2")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.contains("The Night Ferry") == true }
    }
}

private fun hasClickLabel(label: String) =
    SemanticsMatcher("clicked as $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }
